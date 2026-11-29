package org.lapius7.tsmp;

import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 1 つの表示(ボード・サイドバー・HUD)に並べる複数の項目。
 * 書き方は「項目,項目,…」で、各項目は「spec」か「ラベル=spec」。ラベルに空白は使えない(_ は空白として表示する)。
 */
final class Items {
    private Items() {}

    record Item(String label, Spec spec) {
        String text() { return label == null ? spec.text() : label + "=" + spec.text(); }

        String shown() { return label == null ? spec.label() : label.replace('_', ' '); }
    }

    /** bad = 解釈できなかった部分(無ければ null)。 */
    record Parsed(List<Item> items, String bad, boolean tooMany) {
        boolean ok() { return bad == null && !tooMany && !items.isEmpty(); }
    }

    static Parsed parse(TsmpPlugin pl, String text, int max) {
        List<Item> out = new ArrayList<>();
        if (text == null || text.isBlank()) return new Parsed(out, "", false);
        for (String raw : text.split(",", -1)) {
            String part = raw.trim();
            if (part.isEmpty()) continue;
            String label = null, spec = part;
            int eq = part.indexOf('=');
            if (eq >= 0) {
                label = part.substring(0, eq);
                spec = part.substring(eq + 1);
                if (label.isEmpty() || label.chars().anyMatch(Character::isWhitespace)) return new Parsed(out, part, false);
            }
            Spec sp = pl.resolve(spec);
            if (sp == null) return new Parsed(out, spec, false);
            out.add(new Item(label, sp));
        }
        return new Parsed(out, null, out.size() > max);
    }

    static String join(List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i.text());
        }
        return sb.toString();
    }

    static String labels(List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(i.shown());
        }
        return sb.toString();
    }

    // ---- 描画 ----

    /** 自分の値を項目ごとに 1 行(サイドバー・HUD・ボード用の (b))。 */
    static List<Component> selfLines(TsmpPlugin pl, UUID me, List<Item> items) {
        Lang l = pl.lang();
        List<Component> out = new ArrayList<>();
        for (Item it : items) {
            Metric m = it.spec().metric();
            int r = pl.counters().rank(m, me);
            out.add(l.get("multi.self", Lang.p("label", it.shown()), Lang.p("value", pl.value(m.kind(), pl.counters().get(m, me))),
                    Lang.p("rank", r == 0 ? "-" : r)));
        }
        return out;
    }

    /** 項目ごとのランキングを縦に並べる(見出し + 上位 n 行)。 */
    static List<Component> rankSections(TsmpPlugin pl, List<Item> items, int perItem) {
        Lang l = pl.lang();
        List<Component> out = new ArrayList<>();
        for (Item it : items) {
            Metric m = it.spec().metric();
            out.add(l.get("multi.section", Lang.p("label", it.shown())));
            var rank = pl.ranking(m);
            int n = Math.min(perItem, rank.size());
            if (n == 0) out.add(l.get("multi.empty"));
            for (int i = 0; i < n; i++) {
                var e = rank.get(i);
                out.add(l.get("sidebar.row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(e.uuid())), Lang.p("value", pl.value(m.kind(), e.value()))));
            }
        }
        return out;
    }

    /** 1 人 1 行、項目を横に並べた表(ボードの (b))。最初の項目の多い順。 */
    static List<Component> table(TsmpPlugin pl, List<Item> items, int rows) {
        Lang l = pl.lang();
        List<Component> out = new ArrayList<>();
        out.add(l.get("multi.table-head", Lang.p("labels", String.join(l.plain("multi.table-sep"), items.stream().map(Item::shown).toList()))));
        var rank = pl.ranking(items.get(0).spec().metric());
        int n = Math.min(rows, rank.size());
        if (n == 0) out.add(l.get("multi.empty"));
        for (int i = 0; i < n; i++) {
            UUID u = rank.get(i).uuid();
            List<String> vals = new ArrayList<>();
            for (Item it : items) vals.add(pl.value(it.spec().metric().kind(), pl.counters().get(it.spec().metric(), u)));
            out.add(l.get("multi.table-row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(u)),
                    Lang.p("values", String.join(l.plain("multi.table-sep"), vals))));
        }
        return out;
    }
}
