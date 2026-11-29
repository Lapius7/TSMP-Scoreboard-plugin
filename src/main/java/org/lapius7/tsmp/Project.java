package org.lapius7.tsmp;

/** 期間(プロジェクト)。areaId=0 なら全域、それ以外はそのエリア内の変更だけ集計する。 */
final class Project {
    final int id;
    final String name;
    volatile int areaId;
    volatile long startedAt;
    volatile long endedAt; // 0 = 進行中

    Project(int id, String name, int areaId, long startedAt, long endedAt) {
        this.id = id;
        this.name = name;
        this.areaId = areaId;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
    }

    boolean active() { return endedAt == 0; }
}
