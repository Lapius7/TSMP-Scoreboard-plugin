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
    /** mode: rank = 項目ごとのランキングを縦に並べる / table = 1 人 1 行で項目を横に並べる。interval 0 = 設定の既定、bg = 背景の濃さ 0-255。 */
    record Board(int id, String name, String world, double x, double y, double z, float yaw, String spec, int rows,
                 String title, String mode, int interval, double scale, int bg) {
        Board(int id, String name, String world, double x, double y, double z, float yaw, String spec, int rows) {
            this(id, name, world, x, y, z, yaw, spec, rows, null, "rank", 0, 1.0, 110);
        }

        Board withSpec(String v) { return new Board(id, name, world, x, y, z, yaw, v, rows, title, mode, interval, scale, bg); }
        Board withRows(int v) { return new Board(id, name, world, x, y, z, yaw, spec, v, title, mode, interval, scale, bg); }
        Board withTitle(String v) { return new Board(id, name, world, x, y, z, yaw, spec, rows, v, mode, interval, scale, bg); }
        Board withMode(String v) { return new Board(id, name, world, x, y, z, yaw, spec, rows, title, v, interval, scale, bg); }
        Board withInterval(int v) { return new Board(id, name, world, x, y, z, yaw, spec, rows, title, mode, v, scale, bg); }
        Board withScale(double v) { return new Board(id, name, world, x, y, z, yaw, spec, rows, title, mode, interval, v, bg); }
        Board withBg(int v) { return new Board(id, name, world, x, y, z, yaw, spec, rows, title, mode, interval, scale, v); }
        Board withPos(Location l) { return new Board(id, name, l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), spec, rows, title, mode, interval, scale, bg); }
        Board withName(int newId, String n) { return new Board(newId, n, world, x, y, z, yaw, spec, rows, title, mode, interval, scale, bg); }
    }

    private final TsmpPlugin pl;
    private final Map<Integer, Board> boards = new ConcurrentHashMap<>();
    private final Map<Integer, UUID> entities = new ConcurrentHashMap<>();
    private final Map<Integer, Component> last = new ConcurrentHashMap<>();
    private final Map<Integer, Long> ran = new ConcurrentHashMap<>();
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
        task = Bukkit.getScheduler().runTaskTimer(pl, (Runnable) this::tick, 40L, 20L);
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
        ran.clear();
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

    /** 設定を引き継いで別名で複製する。 */
    Board clone(Board src, String name, Location l) {
        Board b = src.withName(nextId++, name).withPos(l);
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
        ran.remove(id);
        if (u != null) {
            Entity e = Bukkit.getEntity(u);
            if (e != null) e.remove();
        }
    }

    /** 今すぐ全ボードを更新。 */
    void refreshNow() { tick(true); }

    private void tick() { tick(false); }

    private void tick(boolean force) {
        long now = System.currentTimeMillis();
        for (Board b : boards.values()) {
            long every = (b.interval() > 0 ? b.interval() : pl.cfg().boardsInterval) * 1000L - 200;
            if (!force && ran.containsKey(b.id()) && now - ran.get(b.id()) < every) continue;
            ran.put(b.id(), now);
            World w = Bukkit.getWorld(b.world());
            if (w == null) continue;
            if (!w.isChunkLoaded((int) Math.floor(b.x()) >> 4, (int) Math.floor(b.z()) >> 4)) {
                entities.remove(b.id());
                last.remove(b.id());
                continue;
            }
            Items.Parsed ps = Items.parse(pl, b.spec(), 8);
            Component text = ps.items().isEmpty() || ps.bad() != null ? pl.lang().get("board.invalid", Lang.p("spec", b.spec())) : render(b, ps.items());
            Entity e = entities.get(b.id()) == null ? null : Bukkit.getEntity(entities.get(b.id()));
            TextDisplay td = e instanceof TextDisplay x && x.isValid() ? x : null;
            if (td == null) {
                td = w.spawn(new Location(w, b.x(), b.y(), b.z(), b.yaw(), 0), TextDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setBillboard(Display.Billboard.VERTICAL);
                    d.setLineWidth(300);
                    d.setSeeThrough(false);
                    d.setDefaultBackground(false);
                    d.setBackgroundColor(org.bukkit.Color.fromARGB(Math.max(0, Math.min(255, b.bg())), 0, 0, 0));
                    float sc = (float) Math.max(0.25, Math.min(8, b.scale()));
                    d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.AxisAngle4f(), new org.joml.Vector3f(sc, sc, sc), new org.joml.AxisAngle4f()));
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

    private Component render(Board b, List<Items.Item> items) {
        Lang l = pl.lang();
        Component c = l.get("board.title", Lang.p("label", b.title() != null ? b.title() : (items.size() == 1 ? items.get(0).shown() : Items.labels(items))));
        if (items.size() == 1 && items.get(0).label() == null && !"table".equals(b.mode())) {
            Spec s = items.get(0).spec();
            var rank = pl.ranking(s.metric());
            int n = Math.min(b.rows(), rank.size());
            if (n == 0) return c.append(Component.newline()).append(l.get("board.empty"));
            for (int i = 0; i < n; i++) {
                var e = rank.get(i);
                c = c.append(Component.newline()).append(l.get("board.row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(e.uuid())),
                        Lang.c("value", pl.colored(s.metric().kind(), e.value()))));
            }
            return c;
        }
        List<Component> lines = "table".equals(b.mode()) ? Items.table(pl, items, b.rows()) : Items.rankSections(pl, items, b.rows());
        for (Component x : lines) c = c.append(Component.newline()).append(x);
        return c;
    }
}
