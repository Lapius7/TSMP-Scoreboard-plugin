package org.lapius7.tsmp;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /tsmp import plan|vanilla [--before 日付] → プレビュー → /tsmp import confirm。取り消しは /tsmp import undo <元>。 */
final class ImportCmd {
    private static final long TTL = 120_000;
    private final TsmpPlugin pl;
    private volatile boolean running;

    private record Pending(String src, Importer.Source source, long expires) { }

    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    ImportCmd(TsmpPlugin pl) { this.pl = pl; }

    private Lang l() { return pl.lang(); }

    private static String key(CommandSender s) { return s instanceof org.bukkit.entity.Player p ? p.getUniqueId().toString() : "console"; }

    void run(CommandSender s, String[] a) {
        if (a.length == 0) { pl.menu().simple(s, "import"); return; }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "plan", "vanilla" -> preview(s, a);
            case "confirm" -> confirm(s);
            case "cancel" -> l().send(s, pending.remove(key(s)) != null ? "import.cancelled" : "import.nothing");
            case "undo" -> undo(s, a);
            case "status", "list" -> status(s);
            default -> pl.menu().simple(s, "import");
        }
    }

    private Path planDb() { return pl.getDataFolder().toPath().toAbsolutePath().getParent().resolve("Plan").resolve("database.db"); }

    private Path statsDir() {
        String level = "world";
        try (var in = Files.newBufferedReader(Path.of("server.properties"))) {
            var pr = new java.util.Properties();
            pr.load(in);
            level = pr.getProperty("level-name", "world");
        } catch (java.io.IOException ignored) { }
        Path base = Bukkit.getWorldContainer().toPath().resolve(level);
        Path a = base.resolve("players").resolve("stats"); // 新しい構成
        return Files.isDirectory(a) ? a : base.resolve("stats");
    }

    private boolean already(String src) throws Exception {
        return pl.store().call(c -> {
            try (var st = c.prepareStatement("SELECT count(*) FROM imports WHERE src=?")) {
                st.setString(1, src);
                try (var r = st.executeQuery()) { return r.next() && r.getInt(1) > 0; }
            }
        }).get();
    }

    private void preview(CommandSender s, String[] a) {
        if (running) { l().send(s, "import.busy"); return; }
        String src = a[0].toLowerCase(Locale.ROOT);
        long before = 0;
        for (int i = 1; i < a.length; i++) {
            if (a[i].equalsIgnoreCase("--before") && i + 1 < a.length) {
                try { before = LocalDate.parse(a[++i]).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(); }
                catch (RuntimeException e) { l().send(s, "import.bad-date", Lang.p("value", a[i])); return; }
            }
        }
        final long bf = before;
        running = true;
        pl.store().flush(pl.counters().drainDirty());
        Bukkit.getScheduler().runTaskAsynchronously(pl, () -> {
            try {
                if (already(src)) { later(s, "import.already", Lang.p("src", src)); return; }
                Importer.Source r = src.equals(Importer.PLAN) ? Importer.readPlan(planDb(), bf) : Importer.readVanilla(statsDir(), pl.cfg().level);
                Bukkit.getScheduler().runTask(pl, () -> showPreview(s, src, r));
            } catch (Exception e) {
                later(s, "import.error", Lang.p("error", String.valueOf(e.getMessage())));
            } finally { running = false; }
        });
    }

    private void later(CommandSender s, String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... p) {
        Bukkit.getScheduler().runTask(pl, () -> l().send(s, key, p));
    }

    private List<Importer.Item> deltasOf(Importer.Source r) {
        // 名前が分からないプレイヤー(Plan にも TSMP にもいない)は取り込まない
        List<Importer.Item> src = r.items().stream().filter(i -> pl.knowsPlayer(i.uuid()) || r.names().containsKey(i.uuid())).toList();
        return Importer.deltas(src, (u, k, sub) -> {
            var in = pl.counters().raw().get(new Metric('G', 0, k, sub));
            var c = in == null ? null : in.get(u);
            return c == null ? 0 : Math.max(0, c.v.sum());
        });
    }

    private void showPreview(CommandSender s, String src, Importer.Source r) {
        List<Importer.Item> d = deltasOf(r);
        l().send(s, "import.head", Lang.p("src", l().plain("import.src-" + src)));
        l().send(s, "import.from", Lang.p("src", src.equals(Importer.PLAN) ? planDb().toString() : statsDir().toString()));
        List<Importer.Sum> sums = Importer.summarize(d);
        if (sums.isEmpty()) { l().send(s, "import.empty"); return; }
        for (Importer.Sum m : sums)
            l().send(s, "import.row", Lang.p("kind", pl.kindLabel(m.kind())), Lang.p("players", m.players()), Lang.p("total", pl.value(m.kind(), m.total())));
        long blocks = d.stream().filter(i -> i.kind() == Kind.BREAK && !i.sub().equals(Metric.ALL)).count();
        if (blocks > 0) l().send(s, "import.blocks", Lang.p("n", blocks));
        long unknown = r.items().stream().map(Importer.Item::uuid).distinct().filter(u -> !pl.knowsPlayer(u) && !r.names().containsKey(u)).count();
        if (unknown > 0) l().send(s, "import.unknown", Lang.p("n", unknown));
        l().send(s, "import.note");
        pending.put(key(s), new Pending(src, r, System.currentTimeMillis() + TTL));
        l().send(s, "import.confirm");
        pl.ui().confirmButtons(s, "/tsmp import confirm", "/tsmp import cancel");
    }

    private void confirm(CommandSender s) {
        Pending p = pending.remove(key(s));
        if (p == null || p.expires() < System.currentTimeMillis()) { l().send(s, "import.nothing"); return; }
        if (running) { l().send(s, "import.busy"); return; }
        running = true;
        try {
            List<Importer.Item> d = deltasOf(p.source());
            if (d.isEmpty()) { l().send(s, "import.empty"); running = false; return; }
            String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Path bak = pl.getDataFolder().toPath().resolve("backups").resolve("tsmp-before-import-" + p.src() + "-" + stamp + ".db");
            pl.store().flush(pl.counters().drainDirty());
            long ts = System.currentTimeMillis();
            Map<UUID, String> nm = p.source().names();
            for (Importer.Item i : d) if (!pl.knowsPlayer(i.uuid()) && nm.containsKey(i.uuid())) pl.rememberName(i.uuid(), nm.get(i.uuid()));
            // バックアップ → 取り込み記録の書き込みを、DB スレッドで順に実行。成功したときだけメモリへ足す
            pl.store().call(c -> {
                try { Files.createDirectories(bak.getParent()); } catch (java.io.IOException e) { throw new java.sql.SQLException(e); }
                try (var st = c.createStatement()) { st.execute("VACUUM INTO '" + bak.toString().replace("'", "''") + "'"); }
                c.setAutoCommit(false);
                try (var ps = c.prepareStatement("INSERT INTO imports(src,uuid,kind,sub,amount,ts) VALUES(?,?,?,?,?,?)")) {
                    for (Importer.Item i : d) {
                        ps.setString(1, p.src()); ps.setString(2, i.uuid().toString()); ps.setString(3, i.kind().key);
                        ps.setString(4, i.sub()); ps.setLong(5, i.amount()); ps.setLong(6, ts);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                    c.commit();
                } catch (Exception e) { c.rollback(); throw e; } finally { c.setAutoCommit(true); }
                return null;
            }).whenComplete((x, err) -> Bukkit.getScheduler().runTask(pl, () -> {
                running = false;
                if (err != null) { l().send(s, "import.error", Lang.p("error", String.valueOf(err.getCause() != null ? err.getCause().getMessage() : err.getMessage()))); return; }
                for (Importer.Item i : d) pl.counters().add(new Metric('G', 0, i.kind(), i.sub()), i.uuid(), i.amount());
                pl.clearRankCache();
                l().send(s, "import.done", Lang.p("src", p.src()), Lang.p("rows", d.size()), Lang.p("backup", pl.getDataFolder().toPath().relativize(bak)));
            }));
        } catch (RuntimeException e) {
            running = false;
            l().send(s, "import.error", Lang.p("error", String.valueOf(e.getMessage())));
        }
    }

    private void undo(CommandSender s, String[] a) {
        if (a.length < 2 || !(a[1].equalsIgnoreCase(Importer.PLAN) || a[1].equalsIgnoreCase(Importer.VANILLA))) { l().send(s, "import.undo-usage"); return; }
        String src = a[1].toLowerCase(Locale.ROOT);
        if (a.length < 3 || !a[2].equalsIgnoreCase("confirm")) { pl.ui().confirm(s, "/tsmp import undo " + src + " confirm"); return; }
        if (running) { l().send(s, "import.busy"); return; }
        running = true;
        pl.store().flush(pl.counters().drainDirty());
        pl.store().call(c -> {
            List<Importer.Item> rows = new java.util.ArrayList<>();
            try (var st = c.prepareStatement("SELECT uuid,kind,sub,amount FROM imports WHERE src=?")) {
                st.setString(1, src);
                try (var r = st.executeQuery()) {
                    while (r.next()) {
                        Kind k = Kind.of(r.getString(2));
                        if (k != null) rows.add(new Importer.Item(UUID.fromString(r.getString(1)), k, r.getString(3), r.getLong(4)));
                    }
                }
            }
            try (var st = c.prepareStatement("DELETE FROM imports WHERE src=?")) { st.setString(1, src); st.executeUpdate(); }
            return rows;
        }).whenComplete((rows, err) -> Bukkit.getScheduler().runTask(pl, () -> {
            running = false;
            if (err != null) { l().send(s, "import.error", Lang.p("error", String.valueOf(err.getMessage()))); return; }
            for (Importer.Item i : rows) pl.counters().add(new Metric('G', 0, i.kind(), i.sub()), i.uuid(), -i.amount());
            pl.clearRankCache();
            l().send(s, "import.undone", Lang.p("src", src), Lang.p("rows", rows.size()));
        }));
    }

    private void status(CommandSender s) {
        pl.store().call(c -> {
            Map<String, long[]> m = new HashMap<>();
            try (var st = c.createStatement(); var r = st.executeQuery("SELECT src,count(*),max(ts) FROM imports GROUP BY src")) {
                while (r.next()) m.put(r.getString(1), new long[]{r.getLong(2), r.getLong(3)});
            }
            return m;
        }).whenComplete((m, err) -> Bukkit.getScheduler().runTask(pl, () -> {
            l().send(s, "import.status-head");
            if (err != null || m.isEmpty()) { l().send(s, "import.status-none"); return; }
            m.forEach((k, v) -> l().send(s, "import.status-row", Lang.p("src", k), Lang.p("rows", v[0]), Lang.p("when", pl.whenFull(v[1]))));
        }));
    }
}
