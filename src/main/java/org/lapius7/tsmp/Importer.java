package org.lapius7.tsmp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 過去データの読み取りと差分計算(Bukkit に依存しない純粋な部分)。取り込み先は全体スコープのみ。
 * 取り込み量は「元の値 − いまの TSMP の値」(0 未満は 0)。TSMP がすでに数えた分と重ならず、何度やっても二重にならない。
 */
final class Importer {
    private Importer() { }

    static final String PLAN = "plan", VANILLA = "vanilla";

    /** 取り込み 1 件。amount は元データの値(差分はあとで引く)。 */
    record Item(UUID uuid, Kind kind, String sub, long amount) { }

    /** 取り込み元データの 1 プレイヤー分。name は分かるときだけ。 */
    record Source(List<Item> items, Map<UUID, String> names, int skipped) { }

    /** 開いている DB の写しを file に作る。 */
    static void backup(Connection c, Path file) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("VACUUM INTO ?")) {
            ps.setString(1, file.toString());
            ps.execute();
        }
    }

    /** 取り込みの記録と、集計への加算を、まとめて保存する(片方だけ残らないようにする)。 */
    static void record(Connection c, String src, List<Item> items, long ts) throws SQLException {
        c.setAutoCommit(false);
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO imports(src,uuid,kind,sub,amount,ts) VALUES(?,?,?,?,?,?)")) {
            for (Item i : items) {
                ps.setString(1, src);
                ps.setString(2, i.uuid().toString());
                ps.setString(3, i.kind().key);
                ps.setString(4, i.sub());
                ps.setLong(5, i.amount());
                ps.setLong(6, ts);
                ps.addBatch();
            }
            ps.executeBatch();
            addStored(c, items, 1);
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally { c.setAutoCommit(true); }
    }

    /** 取り込みの記録を消し、その分を集計から引いて、まとめて保存する。引いた分を返す。 */
    static List<Item> unrecord(Connection c, String src) throws SQLException {
        List<Item> items = new ArrayList<>();
        c.setAutoCommit(false);
        try (PreparedStatement q = c.prepareStatement("SELECT uuid,kind,sub,amount FROM imports WHERE src=?");
             PreparedStatement del = c.prepareStatement("DELETE FROM imports WHERE src=?")) {
            q.setString(1, src);
            try (ResultSet r = q.executeQuery()) {
                while (r.next()) {
                    Kind k = Kind.of(r.getString(2));
                    if (k != null) items.add(new Item(UUID.fromString(r.getString(1)), k, r.getString(3), r.getLong(4)));
                }
            }
            del.setString(1, src);
            del.executeUpdate();
            addStored(c, items, -1);
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally { c.setAutoCommit(true); }
        return items;
    }

    private static void addStored(Connection c, List<Item> items, int sign) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO counters(scope,sid,uuid,kind,sub,v) VALUES('G',0,?,?,?,MAX(0,?))"
                + " ON CONFLICT(scope,sid,uuid,kind,sub) DO UPDATE SET v=MAX(0,v+?)")) {
            for (Item i : items) {
                ps.setString(1, i.uuid().toString());
                ps.setString(2, i.kind().key);
                ps.setString(3, i.sub());
                ps.setLong(4, sign * i.amount());
                ps.setLong(5, sign * i.amount());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Plan: セッションごとの (終了 − 開始 − AFK) を活動時間(ms)として合計する。before > 0 なら、それより前に終わったセッションだけ。 */
    static Source readPlan(Path db, long before) throws SQLException {
        if (!Files.isRegularFile(db)) throw new SQLException("Plan database not found: " + db);
        try { Class.forName("org.sqlite.JDBC"); } catch (ClassNotFoundException e) { throw new SQLException("sqlite-jdbc not found", e); }
        Map<UUID, String> names = new HashMap<>();
        Map<UUID, Long> sum = new LinkedHashMap<>();
        int skipped = 0;
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:file:" + db.toAbsolutePath() + "?mode=ro");
             Statement st = c.createStatement()) {
            try (ResultSet r = st.executeQuery("SELECT uuid,name FROM plan_users")) {
                while (r.next()) {
                    try { names.put(UUID.fromString(r.getString(1)), r.getString(2)); } catch (IllegalArgumentException ignored) { }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT u.uuid, s.session_start, s.session_end, s.afk_time FROM plan_sessions s"
                    + " JOIN plan_users u ON u.id=s.user_id WHERE s.session_end > s.session_start AND s.session_end <= ?")) {
                ps.setLong(1, before > 0 ? before : Long.MAX_VALUE);
                try (ResultSet r = ps.executeQuery()) {
                    while (r.next()) {
                        long ms = r.getLong(3) - r.getLong(2) - Math.max(0, r.getLong(4));
                        if (ms <= 0) { skipped++; continue; }
                        try { sum.merge(UUID.fromString(r.getString(1)), ms, Long::sum); } catch (IllegalArgumentException ignored) { }
                    }
                }
            }
        }
        List<Item> l = new ArrayList<>();
        sum.forEach((u, ms) -> l.add(new Item(u, Kind.TIME, Metric.ALL, ms)));
        return new Source(l, names, skipped);
    }

    /** 距離に数える統計(TSMP の移動距離と同じく、歩く・走る・泳ぐ・飛ぶ。乗り物・落下・登りは含めない)。 */
    static final Set<String> MOVE_STATS = Set.of("walk_one_cm", "sprint_one_cm", "crouch_one_cm", "swim_one_cm",
            "walk_under_water_one_cm", "walk_on_water_one_cm", "fly_one_cm", "aviate_one_cm");

    /** バニラ統計(stats/<uuid>.json): mined → 掘った数(ブロック別と合計)と整地数、移動距離の合計(m)。 */
    static Source readVanilla(Path dir, Set<String> level) throws IOException {
        List<Item> l = new ArrayList<>();
        int skipped = 0;
        if (!Files.isDirectory(dir)) throw new IOException("stats directory not found: " + dir);
        try (var ds = Files.newDirectoryStream(dir, "*.json")) {
            for (Path f : ds) {
                String fn = f.getFileName().toString();
                UUID u;
                try { u = UUID.fromString(fn.substring(0, fn.length() - 5)); } catch (IllegalArgumentException e) { skipped++; continue; }
                JsonObject stats;
                try (Reader rd = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                    JsonObject root = JsonParser.parseReader(rd).getAsJsonObject();
                    stats = root.has("stats") ? root.getAsJsonObject("stats") : root;
                } catch (RuntimeException e) { skipped++; continue; }
                long mined = 0, lvl = 0;
                if (stats.has("minecraft:mined")) {
                    for (var e : stats.getAsJsonObject("minecraft:mined").entrySet()) {
                        long v = e.getValue().getAsLong();
                        if (v <= 0) continue;
                        String id = e.getKey();
                        String sub = (id.startsWith("minecraft:") ? id.substring(10) : id).toUpperCase(Locale.ROOT);
                        l.add(new Item(u, Kind.BREAK, sub, v));
                        mined += v;
                        if (level.contains(sub)) lvl += v;
                    }
                }
                if (mined > 0) l.add(new Item(u, Kind.BREAK, Metric.ALL, mined));
                if (lvl > 0) l.add(new Item(u, Kind.LEVEL, Metric.ALL, lvl));
                if (stats.has("minecraft:custom")) {
                    long cm = 0;
                    JsonObject cu = stats.getAsJsonObject("minecraft:custom");
                    for (String k : MOVE_STATS) if (cu.has("minecraft:" + k)) cm += cu.get("minecraft:" + k).getAsLong();
                    if (cm >= 100) l.add(new Item(u, Kind.MOVE, Metric.ALL, cm / 100));
                }
            }
        }
        return new Source(l, Map.of(), skipped);
    }

    /** バニラ統計から、プレイ時間(ms)・死亡数・キル数の通算を読む。uuids の人だけ。読めないファイルは飛ばす。 */
    static List<Item> readBasics(Path dir, Set<UUID> uuids) {
        List<Item> l = new ArrayList<>();
        for (UUID u : uuids) {
            Path f = dir.resolve(u + ".json");
            if (!Files.isRegularFile(f)) continue;
            try (Reader rd = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                JsonObject cu = JsonParser.parseReader(rd).getAsJsonObject().getAsJsonObject("stats").getAsJsonObject("minecraft:custom");
                if (cu == null) continue;
                l.add(new Item(u, Kind.PLAYTIME, Metric.ALL, stat(cu, "play_time") * 50));
                l.add(new Item(u, Kind.DEATHS, Metric.ALL, stat(cu, "deaths")));
                l.add(new Item(u, Kind.KILLS, Metric.ALL, stat(cu, "mob_kills") + stat(cu, "player_kills")));
            } catch (IOException | RuntimeException ignored) { }
        }
        return l;
    }

    private static long stat(JsonObject cu, String k) {
        return cu.has("minecraft:" + k) ? Math.max(0, cu.get("minecraft:" + k).getAsLong()) : 0;
    }

    /** 実際に足す量。current は (uuid, kind, sub) のいまの TSMP の値。0 以下は含めない。 */
    interface Current { long get(UUID u, Kind k, String sub); }

    static List<Item> deltas(List<Item> src, Current cur) {
        List<Item> out = new ArrayList<>();
        for (Item i : src) {
            long d = i.amount() - cur.get(i.uuid(), i.kind(), i.sub());
            if (d > 0) out.add(new Item(i.uuid(), i.kind(), i.sub(), d));
        }
        return out;
    }

    /** 件数のまとめ(プレビュー用): 種類ごとの人数と合計(ブロック別は除き、合計行だけ)。 */
    record Sum(Kind kind, int players, long total) { }

    static List<Sum> summarize(List<Item> deltas) {
        Map<Kind, Map<UUID, Long>> m = new LinkedHashMap<>();
        for (Item i : deltas) if (i.sub().equals(Metric.ALL)) m.computeIfAbsent(i.kind(), k -> new LinkedHashMap<>()).merge(i.uuid(), i.amount(), Long::sum);
        List<Sum> out = new ArrayList<>();
        m.forEach((k, v) -> out.add(new Sum(k, v.size(), v.values().stream().mapToLong(Long::longValue).sum())));
        return out;
    }
}
