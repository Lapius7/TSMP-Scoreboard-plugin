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
    private final Live live = new Live();
    private volatile String today = java.time.LocalDate.now().toString();
    private long lastPresence, lastPing;
    final AtomicLong ignoredCount = new AtomicLong();
    private Sidebar sidebar;
    private Collector collector;
    private BlockLog blockLog;
    private Progress progress;
    private Hud hud;
    private Boards boards;
    private final Ui ui = new Ui(this);
    private final Menu menu = new Menu(this);
    private final ImportCmd importer = new ImportCmd(this);
    private Rollback rollback;
    private Object papi;
    private org.bukkit.scheduler.BukkitTask flushTask;
    private org.bukkit.scheduler.BukkitTask presenceTask;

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
                p.areaIds = java.util.Arrays.stream(p.areaIds).filter(id -> al.stream().anyMatch(a -> a.id() == id)).toArray();
                projects.put(p.name.toLowerCase(Locale.ROOT), p);
                nextProject.accumulateAndGet(p.id + 1, Math::max);
            }
        } catch (Exception e) {
            getLogger().severe("Failed to open database: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        rebuild();
        counters.dropOldDays(today);
        store.deleteOldDays(today);

        collector = new Collector(this);
        collector.startPreview();
        startPresence();
        getServer().getPluginManager().registerEvents(collector, this);
        var cmd = new Commands(this);
        var pc = getCommand("tsmp");
        pc.setExecutor(cmd);
        pc.setTabCompleter(cmd);
        getServer().getPluginManager().registerEvents(cmd, this);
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

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try {
                var p = new Papi(this);
                p.register();
                papi = p;
            } catch (Throwable t) {
                getLogger().warning("PlaceholderAPI hook failed: " + t);
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) { playerSeen(p); joined(p, p.getLastLogin()); collector.markActive(p.getUniqueId()); }
        seedBasics();
        getLogger().info("Loaded " + areas.size() + " areas, " + projects.size() + " projects.");
    }

    @Override
    public void onDisable() {
        if (flushTask != null) flushTask.cancel();
        if (presenceTask != null) presenceTask.cancel();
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

    /** 活動時間: オンラインで、直近 idle-seconds 以内に動いた・操作したプレイヤーに 1 秒ごとに加算する。 */
    private void startPresence() {
        if (presenceTask != null) presenceTask.cancel();
        lastPresence = System.currentTimeMillis();
        presenceTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            long now = System.currentTimeMillis();
            long idle = cfg.projectIdleMs;
            long el = Math.max(0, Math.min(10_000, now - lastPresence)); // 遅れた分も数える(止まっていた時間は除く)
            lastPresence = now;
            rollDay();
            boolean ping = now - lastPing >= cfg.pingEveryMs;
            if (ping) lastPing = now;
            Metric total = Metric.global(Kind.PLAYTIME), day = new Metric('G', 0, Kind.PLAYTIME, Metric.DAY + today);
            for (Player p : Bukkit.getOnlinePlayers()) {
                UUID u = p.getUniqueId();
                live.sample(p, now, ping);
                counters.add(total, u, el);
                counters.add(day, u, el);
                if (now - collector.lastActive(u) > idle) continue;
                org.bukkit.Location l = p.getLocation();
                if (!collector.eligible(p, l.getWorld())) continue;
                applyTime(u, l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), 1000);
            }
        }, 20L, 20L);
    }

    /** 日付が変わったら、昨日までの日別のプレイ時間を捨てる。 */
    private void rollDay() {
        String d = java.time.LocalDate.now().toString();
        if (d.equals(today)) return;
        today = d;
        counters.dropOldDays(d);
        rankCache.clear();
        store.deleteOldDays(d);
    }

    /** 参加した人: 今の値の記録を始め、プレイ時間などの記録がまだ無ければバニラ統計の通算から始める。 */
    void joined(Player p, long since) {
        UUID u = p.getUniqueId();
        live.join(u, since > 0 ? since : System.currentTimeMillis());
        if (counters.has(Metric.global(Kind.PLAYTIME), u)) return;
        counters.add(Metric.global(Kind.PLAYTIME), u, p.getStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE) * 50L);
        counters.add(Metric.global(Kind.DEATHS), u, p.getStatistic(org.bukkit.Statistic.DEATHS));
        counters.add(Metric.global(Kind.KILLS), u, (long) p.getStatistic(org.bukkit.Statistic.MOB_KILLS) + p.getStatistic(org.bukkit.Statistic.PLAYER_KILLS));
    }

    /** 初回だけ: 今いない人のプレイ時間・死亡数・キル数を、バニラ統計の通算から始める。ファイルは別スレッドで読む。 */
    private void seedBasics() {
        try {
            if (store.loadMeta("seed.basics") != null) return;
        } catch (Exception e) { getLogger().warning("seed.basics load: " + e.getMessage()); return; }
        var who = java.util.Set.copyOf(names.keySet());
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            List<Importer.Item> items = Importer.readBasics(ImportCmd.statsDir(), who);
            Bukkit.getScheduler().runTask(this, () -> {
                java.util.Set<UUID> done = new java.util.HashSet<>();
                for (UUID u : who) if (counters.has(Metric.global(Kind.PLAYTIME), u)) done.add(u);
                for (Importer.Item i : items) if (!done.contains(i.uuid())) counters.add(Metric.global(i.kind()), i.uuid(), i.amount());
                rankCache.clear();
                store.flush(counters.drainDirty());
                store.saveMeta("seed.basics", Long.toString(System.currentTimeMillis()));
                getLogger().info("Started playtime, deaths and kills from vanilla statistics (" + items.size() / 3 + " players).");
            });
        });
    }

    /** 活動時間(ms)を全体・いる場所のエリア・進行中プロジェクトへ加算する。 */
    void applyTime(UUID u, String world, int x, int y, int z, long ms) {
        Cfg cf = cfg;
        counters.add(Metric.global(Kind.TIME), u, ms);
        Area[] as = areaIdx.at(world, x, y, z);
        for (Area a : as) {
            AreaType t = cf.type(a.type());
            if (t.counts(Kind.PLACE) || t.counts(Kind.BREAK) || t.counts(Kind.MOVE)) counters.add(new Metric('A', a.id(), Kind.TIME, Metric.ALL), u, ms);
        }
        for (Project p : active) {
            boolean hit = p.all;
            if (!hit) for (Area a : as) {
                if (!p.has(a.id())) continue;
                AreaType t = cf.type(a.type());
                if (t.counts(Kind.PLACE) || t.counts(Kind.BREAK) || t.counts(Kind.MOVE)) { hit = true; break; }
            }
            if (hit) counters.add(new Metric('P', p.id, Kind.TIME, Metric.ALL), u, ms);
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
    Live live() { return live; }
    Sidebar sidebar() { return sidebar; }
    Collector collector() { return collector; }
    BlockLog blockLog() { return blockLog; }
    Progress progress() { return progress; }
    Hud hud() { return hud; }
    Boards boards() { return boards; }
    Ui ui() { return ui; }

    Menu menu() { return menu; }
    ImportCmd importer() { return importer; }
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

    /** 名前で引ける「ゾーン」(プロジェクト専用の範囲は含めない)。 */
    Area zone(String name) {
        if (name == null) return null;
        for (Area a : areas) if (a.owner() == 0 && a.name().equalsIgnoreCase(name)) return a;
        return null;
    }

    List<Area> zones() { return areas.stream().filter(a -> a.owner() == 0).toList(); }

    /** この座標を含むゾーン(プロジェクト専用の範囲は除く)。 */
    Area[] zonesAt(String world, int x, int y, int z) {
        return java.util.Arrays.stream(areaIdx.at(world, x, y, z)).filter(a -> a.owner() == 0).toArray(Area[]::new);
    }

    Area areaById(int id) {
        for (Area a : areas) if (a.id() == id) return a;
        return null;
    }

    Project project(String name) { return name == null ? null : projects.get(name.toLowerCase(Locale.ROOT)); }

    private void rebuild() {
        areaIdx = new AreaIndex(areas);
        List<Project> l = new ArrayList<>();
        for (Project p : projects.values()) if (p.counting()) l.add(p);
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

    /** エリアを消す。ひも付いていたプロジェクトからは外す(外れたプロジェクトを返す)。 */
    List<Project> removeArea(Area a) {
        List<Area> l = new ArrayList<>(areas);
        l.removeIf(x -> x.id() == a.id());
        areas = List.copyOf(l);
        counters.removeScope('A', a.id());
        store.deleteScope("areas", a.id(), 'A');
        List<Project> detached = new ArrayList<>();
        for (Project p : projects.values()) {
            if (p.has(a.id())) {
                p.removeArea(a.id());
                store.saveProject(p);
                detached.add(p);
            }
        }
        rebuild();
        rankCache.clear();
        return detached;
    }

    void putProject(Project p) {
        projects.put(p.name.toLowerCase(Locale.ROOT), p);
        store.saveProject(p);
        rebuild();
    }

    /** プロジェクトと、それが持つ範囲(owner)を消す。 */
    void removeProject(Project p) {
        projects.remove(p.name.toLowerCase(Locale.ROOT));
        counters.removeScope('P', p.id);
        store.deleteScope("projects", p.id, 'P');
        for (Area a : new ArrayList<>(areas)) {
            if (a.owner() != p.id) continue;
            List<Area> l = new ArrayList<>(areas);
            l.removeIf(x -> x.id() == a.id());
            areas = List.copyOf(l);
            counters.removeScope('A', a.id());
            store.deleteScope("areas", a.id(), 'A');
        }
        rebuild();
        rankCache.clear();
    }

    /** プロジェクトの範囲(所有・ひも付けの両方)。 */
    List<Area> rangesOf(Project p) {
        List<Area> l = new ArrayList<>();
        for (int id : p.areaIds) { Area a = areaById(id); if (a != null) l.add(a); }
        return l;
    }

    /** プロジェクト専用の範囲の内部名(#<id>-<n>)。ゾーン名の規則に合わないので衝突せず、画面にも出さない。 */
    String newRangeName(Project p) {
        for (int i = 1; ; i++) {
            String n = "#" + p.id + "-" + i;
            if (area(n) == null) return n;
        }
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
        counters.add(Metric.global(kind), u, d);
        if (block != null && (kind == Kind.BREAK || kind == Kind.PLACE)) counters.add(new Metric('G', 0, kind, block), u, d);
        if (lvl) counters.add(Metric.global(Kind.LEVEL), u, d);
        Area[] as = areaIdx.at(world, x, y, z);
        for (Area a : as) {
            AreaType t = cf.type(a.type());
            addScoped('A', a.id(), t.counts(kind), t.counts(Kind.LEVEL), kind, lvl, block, u, d);
        }
        // プロジェクトは、当たった範囲が複数あっても 1 回だけ加算する(二重に数えない)。
        for (Project p : active) {
            boolean hit = p.all, main = p.all, lv = p.all;
            if (!p.all) {
                for (Area a : as) {
                    if (!p.has(a.id())) continue;
                    AreaType t = cf.type(a.type());
                    hit = true;
                    main |= t.counts(kind);
                    lv |= t.counts(Kind.LEVEL);
                }
            }
            if (hit) addScoped('P', p.id, main, lv, kind, lvl, block, u, d);
        }
    }

    private void addScoped(char scope, int id, boolean main, boolean lvlOk, Kind kind, boolean lvl, String block, UUID u, long d) {
        if (main) counters.add(new Metric(scope, id, kind, Metric.ALL), u, d);
        if (main && block != null && (kind == Kind.BREAK || kind == Kind.PLACE)) counters.add(new Metric(scope, id, kind, block), u, d); // ブロック別(0.4.0 から)
        if (lvl && lvlOk) counters.add(new Metric(scope, id, Kind.LEVEL, Metric.ALL), u, d);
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
            if (block != null) counters.add(new Metric('A', a.id(), kind, block), u, o);
        }
        // 同じプロジェクトの範囲は重ならない(追加時に拒否する)ので、重なりの体積をそのまま足せる。
        for (Project p : active) {
            if (p.all) {
                counters.add(new Metric('P', p.id, kind, Metric.ALL), u, volume);
                if (block != null) counters.add(new Metric('P', p.id, kind, block), u, volume);
                continue;
            }
            long o = 0;
            for (int id : p.areaIds) {
                Area a = areaById(id);
                if (a == null || !a.world().equals(world) || !cfg.type(a.type()).counts(kind)) continue;
                o += Math.max(0, a.overlap(ax, ay, az, bx, by, bz));
            }
            if (o > 0) {
                counters.add(new Metric('P', p.id, kind, Metric.ALL), u, o);
                if (block != null) counters.add(new Metric('P', p.id, kind, block), u, o);
            }
        }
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

    /** Plan など外部から知った名前を覚える(取り込み用)。 */
    void rememberName(UUID u, String name) {
        if (names.putIfAbsent(u, name) == null) store.savePlayer(u, name);
    }

    boolean knowsPlayer(UUID u) { return names.containsKey(u); }

    void clearRankCache() { rankCache.clear(); }

    Collection<String> knownNames() { return names.values(); }

    // ---- ランキング(1秒キャッシュ) ----
    List<Counters.Entry> ranking(Metric m) {
        long now = System.currentTimeMillis();
        Object[] c = rankCache.get(m);
        if (c != null && now - (Long) c[0] < 1000) {
            @SuppressWarnings("unchecked") List<Counters.Entry> l = (List<Counters.Entry>) c[1];
            return l;
        }
        List<Counters.Entry> l = m.live() ? live.sorted(m) : counters.sorted(m);
        rankCache.put(m, new Object[]{now, l});
        return l;
    }

    /** 1 人の値。今の値の項目で分からないときは Live.UNKNOWN。 */
    long valueOf(Metric m, UUID u) { return m.live() ? live.get(m, u) : counters.get(m, u); }

    /** 1 始まりの順位。記録が無い・オンラインでないときは 0。 */
    int rankOf(Metric m, UUID u) {
        if (!m.live()) return counters.rank(m, u);
        var l = ranking(m);
        for (int i = 0; i < l.size(); i++) if (l.get(i).uuid().equals(u)) return i + 1;
        return 0;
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

    String value(Kind k, long v) {
        if (v == Live.UNKNOWN) return "-";
        if (k == Kind.TIME || k == Kind.PLAYTIME) return Fmt.time(v);
        if (k == Kind.PING) return v + "ms";
        if (k == Kind.HEALTH) return v + "HP";
        if (k == Kind.MOVE) return v >= 10_000 ? String.format(Locale.ROOT, "%,.1f km", v / 1000.0) : String.format(Locale.ROOT, "%,d m", v);
        return String.format(Locale.ROOT, "%,d", v);
    }

    /** 値の文字。ping と体力は色つき、ほかは文面側の色のまま。 */
    net.kyori.adventure.text.Component colored(Kind k, long v) { return tint(k, v, value(k, v)); }

    net.kyori.adventure.text.Component tint(Kind k, long v, String text) {
        String c = Fmt.color(k, v, cfg.pingGood, cfg.pingBad);
        var t = net.kyori.adventure.text.Component.text(text);
        return c == null ? t : t.color(net.kyori.adventure.text.format.NamedTextColor.NAMES.value(c));
    }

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

    /** "mined" / "placed.STONE" / "zone.farm.place" / "project.p1.break" など。無効なら null。 */
    Spec resolve(String text) {
        if (text == null || text.isBlank()) return null;
        String[] t = text.trim().split("\\.", -1);
        String head = t[0].toLowerCase(Locale.ROOT);
        if (t.length == 1) {
            boolean active = head.equals("playtime:active") || head.equals("playtime_active"); // 活動時間の別名
            Kind k = active ? Kind.TIME : Kind.of(head);
            if (k == null) return playtime(head);
            return new Spec(Metric.global(k), lang.str("label.global", "kind", kindLabel(k)), k.key);
        }
        switch (head) {
            case "block", "mined", "placed" -> {
                Kind k = head.equals("placed") ? Kind.PLACE : Kind.BREAK;
                Material m = Material.matchMaterial(String.join(".", java.util.Arrays.copyOfRange(t, 1, t.length)));
                if (m == null || !m.isBlock()) return null;
                return new Spec(new Metric('G', 0, k, m.name()), lang.str("label.block", "block", m.name(), "kind", kindLabel(k)),
                        (k == Kind.PLACE ? "placed." : "block.") + m.name());
            }
            case "zone" -> {
                if (t.length != 3 && t.length != 4) return null;
                Area a = zone(t[1]);
                Kind k = Kind.of(t[2]);
                if (a == null || k == null || !k.scoped()) return null;
                if (t.length == 4) {
                    Material bm = blockFilter(k, t[3]);
                    if (bm == null) return null;
                    return new Spec(new Metric('A', a.id(), k, bm.name()), lang.str("label.zone-block", "name", a.name(), "block", bm.name(), "kind", kindLabel(k)),
                            "zone." + a.name() + "." + k.key + "." + bm.name());
                }
                return new Spec(new Metric('A', a.id(), k, Metric.ALL), lang.str("label.zone", "name", a.name(), "kind", kindLabel(k)),
                        "zone." + a.name() + "." + k.key);
            }
            case "project" -> {
                if (t.length != 3 && t.length != 4) return null;
                Project p = project(t[1]);
                Kind k = Kind.of(t[2]);
                if (p == null || k == null || !k.scoped()) return null;
                if (t.length == 4) {
                    Material bm = blockFilter(k, t[3]);
                    if (bm == null) return null;
                    return new Spec(new Metric('P', p.id, k, bm.name()), lang.str("label.project-block", "name", p.name, "block", bm.name(), "kind", kindLabel(k)),
                            "project." + p.name + "." + k.key + "." + bm.name());
                }
                return new Spec(new Metric('P', p.id, k, Metric.ALL), lang.str("label.project", "name", p.name, "kind", kindLabel(k)),
                        "project." + p.name + "." + k.key);
            }
            default -> {
                return null;
            }
        }
    }

    /** playtime:today / playtime:session。PlaceholderAPI 用に playtime_today の形も受ける。 */
    private Spec playtime(String head) {
        if (!head.startsWith("playtime:") && !head.startsWith("playtime_")) return null;
        return switch (head.substring(9)) {
            case "today" -> new Spec(new Metric('G', 0, Kind.PLAYTIME, Metric.DAY + today), lang.plain("label.playtime-today"), "playtime:today");
            case "session" -> new Spec(new Metric('G', 0, Kind.PLAYTIME, Metric.SESSION), lang.plain("label.playtime-session"), "playtime:session");
            default -> null;
        };
    }

    /** 項目の説明(補完に出す)。無ければ null。 */
    String describe(String spec) {
        String t = spec.toLowerCase(Locale.ROOT).replace(':', '-');
        return lang.has("desc." + t) ? lang.plain("desc." + t) : null;
    }

    /** ブロック指定つきの項目で使えるブロック(掘る・置くのみ)。 */
    private Material blockFilter(Kind k, String name) {
        if (k != Kind.BREAK && k != Kind.PLACE) return null;
        Material m = Material.matchMaterial(name);
        return m != null && m.isBlock() ? m : null;
    }

    /** いま実在する項目の例(固定の例だけにしない)。 */
    String specExamples() {
        List<String> l = new ArrayList<>(List.of("mined", "placed", "level", "playtime", "ping", "block.STONE"));
        int n = 0;
        for (Project p : projects.values()) { if (n++ >= 2) break; l.add("project." + p.name + ".place"); }
        n = 0;
        for (Area a : areas) { if (a.owner() == 0 && n++ < 2) l.add("zone." + a.name() + ".break"); }
        for (Project p : projects.values()) { l.add("project." + p.name + ".break.IRON_ORE"); break; }
        return String.join(", ", l);
    }

    /** 項目を解釈できないとき、理由に応じた案内を送る(spec を取る全コマンドで共通)。 */
    void badSpec(org.bukkit.command.CommandSender to, String text) {
        String t = text == null ? "" : text.trim();
        String[] parts = t.split("\\.", -1);
        String head = parts[0].toLowerCase(Locale.ROOT);
        String kinds = String.join(", ", Kind.SCOPED.stream().map(k -> k.key).toList());
        if ((head.equals("project") || head.equals("zone")) && parts.length == 4) {
            Kind k4 = Kind.of(parts[2]);
            boolean known = head.equals("project") ? project(parts[1]) != null : zone(parts[1]) != null;
            if (known && k4 != null) {
                if (k4 != Kind.BREAK && k4 != Kind.PLACE) lang.send(to, "spec.block-kind", Lang.p("kind", parts[2]), Lang.p("example", head + "." + parts[1] + ".break." + "IRON_ORE"));
                else lang.send(to, "spec.no-block", Lang.p("block", parts[3]));
                return;
            }
        }
        if (head.equals("project") && parts.length >= 2 && !parts[1].isEmpty()) {
            Project pr = project(parts[1]);
            if (pr == null) {
                String list = projects.isEmpty() ? lang.plain("spec.none") : String.join(", ", projects.values().stream().map(x -> x.name).sorted().toList());
                lang.send(to, "spec.no-project", Lang.p("name", parts[1]), Lang.p("list", list));
            } else {
                lang.send(to, "spec.bad-kind", Lang.p("kind", parts.length > 2 ? parts[2] : "-"), Lang.p("kinds", kinds),
                        Lang.p("example", "project." + pr.name + ".place"));
            }
            return;
        }
        if (head.equals("zone") && parts.length >= 2 && !parts[1].isEmpty()) {
            Area ar = zone(parts[1]);
            if (ar == null) {
                String list = zones().isEmpty() ? lang.plain("spec.none") : String.join(", ", zones().stream().map(Area::name).sorted().toList());
                lang.send(to, "spec.no-zone", Lang.p("name", parts[1]), Lang.p("list", list));
            } else {
                lang.send(to, "spec.bad-kind", Lang.p("kind", parts.length > 2 ? parts[2] : "-"), Lang.p("kinds", kinds),
                        Lang.p("example", "zone." + ar.name() + ".place"));
            }
            return;
        }
        if ((head.equals("block") || head.equals("mined") || head.equals("placed")) && parts.length >= 2) {
            lang.send(to, "spec.no-block", Lang.p("block", String.join(".", java.util.Arrays.copyOfRange(parts, 1, parts.length))));
            return;
        }
        lang.send(to, "spec.bad", Lang.p("spec", t.isEmpty() ? "-" : t), Lang.p("examples", specExamples()));
    }

    /** 全項目の補完候補。 */
    private volatile List<String> allBlocks;

    /** 設置できるブロックの全種類(大文字、名前順)。最初に1回だけ作る。 */
    List<String> allBlocks() {
        List<String> r = allBlocks;
        if (r == null) {
            java.util.TreeSet<String> s = new java.util.TreeSet<>();
            for (org.bukkit.Material m : org.bukkit.Material.values())
                if (m.isBlock() && !m.isLegacy() && !m.isAir()) s.add(m.name());
            s.addAll(counters.knownBlocks());
            allBlocks = r = List.copyOf(s);
        }
        return r;
    }

    private static final java.util.regex.Pattern BLOCK_TAIL = java.util.regex.Pattern.compile(
            "^((?:block|placed)\\.|(?:zone|project)\\.[^.]+\\.(?:break|place)\\.)(.*)$", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * 項目指定の補完候補。入力済みの文字(cur)を見て作る。
     * 「block.」「zone.名.break.」などの後ろは全ブロック名、それ以外は項目の種類・ゾーン・プロジェクトの一覧。
     */
    List<String> specTab(String cur) {
        var m = BLOCK_TAIL.matcher(cur);
        if (m.matches()) {
            String head = m.group(1), pre = m.group(2).toUpperCase(Locale.ROOT);
            List<String> starts = new ArrayList<>(), has = new ArrayList<>();
            for (String b : allBlocks()) {
                if (b.startsWith(pre)) starts.add(head + b);
                else if (!pre.isEmpty() && b.contains(pre)) has.add(head + b);
            }
            starts.addAll(has);
            return starts.size() > 50 ? new ArrayList<>(starts.subList(0, 50)) : starts;
        }
        return specStems();
    }

    /** ブロック名を除いた候補(種類・ゾーン・プロジェクトごとの項目)。 */
    List<String> specStems() {
        List<String> l = new ArrayList<>();
        for (Kind k : Kind.values()) l.add(k.key);
        l.addAll(List.of("playtime:today", "playtime:active", "playtime:session"));
        l.add("mined");
        l.add("placed");
        l.add("block.");
        l.add("placed.");
        for (Area a : zones()) {
            for (Kind k : Kind.SCOPED) l.add("zone." + a.name() + "." + k.key);
        }
        for (Project p : projects.values()) {
            for (Kind k : Kind.SCOPED) l.add("project." + p.name + "." + k.key);
        }
        return l;
    }

    Map<String, String> snapshotPrefs(UUID u) { return new HashMap<>(prefs.getOrDefault(u, Map.of())); }
}
