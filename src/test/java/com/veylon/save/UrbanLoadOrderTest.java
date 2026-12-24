package com.veylon.save;

import com.veylon.Game;
import com.veylon.IntegratedCityFixture;
import com.veylon.SaveEnvelope;
import com.veylon.entity.GameMode;
import com.veylon.entity.UrbanEncounterDirector;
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
import com.veylon.world.urban.UrbanIds;
import com.veylon.world.urban.UrbanMissions;
import com.veylon.world.urban.UrbanUtilities;
import com.veylon.world.urban.UrbanWorldState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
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

    /** Writes one row of a section, naming a place in the region a number stands for. */
    private interface Row {
        void write(DataOutputStream out, int region) throws IOException;
    }

    /** A section as the save has it up to its count, with so many rows naming twelve regions of their own. */
    private static byte[] rows(byte[] section, int header, int count, Row row) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.write(section, 0, header);
        out.writeInt(count);
        for (int i = 0; i < count; i++) { row.write(out, 40 + i % 12); }
        return bytes.toByteArray();
    }

    private static PlanCounts plannedFor(long seed, byte[] save) {
        Game g = new Game();
        g.newWorld(seed, false, WorldKind.CITY);
        PlanCounts before = g.world.urban.planned();
        UrbanLoadOrder.prepare(g, List.of(), save, false);
        return g.world.urban.planned().since(before);
    }

    /**
     * A resealed save whose section holds more rows than its reader takes, or breaks off in its last
     * one, is refused as ever, and nothing the section names is planned first.
     */
    @Test
    void aSectionItsReaderRefusesAtOnceHasNothingPlannedForIt() throws Exception {
        Game city = IntegratedCityFixture.build().game();
        Path file = directory.resolve("integrated.sav");
        assertTrue(SaveSystem.save(city, file));
        byte[] saved = Files.readAllBytes(file);
        long seed = city.world.seed;
        ParcelPlan[] parcels = new ParcelPlan[52];
        for (int rx = 40; rx < parcels.length; rx++) { parcels[rx] = city.world.urban.regionPlan(rx, 40).parcels().getFirst(); }
        Row container = (out, rx) -> {
            BuildingPlan b = city.world.urban.buildingAt(parcels[rx].x0(), parcels[rx].z0());
            out.writeLong(UrbanIds.fixture(UrbanIds.room(UrbanIds.floor(b.id(), 0), 0), 0));
            for (int at : new int[]{b.parcel().x0() + 3, 41, b.parcel().z0() + 3}) { out.writeInt(at); }
            out.write(new byte[16]);
        };
        Row encounter = (out, rx) -> {
            long building = UrbanIds.building(parcels[rx].id(), 0);
            out.writeLong(UrbanIds.encounter(UrbanIds.room(UrbanIds.floor(building, 0), 0), 0));
            out.writeUTF("veilbound");
            out.write(new byte[28]);
        };
        Row site = (out, rx) -> {
            out.writeLong(UrbanIds.building(parcels[rx].id(), 0));
            out.write(new byte[24 + 8 + 16 + 1]);
        };
        Row tap = (out, rx) -> {
            out.writeLong(UrbanIds.building(parcels[rx].id(), 0));
            out.writeInt(1);
        };
        Row device = (out, rx) -> {
            out.write(0);
            for (int at : new int[]{parcels[rx].x0() + 3, 41, parcels[rx].z0() + 3}) { out.writeInt(at); }
            out.write(new byte[13]);
        };
        Row mission = (out, rx) -> {
            out.write(UrbanMissions.Kind.CLINIC_SUPPLIES.code);
            out.writeLong(UrbanIds.building(parcels[rx].id(), 0));
            out.writeLong(0);
            out.write(new byte[15]);
        };
        refusedUnplanned(seed, saved, UrbanContainersSection.ID, 16, UrbanContainers.MAX_ENTRIES, container);
        refusedUnplanned(seed, saved, UrbanPopulationSection.ID, 8, UrbanEncounterDirector.MAX_RECORDS, encounter);
        refusedUnplanned(seed, saved, UrbanSitesSection.ID, 4, UrbanSiteDirector.MAX_SITES, site);
        refusedUnplanned(seed, saved, UrbanUtilitiesSection.ID, 4, UrbanUtilities.MAX_TAPPED, tap);
        // The devices come after the buildings tapped, of which there are none here.
        byte[] untapped = SaveEnvelope.replace(saved, UrbanUtilitiesSection.ID, new byte[]{0, 0, 0, 1, 0, 0, 0, 0});
        refusedUnplanned(seed, untapped, UrbanUtilitiesSection.ID, 8, UrbanUtilities.MAX_DEVICES, device);
        refusedUnplanned(seed, saved, UrbanMissionsSection.ID, 45, UrbanMissions.MAX_RECORDS, mission);
    }

    private void refusedUnplanned(long seed, byte[] saved, String id, int header, int cap, Row row) throws IOException {
        byte[] section = SaveEnvelope.parse(saved).section(id).payload();
        PlanCounts without = plannedFor(seed, SaveEnvelope.replace(saved, id, null));
        byte[] few = rows(section, header, 12, row);
        // After the buildings tapped comes the count of the devices, none.
        if (id.equals(UrbanUtilitiesSection.ID) && header == 4) { few = Arrays.copyOf(few, few.length + 4); }
        PlanCounts named = plannedFor(seed, SaveEnvelope.replace(saved, id, few));
        assertTrue(named.regions() >= without.regions() + 12, id + ": rows it could hold are planned for: " + named + " and " + without);

        byte[] cut = SaveEnvelope.replace(saved, id, Arrays.copyOf(few, few.length - 1));
        assertEquals(without, plannedFor(seed, cut), id + " breaks off");
        byte[] over = SaveEnvelope.replace(saved, id, rows(section, header, cap + 1, row));
        assertEquals(without, plannedFor(seed, over), id + " holds one row too many");
        Path file = directory.resolve("over.sav");
        Files.write(file, over);
        assertFalse(SaveSystem.load(new Game(), file), id + " is refused");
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
