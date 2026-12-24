package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.save.SaveSystem;
import com.veylon.simulation.SimulationScheduler;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * One world seed must replay identically, whatever ran before it.
 *
 * <p>{@code Game.newWorld} reseeds every generator that affects simulation
 * outcomes. Before that was complete, thirteen of them kept whatever state the
 * previous world in the same process had left, which made a handful of tests
 * order-dependent and occasionally flaky.
 *
 * <p>These tests guard the contract rather than any particular sequence: the
 * first proves no simulation RNG is left unseeded, and the rest prove that two
 * worlds built from one seed agree even when a different world ran in between.
 */
class WorldSeedDeterminismTest {

    @Test
    void everySimulationRandomIsSeededByNewWorld() {
        Game a = new Game();
        a.newWorld(12345L, true, WorldKind.WILDERNESS);
        Game b = new Game();
        b.newWorld(12345L, true, WorldKind.WILDERNESS);

        // Burn a different world through the second instance's generators, then
        // rebuild the original seed. Anything still unseeded will have diverged.
        b.newWorld(999L, true, WorldKind.WILDERNESS);
        b.newWorld(12345L, true, WorldKind.WILDERNESS);

        List<String> diverged = new ArrayList<>();
        Map<String, Random> fresh = SimulationStreams.of(a), reused = SimulationStreams.of(b);
        assertEquals(fresh.keySet(), reused.keySet());
        assertTrue(fresh.containsKey("player.rng") && fresh.size() > 10, fresh.keySet()::toString);
        fresh.forEach((name, stream) -> {
            // Same seed state produces the same next value.
            if (stream.nextLong() != reused.get(name).nextLong()) {
                diverged.add(name);
            }
        });
        if (!diverged.isEmpty()) {
            fail("these generators are not reseeded by newWorld, so a world seed "
                    + "does not replay identically: " + diverged);
        }
    }

    @Test
    void aWorldReplaysIdenticallyAfterADifferentWorldRanInTheSameProcess() {
        String first = simulate(20260716L, null);
        String afterOtherWorld = simulate(20260716L, 4242L);
        assertEquals(first, afterOtherWorld,
                "a world seed must not inherit RNG state from a previous world");
    }

    @Test
    void theCityReplaysIdenticallyAfterAWildernessWorldRanInTheSameProcess() {
        // The city takes the same reset and reseed as every world and adds no random stream of its
        // own that could carry state across: its plans are pure derivations, not streams (decision
        // D-38).
        WorldKind city = WorldKind.CITY;
        String first = simulate(20260716L, null, city);
        String afterWilderness = simulate(20260716L, 20260716L, city);
        assertEquals(first, afterWilderness,
                "the city must not inherit RNG state from a wilderness world before it");
        assertNotEquals(first, simulate(20260716L, null, WorldKind.WILDERNESS),
                "the fingerprint must see which kind of world was built");
    }

    @Test
    void aSavedCampKeepsTheSameHoursWhateverWasPlayedBefore(@TempDir Path directory) {
        Path save = directory.resolve("camp.sav");
        Game saved = new Game();
        saved.newWorld(20260716L, true, WorldKind.WILDERNESS);
        saved.world.campfireFuel.put(saved.faction.campPos, 10f); // so the fire's upkeep shows
        assertTrue(SaveSystem.save(saved, save));

        // Leave another world with a meal and the fire's upkeep due soon and a stage being built.
        Game used = new Game();
        used.newWorld(4242L, true, WorldKind.WILDERNESS);
        used.faction.trust = 50;
        used.faction.woodStock = 20;
        for (int second = 0; second < 50; second++) {
            used.faction.slowTick(used, 1f);
        }
        assertEquals(1, used.faction.upgradeStage, "precondition: the camp built its first stage");
        assertTrue(used.faction.buildTimer > 0, "precondition: and still works on it");

        Game fresh = new Game();
        assertTrue(SaveSystem.load(fresh, save));
        assertTrue(SaveSystem.load(used, save));
        List<String> expected = campHours(fresh);
        assertTrue(expected.stream().distinct().count() >= 3,
                "precondition: a meal and the fire's upkeep fall into the time compared");
        assertEquals(expected, campHours(used), "a load must not inherit the camp timers of another world");
    }

    /** The camp's stocks, fire and building time over the next 100 seconds, one entry a second. */
    private static List<String> campHours(Game game) {
        List<String> hours = new ArrayList<>();
        for (int second = 0; second < 100; second++) {
            game.faction.slowTick(game, 1f);
            hours.add("food=" + game.faction.foodStock + " wood=" + game.faction.woodStock
                    + " fuel=" + game.world.campfireFuel.get(game.faction.campPos)
                    + " building=" + game.faction.buildTimer);
        }
        return hours;
    }

    @Test
    void differentSeedsStillProduceDifferentWorlds() {
        // Guards against "fixed" meaning "constant": seeding must not collapse
        // every world onto the same outcome.
        String a = simulate(11111L, null);
        String b = simulate(22222L, null);
        assertNotEquals(a, b, "distinct seeds must still diverge");
    }

    /**
     * Builds a world (optionally after burning a different one through the same
     * Game instance), ticks it, and fingerprints the simulation state that
     * randomness feeds into.
     */
    private static String simulate(long seed, Long warmupSeed) {
        return simulate(seed, warmupSeed, WorldKind.WILDERNESS);
    }

    /** As above, building the measured world as {@code kind}; the warm-up is the wilderness. */
    private static String simulate(long seed, Long warmupSeed, WorldKind kind) {
        Game game = new Game();
        if (warmupSeed != null) {
            game.newWorld(warmupSeed, true, WorldKind.WILDERNESS);
            for (int i = 0; i < 40; i++) {
                game.fastTick(SimulationScheduler.FAST_DT);
            }
            game.mediumTick(SimulationScheduler.MEDIUM_DT);
            game.slowTick(SimulationScheduler.SLOW_DT);
        }
        game.newWorld(seed, true, kind, GameMode.SURVIVAL);
        for (int i = 0; i < 60; i++) {
            game.fastTick(SimulationScheduler.FAST_DT);
        }
        for (int i = 0; i < 4; i++) {
            game.mediumTick(SimulationScheduler.MEDIUM_DT);
        }
        game.slowTick(SimulationScheduler.SLOW_DT);

        return "weather=" + game.weather.current + "/" + game.weather.next
                + " changeTimer=" + Math.round(game.weather.changeTimer * 100)
                + " strikes=" + game.weather.lightningStrikes
                + " creatures=" + game.entities.creatureCount()
                + " npcs=" + game.entities.npcCount()
                + " fires=" + game.fire.count()
                + " ignitions=" + game.fire.totalIgnitions
                + " events=" + game.events.totalEventsTriggered
                + " active=" + game.events.active.size()
                + " growth=" + game.plants.growthEvents
                + " moisture=" + Math.round(game.plants.lastAvgMoisture * 10000)
                + " water=" + game.water.cellsProcessed
                + " trust=" + Math.round(game.faction.trust * 100);
    }

    @Test
    void theFingerprintActuallyObservesSomething() {
        // A determinism test that compares two empty strings proves nothing.
        String s = simulate(777L, null);
        assertTrue(s.contains("weather=") && s.contains("moisture="),
                "fingerprint must sample real simulation state");
        assertTrue(s.length() > 80, "fingerprint is suspiciously short: " + s);
    }
}
