package org.lapius7.tsmp;

import org.bukkit.Material;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

final class Commands implements CommandExecutor, TabCompleter, org.bukkit.event.Listener {
    private final TsmpPlugin pl;

    Commands(TsmpPlugin pl) { this.pl = pl; }

    private Lang l() { return pl.lang(); }

    private static final List<String> SUBS = List.of("help", "me", "top", "block", "session", "sidebar", "hud", "zone", "project",
            "log", "board", "wand", "export", "import", "vars", "reload", "status");

    private static final List<String> SUBS_ALL = List.of("menu", "help", "me", "top", "block", "session", "sidebar", "hud", "zone", "project", "log", "board", "wand", "export", "import", "vars", "reload", "status", "admin");

    private boolean can(CommandSender s, String perm) { return s.hasPermission(perm); }

    private boolean need(CommandSender s, String perm) {
        if (s.hasPermission(perm)) return true;
        l().send(s, "no-permission");
        return false;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length == 0) { pl.menu().main(s); return true; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        String[] r = Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "help", "?" -> pl.ui().help(s, r);
            case "menu", "メニュー" -> pl.menu().main(s);
            case "admin", "管理" -> pl.menu().simple(s, "admin");
            case "ui-cancel" -> l().send(s, "ui.cancelled");
            case "me", "stats" -> { if (need(s, "tsmp.use")) me(s, r); }
            case "top" -> { if (need(s, "tsmp.use")) top(s, r); }
            case "block" -> { if (need(s, "tsmp.use")) block(s, r); }
            case "session" -> { if (need(s, "tsmp.use")) session(s, r); }
            case "sidebar", "sb" -> { if (need(s, "tsmp.use")) sidebar(s, r); }
            case "hud" -> { if (need(s, "tsmp.use")) hud(s, r); }
            case "zone" -> area(s, r);
            case "project" -> project(s, r);
            case "log" -> log(s, r);
            case "board" -> board(s, r);
            case "wand" -> {
                if (!need(s, "tsmp.area")) break;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); break; }
                p.getInventory().addItem(pl.collector().wandItem());
                l().send(s, "wand.given");
            }
            case "import", "取り込み" -> { if (need(s, "tsmp.import")) pl.importer().run(s, r); }
            case "export" -> { if (need(s, "tsmp.export")) export(s, r); }
            case "vars", "placeholders" -> { if (need(s, "tsmp.use")) vars(s, r); }
            case "reload" -> {
                if (!need(s, "tsmp.reload")) break;
                pl.reload();
                l().send(s, "reloaded");
            }
            case "status" -> { if (need(s, "tsmp.reload")) status(s); }
            default -> pl.menu().unknown(s, a[0], SUBS_ALL);
        }
        return true;
    }

    // ---------- ランキング ----------
    private void top(CommandSender s, String[] a) {
        if (a.length == 0) { pl.menu().simple(s, "top"); return; }
        Spec sp = pl.resolve(a[0]);
        if (sp == null) {
            Material bm = Material.matchMaterial(a[0]);
            if (bm != null && bm.isBlock()) sp = pl.resolve((a.length > 1 && Kind.of(a[1]) == Kind.PLACE ? "placed." : "block.") + bm.name());
        }
        if (sp == null) { pl.badSpec(s, a[0]); return; }
        showTop(s, sp, a.length > 1 ? num(a[1], 1) : 1);
    }

    private void showTop(CommandSender s, Spec sp, int page) {
        var rank = pl.ranking(sp.metric());
        int per = pl.cfg().topSize;
        int pages = Math.max(1, (rank.size() + per - 1) / per);
        page = Math.max(1, Math.min(page, pages));
        l().send(s, "top.header", Lang.p("label", sp.label()), Lang.p("page", page), Lang.p("pages", pages));
        if (rank.isEmpty()) {
            l().send(s, "top.empty");
            pl.ui().next(s, pl.ui().button("ui.b-help", "/tsmp help top", true));
        }
        for (int i = (page - 1) * per; i < Math.min(rank.size(), page * per); i++) {
            var e = rank.get(i);
            String nm = pl.nameOf(e.uuid());
            boolean me = s instanceof Player p && p.getUniqueId().equals(e.uuid());
            l().send(s, me ? "top.row-me" : "top.row", Lang.p("rank", i + 1), Lang.c("name", pl.ui().link(nm, "/tsmp me " + nm)),
                    Lang.c("value", pl.colored(sp.metric().kind(), e.value())));
        }
        if (s instanceof Player p) {
            int r = pl.rankOf(sp.metric(), p.getUniqueId());
            if (r > 0) l().send(s, "top.self", Lang.p("rank", r), Lang.c("value", pl.colored(sp.metric().kind(), pl.valueOf(sp.metric(), p.getUniqueId()))));
        }
        pl.ui().pager(s, "/tsmp top " + sp.text(), page, pages);
    }

    private void block(CommandSender s, String[] a) {
        if (a.length == 0) { usage(s, "block"); return; }
        boolean placed = a.length > 1 && Kind.of(a[1]) == Kind.PLACE;
        Spec sp = pl.resolve((placed ? "placed." : "block.") + a[0]);
        if (sp == null) { l().send(s, "bad-block", Lang.p("block", a[0])); return; }
        showTop(s, sp, 1);
    }

    // ---------- 個人の統計 ----------
    private void me(CommandSender s, String[] a) {
        UUID u;
        if (a.length > 0) {
            u = pl.uuidOf(a[0]);
            if (u == null) { l().send(s, "no-player", Lang.p("name", a[0])); return; }
        } else if (s instanceof Player p) u = p.getUniqueId();
        else { l().send(s, "player-only"); return; }
        var cells = pl.counters().ofPlayer(u);
        l().send(s, "me.header", Lang.p("name", pl.nameOf(u)));
        for (Kind k : new Kind[]{Kind.BREAK, Kind.PLACE, Kind.LEVEL, Kind.MOVE, Kind.PLAYTIME, Kind.TIME, Kind.KILLS, Kind.DEATHS}) {
            long v = pl.counters().get(Metric.global(k), u);
            if (v == 0 && k != Kind.BREAK && k != Kind.PLACE && k != Kind.LEVEL) continue;
            int r = pl.counters().rank(Metric.global(k), u);
            l().send(s, "me.line", Lang.p("label", pl.kindLabel(k)), Lang.p("value", pl.value(k, v)), Lang.p("rank", r == 0 ? "-" : r));
        }
        for (Kind k : new Kind[]{Kind.BREAK, Kind.PLACE}) {
            var blocks = cells.stream().filter(x -> x.m.scope() == 'G' && x.m.kind() == k && !x.m.sub().equals(Metric.ALL))
                    .sorted((x, y) -> Long.compare(y.v.sum(), x.v.sum())).limit(5).toList();
            if (blocks.isEmpty()) continue;
            l().send(s, "me.blocks", Lang.p("label", pl.kindLabel(k)),
                    Lang.p("list", blocks.stream().map(x -> x.m.sub() + " " + pl.value(k, x.v.sum())).collect(Collectors.joining(", "))));
        }
        for (var x : cells) {
            if (x.m.scope() == 'A' && x.m.kind() != Kind.TIME) {
                Area ar = pl.areaById(x.m.sid());
                if (ar != null && ar.owner() == 0) l().send(s, "me.area", Lang.p("area", ar.name()), Lang.p("label", pl.kindLabel(x.m.kind())), Lang.p("value", pl.value(x.m.kind(), x.v.sum())));
            } else if (x.m.scope() == 'P' && x.m.kind() != Kind.TIME) {
                for (Project pr : pl.projects())
                    if (pr.id == x.m.sid()) l().send(s, "me.project", Lang.p("project", pr.name), Lang.p("label", pl.kindLabel(x.m.kind())), Lang.p("value", pl.value(x.m.kind(), x.v.sum())));
            }
        }
    }

    // ---------- セッション(今回の作業) ----------
    private void session(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
        Session ss = pl.session(p.getUniqueId());
        if (a.length > 0 && a[0].equalsIgnoreCase("reset")) {
            ss.reset();
            l().send(s, "session.reset");
            return;
        }
        l().send(s, "session.header", Lang.p("time", pl.dur(System.currentTimeMillis() - ss.start)),
                Lang.p("break", ss.total(0)), Lang.p("place", ss.total(1)));
        var es = new ArrayList<>(ss.blocks.entrySet());
        es.sort((x, y) -> Long.compare(y.getValue()[0] + y.getValue()[1], x.getValue()[0] + x.getValue()[1]));
        if (es.isEmpty()) l().send(s, "session.empty");
        for (int i = 0; i < Math.min(15, es.size()); i++)
            l().send(s, "session.row", Lang.p("block", es.get(i).getKey()), Lang.p("break", es.get(i).getValue()[0]), Lang.p("place", es.get(i).getValue()[1]));
    }

    // ---------- サイドバー / HUD(自分だけ) ----------
    /** 「項目,項目」を解釈する。だめなら理由を送って null。 */
    private List<Items.Item> parseItems(CommandSender s, String text) {
        Items.Parsed ps = Items.parse(pl, text, pl.cfg().maxItems);
        if (ps.bad() != null) { pl.badSpec(s, ps.bad()); return null; }
        if (ps.tooMany()) { l().send(s, "edit.too-many", Lang.p("max", pl.cfg().maxItems)); return null; }
        if (ps.items().isEmpty()) { pl.badSpec(s, ""); return null; }
        return ps.items();
    }

    /** 平易な言葉を内部の指定に直す(消す→off、今回→session)。 */
    private static String[] sidebarWords(String[] a) {
        String[] b = a.clone();
        switch (b[0]) {
            case "消す", "オフ", "非表示" -> b[0] = "off";
            case "今回", "今回の作業" -> b[0] = "session";
            case "表示", "オン" -> b[0] = "on";
            default -> { }
        }
        return b;
    }

    private void sidebar(CommandSender s, String[] a) {
        if (a.length > 0 && a[0].equalsIgnoreCase("all")) { sidebarAll(s, Arrays.copyOfRange(a, 1, a.length)); return; }
        if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
        if (!pl.cfg().sidebarEnabled) { l().send(s, "sidebar.disabled"); return; }
        if (a.length > 0 && a[0].equalsIgnoreCase("edit")) { sidebarEdit(p, Arrays.copyOfRange(a, 1, a.length)); return; }
        if (a.length == 0) { pl.menu().sidebar(s, false); return; }
        a = sidebarWords(a);
        UUID u = p.getUniqueId();
        var bc = pl.sidebar().broadcast();
        String cur = pl.pref(u, "sidebar");
        if (cur == null) cur = pl.cfg().sidebarDefault;
        boolean on = !cur.equalsIgnoreCase("off");
        boolean bcShown = bc != null && !pl.sidebar().hiddenBy(p);
        String want;
        if (a.length == 0) want = (on || bcShown) ? "off" : "mined";
        else want = a[0].toLowerCase(Locale.ROOT).equals("on") ? (on ? cur : "mined") : String.join(",", a);
        if (bcShown && want.equalsIgnoreCase("off")) {
            // 全員向けの表示中: 個人設定は書き換えず、この放送だけ隠す
            if (!pl.cfg().sidebarAllHide) { l().send(s, "sidebar.all-locked"); return; }
            pl.sidebar().setHidden(p, true);
            pl.sidebar().refresh(p);
            l().send(s, "sidebar.all-hidden");
            return;
        }
        boolean off = want.equalsIgnoreCase("off"), session = want.equalsIgnoreCase("session");
        String store = want.toLowerCase(Locale.ROOT);
        if (!off && !session) {
            var items = parseItems(s, want);
            if (items == null) return;
            store = Items.join(items);
        }
        if (bcShown && !off) {
            if (!pl.cfg().sidebarAllHide) { l().send(s, "sidebar.all-locked"); return; }
            pl.sidebar().setHidden(p, true);
        }
        pl.setPref(u, "sidebar", store);
        if (!off) { pl.setPref(u, "sidebar.title", null); pl.setPref(u, "sidebar.rows", null); pl.setPref(u, "sidebar.mode", null); }
        pl.sidebar().refresh(p);
        l().send(s, off ? "sidebar.off" : "sidebar.on", Lang.p("spec", store));
    }

    /** /tsmp sidebar edit <操作> ... (自分のサイドバーだけ) */
    private void sidebarEdit(Player p, String[] r) {
        if (r.length == 0) { usage(p, "sidebar-edit"); return; }
        Edit.Layout lo = pl.sidebar().personal(p.getUniqueId());
        if (lo == null) { lo = new Edit.Layout(); lo.rows = pl.cfg().sidebarRows; }
        if (!Edit.apply(pl, p, lo, Edit.Target.SIDEBAR, r)) return;
        pl.sidebar().savePersonal(p.getUniqueId(), lo);
        pl.sidebar().refresh(p);
        l().send(p, "edit.done", Lang.p("what", l().plain("ui.w-sidebar")), Lang.p("items", Items.join(lo.items)));
    }

    /** /tsmp sidebar all <項目,…> [タイトル] [world:<ワールド>] [zone:<ゾーン>] [rows:n] [mode:m] | edit ... | off */
    private void sidebarAll(CommandSender s, String[] a) {
        if (!need(s, "tsmp.sidebar.all")) return;
        if (!pl.cfg().sidebarEnabled) { l().send(s, "sidebar.disabled"); return; }
        if (a.length == 0) { pl.menu().sidebar(s, true); return; }
        a = sidebarWords(a);
        if (a[0].equalsIgnoreCase("off") || a[0].equalsIgnoreCase("stop")) {
            if (pl.sidebar().broadcast() == null) { l().send(s, "sidebar.all-none"); return; }
            pl.sidebar().stopBroadcast();
            l().send(s, "sidebar.all-stopped");
            if (pl.cfg().sidebarAllAnnounce) announceAll(s, "sidebar.all-announce-stop");
            return;
        }
        if (a[0].equalsIgnoreCase("edit")) {
            var b = pl.sidebar().broadcast();
            if (b == null) { l().send(s, "edit.no-broadcast"); return; }
            if (a.length < 2) { usage(s, "sidebar-all-edit"); return; }
            Items.Parsed ps = Items.parse(pl, b.spec(), 8);
            Edit.Layout lo = new Edit.Layout();
            lo.items = new ArrayList<>(ps.items());
            lo.title = b.title();
            lo.rows = b.rows();
            lo.mode = b.mode();
            if (!Edit.apply(pl, s, lo, Edit.Target.SIDEBAR, Arrays.copyOfRange(a, 1, a.length))) return;
            pl.sidebar().updateBroadcast(new Sidebar.Broadcast(b.id(), Items.join(lo.items), lo.title, lo.rows, b.world(), b.area(), b.by(), lo.mode));
            l().send(s, "edit.done", Lang.p("what", l().plain("ui.w-sidebar-all")), Lang.p("items", Items.join(lo.items)));
            return;
        }
        String specText = a[0];
        String stored = "session";
        if (!specText.equalsIgnoreCase("session")) {
            var items = parseItems(s, specText);
            if (items == null) return;
            stored = Items.join(items);
        }
        String world = null, area = null, mode = null;
        int rows = pl.cfg().sidebarRows;
        StringBuilder title = new StringBuilder();
        for (int i = 1; i < a.length; i++) {
            String t = a[i], lt = t.toLowerCase(Locale.ROOT);
            if (lt.startsWith("world:")) {
                world = t.substring(6);
                if (Bukkit.getWorld(world) == null) { l().send(s, "sidebar.all-bad-world", Lang.p("name", world), Lang.p("list", list(Bukkit.getWorlds().stream().map(org.bukkit.World::getName).toList()))); return; }
                world = Bukkit.getWorld(world).getName();
            } else if (lt.startsWith("zone:")) {
                Area x = pl.zone(t.substring(5));
                if (x == null) { l().send(s, "zone.not-found", Lang.p("name", t.substring(5)), Lang.p("list", list(areaNames()))); return; }
                area = x.name();
            } else if (lt.startsWith("rows:")) {
                if (!isPlainNum(t.substring(5)) || Integer.parseInt(t.substring(5)) < 1 || Integer.parseInt(t.substring(5)) > 14) { l().send(s, "sidebar.all-bad-rows"); return; }
                rows = Integer.parseInt(t.substring(5));
            } else if (lt.startsWith("mode:")) {
                mode = lt.substring(5);
                if (!Edit.Target.SIDEBAR.modes.contains(mode)) { l().send(s, "edit.bad-mode", Lang.p("mode", mode), Lang.p("modes", String.join(", ", Edit.Target.SIDEBAR.modes))); return; }
            } else {
                if (title.length() > 0) title.append(' ');
                title.append(t);
            }
        }
        var b = new Sidebar.Broadcast(System.currentTimeMillis(), stored, title.length() == 0 ? null : title.toString(), rows, world, area, s.getName(), mode);
        pl.sidebar().startBroadcast(b);
        l().send(s, "sidebar.all-started", Lang.p("spec", stored));
        if (pl.cfg().sidebarAllAnnounce) announceAll(s, "sidebar.all-announce-start");
    }

    private void announceAll(CommandSender by, String key) {
        for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(by)) l().send(o, key, Lang.p("by", by.getName()));
    }

    private void hud(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
        UUID u = p.getUniqueId();
        if (a.length == 0) { pl.menu().simple(s, "hud"); return; }
        if (a.length > 0 && a[0].equalsIgnoreCase("edit")) {
            String[] r = Arrays.copyOfRange(a, 1, a.length);
            if (r.length == 0) { usage(s, "hud-edit"); return; }
            if (r[0].equalsIgnoreCase("reset")) { pl.hud().saveLayout(u, null); l().send(s, "hud.reset"); return; }
            Edit.Layout lo = pl.hud().layout(u);
            if (lo == null) lo = new Edit.Layout();
            if (!Edit.apply(pl, s, lo, Edit.Target.HUD, r)) return;
            pl.hud().saveLayout(u, lo);
            if (pl.hud().mode(u).equals("off")) pl.setPref(u, "hud", "actionbar");
            l().send(s, "hud.set-items", Lang.p("items", Items.join(lo.items)));
            return;
        }
        String cur = pl.hud().mode(u);
        String want = a.length == 0 ? (cur.equals("off") ? "actionbar" : "off") : a[0].toLowerCase(Locale.ROOT);
        if (want.equals("on")) want = "actionbar";
        if (!List.of("off", "actionbar", "bossbar").contains(want)) { usage(s, "hud"); return; }
        pl.setPref(u, "hud", want);
        l().send(s, "hud." + want);
    }

    // ---------- エリア ----------
    private String zsub = "info", psub = "info";

    private void area(CommandSender s, String[] a) {
        if (a.length == 0) { pl.menu().simple(s, "zone"); return; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        zsub = sub.equals("progress") ? "info" : sub.equals("remove") ? "delete" : sub.equals("here") ? "inside" : sub;
        String[] r = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "list" -> {
                if (!need(s, "tsmp.use")) return;
                if (pl.zones().isEmpty()) {
                    l().send(s, "zone.none");
                    if (can(s, "tsmp.area")) pl.ui().next(s, pl.ui().button("ui.b-create-zone", "/tsmp zone create ", false));
                    return;
                }
                l().send(s, "zone.list-header", Lang.p("count", pl.zones().size()));
                for (Area x : pl.zones())
                    l().send(s, x.owner() == 0 ? "zone.list-row" : "zone.list-row-owned", Lang.p("owner", ownerName(x)), Lang.c("name", pl.ui().link(x.name(), "/tsmp zone info " + x.name())), Lang.p("type", pl.cfg().type(x.type()).label()),
                            Lang.p("world", x.world()), Lang.p("volume", pl.value(Kind.PLACE, x.volume())),
                            Lang.p("pct", String.format("%.1f", pl.progress().info(x).pct())));
            }
            case "types" -> {
                if (!need(s, "tsmp.use")) return;
                for (AreaType t : pl.cfg().types.values())
                    l().send(s, "zone.type-row", Lang.p("key", t.key()), Lang.p("label", t.label()),
                            Lang.p("count", t.count().stream().map(pl::kindLabel).collect(Collectors.joining("/"))),
                            Lang.p("progress", pl.kindLabel(t.progress())));
            }
            case "info", "progress" -> {
                if (!need(s, "tsmp.use")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                Progress.Info pi = pl.progress().info(x);
                l().send(s, "zone.info", Lang.p("name", x.name()), Lang.p("world", x.world()), Lang.p("type", pl.cfg().type(x.type()).label()),
                        Lang.p("from", x.x1() + "," + x.y1() + "," + x.z1()), Lang.p("to", x.x2() + "," + x.y2() + "," + x.z2()),
                        Lang.p("volume", pl.value(Kind.PLACE, x.volume())), Lang.p("by", x.createdBy()), Lang.p("at", pl.whenFull(x.createdAt())));
                l().send(s, "zone.progress", Lang.p("pct", String.format("%.1f", pi.pct())), Lang.p("done", pl.value(Kind.PLACE, pi.done())),
                        Lang.p("remaining", pl.value(Kind.PLACE, pi.remaining())));
                for (Kind k : new Kind[]{Kind.PLACE, Kind.BREAK, Kind.LEVEL}) {
                    Metric m = new Metric('A', x.id(), k, Metric.ALL);
                    l().send(s, "zone.total", Lang.p("label", pl.kindLabel(k)), Lang.p("value", pl.value(k, pl.counters().total(m))),
                            Lang.p("people", pl.counters().sorted(m).size()));
                }
            }
            case "stats" -> {
                if (!need(s, "tsmp.use")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                UUID u = r.length > 1 ? pl.uuidOf(r[1]) : (s instanceof Player p ? p.getUniqueId() : null);
                if (u == null) { l().send(s, "no-player", Lang.p("name", r.length > 1 ? r[1] : "-")); return; }
                l().send(s, "zone.stats-header", Lang.p("area", x.name()), Lang.p("name", pl.nameOf(u)));
                for (Kind k : new Kind[]{Kind.PLACE, Kind.BREAK, Kind.LEVEL, Kind.TIME}) {
                    Metric m = new Metric('A', x.id(), k, Metric.ALL);
                    int rk = pl.counters().rank(m, u);
                    l().send(s, "me.line", Lang.p("label", pl.kindLabel(k)), Lang.p("value", pl.value(k, pl.counters().get(m, u))), Lang.p("rank", rk == 0 ? "-" : rk));
                }
            }
            case "top" -> {
                if (!need(s, "tsmp.use")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                String k = r.length > 1 ? r[1] : "place";
                Spec sp = pl.resolve("zone." + x.name() + "." + k);
                if (sp == null) { pl.badSpec(s, "zone." + x.name() + "." + k); return; }
                showTop(s, sp, r.length > 2 ? num(r[2], 1) : 1);
            }
            case "inside", "here" -> {
                if (!need(s, "tsmp.use")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                Location lo = p.getLocation();
                Area[] as = pl.zonesAt(p.getWorld().getName(), lo.getBlockX(), lo.getBlockY(), lo.getBlockZ());
                if (as.length == 0) { l().send(s, "zone.outside"); return; }
                for (Area x : as) l().send(s, "zone.inside", Lang.p("name", x.name()), Lang.p("type", pl.cfg().type(x.type()).label()));
            }
            case "pos1", "pos2" -> {
                if (!need(s, "tsmp.area")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                pl.collector().setPos(p, sub.equals("pos1") ? 1 : 2, p.getLocation());
            }
            case "wand" -> {
                if (!need(s, "tsmp.area")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                p.getInventory().addItem(pl.collector().wandItem());
                l().send(s, "wand.given");
            }
            case "create" -> areaCreate(s, r);
            case "redefine" -> areaRedefine(s, r);
            case "type" -> {
                if (!need(s, "tsmp.area")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                if (r.length < 2 || !pl.cfg().types.containsKey(r[1].toLowerCase(Locale.ROOT))) { l().send(s, "zone.bad-type", Lang.p("type", r.length < 2 ? "-" : r[1])); return; }
                pl.putArea(x.withType(r[1].toLowerCase(Locale.ROOT)));
                l().send(s, "zone.type-set", Lang.p("name", x.name()), Lang.p("type", pl.cfg().type(r[1]).label()));
            }
            case "tp" -> {
                if (!need(s, "tsmp.area")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                Area x = needArea(s, r, 0);
                if (x == null) return;
                World w = Bukkit.getWorld(x.world());
                if (w == null) { l().send(s, "zone.no-world", Lang.p("world", x.world())); return; }
                int cx = (x.x1() + x.x2()) / 2, cz = (x.z1() + x.z2()) / 2;
                p.teleportAsync(new Location(w, cx + 0.5, x.y2() + 2, cz + 0.5));
            }
            case "reset" -> {
                if (!need(s, "tsmp.area")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { pl.ui().confirm(s, "/tsmp zone reset " + x.name() + " confirm"); return; }
                pl.clearScope('A', x.id());
                l().send(s, "zone.reset", Lang.p("name", x.name()));
            }
            case "delete", "remove" -> {
                if (!need(s, "tsmp.area")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { pl.ui().confirm(s, "/tsmp zone delete " + x.name() + " confirm"); return; }
                var detached = pl.removeArea(x);
                l().send(s, "zone.deleted", Lang.p("name", x.name()));
                for (Project dp : detached) l().send(s, "zone.detached", Lang.p("project", dp.name), Lang.p("name", x.name()));
            }
            default -> usage(s, "zone");
        }
    }

    /** 使い方の誤り: 見出し + 使えるサブコマンドの一覧(クリックで入力)+ 実在する名前での例。 */
    private void usage(CommandSender s, String key) { pl.ui().usage(s, key); }

    private String list(java.util.Collection<String> c) {
        return c.isEmpty() ? l().plain("spec.none") : c.stream().sorted(String.CASE_INSENSITIVE_ORDER).collect(Collectors.joining(", "));
    }

    private Area needArea(CommandSender s, String[] r, int i) {
        if (r.length <= i) { usage(s, "zone-" + zsub); return null; }
        Area x = pl.zone(r[i]);
        if (x == null) l().send(s, "zone.not-found", Lang.p("name", r[i]), Lang.p("list", list(areaNames())));
        return x;
    }

    private static boolean isNum(String s) {
        try { Integer.parseInt(s.replace("~", "0")); return true; } catch (NumberFormatException e) { return false; }
    }

    /** 引数の後ろ6個が数値なら [x1,y1,z1,x2,y2,z2] を返す。 */
    private int[] coords(String[] r, int from, Player p) {
        if (r.length < from + 6) return null;
        int[] o = new int[6];
        for (int i = 0; i < 6; i++) {
            String t = r[from + i];
            int base = p == null ? 0 : (i % 3 == 0 ? p.getLocation().getBlockX() : i % 3 == 1 ? p.getLocation().getBlockY() : p.getLocation().getBlockZ());
            try {
                if (t.startsWith("~")) o[i] = base + (t.length() == 1 ? 0 : Integer.parseInt(t.substring(1)));
                else o[i] = Integer.parseInt(t);
            } catch (NumberFormatException e) { return null; }
        }
        return o;
    }

    private void areaCreate(CommandSender s, String[] r) {
        if (!need(s, "tsmp.area")) return;
        if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
        if (r.length < 1) { usage(s, "zone-create"); return; }
        String name = r[0];
        if (!TsmpPlugin.NAME.matcher(name).matches()) { l().send(s, "bad-name"); return; }
        if (pl.area(name) != null) { l().send(s, "zone.exists", Lang.p("name", name)); return; }
        String type = "all";
        int idx = 1;
        if (r.length > 1 && !isNum(r[1])) {
            type = r[1].toLowerCase(Locale.ROOT);
            if (!pl.cfg().types.containsKey(type)) { l().send(s, "zone.bad-type", Lang.p("type", r[1])); return; }
            idx = 2;
        }
        int[] c = coords(r, idx, p);
        String world = p.getWorld().getName();
        if (c == null) {
            var sel = pl.collector().sel(p.getUniqueId());
            if (sel == null || sel.p1() == null || sel.p2() == null) { l().send(s, "zone.no-selection"); return; }
            world = sel.world();
            c = new int[]{sel.p1()[0], sel.p1()[1], sel.p1()[2], sel.p2()[0], sel.p2()[1], sel.p2()[2]};
        }
        Area x = Area.of(pl.newAreaId(), name, world, c[0], c[1], c[2], c[3], c[4], c[5], type, s.getName(), System.currentTimeMillis(), 0);
        pl.putArea(x);
        l().send(s, "zone.created", Lang.p("name", name), Lang.p("volume", pl.value(Kind.PLACE, x.volume())), Lang.p("type", pl.cfg().type(type).label()));
        pl.ui().next(s, pl.ui().button("ui.b-info", "/tsmp zone info " + name, true), pl.ui().button("ui.b-list", "/tsmp zone list", true));
    }

    private void areaRedefine(CommandSender s, String[] r) {
        if (!need(s, "tsmp.area")) return;
        if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
        Area x = needArea(s, r, 0);
        if (x == null) return;
        int[] c = coords(r, 1, p);
        String world = p.getWorld().getName();
        if (c == null) {
            var sel = pl.collector().sel(p.getUniqueId());
            if (sel == null || sel.p1() == null || sel.p2() == null) { l().send(s, "zone.no-selection"); return; }
            world = sel.world();
            c = new int[]{sel.p1()[0], sel.p1()[1], sel.p1()[2], sel.p2()[0], sel.p2()[1], sel.p2()[2]};
        }
        Area n = x.withBounds(world, c[0], c[1], c[2], c[3], c[4], c[5]);
        pl.putArea(n);
        l().send(s, "zone.redefined", Lang.p("name", x.name()), Lang.p("volume", pl.value(Kind.PLACE, n.volume())));
    }

    // ---------- プロジェクト ----------
    private String ownerName(Area x) {
        for (Project p : pl.projects()) if (p.id == x.owner()) return p.name;
        return "-";
    }

    /** 一覧・情報に出す「対象」の説明。 */
    private String scopeText(Project p) {
        if (p.all) return l().plain("project.all-areas");
        if (p.areaIds.length == 0) return l().plain("project.no-range-short");
        return l().str("project.ranges-count", "count", p.areaIds.length);
    }

    private void project(CommandSender s, String[] a) {
        if (a.length == 0) { pl.menu().project(s); return; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        psub = sub.equals("members") ? "report" : sub.equals("stop") ? "end" : sub.equals("remove") ? "delete" : sub;
        String[] r = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "list" -> {
                if (!need(s, "tsmp.use")) return;
                if (pl.projects().isEmpty()) {
                    l().send(s, "project.none");
                    if (can(s, "tsmp.project")) pl.ui().next(s, pl.ui().button("ui.b-create-project", "/tsmp project create ", false));
                    return;
                }
                pl.ui().heading(s, l().plain("ui.t-project-list"));
                for (Project p : pl.projects()) l().send(s, "project.list-row", Lang.c("name", pl.ui().link(p.name, "/tsmp project info " + p.name)), Lang.p("state", l().plain(stateKey(p))),
                        Lang.p("area", scopeText(p)),
                        Lang.p("since", p.created() ? "-" : pl.whenFull(p.startedAt)), Lang.p("people", pl.counters().sorted(new Metric('P', p.id, Kind.PLACE, Metric.ALL)).size()));
            }
            case "create" -> projectCreate(s, r);
            case "start" -> projectStart(s, r);
            case "area", "range", "areas" -> projectArea(s, r);
            case "end", "stop" -> {
                if (!need(s, "tsmp.project")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                if (!p.active()) { l().send(s, "project.not-active", Lang.p("name", p.name)); return; }
                p.endedAt = System.currentTimeMillis();
                pl.putProject(p);
                l().send(s, "project.ended", Lang.p("name", p.name), Lang.p("time", pl.dur(p.endedAt - p.startedAt)));
                pl.ui().next(s, pl.ui().button("ui.b-top", "/tsmp project top " + p.name + " place", true), pl.ui().button("ui.b-start", "/tsmp project start " + p.name, false));
            }
            case "reset" -> {
                if (!need(s, "tsmp.project")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { pl.ui().confirm(s, "/tsmp project reset " + p.name + " confirm"); return; }
                pl.clearScope('P', p.id);
                if (!p.created()) p.startedAt = System.currentTimeMillis();
                pl.putProject(p);
                l().send(s, "project.reset", Lang.p("name", p.name));
            }
            case "delete", "remove" -> {
                if (!need(s, "tsmp.project")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) {
                    l().send(s, "project.delete-warn", Lang.p("name", p.name), Lang.p("count", pl.rangesOf(p).stream().filter(x -> x.owner() == p.id).count()));
                    pl.ui().confirm(s, "/tsmp project delete " + p.name + " confirm");
                    return;
                }
                pl.removeProject(p);
                l().send(s, "project.deleted", Lang.p("name", p.name));
            }
            case "info" -> {
                if (!need(s, "tsmp.use")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                long end = p.active() ? System.currentTimeMillis() : p.endedAt;
                long began = p.created() ? end : p.startedAt;
                l().send(s, "project.info", Lang.p("name", p.name), Lang.p("state", l().plain(stateKey(p))),
                        Lang.p("area", scopeText(p)),
                        Lang.p("since", p.created() ? "-" : pl.whenFull(p.startedAt)), Lang.p("time", pl.dur(end - began)));
                if (p.active() && !p.counting()) l().send(s, "project.no-range", Lang.p("name", p.name));
                for (Kind k : new Kind[]{Kind.PLACE, Kind.BREAK, Kind.LEVEL}) {
                    Metric m = new Metric('P', p.id, k, Metric.ALL);
                    l().send(s, "zone.total", Lang.p("label", pl.kindLabel(k)), Lang.p("value", pl.value(k, pl.counters().total(m))), Lang.p("people", pl.counters().sorted(m).size()));
                }
            }
            case "top" -> {
                if (!need(s, "tsmp.use")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                Spec sp = pl.resolve("project." + p.name + "." + (r.length > 1 ? r[1] : "place"));
                if (sp == null) { pl.badSpec(s, "project." + p.name + "." + (r.length > 1 ? r[1] : "place")); return; }
                showTop(s, sp, r.length > 2 ? num(r[2], 1) : 1);
            }
            case "report", "members" -> {
                if (!need(s, "tsmp.use")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                report(s, p);
            }
            default -> usage(s, "project");
        }
    }

    private String stateKey(Project p) {
        return p.created() ? "project.state-created" : p.active() ? "project.state-active" : "project.state-ended";
    }

    /** /tsmp project create <名前> [ゾーン] [--all] : 作るだけ。まだ数えない。 */
    private void projectCreate(CommandSender s, String[] r) {
        if (!need(s, "tsmp.project")) return;
        if (r.length < 1) { usage(s, "project-create"); return; }
        String name = r[0];
        boolean all = false;
        String areaArg = null;
        for (int i = 1; i < r.length; i++) {
            if (r[i].equalsIgnoreCase("--all")) all = true;
            else if (areaArg == null) areaArg = r[i];
            else { usage(s, "project-create"); return; }
        }
        if (name.startsWith("--") || !TsmpPlugin.NAME.matcher(name).matches()) { l().send(s, "bad-name"); return; }
        Project ex = pl.project(name);
        if (ex != null) { l().send(s, "project.exists", Lang.p("name", ex.name)); return; }
        Area link = null;
        if (areaArg != null) {
            link = pl.zone(areaArg);
            if (link == null) { l().send(s, "zone.not-found", Lang.p("name", areaArg), Lang.p("list", list(areaNames()))); return; }
        }
        Project p = new Project(pl.newProjectId(), name, all, link == null ? new int[0] : new int[]{link.id()}, 0, 0);
        pl.putProject(p);
        l().send(s, "project.created", Lang.p("name", p.name), Lang.p("area", scopeText(p)));
        if (!p.counting()) {
            l().send(s, "project.created-next", Lang.p("name", p.name));
            pl.ui().next(s, pl.ui().button("ui.b-add-range", "/tsmp project area " + p.name + " add ", false), pl.ui().button("ui.b-start", "/tsmp project start " + p.name, false));
        }
        else l().send(s, "project.created-start", Lang.p("name", p.name));
    }

    /** /tsmp project start <名前> [--all] : 作成済みのプロジェクトを開始する(終了後の再開も)。 */
    private void projectStart(CommandSender s, String[] r) {
        if (!need(s, "tsmp.project")) return;
        if (r.length < 1) { usage(s, "project-start"); return; }
        String name = r[0];
        boolean all = false;
        for (int i = 1; i < r.length; i++) {
            if (r[i].equalsIgnoreCase("--all")) all = true;
            else { usage(s, "project-start"); return; }
        }
        Project ex = name.startsWith("--") ? null : pl.project(name);
        if (ex == null) {
            l().send(s, "project.start-missing", Lang.p("name", name), Lang.p("list", list(projectNames())));
            return;
        }
        if (ex.active()) { l().send(s, "project.already-active", Lang.p("name", ex.name)); return; }
        if (!all && !ex.all && ex.areaIds.length == 0) { l().send(s, "project.start-no-range", Lang.p("name", ex.name)); return; }
        if (all && !ex.all) ex.all = true;
        boolean resume = !ex.created();
        if (!resume) ex.startedAt = System.currentTimeMillis();
        ex.endedAt = 0;
        pl.putProject(ex);
        if (resume) l().send(s, "project.resumed", Lang.p("name", ex.name));
        else l().send(s, "project.started", Lang.p("name", ex.name), Lang.p("area", scopeText(ex)));
        pl.ui().next(s, pl.ui().button("ui.b-top", "/tsmp project top " + ex.name + " place", true), pl.ui().button("ui.b-end", "/tsmp project end " + ex.name, false), pl.ui().button("ui.b-info", "/tsmp project info " + ex.name, true));
    }

    /** /tsmp project area <プロジェクト> <add|link|remove|list|all> ... */
    private void projectArea(CommandSender s, String[] r) {
        if (r.length < 1) { usage(s, "project-area"); return; }
        Project p = pl.project(r[0]);
        if (p == null) { l().send(s, "project.not-found", Lang.p("name", r[0]), Lang.p("list", list(projectNames()))); return; }
        String sub = r.length > 1 ? r[1].toLowerCase(Locale.ROOT) : "list";
        String[] x = r.length > 2 ? Arrays.copyOfRange(r, 2, r.length) : new String[0];
        boolean edit = !sub.equals("list");
        if (!need(s, edit ? "tsmp.project" : "tsmp.use")) return;
        if (edit && !List.of("add", "link", "remove", "delete", "all").contains(sub)) { usage(s, "project-area"); return; }
        if (edit && p.endedAt != 0) { l().send(s, "project.ended-edit", Lang.p("name", p.name)); return; }
        switch (sub) {
            case "list" -> {
                var rs = pl.rangesOf(p);
                l().send(s, "project.range-header", Lang.p("name", p.name), Lang.p("count", rs.size()), Lang.p("total", pl.value(Kind.PLACE, rangeTotal(rs))), Lang.p("all", l().plain(p.all ? "project.all-on" : "project.all-off")));
                if (rs.isEmpty()) l().send(s, "project.no-range", Lang.p("name", p.name));
                int i = 1;
                for (Area a : rs)
                    l().send(s, "project.range-row", Lang.p("no", i++), Lang.p("type", pl.cfg().type(a.type()).label()), Lang.p("world", a.world()),
                            Lang.p("from", a.x1() + "," + a.y1() + "," + a.z1()), Lang.p("to", a.x2() + "," + a.y2() + "," + a.z2()),
                            Lang.p("volume", pl.value(Kind.PLACE, a.volume())), Lang.p("kind", a.owner() == p.id ? "" : l().str("project.range-kind-linked", "name", a.name())));
            }
            case "all" -> {
                String w = x.length > 0 ? x[0].toLowerCase(Locale.ROOT) : "";
                if (w.isEmpty()) { l().send(s, "project.all-state", Lang.p("name", p.name), Lang.p("state", l().plain(p.all ? "project.all-on" : "project.all-off"))); return; }
                if (!w.equals("on") && !w.equals("off")) { usage(s, "project-area"); return; }
                p.all = w.equals("on");
                pl.putProject(p);
                l().send(s, p.all ? "project.all-enabled" : "project.all-disabled", Lang.p("name", p.name));
                if (p.active() && !p.counting()) l().send(s, "project.no-range", Lang.p("name", p.name));
            }
            case "add" -> {
                if (!(s instanceof Player pp)) { l().send(s, "player-only"); return; }
                if (p.all) { l().send(s, "project.all-blocks", Lang.p("name", p.name)); return; }
                String type = "all";
                int idx = 0;
                if (x.length > 0 && !isNum(x[0])) {
                    type = x[0].toLowerCase(Locale.ROOT);
                    if (!pl.cfg().types.containsKey(type)) { l().send(s, "zone.bad-type", Lang.p("type", x[0])); return; }
                    idx = 1;
                }
                int[] c = coords(x, idx, pp);
                String world = pp.getWorld().getName();
                if (c == null) {
                    if (x.length > idx) { usage(s, "project-area-add"); return; }
                    var sel = pl.collector().sel(pp.getUniqueId());
                    if (sel == null || sel.p1() == null || sel.p2() == null) { l().send(s, "project.range-no-selection", Lang.p("name", p.name)); return; }
                    world = sel.world();
                    c = new int[]{sel.p1()[0], sel.p1()[1], sel.p1()[2], sel.p2()[0], sel.p2()[1], sel.p2()[2]};
                }
                Area na = Area.of(pl.newAreaId(), pl.newRangeName(p), world, c[0], c[1], c[2], c[3], c[4], c[5], type, s.getName(), System.currentTimeMillis(), p.id);
                Area clash = overlapping(p, na);
                if (clash != null) { l().send(s, "project.range-overlap", Lang.p("no", pl.rangesOf(p).indexOf(clash) + 1)); return; }
                pl.putArea(na);
                p.addArea(na.id());
                pl.putProject(p);
                var all = pl.rangesOf(p);
                l().send(s, "project.range-added", Lang.p("project", p.name), Lang.p("no", all.size()), Lang.p("volume", pl.value(Kind.PLACE, na.volume())),
                        Lang.p("count", all.size()), Lang.p("total", pl.value(Kind.PLACE, rangeTotal(all))));
                if (p.created()) pl.ui().next(s, pl.ui().button("ui.b-start", "/tsmp project start " + p.name, false), pl.ui().button("ui.b-add-range", "/tsmp project area " + p.name + " add ", false));
                else pl.ui().next(s, pl.ui().button("ui.b-list", "/tsmp project area " + p.name + " list", true));
            }
            case "link" -> {
                if (x.length < 1) { usage(s, "project-area-link"); return; }
                if (p.all) { l().send(s, "project.all-blocks", Lang.p("name", p.name)); return; }
                Area a = pl.zone(x[0]);
                if (a == null) { l().send(s, "zone.not-found", Lang.p("name", x[0]), Lang.p("list", list(areaNames()))); return; }
                if (p.has(a.id())) { l().send(s, "project.range-dup", Lang.p("name", a.name()), Lang.p("project", p.name)); return; }
                Area clash = overlapping(p, a);
                if (clash != null) { l().send(s, "project.range-overlap", Lang.p("no", pl.rangesOf(p).indexOf(clash) + 1)); return; }
                p.addArea(a.id());
                pl.putProject(p);
                l().send(s, "project.range-linked", Lang.p("project", p.name), Lang.p("name", a.name()));
            }
            case "remove", "delete" -> {
                if (x.length < 1) { usage(s, "project-area-remove"); return; }
                var rs = pl.rangesOf(p);
                if (!isPlainNum(x[0]) || Integer.parseInt(x[0]) < 1 || Integer.parseInt(x[0]) > rs.size()) {
                    l().send(s, "project.range-not-found", Lang.p("no", x[0]), Lang.p("project", p.name), Lang.p("count", rs.size()));
                    return;
                }
                int no = Integer.parseInt(x[0]);
                Area a = rs.get(no - 1);
                boolean own = a.owner() == p.id;
                if (x.length < 2 || !x[1].equalsIgnoreCase("confirm")) {
                    l().send(s, own ? "project.range-remove-warn" : "project.range-unlink-warn", Lang.p("no", no), Lang.p("name", a.name()));
                    pl.ui().confirm(s, "/tsmp project area " + p.name + " remove " + no + " confirm");
                    return;
                }
                if (own) pl.removeArea(a);
                else { p.removeArea(a.id()); pl.putProject(p); }
                l().send(s, "project.range-removed", Lang.p("project", p.name), Lang.p("no", no), Lang.p("count", pl.rangesOf(p).size()));
                if (p.active() && !p.counting()) l().send(s, "project.no-range", Lang.p("name", p.name));
            }
            default -> usage(s, "project-area");
        }
    }

    private static long rangeTotal(List<Area> rs) {
        long t = 0;
        for (Area a : rs) t += a.volume();
        return t;
    }

    private static boolean isPlainNum(String t) {
        try { Integer.parseInt(t); return true; } catch (NumberFormatException e) { return false; }
    }

    /** プロジェクトの既存の範囲と重なっていればその範囲(同じプロジェクト内は重ねない)。 */
    private Area overlapping(Project p, Area na) {
        for (Area o : pl.rangesOf(p)) {
            if (o.id() == na.id() || !o.world().equals(na.world())) continue;
            if (o.overlap(na.x1(), na.y1(), na.z1(), na.x2(), na.y2(), na.z2()) > 0) return o;
        }
        return null;
    }

    private void report(CommandSender s, Project p) {
        Map<UUID, long[]> m = new java.util.HashMap<>(); // place, break, level, time
        Kind[] ks = {Kind.PLACE, Kind.BREAK, Kind.LEVEL, Kind.TIME};
        for (int i = 0; i < ks.length; i++)
            for (var e : pl.counters().sorted(new Metric('P', p.id, ks[i], Metric.ALL))) m.computeIfAbsent(e.uuid(), k -> new long[4])[i] = e.value();
        l().send(s, "project.report-header", Lang.p("name", p.name), Lang.p("people", m.size()));
        long tp = 0, tb = 0;
        for (long[] v : m.values()) { tp += v[0]; tb += v[1]; }
        long sum = tp + tb;
        var rows = new ArrayList<>(m.entrySet());
        rows.sort((x, y) -> Long.compare(y.getValue()[0] + y.getValue()[1], x.getValue()[0] + x.getValue()[1]));
        if (rows.isEmpty()) l().send(s, "top.empty");
        for (int i = 0; i < Math.min(20, rows.size()); i++) {
            long[] v = rows.get(i).getValue();
            double share = sum == 0 ? 0 : (v[0] + v[1]) * 100.0 / sum;
            l().send(s, "project.report-row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(rows.get(i).getKey())),
                    Lang.p("place", v[0]), Lang.p("break", v[1]), Lang.p("level", v[2]), Lang.p("time", pl.dur(v[3])),
                    Lang.p("share", String.format("%.1f", share)));
        }
        l().send(s, "project.report-total", Lang.p("place", tp), Lang.p("break", tb));
    }

    private String areaName(int id) {
        Area x = pl.areaById(id);
        return x == null ? "?" : x.owner() == 0 ? x.name() : ownerName(x);
    }

    private Project needProject(CommandSender s, String[] r) {
        if (r.length < 1) { usage(s, "project-" + psub); return null; }
        Project p = pl.project(r[0]);
        if (p == null) l().send(s, "project.not-found", Lang.p("name", r[0]), Lang.p("list", list(projectNames())));
        return p;
    }

    // ---------- ログ・巻き戻し ----------
    private record Parsed(BlockLog.Filter f, String desc, int page) { }

    private Parsed parseFilter(CommandSender s, String[] r, boolean needScope) {
        UUID who = null;
        String world = null;
        int[] box = null;
        long since = 0;
        int page = 1;
        List<String> d = new ArrayList<>();
        boolean scoped = false;
        for (String t : r) {
            String k = t.length() > 2 && t.charAt(1) == ':' ? t.substring(0, 1).toLowerCase(Locale.ROOT) : "";
            String v = k.isEmpty() ? t : t.substring(2);
            switch (k) {
                case "p" -> {
                    who = pl.uuidOf(v);
                    if (who == null) { l().send(s, "no-player", Lang.p("name", v)); return null; }
                    scoped = true;
                    d.add("p:" + v);
                }
                case "z" -> {
                    Area x = pl.zone(v);
                    if (x == null) { l().send(s, "zone.not-found", Lang.p("name", v), Lang.p("list", list(areaNames()))); return null; }
                    world = x.world();
                    box = new int[]{x.x1(), x.y1(), x.z1(), x.x2(), x.y2(), x.z2()};
                    scoped = true;
                    d.add("z:" + x.name());
                }
                case "r" -> {
                    if (!(s instanceof Player pp)) { l().send(s, "player-only"); return null; }
                    int rad;
                    try { rad = Math.max(1, Math.min(500, Integer.parseInt(v))); } catch (NumberFormatException e) { l().send(s, "log.bad-filter", Lang.p("t", t)); return null; }
                    Location lo = pp.getLocation();
                    world = pp.getWorld().getName();
                    box = new int[]{lo.getBlockX() - rad, lo.getBlockY() - rad, lo.getBlockZ() - rad, lo.getBlockX() + rad, lo.getBlockY() + rad, lo.getBlockZ() + rad};
                    scoped = true;
                    d.add("r:" + rad);
                }
                case "t" -> {
                    long ms = parseDur(v);
                    if (ms <= 0) { l().send(s, "log.bad-filter", Lang.p("t", t)); return null; }
                    since = System.currentTimeMillis() - ms;
                    d.add("t:" + v);
                }
                default -> {
                    if (isNum(t)) page = num(t, 1);
                    else { l().send(s, "log.bad-filter", Lang.p("t", t)); return null; }
                }
            }
        }
        if (needScope && !scoped) { l().send(s, "log.need-scope"); usage(s, "log-lookup"); return null; }
        var f = new BlockLog.Filter(who, world, box == null ? 0 : box[0], box == null ? 0 : box[1], box == null ? 0 : box[2],
                box == null ? 0 : box[3], box == null ? 0 : box[4], box == null ? 0 : box[5], box != null, since, 0);
        return new Parsed(f, String.join(" ", d), page);
    }

    static long parseDur(String v) {
        if (v.length() < 2) return -1;
        try {
            long n = Long.parseLong(v.substring(0, v.length() - 1));
            return switch (Character.toLowerCase(v.charAt(v.length() - 1))) {
                case 's' -> n * 1000L;
                case 'm' -> n * 60_000L;
                case 'h' -> n * 3_600_000L;
                case 'd' -> n * 86_400_000L;
                default -> -1;
            };
        } catch (NumberFormatException e) { return -1; }
    }

    private void log(CommandSender s, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        String[] r = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "lookup", "search", "l" -> {
                if (!need(s, "tsmp.log")) return;
                Parsed p = parseFilter(s, r, true);
                if (p == null) return;
                pl.blockLog().flush();
                int per = 10;
                pl.blockLog().search(p.f(), per, (p.page() - 1) * per).whenComplete((rows, err) -> Bukkit.getScheduler().runTask(pl, () -> {
                    if (err != null) { l().send(s, "rollback.error", Lang.p("error", err.getMessage())); return; }
                    l().send(s, "log.header", Lang.p("page", p.page()), Lang.p("desc", p.desc()));
                    if (rows.isEmpty()) { l().send(s, "log.empty"); pl.ui().next(s, pl.ui().button("ui.b-help", "/tsmp help log", true)); }
                    for (var row : rows)
                        l().send(s, row.isBreak() ? "log.row-break" : "log.row-place", Lang.p("time", pl.when(row.ts())), Lang.c("name", pl.ui().link(pl.nameOf(row.uuid()), "/tsmp me " + pl.nameOf(row.uuid()))),
                                Lang.p("block", blockName(row.isBreak() ? row.oldData() : row.newData())),
                                Lang.p("pos", row.world() + " " + row.x() + "," + row.y() + "," + row.z()));
                    var keep = new ArrayList<String>();
                    for (int i = 0; i < r.length; i++) if (!(i == r.length - 1 && isPlainNum(r[i]))) keep.add(r[i]);
                    pl.ui().pager(s, "/tsmp log lookup " + String.join(" ", keep), p.page(), rows.size() >= per ? p.page() + 1 : p.page());
                }));
            }
            case "rollback", "rb" -> {
                if (!need(s, "tsmp.rollback")) return;
                Parsed p = parseFilter(s, r, true);
                if (p == null) return;
                pl.rollback().prepare(s, p.f(), p.desc());
            }
            case "confirm" -> { if (need(s, "tsmp.rollback")) pl.rollback().confirm(s); }
            case "cancel" -> { if (need(s, "tsmp.rollback")) pl.rollback().cancel(s); }
            case "stats" -> {
                if (!need(s, "tsmp.log")) return;
                pl.blockLog().count(new BlockLog.Filter(null, null, 0, 0, 0, 0, 0, 0, false, 0, 0)).whenComplete((n, err) -> Bukkit.getScheduler().runTask(pl, () ->
                        l().send(s, "log.stats", Lang.p("rows", err != null ? "?" : n), Lang.p("queued", pl.blockLog().queued()),
                                Lang.p("days", pl.cfg().logRetentionDays), Lang.p("max", pl.cfg().logMaxRows))));
            }
            default -> usage(s, "log");
        }
    }

    private static String blockName(String data) {
        String d = data.startsWith("minecraft:") ? data.substring(10) : data;
        int i = d.indexOf('[');
        return (i >= 0 ? d.substring(0, i) : d).toUpperCase(Locale.ROOT);
    }

    // ---------- ボード ----------
    private Boards.Board boardArg(CommandSender s, String[] r) { return boardArg(s, r, null); }

    private Boards.Board boardArg(CommandSender s, String[] r, String usageKey) {
        if (r.length == 0 && usageKey != null) { usage(s, usageKey); return null; }
        var b = r.length > 0 ? pl.boards().find(r[0]) : null;
        if (b == null) l().send(s, "board.not-found", Lang.p("name", r.length > 0 ? r[0] : "-"),
                Lang.p("list", list(pl.boards().list().stream().map(Boards.Board::name).toList())));
        return b;
    }

    private String boardPos(Boards.Board b) { return b.world() + " " + (int) b.x() + "," + (int) b.y() + "," + (int) b.z(); }

    private void board(CommandSender s, String[] a) {
        if (a.length == 0) { pl.menu().simple(s, "board"); return; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        String[] r = Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "list" -> {
                if (!need(s, "tsmp.use")) return;
                if (pl.boards().list().isEmpty()) {
                    l().send(s, "board.none");
                    if (can(s, "tsmp.board")) pl.ui().next(s, pl.ui().button("ui.b-create-board", "/tsmp board create ", false));
                    return;
                }
                pl.ui().heading(s, l().plain("ui.t-board-list"));
                l().send(s, "board.list-head");
                for (var b : pl.boards().list())
                    l().send(s, "board.list-row", Lang.c("name", pl.ui().link(b.name(), "/tsmp board info " + b.name(), "/tsmp board info " + b.name())),
                            Lang.p("items", b.spec()), Lang.p("mode", b.mode()), Lang.p("rows", b.rows()), Lang.p("pos", boardPos(b)));
            }
            case "info" -> {
                if (!need(s, "tsmp.use")) return;
                var b = boardArg(s, r, "board-info");
                if (b == null) return;
                pl.ui().heading(s, b.name());
                Items.Parsed ps = Items.parse(pl, b.spec(), 8);
                int i = 1;
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-items")), Lang.p("value", String.valueOf(ps.items().size())));
                for (var it : ps.items()) l().send(s, "board.info-item", Lang.p("no", i++), Lang.p("item", it.label() == null ? it.spec().text() : it.label() + "=" + it.spec().text()));
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-mode")), Lang.p("value", b.mode()));
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-rows")), Lang.p("value", b.rows()));
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-title")), Lang.p("value", b.title() == null ? l().plain("board.default") : b.title()));
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-interval")), Lang.p("value", b.interval() <= 0 ? l().plain("board.default") : l().str("board.secs", "n", b.interval())));
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-pos")), Lang.p("value", boardPos(b)));
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-scale")), Lang.p("value", b.scale()));
                l().send(s, "board.info-row", Lang.p("key", l().plain("board.k-bg")), Lang.p("value", b.bg()));
                if (can(s, "tsmp.board")) pl.ui().next(s, pl.ui().button("ui.b-edit", "/tsmp board edit " + b.name() + " ", false), pl.ui().button("ui.b-list", "/tsmp board list", true));
            }
            case "create" -> {
                if (!need(s, "tsmp.board")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                if (r.length < 2) { usage(s, "board-create"); return; }
                if (!TsmpPlugin.NAME.matcher(r[0]).matches()) { l().send(s, "bad-name"); return; }
                if (pl.boards().find(r[0]) != null) { l().send(s, "board.exists", Lang.p("name", r[0])); return; }
                var items = parseItems(s, r[1]);
                if (items == null) return;
                int rows = r.length > 2 ? Math.max(1, Math.min(20, num(r[2], 10))) : 10;
                Location lo = p.getLocation().add(0, 1.5, 0);
                String stored = Items.join(items);
                pl.boards().create(r[0], lo, stored, rows);
                pl.boards().refreshNow();
                l().send(s, "board.created", Lang.p("name", r[0]), Lang.p("items", stored));
                pl.ui().next(s, pl.ui().button("ui.b-edit", "/tsmp board edit " + r[0] + " ", false), pl.ui().button("ui.b-info", "/tsmp board info " + r[0], true));
            }
            case "edit" -> {
                if (!need(s, "tsmp.board")) return;
                var b = boardArg(s, r, "board-edit");
                if (b == null) return;
                String[] ops = Arrays.copyOfRange(r, 1, r.length);
                if (ops.length == 0) { usage(s, "board-edit"); return; }
                if (ops[0].equalsIgnoreCase("here")) {
                    if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                    pl.boards().put(b.withPos(p.getLocation().add(0, 1.5, 0)));
                    pl.boards().refreshNow();
                    l().send(s, "board.moved", Lang.p("name", b.name()));
                    return;
                }
                Edit.Layout lo = new Edit.Layout();
                lo.items = new ArrayList<>(Items.parse(pl, b.spec(), 8).items());
                lo.title = b.title(); lo.rows = b.rows(); lo.mode = b.mode();
                lo.interval = b.interval(); lo.scale = b.scale(); lo.bg = b.bg();
                if (!Edit.apply(pl, s, lo, Edit.Target.BOARD, ops)) return;
                var nb = b.withSpec(Items.join(lo.items)).withRows(lo.rows).withTitle(lo.title).withMode(lo.mode)
                        .withInterval(lo.interval).withScale(lo.scale).withBg(lo.bg);
                pl.boards().put(nb);
                pl.boards().refreshNow();
                l().send(s, "board.updated", Lang.p("name", b.name()), Lang.p("items", nb.spec()));
                pl.ui().next(s, pl.ui().button("ui.b-info", "/tsmp board info " + b.name(), true));
            }
            case "clone" -> {
                if (!need(s, "tsmp.board")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                var b = boardArg(s, r, "board-clone");
                if (b == null) return;
                if (r.length < 2) { usage(s, "board-clone"); return; }
                if (!TsmpPlugin.NAME.matcher(r[1]).matches()) { l().send(s, "bad-name"); return; }
                if (pl.boards().find(r[1]) != null) { l().send(s, "board.exists", Lang.p("name", r[1])); return; }
                pl.boards().clone(b, r[1], p.getLocation().add(0, 1.5, 0));
                pl.boards().refreshNow();
                l().send(s, "board.cloned", Lang.p("src", b.name()), Lang.p("name", r[1]));
            }
            case "remove", "delete" -> {
                if (!need(s, "tsmp.board")) return;
                var b = boardArg(s, r, "board-remove");
                if (b == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { pl.ui().confirm(s, "/tsmp board remove " + b.name() + " confirm"); return; }
                pl.boards().remove(b);
                l().send(s, "board.removed", Lang.p("name", b.name()));
            }
            case "move" -> {
                if (!need(s, "tsmp.board")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                var b = boardArg(s, r);
                if (b == null) return;
                pl.boards().put(b.withPos(p.getLocation().add(0, 1.5, 0)));
                pl.boards().refreshNow();
                l().send(s, "board.moved", Lang.p("name", b.name()));
            }
            case "set" -> {
                if (!need(s, "tsmp.board")) return;
                var b = boardArg(s, r);
                if (b == null) return;
                if (r.length < 2) { usage(s, "board-edit"); return; }
                var items = parseItems(s, r[1]);
                if (items == null) return;
                var nb = b.withSpec(Items.join(items));
                if (r.length > 2) nb = nb.withRows(Math.max(1, Math.min(20, num(r[2], b.rows()))));
                pl.boards().put(nb);
                pl.boards().refreshNow();
                l().send(s, "board.updated", Lang.p("name", b.name()), Lang.p("items", nb.spec()));
            }
            case "refresh" -> {
                if (!need(s, "tsmp.board")) return;
                pl.boards().refreshNow();
                l().send(s, "board.refreshed");
            }
            default -> usage(s, "board");
        }
    }

    // ---------- vars ----------
    private Vars varsObj;
    private Vars vars() { if (varsObj == null) varsObj = new Vars(pl); return varsObj; }

    private void vars(CommandSender s, String[] a) {
        List<String> args = new ArrayList<>(Arrays.asList(a));
        int page = 1;
        if (args.size() > 1 && Edit.isNum(args.get(args.size() - 1))) page = Integer.parseInt(args.remove(args.size() - 1));
        boolean csv = !args.isEmpty() && args.get(0).equalsIgnoreCase("export");
        if (csv) {
            if (!need(s, "tsmp.export")) return;
            args.remove(0);
        }
        UUID u = null;
        String playerArg = null;
        if (!args.isEmpty()) {
            String f = args.get(0);
            boolean grp = Vars.GROUPS.contains(f.toLowerCase(Locale.ROOT));
            UUID cand = grp ? null : pl.uuidOf(f);
            if (cand != null) { u = cand; playerArg = f; args.remove(0); }
        }
        if (u == null) {
            if (s instanceof Player p) u = p.getUniqueId();
            else { usage(s, "vars"); return; }
        }
        boolean self = s instanceof Player p && p.getUniqueId().equals(u);
        if (!self && !need(s, "tsmp.vars.others")) return;
        if (csv) { varsCsv(s, u); return; }
        String filter = args.isEmpty() ? null : args.get(0);
        if (filter != null && args.size() == 1 && page == 1 && Edit.isNum(filter)) { page = Integer.parseInt(filter); filter = null; }
        if (filter != null) {
            var v = vars().find(u, filter);
            if (v != null) { vars().detail(s, u, v); return; }
        }
        vars().list(s, u, self, playerArg, filter, page);
    }

    private void varsCsv(CommandSender s, UUID u) {
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String fname = "vars-" + pl.nameOf(u).replaceAll("[^A-Za-z0-9._-]", "_") + "-" + stamp + ".csv";
        Path out = pl.getDataFolder().toPath().resolve("exports").resolve(fname);
        List<String> lines = vars().csv(u);
        Bukkit.getScheduler().runTaskAsynchronously(pl, () -> {
            try {
                Files.createDirectories(out.getParent());
                Files.write(out, lines, StandardCharsets.UTF_8);
                Bukkit.getScheduler().runTask(pl, () -> l().send(s, "export.done", Lang.p("file", "exports/" + fname), Lang.p("rows", lines.size() - 1)));
            } catch (IOException e) {
                Bukkit.getScheduler().runTask(pl, () -> l().send(s, "rollback.error", Lang.p("error", e.getMessage())));
            }
        });
    }

    // ---------- CSV ----------
    private static String q(String v) { return '"' + v.replace("\"", "\"\"") + '"'; }

    private void export(CommandSender s, String[] a) {
        String what = a.length == 0 ? "all" : a[0];
        Spec sp = what.equalsIgnoreCase("all") ? null : pl.resolve(what);
        if (sp == null && !what.equalsIgnoreCase("all")) { pl.badSpec(s, what); return; }
        pl.store().flush(pl.counters().drainDirty());
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String fname = (sp == null ? "all" : sp.text().replaceAll("[^A-Za-z0-9._-]", "_")) + "-" + stamp + ".csv";
        Path out = pl.getDataFolder().toPath().resolve("exports").resolve(fname);
        // 集計のスナップショットはここ(メイン)で取り、書き出しだけ非同期にする
        List<String> lines = new ArrayList<>();
        if (sp == null) {
            lines.add("scope,scope_name,kind,sub,uuid,name,value");
            for (var e : pl.counters().raw().entrySet()) {
                Metric m = e.getKey();
                String sn = m.scope() == 'G' ? "" : m.scope() == 'A' ? areaName(m.sid()) : projName(m.sid());
                for (var c : e.getValue().values()) {
                    long v = c.v.sum();
                    if (v <= 0) continue;
                    lines.add(String.join(",", String.valueOf(m.scope()), q(sn), m.kind().key, q(m.sub()), c.u.toString(), q(pl.nameOf(c.u)), Long.toString(v)));
                }
            }
        } else {
            lines.add("rank,uuid,name,value");
            int i = 1;
            for (var e : pl.ranking(sp.metric()))
                lines.add(i++ + "," + e.uuid() + "," + q(pl.nameOf(e.uuid())) + "," + e.value());
        }
        Bukkit.getScheduler().runTaskAsynchronously(pl, () -> {
            try {
                Files.createDirectories(out.getParent());
                Files.write(out, lines, StandardCharsets.UTF_8);
                Bukkit.getScheduler().runTask(pl, () -> l().send(s, "export.done", Lang.p("file", "exports/" + fname), Lang.p("rows", lines.size() - 1)));
            } catch (IOException e) {
                Bukkit.getScheduler().runTask(pl, () -> l().send(s, "rollback.error", Lang.p("error", e.getMessage())));
            }
        });
    }

    private String projName(int id) {
        for (Project p : pl.projects()) if (p.id == id) return p.name;
        return "?";
    }

    private void status(CommandSender s) {
        l().send(s, "status", Lang.p("version", pl.getPluginMeta().getVersion()), Lang.p("areas", pl.zones().size()),
                Lang.p("projects", pl.projects().size()), Lang.p("active", pl.activeProjects().length),
                Lang.p("queued", pl.blockLog().queued()), Lang.p("dropped", pl.blockLog().dropped),
                Lang.p("ignored", pl.ignoredCount.get()), Lang.p("flush", pl.store().lastFlushRows()),
                Lang.p("boards", pl.boards().list().size()));
    }

    private static int num(String s, int def) {
        try { return Math.max(1, Integer.parseInt(s)); } catch (NumberFormatException e) { return def; }
    }

    // ---------- タブ補完 ----------
    /** 項目の補完に説明を付ける。説明の無い候補だけのときは、通常の補完に任せる。 */
    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onAsyncTab(com.destroystokyo.paper.event.server.AsyncTabCompleteEvent e) {
        if (!e.isCommand() || e.isHandled()) return;
        String b = e.getBuffer();
        String[] t = (b.startsWith("/") ? b.substring(1) : b).split(" ", -1);
        String root = t[0].toLowerCase(Locale.ROOT);
        if (root.startsWith("tsmp-scoreboard:")) root = root.substring(16);
        if (t.length < 3 || !(root.equals("tsmp") || root.equals("tsmpscore"))) return;
        if (!List.of("top", "sidebar", "sb", "hud", "board").contains(t[1].toLowerCase(Locale.ROOT))) return;
        List<com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion> out = new ArrayList<>();
        boolean any = false, op = opSlot(t);
        for (String x : onTabComplete(e.getSender(), null, root, Arrays.copyOfRange(t, 1, t.length))) {
            String d = op ? null : pl.describe(x.substring(Math.max(x.lastIndexOf(','), x.lastIndexOf('=')) + 1));
            any |= d != null;
            out.add(com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion.completion(x, d == null ? null : net.kyori.adventure.text.Component.text(d)));
        }
        if (!any) return;
        e.completions(out);
        e.setHandled(true);
    }

    /** 操作名を選ぶ位置か。操作の move に、項目の move(移動距離)の説明を付けないため。 */
    static boolean opSlot(String[] t) {
        int n = t.length;
        if (!t[1].equalsIgnoreCase("board")) return t[n - 2].equalsIgnoreCase("edit");
        return n == 3 || n == 5 && t[2].equalsIgnoreCase("edit");
    }

    private static final int TAB_MAX = 50;

    /** 前方一致を先に、続けて部分一致。重複は除き、多すぎるときは打ち切る。 */
    static List<String> f(Iterable<String> src, String pre) {
        String p = pre.toLowerCase(Locale.ROOT);
        java.util.LinkedHashSet<String> head = new java.util.LinkedHashSet<>(), mid = new java.util.LinkedHashSet<>();
        for (String x : src) {
            String lx = x.toLowerCase(Locale.ROOT);
            if (lx.startsWith(p)) head.add(x);
            else if (lx.contains(p)) mid.add(x);
        }
        List<String> o = new ArrayList<>(head);
        mid.removeAll(head);
        o.addAll(mid);
        return o.size() > TAB_MAX ? new ArrayList<>(o.subList(0, TAB_MAX)) : o;
    }

    private List<String> areaNames() { return pl.zones().stream().map(Area::name).toList(); }
    private List<String> standingNames() { return pl.zones().stream().filter(a -> a.owner() == 0).map(Area::name).toList(); }
    private List<String> projectNames() { return pl.projects().stream().map(p -> p.name).toList(); }
    private List<String> kindKeys() { return List.of("place", "break", "level", "move", "time"); }
    private static final List<String> PAGES = List.of("1", "2", "3");

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        if (a.length == 0) return List.of();
        if (a.length == 1) {
            List<String> subs = new ArrayList<>();
            for (String x : SUBS) {
                String perm = switch (x) {
                    case "wand" -> "tsmp.area";
                    case "export" -> "tsmp.export"; case "import" -> "tsmp.import";
                    case "reload", "status" -> "tsmp.reload";
                    case "log" -> "tsmp.log";
                    default -> "tsmp.use";
                };
                if (can(s, perm) || (x.equals("log") && can(s, "tsmp.rollback"))) subs.add(x);
            }
            return f(subs, a[0]);
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        String cur = a[a.length - 1];
        int n = a.length - 1; // サブコマンドの後ろの何番目か(1始まり)
        switch (sub) {
            case "import" -> {
                if (!can(s, "tsmp.import")) return List.of();
                if (n == 1) return f(List.of("plan", "vanilla", "confirm", "cancel", "undo", "status"), cur);
                if (n == 2 && a[1].equalsIgnoreCase("undo")) return f(List.of("plan", "vanilla"), cur);
                if (n == 2 && (a[1].equalsIgnoreCase("plan"))) return f(List.of("--before"), cur);
                return List.of();
            }
            case "help", "?" -> { return n == 1 && can(s, "tsmp.use") ? f(PAGES, cur) : List.of(); }
            case "me", "stats" -> { return n == 1 && can(s, "tsmp.use") ? f(pl.knownNames(), cur) : List.of(); }
            case "top" -> {
                if (!can(s, "tsmp.use")) return List.of();
                return n == 1 ? f(pl.specTab(cur), cur) : n == 2 ? f(PAGES, cur) : List.of();
            }
            case "block" -> {
                if (!can(s, "tsmp.use")) return List.of();
                if (n == 1) return f(pl.allBlocks().stream().map(x -> x.toLowerCase(Locale.ROOT)).toList(), cur);
                return n == 2 ? f(List.of("mined", "placed"), cur) : List.of();
            }
            case "session" -> { return n == 1 && can(s, "tsmp.use") ? f(List.of("reset"), cur) : List.of(); }
            case "vars", "placeholders" -> {
                if (!can(s, "tsmp.use")) return List.of();
                List<String> l = new ArrayList<>();
                if (n == 1) {
                    if (can(s, "tsmp.vars.others")) l.addAll(pl.knownNames());
                    if (can(s, "tsmp.export")) l.add("export");
                }
                if (n <= 2) {
                    l.addAll(Vars.GROUPS);
                    l.addAll(projectNames());
                    l.addAll(areaNames());
                    l.add("block.*");
                    UUID me = s instanceof Player p ? p.getUniqueId() : null;
                    if (me != null) l.addAll(vars().names(me));
                }
                return f(l.stream().distinct().toList(), cur);
            }
            case "sidebar", "sb" -> { return tabSidebar(s, a, n, cur); }
            case "hud" -> {
                if (!can(s, "tsmp.use")) return List.of();
                if (n == 1) return f(List.of("off", "on", "actionbar", "bossbar", "edit"), cur);
                return a[1].equalsIgnoreCase("edit") ? tabEdit(Edit.Target.HUD, a, 2, n, cur) : List.of();
            }
            case "zone" -> { return tabArea(s, a, n, cur); }
            case "project" -> { return tabProject(s, a, n, cur); }
            case "log" -> { return tabLog(s, a, n, cur); }
            case "board" -> { return tabBoard(s, a, n, cur); }
            case "export" -> {
                if (n != 1 || !can(s, "tsmp.export")) return List.of();
                List<String> l = new ArrayList<>(List.of("all"));
                l.addAll(pl.specTab(cur));
                return f(l, cur);
            }
            default -> { return List.of(); }
        }
    }

    private List<String> tabSidebar(CommandSender s, String[] a, int n, String cur) {
        if (!can(s, "tsmp.use")) return List.of();
        boolean all = can(s, "tsmp.sidebar.all");
        if (n == 1) {
            List<String> l = new ArrayList<>(List.of("off", "on", "session", "edit"));
            if (all) l.add("all");
            l.addAll(tabItems(cur));
            return f(l, cur);
        }
        if (a[1].equalsIgnoreCase("edit")) return tabEdit(Edit.Target.SIDEBAR, a, 2, n, cur);
        if (!a[1].equalsIgnoreCase("all") || !all) return List.of();
        if (n == 2) {
            List<String> l = new ArrayList<>(List.of("off", "session", "edit"));
            l.addAll(tabItems(cur));
            return f(l, cur);
        }
        if (a[2].equalsIgnoreCase("edit")) return tabEdit(Edit.Target.SIDEBAR, a, 3, n, cur);
        if (a[2].equalsIgnoreCase("off")) return List.of();
        String lc = cur.toLowerCase(Locale.ROOT);
        if (lc.startsWith("world:")) return f(Bukkit.getWorlds().stream().map(w -> "world:" + w.getName()).toList(), cur);
        if (lc.startsWith("zone:")) return f(areaNames().stream().map(x -> "zone:" + x).toList(), cur);
        if (lc.startsWith("rows:")) return f(List.of("rows:5", "rows:10", "rows:14"), cur);
        if (lc.startsWith("mode:")) return f(Edit.Target.SIDEBAR.modes.stream().map(x -> "mode:" + x).toList(), cur);
        List<String> l = new ArrayList<>();
        String joined = String.join(" ", a).toLowerCase(Locale.ROOT);
        if (!joined.contains(" world:")) l.add("world:");
        if (!joined.contains(" zone:")) l.add("zone:");
        if (!joined.contains(" rows:")) l.add("rows:");
        if (!joined.contains(" mode:")) l.add("mode:");
        if (n == 3) l.add("<title>");
        return f(l, cur);
    }

    private List<String> tabArea(CommandSender s, String[] a, int n, String cur) {
        boolean edit = can(s, "tsmp.area");
        if (n == 1) {
            if (!can(s, "tsmp.use") && !edit) return List.of();
            List<String> l = new ArrayList<>();
            if (can(s, "tsmp.use")) l.addAll(List.of("list", "info", "stats", "top", "progress", "inside", "types"));
            if (edit) l.addAll(List.of("create", "redefine", "type", "delete", "reset", "tp", "pos1", "pos2", "wand"));
            return f(l, cur);
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        boolean write = List.of("create", "redefine", "type", "delete", "remove", "reset", "tp", "pos1", "pos2", "wand").contains(sub);
        if (write ? !edit : !can(s, "tsmp.use")) return List.of();
        switch (sub) {
            case "info", "progress", "tp" -> { return n == 2 ? f(areaNames(), cur) : List.of(); }
            case "stats" -> {
                if (n == 2) return f(areaNames(), cur);
                return n == 3 ? f(pl.knownNames(), cur) : List.of();
            }
            case "top" -> {
                if (n == 2) return f(areaNames(), cur);
                if (n == 3) return f(kindKeys(), cur);
                return n == 4 ? f(PAGES, cur) : List.of();
            }
            case "type" -> {
                if (n == 2) return f(areaNames(), cur);
                return n == 3 ? f(pl.cfg().types.keySet(), cur) : List.of();
            }
            case "delete", "remove", "reset" -> {
                if (n == 2) return f(sub.equals("reset") ? areaNames() : standingNames(), cur);
                return n == 3 ? f(List.of("confirm"), cur) : List.of();
            }
            case "redefine" -> {
                if (n == 2) return f(standingNames(), cur);
                return n <= 7 ? f(List.of("~"), cur) : List.of();
            }
            case "create" -> {
                if (n == 2) return f(List.of("<name>"), cur);
                if (n == 3) {
                    List<String> l = new ArrayList<>(pl.cfg().types.keySet());
                    l.add("~");
                    return f(l, cur);
                }
                return n <= 9 ? f(List.of("~"), cur) : List.of();
            }
            default -> { return List.of(); }
        }
    }

    private List<String> tabProject(CommandSender s, String[] a, int n, String cur) {
        boolean edit = can(s, "tsmp.project");
        if (n == 1) {
            List<String> l = new ArrayList<>();
            if (can(s, "tsmp.use")) l.addAll(List.of("list", "info", "top", "report"));
            if (edit) l.addAll(List.of("create", "start", "area", "end", "reset", "delete"));
            return f(l, cur);
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        boolean write = List.of("create", "start", "area", "range", "areas", "end", "stop", "reset", "delete", "remove").contains(sub);
        if (write ? !edit : !can(s, "tsmp.use")) return List.of();
        switch (sub) {
            case "create" -> {
                if (n == 2) return f(List.of("<new-name>"), cur);
                List<String> l = new ArrayList<>();
                if (!List.of(a).contains("--all")) l.add("--all");
                boolean linked = a.length > 3 && Arrays.stream(a, 3, a.length - 1).anyMatch(x -> !x.startsWith("--"));
                if (!linked) l.addAll(standingNames());
                return f(l, cur);
            }
            case "start" -> {
                if (n == 2) return f(pl.projects().stream().filter(x -> !x.active()).map(x -> x.name).toList(), cur);
                return n == 3 ? f(List.of("--all"), cur) : List.of();
            }
            case "area", "range", "areas" -> { return tabProjectArea(s, a, n, cur); }
            case "top" -> {
                if (n == 2) return f(projectNames(), cur);
                if (n == 3) return f(kindKeys(), cur);
                return n == 4 ? f(PAGES, cur) : List.of();
            }
            case "reset", "delete", "remove" -> {
                if (n == 2) return f(projectNames(), cur);
                return n == 3 ? f(List.of("confirm"), cur) : List.of();
            }
            case "info", "report", "members", "end", "stop" -> { return n == 2 ? f(projectNames(), cur) : List.of(); }
            default -> { return List.of(); }
        }
    }

    private List<String> tabProjectArea(CommandSender s, String[] a, int n, String cur) {
        if (n == 2) return f(projectNames(), cur);
        Project p = pl.project(a[2]);
        if (n == 3) return f(List.of("list", "add", "link", "remove", "all"), cur);
        if (p == null) return List.of();
        String op = a[3].toLowerCase(Locale.ROOT);
        switch (op) {
            case "add" -> {
                if (n == 4) {
                    List<String> l = new ArrayList<>(pl.cfg().types.keySet());
                    l.add("~");
                    return f(l, cur);
                }
                return n <= 10 ? f(List.of("~"), cur) : List.of();
            }
            case "link" -> {
                if (n != 4) return List.of();
                return f(pl.zones().stream().filter(x -> x.owner() == 0 && !p.has(x.id())).map(Area::name).toList(), cur);
            }
            case "remove", "delete" -> {
                if (n == 4) {
                    List<String> l = new ArrayList<>();
                    for (int i = 1, sz = pl.rangesOf(p).size(); i <= sz; i++) l.add(Integer.toString(i));
                    return f(l, cur);
                }
                return n == 5 ? f(List.of("confirm"), cur) : List.of();
            }
            case "all" -> { return n == 4 ? f(List.of("on", "off"), cur) : List.of(); }
            default -> { return List.of(); }
        }
    }

    private List<String> tabLog(CommandSender s, String[] a, int n, String cur) {
        boolean look = can(s, "tsmp.log"), back = can(s, "tsmp.rollback");
        if (n == 1) {
            List<String> l = new ArrayList<>();
            if (look) l.addAll(List.of("lookup", "stats"));
            if (back) l.addAll(List.of("rollback", "confirm", "cancel"));
            return f(l, cur);
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        boolean isLook = List.of("lookup", "search", "l").contains(sub), isBack = List.of("rollback", "rb").contains(sub);
        if (!(isLook && look) && !(isBack && back)) return List.of();
        String lc = cur.toLowerCase(Locale.ROOT);
        if (lc.startsWith("p:")) return f(pl.knownNames().stream().map(x -> "p:" + x).toList(), cur);
        if (lc.startsWith("z:")) return f(areaNames().stream().map(x -> "z:" + x).toList(), cur);
        if (lc.startsWith("t:")) return f(List.of("t:30m", "t:1h", "t:6h", "t:1d", "t:7d"), cur);
        if (lc.startsWith("r:")) return f(List.of("r:10", "r:30", "r:100"), cur);
        List<String> l = new ArrayList<>();
        for (String k : List.of("p:", "z:", "t:", "r:")) {
            boolean used = Arrays.stream(a, 2, a.length - 1).anyMatch(x -> x.toLowerCase(Locale.ROOT).startsWith(k));
            if (!used) l.add(k);
        }
        if (isLook) l.addAll(PAGES);
        return f(l, cur);
    }

    private List<String> tabItems(String cur) {
        // 「a,b,c」の最後の項目だけ補完する
        int i = cur.lastIndexOf(',');
        String head = i < 0 ? "" : cur.substring(0, i + 1), tail = i < 0 ? cur : cur.substring(i + 1);
        List<String> out = new ArrayList<>();
        for (String c : f(pl.specTab(tail), tail)) out.add(head + c);
        return out;
    }

    private List<String> idx(Edit.Target t) {
        int m = t == Edit.Target.BOARD ? 20 : t == Edit.Target.SIDEBAR ? 14 : 1;
        List<String> l = new ArrayList<>();
        for (int i = 1; i <= m; i++) l.add(String.valueOf(i));
        return l;
    }

    private List<String> tabEdit(Edit.Target t, String[] a, int from, int n, String cur) {
        // a[from-1] までが「edit」。n は全体の位置
        int k = a.length - from - 1; // 操作名から数えた位置(0=操作名)
        if (k == 0) return f(new ArrayList<>(t.ops), cur);
        String op = a[from].toLowerCase(Locale.ROOT);
        switch (op) {
            case "items", "add" -> { return k == 1 ? tabItems(cur) : List.of(); }
            case "mode" -> { return k == 1 ? f(new ArrayList<>(t.modes), cur) : List.of(); }
            case "rows" -> { return k == 1 ? f(List.of("5", "10", "14"), cur) : List.of(); }
            case "interval" -> { return k == 1 ? f(List.of("0", "5", "10", "30"), cur) : List.of(); }
            case "scale" -> { return k == 1 ? f(List.of("0.5", "1", "1.5", "2"), cur) : List.of(); }
            case "bg" -> { return k == 1 ? f(List.of("0", "110", "255"), cur) : List.of(); }
            case "remove", "label" -> { return k == 1 ? f(idx(t), cur) : List.of(); }
            case "move" -> { return k <= 2 ? f(idx(t), cur) : List.of(); }
            case "title" -> { return List.of(); }
            default -> { return List.of(); }
        }
    }

    private List<String> tabBoard(CommandSender s, String[] a, int n, String cur) {
        boolean edit = can(s, "tsmp.board");
        if (n == 1) {
            List<String> l = new ArrayList<>();
            if (can(s, "tsmp.use")) l.addAll(List.of("list", "info"));
            if (edit) l.addAll(List.of("create", "edit", "clone", "remove", "move", "refresh"));
            return f(l, cur);
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        List<String> boards = pl.boards().list().stream().map(Boards.Board::name).toList();
        if (sub.equals("info")) return can(s, "tsmp.use") && n == 2 ? f(boards, cur) : List.of();
        if (!edit) return List.of();
        switch (sub) {
            case "create" -> {
                if (n == 2) return f(List.of("<name>"), cur);
                if (n == 3) return tabItems(cur);
                return n == 4 ? f(List.of("5", "10", "15", "20"), cur) : List.of();
            }
            case "edit" -> {
                if (n == 2) return f(boards, cur);
                if (n == 3) { return f(new ArrayList<>(Edit.Target.BOARD.ops), cur); }
                if (a[2].equalsIgnoreCase("here")) return List.of();
                return tabEdit(Edit.Target.BOARD, a, 3, n, cur);
            }
            case "clone" -> { return n == 2 ? f(boards, cur) : n == 3 ? f(List.of("<new-name>"), cur) : List.of(); }
            case "remove", "delete", "move" -> { return n == 2 ? f(boards, cur) : List.of(); }
            case "set" -> {
                if (n == 2) return f(boards, cur);
                if (n == 3) return tabItems(cur);
                return n == 4 ? f(List.of("5", "10", "15", "20"), cur) : List.of();
            }
            default -> { return List.of(); }
        }
    }
}
