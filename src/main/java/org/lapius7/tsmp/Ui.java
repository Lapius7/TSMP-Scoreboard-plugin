package org.lapius7.tsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** チャットの見た目の共通部品: 見出し・コマンド行・ヘルプ・使い方・ページ送り・ボタン。文言と色は lang.yml。 */
final class Ui {
    private final TsmpPlugin pl;

    Ui(TsmpPlugin pl) { this.pl = pl; }

    private Lang l() { return pl.lang(); }

    /** lang の cmd.<id> 1 件分。 */
    record Entry(String id, String usage, String desc, String group, String perm, String example, boolean run, String note) { }

    Entry entry(String id) {
        String k = "cmd." + id + ".";
        if (!l().has("cmd." + id)) return null;
        return new Entry(id, l().raw(k + "u"), l().raw(k + "d"), l().raw(k + "g"), l().raw(k + "p"), l().raw(k + "e"),
                l().raw(k + "run").equals("true"), l().has(k + "n") ? l().raw(k + "n") : "");
    }

    private List<String> order() {
        List<String> r = new ArrayList<>();
        for (String x : l().raw("help.order").split(",")) if (!x.isBlank()) r.add(x.trim());
        return r;
    }

    private boolean allowed(CommandSender s, Entry e) { return e != null && s.hasPermission(e.perm()); }

    /** key の直下の子(権限のあるものだけ)。 */
    List<Entry> children(CommandSender s, String key) {
        List<Entry> out = new ArrayList<>();
        int depth = key.split("-").length + 1;
        for (String id : order()) {
            if (!id.startsWith(key + "-") || id.split("-").length != depth) continue;
            Entry e = entry(id);
            if (allowed(s, e)) out.add(e);
        }
        return out;
    }

    /** 最上位のコマンド(権限のあるものだけ)。 */
    List<Entry> tops(CommandSender s) {
        List<Entry> out = new ArrayList<>();
        for (String id : order()) {
            if (id.contains("-")) continue;
            Entry e = entry(id);
            if (allowed(s, e) || (e != null && !children(s, id).isEmpty())) out.add(e);
        }
        return out;
    }

    // ---------- 部品 ----------
    private String ex(String token) {
        switch (token) {
            case "zone" -> { for (Area a : pl.zones()) if (a.owner() == 0) return a.name(); return l().plain("ui.ex-zone"); }
            case "project" -> { for (Project p : pl.projects()) return p.name; return l().plain("ui.ex-project"); }
            default -> { var b = pl.boards().list(); return b.isEmpty() ? l().plain("ui.ex-board") : b.get(0).name(); }
        }
    }

    /** 例の {zone} {project} {board} を、いま実在する名前(無ければ一般的な名前)に置き換える。 */
    String example(Entry e) {
        String ex = e.example();
        for (String t : new String[]{"zone", "project", "board"}) ex = ex.replace("{" + t + "}", ex(t));
        return ex;
    }

    /** `/tsmp board create <名前> [行数]` を、固定部・必須 <>・任意 [] で色分けする。 */
    Component colorUsage(String usage) {
        Component out = Component.empty();
        String[] t = usage.split(" ");
        for (int i = 0; i < t.length; i++) {
            String w = t[i];
            String c = w.startsWith("<") ? "req" : w.startsWith("[") ? "opt" : "hi";
            out = out.append(Component.text(i == 0 ? w : " " + w, l().color(c)));
        }
        return out;
    }

    /** 入力欄に貼る文字: 固定部分(最初の <> や [] の手前)+空白。 */
    private static String suggestText(String usage) {
        StringBuilder sb = new StringBuilder();
        for (String w : usage.split(" ")) {
            if (w.startsWith("<") || w.startsWith("[")) break;
            sb.append(w).append(' ');
        }
        return sb.toString();
    }

    private Component hover(Entry e, boolean run) {
        Component h = colorUsage(e.usage()).append(Component.newline()).append(Component.text(e.desc(), l().color("dim")));
        if (!e.example().isEmpty()) h = h.append(Component.newline()).append(Component.text(l().plain("ui.d-example") + ": ", l().color("dim")))
                .append(Component.text(example(e), l().color("hi")));
        h = h.append(Component.newline()).append(Component.text(l().plain("ui.hover-perm").replace("<perm>", e.perm()), l().color("dim")));
        return h.append(Component.newline()).append(Component.text(l().plain(run ? "ui.hover-run" : "ui.hover-click"), l().color("acc")));
    }

    /** クリックで入力欄に貼れる 1 行(コマンド + 説明)。ホバーで詳細。 */
    Component cmdLine(Entry e) {
        Component cmd = colorUsage(e.usage()).clickEvent(ClickEvent.suggestCommand(suggestText(e.usage()))).hoverEvent(HoverEvent.showText(hover(e, false)));
        return l().get("ui.line", Lang.c("cmd", cmd), Lang.p("desc", e.desc()));
    }

    /** 一覧の名前など、クリックで詳細コマンドを実行するリンク。 */
    Component link(String text, String command, String hoverText) {
        return Component.text(text, l().color("hi")).decoration(TextDecoration.UNDERLINED, false)
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(hoverText == null ? command : hoverText, l().color("dim"))));
    }

    Component link(String text, String command) { return link(text, command, command); }

    /** 次の操作ボタン。run=true なら押すだけで実行、false なら入力欄に貼る。 */
    Component button(String labelKey, String command, boolean run) {
        return Component.text(l().plain(labelKey), l().color("acc"))
                .clickEvent(run ? ClickEvent.runCommand(command) : ClickEvent.suggestCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(command, l().color("dim"))));
    }

    void heading(CommandSender s, String title) { l().send(s, "ui.heading", Lang.p("title", title)); }

    /** 「次の操作」ボタン行(コンソールには出さない)。 */
    void next(CommandSender s, Component... buttons) {
        if (!(s instanceof Player) || buttons.length == 0) return;
        Component steps = Component.empty();
        for (Component b : buttons) steps = steps.append(Component.text(" ")).append(b);
        s.sendMessage(l().get("ui.next-step", Lang.c("steps", steps)));
    }

    /** [前へ] 1/3 [次へ]。base は「/tsmp help」のように、末尾にページ番号を足せるコマンド。 */
    void pager(CommandSender s, String base, int page, int pages) {
        if (pages <= 1) return;
        if (!(s instanceof Player)) { s.sendMessage(page + "/" + pages); return; }
        Component prev = Component.text(l().plain("ui.prev"), page > 1 ? l().color("acc") : l().color("bar"));
        Component next = Component.text(l().plain("ui.next"), page < pages ? l().color("acc") : l().color("bar"));
        if (page > 1) prev = prev.clickEvent(ClickEvent.runCommand(base + " " + (page - 1))).hoverEvent(HoverEvent.showText(Component.text(base + " " + (page - 1), l().color("dim"))));
        if (page < pages) next = next.clickEvent(ClickEvent.runCommand(base + " " + (page + 1))).hoverEvent(HoverEvent.showText(Component.text(base + " " + (page + 1), l().color("dim"))));
        s.sendMessage(l().get("ui.pager", Lang.c("prev", prev), Lang.c("next", next), Lang.p("page", page), Lang.p("pages", pages)));
    }

    /** 取り消せない操作の確認: 説明文 + [確認する] [やめる]。 */
    void confirm(CommandSender s, String command) {
        l().send(s, "confirm-needed", Lang.p("cmd", command));
        if (!(s instanceof Player)) return;
        confirmButtons(s, command, "/tsmp ui-cancel");
    }

    /** [確認する] [やめる] だけを出す(説明文は呼び出し側が出す)。コンソールには出さない。 */
    void confirmButtons(CommandSender s, String yesCommand, String noCommand) {
        if (!(s instanceof Player)) return;
        Component yes = Component.text(l().plain("ui.btn-confirm"), l().color("err")).clickEvent(ClickEvent.runCommand(yesCommand))
                .hoverEvent(HoverEvent.showText(Component.text(yesCommand, l().color("dim"))));
        Component no = Component.text(l().plain("ui.btn-cancel"), l().color("dim")).clickEvent(ClickEvent.runCommand(noCommand))
                .hoverEvent(HoverEvent.showText(Component.text(noCommand, l().color("dim"))));
        s.sendMessage(Component.text(" ").append(yes).append(Component.text("  ")).append(no));
    }

    // ---------- 使い方・ヘルプ ----------
    /** 使い方の誤りに: 見出し + 使えるサブコマンドを 1 行ずつ(クリックで入力、ホバーで詳細) + 実在する名前での例。 */
    void usage(CommandSender s, String key) {
        Entry self = entry(key);
        if (self == null && key.contains("-")) { key = key.substring(0, key.lastIndexOf('-')); self = entry(key); }
        List<Entry> kids = children(s, key);
        heading(s, l().plain("ui.usage-title"));
        List<Entry> lines = new ArrayList<>();
        if (self != null && (kids.isEmpty() || self.run())) lines.add(self);
        lines.addAll(kids);
        for (Entry e : lines) Lang.deliver(s, cmdLine(e));
        Entry exE = !kids.isEmpty() && !(self != null && self.run()) ? kids.get(0) : self;
        if (exE != null && !exE.example().isEmpty()) l().send(s, "ui.example", Lang.p("example", example(exE)));
    }

    private static final int PER_PAGE = 10;

    /** /tsmp help [ページ | コマンド [サブ]] */
    void help(CommandSender s, String[] a) {
        if (a.length == 0 || Edit.isNum(a[0])) { helpOverview(s, a.length == 0 ? 1 : Integer.parseInt(a[0])); return; }
        String id = String.join("-", java.util.Arrays.stream(a).map(x -> x.toLowerCase(Locale.ROOT)).toList());
        Entry e = entry(id);
        if (e == null && a.length == 1) e = entry(a[0].toLowerCase(Locale.ROOT));
        if (e == null || (!allowed(s, e) && children(s, id).isEmpty())) { l().send(s, "ui.help-none", Lang.p("name", String.join(" ", a))); return; }
        List<Entry> kids = children(s, e.id());
        if (!kids.isEmpty()) { helpGroup(s, e, kids, a.length > 1 && Edit.isNum(a[a.length - 1]) ? Integer.parseInt(a[a.length - 1]) : 1); return; }
        helpDetail(s, e);
    }

    private void helpOverview(CommandSender s, int page) {
        List<Entry> tops = tops(s);
        int pages = Math.max(1, (tops.size() + PER_PAGE - 1) / PER_PAGE + 0);
        // グループ見出しを含めて数えると崩れやすいので、コマンド数で分ける
        page = Math.max(1, Math.min(page, pages));
        heading(s, l().plain("ui.help-title") + (pages > 1 ? " " + page + "/" + pages : ""));
        String lastGroup = "";
        for (int i = (page - 1) * PER_PAGE; i < Math.min(tops.size(), page * PER_PAGE); i++) {
            Entry e = tops.get(i);
            if (!e.group().equals(lastGroup)) {
                lastGroup = e.group();
                l().send(s, "ui.group", Lang.p("group", l().plain("help.group." + e.group())));
            }
            Lang.deliver(s, cmdLine(e));
        }
        pager(s, "/tsmp help", page, pages);
        l().send(s, "ui.help-hint");
    }

    private void helpGroup(CommandSender s, Entry parent, List<Entry> kids, int page) {
        int pages = Math.max(1, (kids.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(1, Math.min(page, pages));
        heading(s, "/tsmp " + parent.id().replace('-', ' '));
        if (parent.run()) Lang.deliver(s, cmdLine(parent));
        for (int i = (page - 1) * PER_PAGE; i < Math.min(kids.size(), page * PER_PAGE); i++) Lang.deliver(s, cmdLine(kids.get(i)));
        pager(s, "/tsmp help " + parent.id().replace('-', ' '), page, pages);
        l().send(s, "ui.example", Lang.p("example", example(kids.get(0))));
    }

    private void helpDetail(CommandSender s, Entry e) {
        heading(s, e.id().replace('-', ' '));
        row(s, "ui.d-desc", Component.text(e.desc(), l().color("hi")));
        row(s, "ui.d-usage", colorUsage(e.usage()).clickEvent(ClickEvent.suggestCommand(suggestText(e.usage()))));
        if (!e.note().isEmpty()) row(s, "ui.d-note", Component.text(e.note(), l().color("hi")));
        if (!e.example().isEmpty()) row(s, "ui.d-example", Component.text(example(e), l().color("hi")).clickEvent(ClickEvent.suggestCommand(example(e))));
        row(s, "ui.d-perm", Component.text(e.perm(), l().color("hi")));
    }

    private void row(CommandSender s, String keyLabel, Component val) {
        Lang.deliver(s, l().get("ui.detail-row", Lang.p("key", l().plain(keyLabel)), Lang.c("val", val)));
    }
}
