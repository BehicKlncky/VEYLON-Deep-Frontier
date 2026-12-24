package com.veylon.world.urban;

import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The encounter plan's shortcuts (0.9.2 milestone 06) against the rules they stand for, written out
 * here as they were: whatever is read from another plan or left unplanned must not move an anchor.
 */
class EncounterAnchorsTest {
    private static final long[] SEEDS = {20_260_731L, -4_242L, 7L};
    private static final int RANGE = 6;

    @Test
    void theThreatBudgetChoosesTheParcelsTheDistrictCatalogueWould() {
        Set<UrbanDistrict> seen = EnumSet.noneOf(UrbanDistrict.class);
        for (long seed : SEEDS) {
            UrbanWorldState city = new World(seed, WorldKind.CITY).urban;
            for (int rz = -RANGE; rz <= RANGE; rz++) {
                for (int rx = -RANGE; rx <= RANGE; rx++) {
                    DistrictPlan plan = city.regionPlan(rx, rz);
                    RouteCatalogue routes = city.routes(rx, rz);
                    seen.add(plan.district);
                    assertEquals(byDistrictCatalogue(seed, plan, routes.claims()), EncounterAnchors.budget(seed, plan, routes),
                            "seed " + seed + " region " + rx + "," + rz + " " + plan.district);
                }
            }
        }
        assertEquals(EnumSet.allOf(UrbanDistrict.class), seen);
    }

    @Test
    void aStationsSlotsLieOnTheGroundTheScanMeasuresTo() {
        int stations = 0;
        for (long seed : SEEDS) {
            World world = new World(seed, WorldKind.CITY);
            for (int rz = -RANGE; rz <= RANGE; rz++) {
                for (int rx = -RANGE; rx <= RANGE; rx++) {
                    ParcelPlan.Rect ground = EncounterAnchors.stationGround(rx, rz);
                    assertEquals(256 * TransitNetwork.BAND, (ground.x1() - ground.x0() + 1) * (ground.z1() - ground.z0() + 1));
                    // The segment a region owns, as it was found before.
                    int ns = TransitNetwork.candidate(rx) ? rx : rx + 1, ew = TransitNetwork.candidate(rz) ? rz : rz + 1;
                    int[] owner = TransitNetwork.region(true, ns, rz, TransitNetwork.ownerPositive(true, rz));
                    TransitNetwork.Segment s = owner[0] == rx && owner[1] == rz ? world.urban.segment(true, ns, rz)
                            : world.urban.segment(false, ew, rx);
                    assertSame(s.present() ? s.station() : null, EncounterAnchors.ownedStation(world, rx, rz));
                    for (EncounterAnchors.Anchor a : EncounterAnchors.forStation(world, rx, rz)) {
                        stations++;
                        assertTrue(ground.contains(a.cell().x(), a.cell().z()), "region " + rx + "," + rz + " " + a + " " + ground);
                    }
                }
            }
        }
        assertTrue(stations > 200, "stations were met: " + stations);
    }

    @Test
    void aSuperblocksLivingSlotsLieInItsBlockAndOnlyItsRoofFlockNeedsABuilding() {
        int flocks = 0, others = 0;
        for (long seed : SEEDS) {
            World world = new World(seed, WorldKind.CITY);
            for (int rz = -RANGE; rz <= RANGE; rz++) {
                for (int rx = -RANGE; rx <= RANGE; rx++) {
                    DistrictPlan plan = world.urban.regionPlan(rx, rz);
                    for (SuperblockPlan block : plan.superblocks()) {
                        PlanCounts before = world.urban.planned();
                        List<EncounterAnchors.Anchor> without = EncounterAnchors.forEcology(world, rx, rz, block.index(), (x, z) -> false);
                        for (EncounterAnchors.Anchor a : without) { assertEquals(a, EncounterAnchors.resolve(world, a.id())); }
                        assertEquals(0, world.urban.planned().since(before).buildings(), "no building for what is on the ground");
                        List<EncounterAnchors.Anchor> all = EncounterAnchors.forEcology(world, rx, rz, block.index());
                        List<EncounterAnchors.Anchor> flock = all.subList(without.size(), all.size());
                        assertEquals(all.subList(0, without.size()), without, "the flock comes last");
                        for (EncounterAnchors.Anchor a : all) {
                            assertTrue(block.bounds().contains(a.cell().x(), a.cell().z()), a + " leaves " + block.bounds());
                        }
                        for (EncounterAnchors.Anchor a : flock) {
                            flocks++;
                            assertEquals(EcologySites.ROOM_ROOF, UrbanIds.roomIndex(a.id()));
                            assertEquals(a, EncounterAnchors.resolve(world, a.id()));
                            // One bird in a wanted column brings the whole flock, as planned.
                            assertEquals(all, EncounterAnchors.forEcology(world, rx, rz, block.index(),
                                    (x, z) -> x == a.cell().x() && z == a.cell().z()));
                        }
                        others += without.size();
                    }
                }
            }
        }
        assertTrue(flocks > 200 && others > 200, "both were met: " + flocks + " and " + others);
    }

    /** The budget as it was chosen before: every parcel's family and variant worked out anew. */
    private static List<Integer> byDistrictCatalogue(long seed, DistrictPlan district, CompoundClaims claims) {
        DistrictRules.Profile rules = DistrictRules.of(district.district);
        int buildings = Math.max(1, UrbanHash.range(rules.threatMin(), rules.threatMax(), seed, UrbanDomains.DISTRICTS,
                UrbanSalts.DISTRICT_THREATS, district.rx, district.rz, 0) / 2);
        List<ParcelPlan> candidates = new ArrayList<>();
        for (ParcelPlan parcel : district.parcels()) {
            if (UrbanStarterSite.isNeighbour(parcel)) {
                if (parcel.use() == ParcelPlan.Use.RESIDENTIAL) { buildings--; }
            } else if (claims.variant(parcel, DistrictCatalogue.expectedVariant(seed, district, parcel))
                    != BuildingPlan.Variant.OCCUPIED) {
                candidates.add(parcel);
            }
        }
        candidates.sort(Comparator.comparing((ParcelPlan p) -> {
            BuildingPlan.Family family = DistrictCatalogue.family(seed, district, p);
            return family != BuildingPlan.Family.CLINIC && family != BuildingPlan.Family.SECURITY;
        }).thenComparing(p -> UrbanHash.mix(seed, UrbanDomains.DISTRICTS, UrbanSalts.DISTRICT_THREATS, p.id(), 1, 0),
                Long::compareUnsigned));
        return candidates.stream().limit(Math.max(0, buildings)).map(ParcelPlan::index).toList();
    }
}
