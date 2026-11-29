package org.lapius7.tsmp;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/** %tsmp_...%。メモリだけを参照する(ブロックしない)。 */
final class Papi extends PlaceholderExpansion {
    private final TsmpPlugin pl;

    Papi(TsmpPlugin pl) { this.pl = pl; }

    @Override public @NotNull String getIdentifier() { return "tsmp"; }
    @Override public @NotNull String getAuthor() { return "Lapius7"; }
    @Override public @NotNull String getVersion() { return pl.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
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
            int r = pl.counters().rank(s.metric(), player.getUniqueId());
            return r == 0 ? "-" : Integer.toString(r);
        }
        if (lp.startsWith("label_")) {
            Spec s = pl.resolve(params.substring(6));
            return s == null ? null : s.label();
        }
        if (lp.startsWith("progress_") || lp.startsWith("remaining_") || lp.startsWith("eta_")) {
            Area a = pl.area(params.substring(params.indexOf('_') + 1));
            if (a == null) return null;
            Progress.Info i = pl.progress().info(a);
            if (lp.startsWith("progress_")) return String.format(Locale.ROOT, "%.1f", i.pct());
            if (lp.startsWith("remaining_")) return pl.value(Kind.PLACE, i.remaining());
            return i.etaMs() < 0 ? pl.lang().plain("fmt.unknown") : pl.dur(i.etaMs());
        }
        switch (lp) {
            case "area" -> {
                Area a = areaOf(player);
                return a == null ? pl.lang().plain("papi.no-area") : a.name();
            }
            case "area_type" -> {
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
        return pl.value(s.metric().kind(), pl.counters().get(s.metric(), player.getUniqueId()));
    }

    private Area areaOf(OfflinePlayer op) {
        var p = op == null ? null : op.getPlayer();
        if (p == null) return null;
        var l = p.getLocation();
        Area[] as = pl.areaIndex().at(p.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        return as.length > 0 ? as[0] : null;
    }
}
