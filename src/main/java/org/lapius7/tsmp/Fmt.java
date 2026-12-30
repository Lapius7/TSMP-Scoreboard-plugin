package org.lapius7.tsmp;

/** 表示用の短い文字と色。Bukkit に依存しない。TabScore の表示とそろえる。 */
final class Fmt {
    private Fmt() { }

    /** ms → 45s / 34m / 12h 34m。1000 時間からは分を省く(1234h)。 */
    static String time(long ms) {
        long s = Math.max(0, ms) / 1000, h = s / 3600, m = s % 3600 / 60;
        if (h >= 1000) return h + "h";
        if (h > 0) return h + "h " + m + "m";
        return m > 0 ? m + "m" : s + "s";
    }

    /** 値の良し悪しを表す色名。色を付けない項目は null。 */
    static String color(Kind k, long v, int pingGood, int pingBad) {
        if (k != Kind.PING && k != Kind.HEALTH) return null;
        if (v == Live.UNKNOWN) return "gray";
        if (k == Kind.PING) return v < pingGood ? "green" : v < pingBad ? "yellow" : "red";
        return v >= 12 ? "green" : v >= 6 ? "yellow" : "red";
    }
}
