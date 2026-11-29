package org.lapius7.tsmp;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** ログからの巻き戻し。確認(confirm)を挟み、上限つきで、毎 tick 少しずつメインスレッドで適用する。 */
final class Rollback {
    private static final UUID CONSOLE = new UUID(0, 0);

    private record Pending(BlockLog.Filter filter, long count, long expires, String desc) { }

    private final TsmpPlugin pl;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private volatile boolean running;

    Rollback(TsmpPlugin pl) { this.pl = pl; }

    private static UUID key(CommandSender s) { return s instanceof Player p ? p.getUniqueId() : CONSOLE; }

    boolean running() { return running; }

    /** 件数を数えて、確認待ちにする。 */
    void prepare(CommandSender s, BlockLog.Filter f, String desc) {
        Lang l = pl.lang();
        if (running) { l.send(s, "rollback.busy"); return; }
        pl.blockLog().flush();
        pl.blockLog().count(f).whenComplete((n, err) -> Bukkit.getScheduler().runTask(pl, () -> {
            if (err != null) { l.send(s, "rollback.error", Lang.p("error", err.getMessage())); return; }
            int max = pl.cfg().rollbackMax;
            if (n == 0) { l.send(s, "rollback.none"); return; }
            if (n > max) { l.send(s, "rollback.too-many", Lang.p("count", n), Lang.p("max", max)); return; }
            pending.put(key(s), new Pending(f, n, System.currentTimeMillis() + 30_000, desc));
            l.send(s, "rollback.confirm", Lang.p("count", n), Lang.p("desc", desc));
            pl.ui().confirmButtons(s, "/tsmp log confirm", "/tsmp log cancel");
        }));
    }

    void cancel(CommandSender s) {
        pl.lang().send(s, pending.remove(key(s)) != null ? "rollback.cancelled" : "rollback.nothing");
    }

    void confirm(CommandSender s) {
        Lang l = pl.lang();
        Pending p = pending.remove(key(s));
        if (p == null || p.expires() < System.currentTimeMillis()) { l.send(s, "rollback.nothing"); return; }
        if (running) { l.send(s, "rollback.busy"); return; }
        running = true;
        pl.blockLog().flush();
        l.send(s, "rollback.start", Lang.p("count", p.count()));
        pl.blockLog().search(p.filter(), pl.cfg().rollbackMax, 0).whenComplete((rows, err) -> Bukkit.getScheduler().runTask(pl, () -> {
            if (err != null) {
                running = false;
                l.send(s, "rollback.error", Lang.p("error", err.getMessage()));
                return;
            }
            run(s, rows);
        }));
    }

    /** rows は新しい順。新しいものから順に元へ戻すと、同じ座標が何度変わっていても最初の状態に戻る。 */
    private void run(CommandSender s, List<BlockLog.Row> rows) {
        int per = pl.cfg().rollbackPerTick;
        List<Long> done = new ArrayList<>();
        int[] st = {0, 0, 0}; // index, restored, skipped
        long t0 = System.currentTimeMillis();
        Bukkit.getScheduler().runTaskTimer(pl, task -> {
            int end = Math.min(rows.size(), st[0] + per);
            for (; st[0] < end; st[0]++) {
                BlockLog.Row r = rows.get(st[0]);
                World w = Bukkit.getWorld(r.world());
                if (w == null) { st[2]++; continue; }
                Block b = w.getBlockAt(r.x(), r.y(), r.z());
                try {
                    // 後から別の変更が入っていたら触らない(他の人の作業を壊さない)
                    if (!b.getBlockData().getAsString().equals(r.newData())) { st[2]++; done.add(r.id()); continue; }
                    BlockData d = Bukkit.createBlockData(r.oldData());
                    b.setBlockData(d, false);
                    st[1]++;
                    done.add(r.id());
                } catch (IllegalArgumentException ex) {
                    st[2]++;
                }
            }
            if (st[0] >= rows.size()) {
                task.cancel();
                pl.blockLog().markRolled(done);
                running = false;
                pl.lang().send(s, "rollback.done", Lang.p("restored", st[1]), Lang.p("skipped", st[2]),
                        Lang.p("ms", System.currentTimeMillis() - t0));
            }
        }, 1L, 1L);
    }
}
