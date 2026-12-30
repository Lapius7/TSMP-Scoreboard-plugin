package org.lapius7.tsmp;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class LangTest {
    private static YamlConfiguration res(String n) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(LangTest.class.getResourceAsStream("/" + n), StandardCharsets.UTF_8));
    }

    @Test void uneditedTextFollowsNewDefaultsAndEditedTextStays() {
        YamlConfiguration cur = res("lang-previous.yml"), now = res("lang.yml");
        cur.set("block.usage", "自分で直した文");
        cur.set("menu.top", List.of("自分で直した行"));
        cur.set("top.empty", "変わっていない項目");
        Lang.dropUnedited(cur, res("lang-previous.yml"));
        cur.setDefaults(now);
        assertEquals(now.getString("top.usage"), cur.getString("top.usage"));
        assertEquals("/tsmp top <metric> [page]", cur.getString("cmd.top.u"));
        assertTrue(cur.contains("cmd.top.u"));
        assertEquals(now.getStringList("menu.sidebar"), cur.getStringList("menu.sidebar"));
        assertEquals("自分で直した文", cur.getString("block.usage"));
        assertEquals(List.of("自分で直した行"), cur.getStringList("menu.top"));
        assertEquals("変わっていない項目", cur.getString("top.empty"));
    }

    @Test void previousTextsAllHaveNewDefaults() {
        YamlConfiguration prev = res("lang-previous.yml"), now = res("lang.yml");
        for (String k : prev.getKeys(true)) {
            assertTrue(now.contains(k), k);
            if (!prev.isConfigurationSection(k)) assertNotEquals(prev.get(k), now.get(k), k);
        }
    }

    @Test void commandSyntaxIsEnglish() {
        YamlConfiguration now = res("lang.yml");
        Pattern jp = Pattern.compile("[ぁ-んァ-ヶ一-龥]"), arg = Pattern.compile("<[^<>]*[ぁ-んァ-ヶ一-龥][^<>]*>");
        for (String k : now.getKeys(true)) {
            if (k.startsWith("cmd.") && k.endsWith(".u")) assertFalse(jp.matcher(now.getString(k)).find(), k);
            if (now.isString(k)) assertFalse(arg.matcher(now.getString(k)).find(), k);
        }
        for (String id : now.getConfigurationSection("menu").getKeys(false)) for (String l : now.getStringList("menu." + id)) {
            String[] f = l.split("\\|", 6);
            if (f.length == 6) assertFalse(jp.matcher(f[3]).find(), l);
        }
    }

    @Test void argumentNamesAreNotFilledIn() {
        String t = PlainTextComponentSerializer.plainText().serialize(MiniMessage.miniMessage().deserialize(res("lang.yml").getString("zone.not-found"),
                Placeholder.unparsed("name", "abc"), Placeholder.unparsed("list", "farm")));
        assertTrue(t.contains("ゾーン abc が") && t.endsWith("/tsmp zone create <name>"), t);
    }
}
