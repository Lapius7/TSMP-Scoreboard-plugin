package org.lapius7.tsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/** /tsmp vars: %tsmp_...% の変数の一覧・詳細。値は PlaceholderAPI と同じ VarEval で求める。 */
final class Vars {
    static final List<String> GROUPS = List.of("basic", "block", "zone", "project", "rank", "total", "session", "other");
    private static final int PER_PAGE = 12;
    private static final Kind[] BASIC = {Kind.BREAK, Kind.PLACE, Kind.LEVEL, Kind.MOVE, Kind.TIME};
    private static final Kind[] RANGE = {Kind.BREAK, Kind.PLACE, Kind.LEVEL, Kind.MOVE};

    /** 全体だけの項目(ゾーン・プロジェクトには無い)。 */
    private static final List<String> GLOBAL = List.of("playtime", "playtime:today", "playtime:session", "ping", "health", "kills", "deaths");

    private final TsmpPlugin pl;
    private final VarEval ev;

    Vars(TsmpPlugin pl) { this.pl = pl; this.ev = new VarEval(pl); }

    private Lang l() { return pl.lang(); }

    /** group: GROUPS のどれか。name: %tsmp_<name>% の <name>。 */
    record V(String group, String name, String desc, String value, boolean empty) { }

    private static String kindName(Kind k) {
        return switch (k) { case BREAK -> "mined"; case PLACE -> "placed"; default -> k.key; };
    }

    /** 対象プレイヤーの変数の一覧。wild=true なら、無数にある項目(block.* など)の 0 のものも含める。 */
    List<V> build(UUID u, boolean wild) {
        var op = Bukkit.getOfflinePlayer(u);
        List<V> out = new ArrayList<>();
        // 基本
        for (Kind k : BASIC) add(out, "basic", kindName(k), l().str("vars.d-basic", "label", pl.kindLabel(k)), op);
        for (String g : GLOBAL) add(out, "basic", g, pl.resolve(g).label(), op);
        // ブロック別(全体)
        List<V> blocks = new ArrayList<>();
        if (wild) {
            for (Material m : Material.values()) {
                if (!m.isBlock() || m.isLegacy() || m.isAir()) continue;
                add(blocks, "block", "block." + m.name(), l().str("vars.d-block", "block", m.name(), "label", pl.kindLabel(Kind.BREAK)), op);
                add(blocks, "block", "placed." + m.name(), l().str("vars.d-block", "block", m.name(), "label", pl.kindLabel(Kind.PLACE)), op);
            }
        } else {
            for (var c : pl.counters().ofPlayer(u)) {
                if (c.m.scope() != 'G' || c.m.sub().equals(Metric.ALL) || c.v.sum() <= 0) continue;
                if (c.m.kind() != Kind.BREAK && c.m.kind() != Kind.PLACE) continue;
                String n = (c.m.kind() == Kind.PLACE ? "placed." : "block.") + c.m.sub();
                add(blocks, "block", n, l().str("vars.d-block", "block", c.m.sub(), "label", pl.kindLabel(c.m.kind())), op);
            }
        }
        blocks.sort(java.util.Comparator.comparing(V::name));
        out.addAll(blocks);
        // ゾーン
        for (Area a : pl.zones()) {
            for (Kind k : RANGE) add(out, "zone", "zone." + a.name() + "." + k.key, l().str("vars.d-zone", "name", a.name(), "label", pl.kindLabel(k)), op);
            add(out, "zone", "progress_" + a.name(), l().str("vars.d-progress", "name", a.name()), op);
            add(out, "zone", "remaining_" + a.name(), l().str("vars.d-remaining", "name", a.name()), op);
            blockVars(out, 'A', a.id(), "zone." + a.name(), a.name(), "vars.d-zone-block", u, wild, op);
        }
        // プロジェクト
        for (Project p : pl.projects()) {
            for (Kind k : BASIC) add(out, "project", "project." + p.name + "." + k.key, l().str("vars.d-project", "name", p.name, "label", pl.kindLabel(k)), op);
            blockVars(out, 'P', p.id, "project." + p.name, p.name, "vars.d-project-block", u, wild, op);
        }
        // 順位・上位
        for (Kind k : BASIC) add(out, "rank", "rank_" + kindName(k), l().str("vars.d-rank", "label", pl.kindLabel(k)), op);
        for (Kind k : BASIC) {
            add(out, "rank", "top_name_1_" + kindName(k), l().str("vars.d-top-name", "label", pl.kindLabel(k)), op);
            add(out, "rank", "top_value_1_" + kindName(k), l().str("vars.d-top-value", "label", pl.kindLabel(k)), op);
        }
        for (String g : GLOBAL) {
            String label = pl.resolve(g).label();
            add(out, "rank", "rank_" + g, l().str("vars.d-rank", "label", label), op);
            add(out, "rank", "top_name_1_" + g, l().str("vars.d-top-name", "label", label), op);
            add(out, "rank", "top_value_1_" + g, l().str("vars.d-top-value", "label", label), op);
        }
        // 全体合計
        for (Kind k : BASIC) add(out, "total", "total_" + kindName(k), l().str("vars.d-total", "label", pl.kindLabel(k)), op);
        // セッション
        add(out, "session", "session_break", l().str("vars.d-session", "label", pl.kindLabel(Kind.BREAK)), op);
        add(out, "session", "session_place", l().str("vars.d-session", "label", pl.kindLabel(Kind.PLACE)), op);
        // そのほか
        add(out, "other", "zone", l().plain("vars.d-zone-now"), op);
        add(out, "other", "zone_type", l().plain("vars.d-zone-type"), op);
        add(out, "other", "project", l().plain("vars.d-project-now"), op);
        return out;
    }

    private void blockVars(List<V> out, char scope, int sid, String prefix, String shown, String descKey, UUID u, boolean wild, org.bukkit.OfflinePlayer op) {
        Set<String> names = new TreeSet<>();
        if (wild) {
            for (var e : pl.counters().raw().keySet())
                if (e.scope() == scope && e.sid() == sid && !e.sub().equals(Metric.ALL)) names.add(e.sub());
        }
        for (var c : pl.counters().ofPlayer(u))
            if (c.m.scope() == scope && c.m.sid() == sid && !c.m.sub().equals(Metric.ALL) && c.v.sum() > 0) names.add(c.m.sub());
        for (String b : names)
            for (Kind k : new Kind[]{Kind.BREAK, Kind.PLACE})
                add(out, scope == 'A' ? "zone" : "project", prefix + "." + k.key + "." + b,
                        l().str(descKey, "name", shown, "block", b, "label", pl.kindLabel(k)), op);
    }

    private void add(List<V> out, String group, String name, String desc, org.bukkit.OfflinePlayer op) {
        String v = ev.eval(op, name);
        if (v == null) return;
        boolean empty = v.equals("0") || v.equals("-") || v.isEmpty();
        // 無数にある項目は、0 のものを出さない(wild のときだけ build 側で呼ばれる)
        out.add(new V(group, name, desc, v, empty));
    }

    // ---------- 絞り込み ----------
    /** 絞り込み語がグループ名か、名前の部分一致(`*` は何文字でも)か。 */
    static boolean matches(V v, String filter) {
        if (filter == null || filter.isEmpty()) return true;
        String f = filter.toLowerCase(Locale.ROOT);
        if (GROUPS.contains(f)) return v.group().equals(f);
        String n = v.name().toLowerCase(Locale.ROOT);
        if (f.contains("*")) {
            StringBuilder re = new StringBuilder();
            for (String part : f.split("\\*", -1)) { if (re.length() > 0) re.append(".*"); re.append(Pattern.quote(part)); }
            if (f.startsWith("*")) re.insert(0, ".*");
            if (f.endsWith("*") && !re.toString().endsWith(".*")) re.append(".*");
            return Pattern.compile(re.toString()).matcher(n).matches();
        }
        return n.contains(f);
    }

    static boolean wild(String filter) { return filter != null && filter.contains("*"); }

    private String papi(String name) { return "%tsmp_" + name + "%"; }

    private Component hover(String name) {
        String ex = name;
        Component h = Component.text(papi(name), l().color("hi"));
        h = h.append(Component.newline()).append(Component.text(l().plain("vars.hover-where"), l().color("dim")));
        for (String k : new String[]{"vars.hover-board", "vars.hover-sidebar", "vars.hover-hud", "vars.hover-tab"})
            h = h.append(Component.newline()).append(Component.text(l().str(k, "var", ex, "papi", papi(name)), l().color("dim")));
        return h.append(Component.newline()).append(Component.text(l().plain("vars.hover-click"), l().color("acc")));
    }

    private Component nameLink(String name) {
        return Component.text(papi(name), l().color("hi"))
                .clickEvent(ClickEvent.suggestCommand(papi(name))).hoverEvent(HoverEvent.showText(hover(name)));
    }

    // ---------- 一覧 ----------
    void list(CommandSender s, UUID u, boolean selfView, String playerArg, String filter, int page) {
        List<V> all = build(u, wild(filter));
        List<V> rows = new ArrayList<>();
        for (V v : all) if (matches(v, filter)) rows.add(v);
        int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(1, Math.min(page, pages));
        pl.ui().heading(s, l().str("vars.title", "name", pl.nameOf(u)) + (pages > 1 ? " " + page + "/" + pages : ""));
        if (rows.isEmpty()) {
            l().send(s, "vars.none", Lang.p("filter", filter == null ? "" : filter));
            pl.ui().next(s, pl.ui().button("ui.b-help", "/tsmp vars", true));
            return;
        }
        String last = "";
        for (int i = (page - 1) * PER_PAGE; i < Math.min(rows.size(), page * PER_PAGE); i++) {
            V v = rows.get(i);
            if (!v.group().equals(last)) { last = v.group(); l().send(s, "ui.group", Lang.p("group", l().plain("vars.group." + v.group()))); }
            Lang.deliver(s, l().get("vars.row", Lang.c("var", nameLink(v.name())), Lang.p("desc", v.desc()), Lang.p("value", v.value())));
        }
        StringBuilder base = new StringBuilder("/tsmp vars");
        if (playerArg != null) base.append(' ').append(playerArg);
        if (filter != null && !filter.isEmpty()) base.append(' ').append(filter);
        pl.ui().pager(s, base.toString(), page, pages);
        l().send(s, "vars.hint");
    }

    // ---------- 詳細 ----------
    /** name が変数名として存在するか(一覧に出るもの、または block.<ブロック> のように書ける名前)。 */
    V find(UUID u, String name) {
        String n = name.trim();
        if (n.startsWith("%tsmp_") && n.endsWith("%")) n = n.substring(6, n.length() - 1);
        for (V v : build(u, false)) if (v.name().equalsIgnoreCase(n)) return v;
        String low = n.toLowerCase(Locale.ROOT);
        if (low.startsWith("block.") || low.startsWith("placed.") || low.startsWith("zone.") || low.startsWith("project.")) {
            Spec sp = pl.resolve(n);
            if (sp != null) {
                String v = ev.eval(Bukkit.getOfflinePlayer(u), n);
                if (v != null) return new V("block", n, sp.label(), v, v.equals("0"));
            }
        }
        return null;
    }

    void detail(CommandSender s, UUID u, V v) {
        pl.ui().heading(s, papi(v.name()));
        row(s, "vars.k-desc", Component.text(v.desc(), l().color("hi")));
        row(s, "vars.k-value", Component.text(v.value() + " (" + pl.nameOf(u) + ")", l().color("warn")));
        row(s, "vars.k-papi", nameLink(v.name()));
        Spec sp = specOf(v.name());
        if (sp != null) {
            var rank = pl.ranking(sp.metric());
            if (rank.isEmpty()) row(s, "vars.k-top", Component.text(l().plain("top.empty"), l().color("dim")));
            for (int i = 0; i < Math.min(3, rank.size()); i++) {
                var e = rank.get(i);
                row(s, i == 0 ? "vars.k-top" : "vars.k-blank", Component.text((i + 1) + ". ", l().color("dim"))
                        .append(pl.ui().link(pl.nameOf(e.uuid()), "/tsmp me " + pl.nameOf(e.uuid())))
                        .append(Component.text(" " + pl.value(sp.metric().kind(), e.value()), l().color("warn"))));
            }
            String t = sp.text();
            String[] ex = {"/tsmp top " + t, "/tsmp sidebar " + t, "/tsmp board create b1 " + t, "/tsmp hud edit add " + t};
            boolean first = true;
            for (String c : ex) {
                row(s, first ? "vars.k-use" : "vars.k-blank", Component.text(c, l().color("hi")).clickEvent(ClickEvent.suggestCommand(c))
                        .hoverEvent(HoverEvent.showText(Component.text(c, l().color("dim")))));
                first = false;
            }
        } else {
            row(s, "vars.k-use", Component.text(l().plain("vars.no-cmd"), l().color("dim")));
        }
    }

    private Spec specOf(String name) {
        String low = name.toLowerCase(Locale.ROOT);
        if (low.startsWith("rank_") || low.startsWith("top_") || low.startsWith("total_") || low.startsWith("session_")
                || low.startsWith("progress_") || low.startsWith("remaining_") || low.equals("zone") || low.equals("zone_type") || low.equals("project")) return null;
        return pl.resolve(name);
    }

    private void row(CommandSender s, String key, Component val) {
        Lang.deliver(s, l().get("ui.detail-row", Lang.p("key", l().plain(key)), Lang.c("val", val)));
    }

    /** CSV(group,name,papi,description,value)の行。ヘッダ付き。 */
    List<String> csv(UUID u) {
        List<String> lines = new ArrayList<>();
        lines.add("group,name,papi,description,value");
        for (V v : build(u, false))
            lines.add(String.join(",", v.group(), q(v.name()), q(papi(v.name())), q(v.desc()), q(v.value())));
        return lines;
    }

    private static String q(String s) {
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    Set<String> names(UUID u) {
        Set<String> s = new TreeSet<>();
        for (V v : build(u, false)) s.add(v.name());
        return s;
    }

    UUID selfId(CommandSender s) { return s instanceof Player p ? p.getUniqueId() : null; }
}
