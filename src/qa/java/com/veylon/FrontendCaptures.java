package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.item.CreativeCatalog;
import com.veylon.simulation.TimePreset;
import com.veylon.simulation.WeatherSystem;
import com.veylon.ui.CreativeCatalogScreen;
import com.veylon.ui.SlotPickerScreen;
import com.veylon.ui.TitleScreen;

/**
 * The pinned screens of {@code VEYLON_FRONTEND}, for captures of the title's screens and of the ones
 * over a live world. The routes that play through them are {@link FrontendRouteQa}.
 */
final class FrontendCaptures {

    private final Game game;

    FrontendCaptures(Game game) {
        this.game = game;
    }

    /**
     * Opens a specific screen for the VEYLON_FRONTEND QA captures. A
     * {@code -creative} suffix stages the world in Creative; {@code slots} and
     * {@code slots-new} open the slot picker on the data directory's slots as they
     * are, to load and to start a new world, and change no file. Staged worlds use the
     * session's new world, so the {@code VEYLON_GENERATOR} selector applies to them too.
     */
    void openForQa(String screen) {
        GameMode qaMode = screen.endsWith("-creative") ? GameMode.CREATIVE : GameMode.SURVIVAL;
        switch (screen) {
            case "audio" -> {
                game.audioOptionsScreen.open(game.audio.settings);
                game.appState = Game.AppState.TITLE_AUDIO_OPTIONS;
            }
            case "autosave" -> game.frontend.applyTitle(TitleScreen.Action.AUTOSAVE);
            case "controls" -> game.frontend.applyTitle(TitleScreen.Action.CONTROLS);
            case "options" -> {
                game.graphicsOptionsScreen.open(game.renderer.settings,
                        game.window.windowedWidth(), game.window.windowedHeight());
                game.appState = Game.AppState.TITLE_OPTIONS;
            }
            case "loading" -> {
                game.appState = Game.AppState.LOADING;
                game.frontend.loadingHeld = true;
            }
            case "newworld" -> game.frontend.openNewFrontier();
            case "slots" -> game.frontend.openSlots(SlotPickerScreen.Purpose.LOAD);
            case "slots-new" -> {
                game.frontend.chosenSeed = game.sessionSeed; // a world started from here is staged like the others
                game.frontend.openSlots(SlotPickerScreen.Purpose.NEW);
            }
            case "pause", "pause-creative", "gamemode", "gamemode-creative" -> {
                game.newWorld(game.sessionSeed, true, game.frontend.newWorldKind, qaMode);
                game.appState = Game.AppState.PLAYING;
                game.uiMode = Game.UiMode.PAUSE;
                if (screen.startsWith("gamemode")) {
                    game.gameModes.openScreen();
                }
            }
            case "worldcontrols", "worldcontrols-held" -> {
                game.newWorld(game.sessionSeed, true, game.frontend.newWorldKind, GameMode.CREATIVE);
                game.appState = Game.AppState.PLAYING;
                openWorldControlsForQa(screen);
            }
            case "catalog", "catalog-tools", "catalog-search", "catalog-inventory" -> {
                game.newWorld(game.sessionSeed, true, game.frontend.newWorldKind, GameMode.CREATIVE);
                game.appState = Game.AppState.PLAYING;
                openCatalogForQa(screen);
            }
            case "death", "victory", "victory-creative" -> {
                game.newWorld(game.sessionSeed, true, game.frontend.newWorldKind, qaMode);
                game.appState = "death".equals(screen)
                        ? Game.AppState.DEATH : Game.AppState.VICTORY;
                game.deathTimer = 30f;
            }
            case "glyphs" -> game.titleScreen.notice(
                    "Türkçe glif doğrulama: Çığ, İĞÜÖŞ, çğıöşü");
            default -> {
            }
        }
    }

    /** VEYLON_FRONTEND catalog captures: the first tab, a category, a live search or the inventory tab. */
    private void openCatalogForQa(String variant) {
        CreativeCatalogScreen screen = game.creativeCatalogScreen;
        screen.reset();
        switch (variant) {
            case "catalog-tools" -> screen.selectCategory(CreativeCatalog.Category.TOOLS);
            case "catalog-search" -> screen.search("iron");
            case "catalog-inventory" -> screen.showInventory();
            default -> {
            }
        }
        game.uiMode = Game.UiMode.CREATIVE_CATALOG;
    }

    /**
     * VEYLON_FRONTEND world-control captures: the screen as it opens, or with
     * every control engaged so the ON states and the log lines are visible.
     */
    private void openWorldControlsForQa(String variant) {
        game.uiMode = Game.UiMode.PAUSE;
        game.creativeControls.openScreen();
        if ("worldcontrols-held".equals(variant)) {
            game.creativeControls.setTime(TimePreset.DUSK);
            game.creativeControls.toggleDaylightFreeze();
            game.creativeControls.setWeather(WeatherSystem.Weather.STORM);
            game.creativeControls.toggleWeatherLock();
            game.creativeControls.toggleSpawning();
        }
    }
}
