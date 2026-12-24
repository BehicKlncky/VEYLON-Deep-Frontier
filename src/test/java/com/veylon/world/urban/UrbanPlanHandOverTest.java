package com.veylon.world.urban;

import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * One city state taking over another's cached plans (0.9.2 milestone 06), as a load over a live world
 * does: every kind of plan comes along, nothing else does, and what was only half planned goes on in
 * the state that holds it now.
 */
class UrbanPlanHandOverTest {
    private static final long SEED = 20_260_731L;

    @Test
    void everyKindOfPlanComesAlongAndTheGiverIsLeftWithNone() {
        World giver = new World(SEED, WorldKind.CITY), taker = new World(SEED, WorldKind.CITY);
        ask(giver);
        RelaySites.Site relay = giver.urban.relay();
        UrbanStarterSite starter = UrbanStarterSite.of(giver.urban);
        PlanCounts given = giver.urban.planned();

        taker.urban.takePlans(giver.urban);
        ask(taker);
        assertEquals(PlanCounts.NONE, taker.urban.planned(), "every plan was taken over, none built again");
        assertSame(relay, taker.urban.relay());
        assertSame(starter, UrbanStarterSite.of(taker.urban));

        assertEquals(0, giver.urban.cachedRegionPlans() + giver.urban.cachedBuildingPlans() + giver.urban.cachedRoutePlans()
                + giver.urban.cachedSitePlans() + giver.urban.cachedEcologyPlans() + giver.urban.cachedVehiclePlans()
                + giver.urban.cachedThreatBudgets(), "the giver holds no plan any more");
        assertEquals(given, giver.urban.planned(), "and has planned nothing since");
        ask(giver);
        assertTrue(giver.urban.planned().since(given).buildings() > 0, "a giver still asked plans its own again");
    }

    /** A region's sites are planned one by one: those still to come are planned by the new holder. */
    @Test
    void aHalfPlannedRegionGoesOnInTheStateThatHoldsIt() {
        World giver = new World(SEED, WorldKind.CITY), taker = new World(SEED, WorldKind.CITY);
        World alone = new World(SEED, WorldKind.CITY);
        for (int rx = -2; rx <= 2; rx++) { giver.urban.sites(rx, 1); }
        PlanCounts given = giver.urban.planned();
        assertEquals(0, given.buildings(), "precondition: no site is planned yet");
        taker.urban.takePlans(giver.urban);
        int sites = 0;
        for (int rx = -2; rx <= 2; rx++) {
            assertEquals(alone.urban.sites(rx, 1).sites(), taker.urban.sites(rx, 1).sites());
            sites += taker.urban.sites(rx, 1).sites().size();
        }
        assertTrue(sites > 0 && taker.urban.planned().buildings() > 0, "the row has sites, and the taker planned them");
        assertEquals(given, giver.urban.planned(), "the giver planned none of it");
    }

    @Test
    void ledgersStayEachWorldsOwnAndAnotherSeedsPlansAreRefused() {
        World giver = new World(SEED, WorldKind.CITY), taker = new World(SEED, WorldKind.CITY);
        giver.urban.resolveContentRevision();
        giver.urban.refugeBuilding = 5;
        giver.urban.utilities.draw(tapped(giver));
        assertEquals(1, giver.urban.utilities.tappedCount());
        taker.urban.takePlans(giver.urban);
        assertFalse(taker.urban.contentRevisionResolved(), "a load still has to read its own revision");
        assertEquals(0, taker.urban.refugeBuilding);
        assertEquals(0, taker.urban.utilities.tappedCount());
        assertEquals(1, giver.urban.utilities.tappedCount());

        World other = new World(SEED + 1, WorldKind.CITY);
        other.urban.regionPlan(0, 0);
        assertThrows(IllegalArgumentException.class, () -> taker.urban.takePlans(other.urban));
        assertEquals(1, other.urban.cachedRegionPlans(), "a refused hand-over moves nothing");
    }

    private static BuildingPlan tapped(World w) {
        for (ParcelPlan p : w.urban.regionPlan(0, 0).parcels()) {
            BuildingPlan b = w.urban.buildingAt(p.x0(), p.z0());
            if (UrbanUtilities.capacity(b) > 0) { return b; }
        }
        throw new AssertionError("no building with water in the spawn's region");
    }

    /** One plan of every kind. */
    private static void ask(World w) {
        w.getOrCreateChunk(20, 20); // region 1,1
        EncounterAnchors.forParcel(w, w.urban.regionPlan(1, 1).parcels().getFirst()); // its threat budget
        w.urban.relay();
        PlanCounts p = w.urban.planned();
        assertTrue(p.equals(PlanCounts.NONE) || p.regions() > 0 && p.routes() > 0 && p.buildings() > 0 && p.sites() > 0
                && p.segments() > 0 && p.budgets() > 0 && p.ecologies() > 0 && p.vehicles() > 0 && p.relays() > 0, p.toString());
    }
}
