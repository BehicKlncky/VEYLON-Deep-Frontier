package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.entity.Npc;
import com.veylon.entity.PlayerMovementSystem;
import com.veylon.entity.UrbanEncounterDirector;
import com.veylon.settlement.Settlement;
import com.veylon.settlement.UrbanSite;
import com.veylon.simulation.SimulationScheduler;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.UrbanDatum;
import com.veylon.world.urban.UrbanIds;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Who appears when. Five seeded journeys through the city note, at every slow tick, which survivor
 * sites were registered and discovered and which of their people and of the city's encounters came
 * in, by id, and the notes must read as recorded in {@code city-journey-outcomes.txt} (one line for
 * each thing that is new since the tick before, or "nobody new"). Registrations, people and first
 * encounters stand in the order they happened; discoveries and an encounter's return are pinned to
 * their tick, not to an order inside it.
 *
 * <p>Work on speed may plan buildings, sites and anchors earlier, later or in another order (0.9.2
 * milestone 06). Plans are pure, so none of that may show here: a changed line is another person
 * at another moment, which a player and a save would see. The second test plays the same journeys
 * with every cached plan forgotten at each slow tick, so what happens to be planned already
 * cannot decide an outcome either.
 */
class CityJourneyOutcomeTest {
    private static final long SEED = 20260731L;
    private static final String RECORD = "/com/veylon/city-journey-outcomes.txt";
    /** Feet on a street, and a height above every roof, mast and treetop. */
    private static final float STREET_Y = UrbanDatum.STREET_Y + 1, CRUISE_Y = 90f;

    /** A journey: where it starts, how fast it goes east, for how long, and at what height. */
    private enum Journey {
        /** 1.7 kilometres straight east at flight speed, over seven region seams and a stronghold. */
        FLIGHT(-100, CRUISE_Y, -640, PlayerMovementSystem.FLY_FAST_SPEED, 80),
        /** On foot along a boundary avenue, across two corners where four regions meet and past a stronghold's gate. */
        WALK(720, STREET_Y, -1024, PlayerMovementSystem.WALK_SPEED, 80),
        /**
         * Standing at a transit stair between a camp, a hidden refuge and wildlife, until the encounter
         * scan has passed the region's parcels, its station and its sixteen superblocks, and gone on.
         */
        STATION(1440, STREET_Y, -512, 0, 110),
        /** The same beside a growth site of the quarantine, whose Veilmaws come last in the scan. */
        QUARANTINE(1027, STREET_Y, -1392, 0, 100),
        /**
         * In the porch of a stronghold, which the slow tick finds by where the player stands: in its yard
         * and rooms the step inside would do, and nobody has come in yet who could be seen. Behind the
         * player three courtyard blocks keep Skitterwings over a roof, 42, 80 and 87 blocks away; the
         * scan comes to them after the parcels.
         */
        PORCH(413, STREET_Y, -1218, 0, 90);

        final float x, y, z, speed;
        final int seconds;

        Journey(float x, float y, float z, float speed, int seconds) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.speed = speed;
            this.seconds = seconds;
        }
    }

    @Test
    void theJourneysMeetTheSamePeopleAtTheSameTicks() throws IOException {
        List<String> recorded = recorded(), played = play(false);
        String difference = firstDifference("recorded", recorded, "now", played);
        if (difference != null) {
            played.forEach(System.out::println);
            fail("OUTCOMES CHANGED, not speed: the city's people appear at other moments, in another order or as others.\n"
                    + difference + "\nWork that only plans earlier, later or faster must keep every line. If the outcome was meant to "
                    + "change, put the lines printed above into src/test/resources" + RECORD
                    + " and say in the commit what a player will notice.");
        }
    }

    @Test
    void forgettingEveryPlanAtEachSlowTickChangesNobody() throws IOException {
        List<String> forgetful = play(true);
        if (forgetful.equals(recorded())) { return; }
        // Not as recorded: the test above says so if the plain journeys differ too. Here only the plans may not matter.
        String difference = firstDifference("plans kept", play(false), "plans forgotten", forgetful);
        if (difference != null) {
            fail("OUTCOMES depend on which plans are cached: something asks whether a plan exists, or a plan is not pure.\n"
                    + difference);
        }
    }

    // ------------------------------------------------------------------

    /** The first line two records do not share, or null. */
    private static String firstDifference(String nameA, List<String> a, String nameB, List<String> b) {
        for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
            String inA = i < a.size() ? a.get(i) : "(ends)", inB = i < b.size() ? b.get(i) : "(ends)";
            if (!inA.equals(inB)) {
                return "First difference, line " + (i + 1) + ":\n  " + nameA + ": " + inA + "\n  " + nameB + ": " + inB;
            }
        }
        return null;
    }

    private static List<String> recorded() throws IOException {
        try (InputStream in = CityJourneyOutcomeTest.class.getResourceAsStream(RECORD)) {
            assertNotNull(in, RECORD);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.startsWith("#")).toList();
        }
    }

    private static List<String> play(boolean forgetful) {
        List<String> notes = new ArrayList<>();
        for (Journey journey : Journey.values()) {
            Witness g = new Witness(journey, forgetful, notes);
            g.newWorld(SEED, true, WorldKind.CITY, GameMode.CREATIVE);
            g.appState = Game.AppState.PLAYING;
            g.player.abilities.setFlying(journey.speed > PlayerMovementSystem.SPRINT_SPEED);
            g.camera.yaw = 90;
            g.world.ensureChunks((int) journey.x, (int) journey.z, ChunkStreaming.generationRadius(g.renderer.renderRadius()), 10_000);
            for (int f = 1; f <= journey.seconds * 60; f++) {
                HeadlessCityFrame.frame(g, journey.x + journey.speed * HeadlessCityFrame.DT * f, journey.y, journey.z);
            }
            assertEquals(journey.seconds / (int) SimulationScheduler.SLOW_DT, g.ticks, journey + " runs a slow tick in every ten seconds");
        }
        return notes;
    }

    /** The game itself, which notes after each of its slow ticks who is new since the one before. */
    private static final class Witness extends Game {
        private final Journey journey;
        private final boolean forgetful;
        private final List<String> notes;
        private final Set<Long> registered = new HashSet<>(), discovered = new HashSet<>();
        private final Set<Npc> people = new HashSet<>();
        /** The body that played each encounter's record at the last slow tick. */
        private final Map<Long, Object> bodies = new HashMap<>();
        int ticks;

        Witness(Journey journey, boolean forgetful, List<String> notes) {
            this.journey = journey;
            this.forgetful = forgetful;
            this.notes = notes;
        }

        @Override public void slowTick(float dt) {
            if (forgetful) { world.urban.forgetPlans(); }
            super.slowTick(dt);
            ticks++;
            int before = notes.size();
            for (Settlement s : world.settlements.values()) {
                if (s instanceof UrbanSite site && registered.add(site.id)) { note("registered", site); }
            }
            for (Settlement s : world.settlements.values()) {
                if (s instanceof UrbanSite site && site.discovered && discovered.add(site.id)) { note("discovered", site); }
            }
            Set<Npc> present = new HashSet<>();
            UrbanSite home = null;
            StringBuilder arrived = new StringBuilder();
            for (Npc n : entities.npcs) {
                if (!(world.settlements.get(n.settlementId) instanceof UrbanSite site)) { continue; }
                present.add(n);
                if (people.contains(n)) { continue; }
                if (home != null && home != site) {
                    note("people" + arrived + " of", home);
                    arrived.setLength(0);
                }
                home = site;
                arrived.append(' ').append(n.residentIndex);
            }
            if (home != null) { note("people" + arrived + " of", home); }
            people.retainAll(present);
            people.addAll(present);
            for (UrbanEncounterDirector.Resident r : entities.encounters.residents()) {
                Object body = r.live != null ? r.live : r.creature;
                Object last = body == null ? bodies.remove(r.id) : bodies.put(r.id, body);
                if (body != null && body != last) { note("encounter " + r.species.name().toLowerCase(Locale.ROOT) + " " + UrbanIds.format(r.id)); }
            }
            if (notes.size() == before) { note("nobody new"); }
        }

        private void note(String what, UrbanSite site) {
            note(what + " " + site.plan.kind().name().toLowerCase(Locale.ROOT) + " " + UrbanIds.format(site.id));
        }

        private void note(String text) {
            notes.add(journey.name().toLowerCase(Locale.ROOT) + " " + 10 * ticks + "s " + text);
        }
    }
}
