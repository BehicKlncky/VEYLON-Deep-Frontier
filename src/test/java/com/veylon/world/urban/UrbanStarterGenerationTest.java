package com.veylon.world.urban;

import com.veylon.world.Chunk;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Collections;
import static org.junit.jupiter.api.Assertions.*;

class UrbanStarterGenerationTest {
    @Test
    void theStarterSiteIsKeptWhenItsPlansAreEvictedAndIsWhatTheyWouldMake() {
        for (long seed : new long[]{20260731, -4242, 7}) {
            UrbanWorldState city = new World(seed, WorldKind.CITY).urban;
            UrbanStarterSite site = UrbanStarterSite.of(city);
            // Far enough away for region (0, 0) and its catalogue to leave the caches.
            for (int i = 1; i <= UrbanWorldState.MAX_REGION_PLANS; i++) { city.routes(i, 5); }
            PlanCounts before = city.planned();
            assertSame(site, UrbanStarterSite.of(city));
            assertEquals(before, city.planned(), "asking again plans nothing");
            assertEquals(site, UrbanStarterSite.plan(city), "and it is what is planned anew, seed=" + seed);
            assertEquals(1, city.planned().since(before).regions(), "whose region was gone");
            city.forgetPlans();
            before = city.planned();
            assertSame(site, UrbanStarterSite.of(city), "no plan forgotten takes it along");
            assertEquals(site, UrbanStarterSite.plan(city), "which every plan built anew makes again");
            assertEquals(1, city.planned().since(before).buildings());
        }
    }

    @Test
    void courtyardUtilityAndFurnishedStarterSlicesAreIndependentOfChunkOrder() {
        for (long seed : new long[]{20260731, -4242, 7, 0, 987654321, -9000000000000000000L}) {
            World a = new World(seed, WorldKind.CITY), b = new World(seed, WorldKind.CITY);
            var site = UrbanStarterSite.of(a.urban); var court = a.urban.regionPlan(0, 0).superblock(5).bounds();
            var order = new ArrayList<int[]>();
            for (int cx = Math.floorDiv(court.x0() - 1, 16); cx <= Math.floorDiv(court.x1() + 1, 16); cx++) {
                for (int cz = Math.floorDiv(court.z0() - 1, 16); cz <= Math.floorDiv(court.z1() + 1, 16); cz++) {
                    order.add(new int[]{cx, cz}); a.getOrCreateChunk(cx, cz);
                }
            }
            Collections.reverse(order);
            for (int[] c : order) { b.getOrCreateChunk(c[0], c[1]); }
            for (int[] c : order) {
                Chunk x = a.getChunk(c[0], c[1]), y = b.getChunk(c[0], c[1]);
                for (int ly = 0; ly < 96; ly++) {
                    for (int lz = 0; lz < 16; lz++) {
                        for (int lx = 0; lx < 16; lx++) {
                            assertSame(x.get(lx, ly, lz), y.get(lx, ly, lz));
                        }
                    }
                }
                assertArrayEquals(x.heightMap, y.heightMap);
            }
            assertEquals(com.veylon.world.BlockType.CAMPFIRE, b.getBlock(site.fire().x(), 41, site.fire().z()));
            assertEquals(com.veylon.world.BlockType.RAIN_COLLECTOR, b.getBlock(site.collector().x(), 41, site.collector().z()));
            assertTrue(a.crateContents.isEmpty()); assertTrue(b.crateContents.isEmpty());
            for (var parcel : a.urban.regionPlan(0, 0).parcels()) {
                if (!UrbanStarterSite.isNeighbour(parcel)) { continue; }
                BuildingPlan plan = a.urban.buildingAt(parcel.x0(), parcel.z0());
                assertTrue(AccessibilityValidator.inspectGenerated(plan, a.urban.regionPlan(0, 0), a).ok(),
                        "actual starter geometry seed=" + seed);
            }
        }
    }
}
