package org.lapius7.tsmp;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ItemsTest {
    static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3);

    @Test void timeIsShort() {
        assertEquals("0s", Fmt.time(999));
        assertEquals("59m", Fmt.time(3_599_000));
        assertEquals("12h 34m", Fmt.time((12 * 3600 + 34 * 60) * 1000L));
        assertEquals("1000h", Fmt.time(3_600_000_000L));
    }

    @Test void pingColors() {
        assertEquals("green", Fmt.color(Kind.PING, 79, 80, 180));
        assertEquals("yellow", Fmt.color(Kind.PING, 80, 80, 180));
        assertEquals("red", Fmt.color(Kind.PING, 180, 80, 180));
        assertEquals("gray", Fmt.color(Kind.PING, Live.UNKNOWN, 80, 180));
        assertNull(Fmt.color(Kind.PLAYTIME, 1, 80, 180));
    }

    @Test void oldKindsStillParse() {
        assertEquals(Kind.LEVEL, Kind.of("level"));
        assertEquals(Kind.TIME, Kind.of("時間"));
        assertEquals(Kind.MOVE, Kind.of("distance"));
        assertEquals(Kind.PLAYTIME, Kind.of("playtime"));
        assertEquals(Kind.KILLS, Kind.of("kill"));
        assertTrue(Kind.TIME.scoped());
        assertFalse(Kind.PLAYTIME.scoped());
        assertFalse(Kind.PING.scoped());
    }

    @Test void pingRanksSmallestFirst() {
        List<Counters.Entry> l = new ArrayList<>(List.of(new Counters.Entry(A, 90), new Counters.Entry(C, 12), new Counters.Entry(B, 12)));
        Live.sort(l, Kind.PING.ascending());
        assertEquals(List.of(B, C, A), l.stream().map(Counters.Entry::uuid).toList());
        Live.sort(l, Kind.HEALTH.ascending());
        assertEquals(A, l.get(0).uuid());
    }

    @Test void liveMetrics() {
        assertTrue(Metric.global(Kind.PING).live());
        assertTrue(new Metric('G', 0, Kind.PLAYTIME, Metric.SESSION).live());
        assertFalse(Metric.global(Kind.PLAYTIME).live());
    }

    @Test void basicsFromVanillaStats(@TempDir Path d) throws Exception {
        Files.writeString(d.resolve(A + ".json"), "{\"stats\":{\"minecraft:custom\":{\"minecraft:play_time\":72000,\"minecraft:deaths\":3,\"minecraft:mob_kills\":10,\"minecraft:player_kills\":2}}}");
        Files.writeString(d.resolve(B + ".json"), "broken");
        Files.writeString(d.resolve(C + ".json"), "{\"stats\":{\"minecraft:custom\":{\"minecraft:play_time\":20}}}");
        Map<String, Long> m = Importer.readBasics(d, Set.of(A, B)).stream().collect(Collectors.toMap(i -> i.uuid() + i.kind().key, Importer.Item::amount));
        assertEquals(Map.of(A + "playtime", 3_600_000L, A + "deaths", 3L, A + "kills", 12L), m);
    }

    @Test void onlyTodayIsKept(@TempDir Path d) throws Exception {
        Metric total = Metric.global(Kind.PLAYTIME), old = new Metric('G', 0, Kind.PLAYTIME, Metric.DAY + "2026-12-30"), now = new Metric('G', 0, Kind.PLAYTIME, Metric.DAY + "2026-12-31");
        Counters c = new Counters();
        c.add(total, A, 5000); c.add(old, A, 3000); c.add(now, A, 2000);
        c.add(new Metric('G', 0, Kind.BREAK, "STONE"), A, 1);
        assertEquals(Set.of("STONE"), c.knownBlocks());
        Store s = new Store(Logger.getAnonymousLogger());
        s.open(d.resolve("t.db"));
        s.flush(c.drainDirty());
        c.dropOldDays("2026-12-31");
        s.deleteOldDays("2026-12-31");
        assertEquals(0, c.get(old, A));
        assertEquals(2000, c.get(now, A));
        s.close();
        Store r = new Store(Logger.getAnonymousLogger());
        r.open(d.resolve("t.db"));
        Counters n = new Counters();
        r.loadCounters(n::load);
        assertEquals(5000, n.get(total, A));
        assertEquals(2000, n.get(now, A));
        assertEquals(0, n.get(old, A));
        assertTrue(n.has(total, A));
        assertFalse(n.has(total, B));
        r.close();
    }

    @Test void editOperationsAreNotDescribedAsItems() {
        for (String b : List.of("tsmp sidebar edit ", "tsmp hud edit mo", "tsmp board mo", "tsmp board edit main mo")) assertTrue(Commands.opSlot(b.split(" ", -1)), b);
        for (String b : List.of("tsmp sidebar mo", "tsmp top mo", "tsmp sidebar edit add mo", "tsmp board edit main add mo", "tsmp board create main mo")) assertFalse(Commands.opSlot(b.split(" ", -1)), b);
    }
}
