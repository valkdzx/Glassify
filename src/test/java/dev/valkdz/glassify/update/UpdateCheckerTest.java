package dev.valkdz.glassify.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.SemanticVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class UpdateCheckerTest {
    private static JsonArray versions(String json) {
        return JsonParser.parseString(json).getAsJsonArray();
    }

    private static UpdateChecker.Update newest(String json, String current, String minecraft) throws Exception {
        return UpdateChecker.newest(versions(json), SemanticVersion.parse(current), minecraft);
    }

    @Test
    void findsNewerReleaseForTheSameGame() throws Exception {
        UpdateChecker.Update update = newest("""
                [{"id": "b", "version_number": "1.1+26.2", "version_type": "release", "game_versions": ["26.2"]},
                 {"id": "a", "version_number": "1.0+26.2", "version_type": "release", "game_versions": ["26.2"]}]
                """, "1.0+26.2", "26.2");
        assertEquals("1.1", update.version());
        assertEquals("https://modrinth.com/mod/zjU97zBj/version/b", update.url());
    }

    @Test
    void ignoresOtherGamesBetasAndOlderVersions() throws Exception {
        assertNull(newest("""
                [{"id": "c", "version_number": "1.2+26.3", "version_type": "release", "game_versions": ["26.3"]},
                 {"id": "b", "version_number": "1.1+26.2", "version_type": "beta", "game_versions": ["26.2"]},
                 {"id": "a", "version_number": "1.0+26.2", "version_type": "release", "game_versions": ["26.2"]}]
                """, "1.0+26.2", "26.2"));
    }

    @Test
    void matchesPatchReleasesThroughTheBuildTag() throws Exception {
        UpdateChecker.Update update = newest("""
                [{"id": "b", "version_number": "1.0.1+26.4", "version_type": "release", "game_versions": ["26.4"]}]
                """, "1.0+26.4", "26.4.1");
        assertEquals("1.0.1", update.version());
    }

    @Test
    void picksTheHighestVersion() throws Exception {
        UpdateChecker.Update update = newest("""
                [{"id": "b", "version_number": "1.1+26.2", "version_type": "release", "game_versions": ["26.2"]},
                 {"id": "c", "version_number": "1.10+26.2", "version_type": "release", "game_versions": ["26.2"]}]
                """, "1.0+26.2", "26.2");
        assertEquals("1.10", update.version());
    }
}
