package com.veylon.world.urban;

import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.StairGeometry;
import com.veylon.world.VoxelAccess;
import com.veylon.world.VoxelClearance;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The graph a building's routes are proven on reads each cell's part in a move once. It must hold
 * exactly the moves {@link AccessibilityValidator#canMove} allows when every cell and sweep asks
 * the shared collision code, in any volume a planner could propose.
 */
class MoveGraphTest {
    private static final BlockType[] BLOCKS = BlockType.values();

    @Test
    void randomVolumesHoldExactlyTheMovesTheCollisionCodeAllows() {
        Random random = new Random(20260731);
        int moves = 0, treads = 0;
        for (int round = 0; round < 400; round++) {
            int width = 1 + random.nextInt(9), depth = 1 + random.nextInt(9), minY = random.nextInt(60);
            int maxY = minY + random.nextInt(12);
            int x0 = random.nextInt(200_000) - 100_000, z0 = random.nextInt(200_000) - 100_000;
            PlanVolume.Builder b = new PlanVolume.Builder(x0, z0, width, depth, minY, maxY);
            double open = .35 + .6 * random.nextDouble(), stairs = random.nextDouble() * .5;
            for (int y = minY; y <= maxY; y++) {
                for (int z = 0; z < depth; z++) {
                    for (int x = 0; x < width; x++) {
                        boolean slab = (y - minY) % 4 == 0 && random.nextDouble() < .7;
                        if (!slab && random.nextDouble() < open) { continue; }
                        BlockType block = slab ? BlockType.CONCRETE : random.nextDouble() < stairs
                                ? BLOCKS[BlockType.STAIRS_NORTH.ordinal() + random.nextInt(4)]
                                : BLOCKS[random.nextInt(BLOCKS.length)];
                        treads += StairGeometry.isStair(block) ? 1 : 0;
                        b.set(x0 + x, y, z0 + z, block);
                    }
                }
            }
            moves += assertHoldsTheRulesMoves(b.build(), "random volume " + round);
        }
        assertTrue(moves > 15_000 && treads > 2_000, "the volumes hold moves and stair treads: " + moves + ", " + treads);
    }

    @Test
    void plannedBuildingsHoldExactlyTheMovesTheCollisionCodeAllows() {
        long seed = 20260731L;
        for (int[] region : new int[][]{{0, 0}, {1, 2}}) {
            DistrictPlan district = CityPlanner.planDistricts(seed, region[0], region[1]);
            RouteCatalogue routes = RouteCatalogue.of(seed, district, CompoundClaims.of(seed, district));
            for (ParcelPlan parcel : district.parcels()) {
                PlanVolume volume = BuildingPlanner.planRoutes(parcel, district, routes).plan().voxels();
                assertHoldsTheRulesMoves(volume, "building " + parcel);
            }
        }
    }

    /** Compares the graph with one built by asking the collision code; returns its number of moves. */
    private static int assertHoldsTheRulesMoves(PlanVolume volume, String what) {
        MoveGraph graph = new MoveGraph(volume);
        VoxelAccess local = MoveGraph.local(volume);
        int cells = volume.cellCount(), count = 0;
        boolean[] stands = new boolean[cells];
        for (int cell = 0; cell < cells; cell++) {
            Vec3i at = at(volume, cell);
            stands[cell] = VoxelClearance.standable(local, at.x(), at.y(), at.z())
                    && !VoxelClearance.collides(local, at.x() + .5f, at.y(), at.z() + .5f,
                    VoxelClearance.BODY_WIDTH, VoxelClearance.BODY_HEIGHT, true);
            assertEquals(stands[cell], graph.stands(cell), () -> what + " standing at " + at);
        }
        int[][] to = new int[cells][4];
        for (int cell = 0; cell < cells; cell++) {
            Vec3i from = at(volume, cell);
            for (int d = 0; d < 4; d++) {
                to[cell][d] = stands[cell] ? target(volume, local, stands, from, MoveGraph.DIRECTIONS[d]) : -1;
                int direction = d;
                assertEquals(to[cell][d], graph.move(cell, d), () -> what + " from " + from + " direction " + direction);
                if (to[cell][d] >= 0) { count++; }
            }
        }
        assertEquals(count, graph.size(), what);
        int start = 0;
        while (start < cells && !stands[start]) { start++; }
        if (start < cells) {
            assertArrayEquals(reach(to, start, false), flood(graph, start, cells, false), what + " reached");
            assertArrayEquals(reach(to, start, true), flood(graph, start, cells, true), what + " returning");
        }
        return count;
    }

    /** One move out of a cell a body stands in, by {@link AccessibilityValidator#canMove}. */
    private static int target(PlanVolume volume, VoxelAccess local, boolean[] stands, Vec3i from, int[] direction) {
        int x = from.x() + direction[0], y = from.y(), z = from.z() + direction[1];
        if (!stands(volume, stands, x, y, z)) {
            if (stands(volume, stands, x, y + 1, z) && VoxelClearance.passable(local, from.x(), y + 2, from.z())) {
                y++;
            } else {
                int drop = 1;
                while (drop <= VoxelClearance.MAX_DROP && VoxelClearance.passable(local, x, y - drop + 1, z)
                        && !stands(volume, stands, x, y - drop, z)) { drop++; }
                if (drop > VoxelClearance.MAX_DROP || !stands(volume, stands, x, y - drop, z)
                        || !VoxelClearance.passable(local, x, y - drop + 1, z)) { return -1; }
                y -= drop;
            }
        }
        return AccessibilityValidator.canMove(local, from, new Vec3i(x, y, z)) ? cell(volume, x, y, z) : -1;
    }

    private static boolean[] flood(MoveGraph graph, int start, int cells, boolean backwards) {
        boolean[] marked = new boolean[cells];
        int[] queue = new int[cells];
        marked[start] = true;
        queue[0] = start;
        int reached = graph.flood(marked, queue, 1, backwards), count = 0;
        for (boolean m : marked) { count += m ? 1 : 0; }
        assertEquals(count, reached, "every marked cell is counted once");
        return marked;
    }

    /** Reachability by repeated passes over the reference's moves. */
    private static boolean[] reach(int[][] to, int start, boolean backwards) {
        boolean[] marked = new boolean[to.length];
        marked[start] = true;
        for (boolean grew = true; grew; ) {
            grew = false;
            for (int cell = 0; cell < to.length; cell++) {
                for (int next : to[cell]) {
                    if (next < 0) { continue; }
                    if (!backwards && marked[cell] && !marked[next]) { marked[next] = grew = true; }
                    if (backwards && marked[next] && !marked[cell]) { marked[cell] = grew = true; }
                }
            }
        }
        return marked;
    }

    private static boolean stands(PlanVolume volume, boolean[] stands, int x, int y, int z) {
        return x >= 0 && x < volume.width && z >= 0 && z < volume.depth && y >= volume.minY && y <= volume.maxY
                && stands[cell(volume, x, y, z)];
    }

    private static int cell(PlanVolume volume, int x, int y, int z) {
        return ((y - volume.minY) * volume.depth + z) * volume.width + x;
    }

    private static Vec3i at(PlanVolume volume, int cell) {
        return new Vec3i(cell % volume.width, cell / (volume.width * volume.depth) + volume.minY,
                cell / volume.width % volume.depth);
    }
}
