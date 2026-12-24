package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The {@code urban_performance} tour, played headlessly in {@link Game#run}'s frame order with a
 * short journey: every leg is reached and reported in order on the design seed, the journey is
 * measured minute by minute, and F5 and F9 run. Wall-clock figures are the native run's to judge;
 * here only the tour's coverage is checked.
 */
class UrbanPerformanceQaSceneTest {
    private static final float DT = 1f / 60f;

    @Test
    void theTourReportsEveryLegOnTheDesignSeed() {
        Game game = new Game();
        game.newWorld(SurvivorWorldArena.SEED, true, WorldKind.CITY, GameMode.SURVIVAL);
        game.appState = Game.AppState.PLAYING;
        UrbanQaScenes scenes = new UrbanQaScenes(game);
        HotkeyRouter router = new HotkeyRouter(game);
        UrbanPerformanceQaScene tour = scenes.performance();
        tour.travelSeconds(2 * UrbanPerformanceQaScene.TRAVEL_REPORT + 5);
        scenes.stage("urban_performance");
        assertTrue(game.world.changedBlocks.isEmpty(), "staging changes no block");
        double time = 0;
        while (!tour.reported()) {
            if (time > UrbanPerformanceQaScene.DEADLINE_SECONDS) { fail("the tour never reported"); }
            scenes.update(time);
            if (game.appState != Game.AppState.DEATH) { router.update(); }
            game.playStep(DT, DT);
            game.world.ensureChunks((int) game.player.pos.x, (int) game.player.pos.z, game.renderer.renderRadius(), 2);
            game.input.endFrame();
            time += DT;
        }
        assertTrue(tour.passed());
        List<String> names = tour.legs().stream().map(l -> l.substring(4, l.indexOf(' '))).toList();
        assertEquals(List.of("street-walk", "apartment-kitchen", "apartment-upper-floor", "apartment-basement",
                "transit-platform", "transit-tunnel", "stronghold-yard", "quarantine-growth", "storm-fire",
                "long-travel-1", "long-travel-2", "long-travel-3", "long-travel-end", "save-and-load"), names);
        for (String leg : tour.legs()) {
            if (!leg.startsWith("leg=save-and-load")) {
                assertFalse(leg.contains(" frames=0 "), "every leg measured frames: " + leg);
            }
        }
        for (String leg : tour.legs()) {
            if (leg.startsWith("leg=save-and-load") || leg.startsWith("leg=long-travel-end")) { continue; }
            assertTrue(leg.matches(".* meshMs=\\{mean=.*} aheadMs=\\{mean=.*} renderMs=.* particles=\\d+ slowTicks=\\d+ slowTickMs=\\{mean=.*}"
                    + " over4\\.17=\\{slowTick=\\d+,step=\\d+,gen=\\d+,ahead=\\d+,frame=\\d+}"
                    + " over8\\.33=\\{.*} over16\\.7=\\{.*}"), "the counts follow the older fields: " + leg);
        }
        // One slow tick in ten seconds, whatever the host: a minute of travel holds six.
        for (String minute : List.of("long-travel-1", "long-travel-2")) {
            String leg = tour.legs().stream().filter(l -> l.startsWith("leg=" + minute + " ")).findFirst().orElseThrow();
            assertTrue(leg.contains(" slowTicks=6 "), "the minute's slow ticks are all counted: " + leg);
        }
        String last = tour.legs().getLast();
        assertTrue(last.matches("leg=save-and-load saveFrameMs=\\d+\\.\\d secondSaveFrameMs=\\d+\\.\\d loadFrameMs=\\d+\\.\\d .*"), last);
        assertFalse(last.matches(".*FrameMs=0\\.0 .*"), "F5 ran twice, and F9: " + last);
    }

    @Test
    void theTourRefusesTheWilderness() {
        Game game = new Game();
        game.newWorld(7, true, WorldKind.WILDERNESS, GameMode.SURVIVAL);
        assertThrows(IllegalStateException.class, () -> new UrbanQaScenes(game).stage("urban_performance"));
    }
}
