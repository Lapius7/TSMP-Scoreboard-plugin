package org.lapius7.tsmp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** lang.yml(MiniMessage)。足りないキーは jar 内の既定値で補う。 */
final class Lang {
    private final TsmpPlugin plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private YamlConfiguration y = new YamlConfiguration();

    static final int LANG_VERSION = 4;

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
        y = YamlConfiguration.loadConfiguration(f);
        var in = plugin.getResource("lang.yml");
        if (in != null) {
            YamlConfiguration def = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            y.setDefaults(def);
            // 0.1.0 の lang.yml に残る、廃止した残り時間(<eta>)を含む文面は既定値に戻す。
            for (String k : y.getKeys(true)) {
                String v = y.isString(k) ? y.getString(k) : null;
                if (v != null && v.contains("<eta>")) y.set(k, def.get(k));
            }
        }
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
                .resolver(Placeholder.parsed("prefix", raw("prefix")))
                .resolvers(r).build());
    }

    void send(CommandSender to, String key, TagResolver... r) { to.sendMessage(get(key, r)); }

    static TagResolver p(String name, Object v) { return Placeholder.unparsed(name, String.valueOf(v)); }

    /** 他の Component を差し込む用。 */
    static TagResolver c(String name, Component v) { return Placeholder.component(name, v); }
}
