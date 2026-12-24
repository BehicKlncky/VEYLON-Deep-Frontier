package com.veylon.world;

import com.veylon.world.urban.UrbanDatum;
import com.veylon.world.urban.UrbanRevision;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The city (generator 20) is reached by exact dispatch and inherits nothing from the wilderness
 * (generator 3), which keeps its own gates (decision D-02). 0.9.2 retired every other generator,
 * 1, 2 and the urban development layouts 4–19, and a world or a save naming one is refused.
 */
class UrbanGeneratorDispatchTest {

    @Test
    void generatorGatesNameTheirVersionsExplicitly() {
        assertEquals(World.GEN_URBAN_ECONOMY, World.DEFAULT_NEW_WORLD_GENERATOR,
                "ordinary new worlds are the abandoned city since the urban rollout (package 26)");
        assertEquals(World.GEN_CAVE_IDENTITIES, World.WILDERNESS_NEW_WORLD_GENERATOR,
                "the wilderness on offer is the world every release from 0.3.0 to 0.8.1 created");
        assertEquals(20, World.GEN_URBAN_ECONOMY, "the city keeps its stored id");
        assertEquals(3, World.GEN_CAVE_IDENTITIES, "the wilderness keeps its stored id");
        assertEquals(World.GEN_URBAN_ECONOMY, World.MAX_SUPPORTED_GENERATOR);
        for (int version = -1; version <= World.MAX_SUPPORTED_GENERATOR + 2; version++) {
            boolean city = version == World.GEN_URBAN_ECONOMY;
            assertEquals(city || version == World.GEN_CAVE_IDENTITIES, World.isSupportedGenerator(version),
                    "supported " + version);
            assertEquals(city, World.isUrbanGenerator(version), "urban " + version);
        }
    }

    @Test
    void onlyTheCityCarriesUrbanState() {
        World wilderness = new World(1L, World.GEN_CAVE_IDENTITIES);
        assertFalse(wilderness.isUrban());
        assertNull(wilderness.urban);
        World city = new World(1L, World.GEN_URBAN_ECONOMY);
        assertTrue(city.isUrban());
        assertNotNull(city.urban);
        assertEquals(UrbanRevision.LAYOUT_ECONOMY, city.urban.layoutRevision());
        assertFalse(city.urban.contentRevisionResolved(),
                "a bare World does not know which content revision a caller will restore");
    }

    @Test
    void aWorldRefusesAGeneratorThisBuildCannotBuild() {
        // 1 and 2, the terrain before 0.3.0 and its development successor, and 4-19, the urban
        // development layouts before the city, were retired in 0.9.2.
        List<Integer> refused = new ArrayList<>(List.of(0, 1, 2, -3, World.MAX_SUPPORTED_GENERATOR + 1, 99));
        for (int version = 4; version <= 19; version++) {
            refused.add(version);
        }
        for (int version : refused) {
            assertThrows(IllegalArgumentException.class, () -> new World(1L, version), "generator " + version);
        }
    }

    @Test
    void noWildernessFeatureReachesTheCity() {
        // A naive city would have inherited caves, ores, POIs, cave mouths, settlements,
        // fumaroles and trees through the wilderness's gates.
        World world = new World(20_260_731L, World.GEN_URBAN_ECONOMY);
        for (int cx = -6; cx <= 6; cx++) {
            for (int cz = -6; cz <= 6; cz++) {
                world.getOrCreateChunk(cx, cz);
            }
        }
        assertTrue(world.pois.isEmpty(), "no surface or underground POI");
        assertTrue(world.pendingGen.isEmpty(), "no decoration spilled across a chunk border");
        assertTrue(world.crateContents.isEmpty(), "no generated loot crate");
        for (int rx = -3; rx <= 3; rx++) {
            for (int rz = -3; rz <= 3; rz++) {
                assertNull(world.settlementForRegion(rx, rz), "wilderness settlement planned");
            }
        }
        assertTrue(world.settlements.isEmpty());
        for (int x = -90; x <= 90; x += 9) {
            for (int z = -90; z <= 90; z += 9) {
                assertFalse(world.isBasaltFumarole(x, UrbanDatum.STREET_Y + 1, z));
            }
        }
    }

    @Test
    void cityChunksDoNotDependOnGenerationOrder() {
        List<int[]> chunks = new ArrayList<>();
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -2; cz <= 2; cz++) {
                chunks.add(new int[]{cx, cz});
            }
        }
        World forward = new World(-4_242L, World.GEN_URBAN_ECONOMY);
        World reverse = new World(-4_242L, World.GEN_URBAN_ECONOMY);
        for (int[] chunk : chunks) {
            forward.getOrCreateChunk(chunk[0], chunk[1]);
        }
        for (int i = chunks.size() - 1; i >= 0; i--) {
            reverse.getOrCreateChunk(chunks.get(i)[0], chunks.get(i)[1]);
        }
        for (int[] chunk : chunks) {
            assertArrayEquals(blocks(forward.getChunk(chunk[0], chunk[1])),
                    blocks(reverse.getChunk(chunk[0], chunk[1])));
            assertEquals(forward.getChunk(chunk[0], chunk[1]).moisture,
                    reverse.getChunk(chunk[0], chunk[1]).moisture);
        }
    }

    private static byte[] blocks(Chunk chunk) {
        byte[] out = new byte[Chunk.SX * Chunk.SY * Chunk.SZ];
        int i = 0;
        for (int y = 0; y < Chunk.SY; y++) {
            for (int z = 0; z < Chunk.SZ; z++) {
                for (int x = 0; x < Chunk.SX; x++) {
                    out[i++] = (byte) chunk.get(x, y, z).ordinal();
                }
            }
        }
        return out;
    }
}
