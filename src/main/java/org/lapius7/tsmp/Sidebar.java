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

    /** 全員向けサイドバー。id は開始時刻(個人の「隠す」はこの id に紐づく)。 */
    record Broadcast(long id, String spec, String title, int rows, String world, String area, String by, String mode) {
        String encode() {
            return String.join("\t", Long.toString(id), spec, nz(title), Integer.toString(rows), nz(world), nz(area), nz(by), nz(mode));
        }

        static Broadcast decode(String t) {
            if (t == null) return null;
            String[] p = t.split("\t", -1);
            if (p.length < 7) return null;
            try {
                if (p[1].startsWith("area.")) p[1] = "zone." + p[1].substring(5); // 0.3.0 で area→zone
                return new Broadcast(Long.parseLong(p[0]), p[1], p[2].isEmpty() ? null : p[2], Integer.parseInt(p[3]),
                        p[4].isEmpty() ? null : p[4], p[5].isEmpty() ? null : p[5], p[6],
                        p.length > 7 && !p[7].isEmpty() ? p[7] : null);
            } catch (NumberFormatException e) { return null; }
        }

        private static String nz(String v) { return v == null ? "" : v; }
    }

    private static final String META = "sidebar.all";
    private volatile Broadcast bc;
    private final java.util.Set<UUID> hidden = java.util.concurrent.ConcurrentHashMap.newKeySet();

    Sidebar(TsmpPlugin pl) { this.pl = pl; }

    Broadcast broadcast() { return bc; }

    /** 全員向けを開始する(既にあれば置き換える)。 */
    void startBroadcast(Broadcast b) {
        bc = b;
        hidden.clear();
        if (pl.cfg().sidebarAllPersist) pl.store().saveMeta(META, b.encode());
        else pl.store().saveMeta(META, null);
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    /** 全員向けの設定だけ差し替える(「隠す」を選んだ人はそのまま)。 */
    void updateBroadcast(Broadcast b) {
        bc = b;
        if (pl.cfg().sidebarAllPersist) pl.store().saveMeta(META, b.encode());
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    /** 個人のサイドバー設定(項目が無ければ null)。 */
    Edit.Layout personal(UUID u) {
        String s = pl.pref(u, "sidebar");
        if (s == null) s = pl.cfg().sidebarDefault;
        if (s == null || s.equalsIgnoreCase("off") || s.equalsIgnoreCase("session")) return null;
        Items.Parsed ps = Items.parse(pl, s, 8);
        if (ps.items().isEmpty() || ps.bad() != null) return null;
        Edit.Layout lo = new Edit.Layout();
        lo.items = new ArrayList<>(ps.items());
        lo.title = pl.pref(u, "sidebar.title");
        String r = pl.pref(u, "sidebar.rows");
        lo.rows = r != null && Edit.isNum(r) ? Integer.parseInt(r) : pl.cfg().sidebarRows;
        lo.mode = pl.pref(u, "sidebar.mode");
        return lo;
    }

    void savePersonal(UUID u, Edit.Layout lo) {
        pl.setPref(u, "sidebar", Items.join(lo.items));
        pl.setPref(u, "sidebar.title", lo.title);
        pl.setPref(u, "sidebar.rows", lo.rows == pl.cfg().sidebarRows ? null : Integer.toString(lo.rows));
        pl.setPref(u, "sidebar.mode", lo.mode);
    }

    /** 全員向けを終える。個人の状態に戻る。 */
    void stopBroadcast() {
        bc = null;
        hidden.clear();
        pl.store().saveMeta(META, null);
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    boolean hiddenBy(Player p) { return hidden.contains(p.getUniqueId()); }

    void setHidden(Player p, boolean h) {
        if (h) hidden.add(p.getUniqueId()); else hidden.remove(p.getUniqueId());
    }

    private void loadBroadcast() {
        bc = null;
        if (!pl.cfg().sidebarAllPersist) { pl.store().saveMeta(META, null); return; }
        try { bc = Broadcast.decode(pl.store().loadMeta(META)); } catch (Exception e) { pl.getLogger().warning("sidebar.all load: " + e.getMessage()); }
    }

    /** このプレイヤーに今出すべき全員向け(無ければ null)。 */
    private Broadcast activeFor(Player p) {
        Broadcast b = bc;
        if (b == null || hidden.contains(p.getUniqueId())) return null;
        if (b.world() != null && !p.getWorld().getName().equalsIgnoreCase(b.world())) return null;
        if (b.area() != null) {
            Area a = pl.area(b.area());
            if (a == null) return null;
            var l = p.getLocation();
            if (!a.world().equals(p.getWorld().getName()) || !a.contains(l.getBlockX(), l.getBlockY(), l.getBlockZ())) return null;
        }
        return b;
    }

    void start() {
        if (!pl.cfg().sidebarEnabled) return;
        loadBroadcast();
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
        if (!pl.cfg().sidebarEnabled) { remove(p); return; }
        Broadcast b = activeFor(p);
        if (b != null) { update(p, b.spec(), b.title(), b.rows(), b.mode()); return; }
        String s = pl.pref(p.getUniqueId(), "sidebar");
        if (s == null) s = pl.cfg().sidebarDefault;
        if (s == null || s.equalsIgnoreCase("off")) remove(p);
        else {
            String r = pl.pref(p.getUniqueId(), "sidebar.rows");
            update(p, s, pl.pref(p.getUniqueId(), "sidebar.title"), r != null && Edit.isNum(r) ? Integer.parseInt(r) : pl.cfg().sidebarRows,
                    pl.pref(p.getUniqueId(), "sidebar.mode"));
        }
    }

    private void tick() {
        if (bc != null) {
            for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
            return;
        }
        for (UUID u : new ArrayList<>(views.keySet())) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) { views.remove(u); continue; }
            refresh(p);
        }
    }

    void remove(Player p) {
        View v = views.remove(p.getUniqueId());
        if (v == null) return;
        p.setScoreboard(v.prev != null ? v.prev : Bukkit.getScoreboardManager().getMainScoreboard());
    }

    private static String entry(int i) { return "§" + Character.forDigit(i, 16) + "§r"; }

    private void update(Player p, String specText, String titleOverride, int rows, String mode) {
        Lang l = pl.lang();
        Component title;
        List<Component> lines = new ArrayList<>();
        UUID me = p.getUniqueId();
        if (specText.equalsIgnoreCase("session")) {
            Session ss = pl.session(me);
            title = l.get("sidebar.title", Lang.p("label", titleOverride != null ? titleOverride : l.plain("label.session")));
            lines.add(l.get("sidebar.session-head", Lang.p("break", ss.total(0)), Lang.p("place", ss.total(1)),
                    Lang.p("time", pl.dur(System.currentTimeMillis() - ss.start))));
            List<Map.Entry<String, long[]>> es = new ArrayList<>(ss.blocks.entrySet());
            es.sort((a, b) -> Long.compare(b.getValue()[0] + b.getValue()[1], a.getValue()[0] + a.getValue()[1]));
            for (int i = 0; i < Math.min(rows, es.size()) && lines.size() < 14; i++) {
                var e = es.get(i);
                lines.add(l.get("sidebar.session-row", Lang.p("block", e.getKey()), Lang.p("break", e.getValue()[0]), Lang.p("place", e.getValue()[1])));
            }
        } else {
            Items.Parsed ps = Items.parse(pl, specText, 8);
            if (ps.items().isEmpty() || ps.bad() != null) { pl.setPref(me, "sidebar", null); remove(p); return; }
            List<Items.Item> its = ps.items();
            boolean single = its.size() == 1 && its.get(0).label() == null && (mode == null || mode.equals("rank"));
            if (!single) {
                title = l.get("sidebar.title", Lang.p("label", titleOverride != null ? titleOverride : Items.labels(its)));
                if ("rank".equals(mode)) lines.addAll(Items.rankSections(pl, its, Math.max(1, Math.min(rows, (15 - its.size()) / its.size()))));
                else lines.addAll(Items.selfLines(pl, me, its));
                while (lines.size() > 15) lines.remove(lines.size() - 1);
                render(p, title, lines);
                return;
            }
            Spec s = its.get(0).spec();
            Metric m = s.metric();
            title = l.get("sidebar.title", Lang.p("label", titleOverride != null ? titleOverride : s.label()));
            Area pa = null;
            Project prj = null;
            if (m.scope() == 'A') pa = pl.areaById(m.sid());
            else if (m.scope() == 'P') for (Project pr : pl.projects()) if (pr.id == m.sid()) prj = pr;
            boolean prog = pa != null || (prj != null && !prj.all && prj.areaIds.length > 0);
            int extras = 1 + (prog ? 1 : 0);
            var rank = pl.ranking(m);
            int n = Math.min(Math.min(rows, 15 - extras), rank.size());
            for (int i = 0; i < n; i++) {
                var e = rank.get(i);
                lines.add(l.get("sidebar.row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(e.uuid())),
                        Lang.c("value", pl.colored(m.kind(), e.value()))));
            }
            int r = pl.rankOf(m, me);
            long mine = pl.valueOf(m, me);
            lines.add(r == 0 ? noRecord(m, prj, pa) : l.get("sidebar.self", Lang.c("value", pl.colored(m.kind(), mine)), Lang.p("rank", r)));
            if (prog) {
                String nm;
                Progress.Info pi;
                nm = pa != null ? pa.name() : prj.name;
                pi = pl.progress().forMetric(m, pa, prj);
                lines.add(l.get("sidebar.progress", Lang.p("area", nm), Lang.p("pct", String.format("%.1f", pi.pct())),
                        Lang.p("remaining", pl.value(Kind.PLACE, pi.remaining()))));
            }
        }
        render(p, title, lines);
    }

    /** 記録が無いとき、理由が分かるならその理由と次の操作を、分からなければ「記録なし」を返す。 */
    private Component noRecord(Metric m, Project prj, Area pa) {
        Lang l = pl.lang();
        if (m.live()) return l.get("sidebar.self-wait");
        if (m.kind() == Kind.DEATHS || m.kind() == Kind.KILLS) return l.get("sidebar.self-none-yet");
        if (m.scope() == 'P') {
            if (prj == null) return l.get("sidebar.why-gone");
            if (prj.created()) return l.get("sidebar.why-not-started", Lang.p("name", prj.name));
            if (!prj.active()) return l.get("sidebar.why-ended", Lang.p("name", prj.name));
            if (!prj.counting()) return l.get("sidebar.why-no-range", Lang.p("name", prj.name));
        } else if (m.scope() == 'G' && m.kind() == Kind.PISTON && !pl.cfg().piston) {
            return l.get("sidebar.why-move-off");
        }
        return l.get("sidebar.self-zero", Lang.p("label", pl.kindLabel(m.kind())));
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
