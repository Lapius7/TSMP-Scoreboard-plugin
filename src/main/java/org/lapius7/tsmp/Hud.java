package org.lapius7.tsmp;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 手に持っているブロックの個数と、いるエリアの残り量を、アクションバーかボスバーに出す(個人設定)。 */
final class Hud implements Listener {
    private final TsmpPlugin pl;
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private org.bukkit.scheduler.BukkitTask task;

    Hud(TsmpPlugin pl) { this.pl = pl; }

    void start() { task = Bukkit.getScheduler().runTaskTimer(pl, this::tick, 20L, pl.cfg().hudInterval); }

    void stop() {
        if (task != null) task.cancel();
        task = null;
        for (var e : bars.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) p.hideBossBar(e.getValue());
        }
        bars.clear();
    }

    void restart() {
        stop();
        start();
    }

    /** off / actionbar / bossbar。 */
    String mode(UUID u) {
        String m = pl.pref(u, "hud");
        return m != null ? m : pl.cfg().hudDefault;
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String m = mode(p.getUniqueId());
            if (m.equals("off")) {
                clear(p);
                continue;
            }
            Component text = build(p);
            float frac = fraction(p);
            if (m.equals("bossbar")) {
                if (text == null) { clear(p); continue; }
                BossBar b = bars.get(p.getUniqueId());
                if (b == null) {
                    b = BossBar.bossBar(text, frac, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
                    bars.put(p.getUniqueId(), b);
                    p.showBossBar(b);
                } else {
                    b.name(text);
                    b.progress(frac);
                }
            } else {
                clear(p);
                if (text != null) p.sendActionBar(text);
            }
        }
    }

    private void clear(Player p) {
        BossBar b = bars.remove(p.getUniqueId());
        if (b != null) p.hideBossBar(b);
    }

    private Area areaOf(Player p) {
        var l = p.getLocation();
        Area[] as = pl.zonesAt(p.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        return as.length > 0 ? as[0] : null;
    }

    private float fraction(Player p) {
        Area a = areaOf(p);
        if (a == null) return 0f;
        return (float) Math.max(0, Math.min(1, pl.progress().info(a).pct() / 100.0));
    }

    /** 項目を指定しているときの設定(既定の手持ち・残り量表示なら null)。 */
    Edit.Layout layout(UUID u) {
        String t = pl.pref(u, "hud.items");
        if (t == null) return null;
        Items.Parsed ps = Items.parse(pl, t, 8);
        if (ps.items().isEmpty() || ps.bad() != null) return null;
        Edit.Layout lo = new Edit.Layout();
        lo.items = new java.util.ArrayList<>(ps.items());
        lo.mode = "self";
        return lo;
    }

    void saveLayout(UUID u, Edit.Layout lo) { pl.setPref(u, "hud.items", lo == null ? null : Items.join(lo.items)); }

    /** 表示するものが無ければ null。 */
    Component build(Player p) {
        Lang l = pl.lang();
        Edit.Layout cfg = layout(p.getUniqueId());
        if (cfg != null) {
            Component o = null;
            for (Items.Item it : cfg.items) {
                Metric m = it.spec().metric();
                Component seg = l.get("hud.item", Lang.p("label", it.shown()), Lang.p("value", pl.value(m.kind(), pl.counters().get(m, p.getUniqueId()))));
                o = o == null ? seg : o.append(l.get("hud.sep")).append(seg);
            }
            return o;
        }
        Component out = null;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType() != Material.AIR && hand.getType().isBlock()) {
            int inv = 0;
            for (ItemStack it : p.getInventory().getStorageContents()) if (it != null && it.getType() == hand.getType()) inv += it.getAmount();
            out = l.get("hud.held", Lang.c("item", Component.translatable(hand.getType().translationKey())),
                    Lang.p("held", hand.getAmount()), Lang.p("inv", inv));
        }
        Area a = areaOf(p);
        if (a != null) {
            Progress.Info pi = pl.progress().info(a);
            Component seg = l.get("hud.area", Lang.p("area", a.name()), Lang.p("remaining", pl.value(Kind.PLACE, pi.remaining())),
                    Lang.p("pct", String.format("%.1f", pi.pct())));
            out = out == null ? seg : out.append(l.get("hud.sep")).append(seg);
        }
        return out;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { bars.remove(e.getPlayer().getUniqueId()); }
}
