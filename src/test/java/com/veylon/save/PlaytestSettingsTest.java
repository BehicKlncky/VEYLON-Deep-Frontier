package com.veylon.save;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The playtest journal's persisted choice (0.9.2 milestone 07). */
class PlaytestSettingsTest {

    @TempDir
    Path dir;

    @Test
    void theJournalIsOffUntilThePlayerSaysOtherwise() {
        assertFalse(new PlaytestSettings().enabled);
        assertFalse(PlaytestSettings.load(dir.resolve("none.properties")).enabled);
    }

    @Test
    void theChoiceSurvivesARelaunch() throws Exception {
        Path file = dir.resolve("data").resolve("veylon_journal.properties");
        PlaytestSettings chosen = new PlaytestSettings();
        chosen.enabled = true;
        chosen.save(file);
        assertTrue(Files.readString(file).contains("enabled=true"));
        assertTrue(PlaytestSettings.load(file).enabled);

        chosen.enabled = false;
        chosen.save(file);
        assertFalse(PlaytestSettings.load(file).enabled);
    }

    @Test
    void savingSaysWhetherTheNextLaunchKnowsTheChoice() throws Exception {
        PlaytestSettings chosen = new PlaytestSettings();
        chosen.enabled = true;
        assertTrue(chosen.save(dir.resolve("veylon_journal.properties")));
        Path folderInTheWay = Files.createDirectory(dir.resolve("taken"));
        assertFalse(chosen.save(folderInTheWay), "on, and the next launch would start with off");
        chosen.enabled = false;
        assertTrue(chosen.save(folderInTheWay), "off is what a launch without a file starts with");
    }

    @Test
    void onlyAClearYesTurnsItOn() throws Exception {
        Path file = dir.resolve("veylon_journal.properties");
        for (String no : new String[]{"enabled=maybe", "enabled=1", "enabled=", "journal=true", "enabled=\\u00zz"}) {
            Files.writeString(file, no + "\n");
            assertFalse(PlaytestSettings.load(file).enabled, no);
        }
        Files.writeString(file, "enabled= TRUE \r\n");
        assertTrue(PlaytestSettings.load(file).enabled);
    }

    @Test
    void anOptionsTransactionCanBeUndone() {
        PlaytestSettings live = new PlaytestSettings();
        PlaytestSettings before = new PlaytestSettings(live);
        live.enabled = true;
        live.copyFrom(before);
        assertFalse(live.enabled);
    }
}
