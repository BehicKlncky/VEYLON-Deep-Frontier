package com.veylon.world.urban;

import com.veylon.world.LookAhead;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.List;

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
}
