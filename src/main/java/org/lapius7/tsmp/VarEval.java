package org.lapius7.tsmp;

import org.bukkit.OfflinePlayer;

import java.util.Locale;

/** %tsmp_...% の中身。PlaceholderAPI に依存しない(メモリだけを参照し、ブロックしない)。 */
final class VarEval {
    private final TsmpPlugin pl;

    VarEval(TsmpPlugin pl) { this.pl = pl; }

    /** 変数 1 つの値。未知の名前は null。PlaceholderAPI が無くても動く(/tsmp vars も同じ値を使う)。 */
    String eval(OfflinePlayer player, String params) {
        String lp = params.toLowerCase(Locale.ROOT);
        if (lp.startsWith("top_")) {
            // top_name_<n>_<spec> / top_value_<n>_<spec>
            String[] t = params.split("_", 4);
            if (t.length < 4) return null;
            Spec s = pl.resolve(t[3]);
            int n;
            try { n = Integer.parseInt(t[2]); } catch (NumberFormatException e) { return null; }
            if (s == null || n < 1) return null;
            var r = pl.ranking(s.metric());
            boolean name = t[1].equalsIgnoreCase("name");
            if (!name && !t[1].equalsIgnoreCase("value")) return null;
            if (n > r.size()) return name ? pl.lang().plain("papi.empty-name") : "0";
            return name ? pl.nameOf(r.get(n - 1).uuid()) : pl.value(s.metric().kind(), r.get(n - 1).value());
        }
        if (lp.startsWith("rank_")) {
            Spec s = pl.resolve(params.substring(5));
            if (s == null) return null;
            if (player == null) return "-";
            int r = pl.rankOf(s.metric(), player.getUniqueId());
            return r == 0 ? "-" : Integer.toString(r);
        }
        if (lp.startsWith("label_")) {
            Spec s = pl.resolve(params.substring(6));
            return s == null ? null : s.label();
        }
        if (lp.startsWith("progress_") || lp.startsWith("remaining_")) {
            Area a = pl.zone(params.substring(params.indexOf('_') + 1));
            if (a == null) return null;
            Progress.Info i = pl.progress().info(a);
            if (lp.startsWith("progress_")) return String.format(Locale.ROOT, "%.1f", i.pct());
            return pl.value(Kind.PLACE, i.remaining());
        }
        if (lp.startsWith("total_")) {
            Spec s = pl.resolve(params.substring(6));
            return s == null ? null : s.metric().live() ? "-" : pl.value(s.metric().kind(), pl.counters().total(s.metric()));
        }
        switch (lp) {
            case "zone" -> {
                Area a = areaOf(player);
                return a == null ? pl.lang().plain("papi.no-zone") : a.name();
            }
            case "zone_type" -> {
                Area a = areaOf(player);
                return a == null ? "" : pl.cfg().type(a.type()).label();
            }
            case "project" -> {
                for (Project p : pl.activeProjects()) return p.name;
                return pl.lang().plain("papi.no-project");
            }
            case "session_break", "session_place" -> {
                if (player == null) return "0";
                Session s = pl.collector().sessionOrNull(player.getUniqueId());
                return s == null ? "0" : Long.toString(s.total(lp.endsWith("break") ? 0 : 1));
            }
            default -> { }
        }
        Spec s = pl.resolve(params);
        if (s == null) return null;
        if (player == null) return "0";
        return pl.value(s.metric().kind(), pl.valueOf(s.metric(), player.getUniqueId()));
    }

    private Area areaOf(OfflinePlayer op) {
        var p = op == null ? null : op.getPlayer();
        if (p == null) return null;
        var l = p.getLocation();
        Area[] as = pl.zonesAt(p.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        return as.length > 0 ? as[0] : null;
    }
}
