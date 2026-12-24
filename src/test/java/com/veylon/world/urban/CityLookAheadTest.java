package com.veylon.world.urban;

import com.veylon.world.LookAhead;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the city's look-ahead takes for done (0.9.2 milestone 06). */
class CityLookAheadTest {
    /** A chunk asks a region for its compounds only; meshing and the slow tick ask for the camp and the refuge too. */
    @Test
    void aRegionsSitesAreDoneOnceEveryOneOfThemIsPlanned() {
        World world = new World(20260731L, WorldKind.CITY);
        UrbanWorldState city = world.urban;
        for (int rx = -1; rx <= 0; rx++) {
            long key = UrbanIds.district(rx, 0);
            city.sites(rx, 0).compounds();
            assertFalse(city.holds(CityLookAhead.Unit.SITES, key), "the camp and the refuge are still to plan");
        }
        LookAhead queue = new LookAhead(System::nanoTime);
        queue.begin(List.of(new CityLookAhead(world)));
        // Over the seam between the two regions, long enough for every unit to run alone.
        for (int frame = 0; frame < 2_000; frame++) { queue.frame(0, 128, 7); }
        assertEquals(0, queue.queued());
        for (int rx = -1; rx <= 0; rx++) {
            assertTrue(city.holds(CityLookAhead.Unit.SITES, UrbanIds.district(rx, 0)));
            assertTrue(city.sites(rx, 0).allPlanned());
        }
    }

    /** The buildings of the sites are units of their own, so none is planned in the frame of a site plan. */
    @Test
    void aRegionsSitesArePlannedFromBuildingsThatAreThere() {
        World world = new World(20260731L, WorldKind.CITY);
        UrbanWorldState city = world.urban;
        long[] now = {0};
        LookAhead oneUnitAFrame = new LookAhead(() -> now[0] += LookAhead.FRAME_NANOS);
        oneUnitAFrame.begin(List.of(new CityLookAhead(world)));
        Set<Long> whole = new HashSet<>();
        int camps = 0;
        for (int frame = 0; frame < 6_000; frame++) {
            int x = frame / 4;
            long before = city.planned().buildings();
            oneUnitAFrame.frame(x, 128, 7);
            for (int rx = 0; rx <= StreetNetwork.regionOf(x) + 1; rx++) {
                long key = UrbanIds.district(rx, 0);
                if (whole.contains(key) || !city.holds(CityLookAhead.Unit.SITES, key)) { continue; }
                whole.add(key);
                if (city.sites(rx, 0).camp() != null) { camps++; }
                assertEquals(before, city.planned().buildings(), "region " + rx + " planned a building with its sites");
            }
        }
        assertTrue(whole.size() >= 5 && camps >= 3, whole.size() + " regions, " + camps + " camps");
    }
}
