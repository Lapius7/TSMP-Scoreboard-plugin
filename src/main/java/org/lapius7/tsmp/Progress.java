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
}
