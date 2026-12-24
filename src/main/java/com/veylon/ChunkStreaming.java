package com.veylon;

import com.veylon.world.LookAhead;
import com.veylon.world.World;
import com.veylon.world.urban.CityLookAhead;

import java.util.List;

/**
 * The frame's streaming step: generates the missing chunks nearest the player within the frame's
 * generation budget, lets a generated city drop its farthest chunks once it holds too many
 * ({@link ChunkRetention}), rebuilds the nearest dirty meshes within the meshing budget, then plans
 * a little ahead of the traveller unless the frame has been long already ({@link LookAhead}), and
 * times it so city QA can attribute a frame (urban milestone 24). It runs once a frame on the main
 * thread, after the control and simulation step and before rendering.
 */
final class ChunkStreaming {
    /** Chunks generated in one frame at most. */
    static final int GENERATE_PER_FRAME = 2;
    /** Chunk meshes rebuilt in one frame at most. */
    static final int MESH_PER_FRAME = 3;

    /** A frame whose chunks and meshes took this long leaves its planning ahead to a later one, */
    static final long YIELD_NANOS = 4_000_000;
    /** but not for more frames in a row than this. */
    static final int MAX_YIELDS = 4;
    /**
     * Planning ahead looks at least this many chunks round the player: the slow tick asks for the
     * sites and encounters of regions within 96 and 112 blocks at the shortest render distance too.
     */
    private static final int MIN_PLANNED_RADIUS = 7;

    /**
     * How far streaming generates: one ring beyond the render radius, so every chunk the renderer
     * draws has its eight neighbours and its mesh is built once, final (urban milestone 24).
     */
    static int generationRadius(int renderRadius) {
        return renderRadius + 1;
    }

    private final Game game;
    /** Drops a generated city's far chunks once it holds too many (urban milestone 24). */
    final ChunkRetention retention;
    /** When the last frame's streaming step began, by {@link System#nanoTime}. */
    long startedAt;
    /** What the last frame's generation, meshing and planning ahead cost, in nanoseconds. */
    long generationNanos, meshNanos, aheadNanos;
    /** Chunks the last frame generated, and every frame since this session began. */
    int generatedLastFrame;
    long generatedTotal;
    /** Plans what the way ahead needs, and the world whose way it is. */
    LookAhead ahead = new LookAhead(System::nanoTime);
    private World aheadIn;
    private int yields;

    ChunkStreaming(Game game) {
        this.game = game;
        this.retention = new ChunkRetention(game);
    }

    void frame() {
        var player = game.player;
        startedAt = System.nanoTime();
        generatedLastFrame = game.world.ensureChunks((int) player.pos.x, (int) player.pos.z,
                generationRadius(game.renderer.renderRadius()), GENERATE_PER_FRAME);
        if (generatedLastFrame > 0) {
            retention.afterStreaming();
        }
        long meshStart = System.nanoTime();
        game.renderer.buildDirtyMeshes(game.world, Math.floorDiv((int) player.pos.x, 16),
                Math.floorDiv((int) player.pos.z, 16), MESH_PER_FRAME);
        long end = System.nanoTime();
        generationNanos = meshStart - startedAt;
        meshNanos = end - meshStart;
        generatedTotal += generatedLastFrame;
        lookAheadAfter(end - startedAt);
        aheadNanos = System.nanoTime() - end;
    }

    /**
     * Plans ahead at the end of a frame, or leaves it to a later one when the frame's chunks and
     * meshes have taken long. It is not left while the streamed square itself still lacks a plan:
     * the next chunks would build that one anyway, all they need of it in one frame. Free of GL, so
     * a headless journey plays it too.
     */
    void lookAheadAfter(long spentNanos) {
        if (spentNanos >= YIELD_NANOS && !ahead.lacksNow() && ++yields <= MAX_YIELDS) { return; }
        yields = 0;
        lookAhead();
    }

    /**
     * Plans a little of what the way ahead of the player will need. A new world, made or loaded,
     * starts it over; the wilderness, whose settlements are state and not plans, has nothing to plan
     * ahead.
     */
    private void lookAhead() {
        World world = game.world;
        if (world != aheadIn) {
            aheadIn = world;
            ahead.begin(world.urban == null ? List.of() : List.of(new CityLookAhead(world)));
        }
        ahead.frame(game.player.pos.x, game.player.pos.z,
                Math.max(generationRadius(game.renderer.renderRadius()), MIN_PLANNED_RADIUS));
    }

    /** Lets go of the world being left, and of all that was to be planned in it. */
    void reset() {
        aheadIn = null;
        ahead.begin(List.of());
    }
}
