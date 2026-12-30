package org.lapius7.tsmp;

/** 集計の単位。scope: G=全体 / A=エリア / P=プロジェクト、sid: エリア・プロジェクトの ID、sub: "*" か ブロック名。 */
record Metric(char scope, int sid, Kind kind, String sub) {
    static final String ALL = "*";
    /** プレイ時間の内訳: 日別は "day:yyyy-MM-dd"(今日の分だけ残す)、今回の分は "session"(DB に書かない)。 */
    static final String DAY = "day:", SESSION = "session";

    boolean live() { return kind.live() || (kind == Kind.PLAYTIME && sub.equals(SESSION)); }

    static Metric global(Kind k) { return new Metric('G', 0, k, ALL); }
}
