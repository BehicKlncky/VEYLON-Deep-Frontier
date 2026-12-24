package com.veylon;

import com.veylon.gfx.ScreenshotUtil;
import com.veylon.entity.GameMode;
import com.veylon.util.AppPaths;
import com.veylon.world.WorldKind;
import com.veylon.world.WorldSeed;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Random;

/**
 * Drives the {@code VEYLON_*} automated sessions: benchmark scenes, timed
 * screenshot captures, front-end captures and the {@linkplain ReleaseSmoke release smoke}.
 *
 * <p>All of it is inert unless the corresponding environment variable is set,
 * which is the whole reason it can live outside the play loop. A normal run
 * constructs this, calls {@link #configure()}, and every per-frame hook after
 * that returns immediately.
 *
 * <p>It sits in {@code com.veylon} rather than {@code com.veylon.qa} for the
 * same reason {@link QaHarness} does: it drives {@code Game.appState} and the
 * screen fields, which are package-private on purpose.
 */
final class AutomatedRunDriver {

    private final Game game;

    // Session configuration, read once from the environment.
    /** The release smoke, or null in every session {@code VEYLON_SMOKE} did not ask for. */
    private ReleaseSmoke smoke;
    private String scene;
    private String frontendScreen;
    private boolean frontendQa;
    private double[] shotMarks = new double[0];
    private String capturePrefix = "shot";

    // Session progress.
    /** Wall-clock origin of the session, so phases can be scheduled against it. */
    private double sessionStart;
    private int shotIndex;
    /** Labelled captures a scripted scene requested, written after their frames render. */
    private final ArrayDeque<String> sceneCaptures = new ArrayDeque<>();
    private static final int MAX_SCENE_CAPTURES = 16;
    private boolean sceneSession;
    private boolean finishAfterCaptures;
    /** The native default-path route ({@code VEYLON_FRONTEND=route}), or null. */
    private FrontendRouteQa frontendRoute;
    /** The scenes, showcases and the options script; inert until a variable selects one. */
    private final QaHarness qa;

    AutomatedRunDriver(Game game) {
        this.game = game;
        qa = new QaHarness(game);
    }

    /**
     * Resolves the seed of this session's scenes and staged screens, honouring {@code VEYLON_SEED}
     * for reproducible runs ({@link WorldSeed} reads it as NEW FRONTIER reads a typed seed). A
     * seed it names is also the one NEW FRONTIER opens on, and its rerolls follow from it.
     */
    long configuredSeed() {
        String configured = System.getenv("VEYLON_SEED");
        if (configured == null || configured.isBlank()) {
            return new Random().nextLong();
        }
        long seed = WorldSeed.of(configured);
        game.frontend.seeds = NewWorldSeeds.fixed(seed);
        System.out.println("[world] deterministic seed " + seed);
        return seed;
    }

    /**
     * Reads the environment and puts the game into its starting state.
     *
     * @return true when this session needs suppressed mouse look; start-only
     *         manual apartment QA retains ordinary player controls
     */
    boolean configure() {
        String smokeEnv = System.getenv("VEYLON_SMOKE");
        scene = System.getenv("VEYLON_SCENE");
        String shotEnv = System.getenv("VEYLON_SHOT");
        frontendScreen = System.getenv("VEYLON_FRONTEND");
        frontendQa = frontendScreen != null && !frontendScreen.isBlank();
        boolean automated = smokeEnv != null || (scene != null && !scene.isBlank())
                || (shotEnv != null && !shotEnv.isBlank()) || frontendQa;
        // Milestone 05: no scene, capture, route or smoke run autosaves unless VEYLON_AUTOSAVE=on asks.
        // Decided before any scene stages, since a scene may need to know.
        game.saves.autosave().startSession(automated, System.getenv("VEYLON_AUTOSAVE"));
        String selector = System.getenv("VEYLON_GENERATOR");
        WorldKind kind = configuredWorld(selector, AppPaths.isolatedFromPlayerData());
        game.frontend.newWorldKind = kind;

        sceneSession = automated && !frontendQa;
        if (sceneSession) {
            kind = sceneWorld(scene, selector, kind, AppPaths.isolatedFromPlayerData());
        }
        if (sceneSession) {
            game.newWorld(game.sessionSeed, true, kind,
                    UrbanApartmentQaScene.manualNavigation(scene) ? GameMode.SURVIVAL
                            : configuredGameMode(System.getenv("VEYLON_GAME_MODE")));
            qa.applyBenchmarkScene(scene);
            game.appState = Game.AppState.PLAYING;
            game.window.captureCursor(true, game.input);
        } else {
            game.appState = Game.AppState.TITLE;
            game.window.captureCursor(false, game.input);
            if (frontendQa) {
                String screen = frontendScreen.trim().toLowerCase(Locale.ROOT);
                if (FrontendRouteQa.names(screen)) {
                    frontendRoute = new FrontendRouteQa(game, this, screen,
                            configuredGameMode(System.getenv("VEYLON_GAME_MODE")));
                } else {
                    new FrontendCaptures(game).openForQa(screen);
                }
            }
        }

        if (smokeEnv != null) {
            smoke = new ReleaseSmoke(game, smokeEnv, "1".equals(System.getenv("VEYLON_AUDIO_QA")));
        }
        shotMarks = parseShotMarks(shotEnv);
        capturePrefix = resolveCapturePrefix();
        return automated && !UrbanApartmentQaScene.manualNavigation(scene);
    }

    /** Strict, locale-independent parsing is only invoked for automated worlds. */
    static GameMode configuredGameMode(String configured) {
        if (configured == null) return GameMode.SURVIVAL;
        try {
            return GameMode.fromId(configured.trim().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("VEYLON_GAME_MODE must be survival or creative: " + configured,
                    invalid);
        }
    }

    /** The {@code VEYLON_GENERATOR} value that names the city from an isolated data directory. */
    static final String URBAN_DEVELOPMENT_GENERATOR = "urban-dev";
    /** The {@code VEYLON_GENERATOR} value that selects the wilderness, NEW FRONTIER's legacy world. */
    static final String WILDERNESS_GENERATOR = "wilderness";

    /**
     * The QA selector of this session's new world, which NEW FRONTIER opens on and automated worlds
     * build: unset is the ordinary default, the abandoned city; {@code wilderness} the legacy world;
     * {@code urban-dev} the city too, kept as its alias because the recorded QA commands name it
     * (0.9.2 D-15).
     *
     * <p>{@code urban-dev} refuses to run unless {@code veylon.dataDir} points away from the
     * player's data directory, so a QA world chosen by name can never be saved over a real save.
     * Invalid values fail explicitly, like {@code VEYLON_GAME_MODE}.
     *
     * @param isolatedDataDirectory {@link AppPaths#isolatedFromPlayerData()}
     */
    static WorldKind configuredWorld(String configured, boolean isolatedDataDirectory) {
        if (configured == null || configured.isBlank()) {
            return WorldKind.DEFAULT;
        }
        String value = configured.trim().toLowerCase(Locale.ROOT);
        if (WILDERNESS_GENERATOR.equals(value)) {
            return WorldKind.WILDERNESS;
        }
        if (!URBAN_DEVELOPMENT_GENERATOR.equals(value)) {
            throw new IllegalArgumentException("VEYLON_GENERATOR must be " + WILDERNESS_GENERATOR + ", "
                    + URBAN_DEVELOPMENT_GENERATOR + " or unset: " + configured);
        }
        if (!isolatedDataDirectory) {
            throw new IllegalStateException("VEYLON_GENERATOR=" + URBAN_DEVELOPMENT_GENERATOR
                    + " needs an isolated data directory so it cannot replace a real save: run"
                    + " with -Dveylon.dataDir=<dir> (Gradle: -PveylonDataDir=build/qa/<name>)");
        }
        return WorldKind.CITY;
    }

    /**
     * The world a scripted scene plays. A city tour ({@code urban_*}) and the save audit play the
     * session's world, and only from an isolated data directory, since they press F5 into the
     * ordinary slot path, as they always did behind {@code urban-dev}. Every other scene was made
     * for the wilderness and keeps it unless {@code VEYLON_GENERATOR} names a world.
     *
     * @param sessionWorld the session's world from {@link #configuredWorld}
     */
    static WorldKind sceneWorld(String scene, String selector, WorldKind sessionWorld,
                                boolean isolatedDataDirectory) {
        if (scene == null || scene.isBlank()) {
            return sessionWorld;
        }
        String name = scene.trim().toLowerCase(Locale.ROOT);
        if (name.startsWith("urban_") || name.equals("save_audit")) {
            if (sessionWorld == WorldKind.CITY && !isolatedDataDirectory) {
                throw new IllegalStateException("VEYLON_SCENE=" + name + " plays a city and saves into the"
                        + " slot: run with -Dveylon.dataDir=<dir> (Gradle: -PveylonDataDir=build/qa/<name>)");
            }
            return sessionWorld;
        }
        return selector == null || selector.isBlank() ? WorldKind.WILDERNESS : sessionWorld;
    }

    /** {@code VEYLON_SHOT="5,10"} captures the framebuffer at those elapsed seconds. */
    private static double[] parseShotMarks(String shotEnv) {
        if (shotEnv == null || shotEnv.isBlank()) {
            return new double[0];
        }
        String[] parts = shotEnv.split(",");
        double[] marks = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                marks[i] = Double.parseDouble(parts[i].trim());
            } catch (NumberFormatException e) {
                marks[i] = -1;
            }
        }
        return marks;
    }

    private String resolveCapturePrefix() {
        String tag = System.getenv("VEYLON_CAPTURE_TAG");
        if (tag != null && !tag.isBlank()) {
            return tag.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        }
        if (scene != null && !scene.isBlank()) {
            return scene.equals("urban_apartments") || scene.equals("urban_apartments_night")
                    || scene.equals("urban_apartments_lit_night")
                    ? scene + "_scripted_camera" : scene;
        }
        if (frontendQa) {
            return "frontend_" + frontendScreen.trim().toLowerCase(Locale.ROOT);
        }
        return "shot";
    }

    /** A scripted scene asks for a labelled capture of the frame about to render; inert headless. */
    void requestCapture(String label) {
        if ((sceneSession || frontendRoute != null) && sceneCaptures.size() < MAX_SCENE_CAPTURES) {
            sceneCaptures.add(label.replaceAll("[^A-Za-z0-9._-]", "_"));
        }
    }

    /** Closes a scripted scene's session once its queued captures are written; inert headless. */
    void finishScriptedRun() {
        finishAfterCaptures = sceneSession;
    }

    /** Captures any screenshot due by {@code now}, after the frame has rendered. */
    private void captureDueScreenshots(double now) {
        if (!sceneCaptures.isEmpty()) {
            capture(capturePrefix + "_" + sceneCaptures.remove());
        } else if (finishAfterCaptures) {
            game.window.requestClose();
        }
        double elapsed = now - sessionStart;
        if (shotIndex >= shotMarks.length || elapsed < shotMarks[shotIndex]) {
            return;
        }
        capture(capturePrefix + "_" + (int) shotMarks[shotIndex] + "s");
        shotIndex++;
        if (shotIndex >= shotMarks.length && smoke == null) {
            game.window.requestClose();
        }
    }

    private void capture(String name) {
        ScreenshotUtil.capture(game.window.framebufferWidth(), game.window.framebufferHeight(), name);
        System.out.println("[capture] name=" + name + " tag=" + capturePrefix
                + " scene=" + (scene == null ? "frontend" : scene)
                + " framebuffer=" + game.window.framebufferWidth()
                + "x" + game.window.framebufferHeight()
                + " particles=" + game.renderer.particlesDrawn
                + " particleSubmissions=" + game.renderer.particleDrawCalls
                + " drawCalls=" + (game.renderer.drawCalls + game.ui.drawCallsLastFrame())
                + " uiSubmissions=" + game.ui.drawCallsLastFrame()
                + " uiScale=" + game.ui.uiScale()
                + " triangles=" + game.renderer.trianglesRendered
                + " glErrors=" + game.window.glErrorCount()
                + " khrErrors=" + game.window.glDebugErrorCount());
    }

    /** Before the frame's input is polled: the smoke moves its player before the frame that shows it. */
    void beforePoll(double rawDt, double now) {
        if (smoke != null) {
            smoke.recordFortressApproach(rawDt, now);
        }
    }

    /** After the poll and before the frame: a scene presses this frame's keys and moves its camera. */
    void beforeFrame(double now) {
        qa.updateShowcases(now - sessionStart);
    }

    /** On the title's graphics options, before the screen reads its input. */
    void beforeOptions(float dt) {
        qa.updateTitleOptionsQa(dt);
    }

    /** In play once the camera is placed: a showcase may set what a paused frame has just cleared. */
    void afterCamera(float dt) {
        qa.updateMiningShowcase(dt);
    }

    /** Once the frame has rendered: the smoke's statistics, then any capture that is due. */
    void afterFrame(double now) {
        if (smoke != null) {
            smoke.sampleRenderStats();
        }
        captureDueScreenshots(now);
    }

    /** Last in the frame, after its input has ended: the keys a route presses belong to the next one. */
    void endFrame(double now) {
        double elapsed = now - sessionStart;
        if (frontendRoute != null) {
            frontendRoute.advance(elapsed);
        }
        if (smoke != null) {
            smoke.advance(elapsed, now);
        }
    }

    /** Marks the wall-clock origin every scheduled phase is measured from. */
    void beginSession(double now) {
        sessionStart = now;
        if (smoke != null) {
            smoke.begin();
        }
    }

    /** Fails a smoke session that found anything wrong; called after resource teardown. */
    void assertSmokeGatePassed() {
        if (smoke != null) {
            smoke.assertGatePassed();
        }
    }
}
