package org.lapius7.tsmp;

/** 集計の種類。key は DB・スペック文字列で使う。 */
enum Kind {
    BREAK("break"), PLACE("place"), LEVEL("level"), MOVE("move"), TIME("time");

    final String key;

    Kind(String key) { this.key = key; }

    static Kind of(String s) {
        if (s == null) return null;
        return switch (s.toLowerCase(java.util.Locale.ROOT)) {
            case "break", "mined", "mine", "broken" -> BREAK;
            case "place", "placed" -> PLACE;
            case "level", "leveled", "leveling" -> LEVEL;
            case "move", "moved" -> MOVE;
            case "time", "active", "activity" -> TIME;
            default -> null;
        };
    }
}
