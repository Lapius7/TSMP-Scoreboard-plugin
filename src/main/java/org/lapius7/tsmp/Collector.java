package org.lapius7.tsmp;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** ブロックの設置・破壊を集計する。メインスレッドではメモリの加算とログのキュー追加だけを行う。 */
final class Collector implements Listener {
    /** 直近の操作(水増し判定用)。 */
    private record Recent(Kind kind, long time, String block, java.util.UUID world) { }

    record Sel(String world, int[] p1, int[] p2) { }

    private static final class State extends LinkedHashMap<Long, Recent> {
        final int max;

        State(int max) { super(64, 0.75f, false); this.max = max; }

        @Override protected boolean removeEldestEntry(Map.Entry<Long, Recent> e) { return size() > max; }
    }

    private final TsmpPlugin pl;
    private final NamespacedKey wandKey;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final Map<UUID, Sel> sels = new ConcurrentHashMap<>();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    Collector(TsmpPlugin pl) {
        this.pl = pl;
        this.wandKey = new NamespacedKey(pl, "wand");
    }

    // ---- 資格判定 ----
    private boolean eligible(Player p, World w) {
        Cfg c = pl.cfg();
        if (c.ignoreWorlds.contains(w.getName())) return false;
        GameMode g = p.getGameMode();
        if (g == GameMode.SPECTATOR) return false;
        return g != GameMode.CREATIVE || c.creative;
    }

    Session session(UUID u) { return sessions.computeIfAbsent(u, k -> new Session()); }

    Session sessionOrNull(UUID u) { return sessions.get(u); }

    Sel sel(UUID u) { return sels.get(u); }

    /** 内部の加算の入口。セッションの統計も一緒に更新する。 */
    void count(UUID u, Kind k, String block, String world, int x, int y, int z, long d) {
        pl.apply(u, k, block, world, x, y, z, d);
        session(u).add(k, block, d);
    }

    // ---- 設置・破壊 ----
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!e.canBuild()) return;
        Player p = e.getPlayer();
        Block b = e.getBlockPlaced();
        World w = b.getWorld();
        Cfg c = pl.cfg();
        if (c.ignoreWorlds.contains(w.getName())) return;
        String mat = b.getType().name();
        if (c.logEnabled)
            pl.blockLog().add(p.getUniqueId(), w.getName(), b.getX(), b.getY(), b.getZ(),
                    e.getBlockReplacedState().getBlockData().getAsString(), b.getBlockData().getAsString());
        if (c.ignoreBlocks.contains(mat) || !eligible(p, w)) return;
        track(p.getUniqueId(), Kind.PLACE, b, mat);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        World w = b.getWorld();
        Cfg c = pl.cfg();
        if (c.ignoreWorlds.contains(w.getName())) return;
        String mat = b.getType().name();
        if (c.logEnabled)
            pl.blockLog().add(p.getUniqueId(), w.getName(), b.getX(), b.getY(), b.getZ(),
                    b.getBlockData().getAsString(), BlockLog.AIR);
        if (c.ignoreBlocks.contains(mat) || !eligible(p, w)) return;
        track(p.getUniqueId(), Kind.BREAK, b, mat);
    }

    /** 同一座標での「置いて壊す」「壊して置く」を打ち消して水増しを防ぐ。 */
    private void track(UUID u, Kind kind, Block b, String mat) {
        Cfg c = pl.cfg();
        String world = b.getWorld().getName();
        long now = System.currentTimeMillis();
        if (c.undoWindowMs <= 0) {
            count(u, kind, mat, world, b.getX(), b.getY(), b.getZ(), 1);
            return;
        }
        State st = states.computeIfAbsent(u, k -> new State(c.maxTracked));
        long key = b.getBlockKey();
        Recent r = st.get(key);
        if (r != null && r.kind() != kind && r.world().equals(b.getWorld().getUID()) && now - r.time() <= c.undoWindowMs) {
            count(u, r.kind(), r.block(), world, b.getX(), b.getY(), b.getZ(), -1); // 直前の分を取り消す
            st.remove(key);
            pl.ignoredCount.incrementAndGet();
            return;
        }
        count(u, kind, mat, world, b.getX(), b.getY(), b.getZ(), 1);
        st.remove(key);
        st.put(key, new Recent(kind, now, mat, b.getWorld().getUID()));
    }

    // ---- 爆発(TNT) ----
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (!(e.getEntity() instanceof TNTPrimed t)) return;
        Entity src = t.getSource();
        if (!(src instanceof Player p)) return;
        Cfg c = pl.cfg();
        World w = e.getLocation().getWorld();
        if (c.ignoreWorlds.contains(w.getName())) return;
        boolean cnt = c.explosion && eligible(p, w);
        for (Block b : e.blockList()) {
            String mat = b.getType().name();
            if (b.getType().isAir()) continue;
            if (c.logEnabled)
                pl.blockLog().add(p.getUniqueId(), w.getName(), b.getX(), b.getY(), b.getZ(), b.getBlockData().getAsString(), BlockLog.AIR);
            if (cnt && !c.ignoreBlocks.contains(mat)) count(p.getUniqueId(), Kind.BREAK, mat, w.getName(), b.getX(), b.getY(), b.getZ(), 1);
        }
    }

    // ---- ピストン ----
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) { piston(e.getBlock(), e.getBlocks().size()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) { piston(e.getBlock(), e.getBlocks().size()); }

    private void piston(Block pb, int n) {
        Cfg c = pl.cfg();
        if (!c.piston || n <= 0) return;
        World w = pb.getWorld();
        if (c.ignoreWorlds.contains(w.getName())) return;
        Location loc = pb.getLocation();
        double best = (double) c.pistonRadius * c.pistonRadius;
        Player who = null;
        for (Player p : w.getPlayers()) {
            if (!eligible(p, w)) continue;
            double d = p.getLocation().distanceSquared(loc);
            if (d <= best) { best = d; who = p; }
        }
        if (who != null) count(who.getUniqueId(), Kind.MOVE, null, w.getName(), pb.getX(), pb.getY(), pb.getZ(), n);
    }

    // ---- コマンド(/fill, /setblock) ----
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Cfg c = pl.cfg();
        if (!c.commands) return;
        String m = e.getMessage();
        if (m.length() < 8) return;
        String[] t = m.substring(1).trim().split("\\s+");
        if (t.length == 0) return;
        String cmd = t[0].toLowerCase(java.util.Locale.ROOT);
        if (cmd.startsWith("minecraft:")) cmd = cmd.substring(10);
        Player p = e.getPlayer();
        boolean fill = cmd.equals("fill");
        boolean set = cmd.equals("setblock");
        if (!fill && !set) return;
        if (!p.hasPermission("minecraft.command." + cmd)) return;
        World w = p.getWorld();
        if (c.ignoreWorlds.contains(w.getName())) return;
        int need = fill ? 8 : 5;
        if (t.length < need) return;
        Location l = p.getLocation();
        try {
            int ax = coord(t[1], l.getBlockX()), ay = coord(t[2], l.getBlockY()), az = coord(t[3], l.getBlockZ());
            int bx = fill ? coord(t[4], l.getBlockX()) : ax, by = fill ? coord(t[5], l.getBlockY()) : ay, bz = fill ? coord(t[6], l.getBlockZ()) : az;
            String id = t[fill ? 7 : 4].toLowerCase(java.util.Locale.ROOT);
            int br = id.indexOf('[');
            if (br >= 0) id = id.substring(0, br);
            Material mat = Material.matchMaterial(id);
            if (mat == null || !mat.isBlock()) return;
            long vol = (long) (Math.abs(bx - ax) + 1) * (Math.abs(by - ay) + 1) * (Math.abs(bz - az) + 1);
            if (vol > c.commandMaxVolume) return;
            if (!eligible(p, w)) return;
            Kind k = mat.isAir() ? Kind.BREAK : Kind.PLACE;
            String name = mat.isAir() ? null : mat.name();
            pl.applyVolume(p.getUniqueId(), k, name, w.getName(), Math.min(ax, bx), Math.min(ay, by), Math.min(az, bz),
                    Math.max(ax, bx), Math.max(ay, by), Math.max(az, bz), vol);
        } catch (NumberFormatException ignored) { }
    }

    private static int coord(String s, int base) {
        if (s.startsWith("~")) return base + (s.length() == 1 ? 0 : (int) Math.floor(Double.parseDouble(s.substring(1))));
        return (int) Math.floor(Double.parseDouble(s));
    }

    // ---- 選択ツール ----
    ItemStack wandItem() {
        ItemStack it = new ItemStack(pl.cfg().wandItem);
        var meta = it.getItemMeta();
        meta.displayName(pl.lang().get("wand.name"));
        meta.lore(List.of(pl.lang().get("wand.lore1"), pl.lang().get("wand.lore2")));
        meta.getPersistentDataContainer().set(wandKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(meta);
        return it;
    }

    private boolean isWand(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(wandKey, PersistentDataType.BYTE);
    }

    void setPos(Player p, int which, Location l) {
        Sel old = sels.get(p.getUniqueId());
        int[] pos = {l.getBlockX(), l.getBlockY(), l.getBlockZ()};
        String w = l.getWorld().getName();
        int[] p1 = old != null && old.world().equals(w) ? old.p1() : null;
        int[] p2 = old != null && old.world().equals(w) ? old.p2() : null;
        if (which == 1) p1 = pos; else p2 = pos;
        sels.put(p.getUniqueId(), new Sel(w, p1, p2));
        pl.lang().send(p, "wand.pos" + which, Lang.p("x", pos[0]), Lang.p("y", pos[1]), Lang.p("z", pos[2]));
        if (p1 != null && p2 != null) {
            long v = (long) (Math.abs(p1[0] - p2[0]) + 1) * (Math.abs(p1[1] - p2[1]) + 1) * (Math.abs(p1[2] - p2[2]) + 1);
            pl.lang().send(p, "wand.size", Lang.p("volume", v));
        }
    }

    @EventHandler(ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action a = e.getAction();
        if (a != Action.LEFT_CLICK_BLOCK && a != Action.RIGHT_CLICK_BLOCK) return;
        if (!isWand(e.getItem())) return;
        Player p = e.getPlayer();
        e.setCancelled(true);
        if (!p.hasPermission("tsmp.area")) return;
        setPos(p, a == Action.LEFT_CLICK_BLOCK ? 1 : 2, e.getClickedBlock().getLocation());
    }

    // ---- 参加・退出 ----
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        pl.playerSeen(e.getPlayer());
        sessions.put(e.getPlayer().getUniqueId(), new Session());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        states.remove(u);
        sels.remove(u);
        sessions.remove(u);
    }
}
