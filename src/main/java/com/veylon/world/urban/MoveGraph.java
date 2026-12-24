package com.veylon.world.urban;

import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.StairGeometry;
import com.veylon.world.VoxelAccess;
import com.veylon.world.VoxelClearance;

import java.util.Arrays;

/**
 * Every move a standing body can make inside a bounded volume: a node for each cell it stands in and
 * from each at most one move a direction, level, one step up or a drop, by the rule of
 * {@link AccessibilityValidator#canMove}. Cells are numbered in the volume's own order (x fastest,
 * then z, then y).
 *
 * <p>Planning a building proves its routes on this graph, which was nine tenths of a plan's cost
 * while every cell and move asked the shared collision code for its boxes. A body is narrower than
 * a cell, so what it touches at rest and while it moves is a handful of whole cells: their parts
 * ({@link #PART}) are read once, and only a cell with stair treads still needs the boxes.
 */
final class MoveGraph {
    static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /**
     * A block's part in a move, as {@link VoxelClearance} answers for a space filled with it: a body
     * passes it, it holds a body above it (solid) or in it (a ladder, water), and a body's box
     * collides with all of it (full) or with its treads. {@code STANDS} marks a cell a body stands in.
     */
    private static final int PASSES = 1, SOLID = 2, HOLDS = 4, FULL = 8, TREADS = 16, STANDS = 32;
    private static final byte[] PART = new byte[BlockType.values().length];
    /** Border layers: a drop reads down to {@link VoxelClearance#MAX_DROP} below a cell, a step two above. */
    private static final int BELOW = VoxelClearance.MAX_DROP, ABOVE = 2;

    static {
        for (BlockType type : BlockType.values()) {
            VoxelAccess filled = new VoxelAccess() {
                @Override public BlockType getBlock(int x, int y, int z) { return type; }
                @Override public boolean isColumnLoaded(int x, int z) { return true; }
            };
            int part = VoxelClearance.passable(filled, 0, 1, 0) ? PASSES : 0;
            if (type.solid) { part |= SOLID; }
            if (type.isClimbable() || type == BlockType.WATER) { part |= HOLDS; }
            if (StairGeometry.isStair(type)) {
                part |= TREADS;
            } else if (VoxelClearance.collides(filled, .5f, 1, .5f,
                    VoxelClearance.BODY_WIDTH, VoxelClearance.BODY_HEIGHT, true)) {
                part |= FULL;
            }
            PART[type.ordinal()] = (byte) part;
        }
    }

    private final int width, depth, minY, height, row, layer;
    /** The volume in local coordinates, which keep the collider's arithmetic precise in far regions. */
    private final VoxelAccess local;
    /** Each cell's part, with a border of air round the volume, as a volume answers outside itself. */
    private final byte[] parts;
    private final boolean[] stands;
    /** The cell each move leads to, four a cell in {@link #DIRECTIONS}' order; -1 without one. */
    private final int[] moves;
    private final int[] arrivals, nextArrival, arrivesFrom;
    private int count;

    MoveGraph(PlanVolume volume) {
        width = volume.width;
        depth = volume.depth;
        minY = volume.minY;
        height = volume.maxY - minY + 1;
        row = width + 2;
        layer = row * (depth + 2);
        local = local(volume);
        parts = new byte[layer * (height + BELOW + ABOVE)];
        int cells = volume.cellCount();
        stands = new boolean[cells];
        moves = new int[cells * 4];
        arrivals = new int[cells];
        nextArrival = new int[cells * 4];
        arrivesFrom = new int[cells * 4];
        Arrays.fill(parts, PART[BlockType.AIR.ordinal()]);
        Arrays.fill(moves, -1);
        Arrays.fill(arrivals, -1);
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < depth; z++) {
                for (int x = 0, p = part(x, y, z); x < width; x++, p++) {
                    parts[p] = PART[volume.getBlock(x + volume.x0, y + minY, z + volume.z0).ordinal()];
                }
            }
        }
        for (int y = 0, cell = 0; y < height; y++) {
            for (int z = 0; z < depth; z++) {
                for (int x = 0, p = part(x, y, z); x < width; x++, p++, cell++) {
                    if (standsIn(p, x, y, z)) {
                        stands[cell] = true;
                        parts[p] |= STANDS;
                    }
                }
            }
        }
        for (int y = 0, cell = 0; y < height; y++) {
            for (int z = 0; z < depth; z++) {
                for (int x = 0, p = part(x, y, z); x < width; x++, p++, cell++) {
                    if (stands[cell]) { leave(cell, p, x, y, z); }
                }
            }
        }
    }

    /** A volume seen from its own corner: x and z from 0, y as it is. */
    static VoxelAccess local(PlanVolume volume) {
        return new VoxelAccess() {
            @Override public BlockType getBlock(int x, int y, int z) {
                return volume.getBlock(x + volume.x0, y, z + volume.z0);
            }
            @Override public boolean isColumnLoaded(int x, int z) {
                return volume.isColumnLoaded(x + volume.x0, z + volume.z0);
            }
        };
    }

    /** Whether a body stands in the cell. */
    boolean stands(int cell) { return stands[cell]; }

    /** The cell a move in one of {@link #DIRECTIONS} leads to; -1 when there is none. */
    int move(int cell, int direction) { return moves[cell * 4 + direction]; }

    /** How many directed moves there are. */
    int size() { return count; }

    /**
     * Marks every cell reachable from the first {@code tail} cells of the queue, which are marked
     * already, along the moves or against them; returns how many cells are marked in the end.
     */
    int flood(boolean[] marked, int[] queue, int tail, boolean backwards) {
        for (int head = 0; head < tail; head++) {
            int cell = queue[head];
            if (backwards) {
                for (int arrival = arrivals[cell]; arrival >= 0; arrival = nextArrival[arrival]) {
                    int from = arrivesFrom[arrival];
                    if (!marked[from]) { marked[from] = true; queue[tail++] = from; }
                }
            } else {
                for (int move = cell * 4; move < cell * 4 + 4; move++) {
                    int to = moves[move];
                    if (to >= 0 && !marked[to]) { marked[to] = true; queue[tail++] = to; }
                }
            }
        }
        return tail;
    }

    private int part(int x, int y, int z) { return (y + BELOW) * layer + (z + 1) * row + x + 1; }

    /** {@link VoxelClearance#standable}, and room at rest for the body's box. */
    private boolean standsIn(int p, int x, int y, int z) {
        int feet = parts[p], head = parts[p + layer];
        if ((feet & head & PASSES) == 0 || (parts[p - layer] & SOLID) == 0 && (feet & HOLDS) == 0) { return false; }
        int met = feet | head;
        return (met & TREADS) == 0 ? (met & FULL) == 0 : !VoxelClearance.collides(local, x + .5f, y + minY, z + .5f,
                VoxelClearance.BODY_WIDTH, VoxelClearance.BODY_HEIGHT, true);
    }

    /** The moves out of one cell: in each direction level, else a step up, else the first floor below. */
    private void leave(int cell, int p, int x, int y, int z) {
        for (int d = 0; d < 4; d++) {
            int dx = DIRECTIONS[d][0], dz = DIRECTIONS[d][1], dy = 0;
            int beside = p + dx + dz * row;
            if ((parts[beside] & STANDS) == 0) {
                if ((parts[beside + layer] & STANDS) != 0 && (parts[p + 2 * layer] & PASSES) != 0) {
                    dy = 1;
                } else {
                    for (int drop = 1; drop <= VoxelClearance.MAX_DROP; drop++) {
                        if ((parts[beside - (drop - 1) * layer] & PASSES) == 0) { break; }
                        if ((parts[beside - drop * layer] & STANDS) != 0) { dy = -drop; break; }
                    }
                    if (dy == 0) { continue; }
                }
            }
            if (!clear(p, beside, dy, x, y, z, dx, dz)) { continue; }
            int to = cell + dx + (dz + dy * depth) * width;
            moves[cell * 4 + d] = to;
            arrivesFrom[count] = cell;
            nextArrival[count] = arrivals[to];
            arrivals[to] = count++;
        }
    }

    /**
     * Whether nothing meets the body between two cells it stands in: in the source's column at the
     * higher of the two heights, and in the target's from there down to its floor. The sweep
     * touches no other column. Where a tread is among those cells its boxes decide.
     */
    private boolean clear(int p, int beside, int dy, int x, int y, int z, int dx, int dz) {
        int high = Math.max(dy, 0);
        int met = parts[p + high * layer] | parts[p + (high + 1) * layer];
        for (int h = dy; h <= high + 1; h++) { met |= parts[beside + h * layer]; }
        return (met & TREADS) == 0 ? (met & FULL) == 0 : AccessibilityValidator.canMove(local,
                new Vec3i(x, y + minY, z), new Vec3i(x + dx, y + minY + dy, z + dz));
    }
}
