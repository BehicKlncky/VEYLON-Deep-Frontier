package com.veylon.save;

import com.veylon.Game;
import com.veylon.IntegratedCityFixture;
import com.veylon.entity.GameMode;
import com.veylon.settlement.UrbanSite;
import com.veylon.settlement.UrbanSiteDirector;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.Chunk;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.PlanCounts;
import com.veylon.world.urban.PlanFacts;
import com.veylon.world.urban.SurvivorSites;
import com.veylon.world.urban.UrbanContainers;
import com.veylon.world.urban.UrbanMissions;
import com.veylon.world.urban.UrbanUtilities;
import com.veylon.world.urban.UrbanWorldState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A city load's look ahead (0.9.2 milestone 06): every record is found, and every region planned once. */
class UrbanLoadOrderTest {
    @TempDir
    Path directory;

    /**
     * The sections' {@code names} skip through the same bytes their readers check, so a change of a row
     * has to change both. After the look ahead alone, on a save with a record of every kind, asking
     * about any of its places plans nothing.
     */
    @Test
    void everyRecordOfEverySectionIsFoundInTheBytes() throws Exception {
        Game city = IntegratedCityFixture.build().game();
        UrbanMissions missions = city.world.urban.missions;
        // One of each kind of site a mission can name, and the relay's rumour, beside the fixture's own.
        long stronghold = UrbanSiteDirector.sites(city.world).stream().filter(UrbanSite::stronghold).findFirst().orElseThrow().id;
        long module = com.veylon.world.urban.CommsComponents.strongholdModule(city.world.urban, stronghold);
        assertNotNull(missions.accept(UrbanMissions.Kind.STRONGHOLD_COMPONENT, module, stronghold, 1));
        Path file = directory.resolve("integrated.sav");
        assertTrue(SaveSystem.save(city, file));
        byte[] saved = Files.readAllBytes(file);

        Game g = new Game();
        g.newWorld(city.world.seed, false, WorldKind.CITY);
        assertEquals(0, g.world.urban.facts.size(), "precondition: nothing is known yet");
        UrbanLoadOrder.prepare(g, List.of(), saved, false);
        PlanFacts facts = g.world.urban.facts;
        g.world.urban.forgetPlans();
        PlanCounts before = g.world.urban.planned();
        int known = facts.size(), asked = 0;
        for (UrbanContainers.Entry e : city.world.urban.containers.entries()) {
            if (e.id < 0) { continue; }
            assertNotNull(facts.container(g.world, e.id, e.position));
            asked++;
            if (!e.state.retired()) { assertTrue(g.world.isColumnLoaded(e.position.x(), e.position.z()), "its chunk stands"); }
        }
        for (var r : city.entities.encounters.residents()) { assertNotNull(facts.encounter(g.world, r.id)); asked++; }
        for (UrbanSite s : UrbanSiteDirector.sites(city.world)) { assertEquals(s.plan, facts.site(s.id)); asked++; }
        for (long tapped : city.world.urban.utilities.drawnRows().keySet()) { assertNotNull(facts.building(tapped)); asked++; }
        for (UrbanUtilities.Device d : city.world.urban.utilities.devices()) {
            assertEquals(d.building, facts.wiring(g.world, d.pos));
            asked++;
        }
        assertNotNull(facts.site(missions.comms.rumourFrom));
        for (UrbanMissions.Mission m : missions.missions()) {
            assertNotNull(facts.site(m.giver));
            switch (m.kind) {
                case CLINIC_SUPPLIES -> assertNotNull(facts.building(m.target));
                case HIDDEN_AID -> assertNotNull(facts.site(m.target));
                case STRONGHOLD_COMPONENT -> assertEquals(m.target, facts.module(m.giver));
                default -> { }
            }
        }
        assertEquals(PlanCounts.NONE, g.world.urban.planned().since(before), "all of it was known");
        assertTrue(known >= asked && asked > 10, asked + " places asked about, " + known + " known");
        assertEquals(known, facts.size());
        assertTrue(g.world.changedBlocks.isEmpty() && g.world.urban.containers.size() == 0
                && UrbanSiteDirector.sites(g.world).isEmpty(), "looking ahead restores nothing");
    }

    /**
     * Forty-nine regions, three times what the plan caches held when this was written, each with an
     * edit, a searched container and its survivor sites: the load plans each region once.
     */
    @Test
    void aLoadPlansEachRegionItsSaveNamesOnce() throws Exception {
        Game city = new Game();
        city.newWorld(20_260_731L, true, WorldKind.CITY, GameMode.CREATIVE);
        UrbanWorldState urban = city.world.urban;
        int regions = 0;
        for (int rx = -3; rx <= 3; rx++) {
            for (int rz = -3; rz <= 3; rz++) {
                regions++;
                ParcelPlan p = urban.regionPlan(rx, rz).parcels().getLast();
                BuildingPlan b = urban.buildingAt(p.x0(), p.z0());
                Vec3i box = b.fixtures().stream().filter(f -> f.kind() == BuildingPlan.FixtureKind.CONTAINER)
                        .findFirst().orElseThrow().position();
                city.world.getOrCreateChunk(Math.floorDiv(box.x(), Chunk.SX), Math.floorDiv(box.z(), Chunk.SZ));
                assertNotNull(urban.containers.touch(city.world, box));
                ParcelPlan q = urban.regionPlan(rx, rz).parcels().getFirst();
                city.world.getOrCreateChunk(Math.floorDiv(q.x0(), Chunk.SX), Math.floorDiv(q.z0(), Chunk.SZ));
                city.world.setBlock(q.x0(), 41, q.z0(), BlockType.PLANK, true);
                for (SurvivorSites.Site s : urban.sites(rx, rz).sites()) { city.settlementManager.urbanSites.register(city, s); }
            }
        }
        assertTrue(regions > UrbanWorldState.MAX_REGION_PLANS, "precondition: more regions than the caches hold");
        Path file = directory.resolve("many.sav");
        assertTrue(SaveSystem.save(city, file));
        Game g = new Game();
        assertTrue(SaveSystem.load(g, file));
        PlanCounts planned = g.world.urban.planned();
        // Beside the named regions a chunk may read the plan of a neighbour that owns the transit
        // segment beneath it.
        String counts = planned + " for " + regions + " regions, " + UrbanSiteDirector.sites(g.world).size() + " sites";
        System.out.println("[load-order] " + counts);
        assertTrue(planned.regions() <= regions + 7, counts);
        assertTrue(planned.sites() <= regions + 2, counts);
        assertEquals(1, planned.relays());

        byte[] saved = Files.readAllBytes(file);
        assertTrue(SaveSystem.save(g, file));
        var before = com.veylon.SaveEnvelope.parse(saved).sections();
        var after = com.veylon.SaveEnvelope.parse(Files.readAllBytes(file)).sections();
        for (int i = 0; i < before.size(); i++) {
            assertArrayEquals(before.get(i).payload(), after.get(i).payload(), before.get(i).id());
        }
    }
}
