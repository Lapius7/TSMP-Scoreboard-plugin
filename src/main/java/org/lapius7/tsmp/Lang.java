package org.lapius7.tsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** lang.yml(MiniMessage)。足りないキーは jar 内の既定値で補う。 */
final class Lang {
    private final TsmpPlugin plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private volatile YamlConfiguration y = new YamlConfiguration();
    private volatile TagResolver styles = TagResolver.empty();
    static final java.util.List<String> STYLES = java.util.List.of("ok", "warn", "err", "dim", "hi", "acc", "head", "bar", "req", "opt");

    static final int LANG_VERSION = 7;

    Lang(TsmpPlugin plugin) { this.plugin = plugin; }

    void load() {
        File f = new File(plugin.getDataFolder(), "lang.yml");
        if (!f.exists()) plugin.saveResource("lang.yml", false);
        else {
            // 0.3.0 でコマンド名(area→zone)と範囲の文面が変わったので、古い lang.yml は退避して既定値で作り直す。
            var cur = YamlConfiguration.loadConfiguration(f);
            if (cur.getInt("lang-version", 0) < LANG_VERSION) {
                File bak = new File(plugin.getDataFolder(), "lang.yml.old");
                int n = 1;
                while (bak.exists()) bak = new File(plugin.getDataFolder(), "lang.yml.old" + n++);
                if (f.renameTo(bak)) {
                    plugin.saveResource("lang.yml", false);
                    plugin.getLogger().warning("lang.yml was from an older version; saved it as " + bak.getName() + " and wrote new defaults.");
                }
            }
        }
        YamlConfiguration n = YamlConfiguration.loadConfiguration(f); // 出来上がるまで y に入れない(補完は別スレッドから読む)
        var prev = plugin.getResource("lang-previous.yml");
        if (prev != null) dropUnedited(n, YamlConfiguration.loadConfiguration(new InputStreamReader(prev, StandardCharsets.UTF_8)));
        var in = plugin.getResource("lang.yml");
        if (in != null) {
            YamlConfiguration def = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            n.setDefaults(def);
            // 0.1.0 の lang.yml に残る、廃止した残り時間(<eta>)を含む文面は既定値に戻す。
            for (String k : n.getKeys(true)) {
                String v = n.isString(k) ? n.getString(k) : null;
                if (v != null && v.contains("<eta>")) n.set(k, def.get(k));
            }
        }
        // 色は意味ごとに style: で決める。本文は <ok> <warn> <err> <dim> <hi> <acc> <head> <bar> <req> <opt> を使う。
        TagResolver.Builder b = TagResolver.builder();
        for (String st : STYLES) {
            String v = n.getString("style." + st, "white");
            TextColor c = v.startsWith("#") ? TextColor.fromHexString(v) : NamedTextColor.NAMES.value(v);
            b.resolver(TagResolver.resolver(st, Tag.styling(c == null ? NamedTextColor.WHITE : c)));
        }
        styles = b.build();
        y = n;
    }

    /** 前の版の既定と同じままの文を外し、新しい既定が使われるようにする。手で直した文は残す。ファイルは書き換えない。 */
    static void dropUnedited(YamlConfiguration cur, YamlConfiguration previous) {
        for (String k : previous.getKeys(true)) {
            if (!previous.isConfigurationSection(k) && previous.get(k).equals(cur.get(k))) cur.set(k, null);
        }
    }

    TextColor color(String name) {
        String v = y.getString("style." + name, "white");
        TextColor c = v.startsWith("#") ? TextColor.fromHexString(v) : NamedTextColor.NAMES.value(v);
        return c == null ? NamedTextColor.WHITE : c;
    }

    boolean has(String key) { return y.contains(key); }

    java.util.List<String> list(String key) { return y.getStringList(key); }

    java.util.Set<String> keys(String section) {
        var sec = y.getConfigurationSection(section);
        return sec == null ? java.util.Set.of() : sec.getKeys(false);
    }

    String raw(String key) {
        String s = y.getString(key);
        return s == null ? key : s;
    }

    /** タグを使わないラベル・単位。 */
    String plain(String key) { return raw(key); }

    /** `<k>` を kv の値で置換したプレーン文字列(MiniMessage は解釈しない)。 */
    String str(String key, Object... kv) {
        String s = raw(key);
        for (int i = 0; i + 1 < kv.length; i += 2) s = s.replace("<" + kv[i] + ">", String.valueOf(kv[i + 1]));
        return s;
    }

    Component get(String key, TagResolver... r) {
        return mm.deserialize(raw(key), TagResolver.builder()
                .resolver(styles)
                .resolver(Placeholder.parsed("prefix", raw("prefix")))
                .resolvers(r).build());
    }

    void send(CommandSender to, String key, TagResolver... r) { deliver(to, get(key, r)); }

    /** プレイヤーには色・クリック付きで、コンソールなどには色もクリックも無い文字で送る。 */
    static void deliver(CommandSender to, Component c) {
        if (to instanceof Player) to.sendMessage(c);
        else to.sendMessage(PlainTextComponentSerializer.plainText().serialize(c));
    }

    static TagResolver p(String name, Object v) { return Placeholder.unparsed(name, String.valueOf(v)); }

    /** 他の Component を差し込む用。 */
    static TagResolver c(String name, Component v) { return Placeholder.component(name, v); }
}
