package com.veylon;

import com.veylon.world.WorldKind;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.UnaryOperator;

/**
 * What the QA scenes, tours and frontend routes need of a running game, and the only thing the game
 * knows of them. They live in {@code src/qa/java}, which no package contains: {@code gradlew runQa}
 * and the tests put them on the class path, where {@link #find} finds their provider,
 * {@code QaToolkit}. The shipped game has none and runs with {@link #NONE}.
 *
 * <p>{@link AutomatedRunDriver} calls every method on the main thread. The order of the calls inside
 * a frame is part of the contract: the scenes press keys and move the camera through it.
 */
interface QaTools {

    /** The shipped game: there are no QA tools, and every call does nothing. */
    QaTools NONE = new QaTools() {
    };

    /** The variables only QA tools can serve, in the order {@link #ignoredLine} names them. */
    List<String> VARIABLES = List.of("VEYLON_SCENE", "VEYLON_FRONTEND", "VEYLON_QA_SET_OPTIONS");

    /**
     * The provider on the class path, or {@link #NONE}. Only {@link AutomatedRunDriver#configure}
     * asks, once: a constructor that did would give every headless test the QA tools. A provider
     * that cannot be created is an error and ends the launch.
     */
    static QaTools find() {
        return ServiceLoader.load(QaTools.class, QaTools.class.getClassLoader()).findFirst().orElse(NONE);
    }

    /**
     * What a game without QA tools says about the QA variables that are set, or null when none is.
     *
     * @param env the environment by variable name, null for one that is unset
     */
    static String ignoredLine(UnaryOperator<String> env) {
        List<String> set = new ArrayList<>();
        for (String variable : VARIABLES) {
            String value = env.apply(variable);
            if (value != null && !value.isBlank()) {
                set.add(variable);
            }
        }
        return set.isEmpty() ? null : "[qa] ignored: " + String.join(", ", set)
                + " (the shipped game has no QA tools; run them from the source tree with gradlew runQa)";
    }

    // ------------------------------------------------------------------
    // The start of a session
    // ------------------------------------------------------------------

    /** The first call, before the session's autosave, world or screen is decided. */
    default void attach(Game game, AutomatedRunDriver driver) {
    }

    /** Whether the player drives {@code scene}: Survival, with ordinary mouse look. */
    default boolean manualScene(String scene) {
        return false;
    }

    /**
     * The world {@code scene} plays, which may refuse to play one from the player's data directory.
     *
     * @param scene        the scene, or null in a smoke or a plain timed capture
     * @param selector     {@code VEYLON_GENERATOR}, or null
     * @param sessionWorld the session's world from {@link AutomatedRunDriver#configuredWorld}
     */
    default WorldKind sceneWorld(String scene, String selector, WorldKind sessionWorld,
                                 boolean isolatedDataDirectory) {
        return sessionWorld;
    }

    /** Stages {@code scene} in the new world, before the session counts as playing. */
    default void stageScene(String scene) {
    }

    /** What the files of {@code scene}'s captures begin with. */
    default String capturePrefix(String scene) {
        return scene;
    }

    /** Opens the {@code VEYLON_FRONTEND} screen, or starts the route, that {@code screen} names; the title is up. */
    default void openFrontend(String screen) {
    }

    // ------------------------------------------------------------------
    // Every frame, in this order
    // ------------------------------------------------------------------

    /**
     * After the window is polled and before the frame, which reads the keys pressed here.
     *
     * @param elapsed seconds since the session began
     */
    default void beforeFrame(double elapsed) {
    }

    /** On the title's graphics options only, before the screen reads its input. */
    default void beforeOptions(float dt) {
    }

    /** In play, once the camera is placed and a paused frame has cleared the mining and prompt state. */
    default void afterCamera(float dt) {
    }

    /**
     * After the frame is captured and swapped, its input has ended and a presented load is done:
     * the keys pressed here belong to the next frame. The release smoke advances after it.
     *
     * @param elapsed seconds since the session began
     */
    default void endFrame(double elapsed) {
    }
}
