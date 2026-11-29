package org.lapius7.tsmp;

import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** ボード・サイドバー・HUD に共通の「見た目の設定」と、その edit 操作。 */
final class Edit {
    private Edit() {}

    enum Target {
        BOARD(List.of("items", "add", "remove", "move", "label", "title", "rows", "mode", "interval", "scale", "bg", "here"), List.of("rank", "table"), 1, 20),
        SIDEBAR(List.of("items", "add", "remove", "move", "label", "title", "rows", "mode"), List.of("self", "rank"), 1, 14),
        HUD(List.of("items", "add", "remove", "move", "label", "mode"), List.of("self"), 1, 1);

        final List<String> ops;
        final List<String> modes;
        final int minRows, maxRows;

        Target(List<String> ops, List<String> modes, int minRows, int maxRows) {
            this.ops = ops; this.modes = modes; this.minRows = minRows; this.maxRows = maxRows;
        }
    }

    /** 編集中の設定。null の title / interval 0 は既定の意味。 */
    static final class Layout {
        List<Items.Item> items = new ArrayList<>();
        String title;
        int rows = 10;
        String mode;
        int interval;
        double scale = 1.0;
        int bg = 110;
    }

    static boolean apply(TsmpPlugin pl, CommandSender to, Layout lo, Target t, String[] a) {
        Lang l = pl.lang();
        String op = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        String[] r = a.length == 0 ? a : java.util.Arrays.copyOfRange(a, 1, a.length);
        int max = pl.cfg().maxItems;
        if (!t.ops.contains(op) || op.equals("here")) {
            l.send(to, "edit.unknown-op", Lang.p("op", a.length == 0 ? "-" : a[0]), Lang.p("ops", String.join(", ", t.ops)));
            return false;
        }
        switch (op) {
            case "items" -> {
                if (r.length == 0) { l.send(to, "edit.need-arg", Lang.p("op", op), Lang.p("arg", l.plain("edit.arg.items"))); return false; }
                Items.Parsed ps = Items.parse(pl, String.join(",", r), max);
                if (!check(pl, to, ps, max)) return false;
                lo.items = new ArrayList<>(ps.items());
            }
            case "add" -> {
                if (r.length == 0) { l.send(to, "edit.need-arg", Lang.p("op", op), Lang.p("arg", l.plain("edit.arg.item"))); return false; }
                Items.Parsed ps = Items.parse(pl, String.join(",", r), max);
                if (!check(pl, to, ps, max)) return false;
                List<Items.Item> n = new ArrayList<>(lo.items);
                n.addAll(ps.items());
                if (n.size() > max) { l.send(to, "edit.too-many", Lang.p("max", max)); return false; }
                lo.items = n;
            }
            case "remove" -> {
                if (r.length == 0) { l.send(to, "edit.need-arg", Lang.p("op", op), Lang.p("arg", l.plain("edit.arg.index"))); return false; }
                int i = find(pl, lo.items, String.join(" ", r));
                if (i < 0) { noItem(l, to, lo, String.join(" ", r)); return false; }
                if (lo.items.size() <= 1) { l.send(to, "edit.last-item"); return false; }
                lo.items = new ArrayList<>(lo.items);
                lo.items.remove(i);
            }
            case "move" -> {
                if (r.length < 2) { l.send(to, "edit.need-arg", Lang.p("op", op), Lang.p("arg", l.plain("edit.arg.move"))); return false; }
                int i = find(pl, lo.items, r[0]), j = isNum(r[1]) ? Integer.parseInt(r[1]) - 1 : -1;
                if (i < 0) { noItem(l, to, lo, r[0]); return false; }
                if (j < 0 || j >= lo.items.size()) { l.send(to, "edit.bad-index", Lang.p("max", lo.items.size())); return false; }
                lo.items = new ArrayList<>(lo.items);
                lo.items.add(j, lo.items.remove(i));
            }
            case "label" -> {
                if (r.length < 2) { l.send(to, "edit.need-arg", Lang.p("op", op), Lang.p("arg", l.plain("edit.arg.label"))); return false; }
                int i = find(pl, lo.items, r[0]);
                if (i < 0) { noItem(l, to, lo, r[0]); return false; }
                String v = String.join("_", java.util.Arrays.copyOfRange(r, 1, r.length));
                boolean reset = v.equalsIgnoreCase("reset") || v.equals("-");
                lo.items = new ArrayList<>(lo.items);
                lo.items.set(i, new Items.Item(reset ? null : v, lo.items.get(i).spec()));
            }
            case "title" -> {
                if (r.length == 0) { l.send(to, "edit.need-arg", Lang.p("op", op), Lang.p("arg", l.plain("edit.arg.title"))); return false; }
                String v = String.join(" ", r);
                lo.title = v.equalsIgnoreCase("reset") ? null : v;
            }
            case "rows" -> {
                if (r.length == 0 || !isNum(r[0]) || Integer.parseInt(r[0]) < t.minRows || Integer.parseInt(r[0]) > t.maxRows) {
                    l.send(to, "edit.bad-number", Lang.p("op", op), Lang.p("range", t.minRows + "〜" + t.maxRows)); return false;
                }
                lo.rows = Integer.parseInt(r[0]);
            }
            case "mode" -> {
                String v = r.length == 0 ? "" : r[0].toLowerCase(Locale.ROOT);
                if (!t.modes.contains(v)) { l.send(to, "edit.bad-mode", Lang.p("mode", r.length == 0 ? "-" : r[0]), Lang.p("modes", String.join(", ", t.modes))); return false; }
                lo.mode = v;
            }
            case "interval" -> {
                if (r.length > 0 && r[0].equalsIgnoreCase("reset")) { lo.interval = 0; break; }
                if (r.length == 0 || !isNum(r[0]) || Integer.parseInt(r[0]) < 1 || Integer.parseInt(r[0]) > 3600) {
                    l.send(to, "edit.bad-number", Lang.p("op", op), Lang.p("range", "1〜3600(reset で既定)")); return false;
                }
                lo.interval = Integer.parseInt(r[0]);
            }
            case "scale" -> {
                double d = r.length == 0 ? Double.NaN : dbl(r[0]);
                if (Double.isNaN(d) || d < 0.25 || d > 8) { l.send(to, "edit.bad-number", Lang.p("op", op), Lang.p("range", "0.25〜8")); return false; }
                lo.scale = d;
            }
            case "bg" -> {
                if (r.length == 0 || !isNum(r[0]) || Integer.parseInt(r[0]) < 0 || Integer.parseInt(r[0]) > 255) {
                    l.send(to, "edit.bad-number", Lang.p("op", op), Lang.p("range", "0〜255")); return false;
                }
                lo.bg = Integer.parseInt(r[0]);
            }
            default -> { return false; }
        }
        return true;
    }

    private static boolean check(TsmpPlugin pl, CommandSender to, Items.Parsed ps, int max) {
        if (ps.bad() != null) { pl.badSpec(to, ps.bad()); return false; }
        if (ps.tooMany()) { pl.lang().send(to, "edit.too-many", Lang.p("max", max)); return false; }
        if (ps.items().isEmpty()) { pl.lang().send(to, "edit.need-arg", Lang.p("op", "items"), Lang.p("arg", pl.lang().plain("edit.arg.items"))); return false; }
        return true;
    }

    private static void noItem(Lang l, CommandSender to, Layout lo, String tok) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < lo.items.size(); i++) names.add((i + 1) + ":" + lo.items.get(i).text());
        l.send(to, "edit.no-item", Lang.p("item", tok), Lang.p("list", String.join(", ", names)));
    }

    /** 番号(1 始まり)・ラベル・項目の綴りのどれかで探す。無ければ -1。 */
    static int find(TsmpPlugin pl, List<Items.Item> items, String tok) {
        if (isNum(tok)) {
            int i = Integer.parseInt(tok) - 1;
            return i >= 0 && i < items.size() ? i : -1;
        }
        for (int i = 0; i < items.size(); i++) {
            Items.Item it = items.get(i);
            if (tok.equalsIgnoreCase(it.label() == null ? "" : it.label()) || tok.equalsIgnoreCase(it.spec().text()) || tok.equalsIgnoreCase(it.shown())) return i;
        }
        Spec sp = pl.resolve(tok);
        if (sp != null) for (int i = 0; i < items.size(); i++) if (items.get(i).spec().text().equalsIgnoreCase(sp.text())) return i;
        return -1;
    }

    static boolean isNum(String s) { return s != null && s.matches("[0-9]{1,6}"); }

    private static double dbl(String s) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return Double.NaN; }
    }
}
