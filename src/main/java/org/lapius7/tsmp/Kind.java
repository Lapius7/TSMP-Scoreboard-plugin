package org.lapius7.tsmp;

/** 集計の種類。key は DB・スペック文字列で使う。 */
enum Kind {
    BREAK("break"), PLACE("place"), LEVEL("level"), MOVE("move"), TIME("time"), PISTON("piston");

    final String key;

    Kind(String key) { this.key = key; }

    static Kind of(String s) {
        if (s == null) return null;
        return switch (s.toLowerCase(java.util.Locale.ROOT)) {
            case "break", "mined", "mine", "broken", "掘った数", "壊した数", "破壊", "掘る" -> BREAK;
            case "place", "placed", "置いた数", "設置", "置く" -> PLACE;
            case "level", "leveled", "leveling", "整地数", "整地" -> LEVEL;
            case "move", "moved", "distance", "移動距離", "移動" -> MOVE;
            case "time", "active", "activity", "活動時間", "時間" -> TIME;
            case "piston", "ピストン" -> PISTON;
            default -> null;
        };
    }
}
