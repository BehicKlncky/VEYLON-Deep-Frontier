package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.gfx.ResourceManager;
import com.veylon.ui.HudLayout;
import com.veylon.world.World;
import org.junit.jupiter.api.Test;
import org.lwjgl.stb.STBTTFontinfo;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.ToDoubleFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.stb.STBTruetype.*;

/**
 * A new city's first lines (urban milestone 21): five short lines in Survival and
 * Creative's own, each whole on the HUD's log beside its timestamp; and
 * NEW FRONTIER describes the city when the development selector makes this session's worlds cities.
 */
class UrbanFirstSessionHintsTest {

    private static Game fresh(int generator, GameMode mode) {
        Game g = new Game();
        g.newWorld(SurvivorWorldArena.SEED, true, generator, mode);
        return g;
    }

    @Test
    void aNewCityGreetsEachModeWithItsOwnShortLines() {
        List<String> survival = fresh(World.GEN_URBAN_ECONOMY, GameMode.SURVIVAL).eventLog.all();
        for (String hint : WorldBootstrap.CITY_HINTS) {
            assertTrue(survival.stream().anyMatch(l -> l.endsWith(hint)), "missing: " + hint + " in " + survival);
        }
        List<String> creative = fresh(World.GEN_URBAN_ECONOMY, GameMode.CREATIVE).eventLog.all();
        for (String hint : WorldBootstrap.CITY_CREATIVE_HINTS) {
            assertTrue(creative.stream().anyMatch(l -> l.endsWith(hint)), "missing: " + hint);
        }
        assertTrue(creative.stream().noneMatch(l -> l.endsWith(WorldBootstrap.CITY_HINTS[2])),
                "Creative is not told that searching is a risk");
    }

    @Test
    void everyLineStaysWholeOnTheHudLogBesideItsTimestamp() {
        ByteBuffer data = ResourceManager.readBuffer("fonts/SourceSans3-Semibold.ttf");
        try (STBTTFontinfo info = STBTTFontinfo.malloc()) {
            assertTrue(stbtt_InitFont(info, data));
            float scale = stbtt_ScaleForPixelHeight(info, 12 * 1.4f);
            ToDoubleFunction<String> measure = text -> {
                int[] advance = new int[1], bearing = new int[1];
                double width = 0;
                int previous = -1;
                for (int cp : text.codePoints().toArray()) {
                    stbtt_GetCodepointHMetrics(info, cp, advance, bearing);
                    width += advance[0] * scale;
                    if (previous >= 0) width += stbtt_GetCodepointKernAdvance(info, previous, cp) * scale;
                    previous = cp;
                }
                return width;
            };
            float width = HudLayout.STATUS_WIDTH - HudLayout.PAD * 2;
            for (String[] set : new String[][]{WorldBootstrap.CITY_HINTS, WorldBootstrap.CITY_CREATIVE_HINTS}) {
                for (String hint : set) {
                    String line = "[D1 08:00] " + hint;
                    assertTrue(measure.applyAsDouble(line) <= width, "cut short on the log: " + line);
                }
            }
        }
    }

    @Test
    void newFrontierDescribesTheWorldTheSessionMakes() {
        Game game = new Game();
        game.frontend.openNewFrontier();
        assertTrue(game.newFrontierScreen.showsCity(), "an ordinary session's new world is the city");
        game.frontend.newWorldGenerator = World.WILDERNESS_NEW_WORLD_GENERATOR;
        game.frontend.openNewFrontier();
        assertFalse(game.newFrontierScreen.showsCity(), "a wilderness session opens on the wilderness");
        game.frontend.newWorldGenerator = World.GEN_URBAN_ECONOMY;
        game.frontend.openNewFrontier();
        assertTrue(game.newFrontierScreen.showsCity());
    }
}
