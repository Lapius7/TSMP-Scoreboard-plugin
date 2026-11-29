package org.lapius7.tsmp;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/** %tsmp_...%。メモリだけを参照する(ブロックしない)。 */
final class Papi extends PlaceholderExpansion {
    private final TsmpPlugin pl;

    Papi(TsmpPlugin pl) { this.pl = pl; this.ev = new VarEval(pl); }

    @Override public @NotNull String getIdentifier() { return "tsmp"; }
    @Override public @NotNull String getAuthor() { return "Lapius7"; }
    @Override public @NotNull String getVersion() { return pl.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }

    private final VarEval ev;

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) { return ev.eval(player, params); }
}
