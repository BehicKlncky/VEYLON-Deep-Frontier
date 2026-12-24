package com.veylon.world;

import com.veylon.world.urban.CityPlanner;
import com.veylon.world.urban.DistrictPlan;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.RouteCatalogue;
import com.veylon.world.urban.TransitNetwork;
import com.veylon.world.urban.UrbanDatum;
import com.veylon.world.urban.UrbanIds;
import com.veylon.world.urban.UrbanSurface;
import com.veylon.world.urban.UrbanSurfaceMaterials;
import java.util.ArrayDeque;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The city as chunks, through {@code World.getOrCreateChunk}: generation order changes nothing, the
 * streets round the spawn are walkable and join it, no wilderness feature reaches the city, plan
 * queries never generate a chunk and answer the ground rather than the column top, and beyond the
 * regions ids can name the city is the flat datum (DESIGN §11 determinism criteria).
 */
class UrbanStreetNetworkGenerationTest {

    private static final long[] SEEDS = {20_260_731L, -4_242L, 7L, 0L, 987_654_321L,
            -9_000_000_000_000_000_000L};
    private static final int STREET = UrbanDatum.STREET_Y;

    // ---- chunk order -----------------------------------------------------

    @Test
    void chunkCreationOrderNeverChangesBlocksHeightsOrIdentities() {
        for (long seed : SEEDS) {
            // Six by six chunks around the corner where four regions meet,
            // spiralling out from the spawn chunk.
            int[] spawn = CityPlanner.planDistricts(seed, 0, 0).spawnAnchor();
            assertOrderIndependent(seed, window(-3, -3, 6),
                    new int[]{Math.floorDiv(spawn[0], Chunk.SX), Math.floorDiv(spawn[1], Chunk.SZ)});
        }
        // The far pair at about ±4096 regions: overflow and negative rounding.
        for (long seed : new long[]{SEEDS[1], SEEDS[5]}) {
            assertOrderIndependent(seed, window(65_533, -65_539, 6), new int[]{65_536, -65_536});
            assertOrderIndependent(seed, window(-65_555, 65_517, 6), new int[]{-65_552, 65_520});
        }
    }

    /** @param spiralCentre the chunk the outward spiral starts from */
    private static void assertOrderIndependent(long seed, List<int[]> chunks, int[] spiralCentre) {
        List<List<int[]>> orders = orders(chunks, spiralCentre);
        World reference = null;
        for (List<int[]> order : orders) {
            World world = new World(seed, World.GEN_URBAN_ECONOMY);
            for (int[] at : order) {
                world.getOrCreateChunk(at[0], at[1]);
            }
            assertTrue(world.pendingGen.isEmpty(), "a slice wrote outside its chunk");
            if (reference == null) {
                reference = world;
                continue;
            }
            for (int[] at : chunks) {
                Chunk a = reference.getChunk(at[0], at[1]);
                Chunk b = world.getChunk(at[0], at[1]);
                assertArrayEquals(blocks(a), blocks(b), "seed " + seed + " chunk " + at[0] + "," + at[1]);
                assertArrayEquals(a.heightMap, b.heightMap);
                assertEquals(a.moisture, b.moisture);
                for (int lx = 0; lx < Chunk.SX; lx += 5) {
                    for (int lz = 0; lz < Chunk.SZ; lz += 5) {
                        int x = at[0] * Chunk.SX + lx;
                        int z = at[1] * Chunk.SZ + lz;
                        ParcelPlan pa = reference.urban.parcelAt(x, z);
                        ParcelPlan pb = world.urban.parcelAt(x, z);
                        assertEquals(pa == null ? UrbanIds.NONE : pa.id(), pb == null ? UrbanIds.NONE : pb.id());
                        assertEquals(reference.urban.surfaceAt(x, z), world.urban.surfaceAt(x, z));
                    }
                }
            }
        }
    }

    /** Row-major, reverse, column-major, three fixed shuffles and an outward spiral (DESIGN §11). */
    private static List<List<int[]>> orders(List<int[]> chunks, int[] centre) {
        List<List<int[]>> orders = new ArrayList<>();
        orders.add(chunks);
        List<int[]> reverse = new ArrayList<>(chunks);
        Collections.reverse(reverse);
        orders.add(reverse);
        List<int[]> columns = new ArrayList<>(chunks);
        columns.sort(Comparator.<int[]>comparingInt(c -> c[0]).thenComparingInt(c -> c[1]));
        orders.add(columns);
        for (long shuffle : new long[]{11L, 22L, 33L}) {
            List<int[]> shuffled = new ArrayList<>(chunks);
            Collections.shuffle(shuffled, new Random(shuffle));
            orders.add(shuffled);
        }
        // Outward from the spawn chunk, ring by ring, as streaming would.
        List<int[]> spiral = new ArrayList<>(chunks);
        spiral.sort(Comparator.<int[]>comparingInt(c -> Math.max(Math.abs(c[0] - centre[0]),
                        Math.abs(c[1] - centre[1])))
                .thenComparingDouble(c -> Math.atan2(c[1] - centre[1], c[0] - centre[0])));
        orders.add(spiral);
        return orders;
    }

    private static List<int[]> window(int cx0, int cz0, int size) {
        List<int[]> chunks = new ArrayList<>();
        for (int cz = cz0; cz < cz0 + size; cz++) {
            for (int cx = cx0; cx < cx0 + size; cx++) {
                chunks.add(new int[]{cx, cz});
            }
        }
        return chunks;
    }

    // ---- the streets as ground to walk ------------------------------------

    @Test
    void theStarterAreaHasAConnectedWalkableStreetNetwork() {
        for (long seed : SEEDS) {
            World world = new World(seed, World.GEN_URBAN_ECONOMY);
            int[] spawn = world.urban.spawnColumn();
            int sx = spawn[0], sz = spawn[1];
            assertEquals(UrbanSurface.COURTYARD_PATH, world.urban.surfaceAt(sx, sz), "seed " + seed);
            int radius = 7;
            int x0 = (Math.floorDiv(sx, Chunk.SX) - radius) * Chunk.SX;
            int z0 = (Math.floorDiv(sz, Chunk.SZ) - radius) * Chunk.SZ;
            int size = (2 * radius + 1) * Chunk.SX;
            for (int[] at : window(Math.floorDiv(x0, Chunk.SX), Math.floorDiv(z0, Chunk.SZ), 2 * radius + 1)) {
                world.getOrCreateChunk(at[0], at[1]);
            }
            boolean[] reached = walk(world, sx, sz, x0, z0, size);
            int streets = 0, parcels = 0;
            boolean east = false, west = false, north = false, south = false;
            for (int lz = 0; lz < size; lz++) {
                for (int lx = 0; lx < size; lx++) {
                    int x = x0 + lx, z = z0 + lz;
                    UrbanSurface surface = world.urban.surfaceAt(x, z);
                    parcels += surface.parcel ? 1 : 0;
                    if (surface.publicWalkable && !walkable(world, x, z)) {
                        // Only a wreck in the lane or a station's stair opening takes public ground.
                        assertTrue(world.urban.wreckAt(x, STREET + 1, z) != null || world.urban.stationAt(x, z) != null,
                                "public ground is walkable at " + x + "," + z + " (seed " + seed + ")");
                        continue;
                    }
                    if (!surface.street) { continue; }
                    streets++;
                    assertTrue(reached[lz * size + lx], "street cell " + x + "," + z
                            + " is cut off from the spawn (seed " + seed + ")");
                    east |= x - sx >= 96;
                    west |= sx - x >= 96;
                    south |= z - sz >= 96;
                    north |= sz - z >= 96;
                }
            }
            assertTrue(streets > 10_000 && parcels > 10_000, "a city, not a placeholder");
            assertTrue(east && west && north && south, "the network reaches 96 blocks every way");
        }
    }

    /** Breadth-first over generated, walkable, public ground; parcels are never crossed. */
    private static boolean[] walk(World world, int sx, int sz, int x0, int z0, int size) {
        boolean[] seen = new boolean[size * size];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        seen[(sz - z0) * size + (sx - x0)] = true;
        queue.add(new int[]{sx, sz});
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] at = queue.poll();
            for (int[] step : steps) {
                int x = at[0] + step[0], z = at[1] + step[1];
                int lx = x - x0, lz = z - z0;
                if (lx < 0 || lz < 0 || lx >= size || lz >= size || seen[lz * size + lx]) { continue; }
                if (world.urban.surfaceAt(x, z).publicWalkable && walkable(world, x, z)) {
                    seen[lz * size + lx] = true;
                    queue.add(new int[]{x, z});
                }
            }
        }
        return seen;
    }

    /** Solid ground at the datum and two clear cells for the 1.8-block player above it. */
    private static boolean walkable(World world, int x, int z) {
        return world.isColumnLoaded(x, z) && world.getBlock(x, STREET, z).solid
                && !world.getBlock(x, STREET + 1, z).solid && !world.getBlock(x, STREET + 2, z).solid;
    }

    // ---- no wilderness, and the queries -----------------------------------

    @Test
    void theCityAddsNoWildernessFeatures() {
        // Blocks no layer of the city stamps: the wilderness's ores, relics, cave growth and weathered or
        // camp ground. Water is not among them: the flooded district and its tunnels hold it.
        Set<BlockType> wild = EnumSet.of(BlockType.COAL_ORE, BlockType.COPPER_ORE, BlockType.IRON_ORE,
                BlockType.SALTPETER_ORE, BlockType.SULFUR_ORE, BlockType.RUIN_CORE, BlockType.BASALT,
                BlockType.DIRT, BlockType.SNOW, BlockType.ICE, BlockType.ASH, BlockType.BONE_PILE,
                BlockType.RUIN_STONE, BlockType.CRATE, BlockType.GLOW_FUNGUS, BlockType.SCRAP_BLOCK,
                BlockType.POD_HULL, BlockType.BERRY_BUSH, BlockType.HERB_PLANT);
        for (long seed : new long[]{SEEDS[0], SEEDS[3]}) {
            World world = new World(seed, World.GEN_URBAN_ECONOMY);
            for (int[] at : window(-6, -6, 13)) {
                world.getOrCreateChunk(at[0], at[1]);
            }
            assertTrue(world.pois.isEmpty(), "no surface or underground POI");
            assertTrue(world.pendingGen.isEmpty());
            assertTrue(world.crateContents.isEmpty(), "no generated loot crate");
            for (int rx = -2; rx <= 2; rx++) {
                for (int rz = -2; rz <= 2; rz++) {
                    assertNull(world.settlementForRegion(rx, rz), "no wilderness settlement");
                }
            }
            Set<Long> trunks = new HashSet<>();
            for (int rx = -1; rx <= 0; rx++) {
                for (int rz = -1; rz <= 0; rz++) {
                    for (DistrictPlan.Tree tree : world.urban.regionPlan(rx, rz).trees()) {
                        trunks.add(World.key(tree.x(), tree.z()));
                    }
                }
            }
            for (Chunk chunk : world.loadedChunks()) {
                for (int lx = 0; lx < Chunk.SX; lx++) {
                    for (int lz = 0; lz < Chunk.SZ; lz++) {
                        int x = chunk.cx * Chunk.SX + lx;
                        int z = chunk.cz * Chunk.SZ + lz;
                        boolean parcel = world.urban.parcelAt(x, z) != null;
                        for (int y = 0; y < Chunk.SY; y++) {
                            BlockType block = chunk.get(lx, y, lz);
                            assertFalse(wild.contains(block), block + " at " + x + "," + y + "," + z);
                            if (y < STREET && !parcel && block != UrbanSurfaceMaterials.FILL) {
                                assertTrue(underground(world, x, y, z, block),
                                        "no cave or ore in the fill: " + block + " at " + x + "," + y + "," + z);
                            }
                            if (block == UrbanSurfaceMaterials.TRUNK) {
                                assertTrue(trunks.contains(World.key(x, z)), "unplanned trunk at " + x + "," + z);
                            }
                        }
                    }
                }
            }
        }
    }

    /** The two layers that open the fill outside a parcel: the transit network and the service passages. */
    private static boolean underground(World world, int x, int y, int z, BlockType block) {
        if (TransitNetwork.blockAt(world.urban::segment, x, y, z) == block) { return true; }
        RouteCatalogue routes = world.urban.routes(Math.floorDiv(x, 256), Math.floorDiv(z, 256));
        return y >= RouteCatalogue.SERVICE_Y - 1 && routes.corridors().stream().anyMatch(c ->
                x >= c.x0() - 1 && x <= c.x1() + 1 && z >= c.z0() - 1 && z <= c.z1() + 1);
    }

    @Test
    void groundAndRoofQueriesComeFromThePlanNotTheColumnTop() {
        World world = new World(SEEDS[0], World.GEN_URBAN_ECONOMY);
        DistrictPlan origin = world.urban.regionPlan(0, 0);
        DistrictPlan.Tree tree = origin.trees().getFirst();
        int loaded = world.loadedCount();
        assertFalse(world.isColumnLoaded(tree.x(), tree.z()));
        // Every plan query, including far regions it must plan first, leaves the world alone.
        assertEquals(STREET, world.urban.groundY(tree.x(), tree.z()));
        assertEquals(UrbanSurface.TREE_BED, world.urban.surfaceAt(tree.x(), tree.z()));
        assertNull(world.urban.parcelAt(tree.x(), tree.z()));
        assertEquals(STREET, world.urban.plannedRoofY(tree.x(), tree.z()));
        assertNotNull(world.urban.districtAt(9_000, -9_000));
        assertNotNull(world.urban.surfaceAt(-70_000, 33_000));
        world.urban.spawnColumn();
        assertFalse(world.isColumnLoaded(tree.x(), tree.z()));
        assertFalse(world.isColumnLoaded(9_000, -9_000));
        assertEquals(loaded, world.loadedCount(), "plan queries never generate a chunk");
        assertTrue(world.surfaceHeight(tree.x(), tree.z()) > STREET + 3,
                "the column top is the crown of a tree");
        assertTrue(world.isColumnLoaded(tree.x(), tree.z()));
        assertEquals(STREET, world.urban.groundY(tree.x(), tree.z()), "the ground is still the street");

        ParcelPlan parcel = origin.parcels().getFirst();
        int px = parcel.x0() + 2;
        int pz = parcel.z0() + 2;
        assertEquals(UrbanDatum.slabY(parcel.maxStoreys()), world.urban.plannedRoofY(px, pz));
        assertTrue(world.urban.plannedRoofY(px, pz) > STREET);
        // The parcel's building stands: its column top is a roof, and the ground is still the street.
        assertTrue(world.surfaceHeight(px, pz) > STREET, "the column top over a parcel is its building");
        assertEquals(STREET, world.urban.groundY(px, pz));
        int[] spawn = world.urban.spawnColumn();
        assertEquals(STREET, world.urban.plannedRoofY(spawn[0], spawn[1]), "open ground has no envelope");
        assertNull(world.urban.parcelAt(spawn[0], spawn[1]));
        assertEquals(0, UrbanDatum.floorContaining(STREET + 1));
        assertEquals(-1, UrbanDatum.floorContaining(UrbanDatum.slabY(-1)));
        assertEquals(parcel.maxStoreys(), UrbanDatum.floorContaining(parcel.plannedRoofY()));
        assertTrue(world.urban.cachedRegionPlans() >= 1);
    }

    @Test
    void beyondTheRangeIdsCanNameTheCityIsTheFlatDatum() {
        World world = new World(SEEDS[0], World.GEN_URBAN_ECONOMY);
        int rx = UrbanIds.MAX_REGION + 1;
        assertFalse(CityPlanner.isPlannable(rx, 0));
        Chunk chunk = world.getOrCreateChunk(rx * 16, 3);
        for (int lx = 0; lx < Chunk.SX; lx++) {
            for (int lz = 0; lz < Chunk.SZ; lz++) {
                assertEquals(BlockType.STONE_BRICK, chunk.get(lx, STREET, lz));
                assertEquals(BlockType.AIR, chunk.get(lx, STREET + 1, lz));
            }
        }
        assertEquals(UrbanSurface.DATUM, world.urban.surfaceAt(rx * 256, 50));
        assertNull(world.urban.districtAt(rx * 256, 50));
    }

    private static byte[] blocks(Chunk chunk) {
        byte[] out = new byte[Chunk.SX * Chunk.SY * Chunk.SZ];
        int i = 0;
        for (int y = 0; y < Chunk.SY; y++) {
            for (int z = 0; z < Chunk.SZ; z++) {
                for (int x = 0; x < Chunk.SX; x++) {
                    out[i++] = chunk.get(x, y, z).id();
                }
            }
        }
        return out;
    }
}
