package org.lapius7.tsmp;

/** エリアの進捗(%と残りブロック数)。 */
final class Progress {
    record Info(long done, long total, double pct) {
        long remaining() { return Math.max(0, total - done); }
    }

    private final TsmpPlugin pl;

    Progress(TsmpPlugin pl) { this.pl = pl; }

    long done(Area a) {
        return pl.counters().total(new Metric('A', a.id(), pl.cfg().type(a.type()).progress(), Metric.ALL));
    }

    Info info(Area a) {
        long done = done(a), total = Math.max(1, a.volume());
        return new Info(done, total, Math.min(100.0, done * 100.0 / total));
    }

    /** 画面に出している項目(m)の種類で数える。break / place / level 以外は、ゾーンの種別が決めた基準を使う。 */
    private Kind kindFor(Metric m, Area a) {
        Kind k = m.kind();
        if (k == Kind.BREAK || k == Kind.PLACE || k == Kind.LEVEL) return k;
        return a == null ? Kind.PLACE : pl.cfg().type(a.type()).progress();
    }

    /** サイドバーなどに出している項目 m(ゾーンかプロジェクトの項目)に合わせた進捗。 */
    Info forMetric(Metric m, Area zone, Project prj) {
        Kind k = kindFor(m, zone);
        if (zone != null) {
            long done = pl.counters().total(new Metric('A', zone.id(), k, Metric.ALL));
            long total = Math.max(1, zone.volume());
            return new Info(done, total, Math.min(100.0, done * 100.0 / total));
        }
        long total = 0;
        for (Area ra : pl.rangesOf(prj)) total += ra.volume();
        total = Math.max(1, total);
        long done = pl.counters().total(new Metric('P', prj.id, k, Metric.ALL));
        return new Info(done, total, Math.min(100.0, done * 100.0 / total));
    }
}
