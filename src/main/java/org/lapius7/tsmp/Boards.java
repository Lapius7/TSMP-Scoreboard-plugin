package org.lapius7.tsmp;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** TextDisplay のランキングボード。チャンクが読み込まれているときだけ、一定間隔で更新する。 */
final class Boards {
    record Board(int id, String name, String world, double x, double y, double z, float yaw, String spec, int rows) { }

    private final TsmpPlugin pl;
    private final Map<Integer, Board> boards = new ConcurrentHashMap<>();
    private final Map<Integer, UUID> entities = new ConcurrentHashMap<>();
    private final Map<Integer, Component> last = new ConcurrentHashMap<>();
    private org.bukkit.scheduler.BukkitTask task;
    private int nextId = 1;

    Boards(TsmpPlugin pl) { this.pl = pl; }

    void load(List<Board> l) {
        for (Board b : l) {
            boards.put(b.id(), b);
            nextId = Math.max(nextId, b.id() + 1);
        }
    }

    void start() {
        if (!pl.cfg().boardsEnabled) return;
        long t = pl.cfg().boardsInterval * 20L;
        task = Bukkit.getScheduler().runTaskTimer(pl, this::tick, 40L, t);
    }

    void stop() {
        if (task != null) task.cancel();
        task = null;
        for (UUID u : entities.values()) {
            Entity e = Bukkit.getEntity(u);
            if (e != null) e.remove();
        }
        entities.clear();
        last.clear();
    }

    void restart() {
        stop();
        start();
    }

    List<Board> list() { return new ArrayList<>(boards.values()); }

    Board find(String name) {
        for (Board b : boards.values()) if (b.name().equalsIgnoreCase(name)) return b;
        return null;
    }

    void put(Board b) {
        boards.put(b.id(), b);
        pl.store().saveBoard(b);
        despawn(b.id());
    }

    Board create(String name, Location l, String spec, int rows) {
        Board b = new Board(nextId++, name, l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), spec, rows);
        put(b);
        return b;
    }

    void remove(Board b) {
        boards.remove(b.id());
        pl.store().deleteBoard(b.id());
        despawn(b.id());
    }

    private void despawn(int id) {
        UUID u = entities.remove(id);
        last.remove(id);
        if (u != null) {
            Entity e = Bukkit.getEntity(u);
            if (e != null) e.remove();
        }
    }

    /** 今すぐ全ボードを更新。 */
    void refreshNow() { tick(); }

    private void tick() {
        for (Board b : boards.values()) {
            World w = Bukkit.getWorld(b.world());
            if (w == null) continue;
            if (!w.isChunkLoaded((int) Math.floor(b.x()) >> 4, (int) Math.floor(b.z()) >> 4)) {
                entities.remove(b.id());
                last.remove(b.id());
                continue;
            }
            Spec s = pl.resolve(b.spec());
            Component text = s == null ? pl.lang().get("board.invalid", Lang.p("spec", b.spec())) : render(b, s);
            Entity e = entities.get(b.id()) == null ? null : Bukkit.getEntity(entities.get(b.id()));
            TextDisplay td = e instanceof TextDisplay x && x.isValid() ? x : null;
            if (td == null) {
                td = w.spawn(new Location(w, b.x(), b.y(), b.z(), b.yaw(), 0), TextDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setBillboard(Display.Billboard.VERTICAL);
                    d.setLineWidth(300);
                    d.setSeeThrough(false);
                    d.setDefaultBackground(false);
                    d.setBackgroundColor(org.bukkit.Color.fromARGB(110, 0, 0, 0));
                    d.addScoreboardTag("tsmp_board");
                });
                entities.put(b.id(), td.getUniqueId());
                last.remove(b.id());
            }
            if (!text.equals(last.get(b.id()))) {
                td.text(text);
                last.put(b.id(), text);
            }
        }
    }

    private Component render(Board b, Spec s) {
        Lang l = pl.lang();
        Component c = l.get("board.title", Lang.p("label", s.label()));
        var rank = pl.ranking(s.metric());
        int n = Math.min(b.rows(), rank.size());
        if (n == 0) return c.append(Component.newline()).append(l.get("board.empty"));
        for (int i = 0; i < n; i++) {
            var e = rank.get(i);
            c = c.append(Component.newline()).append(l.get("board.row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(e.uuid())),
                    Lang.p("value", pl.value(s.metric().kind(), e.value()))));
        }
        return c;
    }
}
