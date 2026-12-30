package org.lapius7.tsmp;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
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
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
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
    boolean eligible(Player p, World w) {
        Cfg c = pl.cfg();
        if (c.ignoreWorlds.contains(w.getName())) return false;
        GameMode g = p.getGameMode();
        if (g == GameMode.SPECTATOR) return false;
        return g != GameMode.CREATIVE || c.creative;
    }

    // ---- 移動距離・操作の気配(活動時間の判定用) ----
    private final Map<UUID, Double> moveFrac = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastActive = new ConcurrentHashMap<>();

    /** 最後に動いた・操作した時刻(ms)。 */
    long lastActive(UUID u) { return lastActive.getOrDefault(u, 0L); }

    void markActive(UUID u) { lastActive.put(u, System.currentTimeMillis()); }

    /** 歩行・走行・水泳・飛行・エリトラの距離(ブロック)を数える。乗り物の上とテレポートは数えない。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(org.bukkit.event.player.PlayerMoveEvent e) {
        Location a = e.getFrom(), b = e.getTo();
        if (b == null) return;
        Player p = e.getPlayer();
        if (a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ()) {
            if (a.getYaw() != b.getYaw() || a.getPitch() != b.getPitch()) markActive(p.getUniqueId());
            return;
        }
        markActive(p.getUniqueId());
        if (!a.getWorld().equals(b.getWorld()) || p.isInsideVehicle()) return;
        World w = b.getWorld();
        if (!eligible(p, w)) return;
        double d = a.distance(b);
        if (d > 10) return; // 1 回の移動としては大きすぎる(瞬間移動の類)
        UUID u = p.getUniqueId();
        double t = moveFrac.merge(u, d, Double::sum);
        long whole = (long) t;
        if (whole <= 0) return;
        moveFrac.put(u, t - whole);
        pl.apply(u, Kind.MOVE, null, w.getName(), b.getBlockX(), b.getBlockY(), b.getBlockZ(), whole);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChatActive(io.papermc.paper.event.player.AsyncChatEvent e) { markActive(e.getPlayer().getUniqueId()); }

    Session session(UUID u) { return sessions.computeIfAbsent(u, k -> new Session()); }

    Session sessionOrNull(UUID u) { return sessions.get(u); }

    // ---- 選択範囲のパーティクル(棒を持っている本人にだけ見える) ----
    private static final double SHOW_RANGE = 48;
    private static final int MAX_POINTS_PER_EDGE = 40;

    void startPreview() {
        Bukkit.getScheduler().runTaskTimer(pl, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!isWand(p.getInventory().getItemInMainHand()) && !isWand(p.getInventory().getItemInOffHand())) continue;
                Sel sl = sels.get(p.getUniqueId());
                if (sl == null || !sl.world().equals(p.getWorld().getName())) continue;
                Particle.DustOptions edge = new Particle.DustOptions(Color.AQUA, 1.0f);
                if (sl.p1() != null && sl.p2() != null) {
                    box(p, Math.min(sl.p1()[0], sl.p2()[0]), Math.min(sl.p1()[1], sl.p2()[1]), Math.min(sl.p1()[2], sl.p2()[2]),
                            Math.max(sl.p1()[0], sl.p2()[0]) + 1, Math.max(sl.p1()[1], sl.p2()[1]) + 1, Math.max(sl.p1()[2], sl.p2()[2]) + 1, edge);
                }
                if (sl.p1() != null) box(p, sl.p1()[0], sl.p1()[1], sl.p1()[2], sl.p1()[0] + 1, sl.p1()[1] + 1, sl.p1()[2] + 1, new Particle.DustOptions(Color.LIME, 1.2f));
                if (sl.p2() != null) box(p, sl.p2()[0], sl.p2()[1], sl.p2()[2], sl.p2()[0] + 1, sl.p2()[1] + 1, sl.p2()[2] + 1, new Particle.DustOptions(Color.RED, 1.2f));
            }
        }, 10L, 10L);
    }

    private void box(Player p, double x1, double y1, double z1, double x2, double y2, double z2, Particle.DustOptions o) {
        double[] xs = {x1, x2}, ys = {y1, y2}, zs = {z1, z2};
        for (double y : ys) for (double z : zs) line(p, x1, y, z, x2, y, z, o);
        for (double x : xs) for (double z : zs) line(p, x, y1, z, x, y2, z, o);
        for (double x : xs) for (double y : ys) line(p, x, y, z1, x, y, z2, o);
    }

    private void line(Player p, double ax, double ay, double az, double bx, double by, double bz, Particle.DustOptions o) {
        double len = Math.abs(bx - ax) + Math.abs(by - ay) + Math.abs(bz - az);
        int n = (int) Math.min(MAX_POINTS_PER_EDGE, Math.max(1, Math.ceil(len / 0.5)));
        Location pl0 = p.getLocation();
        for (int i = 0; i <= n; i++) {
            double t = (double) i / n, x = ax + (bx - ax) * t, y = ay + (by - ay) * t, z = az + (bz - az) * t;
            double dx = x - pl0.getX(), dy = y - pl0.getY(), dz = z - pl0.getZ();
            if (dx * dx + dy * dy + dz * dz > SHOW_RANGE * SHOW_RANGE) continue;
            p.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, o);
        }
    }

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
        markActive(p.getUniqueId());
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
        markActive(p.getUniqueId());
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

    // ---- 死亡・キル ----
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(org.bukkit.event.entity.EntityDeathEvent e) {
        var v = e.getEntity();
        if (v instanceof Player p) pl.counters().add(Metric.global(Kind.DEATHS), p.getUniqueId(), 1);
        Player k = v.getKiller();
        if (k != null && k != v) pl.counters().add(Metric.global(Kind.KILLS), k.getUniqueId(), 1);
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
        if (who != null) count(who.getUniqueId(), Kind.PISTON, null, w.getName(), pb.getX(), pb.getY(), pb.getZ(), n);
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

    /** 棒は自分のインベントリ以外(チェスト・かまど・ホッパー等)へ入れられない。 */
    @EventHandler(ignoreCancelled = true)
    public void onWandClick(InventoryClickEvent e) {
        // 袋(バンドル)に入れて持ち出すのも止める。
        if ((isWand(e.getCursor()) && isBundle(e.getCurrentItem())) || (isWand(e.getCurrentItem()) && isBundle(e.getCursor()))) { e.setCancelled(true); return; }
        InventoryType t = e.getView().getTopInventory().getType();
        if (t == InventoryType.CRAFTING || t == InventoryType.PLAYER) return;
        boolean wand = isWand(e.getCursor()) || isWand(e.getCurrentItem());
        if (!wand && e.getClick() == ClickType.NUMBER_KEY && e.getHotbarButton() >= 0)
            wand = isWand(e.getWhoClicked().getInventory().getItem(e.getHotbarButton()));
        if (!wand && e.getClick() == ClickType.SWAP_OFFHAND) wand = isWand(e.getWhoClicked().getInventory().getItemInOffHand());
        if (wand) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onWandDrag(InventoryDragEvent e) {
        if (!isWand(e.getOldCursor())) return;
        int top = e.getView().getTopInventory().getSize();
        InventoryType t = e.getView().getTopInventory().getType();
        if (t == InventoryType.CRAFTING || t == InventoryType.PLAYER) return;
        for (int slot : e.getRawSlots()) if (slot < top) { e.setCancelled(true); return; }
    }

    @EventHandler(ignoreCancelled = true)
    public void onWandMove(InventoryMoveItemEvent e) {
        if (isWand(e.getItem())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onWandEntity(PlayerInteractEntityEvent e) {
        if (isWand(e.getPlayer().getInventory().getItem(e.getHand()))) e.setCancelled(true);
    }

    private static boolean isBundle(ItemStack it) { return it != null && it.getType().name().endsWith("BUNDLE"); }

    private boolean hasWand(ItemStack[] items) {
        for (ItemStack it : items) if (isWand(it)) return true;
        return false;
    }

    /** 棒は捨てると消える。 */
    @EventHandler(ignoreCancelled = true)
    public void onWandDrop(PlayerDropItemEvent e) {
        if (isWand(e.getItemDrop().getItemStack())) e.getItemDrop().remove();
    }

    @EventHandler
    public void onWandDeath(PlayerDeathEvent e) { e.getDrops().removeIf(this::isWand); }

    /** 棒は素材として使えない(作業台・金床・鍛冶台)。 */
    @EventHandler
    public void onWandCraft(PrepareItemCraftEvent e) {
        if (hasWand(e.getInventory().getMatrix())) e.getInventory().setResult(null);
    }

    @EventHandler
    public void onWandAnvil(PrepareAnvilEvent e) {
        if (hasWand(e.getInventory().getContents())) e.setResult(null);
    }

    @EventHandler
    public void onWandSmith(PrepareSmithingEvent e) {
        if (hasWand(e.getInventory().getContents())) e.setResult(null);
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
        pl.joined(e.getPlayer(), System.currentTimeMillis());
        sessions.put(e.getPlayer().getUniqueId(), new Session());
        markActive(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        states.remove(u);
        sels.remove(u);
        sessions.remove(u);
        moveFrac.remove(u);
        lastActive.remove(u);
        pl.live().quit(u);
    }
}
