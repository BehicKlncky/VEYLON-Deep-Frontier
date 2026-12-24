package com.veylon.world.urban;

import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The answers {@link PlanFacts} keeps for play; what a save asks of it is {@code PlanFactsSaveTest}'s. */
class PlanFactsTest {

    /**
     * Which starter apartment keeps a threat is read from every apartment of the block, and once: with
     * every plan evicted, asking the block's parcels again plans the one that has it and no other.
     */
    @Test
    void theStarterBlocksThreatIsChosenOnce() {
        for (long seed : new long[]{20_260_731L, -4_242L, 7L}) {
            World w = new World(seed, WorldKind.CITY);
            List<EncounterAnchors.Anchor> first = starterAnchors(w);
            assertFalse(first.isEmpty(), "the starter block keeps its one or two bodies, seed " + seed);
            assertEquals(1, first.stream().map(EncounterAnchors.Anchor::building).distinct().count());
            long before = w.urban.planned().buildings();
            assertTrue(before > 2, "the choice read the block's apartments: " + before);
            w.urban.forgetPlans();
            assertEquals(first, starterAnchors(w));
            assertEquals(1, w.urban.planned().buildings() - before, "only the chosen apartment is planned again");
            w.urban.facts.forget();
            w.urban.forgetPlans();
            assertEquals(first, starterAnchors(w), "forgotten, it is chosen again");
        }
    }

    private static List<EncounterAnchors.Anchor> starterAnchors(World w) {
        List<EncounterAnchors.Anchor> out = new ArrayList<>();
        for (ParcelPlan p : w.urban.regionPlan(0, 0).parcels()) {
            if (UrbanStarterSite.isNeighbour(p)) { out.addAll(EncounterAnchors.forParcel(w, p)); }
        }
        return out;
    }
}
