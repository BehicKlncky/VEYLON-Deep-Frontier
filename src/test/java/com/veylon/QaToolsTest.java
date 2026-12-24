package com.veylon;

import com.veylon.AutomatedRunDriver.Session;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The seam between the game players receive and the QA source set (0.9.2 milestone 05): the tools are
 * found when they are on the class path, and a game without them ignores the variables only they can
 * serve, instead of starting an automated session with nothing staged.
 */
class QaToolsTest {

    @Test
    void theQaSourceSetProvidesTheToolsExactlyOnce() {
        List<Class<? extends QaTools>> providers = ServiceLoader.load(QaTools.class).stream()
                .<Class<? extends QaTools>>map(ServiceLoader.Provider::type).toList();
        assertEquals(List.of(QaToolkit.class), providers);
        assertInstanceOf(QaToolkit.class, QaTools.find());
    }

    @Test
    void aGameThatWasNeverRunHasNoQaToolsAndItsHooksDoNothing() {
        Game game = new Game();
        AutomatedRunDriver driver = game.automation;
        assertSame(QaTools.NONE, driver.qa, "the tools are on this class path, but only configure() may look");
        driver.requestCapture("label");
        driver.finishScriptedRun();
        driver.beginSession(100);
        driver.beforePoll(0.016, 101);
        driver.beforeFrame(101);
        driver.beforeOptions(0.016f);
        driver.afterCamera(0.016f);
        driver.afterFrame(101); // a queued label or a finished run would reach for the window here
        driver.endFrame(101);
        driver.assertSmokeGatePassed();
        assertEquals(Game.AppState.TITLE, game.appState);
        assertNull(game.world);
    }

    @Test
    void withoutToolsASceneOrAScreenLeavesAnOrdinarySession() {
        for (Map<String, String> env : List.of(
                Map.of("VEYLON_SCENE", "day"),
                Map.of("VEYLON_FRONTEND", "route"),
                Map.of("VEYLON_SCENE", "urban_slice", "VEYLON_FRONTEND", "pause", "VEYLON_QA_SET_OPTIONS", "fov=85"))) {
            Session shipped = Session.of(env::get, QaTools.NONE);
            assertEquals(new Session(false, null, null, "shot"), shipped, env.toString());
            assertFalse(shipped.inWorld() || shipped.onFrontend(), env.toString());
            assertTrue(Autosave.permitted(shipped.automated(), null), "the player's session autosaves: " + env);
            assertTrue(Session.of(env::get, new QaToolkit()).automated(), "with the tools it is automated: " + env);
        }
    }

    @Test
    void withoutToolsTheSmokeAndTimedCapturesStillRunAndClaimNoScene() {
        Map<String, String> shot = Map.of("VEYLON_SHOT", "5", "VEYLON_SCENE", "day");
        Session captured = Session.of(shot::get, QaTools.NONE);
        assertEquals(new Session(true, null, null, "shot"), captured, "day_5s.png would show a world that is not the scene");
        assertTrue(captured.inWorld());

        Map<String, String> smoke = Map.of("VEYLON_SMOKE", "30", "VEYLON_FRONTEND", "route", "VEYLON_CAPTURE_TAG", "m05 a");
        Session smoked = Session.of(smoke::get, QaTools.NONE);
        assertEquals(new Session(true, null, null, "m05_a"), smoked);
        assertTrue(smoked.inWorld(), "a route's title would keep the smoke waiting for play");
        assertFalse(Autosave.permitted(smoked.automated(), null));
        assertFalse(QaTools.NONE.manualScene("urban_apartments_manual"));
        assertEquals(WorldKind.CITY, QaTools.NONE.sceneWorld(null, null, WorldKind.CITY, false));
    }

    @Test
    void withTheToolsScenesAndScreensNameTheirCaptures() {
        QaTools tools = new QaToolkit();
        assertEquals(new Session(true, "day", null, "day"), Session.of(Map.of("VEYLON_SCENE", "day")::get, tools));
        assertEquals("urban_apartments_night_scripted_camera",
                Session.of(Map.of("VEYLON_SCENE", "urban_apartments_night")::get, tools).capturePrefix());
        Session screen = Session.of(Map.of("VEYLON_FRONTEND", " Slots-New ")::get, tools);
        assertEquals("frontend_slots-new", screen.capturePrefix());
        assertTrue(screen.onFrontend());
        assertFalse(screen.inWorld());
        assertFalse(Session.of(Map.of("VEYLON_SCENE", " ", "VEYLON_FRONTEND", "")::get, tools).automated());
        assertTrue(tools.manualScene("urban_starter_manual"));
        assertFalse(tools.manualScene(null));
    }

    @Test
    void oneLineNamesTheVariablesThatAreIgnored() {
        assertNull(QaTools.ignoredLine(name -> null));
        assertNull(QaTools.ignoredLine(Map.of("VEYLON_SCENE", " ", "VEYLON_SMOKE", "30", "VEYLON_SHOT", "5",
                "VEYLON_AUDIO_QA", "1", "VEYLON_SEED", "7")::get), "what the shipped game serves is not ignored");
        assertEquals("[qa] ignored: VEYLON_SCENE (the shipped game has no QA tools; run them from the source tree"
                + " with gradlew runQa)", QaTools.ignoredLine(Map.of("VEYLON_SCENE", "day")::get));
        String all = QaTools.ignoredLine(Map.of("VEYLON_QA_SET_OPTIONS", "fov=85", "VEYLON_FRONTEND", "route",
                "VEYLON_SCENE", "day")::get);
        assertTrue(all.startsWith("[qa] ignored: VEYLON_SCENE, VEYLON_FRONTEND, VEYLON_QA_SET_OPTIONS ("), all);
        assertEquals(1, all.lines().count());
    }

    /** The task {@code run} stops for these: a name it lacked would open a session on the checkout's own saves. */
    @Test
    void gradleRunStopsForTheSameVariablesTheGameIgnores() throws IOException {
        Path script = Path.of("build.gradle");
        if (!Files.exists(script)) {
            script = Path.of("..").resolve(script); // an IDE may not start in the project root
        }
        Matcher list = Pattern.compile("def qaOnlyVariables = \\[([^]]*)]").matcher(Files.readString(script));
        assertTrue(list.find(), "build.gradle no longer declares qaOnlyVariables");
        assertEquals(QaTools.VARIABLES, Pattern.compile("'([^']*)'").matcher(list.group(1)).results()
                .map(name -> name.group(1)).toList());
    }

    @Test
    void theDriverHandsEachPlaceInTheFrameToTheToolsInSessionTime() {
        List<String> calls = new ArrayList<>();
        AutomatedRunDriver driver = new Game().automation;
        driver.qa = new QaTools() {
            @Override
            public void beforeFrame(double elapsed) {
                calls.add("beforeFrame " + elapsed);
            }

            @Override
            public void beforeOptions(float dt) {
                calls.add("beforeOptions " + dt);
            }

            @Override
            public void afterCamera(float dt) {
                calls.add("afterCamera " + dt);
            }

            @Override
            public void endFrame(double elapsed) {
                calls.add("endFrame " + elapsed);
            }
        };
        driver.beginSession(100);
        driver.beforePoll(0.5, 102.5);
        driver.beforeFrame(102.5);
        driver.beforeOptions(0.5f);
        driver.afterCamera(0.25f);
        driver.afterFrame(102.5);
        driver.endFrame(102.5);
        assertEquals(List.of("beforeFrame 2.5", "beforeOptions 0.5", "afterCamera 0.25", "endFrame 2.5"), calls);
    }

    @Test
    void thePinnedScreensReachTheTwoMembersOfTheFrontendMadeForThem() {
        Game picking = new Game();
        picking.sessionSeed = 20_261_224L;
        open(picking, "slots-new");
        assertEquals(Game.AppState.TITLE_SLOTS, picking.appState);
        assertEquals(picking.sessionSeed, picking.frontend.chosenSeed, "a world started there is the session's");

        Game loading = new Game();
        assertFalse(loading.frontend.loadingHeld);
        open(loading, "loading");
        assertEquals(Game.AppState.LOADING, loading.appState);
        assertTrue(loading.frontend.loadingHeld, "nothing was asked to load, so the screen must stay");
    }

    private static void open(Game game, String screen) {
        QaTools tools = new QaToolkit();
        tools.attach(game, game.automation);
        tools.openFrontend(screen);
    }
}
