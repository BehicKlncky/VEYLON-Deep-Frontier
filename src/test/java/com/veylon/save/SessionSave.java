package com.veylon.save;

import com.veylon.Game;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bytes a save of a live session holds, with everything it says about the moment and the build
 * fixed, so two sessions that ended alike write the same ones. The play time, the mode and the clock
 * are the session's own.
 */
public final class SessionSave {

    private SessionSave() {
    }

    public static byte[] bytes(Game g, Path scratch) {
        SaveSummary summary = new SaveSummary(0, "test", g.saves.playSeconds(), g.gameMode(), g.creativeMarked(),
                g.time.totalMinutes, "here");
        assertTrue(SaveSystem.save(g, scratch, SaveSystem.MAX_SAVE_BYTES, summary), "the session saves");
        try {
            return Files.readAllBytes(scratch);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
