package org.lapius7.tsmp;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** SQLite 保存。起動時の読み込み以外の I/O は専用の単一スレッドで直列に実行する(メインスレッドでは触らない)。 */
final class Store {
    static final int SCHEMA = 5;

    interface Job { void run(Connection c) throws SQLException; }

    private final Logger log;
    private final ExecutorService ex = Executors.newSingleThreadExecutor(r -> new Thread(r, "TSMP-DB"));
    private Connection c;
    private volatile long lastFlushRows;

    Store(Logger log) { this.log = log; }

    void open(Path file) throws SQLException {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("sqlite-jdbc not found", e);
        }
        c = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try (Statement s = c.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA synchronous=NORMAL");
            s.execute("PRAGMA busy_timeout=5000");
        }
        migrate();
    }

    /** スキーマ版管理。項目追加は新しい if (v < N) を足すだけ(既存データは壊さない)。 */
    private void migrate() throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS meta(k TEXT PRIMARY KEY, v TEXT)");
        }
        int v = 0;
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT v FROM meta WHERE k='schema'")) {
            if (r.next()) v = Integer.parseInt(r.getString(1));
        }
        if (v > SCHEMA) throw new SQLException("database schema " + v + " is newer than this plugin (" + SCHEMA + ")");
        c.setAutoCommit(false);
        try (Statement s = c.createStatement()) {
            if (v < 1) {
                s.execute("CREATE TABLE IF NOT EXISTS players(uuid TEXT PRIMARY KEY, name TEXT NOT NULL, last_seen INTEGER)");
                s.execute("CREATE TABLE IF NOT EXISTS counters(scope TEXT NOT NULL, sid INTEGER NOT NULL, uuid TEXT NOT NULL,"
                        + " kind TEXT NOT NULL, sub TEXT NOT NULL, v INTEGER NOT NULL,"
                        + " PRIMARY KEY(scope, sid, uuid, kind, sub)) WITHOUT ROWID");
                s.execute("CREATE TABLE IF NOT EXISTS areas(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE,"
                        + " world TEXT NOT NULL, x1 INTEGER, y1 INTEGER, z1 INTEGER, x2 INTEGER, y2 INTEGER, z2 INTEGER, type TEXT NOT NULL DEFAULT 'all',"
                        + " created_by TEXT, created_at INTEGER)");
                s.execute("CREATE TABLE IF NOT EXISTS projects(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE,"
                        + " area_id INTEGER NOT NULL DEFAULT 0, started_at INTEGER NOT NULL, ended_at INTEGER NOT NULL DEFAULT 0)");
                s.execute("CREATE TABLE IF NOT EXISTS prefs(uuid TEXT NOT NULL, k TEXT NOT NULL, v TEXT, PRIMARY KEY(uuid, k)) WITHOUT ROWID");
                s.execute("CREATE TABLE IF NOT EXISTS boards(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE, world TEXT NOT NULL,"
                        + " x REAL, y REAL, z REAL, yaw REAL, spec TEXT NOT NULL, rows INTEGER NOT NULL DEFAULT 10)");
                s.execute("CREATE TABLE IF NOT EXISTS bd(id INTEGER PRIMARY KEY, s TEXT NOT NULL UNIQUE)");
                s.execute("CREATE TABLE IF NOT EXISTS blocklog(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, uuid BLOB NOT NULL,"
                        + " world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,"
                        + " old_id INTEGER NOT NULL, new_id INTEGER NOT NULL, rolled INTEGER NOT NULL DEFAULT 0)");
                s.execute("CREATE INDEX IF NOT EXISTS idx_log_ts ON blocklog(ts)");
                s.execute("CREATE INDEX IF NOT EXISTS idx_log_uuid ON blocklog(uuid, ts)");
                s.execute("CREATE INDEX IF NOT EXISTS idx_log_pos ON blocklog(world, x, z)");
            }
            if (v < 2) {
                // v0.2.0: プロジェクトを親にする。範囲はエリアをひも付ける(owner = 所有プロジェクト、0 = 常設)。
                s.execute("ALTER TABLE areas ADD COLUMN owner INTEGER NOT NULL DEFAULT 0");
                s.execute("ALTER TABLE projects ADD COLUMN all_areas INTEGER NOT NULL DEFAULT 0");
                s.execute("CREATE TABLE IF NOT EXISTS project_areas(project_id INTEGER NOT NULL, area_id INTEGER NOT NULL,"
                        + " PRIMARY KEY(project_id, area_id)) WITHOUT ROWID");
                // v0.1.0 の area_id=0(全域)は all=1 に、area_id!=0 はそのエリアを範囲としてつなぐ。
                s.execute("UPDATE projects SET all_areas=1 WHERE area_id=0");
                s.execute("INSERT OR IGNORE INTO project_areas(project_id, area_id) SELECT id, area_id FROM projects WHERE area_id<>0");
            }
            if (v < 3) {
                // v0.3.0: ゾーンへ改名。プロジェクト専用の範囲は内部名 #<プロジェクト>-<id> にして、ゾーン名と衝突させない。
                s.execute("UPDATE areas SET name='#' || owner || '-' || id WHERE owner<>0 AND name NOT LIKE '#%'");
                s.execute("UPDATE boards SET spec='zone.' || substr(spec,6) WHERE spec LIKE 'area.%'");
                s.execute("UPDATE prefs SET v='zone.' || substr(v,6) WHERE v LIKE 'area.%'");
                s.execute("UPDATE meta SET v='zone.' || substr(v,6) WHERE v LIKE 'area.%'");
            }
            if (v < 4) {
                // v0.4.0: ボードの見た目(見出し・並べ方・更新間隔・大きさ・背景)。既存のボードは既定値のまま動く。
                s.execute("ALTER TABLE boards ADD COLUMN title TEXT");
                s.execute("ALTER TABLE boards ADD COLUMN mode TEXT NOT NULL DEFAULT 'rank'");
                s.execute("ALTER TABLE boards ADD COLUMN interval INTEGER NOT NULL DEFAULT 0");
                s.execute("ALTER TABLE boards ADD COLUMN scale REAL NOT NULL DEFAULT 1");
                s.execute("ALTER TABLE boards ADD COLUMN bg INTEGER NOT NULL DEFAULT 110");
            }
            if (v < 5) {
                // v0.8.0: 過去データの取り込み記録(取り込み元ごと・項目ごとの加算量。巻き戻しと二重取り込み防止に使う)。
                s.execute("CREATE TABLE IF NOT EXISTS imports(src TEXT NOT NULL, uuid TEXT NOT NULL, kind TEXT NOT NULL, sub TEXT NOT NULL,"
                        + " amount INTEGER NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY(src, uuid, kind, sub)) WITHOUT ROWID");
            }
            s.execute("INSERT INTO meta(k,v) VALUES('schema','" + SCHEMA + "') ON CONFLICT(k) DO UPDATE SET v=excluded.v");
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
    }

    // ---- 起動時の読み込み(まだ他スレッドが無いので同期) ----

    interface CounterSink { void accept(Metric m, UUID u, long v); }

    void loadCounters(CounterSink sink) throws SQLException {
        try (Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT scope,sid,uuid,kind,sub,v FROM counters")) {
            while (r.next()) {
                Kind k = Kind.of(r.getString(4));
                if (k == null) continue;
                try {
                    sink.accept(new Metric(r.getString(1).charAt(0), r.getInt(2), k, r.getString(5)),
                            UUID.fromString(r.getString(3)), r.getLong(6));
                } catch (IllegalArgumentException ignored) { }
            }
        }
    }

    Map<UUID, String> loadPlayers() throws SQLException {
        Map<UUID, String> m = new HashMap<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT uuid,name FROM players")) {
            while (r.next()) {
                try { m.put(UUID.fromString(r.getString(1)), r.getString(2)); } catch (IllegalArgumentException ignored) { }
            }
        }
        return m;
    }

    List<Area> loadAreas() throws SQLException {
        List<Area> l = new ArrayList<>();
        try (Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT id,name,world,x1,y1,z1,x2,y2,z2,type,created_by,created_at,owner FROM areas ORDER BY id")) {
            while (r.next())
                l.add(Area.of(r.getInt(1), r.getString(2), r.getString(3), r.getInt(4), r.getInt(5), r.getInt(6),
                        r.getInt(7), r.getInt(8), r.getInt(9), r.getString(10), r.getString(11), r.getLong(12), r.getInt(13)));
        }
        return l;
    }

    List<Project> loadProjects() throws SQLException {
        Map<Integer, List<Integer>> links = new HashMap<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT project_id,area_id FROM project_areas ORDER BY project_id,area_id")) {
            while (r.next()) links.computeIfAbsent(r.getInt(1), k -> new ArrayList<>()).add(r.getInt(2));
        }
        List<Project> l = new ArrayList<>();
        try (Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT id,name,all_areas,started_at,ended_at FROM projects ORDER BY id")) {
            while (r.next()) {
                int[] ids = links.getOrDefault(r.getInt(1), List.of()).stream().mapToInt(Integer::intValue).toArray();
                l.add(new Project(r.getInt(1), r.getString(2), r.getInt(3) != 0, ids, r.getLong(4), r.getLong(5)));
            }
        }
        return l;
    }

    String loadMeta(String k) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT v FROM meta WHERE k=?")) {
            ps.setString(1, k);
            try (ResultSet r = ps.executeQuery()) { return r.next() ? r.getString(1) : null; }
        }
    }

    void saveMeta(String k, String v) {
        submit(con -> {
            if (v == null) {
                try (PreparedStatement ps = con.prepareStatement("DELETE FROM meta WHERE k=?")) {
                    ps.setString(1, k);
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = con.prepareStatement("INSERT INTO meta(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v")) {
                    ps.setString(1, k);
                    ps.setString(2, v);
                    ps.executeUpdate();
                }
            }
        });
    }

    List<Boards.Board> loadBoards() throws SQLException {
        List<Boards.Board> l = new ArrayList<>();
        try (Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT id,name,world,x,y,z,yaw,spec,rows,title,mode,interval,scale,bg FROM boards ORDER BY id")) {
            while (r.next())
                l.add(new Boards.Board(r.getInt(1), r.getString(2), r.getString(3), r.getDouble(4), r.getDouble(5), r.getDouble(6),
                        (float) r.getDouble(7), r.getString(8), r.getInt(9), r.getString(10), r.getString(11), r.getInt(12), r.getDouble(13), r.getInt(14)));
        }
        return l;
    }

    void saveBoard(Boards.Board b) {
        submit(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT OR REPLACE INTO boards(id,name,world,x,y,z,yaw,spec,rows,title,mode,interval,scale,bg) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                ps.setInt(1, b.id());
                ps.setString(2, b.name());
                ps.setString(3, b.world());
                ps.setDouble(4, b.x()); ps.setDouble(5, b.y()); ps.setDouble(6, b.z());
                ps.setDouble(7, b.yaw());
                ps.setString(8, b.spec());
                ps.setInt(9, b.rows());
                ps.setString(10, b.title());
                ps.setString(11, b.mode());
                ps.setInt(12, b.interval());
                ps.setDouble(13, b.scale());
                ps.setInt(14, b.bg());
                ps.executeUpdate();
            }
        });
    }

    /** 今日以外の日別のプレイ時間を消す。 */
    void deleteOldDays(String today) {
        submit(con -> {
            try (PreparedStatement ps = con.prepareStatement("DELETE FROM counters WHERE scope='G' AND sid=0 AND kind='playtime' AND sub LIKE 'day:%' AND sub<>?")) {
                ps.setString(1, Metric.DAY + today);
                ps.executeUpdate();
            }
        });
    }

    void deleteBoard(int id) {
        submit(con -> {
            try (PreparedStatement ps = con.prepareStatement("DELETE FROM boards WHERE id=?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            }
        });
    }

    Map<UUID, Map<String, String>> loadPrefs() throws SQLException {
        Map<UUID, Map<String, String>> m = new HashMap<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT uuid,k,v FROM prefs")) {
            while (r.next()) {
                try {
                    m.computeIfAbsent(UUID.fromString(r.getString(1)), k -> new HashMap<>()).put(r.getString(2), r.getString(3));
                } catch (IllegalArgumentException ignored) { }
            }
        }
        return m;
    }

    // ---- 書き込み(非同期・直列) ----

    void submit(Job j) {
        try {
            ex.execute(() -> {
                try {
                    j.run(c);
                } catch (Throwable t) {
                    log.warning("DB error: " + t);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }

    interface Query<T> { T run(Connection c) throws SQLException; }

    /** DB スレッドで実行して結果を返す(読み取り・検索用)。 */
    <T> java.util.concurrent.CompletableFuture<T> call(Query<T> q) {
        var f = new java.util.concurrent.CompletableFuture<T>();
        try {
            ex.execute(() -> {
                try {
                    f.complete(q.run(c));
                } catch (Throwable t) {
                    f.completeExceptionally(t);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            f.completeExceptionally(e);
        }
        return f;
    }

    void flush(List<Counters.C> cells) { flush(cells, null); }

    /** doneKey があれば、集計の保存に成功したときだけ meta に印を付ける。 */
    void flush(List<Counters.C> cells, String doneKey) {
        if (cells.isEmpty() && doneKey == null) return;
        // 値は書き込み時点のスナップショットをここで取る。
        long[] vals = new long[cells.size()];
        for (int i = 0; i < vals.length; i++) vals[i] = Math.max(0, cells.get(i).v.sum());
        submit(con -> {
            con.setAutoCommit(false);
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO counters(scope,sid,uuid,kind,sub,v) VALUES(?,?,?,?,?,?)"
                            + " ON CONFLICT(scope,sid,uuid,kind,sub) DO UPDATE SET v=excluded.v")) {
                for (int i = 0; i < vals.length; i++) {
                    Counters.C x = cells.get(i);
                    ps.setString(1, String.valueOf(x.m.scope()));
                    ps.setInt(2, x.m.sid());
                    ps.setString(3, x.u.toString());
                    ps.setString(4, x.m.kind().key);
                    ps.setString(5, x.m.sub());
                    ps.setLong(6, vals[i]);
                    ps.addBatch();
                }
                if (vals.length > 0) ps.executeBatch();
                if (doneKey != null) try (PreparedStatement mk = con.prepareStatement("INSERT INTO meta(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v")) {
                    mk.setString(1, doneKey);
                    mk.setString(2, Long.toString(System.currentTimeMillis()));
                    mk.executeUpdate();
                }
                con.commit();
                lastFlushRows = vals.length;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(true);
            }
        });
    }

    long lastFlushRows() { return lastFlushRows; }

    void savePlayer(UUID u, String name) {
        submit(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO players(uuid,name,last_seen) VALUES(?,?,?) ON CONFLICT(uuid) DO UPDATE SET name=excluded.name,last_seen=excluded.last_seen")) {
                ps.setString(1, u.toString());
                ps.setString(2, name);
                ps.setLong(3, System.currentTimeMillis());
                ps.executeUpdate();
            }
        });
    }

    void saveArea(Area a) {
        submit(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT OR REPLACE INTO areas(id,name,world,x1,y1,z1,x2,y2,z2,type,created_by,created_at,owner) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                ps.setInt(1, a.id());
                ps.setString(2, a.name());
                ps.setString(3, a.world());
                ps.setInt(4, a.x1()); ps.setInt(5, a.y1()); ps.setInt(6, a.z1());
                ps.setInt(7, a.x2()); ps.setInt(8, a.y2()); ps.setInt(9, a.z2());
                ps.setString(10, a.type());
                ps.setString(11, a.createdBy());
                ps.setLong(12, a.createdAt());
                ps.setInt(13, a.owner());
                ps.executeUpdate();
            }
        });
    }

    void deleteScope(String table, int id, char scope) {
        submit(con -> {
            try (PreparedStatement ps = con.prepareStatement("DELETE FROM " + table + " WHERE id=?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            }
            deleteCounters(con, scope, id);
            if (scope == 'P') {
                try (PreparedStatement ps = con.prepareStatement("DELETE FROM project_areas WHERE project_id=?")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
            }
        });
    }

    void clearCounters(char scope, int sid) { submit(con -> deleteCounters(con, scope, sid)); }

    private static void deleteCounters(Connection con, char scope, int sid) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("DELETE FROM counters WHERE scope=? AND sid=?")) {
            ps.setString(1, String.valueOf(scope));
            ps.setInt(2, sid);
            ps.executeUpdate();
        }
    }

    void saveProject(Project p) {
        boolean all = p.all;
        int[] ids = p.areaIds;
        long s = p.startedAt, e = p.endedAt;
        submit(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT OR REPLACE INTO projects(id,name,area_id,started_at,ended_at,all_areas) VALUES(?,?,0,?,?,?)")) {
                ps.setInt(1, p.id);
                ps.setString(2, p.name);
                ps.setLong(3, s);
                ps.setLong(4, e);
                ps.setInt(5, all ? 1 : 0);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = con.prepareStatement("DELETE FROM project_areas WHERE project_id=?")) {
                ps.setInt(1, p.id);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = con.prepareStatement("INSERT OR IGNORE INTO project_areas(project_id,area_id) VALUES(?,?)")) {
                for (int a : ids) {
                    ps.setInt(1, p.id);
                    ps.setInt(2, a);
                    ps.executeUpdate();
                }
            }
        });
    }

    void savePref(UUID u, String k, String v) {
        submit(con -> {
            if (v == null) {
                try (PreparedStatement ps = con.prepareStatement("DELETE FROM prefs WHERE uuid=? AND k=?")) {
                    ps.setString(1, u.toString());
                    ps.setString(2, k);
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO prefs(uuid,k,v) VALUES(?,?,?) ON CONFLICT(uuid,k) DO UPDATE SET v=excluded.v")) {
                    ps.setString(1, u.toString());
                    ps.setString(2, k);
                    ps.setString(3, v);
                    ps.executeUpdate();
                }
            }
        });
    }

    void close() {
        ex.shutdown();
        try {
            if (!ex.awaitTermination(15, TimeUnit.SECONDS)) log.warning("DB writer did not finish in time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (c != null) c.close();
        } catch (SQLException ignored) { }
    }
}
