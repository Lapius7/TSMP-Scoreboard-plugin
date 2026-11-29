package org.lapius7.tsmp;

/** 集計の単位。scope: G=全体 / A=エリア / P=プロジェクト、sid: エリア・プロジェクトの ID、sub: "*" か ブロック名。 */
record Metric(char scope, int sid, Kind kind, String sub) {
    static final String ALL = "*";

    static Metric global(Kind k) { return new Metric('G', 0, k, ALL); }
}
