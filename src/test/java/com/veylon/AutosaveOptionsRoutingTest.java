package com.veylon;

import com.veylon.save.PlaytestSettings;
import com.veylon.save.SaveSlots;
import com.veylon.ui.AutosaveOptionsScreen;
import com.veylon.ui.TitleScreen;
import com.veylon.util.AppPaths;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Where the autosave options open (0.9.1 milestone 05): AUTOSAVE on the title, and [A] in the pause
 * menu over the paused world, whose screen then owns Escape and F5. Its third row turns the
 * playtest journal on and off (0.9.2 milestone 07), which takes effect on APPLY and not before.
 */
class AutosaveOptionsRoutingTest {

    @TempDir
    Path dir;

    private static void press(Game g, int key) {
        g.input.onKey(key, GLFW_PRESS);
        new HotkeyRouter(g).update();
    }

    private static void release(Game g, int key) {
        g.input.onKey(key, GLFW_RELEASE);
        g.input.endFrame();
    }

    @Test
    void theTitlesAutosaveEntryOpensTheScreenWithNoWorld() {
        Game g = new Game();
        g.frontend.applyTitle(TitleScreen.Action.AUTOSAVE);
        assertEquals(Game.AppState.TITLE_AUTOSAVE_OPTIONS, g.appState);
        assertTrue(g.frontend.owns(g.appState), "a worldless state the frontend draws");
        assertFalse(g.appState.rendersWorld());
    }

    @Test
    void aInThePauseMenuOpensThemOverThePausedWorldAndChangesNothingOnTheWay() {
        Game g = new Game();
        g.saves.useSlots(new SaveSlots(dir.resolve("saves")));
        g.newWorld(20_261_120L, true, WorldKind.WILDERNESS);
        g.appState = Game.AppState.PLAYING;
        g.uiMode = Game.UiMode.PAUSE;
        press(g, GLFW_KEY_A);
        assertEquals(Game.UiMode.AUTOSAVE_OPTIONS, g.uiMode);
        assertFalse(g.input.wasKeyPressed(GLFW_KEY_A), "the press that opened it is not read again as \"less\"");
        assertTrue(g.saves.autosave().settings().enabled);
        assertFalse(g.simulates(), "the world stays paused under it");
        release(g, GLFW_KEY_A);

        press(g, GLFW_KEY_F5);
        release(g, GLFW_KEY_F5);
        assertFalse(Files.exists(dir.resolve("saves")), "F5 is the screen's APPLY, not a quick save");
        press(g, GLFW_KEY_ESCAPE);
        assertEquals(Game.UiMode.AUTOSAVE_OPTIONS, g.uiMode, "Escape is the screen's own BACK");
    }

    // ------------------------------------------------------------------
    // The playtest journal's row
    // ------------------------------------------------------------------

    private static final Path CHOICE = AppPaths.dataDirectory().resolve("veylon_journal.properties");

    @BeforeEach
    @AfterEach
    void theNextTestStartsFromTheDefaults() throws IOException {
        Files.deleteIfExists(CHOICE);
        Files.deleteIfExists(AppPaths.dataDirectory().resolve("veylon_autosave.properties"));
    }

    /** A game a player started, whose journal would go into {@code folder}. */
    private Game played(Path folder) {
        Game g = new Game();
        g.saves.useSlots(new SaveSlots(dir.resolve("saves")));
        g.saves.playtest().startSession(false, null);
        g.saves.playtest().useFolder(folder, PlaytestJournalFile.CAP);
        assertFalse(g.saves.playtest().settings().enabled, "off until it is chosen");
        return g;
    }

    /** The world started in slot 1 and paused with the screen open. */
    private static void pauseOnTheScreen(Game g) {
        g.newWorld(20_261_224L, true, WorldKind.WILDERNESS);
        g.saves.startIn(1);
        g.appState = Game.AppState.PLAYING;
        g.uiMode = Game.UiMode.PAUSE;
        g.frontend.openPauseAutosave();
    }

    @Test
    void theTitlesApplyStoresTheChoiceAndMakesTheJournalReady() throws IOException {
        Path folder = dir.resolve("playtest");
        Game g = played(folder);
        g.frontend.applyTitle(TitleScreen.Action.AUTOSAVE);
        g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertEquals("Autosave settings applied.", g.titleScreen.notice());
        assertFalse(Files.exists(CHOICE), "a row nobody touched stores nothing");

        g.frontend.applyTitle(TitleScreen.Action.AUTOSAVE);
        g.saves.playtest().settings().enabled = true; // what Right does on the third row
        g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.NONE);
        assertFalse(Files.exists(folder), "an edited row makes no file");
        g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertEquals(Game.AppState.TITLE, g.appState);
        assertEquals("Autosave and journal settings applied.", g.titleScreen.notice());
        assertTrue(PlaytestSettings.loadOrDefaults().enabled, "the choice survives a relaunch");
        assertEquals(List.of(PlaytestFormat.HEADER), Files.readAllLines(folder.resolve("journal.txt")));

        byte[] stored = Files.readAllBytes(CHOICE);
        g.frontend.applyTitle(TitleScreen.Action.AUTOSAVE);
        g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.CANCEL);
        assertEquals(Game.AppState.TITLE, g.appState);
        assertArrayEquals(stored, Files.readAllBytes(CHOICE), "BACK writes nothing");
    }

    @Test
    void thePauseMenusApplyBeginsAndEndsASessionInTheMiddleOfAWorld() throws IOException {
        Path file = dir.resolve("playtest/journal.txt");
        Game g = played(file.getParent());
        pauseOnTheScreen(g);
        assertFalse(Files.exists(file.getParent()), "off, a world leaves nothing");
        g.saves.playtest().settings().enabled = true;
        g.frontend.applyPauseAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertEquals(Game.UiMode.PAUSE, g.uiMode);
        assertTrue(g.saves.playtest().writing());

        g.frontend.openPauseAutosave();
        g.saves.playtest().settings().enabled = false;
        g.playStep(0.05f, 0.05);
        assertTrue(g.saves.playtest().writing(), "not before APPLY");
        g.frontend.applyPauseAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertFalse(g.saves.playtest().writing());
        List<String> lines = Files.readAllLines(file);
        assertEquals(3, lines.size(), lines::toString);
        assertTrue(lines.get(1).startsWith("start ") && lines.get(1).contains(" from=enabled "), lines::toString);
        assertTrue(lines.get(2).startsWith("end ") && lines.get(2).contains(" reason=disabled "), lines::toString);
        assertFalse(PlaytestSettings.loadOrDefaults().enabled);
    }

    @Test
    void anOffThatCannotBeStoredKeepsTheScreenOpenUntilItIs() throws IOException {
        Game g = played(dir.resolve("playtest"));
        pauseOnTheScreen(g);
        g.saves.playtest().settings().enabled = true;
        g.frontend.applyPauseAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertTrue(CHOICE.toFile().setWritable(false), "the stored On can no longer be changed");
        try {
            g.frontend.openPauseAutosave();
            g.saves.playtest().settings().enabled = false;
            g.frontend.applyPauseAutosave(AutosaveOptionsScreen.Action.APPLY);
            assertFalse(g.saves.playtest().writing(), "this session stops all the same");
            assertEquals(Game.UiMode.AUTOSAVE_OPTIONS, g.uiMode, "but the next launch would write again");
            assertTrue(PlaytestSettings.loadOrDefaults().enabled);

            g.frontend.applyPauseAutosave(AutosaveOptionsScreen.Action.CANCEL);
            assertFalse(g.saves.playtest().settings().enabled, "BACK leaves what was applied");
            g.frontend.returnToTitle();
            g.frontend.applyTitle(TitleScreen.Action.AUTOSAVE);
            g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.APPLY);
            assertEquals(Game.AppState.TITLE_AUTOSAVE_OPTIONS, g.appState, "the title does not call it applied either");
        } finally {
            assertTrue(CHOICE.toFile().setWritable(true));
        }
        g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertEquals("Autosave and journal settings applied.", g.titleScreen.notice(), "the next APPLY tries again");
        assertFalse(PlaytestSettings.loadOrDefaults().enabled);
    }

    @Test
    void aJournalThatCannotBeWrittenKeepsTheScreenOpenToSaySo() throws IOException {
        Path taken = Files.writeString(dir.resolve("taken"), "a file where the folder should be");
        Game g = played(taken.resolve("playtest"));
        g.frontend.applyTitle(TitleScreen.Action.AUTOSAVE);
        g.saves.playtest().settings().enabled = true;
        g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertEquals(Game.AppState.TITLE_AUTOSAVE_OPTIONS, g.appState, "the screen that turned it on stays");
        assertEquals("", g.titleScreen.notice(), "and nothing claims it was applied");
        assertTrue(g.saves.playtest().stopped(), "which the note under the rows says");
        g.saves.playtest().settings().enabled = false;
        g.frontend.applyTitleAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertEquals(Game.AppState.TITLE, g.appState, "off again, it is left like any other");
        assertFalse(g.saves.playtest().stopped());

        pauseOnTheScreen(g);
        g.saves.playtest().settings().enabled = true;
        g.frontend.applyPauseAutosave(AutosaveOptionsScreen.Action.APPLY);
        assertEquals(Game.UiMode.AUTOSAVE_OPTIONS, g.uiMode, "in the pause menu as well");
        g.playStep(0.05f, 0.05);
        assertTrue(Files.isRegularFile(taken));
    }
}
