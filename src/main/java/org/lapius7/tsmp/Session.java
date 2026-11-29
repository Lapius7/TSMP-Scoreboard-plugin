package org.lapius7.tsmp;

import java.util.HashMap;
import java.util.Map;

/** ログイン中の今回の作業の統計(メモリのみ・本人にだけ表示)。 */
final class Session {
    long start = System.currentTimeMillis();
    /** ブロック名 → [壊した, 置いた]。 */
    final Map<String, long[]> blocks = new HashMap<>();

    void add(Kind k, String block, long d) {
        if (block == null || (k != Kind.BREAK && k != Kind.PLACE)) return;
        long[] v = blocks.computeIfAbsent(block, x -> new long[2]);
        v[k == Kind.BREAK ? 0 : 1] += d;
    }

    long total(int i) {
        long t = 0;
        for (long[] v : blocks.values()) t += v[i];
        return t;
    }

    void reset() {
        blocks.clear();
        start = System.currentTimeMillis();
    }
}
