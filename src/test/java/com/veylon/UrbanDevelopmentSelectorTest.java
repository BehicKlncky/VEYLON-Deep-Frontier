package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.entity.Npc;
import com.veylon.entity.Player;
import com.veylon.save.SaveSlots;
import com.veylon.ui.NewFrontierScreen;
import com.veylon.ui.SlotPickerScreen;
import com.veylon.ui.TitleScreen;
import com.veylon.world.BlockType;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.UrbanDatum;
import com.veylon.world.urban.UrbanRevision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The QA selector of a session's new world: unset is the ordinary default, the abandoned city;
 * {@code wilderness} the legacy world; {@code urban-dev} an alias of the city, only with an
 * isolated data directory (0.9.2 D-15). Each reaches the same frontend and bootstrap path a
 * player's new world takes, and a scripted city scene never runs where it could save over a real
 * save.
 */
class UrbanDevelopmentSelectorTest {

    private static final long SEED = 20_261_007L;

    @TempDir
    Path temporary;

    @Test
    void unsetSelectsTheOrdinaryDefault() {
        assertEquals(WorldKind.DEFAULT, AutomatedRunDriver.configuredWorld(null, false));
        assertEquals(WorldKind.DEFAULT, AutomatedRunDriver.configuredWorld("  ", false));
    }

    @Test
    void wildernessSelectsTheLegacyWorldAnywhere() {
        assertEquals(WorldKind.WILDERNESS,
                AutomatedRunDriver.configuredWorld("wilderness", false),
                "the wilderness is an ordinary world a player can choose, so it needs no isolation");
        assertEquals(WorldKind.WILDERNESS, AutomatedRunDriver.configuredWorld(" Wilderness ", true));
    }

    @Test
    void scenesPlayTheWorldTheyWereMadeForAndCityScenesOnlyFromAnIsolatedDirectory() {
        WorldKind city = WorldKind.DEFAULT;
        assertEquals(city, AutomatedRunDriver.sceneWorld("urban_slice", null, city, true));
        assertEquals(city, AutomatedRunDriver.sceneWorld("Save_Audit", null, city, true));
        for (String scene : new String[]{"urban_missions", "save_audit", "urban_apartments_manual"}) {
            IllegalStateException unsafe = assertThrows(IllegalStateException.class,
                    () -> AutomatedRunDriver.sceneWorld(scene, null, city, false), scene);
            assertTrue(unsafe.getMessage().contains("veylon.dataDir"), unsafe.getMessage());
        }
        assertEquals(WorldKind.WILDERNESS,
                AutomatedRunDriver.sceneWorld("urban_slice", "wilderness", WorldKind.WILDERNESS, false),
                "a city scene on the wilderness saves nothing of a city; it reports itself inactive");
        assertEquals(WorldKind.WILDERNESS,
                AutomatedRunDriver.sceneWorld("day", null, city, false),
                "a wilderness scene keeps its world when no selector names one");
        assertEquals(WorldKind.WILDERNESS,
                AutomatedRunDriver.sceneWorld("hud_showcase", "", city, false));
        assertEquals(city, AutomatedRunDriver.sceneWorld("day", "urban-dev", city, true),
                "a selector that names a world wins");
        assertEquals(city, AutomatedRunDriver.sceneWorld(null, null, city, false),
                "smoke and timed captures play the session's world");
    }

    @Test
    void urbanDevSelectsTheCityOnlyWithAnIsolatedDataDirectory() {
        assertEquals(WorldKind.CITY, AutomatedRunDriver.configuredWorld("urban-dev", true),
                "urban-dev is an alias of the city");
        assertEquals(WorldKind.CITY, AutomatedRunDriver.configuredWorld(" Urban-Dev ", true));

        IllegalStateException unsafe = assertThrows(IllegalStateException.class,
                () -> AutomatedRunDriver.configuredWorld("urban-dev", false));
        assertTrue(unsafe.getMessage().contains("veylon.dataDir"), unsafe.getMessage());
        for (String invalid : new String[]{"urban", "4", "legacy", "urban-dev2"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> AutomatedRunDriver.configuredWorld(invalid, true), invalid);
        }
    }

    @Test
    void newFrontierBuildsTheUrbanDevCityThroughTheProductionPath() {
        Game game = new Game();
        game.frontend.seeds = NewWorldSeeds.fixed(SEED);
        game.saves.useSlots(new SaveSlots(temporary.resolve("slots")));
        game.frontend.newWorldKind = AutomatedRunDriver.configuredWorld("urban-dev", true);

        startNewFrontier(game);

        assertEquals(WorldKind.CITY, game.world.kind);
        assertEquals(GameMode.SURVIVAL, game.gameMode());
        assertEquals(UrbanRevision.ECONOMY_CONTENT, game.world.urban.contentRevision());
        assertEquals(UrbanDatum.STREET_Y + 1.05f, game.player.pos.y, 1e-4f,
                "the spawn stands on the planned ground, not a roof, a crown or the fill");
        int x = (int) Math.floor(game.player.pos.x);
        int z = (int) Math.floor(game.player.pos.z);
        assertEquals(x, game.world.urban.refugeAnchor.x());
        assertEquals(z, game.world.urban.refugeAnchor.z());
        assertEquals(com.veylon.world.urban.ParcelPlan.Use.REFUGE, game.world.urban.parcelAt(x, z).use());
        assertTrue(game.world.getBlock(x, UrbanDatum.STREET_Y, z).solid);
        assertEquals(BlockType.AIR, game.world.getBlock(x, UrbanDatum.STREET_Y + 1, z));
        assertEquals(BlockType.AIR, game.world.getBlock(x, UrbanDatum.STREET_Y + 2, z));
        assertTrue(game.entities.creatures.isEmpty(),
                "no surface wildlife lands on city roofs (decision D-28)");
        assertNull(game.world.campPos, "no crash camp in a city");
        assertNull(game.faction.campPos);
        assertTrue(game.entities.npcs.isEmpty(), "no camp residents");
        assertTrue(game.world.crateContents.isEmpty(), "no camp crates");
        assertTrue(game.player.inventory.count(com.veylon.item.ItemType.BANDAGE) > 0,
                "the fresh-world kit is still granted");
        assertTrue(game.eventLog.all().stream()
                .anyMatch(line -> line.contains("City refuge")),
                "the log says what this world is instead of promising a camp");
    }

    @Test
    void theCityHonoursTheChosenMode() {
        Game creative = new Game();
        creative.newWorld(SEED, true, WorldKind.CITY, GameMode.CREATIVE);
        assertEquals(GameMode.CREATIVE, creative.gameMode());
        assertTrue(creative.player.abilities.invulnerable());
        assertTrue(creative.world.isUrban());
        assertTrue(creative.entities.npcs.isEmpty());

        Game survival = new Game();
        survival.newWorld(SEED, true, WorldKind.CITY, GameMode.SURVIVAL);
        assertFalse(survival.player.abilities.invulnerable());
        assertEquals(survival.spawnPos, creative.spawnPos, "mode does not move the spawn");
    }

    @Test
    void anOrdinaryNewFrontierIsTheCityAndTheWildernessIsOneKeyAway() {
        Game city = new Game();
        city.frontend.seeds = NewWorldSeeds.fixed(SEED);
        city.saves.useSlots(new SaveSlots(temporary.resolve("slots")));
        startNewFrontier(city);
        assertEquals(WorldKind.CITY, city.world.kind, "the default is the city");
        assertEquals(UrbanRevision.ECONOMY_CONTENT, city.world.urban.contentRevision());
        assertEquals(com.veylon.world.urban.ParcelPlan.Use.REFUGE, city.world.urban.parcelAt((int) Math.floor(city.player.pos.x),
                (int) Math.floor(city.player.pos.z)).use(), "the survivor wakes in the starter refuge");

        Game wild = new Game();
        wild.frontend.seeds = NewWorldSeeds.fixed(SEED);
        wild.saves.useSlots(new SaveSlots(temporary.resolve("slots")));
        wild.frontend.applyTitle(TitleScreen.Action.NEW_GAME);
        assertEquals("Mapping the abandoned city...", wild.frontend.loadingDetail(), "the city is on offer first");
        wild.newFrontierScreen.open(WorldKind.WILDERNESS); // what W does on the screen (ModeSelectionRoutingTest)
        wild.frontend.applyNewFrontier(NewFrontierScreen.Action.START);
        wild.frontend.applySlots(SlotPickerScreen.Action.CHOOSE);
        assertEquals("Mapping atmosphere and terrain...", wild.frontend.loadingDetail());
        assertTrue(wild.frontend.performLoad());
        assertEquals(WorldKind.WILDERNESS, wild.world.kind);
        assertNull(wild.world.urban);
        assertNotNull(wild.world.campPos, "the legacy crash camp is still raised");
        assertFalse(wild.entities.npcs.isEmpty());

        wild.frontend.returnToTitle();
        startNewFrontier(wild);
        assertEquals(WorldKind.DEFAULT, wild.world.kind,
                "the wilderness choice does not carry into the next new frontier");
    }

    @Test
    void stagedFrontendCapturesUseTheSessionsWorld() {
        Game urban = new Game();
        urban.sessionSeed = SEED;
        urban.frontend.newWorldKind = WorldKind.CITY;
        new FrontendCaptures(urban).openForQa("pause");
        assertEquals(WorldKind.CITY, urban.world.kind,
                "VEYLON_FRONTEND staging must not silently fall back to the default");
        assertEquals(Game.UiMode.PAUSE, urban.uiMode);

        Game ordinary = new Game();
        ordinary.sessionSeed = SEED;
        new FrontendCaptures(ordinary).openForQa("pause-creative");
        assertEquals(WorldKind.DEFAULT, ordinary.world.kind);
        assertTrue(ordinary.world.isUrban(), "an ordinary staged capture shows the city");
        assertEquals(GameMode.CREATIVE, ordinary.gameMode());

        Game wild = new Game();
        wild.sessionSeed = SEED;
        wild.frontend.newWorldKind = AutomatedRunDriver.configuredWorld("wilderness", false);
        new FrontendCaptures(wild).openForQa("pause");
        assertEquals(WorldKind.WILDERNESS, wild.world.kind);
    }

    @Test
    void aNullKindIsRefusedBeforeTheLiveWorldIsTouched() {
        Game game = new Game();
        game.newWorld(SEED, true, WorldKind.WILDERNESS);
        World live = game.world;
        Player player = game.player;
        List<Npc> camp = List.copyOf(game.entities.npcs);
        assertFalse(camp.isEmpty(), "fixture: the camp has residents");
        int loaded = live.loadedCount();
        assertThrows(NullPointerException.class, () -> game.newWorld(SEED + 1, true, null, GameMode.CREATIVE));
        assertSame(live, game.world);
        assertSame(player, game.player);
        assertEquals(camp, game.entities.npcs, "nothing was cleared");
        assertEquals(loaded, live.loadedCount());
        assertEquals(GameMode.SURVIVAL, game.gameMode());
    }

    /** NEW FRONTIER, START, and the slot picker's choice of the first empty slot. */
    private static void startNewFrontier(Game game) {
        game.frontend.applyTitle(TitleScreen.Action.NEW_GAME);
        game.frontend.applyNewFrontier(NewFrontierScreen.Action.START);
        assertEquals(Game.AppState.TITLE_SLOTS, game.appState);
        game.frontend.applySlots(SlotPickerScreen.Action.CHOOSE);
        assertEquals(Game.AppState.LOADING, game.appState);
        assertTrue(game.frontend.performLoad());
        assertEquals(Game.AppState.PLAYING, game.appState);
    }
}
