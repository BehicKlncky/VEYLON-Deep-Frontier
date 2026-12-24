package com.veylon.world.urban;

import com.veylon.world.Chunk;
import com.veylon.world.World;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The revision numbers the city records, the content revision a world resolves and the datum. */
class UrbanRevisionTest {

    @Test
    void theCityBuildsLayoutSeventeen() {
        assertEquals(17, new UrbanWorldState(1L).layoutRevision(), "urban.meta records it");
    }

    @Test
    void aWorldsContentRevisionIsUnreadableUntilResolvedAndThenFixed() {
        UrbanWorldState state = new UrbanWorldState(1L);
        assertFalse(state.contentRevisionResolved());
        assertThrows(IllegalStateException.class, state::contentRevision,
                "content must not be rolled for a save that may still be refused");

        state.resolveContentRevision();
        assertEquals(UrbanRevision.ECONOMY_CONTENT, state.contentRevision());
        assertThrows(IllegalStateException.class, state::resolveContentRevision,
                "a world resolves its content revision once");
    }

    @Test
    void theCitysOneContentRevisionIsFour() {
        assertEquals(4, UrbanRevision.ECONOMY_CONTENT, "urban.meta and urban.containers record it");
        UrbanWorldState city = new UrbanWorldState(1L);
        city.resolveContentRevision();
        assertEquals(UrbanRevision.ECONOMY_CONTENT, city.contentRevision());
    }

    @Test
    void theDatumMatchesTheRecordedBandsAndFitsTheChunk() {
        assertEquals(32, UrbanDatum.slabY(UrbanDatum.MIN_FLOOR), "B2 slab");
        assertEquals(36, UrbanDatum.slabY(-1), "B1 slab");
        assertEquals(UrbanDatum.STREET_Y, UrbanDatum.slabY(0));
        assertEquals(88, UrbanDatum.slabY(UrbanDatum.MAX_FLOOR), "roof of twelve storeys");
        // Every planned void starts above the band where WaterSystem spreads
        // water sideways (y <= SEA_LEVEL).
        int lowestVoid = UrbanDatum.slabY(UrbanDatum.MIN_FLOOR) + 1;
        assertEquals(33, lowestVoid);
        assertTrue(lowestVoid > World.SEA_LEVEL);
        // Roof structures up to five above the top slab stay below the last two layers.
        assertTrue(UrbanDatum.slabY(UrbanDatum.MAX_FLOOR) + 5 <= Chunk.SY - 3);
        assertThrows(IllegalArgumentException.class,
                () -> UrbanDatum.slabY(UrbanDatum.MIN_FLOOR - 1));
        assertThrows(IllegalArgumentException.class,
                () -> UrbanDatum.slabY(UrbanDatum.MAX_FLOOR + 1));
    }

    @Test
    void everyCellOfTheDatumBelongsToExactlyOneFloor() {
        for (int floor = UrbanDatum.MIN_FLOOR; floor <= UrbanDatum.MAX_FLOOR; floor++) {
            int slab = UrbanDatum.slabY(floor);
            for (int y = slab; y < slab + UrbanDatum.STOREY_PITCH; y++) {
                assertEquals(floor, UrbanDatum.floorContaining(y), "y " + y);
            }
        }
        assertEquals(0, UrbanDatum.floorContaining(UrbanDatum.STREET_Y + 1), "feet on the street");
        assertThrows(IllegalArgumentException.class,
                () -> UrbanDatum.floorContaining(UrbanDatum.slabY(UrbanDatum.MIN_FLOOR) - 1));
        assertThrows(IllegalArgumentException.class,
                () -> UrbanDatum.floorContaining(UrbanDatum.slabY(UrbanDatum.MAX_FLOOR)
                        + UrbanDatum.STOREY_PITCH));
    }
}
