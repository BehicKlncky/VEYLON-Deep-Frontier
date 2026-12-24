package com.veylon.world.urban;

import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShapedStairGenerationTest {

    @Test
    void aBuildingAcrossChunkBoundariesHasTheSameDirectedTreadsInEitherLoadOrder() {
        World forward = new World(20260731, WorldKind.CITY);
        World reverse = new World(20260731, WorldKind.CITY);
        ParcelPlan parcel = forward.urban.regionPlan(0, 0).refuge();
        int x0 = Math.floorDiv(parcel.x0(), 16), x1 = Math.floorDiv(parcel.x1(), 16);
        int z0 = Math.floorDiv(parcel.z0(), 16), z1 = Math.floorDiv(parcel.z1(), 16);
        assertTrue(x0 != x1 || z0 != z1);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) { forward.getOrCreateChunk(x, z); }
        }
        for (int x = x1; x >= x0; x--) {
            for (int z = z1; z >= z0; z--) { reverse.getOrCreateChunk(x, z); }
        }
        for (int x = parcel.x0(); x <= parcel.x1(); x++) {
            for (int z = parcel.z0(); z <= parcel.z1(); z++) {
                for (int y = 0; y < 96; y++) {
                    assertSame(forward.getBlock(x, y, z), reverse.getBlock(x, y, z));
                }
            }
        }
        assertEquals(BuildingPlanDiagnostics.fingerprint(forward.urban.buildingAt(parcel.x0(), parcel.z0())),
                BuildingPlanDiagnostics.fingerprint(reverse.urban.buildingAt(parcel.x0(), parcel.z0())));
    }
}
