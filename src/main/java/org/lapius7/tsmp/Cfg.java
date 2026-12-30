package org.lapius7.tsmp;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** config.yml の読み取り結果(不変)。reload のたびに作り直す。 */
final class Cfg {
    final boolean creative;
    final boolean explosion;
    final boolean piston;
    final int pistonRadius;
    final boolean commands;
    final long commandMaxVolume;
    final long undoWindowMs;
    final int maxTracked;
    final Set<String> level = new HashSet<>();
    final Set<String> ignoreBlocks = new HashSet<>();
    final Set<String> ignoreWorlds = new HashSet<>();
    final int flushSeconds;
    final int topSize;
    final Material wandItem;
    final boolean sidebarEnabled;
    final int sidebarRows;
    final int sidebarInterval;
    final String sidebarDefault;
    final boolean sidebarAllPersist;
    final boolean sidebarAllHide;
    final boolean sidebarAllAnnounce;
    final Map<String, AreaType> types = new HashMap<>();
    final boolean logEnabled;
    final int logRetentionDays;
    final long logMaxRows;
    final int rollbackMax;
    final int rollbackPerTick;
    final long projectIdleMs;
    final boolean boardsEnabled;
    final int boardsInterval;
    final int maxItems;
    final String hudDefault;
    final int hudInterval;
    final int pingEveryMs;
    final int pingGood;
    final int pingBad;

    Cfg(FileConfiguration c) {
        creative = c.getBoolean("count.creative", false);
        explosion = c.getBoolean("count.explosion", false);
        piston = c.getBoolean("count.piston", false);
        pistonRadius = Math.max(1, c.getInt("count.piston-radius", 24));
        commands = c.getBoolean("count.commands", false);
        commandMaxVolume = Math.max(1, c.getLong("count.command-max-volume", 1_000_000L));
        undoWindowMs = Math.max(0, c.getLong("anti-abuse.undo-window-seconds", 10)) * 1000L;
        maxTracked = Math.max(8, c.getInt("anti-abuse.max-tracked-positions", 128));
        for (String s : c.getStringList("leveling.blocks")) {
            Material m = Material.matchMaterial(s);
            if (m != null) level.add(m.name());
        }
        for (String s : c.getStringList("ignore-blocks")) {
            Material m = Material.matchMaterial(s);
            if (m != null) ignoreBlocks.add(m.name());
        }
        ignoreWorlds.addAll(c.getStringList("ignore-worlds"));
        flushSeconds = Math.max(1, c.getInt("flush-seconds", 10));
        topSize = Math.max(1, Math.min(50, c.getInt("top-size", 10)));
        Material w = Material.matchMaterial(c.getString("wand.item", "STICK"));
        wandItem = w != null ? w : Material.STICK;
        sidebarEnabled = c.getBoolean("sidebar.enabled", true);
        sidebarRows = Math.max(1, Math.min(14, c.getInt("sidebar.rows", 10)));
        sidebarInterval = Math.max(5, c.getInt("sidebar.interval-ticks", 20));
        sidebarDefault = c.getString("sidebar.default", "off");
        sidebarAllPersist = c.getBoolean("sidebar.all.persist", true);
        sidebarAllHide = c.getBoolean("sidebar.all.allow-personal-hide", true);
        sidebarAllAnnounce = c.getBoolean("sidebar.all.announce", true);
        logEnabled = c.getBoolean("log.enabled", true);
        logRetentionDays = c.getInt("log.retention-days", 14);
        logMaxRows = c.getLong("log.max-rows", 2_000_000L);
        rollbackMax = Math.max(1, c.getInt("rollback.max-blocks", 20000));
        rollbackPerTick = Math.max(1, c.getInt("rollback.blocks-per-tick", 200));
        projectIdleMs = Math.max(5, c.getInt("project.idle-seconds", 120)) * 1000L;
        boardsEnabled = c.getBoolean("boards.enabled", true);
        boardsInterval = Math.max(1, c.getInt("boards.interval-seconds", 5));
        maxItems = Math.max(1, Math.min(8, c.getInt("display.max-items", 5)));
        hudDefault = c.getString("hud.default", "off");
        hudInterval = Math.max(2, c.getInt("hud.interval-ticks", 10));
        pingEveryMs = Math.max(1, c.getInt("ping.interval-seconds", 3)) * 1000 - 100;
        pingGood = c.getInt("ping.good-below", 80);
        pingBad = Math.max(pingGood, c.getInt("ping.bad-from", 180));
        var sec = c.getConfigurationSection("area-types");
        if (sec != null) {
            for (String k : sec.getKeys(false)) {
                var t = sec.getConfigurationSection(k);
                if (t == null) continue;
                EnumSet<Kind> ks = EnumSet.noneOf(Kind.class);
                for (String x : t.getStringList("count")) {
                    Kind kk = Kind.of(x);
                    if (kk != null && kk.scoped()) ks.add(kk);
                }
                Kind pr = Kind.of(t.getString("progress", "place"));
                String key = k.toLowerCase(java.util.Locale.ROOT);
                types.put(key, new AreaType(key, t.getString("label", k), ks, pr != null && pr.scoped() ? pr : Kind.PLACE));
            }
        }
        if (!types.containsKey("all"))
            types.put("all", new AreaType("all", "all", EnumSet.of(Kind.PLACE, Kind.BREAK, Kind.LEVEL, Kind.MOVE), Kind.PLACE));
    }

    AreaType type(String key) {
        AreaType t = key == null ? null : types.get(key.toLowerCase(java.util.Locale.ROOT));
        return t != null ? t : types.get("all");
    }
}
