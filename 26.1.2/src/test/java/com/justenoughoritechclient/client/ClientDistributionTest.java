package com.justenoughoritechclient.client;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientDistributionTest {
    private static final Path RES = Path.of("src/main/resources");
    private static final Path LANG = RES.resolve("assets/just_enough_oritech_client/lang");

    @Test
    void noServerInstallationOrGameplayRegistration() throws IOException {
        var base = Path.of("src/main/java/com/justenoughoritechclient");
        assertTrue(Files.readString(base.resolve("JustEnoughOritech.java")).contains("dist = Dist.CLIENT"));
        assertFalse(Files.exists(RES.resolve("data")));
        String meta = Files.readString(RES.resolve("META-INF/neoforge.mods.toml")).replace("\r", "");
        assertTrue(meta.contains("modId=\"just_enough_oritech_client\""));
        assertTrue(meta.contains("modId=\"just_enough_oritech\"\n    type=\"incompatible\""));
        var forbidden = Pattern.compile("RegisterPayload|PacketDistributor|CustomPacketPayload|DeferredRegister|RegistryFriendlyByteBuf|PrinterLayout|sendToServer|ServerPlayer");
        try (var files = Files.walk(base)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                assertFalse(forbidden.matcher(Files.readString(file)).find(), file.toString());
            }
        }
    }

    @Test
    void bothLanguagesCoverEveryClientControl() throws IOException {
        var en = JsonParser.parseString(Files.readString(LANG.resolve("en_us.json"))).getAsJsonObject();
        var ru = JsonParser.parseString(Files.readString(LANG.resolve("ru_ru.json"))).getAsJsonObject();
        assertEquals(en.keySet(), ru.keySet());
        var placeholders = Pattern.compile("%(?:[0-9]+[$])?s");
        for (String key : en.keySet()) {
            String text = en.get(key).getAsString();
            assertEquals(placeholders.matcher(text).results().count(), placeholders.matcher(ru.get(key).getAsString()).results().count(), key);
            assertFalse(text.toLowerCase(java.util.Locale.ROOT).contains("printer"), key);
            assertFalse(text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.CYRILLIC), key);
        }
    }
}
