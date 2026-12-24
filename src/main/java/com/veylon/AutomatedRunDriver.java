package com.veylon;

import com.veylon.gfx.ScreenshotUtil;
import com.veylon.entity.GameMode;
import com.veylon.util.AppPaths;
import com.veylon.world.WorldKind;
import com.veylon.world.WorldSeed;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Random;
import java.util.function.UnaryOperator;

/**
 * Drives the {@code VEYLON_*} automated sessions: benchmark scenes, timed
 * screenshot captures, front-end captures and the {@linkplain ReleaseSmoke release smoke}.
 *
 * <p>All of it is inert unless the corresponding environment variable is set,
 * which is the whole reason it can live outside the play loop. A normal run
 * constructs this, calls {@link #configure()}, and every per-frame hook after
 * that returns immediately.
 *
 * <p>The scenes, screens and routes themselves are {@linkplain QaTools QA tools}, which the shipped
 * game does not contain. What stays here works in a package too: the smoke, {@code VEYLON_SHOT}'s
 * timed captures, the session's seed, world and mode, and the queue that writes captures in order.
 *
 * <p>It sits in {@code com.veylon} rather than {@code com.veylon.qa} because it drives
 * {@code Game.appState} and the screen fields, which are package-private on purpose.
 */
final class AutomatedRunDriver {

    private final Game game;

    /** The QA tools of this build; {@link QaTools#NONE} until {@link #configure} looks for them. */
    QaTools qa = QaTools.NONE;
    /** What the environment made of this session; nothing automated until {@link #configure} reads it. */
    private Session session = new Session(false, null, null, "shot");
    private double[] shotMarks = new double[0];
    /** The release smoke, or null in every session {@code VEYLON_SMOKE} did not ask for. */
    private ReleaseSmoke smoke;

    // Session progress.
    /** Wall-clock origin of the session, so phases can be scheduled against it. */
    private double sessionStart;
    private int shotIndex;
    /** Labelled captures a scripted scene requested, written after their frames render. */
    private final ArrayDeque<String> sceneCaptures = new ArrayDeque<>();
    private static final int MAX_SCENE_CAPTURES = 16;
    private boolean finishAfterCaptures;

    /**
     * What the environment asks a session to be, as far as this build can serve it.
     *
     * @param automated     whether a scene, capture, screen, route or the smoke drives it
     * @param scene         {@code VEYLON_SCENE}, or null
     * @param frontend      {@code VEYLON_FRONTEND}, or null
     * @param capturePrefix what the names of its captures begin with
     */
    record Session(boolean automated, String scene, String frontend, String capturePrefix) {

        /**
         * Without QA tools the scene and the frontend screen are dropped before anything is decided
         * from them. Otherwise a shipped game that finds one set would start an automated session
         * with nothing staged, without autosave and mouse look, and name its captures after a scene
         * it never showed.
         *
         * @param env the environment by variable name, null for one that is unset
         */
        static Session of(UnaryOperator<String> env, QaTools tools) {
            boolean shipped = tools == QaTools.NONE;
            String scene = shipped ? null : env.apply("VEYLON_SCENE");
            String frontend = shipped ? null : env.apply("VEYLON_FRONTEND");
            boolean automated = env.apply("VEYLON_SMOKE") != null || named(scene)
                    || named(env.apply("VEYLON_SHOT")) || named(frontend);
            return new Session(automated, scene, frontend,
                    prefix(env.apply("VEYLON_CAPTURE_TAG"), scene, frontend, tools));
        }

        private static String prefix(String tag, String scene, String frontend, QaTools tools) {
            if (named(tag)) {
                return tag.trim().replaceAll("[^A-Za-z0-9._-]", "_");
            }
            if (named(scene)) {
                return tools.capturePrefix(scene);
            }
            if (named(frontend)) {
                return "frontend_" + frontend.trim().toLowerCase(Locale.ROOT);
            }
            return "shot";
        }

        private static boolean named(String value) {
            return value != null && !value.isBlank();
        }

        /** Whether a frontend screen or route was asked for, which starts on the title. */
        boolean onFrontend() {
            return named(frontend);
        }

        /** Whether the session starts in a new world: a scene, the smoke or a timed capture. */
        boolean inWorld() {
            return automated && !onFrontend();
        }
    }

    AutomatedRunDriver(Game game) {
        this.game = game;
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
        qa = QaTools.find();
        String ignored = qa == QaTools.NONE ? QaTools.ignoredLine(System::getenv) : null;
        if (ignored != null) {
            System.out.println(ignored);
        }
        qa.attach(game, this);
        session = Session.of(System::getenv, qa);
        // Milestone 05: no scene, capture, route or smoke run autosaves unless VEYLON_AUTOSAVE=on asks.
        // Decided before any scene stages, since a scene may need to know.
        game.saves.autosave().startSession(session.automated(), System.getenv("VEYLON_AUTOSAVE"));
        // The playtest journal follows the same rule with VEYLON_JOURNAL: a smoke may run beside a player's saves.
        game.saves.playtest().startSession(session.automated(), System.getenv("VEYLON_JOURNAL"));
        String selector = System.getenv("VEYLON_GENERATOR");
        WorldKind kind = configuredWorld(selector, AppPaths.isolatedFromPlayerData());
        game.frontend.newWorldKind = kind;

        String scene = session.scene();
        if (session.inWorld()) {
            kind = qa.sceneWorld(scene, selector, kind, AppPaths.isolatedFromPlayerData());
            game.newWorld(game.sessionSeed, true, kind,
                    qa.manualScene(scene) ? GameMode.SURVIVAL
                            : configuredGameMode(System.getenv("VEYLON_GAME_MODE")));
            qa.stageScene(scene);
            game.appState = Game.AppState.PLAYING;
            game.window.captureCursor(true, game.input);
        } else {
            game.appState = Game.AppState.TITLE;
            game.window.captureCursor(false, game.input);
            if (session.onFrontend()) {
                qa.openFrontend(session.frontend().trim().toLowerCase(Locale.ROOT));
            }
        }

        String smokeEnv = System.getenv("VEYLON_SMOKE");
        if (smokeEnv != null) {
            smoke = new ReleaseSmoke(game, smokeEnv, "1".equals(System.getenv("VEYLON_AUDIO_QA")));
        }
        shotMarks = parseShotMarks(System.getenv("VEYLON_SHOT"));
        return session.automated() && !qa.manualScene(scene);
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

    /** A scripted scene asks for a labelled capture of the frame about to render; inert headless. */
    void requestCapture(String label) {
        if (session.automated() && sceneCaptures.size() < MAX_SCENE_CAPTURES) {
            sceneCaptures.add(label.replaceAll("[^A-Za-z0-9._-]", "_"));
        }
    }

    /** Closes a scripted scene's session once its queued captures are written; inert headless. */
    void finishScriptedRun() {
        finishAfterCaptures = session.inWorld();
    }

    /** Captures any screenshot due by {@code now}, after the frame has rendered. */
    private void captureDueScreenshots(double now) {
        if (!sceneCaptures.isEmpty()) {
            capture(session.capturePrefix() + "_" + sceneCaptures.remove());
        } else if (finishAfterCaptures) {
            game.window.requestClose();
        }
        double elapsed = now - sessionStart;
        if (shotIndex >= shotMarks.length || elapsed < shotMarks[shotIndex]) {
            return;
        }
        capture(session.capturePrefix() + "_" + (int) shotMarks[shotIndex] + "s");
        shotIndex++;
        if (shotIndex >= shotMarks.length && smoke == null) {
            game.window.requestClose();
        }
    }

    private void capture(String name) {
        ScreenshotUtil.capture(game.window.framebufferWidth(), game.window.framebufferHeight(), name);
        System.out.println("[capture] name=" + name + " tag=" + session.capturePrefix()
                + " scene=" + (session.scene() == null ? "frontend" : session.scene())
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
        qa.beforeFrame(now - sessionStart);
    }

    /** On the title's graphics options, before the screen reads its input. */
    void beforeOptions(float dt) {
        qa.beforeOptions(dt);
    }

    /** In play once the camera is placed: a showcase may set what a paused frame has just cleared. */
    void afterCamera(float dt) {
        qa.afterCamera(dt);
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
        qa.endFrame(elapsed);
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
