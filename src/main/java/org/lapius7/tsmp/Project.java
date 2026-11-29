package org.lapius7.tsmp;

import java.util.Arrays;

/**
 * 期間(プロジェクト)。範囲(Area)をひも付けた分だけ数える。範囲が 0 で all でなければ何も数えない。
 * all=true は「サーバー全体を数える」を明示した状態。
 */
final class Project {
    final int id;
    final String name;
    volatile boolean all;
    volatile int[] areaIds = new int[0];
    volatile long startedAt; // 0 = 作成のみで未開始
    volatile long endedAt; // 0 = 終了していない

    Project(int id, String name, boolean all, int[] areaIds, long startedAt, long endedAt) {
        this.id = id;
        this.name = name;
        this.all = all;
        this.areaIds = areaIds;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
    }

    /** 作成だけして、まだ開始していない。 */
    boolean created() { return startedAt == 0 && endedAt == 0; }

    boolean active() { return startedAt != 0 && endedAt == 0; }

    /** 進行中で、数える範囲が定まっている。 */
    boolean counting() { return active() && (all || areaIds.length > 0); }

    boolean has(int areaId) {
        for (int x : areaIds) if (x == areaId) return true;
        return false;
    }

    void addArea(int areaId) {
        if (has(areaId)) return;
        int[] n = Arrays.copyOf(areaIds, areaIds.length + 1);
        n[areaIds.length] = areaId;
        areaIds = n;
    }

    void removeArea(int areaId) { areaIds = Arrays.stream(areaIds).filter(x -> x != areaId).toArray(); }
}
