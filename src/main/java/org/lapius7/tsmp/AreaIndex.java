package org.lapius7.tsmp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** チャンク単位の索引。変更時に作り直す不変スナップショット(読み取りはロック不要)。広すぎるエリアは線形リストに置く。 */
final class AreaIndex {
    static final Area[] NONE = new Area[0];
    private static final int MAX_CHUNKS = 4096;

    private static final class W {
        final Map<Long, Area[]> chunks = new HashMap<>();
        Area[] big = NONE;
    }

    private final Map<String, W> worlds = new HashMap<>();

    static long key(int cx, int cz) { return (cx & 0xffffffffL) | ((long) cz << 32); }

    AreaIndex(List<Area> areas) {
        Map<String, Map<Long, List<Area>>> tmp = new HashMap<>();
        Map<String, List<Area>> bigs = new HashMap<>();
        for (Area a : areas) {
            int cx1 = a.x1() >> 4, cx2 = a.x2() >> 4, cz1 = a.z1() >> 4, cz2 = a.z2() >> 4;
            long n = (long) (cx2 - cx1 + 1) * (cz2 - cz1 + 1);
            if (n > MAX_CHUNKS) {
                bigs.computeIfAbsent(a.world(), k -> new ArrayList<>()).add(a);
                continue;
            }
            var m = tmp.computeIfAbsent(a.world(), k -> new HashMap<>());
            for (int cx = cx1; cx <= cx2; cx++)
                for (int cz = cz1; cz <= cz2; cz++) m.computeIfAbsent(key(cx, cz), k -> new ArrayList<>()).add(a);
        }
        for (var e : tmp.entrySet()) {
            W w = worlds.computeIfAbsent(e.getKey(), k -> new W());
            for (var c : e.getValue().entrySet()) w.chunks.put(c.getKey(), c.getValue().toArray(NONE));
        }
        for (var e : bigs.entrySet()) worlds.computeIfAbsent(e.getKey(), k -> new W()).big = e.getValue().toArray(NONE);
    }

    /** 点を含むエリア。含まなければ共有の空配列(確保なし)。 */
    Area[] at(String world, int x, int y, int z) {
        W w = worlds.get(world);
        if (w == null) return NONE;
        Area[] cand = w.chunks.get(key(x >> 4, z >> 4));
        Area[] res = NONE;
        if (cand != null) res = filter(cand, res, x, y, z);
        if (w.big.length > 0) res = filter(w.big, res, x, y, z);
        return res;
    }

    private static Area[] filter(Area[] cand, Area[] res, int x, int y, int z) {
        for (Area a : cand) {
            if (!a.contains(x, y, z)) continue;
            Area[] n = new Area[res.length + 1];
            System.arraycopy(res, 0, n, 0, res.length);
            n[res.length] = a;
            res = n;
        }
        return res;
    }
}
