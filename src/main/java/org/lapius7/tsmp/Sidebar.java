package org.lapius7.tsmp;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 本人にだけ見えるサイドバー。表示中のプレイヤーだけを一定間隔で更新する。 */
final class Sidebar implements Listener {
    private static final class View {
        Scoreboard sb;
        Objective obj;
        Scoreboard prev;
        final List<Component> text = new ArrayList<>();
        Component title;
    }

    private final TsmpPlugin pl;
    private final Map<UUID, View> views = new HashMap<>();
    private org.bukkit.scheduler.BukkitTask task;

    Sidebar(TsmpPlugin pl) { this.pl = pl; }

    void start() {
        if (!pl.cfg().sidebarEnabled) return;
        task = Bukkit.getScheduler().runTaskTimer(pl, this::tick, 20L, pl.cfg().sidebarInterval);
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    void stop() {
        if (task != null) task.cancel();
        task = null;
        for (UUID u : new ArrayList<>(views.keySet())) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) remove(p);
        }
        views.clear();
    }

    void restart() {
        stop();
        start();
    }

    boolean showing(Player p) { return views.containsKey(p.getUniqueId()); }

    /** プレイヤーの設定を読み直して反映する。 */
    void refresh(Player p) {
        String s = pl.pref(p.getUniqueId(), "sidebar");
        if (s == null) s = pl.cfg().sidebarDefault;
        if (s == null || s.equalsIgnoreCase("off") || !pl.cfg().sidebarEnabled) remove(p);
        else update(p, s);
    }

    private void tick() {
        for (UUID u : new ArrayList<>(views.keySet())) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) { views.remove(u); continue; }
            String s = pl.pref(u, "sidebar");
            if (s == null) s = pl.cfg().sidebarDefault;
            update(p, s);
        }
    }

    void remove(Player p) {
        View v = views.remove(p.getUniqueId());
        if (v == null) return;
        p.setScoreboard(v.prev != null ? v.prev : Bukkit.getScoreboardManager().getMainScoreboard());
    }

    private static String entry(int i) { return "§" + Character.forDigit(i, 16) + "§r"; }

    private void update(Player p, String specText) {
        Lang l = pl.lang();
        Component title;
        List<Component> lines = new ArrayList<>();
        int rows = pl.cfg().sidebarRows;
        UUID me = p.getUniqueId();
        if (specText.equalsIgnoreCase("session")) {
            Session ss = pl.session(me);
            title = l.get("sidebar.title", Lang.p("label", l.plain("label.session")));
            lines.add(l.get("sidebar.session-head", Lang.p("break", ss.total(0)), Lang.p("place", ss.total(1)),
                    Lang.p("time", pl.dur(System.currentTimeMillis() - ss.start))));
            List<Map.Entry<String, long[]>> es = new ArrayList<>(ss.blocks.entrySet());
            es.sort((a, b) -> Long.compare(b.getValue()[0] + b.getValue()[1], a.getValue()[0] + a.getValue()[1]));
            for (int i = 0; i < Math.min(rows, es.size()) && lines.size() < 14; i++) {
                var e = es.get(i);
                lines.add(l.get("sidebar.session-row", Lang.p("block", e.getKey()), Lang.p("break", e.getValue()[0]), Lang.p("place", e.getValue()[1])));
            }
        } else {
            Spec s = pl.resolve(specText);
            if (s == null) { pl.setPref(me, "sidebar", null); remove(p); return; }
            Metric m = s.metric();
            title = l.get("sidebar.title", Lang.p("label", s.label()));
            Area pa = null;
            if (m.scope() == 'A') pa = pl.areaById(m.sid());
            else if (m.scope() == 'P') for (Project pr : pl.projects()) if (pr.id == m.sid() && pr.areaId != 0) pa = pl.areaById(pr.areaId);
            int extras = 1 + (pa != null ? 2 : 0);
            var rank = pl.ranking(m);
            int n = Math.min(Math.min(rows, 15 - extras), rank.size());
            for (int i = 0; i < n; i++) {
                var e = rank.get(i);
                lines.add(l.get("sidebar.row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(e.uuid())),
                        Lang.p("value", pl.value(m.kind(), e.value()))));
            }
            int r = pl.counters().rank(m, me);
            long mine = pl.counters().get(m, me);
            lines.add(r == 0 ? l.get("sidebar.self-none") : l.get("sidebar.self", Lang.p("value", pl.value(m.kind(), mine)), Lang.p("rank", r)));
            if (pa != null) {
                Progress.Info pi = pl.progress().info(pa);
                lines.add(l.get("sidebar.progress", Lang.p("area", pa.name()), Lang.p("pct", String.format("%.1f", pi.pct())),
                        Lang.p("remaining", pl.value(Kind.PLACE, pi.remaining()))));
                lines.add(pi.etaMs() < 0 ? l.get("sidebar.eta-unknown") : l.get("sidebar.eta", Lang.p("eta", pl.dur(pi.etaMs()))));
            }
        }
        render(p, title, lines);
    }

    private void render(Player p, Component title, List<Component> lines) {
        View v = views.get(p.getUniqueId());
        if (v == null) {
            v = new View();
            v.prev = p.getScoreboard();
            v.sb = Bukkit.getScoreboardManager().getNewScoreboard();
            v.obj = v.sb.registerNewObjective("tsmp", "dummy", title);
            v.obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            v.obj.numberFormat(NumberFormat.blank());
            views.put(p.getUniqueId(), v);
            p.setScoreboard(v.sb);
        }
        if (!title.equals(v.title)) {
            v.obj.displayName(title);
            v.title = title;
        }
        int total = lines.size();
        for (int i = 0; i < total; i++) {
            Team t = v.sb.getTeam("l" + i);
            if (t == null) {
                t = v.sb.registerNewTeam("l" + i);
                t.addEntry(entry(i));
            }
            if (i >= v.text.size() || !lines.get(i).equals(v.text.get(i))) t.prefix(lines.get(i));
            v.obj.getScore(entry(i)).setScore(total - i);
        }
        for (int i = total; i < v.text.size(); i++) v.sb.resetScores(entry(i));
        v.text.clear();
        v.text.addAll(lines);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { Bukkit.getScheduler().runTask(pl, () -> refresh(e.getPlayer())); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { views.remove(e.getPlayer().getUniqueId()); }
}
