package org.lapius7.tsmp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

public final class TsmpPlugin extends JavaPlugin {
    static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_\\-]{1,32}");

    private Store store;
    private Lang lang;
    private final Counters counters = new Counters();
    private volatile Cfg cfg;
    private volatile AreaIndex areaIdx = new AreaIndex(List.of());
    private volatile List<Area> areas = List.of();
    private final Map<String, Project> projects = new ConcurrentHashMap<>();
    private volatile Project[] active = new Project[0];
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, String>> prefs = new ConcurrentHashMap<>();
    private final AtomicInteger nextArea = new AtomicInteger(1);
    private final AtomicInteger nextProject = new AtomicInteger(1);
    private final Map<Metric, Object[]> rankCache = new ConcurrentHashMap<>();
    final AtomicLong ignoredCount = new AtomicLong();
    private Sidebar sidebar;
    private Collector collector;
    private BlockLog blockLog;
    private Progress progress;
    private Hud hud;
    private Boards boards;
    private Rollback rollback;
    private org.bukkit.scheduler.BukkitTask sampleTask;
    private Object papi;
    private org.bukkit.scheduler.BukkitTask flushTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        lang = new Lang(this);
        lang.load();
        cfg = new Cfg(getConfig());
        store = new Store(getLogger());
        try {
            getDataFolder().mkdirs();
            store.open(new File(getDataFolder(), getConfig().getString("database.file", "data.db")).toPath());
            store.loadCounters(counters::load);
            names.putAll(store.loadPlayers());
            prefs.putAll(store.loadPrefs());
            List<Area> al = store.loadAreas();
            areas = List.copyOf(al);
            for (Area a : al) nextArea.accumulateAndGet(a.id() + 1, Math::max);
            for (Project p : store.loadProjects()) {
                projects.put(p.name.toLowerCase(Locale.ROOT), p);
                nextProject.accumulateAndGet(p.id + 1, Math::max);
            }
        } catch (Exception e) {
            getLogger().severe("Failed to open database: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        rebuild();

        collector = new Collector(this);
        getServer().getPluginManager().registerEvents(collector, this);
        var cmd = new Commands(this);
        var pc = getCommand("tsmp");
        pc.setExecutor(cmd);
        pc.setTabCompleter(cmd);
        sidebar = new Sidebar(this);
        getServer().getPluginManager().registerEvents(sidebar, this);
        sidebar.start();
        blockLog = new BlockLog(store);
        progress = new Progress(this);
        hud = new Hud(this);
        getServer().getPluginManager().registerEvents(hud, this);
        hud.start();
        boards = new Boards(this);
        rollback = new Rollback(this);
        try {
            boards.load(store.loadBoards());
        } catch (Exception e) {
            getLogger().warning("Failed to load boards: " + e);
        }
        boards.start();
        startFlush();
        blockLog.prune(cfg.logRetentionDays, cfg.logMaxRows);
        sampleTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this, progress::sample, 200L, 200L);

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try {
                var p = new Papi(this);
                p.register();
                papi = p;
            } catch (Throwable t) {
                getLogger().warning("PlaceholderAPI hook failed: " + t);
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) playerSeen(p);
        getLogger().info("Loaded " + areas.size() + " areas, " + projects.size() + " projects.");
    }

    @Override
    public void onDisable() {
        if (flushTask != null) flushTask.cancel();
        if (sampleTask != null) sampleTask.cancel();
        if (sidebar != null) sidebar.stop();
        if (hud != null) hud.stop();
        if (boards != null) boards.stop();
        if (papi instanceof Papi p) p.unregister();
        if (store != null) {
            store.flush(counters.drainDirty());
            if (blockLog != null) blockLog.flush();
            store.close();
        }
    }

    private void startFlush() {
        if (flushTask != null) flushTask.cancel();
        long t = cfg.flushSeconds * 20L;
        flushTask = Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
            store.flush(counters.drainDirty());
            blockLog.flush();
        }, t, t);
    }

    void reload() {
        reloadConfig();
        lang.load();
        cfg = new Cfg(getConfig());
        rankCache.clear();
        startFlush();
        sidebar.restart();
        hud.restart();
        boards.restart();
    }

    // ---- アクセサ ----
    Store store() { return store; }
    Lang lang() { return lang; }
    Cfg cfg() { return cfg; }
    Counters counters() { return counters; }
    Sidebar sidebar() { return sidebar; }
    Collector collector() { return collector; }
    BlockLog blockLog() { return blockLog; }
    Progress progress() { return progress; }
    Hud hud() { return hud; }
    Boards boards() { return boards; }
    Rollback rollback() { return rollback; }
    List<Area> areas() { return areas; }
    Collection<Project> projects() { return projects.values(); }
    Project[] activeProjects() { return active; }
    AreaIndex areaIndex() { return areaIdx; }

    Area area(String name) {
        if (name == null) return null;
        for (Area a : areas) if (a.name().equalsIgnoreCase(name)) return a;
        return null;
    }

    Area areaById(int id) {
        for (Area a : areas) if (a.id() == id) return a;
        return null;
    }

    Project project(String name) { return name == null ? null : projects.get(name.toLowerCase(Locale.ROOT)); }

    private void rebuild() {
        areaIdx = new AreaIndex(areas);
        List<Project> l = new ArrayList<>();
        for (Project p : projects.values()) if (p.active()) l.add(p);
        active = l.toArray(new Project[0]);
    }

    // ---- エリア・プロジェクトの更新(メインスレッドから) ----
    int newAreaId() { return nextArea.getAndIncrement(); }
    int newProjectId() { return nextProject.getAndIncrement(); }

    void putArea(Area a) {
        List<Area> l = new ArrayList<>(areas);
        l.removeIf(x -> x.id() == a.id());
        l.add(a);
        areas = List.copyOf(l);
        store.saveArea(a);
        rebuild();
    }

    void removeArea(Area a) {
        List<Area> l = new ArrayList<>(areas);
        l.removeIf(x -> x.id() == a.id());
        areas = List.copyOf(l);
        counters.removeScope('A', a.id());
        store.deleteScope("areas", a.id(), 'A');
        // このエリアに紐づくプロジェクトは全域扱いに戻さず、終了させる(誤集計を避ける)
        for (Project p : projects.values()) {
            if (p.areaId == a.id() && p.active()) {
                p.endedAt = System.currentTimeMillis();
                store.saveProject(p);
            }
        }
        rebuild();
        rankCache.clear();
    }

    void putProject(Project p) {
        projects.put(p.name.toLowerCase(Locale.ROOT), p);
        store.saveProject(p);
        rebuild();
    }

    void removeProject(Project p) {
        projects.remove(p.name.toLowerCase(Locale.ROOT));
        counters.removeScope('P', p.id);
        store.deleteScope("projects", p.id, 'P');
        rebuild();
        rankCache.clear();
    }

    void clearScope(char scope, int sid) {
        counters.removeScope(scope, sid);
        store.clearCounters(scope, sid);
        rankCache.clear();
    }

    // ---- 集計 ----

    /** 1件の変更を全体・エリア・進行中プロジェクトへ加算する(メモリのみ。DB には触らない)。 */
    void apply(UUID u, Kind kind, String block, String world, int x, int y, int z, long d) {
        Cfg cf = cfg;
        boolean lvl = kind == Kind.BREAK && block != null && cf.level.contains(block);
        boolean timed = d > 0 && (kind == Kind.BREAK || kind == Kind.PLACE);
        long now = timed ? System.currentTimeMillis() : 0;
        counters.add(Metric.global(kind), u, d);
        if (block != null && (kind == Kind.BREAK || kind == Kind.PLACE)) counters.add(new Metric('G', 0, kind, block), u, d);
        if (lvl) counters.add(Metric.global(Kind.LEVEL), u, d);
        Area[] as = areaIdx.at(world, x, y, z);
        for (Area a : as) {
            AreaType t = cf.type(a.type());
            addScoped('A', a.id(), t, kind, lvl, u, d, timed, now, cf);
        }
        for (Project p : active) {
            AreaType t = null;
            if (p.areaId != 0) {
                Area pa = null;
                for (Area a : as) if (a.id() == p.areaId) { pa = a; break; }
                if (pa == null) continue;
                t = cf.type(pa.type());
            }
            addScoped('P', p.id, t, kind, lvl, u, d, timed, now, cf);
        }
    }

    private void addScoped(char scope, int id, AreaType t, Kind kind, boolean lvl, UUID u, long d, boolean timed, long now, Cfg cf) {
        boolean main = t == null || t.counts(kind);
        if (main) counters.add(new Metric(scope, id, kind, Metric.ALL), u, d);
        if (lvl && (t == null || t.counts(Kind.LEVEL))) counters.add(new Metric(scope, id, Kind.LEVEL, Metric.ALL), u, d);
        if (timed && main) counters.touch(new Metric(scope, id, Kind.TIME, Metric.ALL), u, now, cf.projectIdleMs);
    }

    private static boolean contains(Area[] as, int id) {
        for (Area a : as) if (a.id() == id) return true;
        return false;
    }

    /** /fill のような範囲の変更。エリアとの重なりの体積だけ加算する(概算)。 */
    void applyVolume(UUID u, Kind kind, String block, String world, int ax, int ay, int az, int bx, int by, int bz, long volume) {
        counters.add(Metric.global(kind), u, volume);
        if (block != null) counters.add(new Metric('G', 0, kind, block), u, volume);
        for (Area a : areas) {
            if (!a.world().equals(world)) continue;
            long o = a.overlap(ax, ay, az, bx, by, bz);
            if (o <= 0) continue;
            if (!cfg.type(a.type()).counts(kind)) continue;
            counters.add(new Metric('A', a.id(), kind, Metric.ALL), u, o);
            for (Project p : active) if (p.areaId == a.id()) counters.add(new Metric('P', p.id, kind, Metric.ALL), u, o);
        }
        for (Project p : active) if (p.areaId == 0) counters.add(new Metric('P', p.id, kind, Metric.ALL), u, volume);
    }

    // ---- プレイヤー名 ----
    void playerSeen(Player p) {
        String old = names.put(p.getUniqueId(), p.getName());
        if (!p.getName().equals(old)) store.savePlayer(p.getUniqueId(), p.getName());
    }

    String nameOf(UUID u) {
        String n = names.get(u);
        if (n != null) return n;
        String o = Bukkit.getOfflinePlayer(u).getName();
        return o != null ? o : u.toString().substring(0, 8);
    }

    UUID uuidOf(String name) {
        for (var e : names.entrySet()) if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        return null;
    }

    Collection<String> knownNames() { return names.values(); }

    // ---- ランキング(1秒キャッシュ) ----
    List<Counters.Entry> ranking(Metric m) {
        long now = System.currentTimeMillis();
        Object[] c = rankCache.get(m);
        if (c != null && now - (Long) c[0] < 1000) {
            @SuppressWarnings("unchecked") List<Counters.Entry> l = (List<Counters.Entry>) c[1];
            return l;
        }
        List<Counters.Entry> l = counters.sorted(m);
        rankCache.put(m, new Object[]{now, l});
        return l;
    }

    // ---- 設定(プレイヤーごと) ----
    String pref(UUID u, String k) {
        var m = prefs.get(u);
        return m == null ? null : m.get(k);
    }

    void setPref(UUID u, String k, String v) {
        if (v == null) {
            var m = prefs.get(u);
            if (m != null) m.remove(k);
        } else {
            prefs.computeIfAbsent(u, x -> new ConcurrentHashMap<>()).put(k, v);
        }
        store.savePref(u, k, v);
    }

    // ---- 表示用の整形 ----
    String dur(long ms) {
        long s = Math.max(0, ms) / 1000;
        long d = s / 86400, h = s % 86400 / 3600, m = s % 3600 / 60;
        if (d > 0) return lang.str("fmt.dhm", "d", d, "h", h, "m", m);
        if (h > 0) return lang.str("fmt.hm", "h", h, "m", m);
        if (m > 0) return lang.str("fmt.m", "m", m);
        return lang.str("fmt.s", "s", s);
    }

    String value(Kind k, long v) { return k == Kind.TIME ? dur(v) : String.format(Locale.ROOT, "%,d", v); }

    String when(long ts) {
        return java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
                .format(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ts), java.time.ZoneId.systemDefault()));
    }

    String whenFull(long ts) {
        return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .format(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ts), java.time.ZoneId.systemDefault()));
    }

    Session session(UUID u) { return collector.session(u); }

    // ---- スペック解決 ----
    String kindLabel(Kind k) { return lang.plain("kind." + k.key); }

    /** "mined" / "placed.STONE" / "area.farm.place" / "project.p1.break" など。無効なら null。 */
    Spec resolve(String text) {
        if (text == null || text.isBlank()) return null;
        String[] t = text.trim().split("\\.", -1);
        String head = t[0].toLowerCase(Locale.ROOT);
        if (t.length == 1) {
            Kind k = Kind.of(head);
            return k == null ? null : new Spec(Metric.global(k), lang.str("label.global", "kind", kindLabel(k)), k.key);
        }
        switch (head) {
            case "block", "mined", "placed" -> {
                Kind k = head.equals("placed") ? Kind.PLACE : Kind.BREAK;
                Material m = Material.matchMaterial(String.join(".", java.util.Arrays.copyOfRange(t, 1, t.length)));
                if (m == null || !m.isBlock()) return null;
                return new Spec(new Metric('G', 0, k, m.name()), lang.str("label.block", "block", m.name(), "kind", kindLabel(k)),
                        (k == Kind.PLACE ? "placed." : "block.") + m.name());
            }
            case "area" -> {
                if (t.length != 3) return null;
                Area a = area(t[1]);
                Kind k = Kind.of(t[2]);
                if (a == null || k == null) return null;
                return new Spec(new Metric('A', a.id(), k, Metric.ALL), lang.str("label.area", "name", a.name(), "kind", kindLabel(k)),
                        "area." + a.name() + "." + k.key);
            }
            case "project" -> {
                if (t.length != 3) return null;
                Project p = project(t[1]);
                Kind k = Kind.of(t[2]);
                if (p == null || k == null) return null;
                return new Spec(new Metric('P', p.id, k, Metric.ALL), lang.str("label.project", "name", p.name, "kind", kindLabel(k)),
                        "project." + p.name + "." + k.key);
            }
            default -> {
                return null;
            }
        }
    }

    /** 全項目の補完候補。 */
    List<String> specCandidates() {
        List<String> l = new ArrayList<>();
        for (Kind k : Kind.values()) l.add(k.key);
        l.add("mined");
        l.add("placed");
        for (String b : counters.knownBlocks()) l.add("block." + b);
        for (Area a : areas) for (Kind k : Kind.values()) l.add("area." + a.name() + "." + k.key);
        for (Project p : projects.values()) for (Kind k : Kind.values()) l.add("project." + p.name + "." + k.key);
        return l;
    }

    Map<String, String> snapshotPrefs(UUID u) { return new HashMap<>(prefs.getOrDefault(u, Map.of())); }
}
