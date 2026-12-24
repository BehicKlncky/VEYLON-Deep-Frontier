package com.veylon;

/**
 * One 60 fps frame of a journey through the headless city, in the order {@link Game} plays it: the
 * player is put where the journey wants them, the control and simulation step runs, then the
 * streaming step. The test JVM has no GL context, so {@link ChunkStreaming#frame} itself cannot
 * run; {@link #stream} is its generation half and {@link #lookAhead} whatever plans ahead of the
 * traveller. The three are apart so that a measurement can time and count each by itself; a journey
 * that measures nothing plays them through {@link #frame}.
 */
final class HeadlessCityFrame {
    static final float DT = 1f / 60f;

    private HeadlessCityFrame() { }

    /** The whole frame, with the player at a point of the journey. */
    static void frame(Game g, float x, float y, float z) {
        play(g, x, y, z);
        stream(g);
        lookAhead(g);
    }

    /** Puts the player at a point of the journey, at rest, and plays the control and simulation step. */
    static void play(Game g, float x, float y, float z) {
        g.player.pos.set(x, y, z);
        g.player.vel.zero();
        g.playStep(DT, DT);
    }

    /** The frame's streaming step without its meshes. Returns the chunks it generated. */
    static int stream(Game g) {
        int made = g.world.ensureChunks((int) g.player.pos.x, (int) g.player.pos.z,
                ChunkStreaming.generationRadius(g.renderer.renderRadius()), ChunkStreaming.GENERATE_PER_FRAME);
        if (made > 0) { g.streaming.retention.afterStreaming(); }
        return made;
    }

    /**
     * The frame's planning ahead of the traveller, after its chunks as in the game. Apart from
     * {@link #stream}, so that the work it does ahead is told from what chunk generation still plans
     * on demand. The frame's chunks count as quick here, whatever the host, so it never yields.
     */
    static void lookAhead(Game g) {
        lookAhead(g, 0);
    }

    /** The same after chunks and meshes that took so long: past 4 ms the game may leave it to a later frame. */
    static void lookAhead(Game g, long spentNanos) {
        g.streaming.lookAheadAfter(spentNanos);
    }
}
