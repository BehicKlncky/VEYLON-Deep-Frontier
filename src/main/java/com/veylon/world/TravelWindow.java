package com.veylon.world;

/**
 * Where the player's chunks are and where they will be needed next: the square of chunks streaming
 * keeps round the player, the {@value #LEAD_CHUNKS} further rows it will need if the player goes on
 * as now, and one ring on every side for a turn. {@link LookAhead} keeps one and hands it to its
 * sources, which measure their work with {@link #steps}.
 *
 * <p>The heading is one of eight, or none, and comes from where the player has been, never from a
 * velocity: a journey may be flown, walked, ridden through a menu or set by a test. A jump farther
 * than {@value #JUMP_BLOCKS} blocks in one frame is no journey and leaves no heading.
 */
public final class TravelWindow {
    /** Chunk rows planned ahead of the streamed square in the direction of travel: 64 blocks. */
    public static final int LEAD_CHUNKS = 4;
    /** {@link #steps} of ground that only a turn would bring near: planned between the second and third row ahead. */
    public static final int ASIDE = 2;
    /** {@link #steps} of ground that needs nothing yet. */
    public static final int OUT = -1;
    /** Blocks between two readings of the heading. */
    static final float HEADING_BLOCKS = 4;
    /** Farther than any body moves in one frame. */
    static final float JUMP_BLOCKS = 32;
    /** tan 22.5 degrees: the slope between two of the eight headings. */
    private static final float HALF_OCTANT = 0.41421356f;

    private int cx, cz, radius = -1, dx, dz;
    private float x, z, fromX, fromZ;
    private boolean jumped;

    /**
     * Follows the player to a point. Costs a few comparisons and allocates nothing.
     *
     * @param radius the streamed square's radius in chunks
     * @return whether the window or its heading changed, so that other work is wanted than before
     */
    boolean follow(float toX, float toZ, int radius) {
        jumped = this.radius < 0 || Math.max(Math.abs(toX - x), Math.abs(toZ - z)) > JUMP_BLOCKS;
        x = toX;
        z = toZ;
        // The chunk World.ensureChunks centres on, truncation at zero included.
        int ncx = Math.floorDiv((int) toX, Chunk.SX), ncz = Math.floorDiv((int) toZ, Chunk.SZ);
        int ndx = dx, ndz = dz;
        if (jumped) {
            fromX = toX;
            fromZ = toZ;
            ndx = ndz = 0;
        } else {
            float gx = toX - fromX, gz = toZ - fromZ, ax = Math.abs(gx), az = Math.abs(gz);
            if (Math.max(ax, az) >= HEADING_BLOCKS) {
                ndx = ax < az * HALF_OCTANT ? 0 : gx < 0 ? -1 : 1;
                ndz = az < ax * HALF_OCTANT ? 0 : gz < 0 ? -1 : 1;
                fromX = toX;
                fromZ = toZ;
            }
        }
        boolean changed = jumped || ncx != cx || ncz != cz || ndx != dx || ndz != dz || radius != this.radius;
        cx = ncx;
        cz = ncz;
        dx = ndx;
        dz = ndz;
        this.radius = radius;
        return changed;
    }

    /** Whether the last point was no step from the one before: a new world, a load or a teleport. */
    boolean jumped() {
        return jumped;
    }

    /** Forgets the player, so the next point is a jump. */
    void reset() {
        radius = -1;
        dx = dz = 0;
    }

    /**
     * How soon some ground is needed: 0 when it reaches into the streamed square, 1 to
     * {@link #LEAD_CHUNKS} for the row of chunks ahead that brings it in, {@link #ASIDE} in the ring
     * beside or behind, {@link #OUT} beyond.
     *
     * @param x0 the ground's lowest block column, and so on, inclusive
     */
    public int steps(int x0, int z0, int x1, int z1) {
        int west = Math.floorDiv(x0, Chunk.SX) - cx, east = Math.floorDiv(x1, Chunk.SX) - cx;
        int north = Math.floorDiv(z0, Chunk.SZ) - cz, south = Math.floorDiv(z1, Chunk.SZ) - cz;
        int far = radius + LEAD_CHUNKS;
        if (west > far || east < -far || north > far || south < -far) { return OUT; }
        boolean aside = west <= radius + 1 && east >= -radius - 1 && north <= radius + 1 && south >= -radius - 1;
        for (int k = 0; k <= LEAD_CHUNKS; k++) {
            if (k > ASIDE && aside) { break; }
            if (west - k * dx <= radius && east - k * dx >= -radius && north - k * dz <= radius && south - k * dz >= -radius) {
                return k;
            }
        }
        return aside ? ASIDE : OUT;
    }

    /** The player's column, to the chunk. */
    public int centreX() { return cx * Chunk.SX; }
    public int centreZ() { return cz * Chunk.SZ; }

    /** The lowest and highest block columns {@link #steps} can answer for. */
    public int minX() { return (cx - radius - LEAD_CHUNKS) * Chunk.SX; }
    public int minZ() { return (cz - radius - LEAD_CHUNKS) * Chunk.SZ; }
    public int maxX() { return (cx + radius + LEAD_CHUNKS) * Chunk.SX + Chunk.SX - 1; }
    public int maxZ() { return (cz + radius + LEAD_CHUNKS) * Chunk.SZ + Chunk.SZ - 1; }
}
