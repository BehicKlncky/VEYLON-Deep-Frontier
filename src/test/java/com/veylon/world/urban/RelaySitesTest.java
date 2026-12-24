package com.veylon.world.urban;

import com.veylon.combat.ExplosionSystem;
import com.veylon.item.CreativePalette;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.Chunk;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The city's relay mast (urban milestone 20): one per world, on the roof of an unheld building
 * of the civic precinct nearest the spawn, stamped in any chunk order without taking a step of any
 * walking route away, and impossible to break, blast or conjure.
 */
class RelaySitesTest {
    /** The urban design seeds (DESIGN §11). */
    private static final long[] SEEDS = {20_260_731L, -4_242L, 7L, 0L, 987_654_321L, -9_000_000_000_000_000_000L};

    @Test
    void everyDesignSeedHasOneRelayOnAnUnheldPrecinctRoof() {
        for (long seed : SEEDS) {
            World world = new World(seed, WorldKind.CITY);
            RelaySites.Site r = world.urban.relay();
            String context = "seed " + seed + ": " + r;
            assertNotNull(r, "seed " + seed + " has a relay");
            assertEquals(UrbanDistrict.CIVIC, DistrictMap.districtOf(seed, r.rx(), r.rz()), context);
            assertTrue(DistrictMap.ring(r.rx(), r.rz()) <= DistrictMap.ALL_DISTRICTS_RING, context);
            assertEquals(nearestCivic(seed), List.of(r.rx(), r.rz()), "the nearest civic region " + context);
            BuildingPlan b = world.urban.buildingById(r.building());
            assertNotNull(b, context);
            assertTrue(RelaySites.FAMILIES.contains(b.family()), context);
            assertNotEquals(BuildingPlan.Variant.OCCUPIED, b.variant(), "nobody holds the building " + context);
            assertNull(SurvivorSites.owner(world.urban, b.id()), "no site or compound holds it " + context);
            assertEquals(UrbanIds.regionX(b.id()), r.rx(), context);
            assertEquals(b.roofY() + 1, r.relay().y(), "the cabinet stands on the roof " + context);
            assertTrue(b.parcel().contains(r.relay().x(), r.relay().z()), context);
            assertFalse(b.parcel().onOutline(r.relay().x(), r.relay().z()), context);
            // Open roof round it in the plan: the cabinet takes no step away from any walk.
            PlanVolume v = b.voxels();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int x = r.relay().x() + dx, z = r.relay().z() + dz;
                    assertEquals(BlockType.CONCRETE, v.getBlock(x, b.roofY(), z), "roof slab " + context);
                    assertEquals(BlockType.AIR, v.getBlock(x, b.roofY() + 1, z), "open roof " + context);
                    assertEquals(BlockType.AIR, v.getBlock(x, b.roofY() + 2, z), "headroom " + context);
                }
            }
            assertEquals(1, Math.abs(r.stand().x() - r.relay().x()) + Math.abs(r.stand().z() - r.relay().z()),
                    "the worker stands beside it " + context);
            assertEquals(RelaySites.MAST, r.mast().size());
            for (int h = 0; h < RelaySites.MAST; h++) { assertEquals(r.relay().offset(0, h + 1, 0), r.mast().get(h)); }
            // Pure: a fresh world, after plan caches churned elsewhere, plans the same relay.
            World again = new World(seed, WorldKind.CITY);
            for (int rz = -4; rz <= 4; rz++) {
                for (int rx = -4; rx <= 4; rx++) { again.urban.regionPlan(rx, rz); }
            }
            assertEquals(r, again.urban.relay(), "the relay is a pure function of the seed " + context);
            System.out.println("[relay] seed=" + seed + " region=" + r.rx() + "," + r.rz() + " building="
                    + UrbanIds.format(b.id()) + " " + b.family() + " " + b.variant() + " storeys=" + b.storeys()
                    + " cabinet=" + r.relay() + " stand=" + r.stand());
        }
    }

    /**
     * The relay ranks its buildings before it plans them. Over forty seeds, and every civic region
     * out to the sixth ring of three, that must choose what planning them all and ranking the plans
     * chose, a region without a fitting roof included.
     */
    @Test
    void rankingBeforePlanningChoosesTheSameRoofAndPlansAFewBuildings() {
        long plannedFirst = 0, plannedAll = 0, mostFirst = 0;
        int regions = 0;
        for (long seed = 100; seed < 140; seed++) {
            UrbanWorldState city = new World(seed, WorldKind.CITY).urban;
            RelaySites.Site r = city.relay();
            long few = city.planned().buildings();
            ByPlans all = ByPlans.of(seed, new World(seed, WorldKind.CITY).urban);
            assertEquals(all.site, r, "seed " + seed);
            plannedFirst += few;
            plannedAll += all.planned;
            mostFirst = Math.max(mostFirst, few);
        }
        for (long seed : new long[]{SEEDS[0], SEEDS[1], SEEDS[2]}) {
            UrbanWorldState city = new World(seed, WorldKind.CITY).urban;
            for (int rz = -6; rz <= 6; rz++) {
                for (int rx = -6; rx <= 6; rx++) {
                    if (DistrictMap.districtOf(seed, rx, rz) != UrbanDistrict.CIVIC) { continue; }
                    regions++;
                    assertEquals(planningAll(seed, city, rx, rz), RelaySites.inRegion(seed, city, rx, rz),
                            "seed " + seed + " region " + rx + "," + rz);
                }
            }
        }
        System.out.println("[relay] buildings planned over 40 seeds: ranked first " + plannedFirst + " (at most "
                + mostFirst + "), all " + plannedAll + "; civic regions compared: " + regions);
        assertTrue(plannedAll > 40 * 20, "the old rule planned a whole precinct: " + plannedAll);
        assertTrue(plannedFirst <= 40 * 3, "the new one stops at the first that fits: " + plannedFirst);
    }

    /** The relay as it was planned before, and the buildings that took. */
    private record ByPlans(RelaySites.Site site, long planned) {
        static ByPlans of(long seed, UrbanWorldState city) {
            for (int[] region : RelaySites.civicRegions(seed)) {
                RelaySites.Site site = planningAll(seed, city, region[0], region[1]);
                if (site != null) { return new ByPlans(site, city.planned().buildings()); }
            }
            return new ByPlans(null, city.planned().buildings());
        }
    }

    /** The rule as it was: every unclaimed building of a wanted family planned, then ranked by its plan. */
    private static RelaySites.Site planningAll(long seed, UrbanWorldState city, int rx, int rz) {
        DistrictPlan district = city.regionPlan(rx, rz);
        CompoundClaims claims = city.routes(rx, rz).claims();
        List<BuildingPlan> fitting = new ArrayList<>();
        for (ParcelPlan parcel : district.parcels()) {
            if (claims.claims(parcel.index())
                    || !RelaySites.FAMILIES.contains(DistrictCatalogue.family(seed, district, parcel))) { continue; }
            BuildingPlan b = city.buildingAt(parcel.x0(), parcel.z0());
            if (RelaySites.FAMILIES.contains(b.family()) && b.variant() != BuildingPlan.Variant.OCCUPIED
                    && b.storeys() >= 1 && RelaySites.roofDoor(b) != null) { fitting.add(b); }
        }
        fitting.sort(java.util.Comparator
                .comparingInt((BuildingPlan b) -> RelaySites.FAMILIES.indexOf(b.family()) * 100 - b.storeys())
                .thenComparing(b -> UrbanHash.mix(seed, UrbanDomains.RELAY, UrbanSalts.RELAY_SITE, b.id(), 0, 0),
                        Long::compareUnsigned));
        for (BuildingPlan b : fitting) {
            RelaySites.Site site = RelaySites.siteOn(b, rx, rz);
            if (site != null) { return site; }
        }
        return null;
    }

    @Test
    void forgottenPlansComeBackTheSameAndAreCountedAgain() {
        UrbanWorldState city = new World(SEEDS[0], WorldKind.CITY).urban;
        assertEquals(PlanCounts.NONE, city.planned(), "a new state has planned nothing");
        RelaySites.Site relay = city.relay();
        PlanCounts first = city.planned();
        assertEquals(1, first.relays());
        assertTrue(first.regions() > 0 && first.routes() > 0 && first.buildings() > 0, first.toString());
        assertSame(relay, city.relay());
        assertEquals(first, city.planned(), "asking again plans nothing");

        city.forgetPlans();
        assertEquals(0, city.cachedRegionPlans() + city.cachedBuildingPlans() + city.cachedRoutePlans()
                + city.cachedSitePlans() + city.cachedEcologyPlans() + city.cachedVehiclePlans() + city.cachedThreatBudgets());
        assertEquals(first, city.planned(), "forgetting is no planning");
        assertEquals(relay, city.relay(), "the relay is planned again where it stood");
        assertEquals(first, city.planned().since(first), "by the same plans");
        assertEquals(city.planned(), first.plus(first));
    }

    /** No plan cache is left out, so a count of nothing means that nothing was planned. */
    @Test
    void everyKindOfPlanIsCounted() {
        World world = new World(SEEDS[0], WorldKind.CITY);
        world.getOrCreateChunk(20, 20); // region 1,1
        EncounterAnchors.forParcel(world, world.urban.regionPlan(1, 1).parcels().getFirst()); // its threat budget
        world.urban.relay();
        PlanCounts p = world.urban.planned();
        for (long count : new long[]{p.regions(), p.routes(), p.buildings(), p.sites(), p.segments(), p.budgets(),
                p.ecologies(), p.vehicles(), p.relays()}) {
            assertTrue(count > 0, p.toString());
        }
    }

    @Test
    void theMastIsStampedInAnyChunkOrderAndItsRoofStaysWalkable() {
        for (long seed : new long[]{SEEDS[0], SEEDS[1], SEEDS[2]}) {
            World forward = new World(seed, WorldKind.CITY);
            World backward = new World(seed, WorldKind.CITY);
            RelaySites.Site r = forward.urban.relay();
            BuildingPlan b = forward.urban.buildingById(r.building());
            List<int[]> chunks = chunksUnder(b);
            for (int[] c : chunks) { forward.getOrCreateChunk(c[0], c[1]); }
            for (int i = chunks.size() - 1; i >= 0; i--) { backward.getOrCreateChunk(chunks.get(i)[0], chunks.get(i)[1]); }
            String context = "seed " + seed + ": " + r;
            assertEquals(BlockType.RELAY, forward.getBlock(r.relay().x(), r.relay().y(), r.relay().z()), context);
            for (Vec3i m : r.mast()) { assertEquals(BlockType.RAILING, forward.getBlock(m.x(), m.y(), m.z()), context); }
            assertEquals(BlockType.AIR, forward.getBlock(r.stand().x(), r.stand().y(), r.stand().z()), context);
            PlanVolume v = b.voxels();
            for (int y = v.minY; y <= v.maxY; y++) {
                for (int z = v.z0; z < v.z0 + v.depth; z++) {
                    for (int x = v.x0; x < v.x0 + v.width; x++) {
                        assertEquals(forward.getBlock(x, y, z), backward.getBlock(x, y, z), "chunk order " + context);
                        if (!r.holds(x, y, z) && b.parcel().contains(x, z)) {
                            assertEquals(v.getBlock(x, y, z), forward.getBlock(x, y, z), "only the mast differs " + context);
                        }
                    }
                }
            }
            var report = AccessibilityValidator.inspectGenerated(b, forward.urban.regionPlan(r.rx(), r.rz()), forward);
            assertTrue(report.ok(), () -> context + " " + report.summary());
            assertTrue(forward.changedBlocks.isEmpty(), "the mast is generated, never an edit");
        }
    }

    @Test
    void theCabinetCannotBeBrokenBlastedBurntOrTakenFromThePalette() {
        assertTrue(BlockType.RELAY.hardness < 0, "unbreakable by hand or tool, in every mode");
        assertTrue(ExplosionSystem.blastResistance(BlockType.RELAY) >= 1000f);
        assertFalse(BlockType.RELAY.flammable);
        assertNull(BlockType.RELAY.drop);
        assertNotNull(CreativePalette.exclusionReason(BlockType.RELAY));
    }

    private static List<Integer> nearestCivic(long seed) {
        int[] first = RelaySites.civicRegions(seed).getFirst();
        return List.of(first[0], first[1]);
    }

    private static List<int[]> chunksUnder(BuildingPlan b) {
        List<int[]> out = new ArrayList<>();
        PlanVolume v = b.voxels();
        for (int cz = Math.floorDiv(v.z0, Chunk.SZ); cz <= Math.floorDiv(v.z0 + v.depth - 1, Chunk.SZ); cz++) {
            for (int cx = Math.floorDiv(v.x0, Chunk.SX); cx <= Math.floorDiv(v.x0 + v.width - 1, Chunk.SX); cx++) {
                out.add(new int[]{cx, cz});
            }
        }
        return out;
    }
}
