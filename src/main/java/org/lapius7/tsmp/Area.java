package org.lapius7.tsmp;

/** 名前付きの範囲(AABB)。座標は min ≤ max に正規化済み。 */
record Area(int id, String name, String world, int x1, int y1, int z1, int x2, int y2, int z2,
            String type, String createdBy, long createdAt, int owner) {

    static Area of(int id, String name, String world, int ax, int ay, int az, int bx, int by, int bz,
                   String type, String by_, long at, int owner) {
        return new Area(id, name, world, Math.min(ax, bx), Math.min(ay, by), Math.min(az, bz),
                Math.max(ax, bx), Math.max(ay, by), Math.max(az, bz), type, by_, at, owner);
    }

    Area withType(String t) { return new Area(id, name, world, x1, y1, z1, x2, y2, z2, t, createdBy, createdAt, owner); }

    Area withBounds(String w, int ax, int ay, int az, int bx, int by, int bz) {
        return of(id, name, w, ax, ay, az, bx, by, bz, type, createdBy, createdAt, owner);
    }

    boolean contains(int x, int y, int z) {
        return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
    }

    long volume() { return (long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1); }

    /** 直方体 [a,b](両端含む)との共通部分の体積。 */
    long overlap(int ax, int ay, int az, int bx, int by, int bz) {
        long dx = Math.min(x2, bx) - Math.max(x1, ax) + 1;
        long dy = Math.min(y2, by) - Math.max(y1, ay) + 1;
        long dz = Math.min(z2, bz) - Math.max(z1, az) + 1;
        return dx <= 0 || dy <= 0 || dz <= 0 ? 0 : dx * dy * dz;
    }
}
