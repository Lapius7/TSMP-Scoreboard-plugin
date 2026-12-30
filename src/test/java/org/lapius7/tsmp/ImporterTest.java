package org.lapius7.tsmp;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ImporterTest {
    static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");

    private Path plan(Path dir) throws Exception {
        Path db = dir.resolve("database.db");
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db); var s = c.createStatement()) {
            s.execute("CREATE TABLE plan_users(id INTEGER PRIMARY KEY, uuid TEXT, registered BIGINT, name TEXT, times_kicked INTEGER)");
            s.execute("CREATE TABLE plan_sessions(id INTEGER PRIMARY KEY, user_id INTEGER, server_id INTEGER, session_start BIGINT, session_end BIGINT, mob_kills INTEGER, deaths INTEGER, afk_time BIGINT, join_address_id INTEGER)");
            s.execute("INSERT INTO plan_users VALUES(1,'" + A + "',0,'Alice',0)");
            s.execute("INSERT INTO plan_sessions VALUES(1,1,1,1000,61000,0,0,10000,0)");   // 50s
            s.execute("INSERT INTO plan_sessions VALUES(2,1,1,100000,160000,0,0,0,0)");    // 60s
            s.execute("INSERT INTO plan_sessions VALUES(3,1,1,200000,205000,0,0,9000,0)"); // AFK が長く 0 以下 → 無視
        }
        return db;
    }

    @Test void planSumsActiveTime(@TempDir Path d) throws Exception {
        var r = Importer.readPlan(plan(d), 0);
        assertEquals(1, r.items().size());
        assertEquals(Kind.TIME, r.items().get(0).kind());
        assertEquals(110_000, r.items().get(0).amount());
        assertEquals(1, r.skipped());
        assertEquals("Alice", r.names().get(A));
    }

    @Test void planBeforeCutoff(@TempDir Path d) throws Exception {
        assertEquals(50_000, Importer.readPlan(plan(d), 100_000).items().get(0).amount());
    }

    @Test void planMissingFile(@TempDir Path d) {
        assertThrows(java.sql.SQLException.class, () -> Importer.readPlan(d.resolve("none.db"), 0));
    }

    @Test void vanillaMinedLevelMove(@TempDir Path d) throws Exception {
        Files.writeString(d.resolve(A + ".json"), """
            {"stats":{"minecraft:mined":{"minecraft:stone":100,"minecraft:dirt":50,"minecraft:zero":0},
            "minecraft:custom":{"minecraft:walk_one_cm":150000,"minecraft:sprint_one_cm":50000,"minecraft:boat_one_cm":999999,"minecraft:play_time":5}}}""");
        Files.writeString(d.resolve("broken.json"), "{");
        var r = Importer.readVanilla(d, Set.of("STONE"));
        var m = new java.util.HashMap<String, Long>();
        r.items().forEach(i -> m.put(i.kind().key + ":" + i.sub(), i.amount()));
        assertEquals(100L, m.get("break:STONE"));
        assertEquals(150L, m.get("break:*"));
        assertEquals(100L, m.get("level:*"));
        assertEquals(2000L, m.get("move:*"));   // boat は含めない
        assertNull(m.get("break:ZERO"));
        assertEquals(1, r.skipped());
    }

    @Test void deltasSubtractCurrentAndNeverNegative() {
        var src = List.of(new Importer.Item(A, Kind.BREAK, "*", 1000), new Importer.Item(A, Kind.TIME, "*", 500));
        var d = Importer.deltas(src, (u, k, s) -> k == Kind.BREAK ? 400 : 900);
        assertEquals(1, d.size());
        assertEquals(600, d.get(0).amount());
        // 取り込み後の値で再計算すると差分なし(二重加算しない)
        assertTrue(Importer.deltas(src, (u, k, s) -> k == Kind.BREAK ? 1000 : 900).isEmpty());
    }

    @Test void summaryCountsOnlyTotals() {
        var s = Importer.summarize(List.of(new Importer.Item(A, Kind.BREAK, "*", 10), new Importer.Item(A, Kind.BREAK, "STONE", 10)));
        assertEquals(1, s.size());
        assertEquals(10, s.get(0).total());
    }

    @Test void backupCopiesDatabase(@TempDir Path d) throws Exception {
        Path to = d.resolve("it's a copy.db");
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + plan(d))) { Importer.backup(c, to); }
        assertEquals(110_000, Importer.readPlan(to, 0).items().get(0).amount());
    }

    @Test void recordAndUndoChangeCountersTogether(@TempDir Path d) throws Exception {
        Path db = d.resolve("t.db");
        Metric mined = Metric.global(Kind.BREAK), stone = new Metric('G', 0, Kind.BREAK, "STONE");
        Counters c = new Counters();
        c.add(mined, A, 40);
        Store s = new Store(java.util.logging.Logger.getAnonymousLogger());
        s.open(db);
        s.flush(c.drainDirty(), "seed.test");
        s.close();
        var items = List.of(new Importer.Item(A, Kind.BREAK, Metric.ALL, 60), new Importer.Item(A, Kind.BREAK, "STONE", 60));
        try (var con = DriverManager.getConnection("jdbc:sqlite:" + db)) {
            Importer.record(con, "vanilla", items, 1);
            assertThrows(java.sql.SQLException.class, () -> Importer.record(con, "vanilla", items, 2)); // 失敗したら集計も変わらない
        }
        Counters n = load(db);
        assertEquals(100, n.get(mined, A));
        assertEquals(60, n.get(stone, A));
        try (var con = DriverManager.getConnection("jdbc:sqlite:" + db)) {
            assertEquals(2, Importer.unrecord(con, "vanilla").size());
            assertTrue(Importer.unrecord(con, "vanilla").isEmpty());
        }
        n = load(db);
        assertEquals(40, n.get(mined, A));
        assertEquals(0, n.get(stone, A));
    }

    private static Counters load(Path db) throws Exception {
        Store s = new Store(java.util.logging.Logger.getAnonymousLogger());
        s.open(db);
        assertNotNull(s.loadMeta("seed.test"));
        Counters n = new Counters();
        s.loadCounters(n::load);
        s.close();
        return n;
    }

    @Test void droppedDayIsNotSavedAgain() {
        Counters c = new Counters();
        c.add(new Metric('G', 0, Kind.PLAYTIME, Metric.DAY + "2026-12-30"), A, 5);
        c.add(Metric.global(Kind.PLAYTIME), A, 5);
        c.dropOldDays("2026-12-31");
        assertEquals(1, c.drainDirty().size());
    }
}
