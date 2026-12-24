package com.veylon;

import com.veylon.world.WorldKind;

import java.util.Locale;

/**
 * The QA side of {@link QaTools}: the scenes and showcases of {@link QaHarness}, the pinned screens
 * of {@link FrontendCaptures} and the routes of {@link FrontendRouteQa}.
 *
 * <p>{@code META-INF/services} names this class and {@link java.util.ServiceLoader} creates it, which
 * is why it is public and has a public constructor; nothing else about it is meant for use from
 * outside. It creates its parts in {@link #attach}, once the game it serves is known.
 */
public final class QaToolkit implements QaTools {

    private Game game;
    private AutomatedRunDriver driver;
    private QaHarness harness;
    /** The native route of {@code VEYLON_FRONTEND=route} and its variants, or null. */
    private FrontendRouteQa route;

    /** For {@link java.util.ServiceLoader}. */
    public QaToolkit() {
    }

    @Override
    public void attach(Game game, AutomatedRunDriver driver) {
        this.game = game;
        this.driver = driver;
        harness = new QaHarness(game);
    }

    @Override
    public boolean manualScene(String scene) {
        return UrbanApartmentQaScene.manualNavigation(scene);
    }

    /**
     * The world a scripted scene plays. A city tour ({@code urban_*}) and the save audit play the
     * session's world, and only from an isolated data directory, since they press F5 into the
     * ordinary slot path, as they always did behind {@code urban-dev}. Every other scene was made
     * for the wilderness and keeps it unless {@code VEYLON_GENERATOR} names a world.
     *
     * @param sessionWorld the session's world from {@link AutomatedRunDriver#configuredWorld}
     */
    @Override
    public WorldKind sceneWorld(String scene, String selector, WorldKind sessionWorld,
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

    @Override
    public void stageScene(String scene) {
        harness.applyBenchmarkScene(scene);
    }

    /** The apartment scenes move the camera by script, and their files say so. */
    @Override
    public String capturePrefix(String scene) {
        return scene.equals("urban_apartments") || scene.equals("urban_apartments_night")
                || scene.equals("urban_apartments_lit_night")
                ? scene + "_scripted_camera" : scene;
    }

    @Override
    public void openFrontend(String screen) {
        if (FrontendRouteQa.names(screen)) {
            route = new FrontendRouteQa(game, driver, screen,
                    AutomatedRunDriver.configuredGameMode(System.getenv("VEYLON_GAME_MODE")));
        } else {
            new FrontendCaptures(game).openForQa(screen);
        }
    }

    @Override
    public void beforeFrame(double elapsed) {
        harness.updateShowcases(elapsed);
    }

    @Override
    public void beforeOptions(float dt) {
        harness.updateTitleOptionsQa(dt);
    }

    @Override
    public void afterCamera(float dt) {
        harness.updateMiningShowcase(dt);
    }

    @Override
    public void endFrame(double elapsed) {
        if (route != null) {
            route.advance(elapsed);
        }
    }
}
