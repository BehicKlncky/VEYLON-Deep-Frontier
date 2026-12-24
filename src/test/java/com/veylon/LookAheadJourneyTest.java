package com.veylon;

import com.sun.management.ThreadMXBean;
import com.veylon.entity.GameMode;
import com.veylon.entity.Npc;
import com.veylon.entity.PlayerMovementSystem;
import com.veylon.entity.UrbanEncounterDirector;
import com.veylon.qa.RuntimeBudgetSnapshot;
import com.veylon.save.SaveSeal;
import com.veylon.save.SaveSystem;
import com.veylon.settlement.Settlement;
import com.veylon.world.LookAhead;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.EncounterAnchors;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.PlanCounts;
import com.veylon.world.urban.StreetNetwork;
import com.veylon.world.urban.SurvivorSites;
import com.veylon.world.urban.UrbanDatum;
import com.veylon.world.urban.UrbanWorldState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Planning ahead of a traveller through the generated city (0.9.2 milestone 06): the ticks and the
 * chunks of a journey find their plans made, and a journey without it ends in the same world. The
 * gates count plans and read no clock. Where they do, the queue's own clock is one that lets a
 * single unit run in a frame, which is the least it does on the slowest host.
 */
class LookAheadJourneyTest {
    private static final long SEED = 20260731L;
    private static final float CRUISE_Y = 90f, STREET_Y = UrbanDatum.STREET_Y + 1;
    private static final int SECOND = 60;

    /** Where a journey is after so many blocks. */
    private interface Way {
        float x(float blocks);
        float z(float blocks);

        static Way straight(float dx, float dz) {
            float length = (float) Math.sqrt(dx * dx + dz * dz);
            return new Way() {
                @Override public float x(float blocks) { return blocks * dx / length; }
                @Override public float z(float blocks) { return blocks * dz / length; }
            };
        }

        /** East, south, east, south, a corner every so many blocks. */
        static Way turning(int leg) {
            return new Way() {
                @Override public float x(float blocks) {
                    int turns = (int) (blocks / leg);
                    return (turns + 1) / 2 * leg + (turns % 2 == 0 ? blocks % leg : 0);
                }
                @Override public float z(float blocks) {
                    int turns = (int) (blocks / leg);
                    return turns / 2 * leg + (turns % 2 == 1 ? blocks % leg : 0);
                }
            };
        }

        /** Out east and back over the same streets. */
        static Way outAndBack(int blocks) {
            return new Way() {
                @Override public float x(float b) { return b < blocks ? b : 2 * blocks - b; }
                @Override public float z(float b) { return 0; }
            };
        }
    }

    /** The game, which counts what its own slow and medium ticks plan. */
    private static final class Counting extends Game {
        PlanCounts inTicks = PlanCounts.NONE;

        @Override public void mediumTick(float dt) {
            PlanCounts before = world.urban.planned();
            super.mediumTick(dt);
            inTicks = inTicks.plus(world.urban.planned().since(before));
        }

        @Override public void slowTick(float dt) {
            PlanCounts before = world.urban.planned();
            super.slowTick(dt);
            inTicks = inTicks.plus(world.urban.planned().since(before));
        }
    }

    private static <G extends Game> G city(G g, long seed, GameMode mode) {
        g.newWorld(seed, true, WorldKind.CITY, mode);
        g.appState = Game.AppState.PLAYING;
        g.player.abilities.setFlying(mode == GameMode.CREATIVE);
        return g;
    }

    /** Every frame's budget is spent by its first unit, whatever the host. */
    private static LookAhead oneUnitAFrame() {
        long[] now = {0};
        return new LookAhead(() -> now[0] += LookAhead.FRAME_NANOS);
    }

    // ---- counts ------------------------------------------------------------------------------

    @Test
    void noTickOfAJourneyPlansAnythingAndNoFrameGeneratesMoreThanTwoBuildingsPlans() {
        float[] paces = {PlayerMovementSystem.WALK_SPEED, PlayerMovementSystem.SPRINT_SPEED,
                PlayerMovementSystem.FLY_SPEED, PlayerMovementSystem.FLY_FAST_SPEED};
        for (float pace : paces) {
            journey("straight", SEED, 6, pace, Way.straight(1, 0), 62);
            journey("turning", SEED, 6, pace, Way.turning(96), 62);
        }
        float fast = PlayerMovementSystem.FLY_FAST_SPEED;
        journey("diagonal", SEED, 6, fast, Way.straight(1, 1), 62);
        journey("between two headings", 7L, 6, fast, Way.straight(-2, 1), 62);
        journey("wide straight", -4242L, 10, fast, Way.straight(0, -1), 62);
        journey("wide diagonal", SEED, 10, fast, Way.straight(1, -1), 62);
        journey("near turning", 7L, 4, fast, Way.turning(256), 62);
    }

    /** After the first second, which streams what the world's making left out of the view. */
    private static void journey(String label, long seed, int renderDistance, float pace, Way way, int seconds) {
        Counting g = new Counting();
        g.streaming.ahead = oneUnitAFrame();
        g.renderer.settings.renderDistance = renderDistance;
        city(g, seed, GameMode.CREATIVE);
        float x0 = g.player.pos.x, z0 = g.player.pos.z;
        PlanCounts elsewhere = PlanCounts.NONE, inGeneration = PlanCounts.NONE, inAhead = PlanCounts.NONE;
        long most = 0;
        int queue = 0;
        for (int f = 1; f <= seconds * SECOND; f++) {
            if (f == SECOND + 1) {
                g.inTicks = inGeneration = inAhead = elsewhere = PlanCounts.NONE;
                most = 0;
            }
            float gone = pace * f / SECOND;
            PlanCounts before = g.world.urban.planned();
            HeadlessCityFrame.play(g, x0 + way.x(gone), CRUISE_Y, z0 + way.z(gone));
            PlanCounts played = g.world.urban.planned();
            HeadlessCityFrame.stream(g);
            PlanCounts streamed = g.world.urban.planned();
            HeadlessCityFrame.lookAhead(g);
            PlanCounts planned = g.world.urban.planned().since(streamed);
            elsewhere = elsewhere.plus(played.since(before));
            inGeneration = inGeneration.plus(streamed.since(played));
            inAhead = inAhead.plus(planned);
            most = Math.max(most, streamed.since(played).buildings());
            queue = Math.max(queue, g.plansQueuedAhead());
        }
        assertEquals(0, g.streaming.ahead.failures(), label + ": every unit could be planned");
        String what = label + " " + pace + " blocks/s, render distance " + renderDistance + ": step " + elsewhere
                + " generation " + inGeneration + " ahead " + inAhead + " longest queue " + queue;
        System.out.println("[look-ahead] " + what);
        assertEquals(PlanCounts.NONE, g.inTicks, "no slow or medium tick plans anything, " + what);
        assertEquals(PlanCounts.NONE, elsewhere, "nor does the rest of the step, " + what);
        assertTrue(most <= 2, "a frame's chunks planned " + most + " buildings, " + what);
        if (renderDistance <= 6) { assertEquals(PlanCounts.NONE, inGeneration, "the chunks find every plan made, " + what); }
        assertTrue(inAhead.buildings() > 30 && inAhead.sites() > 0, "the way was unseen: " + what);
        RuntimeBudgetSnapshot snap = RuntimeBudgetSnapshot.capture(g);
        assertTrue(snap.withinHardLimits(), snap.occupancySummary());
    }

    // ---- the same world ----------------------------------------------------------------------

    @Test
    void aJourneyPlannedAheadEndsInTheWorldOfOneThatWasNot(@TempDir Path dir) throws Exception {
        // Flown fast with corners, out and back over dropped plans, and walked past people.
        twins(dir, "flight", 0, 0, CRUISE_Y, PlayerMovementSystem.FLY_FAST_SPEED, Way.turning(384), 90);
        twins(dir, "return", -200, 700, CRUISE_Y, PlayerMovementSystem.FLY_FAST_SPEED, Way.outAndBack(900), 90);
        twins(dir, "walk", 720, -1024, STREET_Y, PlayerMovementSystem.WALK_SPEED, Way.straight(1, 0), 60);
    }

    private static void twins(Path dir, String label, float dx, float dz, float y, float pace, Way way, int seconds) throws Exception {
        Game planned = city(new Game(), SEED, GameMode.CREATIVE), plain = city(new Game(), SEED, GameMode.CREATIVE);
        float x0 = dx == 0 ? planned.player.pos.x : dx, z0 = dz == 0 ? planned.player.pos.z : dz;
        List<String> withAhead = new ArrayList<>(), without = new ArrayList<>();
        for (int f = 1; f <= seconds * SECOND; f++) {
            float gone = pace * f / SECOND, x = x0 + way.x(gone), z = z0 + way.z(gone);
            HeadlessCityFrame.frame(planned, x, y, z);
            HeadlessCityFrame.play(plain, x, y, z);
            HeadlessCityFrame.stream(plain);
            if (f % (10 * SECOND) == 1) {
                note(planned, withAhead);
                note(plain, without);
                assertEquals(without, withAhead, label + ": who is where after " + f / SECOND + " s");
            }
        }
        assertEquals(planned.world.loadedCount(), plain.world.loadedCount());
        Path a = dir.resolve(label + "-ahead.sav"), b = dir.resolve(label + "-plain.sav");
        assertTrue(SaveSystem.save(planned, a) && SaveSystem.save(plain, b));
        assertEquals(-1, Arrays.mismatch(SaveSeal.withoutSummary(Files.readAllBytes(a)), SaveSeal.withoutSummary(Files.readAllBytes(b))),
                label + ": the two saves are identical");
        assertTrue(without.size() > 10, label + " met somebody: " + without.size());
    }

    /** Everybody the ticks brought in, in order, with where they are. */
    private static void note(Game g, List<String> notes) {
        for (Settlement s : g.world.settlements.values()) { notes.add("site " + s.id + " " + s.discovered); }
        for (UrbanEncounterDirector.Resident r : g.entities.encounters.residents()) {
            notes.add("encounter " + r.id + " " + r.active() + " " + r.x + " " + r.y + " " + r.z + " " + r.health);
        }
        for (Npc n : g.entities.npcs) { notes.add(n.name + " " + n.pos + " " + n.health); }
        g.entities.creatures.forEach(c -> notes.add(c.type + " " + c.pos + " " + c.health));
        notes.add("chunks " + g.world.loadedCount());
    }

    /** Every kind of plan, built ahead in the queue's order with evictions, against a world that plans it on demand. */
    @Test
    void whatIsPlannedAheadIsWhatWouldBePlannedOnDemand() {
        Game g = city(new Game(), 7L, GameMode.CREATIVE);
        float x0 = g.player.pos.x, z0 = g.player.pos.z;
        for (int f = 0; f < 70 * SECOND; f++) {
            float gone = PlayerMovementSystem.FLY_FAST_SPEED * f / SECOND;
            HeadlessCityFrame.frame(g, x0 + gone, CRUISE_Y, z0 - gone / 2);
        }
        World fresh = new World(7L, WorldKind.CITY);
        UrbanWorldState ahead = g.world.urban, onDemand = fresh.urban;
        PlanCounts before = ahead.planned();
        int rx = StreetNetwork.regionOf((int) Math.floor(g.player.pos.x)), rz = StreetNetwork.regionOf((int) Math.floor(g.player.pos.z));
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = 1; dx >= -1; dx--) {
                for (ParcelPlan p : ahead.regionPlan(rx + dx, rz + dz).parcels()) {
                    assertEquals(onDemand.buildingAt(p.x0(), p.z0()), ahead.buildingAt(p.x0(), p.z0()));
                    assertEquals(EncounterAnchors.forParcel(fresh, p), EncounterAnchors.forParcel(g.world, p));
                }
                SurvivorSites a = ahead.sites(rx + dx, rz + dz), b = onDemand.sites(rx + dx, rz + dz);
                assertEquals(b.sites(), a.sites());
                assertEquals(b.compounds(), a.compounds());
                assertEquals(onDemand.ecology(rx + dx, rz + dz).slots(), ahead.ecology(rx + dx, rz + dz).slots());
                assertEquals(EncounterAnchors.forStation(fresh, rx + dx, rz + dz), EncounterAnchors.forStation(g.world, rx + dx, rz + dz));
            }
        }
        long planned = onDemand.planned().buildings(), again = ahead.planned().since(before).buildings();
        assertTrue(planned - again > 100, "a good part of these was planned ahead: all but " + again + " of " + planned);
    }

    // ---- when nothing is to be done ----------------------------------------------------------

    @Test
    void aPlayerWhoStandsCostsNothingOnceTheSurroundingsArePlanned() {
        Game g = city(new Game(), SEED, GameMode.SURVIVAL);
        assertEquals(0, g.plansQueuedAhead(), "nothing is planned ahead before the first frame");
        int frames = 0;
        do {
            HeadlessCityFrame.lookAhead(g);
            frames++;
        } while (g.plansQueuedAhead() > 0 && frames < 2_000);
        assertEquals(0, g.plansQueuedAhead(), "the surroundings are planned in the end");
        for (int i = 0; i < 100; i++) { HeadlessCityFrame.lookAhead(g); }
        PlanCounts before = g.world.urban.planned();
        assertTrue(before.sites() >= 1 && before.budgets() >= 1, before.toString());
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId(), bytes = 0;
        for (int i = -5_000; i < 30_000; i++) {
            if (i == 0) { bytes = bean.getThreadAllocatedBytes(thread); }
            HeadlessCityFrame.lookAhead(g);
        }
        bytes = bean.getThreadAllocatedBytes(thread) - bytes;
        assertEquals(before, g.world.urban.planned());
        assertTrue(bytes < 4_096, "30,000 idle frames allocated " + bytes + " bytes");
    }

    @Test
    void lookingAtTheSurroundingsAgainIsCheap() {
        Game g = city(new Game(), SEED, GameMode.CREATIVE);
        float x = g.player.pos.x, z = g.player.pos.z;
        // Back and forth over the same few chunk borders until everything round them is planned.
        for (int i = 0; i < 2_000; i++) { step(g, x, z, i); }
        PlanCounts before = g.world.urban.planned();
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId(), bytes = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 2_000; i++) { step(g, x, z, i); }
        bytes = (bean.getThreadAllocatedBytes(thread) - bytes) / 2_000;
        assertEquals(before, g.world.urban.planned(), "every frame looked and found it planned");
        System.out.println("[look-ahead] a look at planned surroundings allocates " + bytes + " bytes");
        assertTrue(bytes < 64_000, "a look allocated " + bytes + " bytes");
    }

    private static void step(Game g, float x, float z, int i) {
        g.player.pos.set(x + 16 * (i & 1), CRUISE_Y, z);
        HeadlessCityFrame.lookAhead(g);
    }

    // ---- what may go wrong -------------------------------------------------------------------

    @Test
    void aPlanThatFailsAheadDoesNotEndTheGame() {
        Game g = city(new Game(), SEED, GameMode.CREATIVE);
        int[] tried = {0};
        g.streaming.lookAhead();
        LookAhead.Kind broken = new LookAhead.Kind() {
            @Override public boolean ready(long key) { return false; }
            @Override public boolean plan(long key) {
                tried[0]++;
                throw new IllegalStateException("no valid building in finite fallback");
            }
        };
        g.streaming.ahead.begin(List.of((window, queue) -> queue.offer(broken, 1, 0, 0)));
        float x = g.player.pos.x, z = g.player.pos.z;
        for (int f = 0; f < 20 * SECOND; f++) { HeadlessCityFrame.frame(g, x + f / 10f, CRUISE_Y, z); }
        assertEquals(1, tried[0], "tried once and left to whoever needs it");
        assertSame(Game.AppState.PLAYING, g.appState);
        assertEquals(0, g.plansQueuedAhead());
    }

    @Test
    void aNewWorldALoadATeleportAndTheTitleLetTheOldWayGo(@TempDir Path dir) {
        Game g = new Game();
        g.streaming.ahead = oneUnitAFrame();
        city(g, SEED, GameMode.CREATIVE);
        HeadlessCityFrame.lookAhead(g);
        HeadlessCityFrame.lookAhead(g);
        HeadlessCityFrame.lookAhead(g);
        assertTrue(g.plansQueuedAhead() > 0, "there is a way ahead");
        RuntimeBudgetSnapshot snap = RuntimeBudgetSnapshot.capture(g);
        assertEquals(g.plansQueuedAhead(), snap.plansAhead());
        assertTrue(snap.occupancySummary().contains(" plansAhead=" + snap.plansAhead() + " "), snap.occupancySummary());
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains(" plansAhead=" + LookAhead.MAX_QUEUED + " "));

        g.player.pos.set(9_000, CRUISE_Y, 9_000);
        PlanCounts before = g.world.urban.planned();
        for (int i = 0; i < 400; i++) { HeadlessCityFrame.lookAhead(g); }
        assertTrue(g.world.urban.planned().since(before).buildings() > 30, "it plans where the player is now");

        assertTrue(SaveSystem.save(g, dir.resolve("city.sav")));
        g.player.pos.set(-9_000, CRUISE_Y, 9_000);
        for (int i = 0; i < 6; i++) { HeadlessCityFrame.lookAhead(g); }
        assertTrue(g.plansQueuedAhead() > 0);
        assertTrue(SaveSystem.load(g, dir.resolve("city.sav")));
        assertEquals(0, g.plansQueuedAhead(), "a load drops the way of the world it replaces");
        before = g.world.urban.planned();
        HeadlessCityFrame.lookAhead(g);
        assertTrue(g.world.urban.planned().since(before).buildings() + g.plansQueuedAhead() > 0, "and starts on its own");

        for (int i = 0; i < 6; i++) { HeadlessCityFrame.lookAhead(g); }
        assertTrue(g.plansQueuedAhead() > 0);
        g.newWorld(SEED, true, WorldKind.WILDERNESS, GameMode.CREATIVE);
        assertEquals(0, g.plansQueuedAhead());
        int settlements = g.world.settlements.size();
        for (int i = 0; i < 60; i++) {
            g.player.pos.x += 40;
            HeadlessCityFrame.lookAhead(g);
        }
        assertEquals(0, g.plansQueuedAhead(), "the wilderness has nothing to plan ahead");
        assertEquals(settlements, g.world.settlements.size(), "least of all its settlements, which are state");
        assertFalse(g.world.isUrban());
    }
}
