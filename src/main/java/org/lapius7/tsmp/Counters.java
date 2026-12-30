package org.lapius7.tsmp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;

/** メモリ上の集計。更新はロックなし。変更されたものだけを dirty キューに積み、非同期で DB へ書く。 */
final class Counters {
    static final class C {
        final Metric m;
        final UUID u;
        final LongAdder v = new LongAdder();
        final AtomicBoolean dirty = new AtomicBoolean();
        volatile long last; // 活動時間の計測用(最後に触れた時刻 ms)

        C(Metric m, UUID u) { this.m = m; this.u = u; }
    }

    record Entry(UUID uuid, long value) { }

    private final ConcurrentHashMap<Metric, ConcurrentHashMap<UUID, C>> map = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<C> dirtyQ = new ConcurrentLinkedQueue<>();

    private C cell(Metric m, UUID u) {
        return map.computeIfAbsent(m, k -> new ConcurrentHashMap<>()).computeIfAbsent(u, k -> new C(m, k));
    }

    void add(Metric m, UUID u, long d) {
        if (d == 0) return;
        C c = cell(m, u);
        c.v.add(d);
        if (c.dirty.compareAndSet(false, true)) dirtyQ.add(c);
    }

    /** 活動時間(ms)を加算する。前回から idleMs 以内なら差分、それ以上空いたら加算しない。 */
    void touch(Metric m, UUID u, long now, long idleMs) {
        C c = cell(m, u);
        long l = c.last;
        c.last = now;
        if (l > 0 && now - l <= idleMs) add(m, u, now - l);
    }

    /** 起動時の読み込み用(dirty にしない)。 */
    void load(Metric m, UUID u, long v) { cell(m, u).v.add(v); }

    /** 0 も含めて、記録の行があるか。 */
    boolean has(Metric m, UUID u) {
        var in = map.get(m);
        return in != null && in.containsKey(u);
    }

    /** 今日以外の日別のプレイ時間を消す。 */
    void dropOldDays(String today) {
        java.util.function.Predicate<Metric> old = m -> m.kind() == Kind.PLAYTIME && m.sub().startsWith(Metric.DAY) && !m.sub().equals(Metric.DAY + today);
        map.keySet().removeIf(old);
        dirtyQ.removeIf(c -> old.test(c.m)); // 保存待ちが残ると、消した行がまた書かれる
    }

    long get(Metric m, UUID u) {
        var in = map.get(m);
        if (in == null) return 0;
        C c = in.get(u);
        return c == null ? 0 : Math.max(0, c.v.sum());
    }

    /** 値の降順。同値は UUID 順で安定させる。 */
    List<Entry> sorted(Metric m) {
        var in = map.get(m);
        if (in == null) return List.of();
        List<Entry> l = new ArrayList<>(in.size());
        for (C c : in.values()) {
            long v = c.v.sum();
            if (v > 0) l.add(new Entry(c.u, v));
        }
        l.sort(Comparator.comparingLong(Entry::value).reversed().thenComparing(Entry::uuid));
        return l;
    }

    /** 1始まり。記録が無ければ 0。 */
    int rank(Metric m, UUID u) {
        long mine = get(m, u);
        if (mine <= 0) return 0;
        var in = map.get(m);
        int r = 1;
        for (C c : in.values()) {
            long v = c.v.sum();
            if (v > mine || (v == mine && c.u.compareTo(u) < 0)) r++;
        }
        return r;
    }

    long total(Metric m) {
        var in = map.get(m);
        if (in == null) return 0;
        long t = 0;
        for (C c : in.values()) t += Math.max(0, c.v.sum());
        return t;
    }

    /** dirty な項目を取り出して dirty 解除する。 */
    List<C> drainDirty() {
        List<C> out = new ArrayList<>();
        C c;
        while ((c = dirtyQ.poll()) != null) {
            c.dirty.set(false);
            out.add(c);
        }
        return out;
    }

    /** 指定スコープの集計を全削除。 */
    void removeScope(char scope, int sid) {
        map.keySet().removeIf(m -> m.scope() == scope && m.sid() == sid);
    }

    /** 全体スコープで記録のあるブロック名(補完用)。 */
    java.util.Set<String> knownBlocks() {
        java.util.TreeSet<String> s = new java.util.TreeSet<>();
        for (Metric m : map.keySet()) if (m.scope() == 'G' && (m.kind() == Kind.BREAK || m.kind() == Kind.PLACE) && !m.sub().equals(Metric.ALL)) s.add(m.sub());
        return s;
    }

    /** プレイヤー1人の全項目。 */
    List<C> ofPlayer(UUID u) {
        List<C> l = new ArrayList<>();
        for (var in : map.values()) {
            C c = in.get(u);
            if (c != null && c.v.sum() > 0) l.add(c);
        }
        return l;
    }

    Map<Metric, ConcurrentHashMap<UUID, C>> raw() { return map; }
}
