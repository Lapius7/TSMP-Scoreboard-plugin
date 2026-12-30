package org.lapius7.tsmp;

import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 今オンラインの人の値(ping・体力・連続プレイ時間)。メインスレッドで写し、どのスレッドからでも読める。DB には書かない。 */
final class Live {
    /** まだ測れていない値(参加直後の ping など)。 */
    static final long UNKNOWN = -1;

    private static final class S {
        volatile long ping = UNKNOWN, health = UNKNOWN;
        final long since;

        S(long since) { this.since = since; }
    }

    private final Map<UUID, S> map = new ConcurrentHashMap<>();

    void join(UUID u, long since) { map.put(u, new S(since)); }

    void quit(UUID u) { map.remove(u); }

    void sample(Player p, long now, boolean ping) {
        S s = map.computeIfAbsent(p.getUniqueId(), k -> new S(now));
        s.health = (long) Math.ceil(p.getHealth());
        if (!ping && s.ping != UNKNOWN) return;
        int v = p.getPing();
        // 参加直後の 0 は、まだ応答が返っていないだけのことがある
        s.ping = v <= 0 && now - s.since < 10_000 ? UNKNOWN : v;
    }

    long get(Metric m, UUID u) {
        S s = map.get(u);
        return s == null ? UNKNOWN : of(m, s);
    }

    private static long of(Metric m, S s) {
        return switch (m.kind()) {
            case PING -> s.ping;
            case HEALTH -> s.health;
            default -> Math.max(0, System.currentTimeMillis() - s.since);
        };
    }

    /** オンラインの人の順位。ping は小さい順、ほかは大きい順。同値は UUID 順。 */
    List<Counters.Entry> sorted(Metric m) {
        List<Counters.Entry> l = new ArrayList<>();
        map.forEach((u, s) -> {
            long v = of(m, s);
            if (v != UNKNOWN) l.add(new Counters.Entry(u, v));
        });
        sort(l, m.kind().ascending());
        return l;
    }

    static void sort(List<Counters.Entry> l, boolean ascending) {
        Comparator<Counters.Entry> by = Comparator.comparingLong(Counters.Entry::value);
        l.sort((ascending ? by : by.reversed()).thenComparing(Counters.Entry::uuid));
    }
}
