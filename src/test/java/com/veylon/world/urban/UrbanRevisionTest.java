package com.veylon.world.urban;

import com.veylon.world.Chunk;
import com.veylon.world.World;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The revision policy, the per-world revision state and the vertical datum. */
class UrbanRevisionTest {

    @Test
    void theCityBuildsLayoutSeventeenAndNoOtherGeneratorBuildsACity() {
        UrbanWorldState city = new UrbanWorldState(1L, World.GEN_URBAN_ECONOMY);
        assertEquals(UrbanRevision.LAYOUT_ECONOMY, city.layoutRevision());
        assertEquals(UrbanRevision.BUILDING_TEMPLATE_ROUTES, city.buildingTemplateRevision());
        assertEquals(World.GEN_URBAN_ECONOMY, UrbanRevision.DEVELOPMENT_GENERATOR,
                "the development selector builds the city (decision D-35)");
        // 1 and 2 are the retired generators before the wilderness, 4-19 the retired urban
        // development layouts (0.9.2): no city at all.
        for (int version = -1; version <= World.MAX_SUPPORTED_GENERATOR + 1; version++) {
            if (version == World.GEN_URBAN_ECONOMY) {
                continue;
            }
            int notTheCity = version;
            assertThrows(IllegalArgumentException.class, () -> new UrbanWorldState(1L, notTheCity),
                    "generator " + version);
        }
        assertTrue(World.isUrbanGenerator(UrbanRevision.DEVELOPMENT_GENERATOR));
        assertTrue(World.isSupportedGenerator(UrbanRevision.DEVELOPMENT_GENERATOR));
    }

    @Test
    void contentRevisionsOutsideTheSupportedRangeAreRefusedWithAReason() {
        UrbanRevision.requireSupportedContent(UrbanRevision.CURRENT_CONTENT);
        UrbanRevision.requireSupportedContent(UrbanRevision.MIN_SUPPORTED_CONTENT);

        IllegalArgumentException newer = assertThrows(IllegalArgumentException.class,
                () -> UrbanRevision.requireSupportedContent(UrbanRevision.CURRENT_CONTENT + 1));
        assertTrue(newer.getMessage().contains("newer than this build"), newer.getMessage());
        for (int retired : new int[]{UrbanRevision.MIN_SUPPORTED_CONTENT - 1, -1,
                Integer.MIN_VALUE}) {
            IllegalArgumentException old = assertThrows(IllegalArgumentException.class,
                    () -> UrbanRevision.requireSupportedContent(retired));
            assertTrue(old.getMessage().contains("not supported"), old.getMessage());
        }
    }

    @Test
    void aWorldsContentRevisionIsUnreadableUntilResolvedAndThenFixed() {
        UrbanWorldState state = new UrbanWorldState(1L, World.GEN_URBAN_ECONOMY);
        assertFalse(state.contentRevisionResolved());
        assertThrows(IllegalStateException.class, state::contentRevision,
                "content must not be rolled against a revision a load is about to replace");

        assertThrows(IllegalArgumentException.class,
                () -> state.resolveContentRevision(UrbanRevision.CURRENT_CONTENT + 1));
        assertFalse(state.contentRevisionResolved(), "a refused revision leaves it unresolved");

        state.resolveContentRevision(UrbanRevision.ECONOMY_CONTENT);
        assertEquals(UrbanRevision.ECONOMY_CONTENT, state.contentRevision());
        assertThrows(IllegalStateException.class,
                () -> state.resolveContentRevision(UrbanRevision.ECONOMY_CONTENT),
                "a world resolves its content revision once");
        assertThrows(IllegalArgumentException.class,
                () -> new UrbanWorldState(1L, World.GEN_CAVE_IDENTITIES));
    }

    @Test
    void theCityRollsOnlyTheEconomysContentRevision() {
        assertEquals(UrbanRevision.ECONOMY_CONTENT, UrbanRevision.contentFor(World.GEN_URBAN_ECONOMY));
        assertEquals(UrbanRevision.CURRENT_CONTENT, UrbanRevision.ECONOMY_CONTENT, "the newest revision this build knows");
        UrbanWorldState economy = new UrbanWorldState(1L, World.GEN_URBAN_ECONOMY);
        assertTrue(economy.hasEconomy() && economy.hasMissions() && economy.hasUtilities(),
                "layout seventeen keeps every rule of the layouts before it");
        for (int other : new int[]{1, 2, UrbanRevision.STARTER_CONTENT}) {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> economy.resolveContentRevision(other));
            assertTrue(refused.getMessage().contains("requires urban content revision"), refused.getMessage());
        }
        economy.resolveContentRevision(UrbanRevision.ECONOMY_CONTENT);
        assertEquals(UrbanRevision.ECONOMY_CONTENT, economy.contentRevision());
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
