package com.veylon.world;

import com.veylon.world.urban.CityPlanner;
import com.veylon.world.urban.DistrictPlan;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.UrbanDatum;
import com.veylon.world.urban.UrbanIds;
import com.veylon.world.urban.UrbanSurface;
import com.veylon.world.urban.UrbanSurfaceMaterials;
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
 * The city as chunks, through {@code World.getOrCreateChunk}: generation order changes nothing, no
 * wilderness feature reaches it, plan queries never generate a chunk and answer the ground rather
 * than the column top, and beyond the regions ids can name the city is the flat datum (DESIGN §11
 * determinism criteria).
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

    // ---- no wilderness, and the queries -----------------------------------

    @Test
    void theCityAddsNoWildernessFeatures() {
        // Ores, resonant cores and basalt are the wilderness's own: no layer of the city stamps one.
        Set<BlockType> wild = EnumSet.of(BlockType.COAL_ORE, BlockType.COPPER_ORE, BlockType.IRON_ORE,
                BlockType.SALTPETER_ORE, BlockType.SULFUR_ORE, BlockType.RUIN_CORE, BlockType.BASALT);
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
                        for (int y = 0; y < Chunk.SY; y++) {
                            BlockType block = chunk.get(lx, y, lz);
                            assertFalse(wild.contains(block), block + " at " + x + "," + y + "," + z);
                            if (block == UrbanSurfaceMaterials.TRUNK) {
                                assertTrue(trunks.contains(World.key(x, z)), "unplanned trunk at " + x + "," + z);
                            }
                        }
                    }
                }
            }
        }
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
