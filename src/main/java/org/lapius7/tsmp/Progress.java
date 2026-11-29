package org.lapius7.tsmp;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** エリアの作業量の目安(進捗%と残り推定時間)。一定間隔で進捗を記録し、直近の速さから残り時間を出す。 */
final class Progress {
    record Info(long done, long total, double pct, long etaMs) { // etaMs < 0 は不明

        long remaining() { return Math.max(0, total - done); }
    }

    private final TsmpPlugin pl;
    private final Map<Integer, ArrayDeque<long[]>> hist = new ConcurrentHashMap<>();

    Progress(TsmpPlugin pl) { this.pl = pl; }

    long done(Area a) {
        return pl.counters().total(new Metric('A', a.id(), pl.cfg().type(a.type()).progress(), Metric.ALL));
    }

    /** 一定間隔(非同期可)で呼ぶ。 */
    void sample() {
        long now = System.currentTimeMillis();
        long keep = pl.cfg().etaWindowMs + 60_000;
        for (Area a : pl.areas()) {
            long v = done(a);
            var d = hist.computeIfAbsent(a.id(), k -> new ArrayDeque<>());
            synchronized (d) {
                d.addLast(new long[]{now, v});
                while (d.size() > 2 && now - d.peekFirst()[0] > keep) d.pollFirst();
            }
        }
        hist.keySet().removeIf(id -> pl.areaById(id) == null);
    }

    Info info(Area a) {
        long done = done(a), total = Math.max(1, a.volume());
        double pct = Math.min(100.0, done * 100.0 / total);
        long eta = -1;
        var d = hist.get(a.id());
        if (d != null) {
            long now = System.currentTimeMillis();
            long[] first = null;
            synchronized (d) {
                for (long[] s : d) {
                    if (now - s[0] <= pl.cfg().etaWindowMs) { first = s; break; }
                }
            }
            if (first != null && now - first[0] >= 10_000) {
                long gain = done - first[1];
                if (gain > 0) eta = (long) ((double) Math.max(0, total - done) / gain * (now - first[0]));
            }
        }
        if (done >= total) eta = 0;
        return new Info(done, total, pct, eta);
    }
}
