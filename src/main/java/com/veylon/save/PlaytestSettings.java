package com.veylon.save;

import com.veylon.util.AppPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Whether the game keeps a playtest journal (0.9.2 milestone 07), persisted beside the other
 * settings as {@code veylon_journal.properties}. Off until the player turns it on; a missing or
 * malformed value is off as well. The city map's journal is another thing and has no setting.
 */
public final class PlaytestSettings {

    private static final Path FILE = AppPaths.dataDirectory().resolve("veylon_journal.properties");

    /** Off by default: nothing is written about a player who did not ask for it. */
    public boolean enabled;

    /** The defaults. */
    public PlaytestSettings() {
    }

    /** A copy, for an options screen's transaction. */
    public PlaytestSettings(PlaytestSettings source) {
        copyFrom(source);
    }

    public void copyFrom(PlaytestSettings source) {
        enabled = source.enabled;
    }

    /** Where the player's choice lives: the data directory. */
    static Path file() {
        return FILE;
    }

    /** The player's choice from the data directory, or the default. */
    public static PlaytestSettings loadOrDefaults() {
        return load(FILE);
    }

    static PlaytestSettings load(Path path) {
        PlaytestSettings settings = new PlaytestSettings();
        if (!Files.isRegularFile(path)) {
            return settings;
        }
        Properties values = new Properties();
        try (var in = Files.newInputStream(path)) {
            values.load(in);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[settings] failed to read " + path + ": " + e.getMessage());
            return settings;
        }
        settings.enabled = Boolean.parseBoolean(values.getProperty("enabled", "").trim());
        return settings;
    }

    /**
     * Writes the choice to the data directory.
     *
     * @return whether the next launch reads this choice: it was written, or the file says it already
     */
    public boolean save() {
        return save(FILE);
    }

    boolean save(Path path) {
        Properties values = new Properties();
        values.setProperty("enabled", Boolean.toString(enabled));
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            try (var out = Files.newOutputStream(path)) {
                values.store(out, "VEYLON playtest journal settings");
            }
            return true;
        } catch (IOException e) {
            System.err.println("[settings] failed to write " + path + ": " + e.getMessage());
            return load(path).enabled == enabled;
        }
    }
}
