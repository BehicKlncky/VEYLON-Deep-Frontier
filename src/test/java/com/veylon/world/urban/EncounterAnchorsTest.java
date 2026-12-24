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
