package com.veylon;

import com.veylon.util.Vec3i;
import com.veylon.world.World;
import com.veylon.world.urban.EncounterAnchors;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.UrbanRevision;
import com.veylon.world.urban.UrbanStarterSite;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The first session's encounter pressure in the city (urban milestone 23, D-97's finding). In the
 * starter block only the apartment whose street door lies farthest from the refuge's courtyard door
 * keeps its two slots: the one or two bodies DESIGN §4.4 asks for. Pure plan checks on the six
 * design seeds.
 */
class UrbanEconomyEncounterTest {
    private static World city(long seed, int generator) {
        World w = new World(seed, generator);
        w.urban.resolveContentRevision(UrbanRevision.contentFor(generator));
        return w;
    }

    private static List<EncounterAnchors.Anchor> starter(World w) {
        List<EncounterAnchors.Anchor> out = new ArrayList<>();
        for (ParcelPlan parcel : w.urban.regionPlan(0, 0).parcels()) {
            if (UrbanStarterSite.isNeighbour(parcel)) { out.addAll(EncounterAnchors.forParcel(w, parcel)); }
        }
        return out;
    }

    @Test
    void theStarterBlockHoldsOneApartmentsTwoSlotsFarFromTheRefugeDoor() {
        for (long seed : UrbanStarterProgressionTest.SEEDS) {
            World economy = city(seed, World.GEN_URBAN_ECONOMY);
            assertEquals(6, EncounterAnchors.catalogue(economy));
            List<EncounterAnchors.Anchor> eased = starter(economy);
            Vec3i door = UrbanStarterSite.of(economy.urban).refuge().approaches().getLast();
            double nearest = Double.MAX_VALUE;
            for (EncounterAnchors.Anchor a : eased) {
                nearest = Math.min(nearest, Math.sqrt(a.cell().distSq(door.x() + .5, door.y(), door.z() + .5)));
            }
            System.out.printf("[economy-encounters] seed=%d starter slots %d, nearest %.1f blocks from"
                    + " the refuge door%n", seed, eased.size(), nearest);
            assertEquals(2, eased.size(), "seed " + seed + ": one apartment's street and room slots");
            assertEquals(1, eased.stream().map(EncounterAnchors.Anchor::building).distinct().count());
            assertTrue(nearest >= 16, "seed " + seed + ": the threat stands across the block, " + nearest + " blocks away");
        }
    }
}
