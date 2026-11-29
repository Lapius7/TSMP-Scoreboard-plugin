package org.lapius7.tsmp;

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

final class Commands implements CommandExecutor, TabCompleter {
    private final TsmpPlugin pl;

    Commands(TsmpPlugin pl) { this.pl = pl; }

    private Lang l() { return pl.lang(); }

    private static final List<String> SUBS = List.of("help", "me", "top", "block", "session", "sidebar", "hud", "area", "project",
            "log", "board", "wand", "export", "reload", "status");

    private boolean can(CommandSender s, String perm) { return s.hasPermission(perm); }

    private boolean need(CommandSender s, String perm) {
        if (s.hasPermission(perm)) return true;
        l().send(s, "no-permission");
        return false;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length == 0) { help(s, 1); return true; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        String[] r = Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "help", "?" -> help(s, r.length > 0 ? num(r[0], 1) : 1);
            case "me", "stats" -> { if (need(s, "tsmp.use")) me(s, r); }
            case "top" -> { if (need(s, "tsmp.use")) top(s, r); }
            case "block" -> { if (need(s, "tsmp.use")) block(s, r); }
            case "session" -> { if (need(s, "tsmp.use")) session(s, r); }
            case "sidebar", "sb" -> { if (need(s, "tsmp.use")) sidebar(s, r); }
            case "hud" -> { if (need(s, "tsmp.use")) hud(s, r); }
            case "area" -> area(s, r);
            case "project" -> project(s, r);
            case "log" -> log(s, r);
            case "board" -> board(s, r);
            case "wand" -> {
                if (!need(s, "tsmp.area")) break;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); break; }
                p.getInventory().addItem(pl.collector().wandItem());
                l().send(s, "wand.given");
            }
            case "export" -> { if (need(s, "tsmp.export")) export(s, r); }
            case "reload" -> {
                if (!need(s, "tsmp.reload")) break;
                pl.reload();
                l().send(s, "reloaded");
            }
            case "status" -> { if (need(s, "tsmp.reload")) status(s); }
            default -> l().send(s, "unknown", Lang.p("sub", a[0]));
        }
        return true;
    }

    // ---------- ヘルプ ----------
    private void help(CommandSender s, int page) {
        List<String> keys = new ArrayList<>();
        for (String k : l().raw("help.order").split(",")) {
            String perm = l().raw("help.perm." + k.trim());
            if (perm.startsWith("help.perm.") || s.hasPermission(perm)) keys.add(k.trim());
        }
        int per = 8, pages = Math.max(1, (keys.size() + per - 1) / per);
        page = Math.max(1, Math.min(page, pages));
        l().send(s, "help.header", Lang.p("page", page), Lang.p("pages", pages));
        for (int i = (page - 1) * per; i < Math.min(keys.size(), page * per); i++)
            l().send(s, "help.line", Lang.p("usage", l().raw("help.usage." + keys.get(i))), Lang.p("desc", l().raw("help.desc." + keys.get(i))));
        if (page < pages) l().send(s, "help.next", Lang.p("page", page + 1));
    }

    // ---------- ランキング ----------
    private void top(CommandSender s, String[] a) {
        if (a.length == 0) { l().send(s, "top.usage"); return; }
        Spec sp = pl.resolve(a[0]);
        if (sp == null) { l().send(s, "bad-spec", Lang.p("spec", a[0])); return; }
        showTop(s, sp, a.length > 1 ? num(a[1], 1) : 1);
    }

    private void showTop(CommandSender s, Spec sp, int page) {
        var rank = pl.ranking(sp.metric());
        int per = pl.cfg().topSize;
        int pages = Math.max(1, (rank.size() + per - 1) / per);
        page = Math.max(1, Math.min(page, pages));
        l().send(s, "top.header", Lang.p("label", sp.label()), Lang.p("page", page), Lang.p("pages", pages));
        if (rank.isEmpty()) l().send(s, "top.empty");
        for (int i = (page - 1) * per; i < Math.min(rank.size(), page * per); i++) {
            var e = rank.get(i);
            boolean me = s instanceof Player p && p.getUniqueId().equals(e.uuid());
            l().send(s, me ? "top.row-me" : "top.row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(e.uuid())),
                    Lang.p("value", pl.value(sp.metric().kind(), e.value())));
        }
        if (s instanceof Player p) {
            int r = pl.counters().rank(sp.metric(), p.getUniqueId());
            if (r > 0) l().send(s, "top.self", Lang.p("rank", r), Lang.p("value", pl.value(sp.metric().kind(), pl.counters().get(sp.metric(), p.getUniqueId()))));
        }
    }

    private void block(CommandSender s, String[] a) {
        if (a.length == 0) { l().send(s, "block.usage"); return; }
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
        for (Kind k : new Kind[]{Kind.BREAK, Kind.PLACE, Kind.LEVEL, Kind.MOVE}) {
            long v = pl.counters().get(Metric.global(k), u);
            if (v == 0 && k == Kind.MOVE) continue;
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
                if (ar != null) l().send(s, "me.area", Lang.p("area", ar.name()), Lang.p("label", pl.kindLabel(x.m.kind())), Lang.p("value", pl.value(x.m.kind(), x.v.sum())));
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
    private void sidebar(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
        if (!pl.cfg().sidebarEnabled) { l().send(s, "sidebar.disabled"); return; }
        UUID u = p.getUniqueId();
        String cur = pl.pref(u, "sidebar");
        if (cur == null) cur = pl.cfg().sidebarDefault;
        boolean on = !cur.equalsIgnoreCase("off");
        String want;
        if (a.length == 0) want = on ? "off" : "mined";
        else want = a[0].toLowerCase(Locale.ROOT).equals("on") ? (on ? cur : "mined") : a[0];
        if (!want.equalsIgnoreCase("off") && !want.equalsIgnoreCase("session") && pl.resolve(want) == null) {
            l().send(s, "bad-spec", Lang.p("spec", want));
            return;
        }
        pl.setPref(u, "sidebar", want.equalsIgnoreCase("off") || want.equalsIgnoreCase("session") ? want.toLowerCase(Locale.ROOT) : pl.resolve(want).text());
        pl.sidebar().refresh(p);
        l().send(s, want.equalsIgnoreCase("off") ? "sidebar.off" : "sidebar.on", Lang.p("spec", want));
    }

    private void hud(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
        String cur = pl.hud().mode(p.getUniqueId());
        String want = a.length == 0 ? (cur.equals("off") ? "actionbar" : "off") : a[0].toLowerCase(Locale.ROOT);
        if (want.equals("on")) want = "actionbar";
        if (!List.of("off", "actionbar", "bossbar").contains(want)) { l().send(s, "hud.usage"); return; }
        pl.setPref(p.getUniqueId(), "hud", want);
        l().send(s, "hud." + want);
    }

    // ---------- エリア ----------
    private void area(CommandSender s, String[] a) {
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        String[] r = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "list" -> {
                if (!need(s, "tsmp.use")) return;
                if (pl.areas().isEmpty()) { l().send(s, "area.none"); return; }
                l().send(s, "area.list-header", Lang.p("count", pl.areas().size()));
                for (Area x : pl.areas())
                    l().send(s, "area.list-row", Lang.p("name", x.name()), Lang.p("type", pl.cfg().type(x.type()).label()),
                            Lang.p("world", x.world()), Lang.p("volume", pl.value(Kind.PLACE, x.volume())),
                            Lang.p("pct", String.format("%.1f", pl.progress().info(x).pct())));
            }
            case "types" -> {
                if (!need(s, "tsmp.use")) return;
                for (AreaType t : pl.cfg().types.values())
                    l().send(s, "area.type-row", Lang.p("key", t.key()), Lang.p("label", t.label()),
                            Lang.p("count", t.count().stream().map(pl::kindLabel).collect(Collectors.joining("/"))),
                            Lang.p("progress", pl.kindLabel(t.progress())));
            }
            case "info", "progress" -> {
                if (!need(s, "tsmp.use")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                Progress.Info pi = pl.progress().info(x);
                l().send(s, "area.info", Lang.p("name", x.name()), Lang.p("world", x.world()), Lang.p("type", pl.cfg().type(x.type()).label()),
                        Lang.p("from", x.x1() + "," + x.y1() + "," + x.z1()), Lang.p("to", x.x2() + "," + x.y2() + "," + x.z2()),
                        Lang.p("volume", pl.value(Kind.PLACE, x.volume())), Lang.p("by", x.createdBy()), Lang.p("at", pl.whenFull(x.createdAt())));
                l().send(s, "area.progress", Lang.p("pct", String.format("%.1f", pi.pct())), Lang.p("done", pl.value(Kind.PLACE, pi.done())),
                        Lang.p("remaining", pl.value(Kind.PLACE, pi.remaining())),
                        Lang.p("eta", pi.etaMs() < 0 ? l().plain("fmt.unknown") : pl.dur(pi.etaMs())));
                for (Kind k : new Kind[]{Kind.PLACE, Kind.BREAK, Kind.LEVEL}) {
                    Metric m = new Metric('A', x.id(), k, Metric.ALL);
                    l().send(s, "area.total", Lang.p("label", pl.kindLabel(k)), Lang.p("value", pl.value(k, pl.counters().total(m))),
                            Lang.p("people", pl.counters().sorted(m).size()));
                }
            }
            case "stats" -> {
                if (!need(s, "tsmp.use")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                UUID u = r.length > 1 ? pl.uuidOf(r[1]) : (s instanceof Player p ? p.getUniqueId() : null);
                if (u == null) { l().send(s, "no-player", Lang.p("name", r.length > 1 ? r[1] : "-")); return; }
                l().send(s, "area.stats-header", Lang.p("area", x.name()), Lang.p("name", pl.nameOf(u)));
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
                Spec sp = pl.resolve("area." + x.name() + "." + k);
                if (sp == null) { l().send(s, "bad-spec", Lang.p("spec", k)); return; }
                showTop(s, sp, r.length > 2 ? num(r[2], 1) : 1);
            }
            case "inside", "here" -> {
                if (!need(s, "tsmp.use")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                Location lo = p.getLocation();
                Area[] as = pl.areaIndex().at(p.getWorld().getName(), lo.getBlockX(), lo.getBlockY(), lo.getBlockZ());
                if (as.length == 0) { l().send(s, "area.outside"); return; }
                for (Area x : as) l().send(s, "area.inside", Lang.p("name", x.name()), Lang.p("type", pl.cfg().type(x.type()).label()));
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
                if (r.length < 2 || !pl.cfg().types.containsKey(r[1].toLowerCase(Locale.ROOT))) { l().send(s, "area.bad-type", Lang.p("type", r.length < 2 ? "-" : r[1])); return; }
                pl.putArea(x.withType(r[1].toLowerCase(Locale.ROOT)));
                l().send(s, "area.type-set", Lang.p("name", x.name()), Lang.p("type", pl.cfg().type(r[1]).label()));
            }
            case "tp" -> {
                if (!need(s, "tsmp.area")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                Area x = needArea(s, r, 0);
                if (x == null) return;
                World w = Bukkit.getWorld(x.world());
                if (w == null) { l().send(s, "area.no-world", Lang.p("world", x.world())); return; }
                int cx = (x.x1() + x.x2()) / 2, cz = (x.z1() + x.z2()) / 2;
                p.teleportAsync(new Location(w, cx + 0.5, x.y2() + 2, cz + 0.5));
            }
            case "reset" -> {
                if (!need(s, "tsmp.area")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { l().send(s, "confirm-needed", Lang.p("cmd", "/tsmp area reset " + x.name() + " confirm")); return; }
                pl.clearScope('A', x.id());
                l().send(s, "area.reset", Lang.p("name", x.name()));
            }
            case "delete", "remove" -> {
                if (!need(s, "tsmp.area")) return;
                Area x = needArea(s, r, 0);
                if (x == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { l().send(s, "confirm-needed", Lang.p("cmd", "/tsmp area delete " + x.name() + " confirm")); return; }
                pl.removeArea(x);
                l().send(s, "area.deleted", Lang.p("name", x.name()));
            }
            default -> l().send(s, "area.usage");
        }
    }

    private Area needArea(CommandSender s, String[] r, int i) {
        if (r.length <= i) { l().send(s, "area.usage"); return null; }
        Area x = pl.area(r[i]);
        if (x == null) l().send(s, "area.not-found", Lang.p("name", r[i]));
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
        if (r.length < 1) { l().send(s, "area.usage"); return; }
        String name = r[0];
        if (!TsmpPlugin.NAME.matcher(name).matches()) { l().send(s, "bad-name"); return; }
        if (pl.area(name) != null) { l().send(s, "area.exists", Lang.p("name", name)); return; }
        String type = "all";
        int idx = 1;
        if (r.length > 1 && !isNum(r[1])) {
            type = r[1].toLowerCase(Locale.ROOT);
            if (!pl.cfg().types.containsKey(type)) { l().send(s, "area.bad-type", Lang.p("type", r[1])); return; }
            idx = 2;
        }
        int[] c = coords(r, idx, p);
        String world = p.getWorld().getName();
        if (c == null) {
            var sel = pl.collector().sel(p.getUniqueId());
            if (sel == null || sel.p1() == null || sel.p2() == null) { l().send(s, "area.no-selection"); return; }
            world = sel.world();
            c = new int[]{sel.p1()[0], sel.p1()[1], sel.p1()[2], sel.p2()[0], sel.p2()[1], sel.p2()[2]};
        }
        Area x = Area.of(pl.newAreaId(), name, world, c[0], c[1], c[2], c[3], c[4], c[5], type, s.getName(), System.currentTimeMillis());
        pl.putArea(x);
        l().send(s, "area.created", Lang.p("name", name), Lang.p("volume", pl.value(Kind.PLACE, x.volume())), Lang.p("type", pl.cfg().type(type).label()));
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
            if (sel == null || sel.p1() == null || sel.p2() == null) { l().send(s, "area.no-selection"); return; }
            world = sel.world();
            c = new int[]{sel.p1()[0], sel.p1()[1], sel.p1()[2], sel.p2()[0], sel.p2()[1], sel.p2()[2]};
        }
        Area n = x.withBounds(world, c[0], c[1], c[2], c[3], c[4], c[5]);
        pl.putArea(n);
        l().send(s, "area.redefined", Lang.p("name", x.name()), Lang.p("volume", pl.value(Kind.PLACE, n.volume())));
    }

    // ---------- プロジェクト ----------
    private void project(CommandSender s, String[] a) {
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        String[] r = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "list" -> {
                if (!need(s, "tsmp.use")) return;
                if (pl.projects().isEmpty()) { l().send(s, "project.none"); return; }
                for (Project p : pl.projects()) l().send(s, "project.list-row", Lang.p("name", p.name), Lang.p("state", l().plain(p.active() ? "project.state-active" : "project.state-ended")),
                        Lang.p("area", p.areaId == 0 ? l().plain("project.all-areas") : areaName(p.areaId)),
                        Lang.p("since", pl.whenFull(p.startedAt)), Lang.p("people", pl.counters().sorted(new Metric('P', p.id, Kind.PLACE, Metric.ALL)).size()));
            }
            case "start" -> {
                if (!need(s, "tsmp.project")) return;
                if (r.length < 1) { l().send(s, "project.usage"); return; }
                if (!TsmpPlugin.NAME.matcher(r[0]).matches()) { l().send(s, "bad-name"); return; }
                Project ex = pl.project(r[0]);
                if (ex != null) {
                    if (ex.active()) { l().send(s, "project.already-active", Lang.p("name", ex.name)); return; }
                    ex.endedAt = 0;
                    pl.putProject(ex);
                    l().send(s, "project.resumed", Lang.p("name", ex.name));
                    return;
                }
                int areaId = 0;
                if (r.length > 1) {
                    Area x = pl.area(r[1]);
                    if (x == null) { l().send(s, "area.not-found", Lang.p("name", r[1])); return; }
                    areaId = x.id();
                }
                Project p = new Project(pl.newProjectId(), r[0], areaId, System.currentTimeMillis(), 0);
                pl.putProject(p);
                l().send(s, "project.started", Lang.p("name", p.name), Lang.p("area", areaId == 0 ? l().plain("project.all-areas") : areaName(areaId)));
            }
            case "end", "stop" -> {
                if (!need(s, "tsmp.project")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                if (!p.active()) { l().send(s, "project.not-active", Lang.p("name", p.name)); return; }
                p.endedAt = System.currentTimeMillis();
                pl.putProject(p);
                l().send(s, "project.ended", Lang.p("name", p.name), Lang.p("time", pl.dur(p.endedAt - p.startedAt)));
            }
            case "reset" -> {
                if (!need(s, "tsmp.project")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { l().send(s, "confirm-needed", Lang.p("cmd", "/tsmp project reset " + p.name + " confirm")); return; }
                pl.clearScope('P', p.id);
                p.startedAt = System.currentTimeMillis();
                pl.putProject(p);
                l().send(s, "project.reset", Lang.p("name", p.name));
            }
            case "delete", "remove" -> {
                if (!need(s, "tsmp.project")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                if (r.length < 2 || !r[1].equalsIgnoreCase("confirm")) { l().send(s, "confirm-needed", Lang.p("cmd", "/tsmp project delete " + p.name + " confirm")); return; }
                pl.removeProject(p);
                l().send(s, "project.deleted", Lang.p("name", p.name));
            }
            case "info" -> {
                if (!need(s, "tsmp.use")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                long end = p.active() ? System.currentTimeMillis() : p.endedAt;
                l().send(s, "project.info", Lang.p("name", p.name), Lang.p("state", l().plain(p.active() ? "project.state-active" : "project.state-ended")),
                        Lang.p("area", p.areaId == 0 ? l().plain("project.all-areas") : areaName(p.areaId)),
                        Lang.p("since", pl.whenFull(p.startedAt)), Lang.p("time", pl.dur(end - p.startedAt)));
                for (Kind k : new Kind[]{Kind.PLACE, Kind.BREAK, Kind.LEVEL}) {
                    Metric m = new Metric('P', p.id, k, Metric.ALL);
                    l().send(s, "area.total", Lang.p("label", pl.kindLabel(k)), Lang.p("value", pl.value(k, pl.counters().total(m))), Lang.p("people", pl.counters().sorted(m).size()));
                }
            }
            case "top" -> {
                if (!need(s, "tsmp.use")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                Spec sp = pl.resolve("project." + p.name + "." + (r.length > 1 ? r[1] : "place"));
                if (sp == null) { l().send(s, "bad-spec", Lang.p("spec", r.length > 1 ? r[1] : "place")); return; }
                showTop(s, sp, r.length > 2 ? num(r[2], 1) : 1);
            }
            case "report", "members" -> {
                if (!need(s, "tsmp.use")) return;
                Project p = needProject(s, r);
                if (p == null) return;
                report(s, p);
            }
            default -> l().send(s, "project.usage");
        }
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
        return x == null ? "?" : x.name();
    }

    private Project needProject(CommandSender s, String[] r) {
        if (r.length < 1) { l().send(s, "project.usage"); return null; }
        Project p = pl.project(r[0]);
        if (p == null) l().send(s, "project.not-found", Lang.p("name", r[0]));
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
                case "a" -> {
                    Area x = pl.area(v);
                    if (x == null) { l().send(s, "area.not-found", Lang.p("name", v)); return null; }
                    world = x.world();
                    box = new int[]{x.x1(), x.y1(), x.z1(), x.x2(), x.y2(), x.z2()};
                    scoped = true;
                    d.add("a:" + x.name());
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
        if (needScope && !scoped) { l().send(s, "log.need-scope"); return null; }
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
                    if (rows.isEmpty()) l().send(s, "log.empty");
                    for (var row : rows)
                        l().send(s, row.isBreak() ? "log.row-break" : "log.row-place", Lang.p("time", pl.when(row.ts())), Lang.p("name", pl.nameOf(row.uuid())),
                                Lang.p("block", blockName(row.isBreak() ? row.oldData() : row.newData())),
                                Lang.p("pos", row.world() + " " + row.x() + "," + row.y() + "," + row.z()));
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
            default -> l().send(s, "log.usage");
        }
    }

    private static String blockName(String data) {
        String d = data.startsWith("minecraft:") ? data.substring(10) : data;
        int i = d.indexOf('[');
        return (i >= 0 ? d.substring(0, i) : d).toUpperCase(Locale.ROOT);
    }

    // ---------- ボード ----------
    private void board(CommandSender s, String[] a) {
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        String[] r = a.length == 0 ? a : Arrays.copyOfRange(a, 1, a.length);
        switch (sub) {
            case "list" -> {
                if (!need(s, "tsmp.use")) return;
                if (pl.boards().list().isEmpty()) { l().send(s, "board.none"); return; }
                for (var b : pl.boards().list())
                    l().send(s, "board.list-row", Lang.p("name", b.name()), Lang.p("spec", b.spec()),
                            Lang.p("pos", b.world() + " " + (int) b.x() + "," + (int) b.y() + "," + (int) b.z()));
            }
            case "create" -> {
                if (!need(s, "tsmp.board")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                if (r.length < 2) { l().send(s, "board.usage"); return; }
                if (!TsmpPlugin.NAME.matcher(r[0]).matches()) { l().send(s, "bad-name"); return; }
                if (pl.boards().find(r[0]) != null) { l().send(s, "board.exists", Lang.p("name", r[0])); return; }
                Spec sp = pl.resolve(r[1]);
                if (sp == null) { l().send(s, "bad-spec", Lang.p("spec", r[1])); return; }
                int rows = r.length > 2 ? Math.max(1, Math.min(20, num(r[2], 10))) : 10;
                Location lo = p.getLocation().add(0, 1.5, 0);
                pl.boards().create(r[0], lo, sp.text(), rows);
                pl.boards().refreshNow();
                l().send(s, "board.created", Lang.p("name", r[0]));
            }
            case "remove", "delete" -> {
                if (!need(s, "tsmp.board")) return;
                var b = r.length > 0 ? pl.boards().find(r[0]) : null;
                if (b == null) { l().send(s, "board.not-found", Lang.p("name", r.length > 0 ? r[0] : "-")); return; }
                pl.boards().remove(b);
                l().send(s, "board.removed", Lang.p("name", b.name()));
            }
            case "move" -> {
                if (!need(s, "tsmp.board")) return;
                if (!(s instanceof Player p)) { l().send(s, "player-only"); return; }
                var b = r.length > 0 ? pl.boards().find(r[0]) : null;
                if (b == null) { l().send(s, "board.not-found", Lang.p("name", r.length > 0 ? r[0] : "-")); return; }
                Location lo = p.getLocation().add(0, 1.5, 0);
                pl.boards().put(new Boards.Board(b.id(), b.name(), lo.getWorld().getName(), lo.getX(), lo.getY(), lo.getZ(), lo.getYaw(), b.spec(), b.rows()));
                pl.boards().refreshNow();
                l().send(s, "board.moved", Lang.p("name", b.name()));
            }
            case "set" -> {
                if (!need(s, "tsmp.board")) return;
                var b = r.length > 0 ? pl.boards().find(r[0]) : null;
                if (b == null) { l().send(s, "board.not-found", Lang.p("name", r.length > 0 ? r[0] : "-")); return; }
                Spec sp = r.length > 1 ? pl.resolve(r[1]) : null;
                if (sp == null) { l().send(s, "bad-spec", Lang.p("spec", r.length > 1 ? r[1] : "-")); return; }
                pl.boards().put(new Boards.Board(b.id(), b.name(), b.world(), b.x(), b.y(), b.z(), b.yaw(), sp.text(), r.length > 2 ? num(r[2], b.rows()) : b.rows()));
                pl.boards().refreshNow();
                l().send(s, "board.updated", Lang.p("name", b.name()));
            }
            case "refresh" -> {
                if (!need(s, "tsmp.board")) return;
                pl.boards().refreshNow();
                l().send(s, "board.refreshed");
            }
            default -> l().send(s, "board.usage");
        }
    }

    // ---------- CSV ----------
    private static String q(String v) { return '"' + v.replace("\"", "\"\"") + '"'; }

    private void export(CommandSender s, String[] a) {
        String what = a.length == 0 ? "all" : a[0];
        Spec sp = what.equalsIgnoreCase("all") ? null : pl.resolve(what);
        if (sp == null && !what.equalsIgnoreCase("all")) { l().send(s, "bad-spec", Lang.p("spec", what)); return; }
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
            for (var e : pl.counters().sorted(sp.metric()))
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
        l().send(s, "status", Lang.p("version", pl.getPluginMeta().getVersion()), Lang.p("areas", pl.areas().size()),
                Lang.p("projects", pl.projects().size()), Lang.p("active", pl.activeProjects().length),
                Lang.p("queued", pl.blockLog().queued()), Lang.p("dropped", pl.blockLog().dropped),
                Lang.p("ignored", pl.ignoredCount.get()), Lang.p("flush", pl.store().lastFlushRows()),
                Lang.p("boards", pl.boards().list().size()));
    }

    private static int num(String s, int def) {
        try { return Math.max(1, Integer.parseInt(s)); } catch (NumberFormatException e) { return def; }
    }

    // ---------- タブ補完 ----------
    private static List<String> f(Iterable<String> src, String pre) {
        String p = pre.toLowerCase(Locale.ROOT);
        List<String> o = new ArrayList<>();
        for (String x : src) if (x.toLowerCase(Locale.ROOT).startsWith(p)) o.add(x);
        return o;
    }

    private List<String> areaNames() { return pl.areas().stream().map(Area::name).toList(); }
    private List<String> projectNames() { return pl.projects().stream().map(p -> p.name).toList(); }
    private List<String> kindKeys() { return List.of("place", "break", "level", "move", "time"); }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        if (a.length == 1) {
            List<String> subs = new ArrayList<>();
            for (String x : SUBS) {
                String perm = switch (x) {
                    case "wand" -> "tsmp.area";
                    case "export" -> "tsmp.export";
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
        int n = a.length - 1; // 現在の入力位置(サブコマンドの後ろの何番目か、1始まり)
        switch (sub) {
            case "help" -> { return List.of(); }
            case "me" -> { return n == 1 ? f(pl.knownNames(), cur) : List.of(); }
            case "top" -> { return n == 1 ? f(pl.specCandidates(), cur) : List.of(); }
            case "block" -> {
                if (n == 1) return f(pl.counters().knownBlocks().stream().map(String::toLowerCase).toList(), cur);
                return n == 2 ? f(List.of("mined", "placed"), cur) : List.of();
            }
            case "session" -> { return n == 1 ? f(List.of("reset"), cur) : List.of(); }
            case "sidebar", "sb" -> {
                if (n != 1) return List.of();
                List<String> l = new ArrayList<>(List.of("off", "on", "session"));
                l.addAll(pl.specCandidates());
                return f(l, cur);
            }
            case "hud" -> { return n == 1 ? f(List.of("off", "actionbar", "bossbar"), cur) : List.of(); }
            case "area" -> { return tabArea(s, a, n, cur); }
            case "project" -> { return tabProject(s, a, n, cur); }
            case "log" -> { return tabLog(s, a, n, cur); }
            case "board" -> { return tabBoard(a, n, cur); }
            case "export" -> {
                if (n != 1 || !can(s, "tsmp.export")) return List.of();
                List<String> l = new ArrayList<>(List.of("all"));
                l.addAll(pl.specCandidates());
                return f(l, cur);
            }
            default -> { return List.of(); }
        }
    }

    private List<String> tabArea(CommandSender s, String[] a, int n, String cur) {
        if (n == 1) {
            List<String> l = new ArrayList<>(List.of("list", "info", "stats", "top", "progress", "inside", "types"));
            if (can(s, "tsmp.area")) l.addAll(List.of("create", "redefine", "type", "delete", "reset", "tp", "pos1", "pos2", "wand"));
            return f(l, cur);
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "info", "progress", "stats", "top", "tp", "delete", "remove", "reset", "redefine", "type" -> {
                if (n == 2) return f(areaNames(), cur);
                if (n == 3 && sub.equals("type")) return f(pl.cfg().types.keySet(), cur);
                if (n == 3 && sub.equals("top")) return f(kindKeys(), cur);
                if (n == 3 && sub.equals("stats")) return f(pl.knownNames(), cur);
                if (n == 3 && (sub.equals("delete") || sub.equals("remove") || sub.equals("reset"))) return f(List.of("confirm"), cur);
                if (sub.equals("redefine") && n >= 3) return List.of("~");
            }
            case "create" -> {
                if (n == 2) return List.of("<名前>");
                if (n == 3) {
                    List<String> l = new ArrayList<>(pl.cfg().types.keySet());
                    l.add("~");
                    return f(l, cur);
                }
                return List.of("~");
            }
            default -> { }
        }
        return List.of();
    }

    private List<String> tabProject(CommandSender s, String[] a, int n, String cur) {
        if (n == 1) {
            List<String> l = new ArrayList<>(List.of("list", "info", "top", "report"));
            if (can(s, "tsmp.project")) l.addAll(List.of("start", "end", "reset", "delete"));
            return f(l, cur);
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        if (sub.equals("start")) {
            if (n == 2) return f(projectNames(), cur);
            if (n == 3) return f(areaNames(), cur);
            return List.of();
        }
        if (n == 2) return f(projectNames(), cur);
        if (n == 3 && sub.equals("top")) return f(kindKeys(), cur);
        if (n == 3 && (sub.equals("reset") || sub.equals("delete") || sub.equals("remove"))) return f(List.of("confirm"), cur);
        return List.of();
    }

    private List<String> tabLog(CommandSender s, String[] a, int n, String cur) {
        if (n == 1) {
            List<String> l = new ArrayList<>();
            if (can(s, "tsmp.log")) l.addAll(List.of("lookup", "stats"));
            if (can(s, "tsmp.rollback")) l.addAll(List.of("rollback", "confirm", "cancel"));
            return f(l, cur);
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        if (!List.of("lookup", "search", "l", "rollback", "rb").contains(sub)) return List.of();
        if (cur.startsWith("p:")) return f(pl.knownNames().stream().map(x -> "p:" + x).toList(), cur);
        if (cur.startsWith("a:")) return f(areaNames().stream().map(x -> "a:" + x).toList(), cur);
        if (cur.startsWith("t:")) return f(List.of("t:30m", "t:1h", "t:6h", "t:1d", "t:7d"), cur);
        if (cur.startsWith("r:")) return f(List.of("r:10", "r:30", "r:100"), cur);
        return f(List.of("p:", "a:", "t:", "r:"), cur);
    }

    private List<String> tabBoard(String[] a, int n, String cur) {
        if (n == 1) return f(List.of("list", "create", "remove", "move", "set", "refresh"), cur);
        String sub = a[1].toLowerCase(Locale.ROOT);
        if (n == 2 && !sub.equals("create") && !sub.equals("list") && !sub.equals("refresh"))
            return f(pl.boards().list().stream().map(Boards.Board::name).toList(), cur);
        if ((sub.equals("create") && n == 3) || (sub.equals("set") && n == 3)) return f(pl.specCandidates(), cur);
        return List.of();
    }
}
