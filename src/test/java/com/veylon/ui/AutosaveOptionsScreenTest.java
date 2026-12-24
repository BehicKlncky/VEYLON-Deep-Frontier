package com.veylon.ui;

import com.veylon.gfx.ResourceManager;
import com.veylon.save.AutosaveSettings;
import com.veylon.save.PlaytestSettings;
import org.junit.jupiter.api.Test;
import org.lwjgl.stb.STBTTFontinfo;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.ToDoubleFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.stb.STBTruetype.*;

/**
 * The autosave options (0.9.1 milestone 05) and the playtest journal's row on them (0.9.2 milestone
 * 07): what each row changes, BACK, and that every line fits.
 */
class AutosaveOptionsScreenTest {

    @Test
    void theSwitchFlipsAndTheIntervalStepsThroughTheOfferedOnes() {
        AutosaveSettings settings = new AutosaveSettings();
        PlaytestSettings journal = new PlaytestSettings();
        assertEquals("On", AutosaveOptionsScreen.valueOf(settings, journal, 0));
        assertEquals("10 minutes", AutosaveOptionsScreen.valueOf(settings, journal, 1));
        AutosaveOptionsScreen.adjust(settings, journal, 0, 1);
        assertEquals("Off", AutosaveOptionsScreen.valueOf(settings, journal, 0));
        AutosaveOptionsScreen.adjust(settings, journal, 0, -1);
        assertTrue(settings.enabled, "left and right both flip the switch");
        AutosaveOptionsScreen.adjust(settings, journal, 1, 1);
        assertEquals("15 minutes", AutosaveOptionsScreen.valueOf(settings, journal, 1));
        AutosaveOptionsScreen.adjust(settings, journal, 1, -1);
        AutosaveOptionsScreen.adjust(settings, journal, 1, -1);
        assertEquals("5 minutes", AutosaveOptionsScreen.valueOf(settings, journal, 1));
    }

    @Test
    void backRestoresWhatTheScreenOpenedWith() {
        AutosaveSettings live = new AutosaveSettings();
        PlaytestSettings journal = new PlaytestSettings();
        AutosaveOptionsScreen screen = new AutosaveOptionsScreen();
        screen.open(live, journal);
        AutosaveOptionsScreen.adjust(live, journal, 0, 1);
        AutosaveOptionsScreen.adjust(live, journal, 1, 1);
        AutosaveOptionsScreen.adjust(live, journal, 2, 1);
        screen.cancel(live, journal);
        assertTrue(live.enabled);
        assertEquals(10, live.intervalMinutes());
        assertFalse(journal.enabled);
    }

    @Test
    void theJournalsRowIsOffUntilItIsTurnedOnAndTouchesNothingElse() {
        AutosaveSettings settings = new AutosaveSettings();
        PlaytestSettings journal = new PlaytestSettings();
        AutosaveOptionsScreen screen = new AutosaveOptionsScreen();
        assertEquals("Playtest journal", AutosaveOptionsScreen.LABELS[AutosaveOptionsScreen.JOURNAL]);
        assertEquals("Off", AutosaveOptionsScreen.valueOf(settings, journal, 2));
        assertFalse(screen.journalChanged(journal), "a screen that never opened changed nothing");
        screen.open(settings, journal);
        AutosaveOptionsScreen.adjust(settings, journal, 0, 1);
        assertFalse(screen.journalChanged(journal));
        AutosaveOptionsScreen.adjust(settings, journal, 2, -1);
        assertEquals("On", AutosaveOptionsScreen.valueOf(settings, journal, 2));
        assertEquals("Off", AutosaveOptionsScreen.valueOf(settings, journal, 0), "the autosave's switch is its own");
        assertTrue(screen.journalChanged(journal));
        screen.stay(settings, journal);
        assertFalse(screen.journalChanged(journal), "what was applied is where the screen now starts");
        screen.cancel(settings, journal);
        assertTrue(journal.enabled, "and what BACK leaves");
    }

    @Test
    void theNoteFollowsTheSelectedRowUntilTheJournalHasStopped() {
        assertEquals(AutosaveOptionsScreen.WAITS, AutosaveOptionsScreen.note(0, false, false));
        assertEquals(AutosaveOptionsScreen.WAITS, AutosaveOptionsScreen.note(1, false, false));
        assertEquals(AutosaveOptionsScreen.JOURNAL_NOTE, AutosaveOptionsScreen.note(2, false, false));
        for (int row = 0; row < AutosaveOptionsScreen.LABELS.length; row++) {
            assertEquals(AutosaveOptionsScreen.JOURNAL_STOPPED, AutosaveOptionsScreen.note(row, true, false));
            assertEquals(AutosaveOptionsScreen.JOURNAL_STOPPED, AutosaveOptionsScreen.note(row, true, true));
            assertEquals(AutosaveOptionsScreen.JOURNAL_NOT_KEPT, AutosaveOptionsScreen.note(row, false, true));
        }
    }

    /** The panel is 680 wide at most; its rows are 84 narrower, the buttons 190. */
    @Test
    void everyLineFitsItsPanelTheTitleAndThePauseMenu() {
        ToDoubleFunction<String> hint = regular(1.05f), subtitle = regular(1.08f), row = regular(1.28f);
        assertTrue(subtitle.applyAsDouble(AutosaveOptionsScreen.SUBTITLE) <= 680 - 40, AutosaveOptionsScreen.SUBTITLE);
        for (String line : List.of(AutosaveOptionsScreen.WAITS, AutosaveOptionsScreen.JOURNAL_NOTE,
                AutosaveOptionsScreen.JOURNAL_STOPPED, AutosaveOptionsScreen.JOURNAL_NOT_KEPT, AutosaveOptionsScreen.KEYS)) {
            assertTrue(hint.applyAsDouble(line) <= 680 - 40, line);
        }
        AutosaveSettings widest = new AutosaveSettings();
        widest.setIntervalMinutes(30);
        for (String label : AutosaveOptionsScreen.LABELS) {
            double value = row.applyAsDouble(AutosaveOptionsScreen.valueOf(widest, new PlaytestSettings(), 1));
            assertTrue(row.applyAsDouble(label) + value + 40 <= 680 - 84, "a row holds its label and value: " + label);
        }
        for (String button : List.of("APPLY [F5]", "BACK [Esc]")) {
            assertTrue(row.applyAsDouble(button) <= 190 - 12, button);
        }
        assertTrue(regular(1.10f).applyAsDouble(PauseMenu.saveKeys(3)) <= 600 - 40, PauseMenu.saveKeys(3));
        assertTrue(regular(1.5f).applyAsDouble("AUTOSAVE") <= 360 - 24, "the title's button");
    }

    /**
     * The game's regular face. stb keeps a pointer into the buffer it was given, so the buffer is
     * held for as long as the class is loaded.
     */
    private static final ByteBuffer FONT = ResourceManager.readBuffer("fonts/SourceSans3-Regular.ttf");
    private static final STBTTFontinfo FACE = STBTTFontinfo.malloc();

    static {
        if (!stbtt_InitFont(FACE, FONT)) {
            throw new IllegalStateException("the bundled regular face does not load");
        }
    }

    private static ToDoubleFunction<String> regular(float scale) {
        float px = stbtt_ScaleForPixelHeight(FACE, 12 * scale);
        return text -> {
            int[] advance = new int[1], bearing = new int[1];
            double width = 0;
            int previous = -1;
            for (int cp : text.codePoints().toArray()) {
                stbtt_GetCodepointHMetrics(FACE, cp, advance, bearing);
                width += advance[0] * px;
                if (previous >= 0) width += stbtt_GetCodepointKernAdvance(FACE, previous, cp) * px;
                previous = cp;
            }
            return width;
        };
    }
}
