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
            int r = pl.rankOf(m, me);
            out.add(l.get("multi.self", Lang.p("label", it.shown()), Lang.c("value", pl.colored(m.kind(), pl.valueOf(m, me))),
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
                out.add(l.get("sidebar.row", Lang.p("rank", i + 1), Lang.p("name", pl.nameOf(e.uuid())), Lang.c("value", pl.colored(m.kind(), e.value()))));
            }
        }
        return out;
    }

    /** 既定フォント(等幅でない)での 1 文字の送り幅(px)。列を空白で揃えるための近似。 */
    static int px(String t) {
        int w = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            w += switch (c) {
                case ' ' -> 4;
                case 'i', '!', '.', ',', ':', ';', '|', '\'' -> 2;
                case 'l', '`' -> 3;
                case 'I', 't', '[', ']', '(', ')', '{', '}', '*', '"' -> 4;
                case 'f', 'k', '<', '>' -> 5;
                case '@', '~' -> 7;
                default -> c < 0x2E80 ? 6 : 9;
            };
        }
        return w;
    }

    /** 空白(4px)で target px に近づける。right なら左側に足す。 */
    static String pad(String t, int target, boolean right) {
        int n = Math.max(0, Math.round((target - px(t)) / 4f));
        String sp = " ".repeat(n);
        return right ? sp + t : t + sp;
    }

    /** 1 人 1 行、項目を横に並べた表(ボードの table)。最初の項目の多い順。名前は左、値は右に、空白で桁を揃える。 */
    static List<Component> table(TsmpPlugin pl, List<Item> items, int rows) {
        Lang l = pl.lang();
        List<Component> out = new ArrayList<>();
        var rank = pl.ranking(items.get(0).spec().metric());
        int n = Math.min(rows, rank.size());
        int k = items.size();
        List<String> heads = new ArrayList<>();
        for (Item it : items) heads.add(it.shown());
        String[] rk = new String[n], nm = new String[n];
        String[][] vs = new String[n][k];
        long[][] raw = new long[n][k];
        int rw = px("#"), nw = px(l.plain("multi.col-name-head"));
        int[] vw = new int[k];
        for (int j = 0; j < k; j++) vw[j] = px(heads.get(j));
        for (int i = 0; i < n; i++) {
            UUID u = rank.get(i).uuid();
            rk[i] = (i + 1) + ".";
            nm[i] = pl.nameOf(u);
            rw = Math.max(rw, px(rk[i]));
            nw = Math.max(nw, px(nm[i]));
            for (int j = 0; j < k; j++) {
                Item it = items.get(j);
                vs[i][j] = pl.value(it.spec().metric().kind(), raw[i][j] = pl.valueOf(it.spec().metric(), u));
                vw[j] = Math.max(vw[j], px(vs[i][j]));
            }
        }
        String gap = l.plain("multi.col-gap");
        Component h = l.get("multi.col-rank", Lang.p("v", pad("#", rw, true))).append(Component.text(gap))
                .append(l.get("multi.col-head", Lang.p("v", pad(l.plain("multi.col-name-head"), nw, false))));
        for (int j = 0; j < k; j++) h = h.append(Component.text(gap)).append(l.get("multi.col-head", Lang.p("v", pad(heads.get(j), vw[j], true))));
        out.add(h);
        if (n == 0) out.add(l.get("multi.empty"));
        for (int i = 0; i < n; i++) {
            Component r = l.get("multi.col-rank", Lang.p("v", pad(rk[i], rw, true))).append(Component.text(gap))
                    .append(l.get("multi.col-name", Lang.p("v", pad(nm[i], nw, false))));
            for (int j = 0; j < k; j++) r = r.append(Component.text(gap)).append(l.get("multi.col-value", Lang.c("v", pl.tint(items.get(j).spec().metric().kind(), raw[i][j], pad(vs[i][j], vw[j], true)))));
            out.add(r);
        }
        return out;
    }
}
