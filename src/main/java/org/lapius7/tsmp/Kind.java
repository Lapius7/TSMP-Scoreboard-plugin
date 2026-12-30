package org.lapius7.tsmp;

/** 集計の種類。key は DB・スペック文字列で使う。 */
enum Kind {
    BREAK("break"), PLACE("place"), LEVEL("level"), MOVE("move"), TIME("time"), PISTON("piston"),
    PLAYTIME("playtime"), DEATHS("deaths"), KILLS("kills"), PING("ping"), HEALTH("health");

    /** ゾーン・プロジェクトでも数える種類。ほかは全体だけ。 */
    static final java.util.List<Kind> SCOPED = java.util.List.of(BREAK, PLACE, LEVEL, MOVE, TIME, PISTON);

    final String key;

    Kind(String key) { this.key = key; }

    boolean scoped() { return SCOPED.contains(this); }

    /** 今の値だけを見る種類(オンラインの人だけ。DB に書かない)。 */
    boolean live() { return this == PING || this == HEALTH; }

    /** 順位の向き。ping は小さいほうが上。 */
    boolean ascending() { return this == PING; }

    static Kind of(String s) {
        if (s == null) return null;
        return switch (s.toLowerCase(java.util.Locale.ROOT)) {
            case "break", "mined", "mine", "broken", "掘った数", "壊した数", "破壊", "掘る" -> BREAK;
            case "place", "placed", "置いた数", "設置", "置く" -> PLACE;
            case "level", "leveled", "leveling", "整地数", "整地" -> LEVEL;
            case "move", "moved", "distance", "移動距離", "移動" -> MOVE;
            case "time", "active", "activity", "活動時間", "時間" -> TIME;
            case "piston", "ピストン" -> PISTON;
            case "playtime", "プレイ時間" -> PLAYTIME;
            case "deaths", "death", "死亡数", "死亡" -> DEATHS;
            case "kills", "kill", "キル数", "キル" -> KILLS;
            case "ping", "latency" -> PING;
            case "health", "hp", "体力" -> HEALTH;
            default -> null;
        };
    }
}
