package org.lapius7.tsmp;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/** 誰が・いつ・どこで・何を置いた/壊したかのログ。キューに積むだけで、DB への書き込みは非同期。 */
final class BlockLog {
    static final String AIR = "minecraft:air";

    record Row(long id, long ts, UUID uuid, String world, int x, int y, int z, String oldData, String newData) {
        boolean isBreak() { return newData.equals(AIR) || newData.endsWith(":cave_air") || newData.endsWith(":void_air"); }
    }

    /** 検索条件。null/0 は条件なし。 */
    record Filter(UUID uuid, String world, int x1, int y1, int z1, int x2, int y2, int z2, boolean hasBox, long since, long until) { }

    private final Store store;
    private final ConcurrentLinkedQueue<Row> queue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger size = new AtomicInteger();
    private final Map<String, Integer> bdCache = new HashMap<>(); // DB スレッドだけが触る
    private volatile int maxQueue = 200_000;
    long dropped;

    BlockLog(Store store) { this.store = store; }

    void setMaxQueue(int n) { maxQueue = n; }

    int queued() { return size.get(); }

    /** メインスレッドから呼ぶ。メモリに積むだけ。 */
    void add(UUID u, String world, int x, int y, int z, String oldData, String newData) {
        if (size.get() >= maxQueue) { dropped++; return; }
        queue.add(new Row(0, System.currentTimeMillis(), u, world, x, y, z, oldData, newData));
        size.incrementAndGet();
    }

    /** 非同期タスクから呼ぶ: キューを DB へ書く。 */
    void flush() {
        List<Row> rows = new ArrayList<>();
        Row r;
        while ((r = queue.poll()) != null) rows.add(r);
        if (rows.isEmpty()) return;
        size.addAndGet(-rows.size());
        store.submit(con -> {
            con.setAutoCommit(false);
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO blocklog(ts,uuid,world,x,y,z,old_id,new_id) VALUES(?,?,?,?,?,?,?,?)")) {
                for (Row x : rows) {
                    ps.setLong(1, x.ts());
                    ps.setBytes(2, bytes(x.uuid()));
                    ps.setString(3, x.world());
                    ps.setInt(4, x.x());
                    ps.setInt(5, x.y());
                    ps.setInt(6, x.z());
                    ps.setInt(7, bd(con, x.oldData()));
                    ps.setInt(8, bd(con, x.newData()));
                    ps.addBatch();
                }
                ps.executeBatch();
                con.commit();
            } catch (SQLException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(true);
            }
        });
    }

    private int bd(Connection con, String s) throws SQLException {
        Integer id = bdCache.get(s);
        if (id != null) return id;
        try (PreparedStatement ps = con.prepareStatement("INSERT OR IGNORE INTO bd(s) VALUES(?)")) {
            ps.setString(1, s);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = con.prepareStatement("SELECT id FROM bd WHERE s=?")) {
            ps.setString(1, s);
            try (ResultSet r = ps.executeQuery()) {
                r.next();
                id = r.getInt(1);
            }
        }
        bdCache.put(s, id);
        return id;
    }

    static byte[] bytes(UUID u) {
        return ByteBuffer.allocate(16).putLong(u.getMostSignificantBits()).putLong(u.getLeastSignificantBits()).array();
    }

    static UUID uuid(byte[] b) {
        ByteBuffer bb = ByteBuffer.wrap(b);
        return new UUID(bb.getLong(), bb.getLong());
    }

    private static String where(Filter f, List<Object> args) {
        StringBuilder w = new StringBuilder(" WHERE l.rolled=0");
        if (f.uuid() != null) { w.append(" AND l.uuid=?"); args.add(bytes(f.uuid())); }
        if (f.since() > 0) { w.append(" AND l.ts>=?"); args.add(f.since()); }
        if (f.until() > 0) { w.append(" AND l.ts<=?"); args.add(f.until()); }
        if (f.world() != null) { w.append(" AND l.world=?"); args.add(f.world()); }
        if (f.hasBox()) {
            w.append(" AND l.x BETWEEN ? AND ? AND l.y BETWEEN ? AND ? AND l.z BETWEEN ? AND ?");
            args.add(f.x1()); args.add(f.x2()); args.add(f.y1()); args.add(f.y2()); args.add(f.z1()); args.add(f.z2());
        }
        return w.toString();
    }

    private static void bind(PreparedStatement ps, List<Object> args) throws SQLException {
        for (int i = 0; i < args.size(); i++) ps.setObject(i + 1, args.get(i));
    }

    CompletableFuture<Long> count(Filter f) {
        return store.call(con -> {
            List<Object> a = new ArrayList<>();
            try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM blocklog l" + where(f, a))) {
                bind(ps, a);
                try (ResultSet r = ps.executeQuery()) {
                    r.next();
                    return r.getLong(1);
                }
            }
        });
    }

    /** 新しい順。 */
    CompletableFuture<List<Row>> search(Filter f, int limit, int offset) {
        return store.call(con -> {
            List<Object> a = new ArrayList<>();
            String sql = "SELECT l.id,l.ts,l.uuid,l.world,l.x,l.y,l.z,o.s,n.s FROM blocklog l"
                    + " JOIN bd o ON o.id=l.old_id JOIN bd n ON n.id=l.new_id" + where(f, a)
                    + " ORDER BY l.id DESC LIMIT ? OFFSET ?";
            a.add(limit);
            a.add(offset);
            List<Row> out = new ArrayList<>();
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                bind(ps, a);
                try (ResultSet r = ps.executeQuery()) {
                    while (r.next())
                        out.add(new Row(r.getLong(1), r.getLong(2), uuid(r.getBytes(3)), r.getString(4), r.getInt(5), r.getInt(6),
                                r.getInt(7), r.getString(8), r.getString(9)));
                }
            }
            return out;
        });
    }

    void markRolled(List<Long> ids) {
        if (ids.isEmpty()) return;
        store.submit(con -> {
            con.setAutoCommit(false);
            try (PreparedStatement ps = con.prepareStatement("UPDATE blocklog SET rolled=1 WHERE id=?")) {
                for (long id : ids) {
                    ps.setLong(1, id);
                    ps.addBatch();
                }
                ps.executeBatch();
                con.commit();
            } catch (SQLException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(true);
            }
        });
    }

    /** 保持期間と件数上限を超えた古いログを削除する。 */
    void prune(int retentionDays, long maxRows) {
        store.submit(con -> {
            if (retentionDays > 0) {
                try (PreparedStatement ps = con.prepareStatement("DELETE FROM blocklog WHERE ts<?")) {
                    ps.setLong(1, System.currentTimeMillis() - retentionDays * 86_400_000L);
                    ps.executeUpdate();
                }
            }
            if (maxRows > 0) {
                long max = 0, min = 0;
                try (Statement s = con.createStatement(); ResultSet r = s.executeQuery("SELECT MAX(id), COUNT(*) FROM blocklog")) {
                    r.next();
                    max = r.getLong(1);
                    long n = r.getLong(2);
                    if (n <= maxRows) return;
                    min = max - maxRows;
                }
                try (PreparedStatement ps = con.prepareStatement("DELETE FROM blocklog WHERE id<=?")) {
                    ps.setLong(1, min);
                    ps.executeUpdate();
                }
            }
        });
    }
}
