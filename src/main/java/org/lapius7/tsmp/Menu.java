package org.lapius7.tsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 引数なしの /tsmp と各機能の入口。クリックで進める案内を出す。表は lang.yml の menu.* (グループ|ボタン|説明|コマンド|run か suggest|権限)。 */
final class Menu {
    private final TsmpPlugin pl;

    Menu(TsmpPlugin pl) { this.pl = pl; }

    private Lang l() { return pl.lang(); }

    private static boolean anyPerm(CommandSender s, String perms) {
        for (String p : perms.split(",")) if (s.hasPermission(p.trim())) return true;
        return false;
    }

    /** menu.<id> の行。後から増えた項目は menu.<id>-more に置き、同じグループの最後に差し込む(手で直した lang.yml でも出るように)。 */
    private List<String> lines(String id) {
        List<String> out = new ArrayList<>(l().list("menu." + id));
        for (String m : l().list("menu." + id + "-more")) {
            String g = m.split("\\|", 2)[0] + "|";
            int at = out.size();
            for (int i = 0; i < out.size(); i++) if (out.get(i).startsWith(g)) at = i + 1;
            out.add(at, m);
        }
        return out;
    }

    /** メニューを出す。vars の {p} は置き換え(サイドバーの接頭辞)。 */
    void show(CommandSender s, String id, String titleKey, String prefix) {
        pl.ui().heading(s, l().plain("menu." + titleKey));
        String last = "";
        boolean any = false;
        for (String line : lines(id)) {
            String[] t = line.split("\\|", 6);
            if (t.length < 6 || !anyPerm(s, t[5])) continue;
            if (!t[0].equals(last)) { last = t[0]; l().send(s, "menu.group", Lang.p("group", t[0])); }
            String cmd = prefix == null ? t[3] : t[3].replace("{p}", prefix);
            boolean run = t[4].equals("run");
            Component btn = Component.text("[" + t[1] + "]", l().color("acc"))
                    .clickEvent(run ? ClickEvent.runCommand(cmd) : ClickEvent.suggestCommand(cmd))
                    .hoverEvent(HoverEvent.showText(Component.text(cmd, l().color("dim"))));
            Lang.deliver(s, l().get("menu.row", Lang.c("btn", btn), Lang.p("desc", t[2])));
            any = true;
        }
        if (!any) l().send(s, "no-permission");
    }

    void main(CommandSender s) {
        show(s, "main", "title-main", null);
        l().send(s, "menu.foot-main");
    }

    void sidebar(CommandSender s, boolean all) {
        if (!all) {
            String cur = s instanceof org.bukkit.entity.Player p ? pl.pref(p.getUniqueId(), "sidebar") : null;
            if (cur == null) cur = pl.cfg().sidebarDefault;
            boolean off = cur == null || cur.equalsIgnoreCase("off");
            pl.ui().heading(s, l().plain("menu.title-sidebar"));
            l().send(s, off ? "menu.now-none" : "menu.now", Lang.p("spec", cur));
        }
        showBody(s, "sidebar", all ? "title-all" : "title-sidebar", all ? "/tsmp sidebar all " : "/tsmp sidebar ", !all);
        l().send(s, all ? "menu.foot-all" : "menu.foot-sidebar");
    }

    private void showBody(CommandSender s, String id, String titleKey, String prefix, boolean skipHeading) {
        if (skipHeading) {
            String last = "";
            for (String line : lines(id)) {
                String[] t = line.split("\\|", 6);
                if (t.length < 6 || !anyPerm(s, t[5])) continue;
                if (!t[0].equals(last)) { last = t[0]; l().send(s, "menu.group", Lang.p("group", t[0])); }
                String cmd = t[3].replace("{p}", prefix);
                boolean run = t[4].equals("run");
                Component btn = Component.text("[" + t[1] + "]", l().color("acc"))
                        .clickEvent(run ? ClickEvent.runCommand(cmd) : ClickEvent.suggestCommand(cmd))
                        .hoverEvent(HoverEvent.showText(Component.text(cmd, l().color("dim"))));
                Lang.deliver(s, l().get("menu.row", Lang.c("btn", btn), Lang.p("desc", t[2])));
            }
        } else show(s, id, titleKey, prefix);
    }

    void simple(CommandSender s, String id) {
        show(s, id, "title-" + id, null);
        l().send(s, "menu.foot-" + id);
    }

    /** プロジェクトの手順 + いまあるプロジェクトの状態と次の一手。 */
    void project(CommandSender s) {
        simple(s, "project");
        var list = pl.projects();
        if (list.isEmpty()) { l().send(s, "menu.p-none"); return; }
        for (Project p : list) {
            String state = l().plain(p.created() ? "project.state-created" : p.active() ? "project.state-active" : "project.state-ended");
            String scope = p.all ? l().plain("project.all-areas") : p.areaIds.length == 0 ? l().plain("project.no-range-short") : l().str("project.ranges-count", "count", p.areaIds.length);
            Component row = l().get("menu.p-row", Lang.p("name", p.name), Lang.p("state", state), Lang.p("scope", scope));
            List<Component> btns = new ArrayList<>();
            if (s.hasPermission("tsmp.project")) {
                if (p.created() && !p.all && p.areaIds.length == 0) btns.add(button("範囲を足す", "/tsmp project area " + p.name + " add", false));
                else if (p.created()) btns.add(button("開始", "/tsmp project start " + p.name, true));
                else if (p.active()) btns.add(button("終了", "/tsmp project end " + p.name, true));
            }
            if (!p.created()) btns.add(button("順位", "/tsmp project top " + p.name, true));
            btns.add(button("詳細", "/tsmp project info " + p.name, true));
            for (Component b : btns) row = row.append(Component.text(" ")).append(b);
            Lang.deliver(s, row);
        }
    }

    private Component button(String label, String cmd, boolean run) {
        return Component.text("[" + label + "]", l().color("acc"))
                .clickEvent(run ? ClickEvent.runCommand(cmd) : ClickEvent.suggestCommand(cmd))
                .hoverEvent(HoverEvent.showText(Component.text(cmd, l().color("dim"))));
    }

    /** 知らないコマンドを打ったとき: 近い名前と次の操作。 */
    void unknown(CommandSender s, String sub, List<String> names) {
        l().send(s, "menu.unknown", Lang.p("sub", sub));
        String q = sub.toLowerCase(Locale.ROOT);
        List<String> c = new ArrayList<>();
        for (String n : names) if (n.startsWith(q) || q.startsWith(n) || n.contains(q) || dist(n, q) <= 2) c.add(n);
        if (!c.isEmpty()) {
            Component cands = Component.empty();
            for (int i = 0; i < Math.min(4, c.size()); i++) {
                if (i > 0) cands = cands.append(Component.text(", ", l().color("dim")));
                cands = cands.append(Component.text("/tsmp " + c.get(i), l().color("hi")).clickEvent(ClickEvent.suggestCommand("/tsmp " + c.get(i) + " ")));
            }
            Lang.deliver(s, l().get("menu.did-you-mean", Lang.c("cands", cands)));
        }
        l().send(s, "menu.open-menu");
        pl.ui().next(s, button("メニュー", "/tsmp", true));
    }

    private static int dist(String a, String b) {
        int[] p = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int prev = p[0];
            p[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int tmp = p[j];
                p[j] = Math.min(Math.min(p[j] + 1, p[j - 1] + 1), prev + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                prev = tmp;
            }
        }
        return p[b.length()];
    }
}
