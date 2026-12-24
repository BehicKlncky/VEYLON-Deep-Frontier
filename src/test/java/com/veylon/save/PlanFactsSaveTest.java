package com.veylon.save;

import com.veylon.Game;
import com.veylon.IntegratedCityFixture;
import com.veylon.entity.UrbanEncounterDirector;
import com.veylon.entity.UrbanEncounterDirector.Resident;
import com.veylon.settlement.UrbanSite;
import com.veylon.settlement.UrbanSiteDirector;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.PlanCounts;
import com.veylon.world.urban.SurvivorSites;
import com.veylon.world.urban.UrbanContainers;
import com.veylon.world.urban.UrbanIds;
import com.veylon.world.urban.UrbanIndoorQueries;
import com.veylon.world.urban.UrbanMissions;
import com.veylon.world.urban.UrbanRefuges;
import com.veylon.world.urban.UrbanSpecies;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The facts a city keeps about the places its records name ({@link com.veylon.world.urban.PlanFacts},
 * 0.9.2 milestone 06), on the integrated city that holds a record of every kind: with them a save
 * plans nothing, without them it writes the same bytes, and a record that goes wrong after its fact
 * was kept still refuses the save and leaves the last good one as it was.
 */
class PlanFactsSaveTest {
    @TempDir
    Path directory;
    private static byte[] saved;
    private static IntegratedCityFixture.Facts facts;

    @BeforeAll
    static void buildTheCityOnce(@TempDir Path dir) throws Exception {
        IntegratedCityFixture.Built built = IntegratedCityFixture.build();
        Path file = dir.resolve("city.sav");
        assertTrue(SaveSystem.save(built.game(), file));
        saved = Files.readAllBytes(file);
        facts = built.facts();
    }

    @Test
    void aSavePlansNothingOnceItsPlacesAreKnownAndWritesTheSameBytesWhenTheyAreNot() throws Exception {
        Game g = load();
        byte[] first = save(g);
        for (int round = 0; round < 2; round++) {
            // As a long journey leaves it: only the plans around the survivor, and the relay, which is kept.
            g.world.urban.forgetPlans();
            around(g);
            PlanCounts before = g.world.urban.planned();
            assertArrayEquals(first, save(g), "the same bytes");
            assertEquals(PlanCounts.NONE, g.world.urban.planned().since(before), "a save plans nothing");
        }
        g.world.urban.forgetPlans();
        g.world.urban.facts.forget();
        assertEquals(0, g.world.urban.facts.size());
        around(g);
        PlanCounts before = g.world.urban.planned();
        assertArrayEquals(first, save(g), "a save that has to ask the planners writes the same bytes");
        assertTrue(g.world.urban.planned().since(before).buildings() > 0, "precondition: it had to ask them");
        assertTrue(g.world.urban.facts.size() > 0, "and it kept their answers");
    }

    @Test
    void aRecordThatGoesWrongAfterItsFactWasKeptRefusesTheSave() throws Exception {
        Map<String, Consumer<Game>> corruptions = new LinkedHashMap<>();
        corruptions.put("a container of another owner", g -> container(g, f -> new UrbanContainers.Entry(f.id(), f.position(),
                f.block(), UrbanContainers.Owner.SURVIVOR, UrbanIds.parent(UrbanIds.parent(UrbanIds.parent(f.id()))),
                UrbanContainers.State.DESTROYED, 0)));
        corruptions.put("a container one cell off", g -> container(g, f -> abandoned(f.id(), f.position().offset(1, 0, 0), f.block())));
        corruptions.put("a container under another's id", g -> container(g, f -> abandoned(other(g, f).id(), f.position(), f.block())));
        corruptions.put("a container of another block", g -> container(g, f -> abandoned(f.id(), f.position(),
                f.block() == BlockType.CRATE ? BlockType.CABINET : BlockType.CRATE)));
        corruptions.put("a search longer than the container takes", g -> {
            UrbanContainers.Entry e = g.world.urban.containers.byId(facts.interruptedId());
            assertEquals(UrbanContainers.State.SEARCHING, e.state);
            e.progress = 3.9f;
        });
        corruptions.put("an encounter of another species", g -> encounters(g, r -> r.id == facts.deadInfected()
                ? new Resident(r.id, UrbanSpecies.BREACHER, r.health, r.x, r.y, r.z, r.yaw, r.torsoWounds) : r));
        corruptions.put("an encounter no plan holds", g -> encounters(g, r -> r.id == facts.deadInfected()
                ? new Resident(UrbanIds.encounter(UrbanIds.room(UrbanIds.floor(facts.flat(), 0), 0), 1), r.species, r.health,
                r.x, r.y, r.z, r.yaw, r.torsoWounds) : r));
        corruptions.put("a site of another kind", g -> site(g, facts.camp(), facts.camp(), SurvivorSites.Kind.STRONGHOLD, 0));
        corruptions.put("a site short of a person", g -> site(g, facts.camp(), facts.camp(), SurvivorSites.Kind.CAMP, 1));
        corruptions.put("a site where none is planned", g -> site(g, facts.camp(), facts.flat(), SurvivorSites.Kind.CAMP, 0));
        corruptions.put("more water than the pipes held", g -> g.world.urban.utilities.restore(g.world,
                Map.of(facts.flat(), 1_000), List.copyOf(g.world.urban.utilities.devices())));
        corruptions.put("a mission about a building that is no clinic", g -> mission(g, new UrbanMissions.Mission(
                UrbanMissions.Kind.CLINIC_SUPPLIES, facts.flat(), facts.camp(), 1)));
        corruptions.put("a mission nobody could give", g -> mission(g, new UrbanMissions.Mission(
                UrbanMissions.Kind.CAMP_UTILITY, facts.hiddenRefuge(), facts.hiddenRefuge(), 1)));
        corruptions.put("a bed off its storey", g -> {
            UrbanRefuges refuges = g.world.urban.refuges;
            List<UrbanRefuges.Claim> claims = new ArrayList<>(refuges.claims());
            UrbanRefuges.Claim home = refuges.home();
            claims.replaceAll(c -> c == home ? new UrbanRefuges.Claim(c.floor, c.sleep.offset(0, 1, 0), c.claimedMinute) : c);
            refuges.restore(claims, home.floor);
        });
        corruptions.put("a respawn anchor in the air", g -> g.world.urban.refugeAnchor = g.world.urban.refugeAnchor.offset(0, 1, 0));
        corruptions.put("a refuge identity without its anchor", g -> g.world.urban.refugeAnchor = null);
        corruptions.put("another building as the starter refuge", g -> g.world.urban.refugeBuilding = facts.flat());

        for (Map.Entry<String, Consumer<Game>> c : corruptions.entrySet()) {
            Game g = load();
            Path file = directory.resolve("last-good.sav");
            assertTrue(SaveSystem.save(g, file), "precondition: the city saves, and its facts are kept");
            byte[] good = Files.readAllBytes(file);
            int kept = g.world.urban.facts.size();
            assertTrue(kept > 0);
            c.getValue().accept(g);
            for (boolean plansAtHand : new boolean[]{true, false}) {
                if (!plansAtHand) { g.world.urban.forgetPlans(); }
                assertFalse(SaveSystem.save(g, file), c.getKey());
                assertArrayEquals(good, Files.readAllBytes(file), c.getKey() + " leaves the last good save");
            }
        }
        try (var left = Files.list(directory)) {
            assertEquals(List.of("last-good.sav"), left.map(p -> p.getFileName().toString()).toList(), "no file is left behind");
        }
    }

    // ---- corruptions -------------------------------------------------------------------------

    /** Records an untouched container of the flat as {@code wrong} says, its true fact kept first. */
    private static void container(Game g, java.util.function.Function<BuildingPlan.Fixture, UrbanContainers.Entry> wrong) {
        BuildingPlan.Fixture f = untouched(g).getFirst();
        assertNotNull(g.world.urban.facts.container(g.world, f.id(), f.position()), "precondition: its fact is kept");
        BuildingPlan.Fixture second = other(g, f);
        assertNotNull(g.world.urban.facts.container(g.world, second.id(), second.position()));
        g.world.urban.containers.restore(wrong.apply(f));
    }

    private static UrbanContainers.Entry abandoned(long id, Vec3i at, BlockType block) {
        return new UrbanContainers.Entry(id, at, block, UrbanContainers.Owner.ABANDONED, UrbanIds.NONE,
                UrbanContainers.State.DESTROYED, 0);
    }

    private static BuildingPlan.Fixture other(Game g, BuildingPlan.Fixture f) {
        return untouched(g).stream().filter(o -> o.id() != f.id()).findFirst().orElseThrow();
    }

    private static List<BuildingPlan.Fixture> untouched(Game g) {
        return g.world.urban.buildingById(facts.flat()).fixtures().stream()
                .filter(f -> f.kind() == BuildingPlan.FixtureKind.CONTAINER
                        && g.world.urban.containers.byId(f.id()) == null).toList();
    }

    private static void encounters(Game g, java.util.function.UnaryOperator<Resident> wrong) {
        UrbanEncounterDirector d = g.entities.encounters;
        List<Resident> rows = new ArrayList<>(d.residents());
        rows.replaceAll(wrong);
        d.restore(rows);
    }

    /** Puts a record whose plan was tampered with in the place of a registered site's. */
    private static void site(Game g, long registered, long id, SurvivorSites.Kind kind, int missing) {
        SurvivorSites.Site p = UrbanSiteDirector.registered(g.world, registered).plan;
        g.world.settlements.remove(registered);
        g.entities.npcs.removeIf(n -> n.settlementId == registered);
        UrbanSite wrong = new UrbanSite(new SurvivorSites.Site(id, kind, p.room(), p.anchor(), p.entry(), p.safe(), p.post(),
                p.stash(), p.meals(), p.residents().subList(0, p.residents().size() - missing), p.guestBeds(), p.bounds(), p.floor()));
        g.world.settlements.put(id, wrong);
    }

    private static void mission(Game g, UrbanMissions.Mission wrong) {
        UrbanMissions missions = g.world.urban.missions;
        missions.restore(missions.comms, new ArrayList<>(List.of(wrong)));
    }

    // ---- saving ------------------------------------------------------------------------------

    /** What play keeps planned around the survivor, which the save's summary names, and the relay. */
    private static void around(Game g) {
        UrbanIndoorQueries.location(g.world, (int) Math.floor(g.player.pos.x), (int) Math.floor(g.player.pos.y + .01f),
                (int) Math.floor(g.player.pos.z));
        g.world.urban.relay();
    }

    private Game load() throws Exception {
        Path file = Files.createTempFile("plan-facts-", ".sav");
        Files.write(file, saved);
        Game g = new Game();
        assertTrue(SaveSystem.load(g, file), "the city loads");
        Files.delete(file);
        return g;
    }

    private byte[] save(Game g) throws Exception {
        Path file = directory.resolve("city.sav");
        assertTrue(SaveSystem.save(g, file));
        byte[] bytes = Files.readAllBytes(file);
        Files.delete(file);
        return SaveSeal.withoutSummary(bytes);
    }
}
