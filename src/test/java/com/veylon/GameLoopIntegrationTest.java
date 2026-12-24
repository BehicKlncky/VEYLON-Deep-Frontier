package com.veylon;

import com.veylon.combat.ProjectileLethality;
import com.veylon.entity.Affliction;
import com.veylon.entity.GameMode;
import com.veylon.entity.Npc;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.save.SaveSystem;
import com.veylon.simulation.SimulationScheduler;
import com.veylon.util.AppPaths;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.UrbanRevision;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The layered tick loop and world lifecycle, which every other system rides on.
 *
 * <p>Individual systems are covered by their own suites; what is exercised here
 * is the wiring between them — that the scheduler keeps its three cadences under
 * uneven frame times, that a stall cannot spiral, and that starting a new world
 * genuinely clears the previous one instead of leaking state into it.
 */
class GameLoopIntegrationTest {

    /** Records which bucket fired, in order, so cadence and ordering are both visible. */
    private static final class TickRecorder implements SimulationScheduler.Ticks {
        final List<String> order = new ArrayList<>();
        int fast;
        int medium;
        int slow;

        @Override
        public void fastTick(float dt) {
            fast++;
            order.add("fast");
        }

        @Override
        public void mediumTick(float dt) {
            medium++;
            order.add("medium");
        }

        @Override
        public void slowTick(float dt) {
            slow++;
            order.add("slow");
        }
    }

    // ------------------------------------------------------------------
    // Tick cadence
    // ------------------------------------------------------------------

    @Test
    void eachBucketRunsAtItsOwnAdvertisedRate() {
        SimulationScheduler scheduler = new SimulationScheduler();
        TickRecorder ticks = new TickRecorder();

        // 10 simulated seconds of steady 60 FPS frames.
        for (int frame = 0; frame < 600; frame++) {
            scheduler.update(1.0 / 60.0, ticks);
        }

        // FAST_DT is 1/20s, so 10s is 200 fast ticks; allow one frame of slack
        // for accumulator phase at the boundary.
        assertEquals(200, ticks.fast, 1,
                "fast bucket runs at 20 Hz");
        assertEquals(20, ticks.medium, 1,
                "medium bucket runs at 2 Hz");
        assertEquals(1, ticks.slow, 1,
                "slow bucket runs once per 10 s");
    }

    @Test
    void mediumAndSlowBucketsNeverRunWithoutAFastTickInTheSameUpdate() {
        SimulationScheduler scheduler = new SimulationScheduler();
        TickRecorder ticks = new TickRecorder();
        for (int frame = 0; frame < 1200; frame++) {
            scheduler.update(1.0 / 60.0, ticks);
        }

        // The scheduler drains the fast bucket before considering the slower
        // ones, so entity/needs state is always current when the coarser
        // simulation systems read it.
        int seenFast = 0;
        for (String bucket : ticks.order) {
            switch (bucket) {
                case "fast" -> seenFast++;
                case "medium", "slow" -> assertTrue(seenFast > 0,
                        "a coarse tick ran before any fast tick had advanced state");
            }
        }
        assertTrue(ticks.slow >= 1, "the 20 s run must reach the slow bucket");
    }

    @Test
    void aLongStallIsClampedSoCatchUpCannotSpiral() {
        SimulationScheduler scheduler = new SimulationScheduler();
        TickRecorder ticks = new TickRecorder();

        // A 30-second stall (window drag, GC pause, breakpoint) must not try to
        // replay 600 fast ticks in one frame.
        scheduler.update(30.0, ticks);

        assertTrue(ticks.fast <= 10,
                "fast catch-up is bounded by the loop guard, was " + ticks.fast);
        // The stall is clamped to 0.25 s of simulated time, which is below the
        // 0.5 s medium and 10 s slow thresholds: a stall advances the world a
        // little rather than teleporting weather, growth and spoilage forward.
        assertEquals(0, ticks.medium, "a single clamped stall cannot reach the medium bucket");
        assertEquals(0, ticks.slow, "a single clamped stall cannot reach the slow bucket");
    }

    @Test
    void repeatedStallsDoNotAccumulateUnboundedBacklog() {
        SimulationScheduler scheduler = new SimulationScheduler();
        TickRecorder ticks = new TickRecorder();
        for (int i = 0; i < 20; i++) {
            scheduler.update(5.0, ticks);
        }
        // Each update is clamped to 0.25 s of simulated time, so 20 stalls can
        // never bank more than 20 * 0.25 s / FAST_DT = 100 fast ticks.
        assertTrue(ticks.fast <= 100,
                "backlog stays bounded across repeated stalls, was " + ticks.fast);
    }

    @Test
    void resetClearsBankedTimeSoANewWorldStartsOnAFreshCadence() {
        SimulationScheduler scheduler = new SimulationScheduler();
        TickRecorder ticks = new TickRecorder();
        scheduler.update(0.24, ticks); // bank time just under the clamp
        scheduler.reset();

        TickRecorder afterReset = new TickRecorder();
        scheduler.update(0.01, afterReset);
        assertEquals(0, afterReset.fast,
                "reset drops banked time instead of firing a burst on the next frame");
    }

    @Test
    void theSchedulerCountsItsTicksAndTimesTheLastOfEach() {
        SimulationScheduler scheduler = new SimulationScheduler();
        TickRecorder ticks = new TickRecorder();
        SimulationScheduler.Ticks slowOnes = new SimulationScheduler.Ticks() {
            @Override public void fastTick(float dt) { ticks.fastTick(dt); }
            @Override public void mediumTick(float dt) { spin(1); ticks.mediumTick(dt); }
            @Override public void slowTick(float dt) { spin(3); ticks.slowTick(dt); }

            private void spin(int millis) {
                for (long began = System.nanoTime(); System.nanoTime() - began < millis * 1_000_000L; ) { Thread.onSpinWait(); }
            }
        };
        for (int i = 0; i < 25 * 60; i++) {
            scheduler.update(1.0 / 60.0, slowOnes);
            assertEquals(ticks.medium, scheduler.mediumTicks(), "a tick is counted in the frame it ran");
            assertEquals(ticks.slow, scheduler.slowTicks());
        }
        assertEquals(2, scheduler.slowTicks());
        assertTrue(scheduler.mediumNanos() >= 1_000_000L, "the last medium tick's own time: " + scheduler.mediumNanos());
        assertTrue(scheduler.slowNanos() >= 3_000_000L, "the last slow tick's own time: " + scheduler.slowNanos());
        scheduler.reset();
        assertEquals(2, scheduler.slowTicks(), "a new world restarts the cadence, not the count");
    }

    // ------------------------------------------------------------------
    // World lifecycle
    // ------------------------------------------------------------------

    @Test
    void newWorldClearsSimulationQueuesAndPlayerActionState() {
        Game game = new Game();
        game.newWorld(4242L, true, WorldKind.WILDERNESS);

        // Dirty every category of cross-world state the reset is meant to clear.
        game.entities.encounters.restored = true;
        game.entities.encounters.lastSpawns = 2;
        game.settlementManager.urbanSites.restored = true;
        game.settlementManager.urbanSites.compoundsRestored = true;
        game.settlementManager.urbanSites.lastSteps = 3;
        game.uiMode = Game.UiMode.INVENTORY;
        game.simPaused = true;
        game.miningProgress = 0.7f;
        game.drawingBow = true;
        game.bowDraw = 0.9f;
        game.swingTimer = 0.5f;
        game.sleeping = true;
        game.openCrate = new com.veylon.item.Inventory(4);
        game.openCratePos = new Vec3i(1, 2, 3);
        game.activeNpc = game.entities.spawnNpc(game.world, "Speaker",
                game.player.pos.x + 2, game.player.pos.y, game.player.pos.z);
        int fx = (int) game.player.pos.x + 3;
        int fz = (int) game.player.pos.z + 3;
        int fy = game.world.surfaceHeight(fx, fz) + 1;
        game.world.setBlock(fx, fy, fz, BlockType.LOG, true);
        game.fire.ignite(game, fx, fy, fz);
        assertTrue(game.fire.count() > 0, "precondition: a fire is burning");
        game.liquidFire.spill(game, fx + 0.5f, fy + 1.5f, fz + 0.5f, 1, 0, true);
        assertTrue(game.liquidFire.count() > 0, "precondition: burning liquid lies on the log");
        game.player.addAffliction(Affliction.BLEEDING, 30f);
        game.entities.spawnCreature(game.world, com.veylon.entity.Creature.CreatureType.WOLF,
                game.player.pos.x + 4, game.player.pos.y, game.player.pos.z);
        assertTrue(game.entities.creatureCount() > 0, "precondition: a creature exists");
        fireMusketUpward(game);
        game.projectiles.lastNpcHitZone = com.veylon.combat.HitZone.TORSO;
        var blown = game.entities.spawnNpc(game.world, "Villager",
                game.player.pos.x + 3, game.player.pos.y, game.player.pos.z);
        game.entities.npcs.remove(blown);
        game.fragments.spawnFromNpc(game, blown, blown.pos.x + 1, blown.pos.y + 1, blown.pos.z, 2.6f);
        game.fragments.settleAll(game);
        game.fragments.spawnFromNpc(game, blown, blown.pos.x + 1, blown.pos.y + 1, blown.pos.z, 2.6f);
        assertTrue(game.fragments.liveCount() > 0 && game.fragments.settledCount() > 0,
                "precondition: severed pieces are flying and lying in the world");
        List<Npc> marked = woundAndMarkForABlast(game);

        var previousWorld = game.world;
        var previousPlayer = game.player;
        game.restoreGameMode(com.veylon.entity.GameMode.CREATIVE, true, true);
        assertTrue(game.creativeMarked() && game.player.abilities.flying(),
                "precondition: outgoing world has persisted Creative state");
        game.restoreCreativeControls(true, true, true);
        assertTrue(game.daylightFrozen() && game.weatherLocked() && game.spawningPaused(),
                "precondition: outgoing world holds every Creative world control");
        game.creativeCatalogScreen.search("iron");
        game.creativeCatalogScreen.showInventory();
        game.targetHit = new com.veylon.world.Raycaster.Hit(fx, fy, fz, 0, 1, 0, 1, BlockType.LOG);
        game.mine(0.01f);
        assertTrue(game.blockActions.creativeBreakRemaining() > 0, "precondition: Creative break timer is active");
        game.newWorld(4242L, true, WorldKind.WILDERNESS);
        assertEquals(0, game.blockActions.creativeBreakRemaining(), "R19: Creative break timing resets with the world");
        assertFalse(game.entities.encounters.restored);
        assertEquals(0, game.entities.encounters.lastSpawns);
        assertEquals(0, game.entities.encounters.size());
        assertFalse(game.settlementManager.urbanSites.restored, "survivor sites are per world (milestone 16)");
        assertFalse(game.settlementManager.urbanSites.compoundsRestored, "compound memories are per world (milestone 17)");
        assertEquals(0, game.settlementManager.urbanSites.lastSteps);
        assertEquals("", game.creativeCatalogScreen.query(),
                "R16: the catalog query does not survive into a new world");
        assertFalse(game.creativeCatalogScreen.inventoryTab() || game.creativeCatalogScreen.searchFocused(),
                "R16: the catalog tab and search focus reset with the world");

        assertFalse(game.world == previousWorld, "a new World instance replaces the old one");
        assertFalse(game.player == previousPlayer, "a new Player replaces the old one");
        assertFalse(game.daylightFrozen() || game.weatherLocked() || game.spawningPaused(),
                "R25: Creative world controls do not survive into a new world");
        assertEquals(com.veylon.entity.GameMode.SURVIVAL, game.gameMode(),
                "R1: existing newWorld callers always start Survival");
        assertFalse(game.creativeMarked(), "R1: the old world's permanent mark cannot leak");
        assertFalse(game.player.abilities.flying(), "R15: new worlds cannot inherit flight");
        assertSame(game, game.world.listener, "the new world reports block changes to Game");
        assertEquals(0, game.fire.count(), "burning blocks do not survive into a new world");
        assertEquals(0, game.liquidFire.count(), "burning liquid does not survive");
        assertEquals(0, game.liquidFire.totalSpills);
        assertEquals(0, game.projectiles.liveCount(), "projectiles do not survive");
        assertNull(game.projectiles.lastNpcHitZone, "the hit-zone diagnostic does not survive");
        assertEquals(0, game.fragments.liveCount(), "flying body pieces do not survive");
        assertEquals(0, game.fragments.settledCount(), "body pieces on the ground do not survive");
        assertEquals(Game.UiMode.NONE, game.uiMode);
        assertNull(game.activeNpc, "the last world's speaker is not kept");
        assertFalse(game.simPaused);
        assertFalse(game.sleeping);
        assertFalse(game.drawingBow);
        assertEquals(0f, game.bowDraw);
        assertEquals(0f, game.miningProgress);
        assertEquals(0f, game.swingTimer);
        assertEquals(0f, game.reloadTimer);
        assertNull(game.targetHit);
        assertTrue(game.player.afflictions.isEmpty(), "a fresh player starts healthy");
        assertEquals(ItemType.ARROW, game.selectedBowAmmo(),
                "ammo selection returns to the default");
        fireMusketUpward(game);
        assertEquals(0, game.projectiles.live.getFirst().shotId,
                "shot identity restarts with the world, like the new NPCs' torso wound records");
        assertNoWoundOrBlastRecordSurvives(game, marked);
    }

    private static void fireMusketUpward(Game game) {
        game.projectiles.fire(game, game.player, true, game.player.pos.x,
                game.player.pos.y + 1.5f, game.player.pos.z, 0, 1, 0,
                com.veylon.combat.WeaponRegistry.byId("musket"), null);
    }

    /**
     * A person one torso hit from death, and one a blast has just killed and
     * marked to be blown apart on the next entity tick: the transient records
     * {@code ProjectileLethality} and {@code ExplosionSystem} leave on an NPC.
     */
    private static List<Npc> woundAndMarkForABlast(Game game) {
        Npc wounded = game.entities.spawnNpc(game.world, "Wounded",
                game.player.pos.x - 3, game.player.pos.y, game.player.pos.z);
        wounded.torsoWounds = ProjectileLethality.LETHAL_TORSO_WOUNDS - 1;
        wounded.lastTorsoShotId = 7;
        Npc blasted = game.entities.spawnNpc(game.world, "Blasted",
                game.player.pos.x, game.player.pos.y, game.player.pos.z - 3);
        blasted.killBy(true);
        blasted.dismemberOnDeath = true;
        blasted.blastX = blasted.pos.x + 1;
        blasted.blastY = blasted.pos.y + 1;
        blasted.blastZ = blasted.pos.z;
        blasted.blastStrength = 3.8f;
        assertTrue(game.entities.npcs.contains(wounded) && game.entities.npcs.contains(blasted),
                "precondition: both are still in the outgoing world");
        return List.of(wounded, blasted);
    }

    /**
     * Neither person comes back, every person the new world holds starts
     * without wounds or a blast record, and the first entity tick blows
     * nobody apart.
     */
    private static void assertNoWoundOrBlastRecordSurvives(Game game, List<Npc> marked) {
        for (Npc n : marked) {
            assertFalse(game.entities.npcs.contains(n), n.name + " does not survive into the next world");
        }
        for (Npc n : game.entities.npcs) {
            assertEquals(0, n.torsoWounds, n.name + " starts without torso wounds");
            assertEquals(-1, n.lastTorsoShotId, n.name + " has been hit by no shot yet");
            assertFalse(n.dismemberOnDeath, n.name + " carries no blast record");
        }
        game.entities.fastTick(game, SimulationScheduler.FAST_DT);
        assertEquals(0, game.fragments.liveCount(), "no old blast record blows anyone apart");
    }

    @Test
    void meleeCooldownDoesNotCarryIntoTheNextWorld() {
        Game game = new Game();
        game.newWorld(7717L, true, WorldKind.WILDERNESS);

        // Land a swing so the melee cooldown is genuinely running, and confirm
        // it is: a second immediate swing must be refused.
        assertTrue(game.performPlayerAttack(wolfInReach(game)),
                "precondition: the first swing lands");
        assertFalse(game.performPlayerAttack(wolfInReach(game)),
                "precondition: the melee cooldown blocks an immediate second swing");

        game.newWorld(7717L, true, WorldKind.WILDERNESS);

        assertTrue(game.performPlayerAttack(wolfInReach(game)),
                "the first swing in a new world must not be eaten by the previous world's cooldown");
    }

    /** A fresh wolf placed one block from the player, inside melee reach. */
    private static com.veylon.entity.Creature wolfInReach(Game game) {
        com.veylon.entity.Creature wolf = game.entities.spawnCreature(game.world,
                com.veylon.entity.Creature.CreatureType.WOLF,
                game.player.pos.x + 1f, game.player.pos.y, game.player.pos.z);
        assertNotNull(wolf, "precondition: a wolf spawns beside the player");
        return wolf;
    }

    @Test
    void twoWorldsFromTheSameSeedAgreeOnSpawnAndTerrain() {
        Game first = new Game();
        first.newWorld(31337L, true, WorldKind.WILDERNESS);
        Game second = new Game();
        second.newWorld(31337L, true, WorldKind.WILDERNESS);

        assertEquals(first.player.pos.x, second.player.pos.x, 1e-4f);
        assertEquals(first.player.pos.y, second.player.pos.y, 1e-4f);
        assertEquals(first.player.pos.z, second.player.pos.z, 1e-4f);
        assertEquals(first.world.kind, second.world.kind);
        for (int dx = -24; dx <= 24; dx += 8) {
            for (int dz = -24; dz <= 24; dz += 8) {
                int x = (int) first.player.pos.x + dx;
                int z = (int) first.player.pos.z + dz;
                assertEquals(first.world.surfaceHeight(x, z), second.world.surfaceHeight(x, z),
                        "surface height differs at " + x + "," + z);
                assertEquals(first.world.biomeAt(x, z), second.world.biomeAt(x, z),
                        "biome differs at " + x + "," + z);
            }
        }
    }

    @Test
    void aSaveLoadCycleThroughTheRealGameLoopKeepsNeedsInventoryAndWorldEdits() {
        Game game = new Game();
        game.newWorld(90210L, true, WorldKind.WILDERNESS);

        // Make the world and the player distinguishable from a fresh start.
        int bx = (int) game.player.pos.x + 2;
        int bz = (int) game.player.pos.z + 2;
        int by = game.world.surfaceHeight(bx, bz) + 1;
        game.world.setBlock(bx, by, bz, BlockType.TORCH, true);
        game.player.inventory.add(ItemType.IRON_PICKAXE, 1);
        game.player.hunger = 61.5f;
        game.player.thirst = 42.25f;
        game.player.addAffliction(Affliction.BLEEDING, 20f);

        // Advance through the production tick entry points, not a bespoke loop.
        for (int i = 0; i < 20; i++) {
            game.fastTick(SimulationScheduler.FAST_DT);
        }
        game.mediumTick(SimulationScheduler.MEDIUM_DT);
        game.slowTick(SimulationScheduler.SLOW_DT);

        float hunger = game.player.hunger;
        float thirst = game.player.thirst;
        int pickaxes = game.player.inventory.count(ItemType.IRON_PICKAXE);
        long seed = game.world.seed;

        Path savePath = AppPaths.dataDirectory().resolve("build/qa/game-loop-integration.dat");
        assertTrue(SaveSystem.save(game, savePath), "save must succeed");

        Game reloaded = new Game();
        assertTrue(SaveSystem.load(reloaded, savePath), "load must succeed");

        assertEquals(seed, reloaded.world.seed, "the world seed round-trips");
        assertEquals(hunger, reloaded.player.hunger, 1e-3f);
        assertEquals(thirst, reloaded.player.thirst, 1e-3f);
        assertEquals(pickaxes, reloaded.player.inventory.count(ItemType.IRON_PICKAXE));
        assertEquals(BlockType.TORCH, reloaded.world.getBlock(bx, by, bz),
                "player block edits survive the round trip");
        assertTrue(reloaded.player.has(Affliction.BLEEDING),
                "active afflictions survive the round trip");
        assertSame(reloaded, reloaded.world.listener,
                "the restored world is wired back to its Game");

        // A loaded world must keep ticking without tripping over restored state.
        for (int i = 0; i < 20; i++) {
            reloaded.fastTick(SimulationScheduler.FAST_DT);
        }
        reloaded.mediumTick(SimulationScheduler.MEDIUM_DT);
        reloaded.slowTick(SimulationScheduler.SLOW_DT);
        assertFalse(reloaded.player.dead, "a healthy restored player survives a second of ticks");
    }

    @Test
    void loadingOverALiveWorldReplacesItRatherThanMerging() {
        Game game = new Game();
        game.newWorld(555L, true, WorldKind.WILDERNESS);
        int markX = (int) game.player.pos.x + 4;
        int markZ = (int) game.player.pos.z + 4;
        int markY = game.world.surfaceHeight(markX, markZ) + 1;
        game.world.setBlock(markX, markY, markZ, BlockType.CRATE, true);
        game.player.inventory.set(0, new ItemStack(ItemType.TORCH, 5));
        blowApart(game);
        game.fragments.settleAll(game);
        int savedPieces = game.fragments.settledCount();
        assertTrue(savedPieces > 0, "precondition: the saved world has pieces lying in it");

        Path savePath = AppPaths.dataDirectory().resolve("build/qa/game-loop-replace.dat");
        assertTrue(SaveSystem.save(game, savePath));

        // A second, different world in the same Game instance, then load back.
        game.newWorld(556L, true, WorldKind.WILDERNESS);
        assertNotNull(game.world);
        game.entities.spawnCreature(game.world, com.veylon.entity.Creature.CreatureType.WOLF,
                game.player.pos.x + 3, game.player.pos.y, game.player.pos.z);
        blowApart(game);
        game.fragments.settleAll(game);
        blowApart(game);
        int sx = (int) game.player.pos.x + 3;
        int sz = (int) game.player.pos.z + 3;
        int sy = game.world.surfaceHeight(sx, sz) + 1;
        game.world.setBlock(sx, sy, sz, BlockType.STONE, true);
        game.liquidFire.spill(game, sx + 0.5f, sy + 1.5f, sz + 0.5f, 1, 0, true);
        assertTrue(game.fragments.liveCount() > 0 && game.liquidFire.count() > 0,
                "precondition: the discarded world has pieces in flight and liquid burning");
        List<Npc> marked = woundAndMarkForABlast(game);

        assertTrue(SaveSystem.load(game, savePath), "loading over a live world must succeed");
        assertEquals(555L, game.world.seed, "the loaded seed replaces the live one");
        assertEquals(BlockType.CRATE, game.world.getBlock(markX, markY, markZ),
                "the loaded world's edits are present");
        assertEquals(0, game.fire.count(), "no simulation queue leaks from the discarded world");
        assertEquals(0, game.liquidFire.count(), "nor does its burning liquid");
        assertEquals(0, game.fragments.liveCount(), "nor its pieces in flight");
        assertEquals(savedPieces, game.fragments.settledCount(),
                "the pieces lying in the world are the save's, not the discarded world's as well");
        assertNoWoundOrBlastRecordSurvives(game, marked);
    }

    @Test
    void theCityAndTheWildernessInheritNothingFromEachOther() {
        // The legacy camp lives partly outside World (the faction's camp
        // position) and the city's state lives inside it; new worlds and loads
        // over a live world, in both directions, must start clean of the other.
        Game game = new Game();
        game.newWorld(777L, true, WorldKind.WILDERNESS);
        assertNotNull(game.faction.campPos, "precondition: the legacy camp is raised");
        assertFalse(game.entities.npcs.isEmpty(), "precondition: the camp has residents");
        Path legacySave = AppPaths.dataDirectory().resolve("build/qa/game-loop-legacy.dat");
        assertTrue(SaveSystem.save(game, legacySave));

        game.newWorld(778L, true, WorldKind.CITY, GameMode.SURVIVAL);
        assertUrbanFoundationOnly(game);
        Path urbanSave = AppPaths.dataDirectory().resolve("build/qa/game-loop-urban.dat");
        assertTrue(SaveSystem.save(game, urbanSave));
        // Door and window state belongs to its world (package 04).
        game.world.fixtures.set(5, 41, 5, com.veylon.world.FixtureStates.LOCK_KEYED);
        game.world.fixtures.transitTimers().put(new com.veylon.util.Vec3i(5, 41, 5), 3f);

        game.newWorld(777L, true, WorldKind.WILDERNESS);
        assertNull(game.world.urban, "the wilderness carries no urban state");
        assertNotNull(game.faction.campPos);
        assertTrue(game.world.fixtures.isEmpty(), "no fixture state carried over");
        assertTrue(game.world.fixtures.transitTimers().isEmpty(), "no residents' doors carried over");

        assertTrue(SaveSystem.load(game, urbanSave), "a city load over a live wilderness");
        assertUrbanFoundationOnly(game);

        assertTrue(SaveSystem.load(game, legacySave), "a wilderness load over a live city");
        assertNull(game.world.urban);
        assertEquals(WorldKind.WILDERNESS, game.world.kind);
        assertNotNull(game.faction.campPos, "the wilderness load raises its own camp again");
    }

    @Test
    void whatASurvivorDiscoveredBelongsToItsOwnWorld() {
        // Milestone 14: stations and hidden cellars found in one world never follow the player.
        Game game = new Game();
        game.newWorld(779L, true, WorldKind.CITY, GameMode.SURVIVAL);
        long station = game.world.urban.segment(true, 0, 0).station().id();
        assertTrue(game.world.urban.discovery.discover(station));
        Path found = AppPaths.dataDirectory().resolve("build/qa/game-loop-discovery.dat");
        assertTrue(SaveSystem.save(game, found));
        game.newWorld(779L, true, WorldKind.CITY, GameMode.SURVIVAL);
        assertEquals(0, game.world.urban.discovery.size(), "a new world has found nothing");
        assertEquals(com.veylon.world.urban.UrbanPlaces.Place.NONE, game.player.place);
        assertTrue(SaveSystem.load(game, found));
        assertTrue(game.world.urban.discovery.discovered(station), "a load brings back its own world's finds");
        game.newWorld(780L, true, WorldKind.CITY, GameMode.SURVIVAL);
        assertFalse(game.world.urban.discovery.discovered(station));
    }

    private static void assertUrbanFoundationOnly(Game game) {
        assertTrue(game.world.isUrban());
        assertEquals(UrbanRevision.ECONOMY_CONTENT, game.world.urban.contentRevision());
        assertNull(game.world.campPos);
        assertNull(game.faction.campPos, "the previous world's camp must not follow the player");
        assertTrue(game.entities.npcs.isEmpty(), "no camp residents carried over");
        assertTrue(game.world.crateContents.isEmpty(), "no camp crates carried over");
        assertTrue(game.world.settlements.isEmpty());
    }

    /** Blows a person apart two blocks from the player, the way a blast death does. */
    private static void blowApart(Game game) {
        Npc n = game.entities.spawnNpc(game.world, "Villager",
                game.player.pos.x + 2, game.player.pos.y, game.player.pos.z);
        game.entities.npcs.remove(n);
        game.fragments.spawnFromNpc(game, n, n.pos.x + 1, n.pos.y + 1, n.pos.z, 2.6f);
    }
}
