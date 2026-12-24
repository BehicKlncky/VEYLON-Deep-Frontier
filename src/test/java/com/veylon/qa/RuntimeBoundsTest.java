package com.veylon.qa;

import com.sun.management.ThreadMXBean;
import com.veylon.Game;
import com.veylon.ai.Pathfinder;
import com.veylon.combat.ExplosionSystem;
import com.veylon.combat.ProjectileSystem;
import com.veylon.combat.WeaponDefinition;
import com.veylon.combat.WeaponRegistry;
import com.veylon.combat.WorldNoise;
import com.veylon.engine.ParticleSystem;
import com.veylon.entity.BodyFragment;
import com.veylon.entity.BodyFragmentConstants;
import com.veylon.entity.BodyFragmentSystem;
import com.veylon.entity.Creature;
import com.veylon.entity.Npc;
import com.veylon.entity.RagdollConstants;
import com.veylon.item.ItemType;
import com.veylon.settlement.CounterattackDirector;
import com.veylon.settlement.HumanFaction;
import com.veylon.settlement.NpcArchetype;
import com.veylon.settlement.Settlement;
import com.veylon.settlement.SettlementManager;
import com.veylon.settlement.SettlementPlanner;
import com.veylon.settlement.SettlementType;
import com.veylon.simulation.FireSystem;
import com.veylon.simulation.LiquidFireConstants;
import com.veylon.simulation.SimulationScheduler;
import com.veylon.simulation.WeatherSystem;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.Chunk;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Long-running release QA for every persistent or high-churn bounded collection. */
class RuntimeBoundsTest {

    private static final long[] REQUIRED_SEEDS = {
            1L, 42L, 999L, -1234567L, 20260716L, 987654321L
    };
    /** {@code RagdollAllocationTest}'s allowance for the per-frame body step. */
    private static final long FRAGMENT_BYTES_PER_FRAME_ALLOWANCE = 4_096;

    @Test
    void allRequiredSeedsKeepPendingGenerationBoundedAcrossNegativeAndReversedChunkOrder() {
        List<int[]> forward = new ArrayList<>();
        for (int cx = -5; cx <= -1; cx++) {
            for (int cz = -4; cz <= 0; cz++) {
                forward.add(new int[]{cx, cz});
            }
        }
        List<int[]> reverse = new ArrayList<>(forward);
        Collections.reverse(reverse);

        for (long seed : REQUIRED_SEEDS) {
            World a = generate(seed, forward);
            World b = generate(seed, reverse);

            assertEquals(forward.size(), a.loadedCount(), "forward loaded count, seed " + seed);
            assertEquals(forward.size(), b.loadedCount(), "reverse loaded count, seed " + seed);
            assertPendingFrontierBound(a, seed, "forward");
            assertPendingFrontierBound(b, seed, "reverse");
            assertEquals(a.pendingGenerationChunkCount(), b.pendingGenerationChunkCount(),
                    "generation order cannot create extra pending chunks, seed " + seed);
            assertEquals(a.pendingGenerationEditCount(), b.pendingGenerationEditCount(),
                    "generation order cannot create extra pending edits, seed " + seed);
            assertSettlementRegistrationIsIdempotent(a, forward, seed);
            assertSettlementRegistrationIsIdempotent(b, reverse, seed);
        }
    }

    @Test
    void highChurnRuntimeCollectionsHitTheirCapsThenExpireWithoutGrowth() {
        Game game = new Game();
        game.newWorld(20260716L, true, WorldKind.WILDERNESS);
        game.entities.creatures.clear();
        game.entities.npcs.clear();
        game.noise.reset();
        game.projectiles.reset();
        game.fire.reset();
        game.liquidFire.reset();
        game.particles.count = 0;

        stressNoise(game);
        stressParticles(game);
        stressProjectiles(game);
        stressFire(game);
        stressLiquidFire(game);
        stressFusesAndChains(game);
        stressBodyFragments(game);
        stressMissions(game);

        RuntimeBudgetSnapshot peak = RuntimeBudgetSnapshot.capture(game);
        assertTrue(peak.withinHardLimits(), RuntimeBudgetSnapshot.hardLimitSummary());

        int pendingChunks = peak.pendingGenerationChunks();
        int pendingEdits = peak.pendingGenerationEdits();
        for (int tick = 0; tick < 3_200; tick++) {
            game.noise.update(0.05f);
            game.projectiles.update(game, 0.05f);
            game.particles.update(0.05f, game.world);
            game.explosions.tickFuses(game, 0.05f);
            game.fire.mediumTick(game, 0.05f);
            game.liquidFire.mediumTick(game, 0.05f);
            game.settlementManager.fastTick(game, 0.05f);
            game.fragments.update(game, 0.05f);
            assertTrue(RuntimeBudgetSnapshot.capture(game).withinHardLimits(),
                    "runtime ceiling exceeded at stress tick " + tick);
            assertFragmentCaps(game);
        }

        RuntimeBudgetSnapshot settled = RuntimeBudgetSnapshot.capture(game);
        assertEquals(0, settled.liveProjectiles(), "short-lived projectiles are reclaimed");
        assertEquals(0, settled.stuckArrows(), "expired recoverable arrows are reclaimed");
        assertEquals(0, settled.noiseEvents(), "perception events expire");
        assertEquals(0, settled.kegFuses(), "resolved/removed kegs leave no stale fuse state");
        assertEquals(0, settled.kegFuseAttributions(),
                "resolved/removed kegs leave no stale source attribution");
        assertEquals(0, settled.fires(), "burned-out cells leave no fire state");
        assertEquals(0, settled.liquidFirePatches(), "spilled liquid burns out");
        assertEquals(0, settled.particles(), "visual effects expire");
        assertEquals(0, settled.counterattackMissions(), "resolved missions clean up");
        assertEquals(0, settled.dormantCounterattackers(), "mission cleanup releases dormant capacity");
        assertEquals(pendingChunks, settled.pendingGenerationChunks(),
                "simulation without chunk generation cannot grow the pending frontier");
        assertEquals(pendingEdits, settled.pendingGenerationEdits(),
                "simulation without chunk generation cannot grow pending edits");
        assertEquals(0, game.fragments.liveCount(), "flying body pieces settle");
        game.entities.tickWorldDetritus(game, 0.05f);
        assertEquals(BodyFragmentConstants.MAX_ANCHORED_REMAINS, game.fragments.settledCount(),
                "body pieces left far behind the player are reclaimed, except the torsos "
                        + "that still carry a harvest record");
        for (BodyFragment f : game.fragments.settled) {
            assertTrue(f.harvest != null && game.entities.carcasses.contains(f.harvest),
                    "every piece kept is a torso whose carcass is still in the world");
        }
    }

    /**
     * The most this release's combat can put in the world at once, stepped the
     * way the frame and the medium tick drive it: twelve people blown apart by
     * three scrap-bomb blasts (exactly the live fragment cap), seven fire bombs
     * burning where they broke, and every block fire the fire cap allows.
     * Every ceiling holds on every frame until the pieces have come to rest.
     *
     * <p>The fragment step is measured the way {@code RagdollAllocationTest}
     * measures the body solver, against the same 4 KB/frame allowance, but over
     * real blast trajectories from launch to rest, with the rest of the scene at
     * full load. Only the {@code fragments.update} calls are inside the
     * measurement; settling may grow the settled list, which the allowance
     * covers, and nothing else in a step may allocate.
     */
    @Test
    void blastsMolotovsAndAFullFireCapTogetherStayWithinEveryCap() {
        Game game = flatArena(20260716L);
        float feet = 40.1f;

        // Every block fire the cap allows, on a plank floor away from the rest.
        int admitted = 0;
        for (int x = 290; x < 312; x++) {
            for (int z = 290; z < 300; z++) {
                game.world.setBlock(x, 40, z, BlockType.PLANK, false);
                admitted += game.fire.ignite(game, x, 40, z) ? 1 : 0;
            }
        }
        assertEquals(FireSystem.MAX_ACTIVE_FIRES, admitted, "precondition: the fire cap is full");

        // Seven fire bombs dropped onto bare floor, far enough apart not to meet.
        WeaponDefinition fireBomb = WeaponRegistry.byId("fire_bomb");
        for (int i = 0; i < 7; i++) {
            game.projectiles.fire(game, game.player, true, 293.5f + i * 8, 42f, 340.5f,
                    0, -1, 0, fireBomb, null);
        }
        for (int i = 0; i < 100 && game.projectiles.liveCount() > 0; i++) {
            game.projectiles.update(game, 0.01f);
        }
        assertEquals(7 * LiquidFireConstants.MAX_PATCHES_PER_SPILL, game.liquidFire.count(),
                "precondition: seven full pools are burning");

        // Twelve people in three groups of four, each group caught by one blast.
        int victims = BodyFragmentConstants.MAX_LIVE_FRAGMENTS / 10;
        float[][] ring = {{1.5f, 0}, {-1.5f, 0}, {0, 1.5f}, {0, -1.5f}};
        for (int blast = 0; blast < victims / ring.length; blast++) {
            float bx = 300.5f + blast * 20;
            for (float[] offset : ring) {
                game.entities.spawnNpc(game.world, "QA victim", bx + offset[0], feet,
                        320.5f + offset[1]);
            }
            game.explosions.explode(game, bx, feet + 0.875f, 320.5f, 2.6f, 14f, 0f, true, true);
        }
        game.entities.fastTick(game, SimulationScheduler.FAST_DT);
        assertEquals(0, game.entities.npcCount(), "precondition: every one of them was killed");
        assertEquals(BodyFragmentConstants.MAX_LIVE_FRAGMENTS, game.fragments.liveCount(),
                "precondition: twelve bodies blown apart fill the live fragment cap");
        assertEquals(0, game.ragdolls.liveCount(), "none of them fell whole");
        assertTrue(RuntimeBudgetSnapshot.capture(game).withinHardLimits(),
                RuntimeBudgetSnapshot.hardLimitSummary());

        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        float dt = 1f / 60f;
        int framesPerTick = Math.round(SimulationScheduler.MEDIUM_DT / dt);
        long fragmentBytes = 0;
        int flyingFrames = 0;
        for (int frame = 1; frame <= 12 * 60; frame++) {
            game.projectiles.update(game, dt);
            game.explosions.tickFuses(game, dt);
            game.noise.update(dt);
            game.particles.update(dt, game.world);
            boolean flying = game.fragments.liveCount() > 0;
            long before = bean.getThreadAllocatedBytes(thread);
            game.fragments.update(game, dt);
            long after = bean.getThreadAllocatedBytes(thread);
            if (flying) {
                fragmentBytes += after - before;
                flyingFrames++;
            }
            if (frame % framesPerTick == 0) {
                game.fire.mediumTick(game, SimulationScheduler.MEDIUM_DT);
                game.liquidFire.mediumTick(game, SimulationScheduler.MEDIUM_DT);
            }
            assertTrue(RuntimeBudgetSnapshot.capture(game).withinHardLimits(),
                    "runtime ceiling exceeded at frame " + frame + ": "
                            + RuntimeBudgetSnapshot.capture(game).occupancySummary());
            assertFragmentCaps(game);
            assertTrue(game.ragdolls.liveCount() <= RagdollConstants.MAX_LIVE);
        }

        assertEquals(0, game.fragments.liveCount(), "every piece came to rest");
        assertEquals(BodyFragmentConstants.MAX_LIVE_FRAGMENTS, game.fragments.settledCount(),
                "and lies in the world, under the settled cap");
        long perFrame = fragmentBytes / flyingFrames;
        System.out.println("worst-case fragment allocation: " + perFrame + " bytes/frame over "
                + flyingFrames + " frames in flight");
        assertTrue(perFrame < FRAGMENT_BYTES_PER_FRAME_ALLOWANCE, "the fragment step allocated "
                + perFrame + " bytes/frame, over the " + FRAGMENT_BYTES_PER_FRAME_ALLOWANCE
                + " byte allowance");
    }

    /**
     * Every body the world can hold alight at once — people at the settlement
     * cap and a herd — and every burning death it can remember, each body
     * blown apart into pieces sharing its fire: the flames drawn in a frame
     * never pass their cap, every burning body still shows some, and no
     * residue tracking grows past its own.
     */
    @Test
    void burningCrowdsAndTheirRemainsNeverPassTheFlameCap() {
        Game game = flatArena(20260716L);
        float feet = 40.1f;
        List<com.veylon.entity.Entity> living = new ArrayList<>();
        for (int i = 0; i < SettlementManager.MAX_ACTIVE_NPCS; i++) {
            living.add(game.entities.spawnNpc(game.world, "QA torch", 292.5f + (i % 10) * 3f, feet,
                    292.5f + (i / 10) * 3f));
        }
        Creature.CreatureType[] species = Creature.CreatureType.values();
        for (int i = 0; i < 35; i++) {
            living.add(game.entities.spawnCreature(game.world, species[i % species.length],
                    292.5f + (i % 12) * 3f, feet, 310.5f + (i / 12) * 4f));
        }
        for (com.veylon.entity.Entity e : living) {
            e.maxHealth = e.health = 1_000f;
            game.combustion.ignite(game, e, com.veylon.entity.CombustionSource.DIRECT_HIT, 1f, false, 1,
                    e.pos.x, e.pos.y, e.pos.z);
        }
        game.combustion.fastTick(game, SimulationScheduler.FAST_DT);
        // Thirty-two more burning people blown apart: every residue the system tracks.
        for (int i = 0; i < com.veylon.entity.CombustionConstants.MAX_BURN_RESIDUES; i++) {
            Npc n = game.entities.spawnNpc(game.world, "QA pyre", 326.5f + (i % 8) * 3f, feet, 326.5f + (i / 8) * 3f);
            game.combustion.ignite(game, n, com.veylon.entity.CombustionSource.DIRECT_HIT, 1f, false, 2,
                    n.pos.x, n.pos.y, n.pos.z);
            game.combustion.fastTick(game, SimulationScheduler.FAST_DT);
            game.entities.npcs.remove(n);
            n.killBy(false);
            n.recordBlastDeath(n.pos.x, n.pos.y + 0.5f, n.pos.z + 1.5f, 2.6f);
            game.fragments.spawnFromNpc(game, n, game.fragments.deathPose(n), n.blastX, n.blastY, n.blastZ,
                    n.blastStrength);
        }
        assertEquals(com.veylon.entity.CombustionConstants.MAX_BURN_RESIDUES, game.burnResidues.trackedCount());
        // Forty unaffiliated people exceed the legacy-NPC cap the world keeps; the fire's own limits are what is tested.
        RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
        assertTrue(snapshot.burningBodies() <= snapshot.livingBodies(), snapshot.occupancySummary());
        assertTrue(snapshot.burnResidues() <= com.veylon.entity.CombustionConstants.MAX_BURN_RESIDUES);

        com.veylon.gfx.BodyFlames flames = new com.veylon.gfx.BodyFlames();
        com.veylon.gfx.BodyFireLook look = new com.veylon.gfx.BodyFireLook();
        org.joml.Matrix4f frame = new org.joml.Matrix4f();
        for (int f = 0; f < 60; f++) {
            float bodies = living.size();
            for (BodyFragment piece : game.fragments.live) {
                bodies += piece.burn != null && piece.burn.flame() > 0f ? piece.burnShare : 0f;
            }
            flames.begin(bodies, 1f, 1f);
            int showing = 0;
            for (com.veylon.entity.Entity e : living) {
                com.veylon.gfx.model.ModelPart root = e instanceof Npc n
                        ? com.veylon.gfx.model.BodyPosing.npc(n, f / 60.0, frame)
                        : com.veylon.gfx.model.BodyPosing.creature((Creature) e, f / 60.0, frame);
                com.veylon.entity.BodyFamily family = e instanceof Creature c
                        ? com.veylon.entity.BodyFamily.of(c.type) : com.veylon.entity.BodyFamily.HUMANOID;
                showing += flames.add(com.veylon.gfx.model.FlameAnchors.of(family), root, frame, look.living(e),
                        0, 1f, 12f, 0f, 0f) > 0 ? 1 : 0;
            }
            for (BodyFragment piece : game.fragments.live) {
                com.veylon.gfx.model.ModelPart root = com.veylon.gfx.model.BodyPosing.fragment(piece, frame);
                flames.add(com.veylon.gfx.model.FlameAnchors.of(piece.definition.family), root, frame,
                        look.remains(piece.burn), piece.definition.id + 1, piece.burnShare, 12f, 0f, 0f);
            }
            assertTrue(flames.count <= com.veylon.gfx.BodyFlames.MAX_INSTANCES,
                    "frame " + f + " drew " + flames.count + " flames");
            assertEquals(living.size(), showing, "frame " + f + ": every burning body shows flames");
            game.fragments.update(game, 1f / 60f);
            game.burnResidues.update(game, 1f / 60f);
            assertTrue(game.burnResidues.trackedCount() <= com.veylon.entity.CombustionConstants.MAX_BURN_RESIDUES);
        }
    }

    @Test
    void streamingAcrossManyUrbanRegionsKeepsThePlanCacheAndQueuesBounded() {
        Game game = new Game();
        game.newWorld(20260716L, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        // A diagonal walk through thirty regions, streaming chunks as a player would.
        for (int region = 0; region < 30; region++) {
            int x = region * 256 + 120;
            int z = -region * 256 + 40;
            game.world.ensureChunks(x, z, 1, 100);
            RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
            assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
            assertTrue(snapshot.urbanRegionPlans() <= com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS);
            assertEquals(0, snapshot.pendingGenerationChunks(), "urban slices never queue edits");
        }
        assertEquals(com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS,
                RuntimeBudgetSnapshot.capture(game).urbanRegionPlans(), "the cache filled and stayed at its cap");
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("urbanPlans="));
        assertTrue(RuntimeBudgetSnapshot.capture(game).occupancySummary().contains("urbanPlans=24"));
        assertTrue(game.entities.creatures.isEmpty(), "no surface wildlife spawned on the way");
    }

    @Test
    void buildingPlanCacheEvictsAndRebuildsIdenticallyWithoutGeneratingChunksOrState() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var firstParcel = game.world.urban.regionPlan(0, 0).refuge();
        var first = game.world.urban.buildingAt(firstParcel.x0(), firstParcel.z0());
        int chunks = game.world.loadedCount();
        int plans = 0;
        for (int region = 0; plans <= com.veylon.world.urban.UrbanWorldState.MAX_BUILDING_PLANS; region++) {
            var district = game.world.urban.regionPlan(region, -region);
            for (var parcel : district.parcels()) {
                game.world.urban.buildingAt(parcel.x0(), parcel.z0());
                plans++;
            }
            assertTrue(RuntimeBudgetSnapshot.capture(game).withinHardLimits());
        }
        assertEquals(com.veylon.world.urban.UrbanWorldState.MAX_BUILDING_PLANS,
                RuntimeBudgetSnapshot.capture(game).urbanBuildingPlans());
        assertEquals(first, game.world.urban.buildingAt(firstParcel.x1(), firstParcel.z1()));
        assertEquals(chunks, game.world.loadedCount());
        assertTrue(game.world.changedBlocks.isEmpty());
        assertTrue(game.world.crateContents.isEmpty());
        assertEquals(0, game.world.fixtures.size());
    }

    @Test
    void routeCataloguesAndTransitSegmentsStopAtTheirCaps() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var urban = game.world.urban;
        int chunks = game.world.loadedCount();
        // Pure queries along one candidate avenue and across a row of regions: more segments and
        // catalogues than either cache holds, and no chunk generated on the way.
        for (int i = 0; i < com.veylon.world.urban.UrbanWorldState.MAX_TRANSIT_SEGMENTS + 8; i++) {
            urban.segment(true, 0, i);
            if (i < com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS + 8) { urban.routes(i, 0); }
            RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
            assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        }
        int cap = com.veylon.world.urban.UrbanWorldState.MAX_ROUTE_PLANS;
        assertEquals(cap, RuntimeBudgetSnapshot.capture(game).urbanRoutePlans(), "both caches filled and stayed at their caps");
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("routePlans=" + cap));
        assertTrue(RuntimeBudgetSnapshot.capture(game).occupancySummary().contains("routePlans=" + cap));
        assertEquals(chunks, game.world.loadedCount());
        assertTrue(game.world.changedBlocks.isEmpty());
    }

    @Test
    void survivorSitePlansStopAtTheirCap() {
        // The compounds live in the same site plans, and their claims in the route catalogues.
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var urban = game.world.urban;
        int chunks = game.world.loadedCount();
        // Pure site plans across more regions than the cache holds, generating nothing.
        for (int i = 0; i < com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS + 8; i++) {
            urban.sites(i, -i);
            RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
            assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        }
        assertEquals(com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS,
                RuntimeBudgetSnapshot.capture(game).urbanSitePlans());
        assertEquals(chunks, game.world.loadedCount(), "planning compounds generates no chunk");
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains(
                "sitePlans=" + com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS));
    }

    @Test
    void vehiclePlansStopAtTheirCap() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var urban = game.world.urban;
        int chunks = game.world.loadedCount();
        int cap = com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS;
        // Pure wreck plans across more regions than the cache holds, generating nothing.
        for (int i = 0; i < cap + 8; i++) {
            urban.vehicles(i, -i);
            RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
            assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        }
        assertEquals(cap, RuntimeBudgetSnapshot.capture(game).urbanVehiclePlans());
        assertEquals(chunks, game.world.loadedCount(), "planning wrecks generates no chunk");
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("vehiclePlans=" + cap));
        assertTrue(RuntimeBudgetSnapshot.capture(game).occupancySummary().contains("vehiclePlans=" + cap));
    }

    @Test
    void threatBudgetsStopAtTheirCapAndRebuildIdentically() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var urban = game.world.urban;
        int chunks = game.world.loadedCount();
        int cap = com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS;
        java.util.List<java.util.List<com.veylon.world.urban.EncounterAnchors.Anchor>> first = new ArrayList<>();
        // Every parcel's anchors across more regions than the budget cache holds: pure, generating nothing.
        for (int i = 0; i < cap + 8; i++) {
            for (var parcel : urban.regionPlan(i, 1 - i).parcels()) {
                var anchors = com.veylon.world.urban.EncounterAnchors.forParcel(game.world, parcel);
                if (i == 0) { first.add(anchors); }
            }
            RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
            assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        }
        assertEquals(cap, RuntimeBudgetSnapshot.capture(game).urbanThreatBudgets());
        World fresh = new World(20260731, WorldKind.CITY);
        var parcels = urban.regionPlan(0, 1).parcels();
        for (int p = 0; p < parcels.size(); p++) {
            assertEquals(first.get(p), com.veylon.world.urban.EncounterAnchors.forParcel(game.world, parcels.get(p)),
                    "an evicted budget comes back identical, parcel " + p);
            assertEquals(first.get(p), com.veylon.world.urban.EncounterAnchors.forParcel(fresh, parcels.get(p)),
                    "a cached budget answers as a fresh world does, parcel " + p);
        }
        assertEquals(chunks, game.world.loadedCount(), "planning budgets generates no chunk");
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("threatBudgets=" + cap));
        assertTrue(RuntimeBudgetSnapshot.capture(game).occupancySummary().contains("threatBudgets=" + cap));
    }

    @Test
    void whatIsPlannedAheadStaysInsideItsQueueAndTheCaches() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        int chunks = game.world.loadedCount(), settlements = game.world.settlements.size();
        long[] clock = {0};
        var ahead = new com.veylon.world.LookAhead(() -> clock[0] += com.veylon.world.LookAhead.FRAME_NANOS);
        ahead.begin(java.util.List.of(new com.veylon.world.urban.CityLookAhead(game.world)));
        int longest = 0;
        // Teleports and a dash between them at the widest view, one unit a frame, so the queue stays long.
        for (int i = 0; i < 1_200; i++) {
            int leg = i / 300;
            ahead.frame(leg * 5_000 + 4 * (i % 300), -leg * 700, 11);
            longest = Math.max(longest, ahead.queued());
            assertTrue(ahead.queued() <= com.veylon.world.LookAhead.MAX_QUEUED);
            if (i % 50 == 0) {
                RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
                assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
            }
        }
        assertTrue(longest > 100, "the queue had to hold a view: " + longest);
        assertEquals(0, RuntimeBudgetSnapshot.capture(game).plansAhead(), "the game's own queue has not begun");
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("plansAhead=" + com.veylon.world.LookAhead.MAX_QUEUED));
        assertTrue(RuntimeBudgetSnapshot.capture(game).occupancySummary().contains("plansAhead=0"));
        assertEquals(chunks, game.world.loadedCount(), "planning ahead generates no chunk");
        assertEquals(settlements, game.world.settlements.size(), "registers no site");
        assertEquals(0, game.entities.encounters.size(), "and admits nobody");
        assertTrue(game.world.changedBlocks.isEmpty());
    }

    @Test
    void planFactsStopAtTheCapsOfTheRecordsTheyDescribe() {
        assertEquals(com.veylon.entity.UrbanEncounterDirector.MAX_RECORDS, com.veylon.world.urban.PlanFacts.MAX_ENCOUNTERS);
        assertEquals(com.veylon.settlement.UrbanSiteDirector.MAX_SITES + 2 * com.veylon.world.urban.UrbanMissions.MAX_RECORDS,
                com.veylon.world.urban.PlanFacts.MAX_SITES);
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var facts = game.world.urban.facts;
        int chunks = game.world.loadedCount(), before = facts.size();
        // Storeys and wired cells: the two kinds with small caps, each asked for past its cap.
        List<com.veylon.world.urban.PlanFacts.Storey> storeys = new ArrayList<>();
        List<Long> floors = new ArrayList<>();
        int wired = 0;
        for (var parcel : game.world.urban.regionPlan(0, 0).parcels()) {
            var building = game.world.urban.buildingAt(parcel.x0(), parcel.z0());
            floors.add(building.floors().getFirst().id());
            storeys.add(facts.storey(floors.getLast()));
            assertTrue(storeys.getLast() != null, "a planned storey");
            for (int d = 0; d < 4; d++) {
                assertEquals(building.id(), facts.wiring(game.world, new com.veylon.util.Vec3i(parcel.x0() + d, 42, parcel.z0())));
                wired++;
            }
            assertNull(facts.building(com.veylon.world.urban.UrbanIds.building(parcel.id(), 1)), "no such building");
            RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
            assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        }
        assertTrue(floors.size() > com.veylon.world.urban.UrbanRefuges.MAX_CLAIMS
                && wired > com.veylon.world.urban.UrbanUtilities.MAX_DEVICES);
        int full = before + com.veylon.world.urban.UrbanRefuges.MAX_CLAIMS + com.veylon.world.urban.UrbanUtilities.MAX_DEVICES;
        assertEquals(full, facts.size(), "what names nothing is not kept, and neither kind passes its cap");
        for (int i = 0; i < floors.size(); i++) {
            assertEquals(storeys.get(i), facts.storey(floors.get(i)), "a fact let go comes back identical");
        }
        assertEquals(chunks, game.world.loadedCount(), "facts generate no chunk");
        assertTrue(RuntimeBudgetSnapshot.capture(game).occupancySummary().contains("planFacts=" + full));
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains(
                "planFacts=" + com.veylon.world.urban.PlanFacts.MAX_FACTS));
    }

    @Test
    void fortificationLedgersStopAtTheirCaps() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var f = game.world.urban.fortifications;
        int damaged = com.veylon.world.urban.UrbanFortifications.MAX_DAMAGED;
        // Far from anything generated: the ledger never loads a chunk to remember a cell.
        for (int i = 0; i < damaged; i++) {
            assertTrue(f.damage(BlockType.BARRICADE, new com.veylon.util.Vec3i(100_000 + i, 50, 0), 1f) > 0);
        }
        assertEquals(0f, f.damage(BlockType.BARRICADE, new com.veylon.util.Vec3i(-100_000, 50, 0), 1f),
                "a cell the full ledger cannot remember gives way at once rather than growing it");
        assertEquals(damaged, f.damagedCount());
        int braces = com.veylon.world.urban.UrbanFortifications.MAX_BRACES;
        for (int i = 0; i <= braces; i++) {
            for (int y = 50; y <= 51; y++) {
                assertTrue(game.world.fixtures.set(200_000 + 2 * i, y, 0, com.veylon.world.FixtureStates.LOCK_BARRED));
            }
            boolean set = f.setBrace(game.world, new com.veylon.util.Vec3i(200_000 + 2 * i, 50, 0), 10f);
            assertEquals(i < braces, set, "brace " + i);
        }
        RuntimeBudgetSnapshot full = RuntimeBudgetSnapshot.capture(game);
        assertEquals(damaged, full.damagedBarricades());
        assertEquals(braces, full.doorBraces());
        assertTrue(full.withinHardLimits(), full.occupancySummary());
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("damagedBarricades=" + damaged));
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("braces=" + braces));
        // A brace whose door is no longer barred makes room again.
        for (int y = 50; y <= 51; y++) { game.world.fixtures.remove(200_000, y, 0); }
        assertTrue(f.setBrace(game.world, new com.veylon.util.Vec3i(200_000 + 2 * braces, 50, 0), 10f));
        assertEquals(braces, f.braceCount());
    }

    @Test
    void refugeClaimsStopAtThree() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var refuges = game.world.urban.refuges;
        assertEquals(1, refuges.size(), "the starter refuge is the first claim");
        var neighbour = com.veylon.RefugeWorldArena.neighbour(game);
        refuges.add(com.veylon.world.urban.UrbanIds.floor(neighbour.id(), 1), null, 0);
        refuges.add(com.veylon.world.urban.UrbanIds.floor(neighbour.id(), 2), null, 0);
        assertTrue(refuges.full());
        assertThrows(IllegalStateException.class,
                () -> refuges.add(com.veylon.world.urban.UrbanIds.floor(neighbour.id(), 0), null, 0));
        RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
        assertEquals(com.veylon.world.urban.UrbanRefuges.MAX_CLAIMS, snapshot.refugeClaims());
        assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("refuges=" + com.veylon.world.urban.UrbanRefuges.MAX_CLAIMS));
    }

    @Test
    void theTapLedgerStopsAtItsCapAndAFullOneRunsNoNewBuildingsTaps() {
        com.veylon.Game game = com.veylon.UtilityWorldArena.session(com.veylon.entity.GameMode.SURVIVAL);
        var u = game.world.urban.utilities;
        int cap = com.veylon.world.urban.UrbanUtilities.MAX_TAPPED;
        java.util.Map<Long, Integer> rows = new java.util.HashMap<>();
        for (int i = 0; i < cap; i++) { rows.put(farBuilding(i), 1); }
        u.restore(game.world, rows, java.util.List.of());
        var neighbour = com.veylon.RefugeWorldArena.neighbour(game);
        var tap = com.veylon.UtilityWorldArena.basins(neighbour).getFirst();
        game.player.inventory.clear();
        com.veylon.UtilityWorldArena.giveEmptySkins(game, 1);
        com.veylon.SurvivorWorldArena.standAt(game, tap.target());
        com.veylon.SurvivorWorldArena.pressF(game, tap.position());
        assertEquals(1, game.player.inventory.count(com.veylon.item.ItemType.WATERSKIN_EMPTY),
                "a building the full ledger cannot remember gives no water rather than growing it");
        assertEquals(0, u.drawn(neighbour.id()));
        RuntimeBudgetSnapshot full = RuntimeBudgetSnapshot.capture(game);
        assertEquals(cap, full.tappedBuildings());
        assertTrue(full.withinHardLimits(), full.occupancySummary());
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("tapped=" + cap));
        assertThrows(IllegalArgumentException.class, () -> {
            rows.put(farBuilding(cap), 1);
            u.restore(game.world, rows, java.util.List.of());
        });
    }

    @Test
    void theMissionJournalHoldsFourInHandAndTheRecordsStopAtTheirCap() {
        com.veylon.Game game = com.veylon.SurvivorWorldArena.session(com.veylon.SurvivorWorldArena.SEED,
                com.veylon.entity.GameMode.SURVIVAL);
        var ledger = game.world.urban.missions;
        var kind = com.veylon.world.urban.UrbanMissions.Kind.CLINIC_SUPPLIES;
        for (int i = 0; i < com.veylon.world.urban.UrbanMissions.MAX_ACTIVE; i++) {
            ledger.accept(kind, farBuilding(i), farBuilding(10_000), 0);
        }
        assertFalse(ledger.canAccept(), "four in hand");
        assertThrows(IllegalStateException.class, () -> ledger.accept(kind, farBuilding(99), farBuilding(10_000), 0));
        int cap = com.veylon.world.urban.UrbanMissions.MAX_RECORDS;
        for (int i = 4; i < cap; i++) {
            for (var m : ledger.missions()) {
                if (m.active()) { m.status = com.veylon.world.urban.UrbanMissions.Status.COMPLETED; }
            }
            ledger.accept(kind, farBuilding(i), farBuilding(10_000), 0);
        }
        for (var m : ledger.missions()) { m.status = com.veylon.world.urban.UrbanMissions.Status.FAILED; }
        assertEquals(cap, ledger.missions().size());
        assertFalse(ledger.canAccept(), "a full ledger takes no more missions, whoever offers");
        assertThrows(IllegalStateException.class, () -> ledger.accept(kind, farBuilding(cap), farBuilding(10_000), 0));
        RuntimeBudgetSnapshot full = RuntimeBudgetSnapshot.capture(game);
        assertEquals(cap, full.missionRecords());
        assertTrue(full.withinHardLimits(), full.occupancySummary());
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("urbanMissions=" + cap));
    }

    @Test
    void theDeviceLedgerStopsAtItsCapAndAFullOneTakesNoNewDevice() {
        com.veylon.Game game = com.veylon.UtilityWorldArena.session(com.veylon.entity.GameMode.SURVIVAL);
        var u = game.world.urban.utilities;
        int cap = com.veylon.world.urban.UrbanUtilities.MAX_DEVICES;
        var neighbour = com.veylon.RefugeWorldArena.neighbour(game);
        java.util.List<com.veylon.world.urban.UrbanUtilities.Device> devices = new java.util.ArrayList<>();
        for (int i = 0; i < cap; i++) {
            devices.add(new com.veylon.world.urban.UrbanUtilities.Device(com.veylon.world.urban.UrbanUtilities.Kind.LAMP,
                    new com.veylon.util.Vec3i(200_000 + i, 50, 0), neighbour.id()));
        }
        u.restore(game.world, java.util.Map.of(), devices);
        var room = com.veylon.RefugeWorldArena.piece(neighbour, 1, BlockType.CAMP_BED).target();
        com.veylon.SurvivorWorldArena.standAt(game, room);
        assertEquals("Too many devices are wired up already (" + cap + ")",
                u.placementRefusal(game.world, room.offset(0, 1, 0), BlockType.ELECTRIC_LAMP));
        assertNull(u.add(game.world, room.offset(0, 1, 0), BlockType.ELECTRIC_LAMP), "a full ledger takes no device");
        RuntimeBudgetSnapshot full = RuntimeBudgetSnapshot.capture(game);
        assertEquals(cap, full.utilityDevices());
        assertTrue(full.withinHardLimits(), full.occupancySummary());
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("devices=" + cap));
        devices.add(new com.veylon.world.urban.UrbanUtilities.Device(com.veylon.world.urban.UrbanUtilities.Kind.LAMP,
                new com.veylon.util.Vec3i(300_000, 50, 0), neighbour.id()));
        assertThrows(IllegalArgumentException.class, () -> u.restore(game.world, java.util.Map.of(), devices));
    }

    /** A building id in a far region, distinct for every index; no plan is ever built for it. */
    private static long farBuilding(int i) {
        long district = com.veylon.world.urban.UrbanIds.district(10_000 + i / 100, 10_000);
        return com.veylon.world.urban.UrbanIds.building(com.veylon.world.urban.UrbanIds.parcel(district, i % 100), 0);
    }

    @Test
    void survivorSiteRecordsStopAtTheirCap() {
        Game game = com.veylon.SurvivorWorldArena.session(com.veylon.SurvivorWorldArena.SEED,
                com.veylon.entity.GameMode.SURVIVAL);
        var camp = com.veylon.SurvivorWorldArena.nearest(game, com.veylon.world.urban.SurvivorSites.Kind.CAMP);
        var refuge = com.veylon.SurvivorWorldArena.nearest(game, com.veylon.world.urban.SurvivorSites.Kind.REFUGE);
        // Stand-in records fill the registry to its cap; the next real site is refused, not added.
        for (int i = 0; i < com.veylon.settlement.UrbanSiteDirector.MAX_SITES; i++) {
            game.world.settlements.put(-1L - i, new com.veylon.settlement.UrbanSite(camp));
        }
        assertNull(game.settlementManager.urbanSites.register(game, refuge));
        RuntimeBudgetSnapshot full = RuntimeBudgetSnapshot.capture(game);
        assertEquals(com.veylon.settlement.UrbanSiteDirector.MAX_SITES, full.urbanSiteRecords());
        assertTrue(full.withinHardLimits(), full.occupancySummary());
        game.world.settlements.put(1L, new com.veylon.settlement.UrbanSite(camp));
        assertFalse(RuntimeBudgetSnapshot.capture(game).withinHardLimits(), "a record past the cap is reported");
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("sites=" + com.veylon.settlement.UrbanSiteDirector.MAX_SITES));
    }

    @Test
    void ecologyPlansAndCityCreaturesStopAtTheirCaps() {
        Game game = new Game();
        game.newWorld(20260731, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        var urban = game.world.urban;
        int chunks = game.world.loadedCount();
        // Pure ecology queries across more regions than the cache holds, generating nothing.
        for (int i = 0; i < com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS + 8; i++) {
            urban.ecology(i, -i);
            RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
            assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        }
        assertEquals(com.veylon.world.urban.UrbanWorldState.MAX_REGION_PLANS,
                RuntimeBudgetSnapshot.capture(game).urbanEcologyPlans());
        assertEquals(chunks, game.world.loadedCount());
        String limits = RuntimeBudgetSnapshot.hardLimitSummary();
        assertTrue(limits.contains("aliens=" + com.veylon.entity.UrbanEncounterDirector.MAX_ACTIVE_ALIENS));
        assertTrue(limits.contains("wildlife=" + com.veylon.entity.UrbanEncounterDirector.MAX_ACTIVE_WILDLIFE));
        // Staged bodies past a cap are reported against it.
        for (int i = 0; i <= com.veylon.entity.UrbanEncounterDirector.MAX_ACTIVE_ALIENS; i++) {
            var c = game.entities.spawnCreature(game.world, Creature.CreatureType.VEILMAW, i * 3f, 41, 0);
            c.encounterId = -1 - i;
        }
        RuntimeBudgetSnapshot over = RuntimeBudgetSnapshot.capture(game);
        assertEquals(com.veylon.entity.UrbanEncounterDirector.MAX_ACTIVE_ALIENS + 1, over.activeAliens());
        assertFalse(over.withinHardLimits(), "the snapshot sees a breached alien cap");
    }

    @Test
    void residentsOpeningManyDoorsKeepTheirSwingShutTimersBounded() {
        Game game = new Game();
        game.newWorld(20260716L, true, WorldKind.CITY, com.veylon.entity.GameMode.SURVIVAL);
        game.world.ensureChunks(10, 7, 1, 100);
        int doors = 0;
        for (int x = 0; x < 20; x++) {
            for (int z = 0; z < 15; z++) {
                game.world.setBlock(x, 41, z, com.veylon.world.BlockType.WOOD_DOOR, true);
                game.world.setBlock(x, 42, z, com.veylon.world.BlockType.WOOD_DOOR, true);
                assertTrue(com.veylon.FixtureActions.residentOpens(game, x, 41, z));
                doors++;
            }
        }
        assertEquals(300, doors);
        RuntimeBudgetSnapshot snapshot = RuntimeBudgetSnapshot.capture(game);
        assertTrue(snapshot.withinHardLimits(), snapshot.occupancySummary());
        assertEquals(com.veylon.world.FixtureStates.MAX_TRANSIT, snapshot.residentDoors(),
                "past the cap doors still open, but no further timers are kept");
        assertEquals(600, snapshot.fixtureStates());
        assertTrue(RuntimeBudgetSnapshot.hardLimitSummary().contains("residentDoors="));
    }

    @Test
    void repeatedPathQueriesStayBudgetedAndNeverLoadChunks() {
        Game game = new Game();
        game.newWorld(-1234567L, true, WorldKind.WILDERNESS);
        int loaded = game.world.loadedCount();
        int sx = (int) Math.floor(game.player.pos.x);
        int sy = (int) Math.floor(game.player.pos.y);
        int sz = (int) Math.floor(game.player.pos.z);
        Npc cached = game.entities.spawnNpc(game.world, "Path-cache QA",
                sx + 0.5f, sy, sz + 0.5f);

        int longest = 0;
        for (int i = 0; i < 2_000; i++) {
            int dx = (i % (Pathfinder.MAX_RANGE * 2 + 1)) - Pathfinder.MAX_RANGE;
            int dz = ((i * 37) % (Pathfinder.MAX_RANGE * 2 + 1)) - Pathfinder.MAX_RANGE;
            var path = Pathfinder.find(game.world, sx, sy, sz,
                    sx + dx, sy, sz + dz, Pathfinder.DEFAULT_BUDGET);
            if (path != null) {
                longest = Math.max(longest, path.size());
                assertTrue(path.size() <= Pathfinder.MAX_PATH_NODES);
                cached.path = path;
                assertEquals(path.size(), RuntimeBudgetSnapshot.capture(game).cachedPathNodes(),
                        "repath replaces the one cache instead of appending another route");
            }
        }

        assertTrue(longest > 0, "the stress run must exercise at least one successful path");
        assertTrue(longest <= Pathfinder.MAX_PATH_NODES);
        assertEquals(loaded, game.world.loadedCount(),
                "bounded A* never materializes an unloaded search chunk");
    }

    private static World generate(long seed, List<int[]> chunks) {
        World world = new World(seed, WorldKind.WILDERNESS);
        for (int[] chunk : chunks) {
            world.getOrCreateChunk(chunk[0], chunk[1]);
        }
        return world;
    }

    private static void assertPendingFrontierBound(World world, long seed, String order) {
        // Cross-border decorations reach only the immediate exterior frontier.
        // These proportional limits are deliberately generous enough for a
        // fortress slice but catch permanent/super-linear pending growth.
        assertTrue(world.pendingGenerationChunkCount() <= world.loadedCount() * 4,
                order + " pending chunk frontier grew without bound, seed " + seed);
        assertTrue(world.pendingGenerationEditCount() <= world.loadedCount() * 2_048,
                order + " pending edit frontier grew without bound, seed " + seed);
    }

    private static void assertSettlementRegistrationIsIdempotent(
            World world, List<int[]> chunks, long seed) {
        int registered = world.settlements.size();
        for (int[] chunk : chunks) {
            int rx = SettlementPlanner.regionOfChunk(chunk[0]);
            int rz = SettlementPlanner.regionOfChunk(chunk[1]);
            world.settlementForRegion(rx, rz);
            world.settlementForRegion(rx, rz);
        }
        assertEquals(registered, world.settlements.size(),
                "revisiting planned regions cannot duplicate settlements, seed " + seed);
    }

    private static void stressNoise(Game game) {
        for (int i = 0; i < WorldNoise.MAX_EVENTS * 8; i++) {
            game.noise.emit(game, i, 50, -i, 10, 0.5f,
                    "qa-noise", false, null);
        }
        assertEquals(WorldNoise.MAX_EVENTS, game.noise.count());
    }

    private static void stressParticles(Game game) {
        for (int i = 0; i < ParticleSystem.MAX + 500; i++) {
            game.particles.spawn(ParticleSystem.KIND_DOT, 0, 60, 0,
                    0, 0, 0, 1, 1, 1, 0.1f, 0.2f, 0);
        }
        assertEquals(ParticleSystem.MAX, game.particles.count);
    }

    private static void stressProjectiles(Game game) {
        int x = (int) Math.floor(game.player.pos.x);
        int y = (int) Math.floor(game.player.pos.y) + 1;
        int z = (int) Math.floor(game.player.pos.z);
        for (int dz = -3; dz <= 3; dz++) {
            for (int dy = -2; dy <= 3; dy++) {
                game.world.setBlock(x + 5, y + dy, z + dz, BlockType.STONE, false);
            }
        }
        WeaponDefinition bow = WeaponRegistry.byId("primitive_bow");
        game.projectiles.setRandomSeed(0xB0A11L);
        for (int i = 0; i < ProjectileSystem.MAX_LIVE + 80; i++) {
            game.projectiles.fire(game, game.player, true,
                    x + 0.5f, y + 0.5f, z + 0.5f,
                    1, 0, 0, bow, ItemType.ARROW);
        }
        assertEquals(ProjectileSystem.MAX_LIVE, game.projectiles.liveCount());
        for (int i = 0; i < 200 && game.projectiles.liveCount() > 0; i++) {
            game.projectiles.update(game, 0.05f);
        }
        assertTrue(game.projectiles.stuck.size() <= ProjectileSystem.MAX_STUCK);
    }

    private static void stressFire(Game game) {
        int x = (int) Math.floor(game.player.pos.x) - 8;
        int y = Math.min(100, (int) Math.floor(game.player.pos.y) + 12);
        int z = (int) Math.floor(game.player.pos.z) - 8;
        int admitted = 0;
        for (int dx = 0; dx < 15; dx++) {
            for (int dz = 0; dz < 15; dz++) {
                game.world.setBlock(x + dx, y, z + dz, BlockType.LOG, false);
                if (game.fire.ignite(game, x + dx, y, z + dz)) {
                    admitted++;
                } else {
                    // Do not leave the five deliberately rejected fuel blocks
                    // available for a random final-tick spread after every
                    // admitted fire has consumed its own log.
                    game.world.setBlock(x + dx, y, z + dz, BlockType.AIR, false);
                }
            }
        }
        assertEquals(FireSystem.MAX_ACTIVE_FIRES, admitted,
                "the exact fire cap is reachable but cannot be exceeded");
        assertEquals(FireSystem.MAX_ACTIVE_FIRES, game.fire.count());
        game.fire.mediumTick(game, 20f);
        assertEquals(0, game.fire.count());
    }

    /**
     * Ten molotovs on a bare stone platform high above the terrain, with
     * clear air around it so the liquid has nothing to light: more liquid
     * than the cap allows, which the oldest spills give way to.
     */
    private static void stressLiquidFire(Game game) {
        int x = (int) Math.floor(game.player.pos.x) - 24;
        int y = Math.min(Chunk.SY - 6, (int) Math.floor(game.player.pos.y) + 24);
        int z = (int) Math.floor(game.player.pos.z) - 40;
        for (int dx = -1; dx <= 45; dx++) {
            for (int dz = -1; dz <= 19; dz++) {
                boolean platform = dx >= 0 && dx <= 44 && dz >= 0 && dz <= 18;
                game.world.setBlock(x + dx, y, z + dz,
                        platform ? BlockType.STONE : BlockType.AIR, false);
                for (int dy = 1; dy <= 3; dy++) {
                    game.world.setBlock(x + dx, y + dy, z + dz, BlockType.AIR, false);
                }
            }
        }
        int bottles = LiquidFireConstants.MAX_PATCHES / LiquidFireConstants.MAX_PATCHES_PER_SPILL + 3;
        for (int i = 0; i < bottles; i++) {
            game.liquidFire.spill(game, x + 4.5f + (i % 5) * 9, y + 1.5f, z + 4.5f + (i / 5) * 10,
                    1, 0, false);
            assertTrue(game.liquidFire.count() <= LiquidFireConstants.MAX_PATCHES,
                    "liquid fire over its cap after bottle " + i);
        }
        assertEquals(LiquidFireConstants.MAX_PATCHES, game.liquidFire.count(),
                "the exact liquid fire cap is reachable");
    }

    private static void stressFusesAndChains(Game game) {
        int x = (int) Math.floor(game.player.pos.x) - 12;
        int y = Math.min(105, (int) Math.floor(game.player.pos.y) + 16);
        int z = (int) Math.floor(game.player.pos.z) + 14;
        for (int i = 0; i < ExplosionSystem.MAX_CHAIN + 4; i++) {
            game.world.setBlock(x + i * 2, y, z, BlockType.POWDER_KEG, false);
        }
        game.explosions.explode(game, x - 1, y + 0.5f, z + 0.5f,
                3.8f, 30f, 0, true);
        int survivors = 0;
        for (int i = 0; i < ExplosionSystem.MAX_CHAIN + 4; i++) {
            Vec3i pos = new Vec3i(x + i * 2, y, z);
            if (game.world.getBlock(pos.x(), pos.y(), pos.z()) == BlockType.POWDER_KEG) {
                survivors++;
            }
        }
        assertTrue(survivors >= 2, "one detonation cannot recursively consume an unbounded chain");

        int fuseX = x - 6;
        int fuseZ = z + 10;
        int admitted = 0;
        for (int i = 0; i < ExplosionSystem.MAX_ACTIVE_FUSES + 9; i++) {
            Vec3i pos = new Vec3i(fuseX + (i % 10) * 2, y, fuseZ + (i / 10) * 2);
            game.world.setBlock(pos.x(), pos.y(), pos.z(), BlockType.POWDER_KEG, false);
            if (game.explosions.tryArmKeg(game, pos, 0.05f)) {
                admitted++;
            }
        }
        assertEquals(ExplosionSystem.MAX_ACTIVE_FUSES, admitted,
                "each arming attempt re-evaluates the global fuse budget");
        assertEquals(ExplosionSystem.MAX_ACTIVE_FUSES, game.world.kegFuses.size());
        assertEquals(game.world.kegFuses.size(),
                game.world.kegFusePlayerAttribution.size());
        assertFalse(game.explosions.tryArmKeg(game, new Vec3i(fuseX, y + 1, fuseZ), 1f),
                "air cannot consume fuse capacity");
        game.explosions.tickFuses(game, 0.1f);
        assertTrue(game.world.kegFuses.isEmpty());
        assertTrue(game.world.kegFusePlayerAttribution.isEmpty());
        assertTrue(game.particles.count <= ParticleSystem.MAX);
        assertTrue(game.noise.count() <= WorldNoise.MAX_EVENTS);
        assertTrue(game.fire.count() <= FireSystem.MAX_ACTIVE_FIRES);
    }

    /**
     * Seventy-five people blown apart on the spot: the first twelve fill the
     * live cap, every later one pushes the oldest ten pieces to the ground, and
     * the ground fills its own cap and starts dropping the oldest. Then more
     * deer than harvest records of remains may exist, which fills that cap too.
     */
    private static void stressBodyFragments(Game game) {
        Npc victim = game.entities.spawnNpc(game.world, "QA victim",
                game.player.pos.x + 3f, game.player.pos.y, game.player.pos.z);
        game.entities.npcs.remove(victim);
        int bodies = (BodyFragmentConstants.MAX_LIVE_FRAGMENTS
                + BodyFragmentConstants.MAX_SETTLED_FRAGMENTS) / 10 + 3;
        for (int i = 0; i < bodies; i++) {
            game.fragments.spawnFromNpc(game, victim, victim.pos.x + 1f, victim.pos.y + 1f,
                    victim.pos.z, 3.8f);
            assertFragmentCaps(game);
        }
        assertEquals(BodyFragmentConstants.MAX_LIVE_FRAGMENTS, game.fragments.liveCount(),
                "the exact live fragment cap is reachable");
        assertEquals(BodyFragmentConstants.MAX_SETTLED_FRAGMENTS, game.fragments.settledCount(),
                "the exact settled fragment cap is reachable");

        // Then more deer blown apart than harvest records may lie in the world.
        for (int i = 0; i < BodyFragmentConstants.MAX_ANCHORED_REMAINS + 4; i++) {
            Creature deer = game.entities.spawnCreature(game.world, Creature.CreatureType.DEER,
                    victim.pos.x, victim.pos.y, victim.pos.z + 2f);
            game.entities.creatures.remove(deer);
            game.fragments.spawnFromCreature(game, deer, game.fragments.deathPose(deer),
                    deer.pos.x + 1f, deer.pos.y + 0.5f, deer.pos.z, 3.8f);
            assertFragmentCaps(game);
        }
        assertEquals(BodyFragmentConstants.MAX_ANCHORED_REMAINS,
                BodyFragmentSystem.anchoredRemains(game.entities.carcasses),
                "the exact anchored remains cap is reachable");
        assertEquals(BodyFragmentConstants.MAX_ANCHORED_REMAINS, game.entities.carcasses.size());
    }

    /**
     * {@code CombatSystemsTest}'s isolated arena: four chunks of stone up to
     * y = 39, nobody about, dry, and fixed seeds.
     */
    private static Game flatArena(long seed) {
        Game game = new Game();
        game.newWorld(seed, true, WorldKind.WILDERNESS);
        for (int cx = 18; cx <= 21; cx++) {
            for (int cz = 18; cz <= 21; cz++) {
                Chunk c = game.world.getOrCreateChunk(cx, cz);
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        for (int y = 0; y < Chunk.SY; y++) {
                            c.set(lx, y, lz, y <= 39 ? BlockType.STONE : BlockType.AIR);
                        }
                    }
                }
                c.recomputeAllHeights();
                c.rebuildLights();
            }
        }
        game.player.pos.set(310, 40.1f, 310);
        game.entities.creatures.clear();
        game.entities.npcs.clear();
        game.noise.reset();
        game.particles.count = 0;
        game.projectiles.setRandomSeed(0xC0B7L);
        game.fire.setRandomSeed(0xF12EL);
        game.liquidFire.setRandomSeed(0x11F1L);
        game.weather.current = WeatherSystem.Weather.CLEAR;
        game.weather.next = WeatherSystem.Weather.CLEAR;
        game.weather.blend = 1f;
        return game;
    }

    private static void assertFragmentCaps(Game game) {
        assertTrue(game.fragments.liveCount() <= BodyFragmentConstants.MAX_LIVE_FRAGMENTS,
                "live body pieces over their cap: " + game.fragments.liveCount());
        assertTrue(game.fragments.settledCount() <= BodyFragmentConstants.MAX_SETTLED_FRAGMENTS,
                "settled body pieces over their cap: " + game.fragments.settledCount());
        int anchored = BodyFragmentSystem.anchoredRemains(game.entities.carcasses);
        assertTrue(anchored <= BodyFragmentConstants.MAX_ANCHORED_REMAINS,
                "harvest records of remains over their cap: " + anchored);
    }

    private static void stressMissions(Game game) {
        game.settlementManager.counterattacks.reset();
        game.entities.npcs.clear();
        game.world.settlements.clear();
        Settlement origin = settlement(game, 100, -100, false, 0);
        game.world.settlements.put(origin.id, origin);

        List<Settlement> targets = new ArrayList<>();
        for (int i = 0; i < CounterattackDirector.MAX_MISSIONS + 3; i++) {
            Settlement target = settlement(game, 180 + i * 70, -100, true, 8);
            game.world.settlements.put(target.id, target);
            targets.add(target);
            game.settlementManager.dispatchCounterattack(game, target, 4);
        }
        RuntimeBudgetSnapshot dispatched = RuntimeBudgetSnapshot.capture(game);
        assertEquals(CounterattackDirector.MAX_MISSIONS, dispatched.counterattackMissions());
        assertEquals(CounterattackDirector.MAX_DORMANT_ATTACKERS,
                dispatched.dormantCounterattackers());
        assertTrue(dispatched.withinHardLimits());

        int loaded = game.world.loadedCount();
        game.player.pos.set(50_000, 60, 50_000);
        for (int i = 0; i < 3_000
                && !game.settlementManager.counterattacks.missions.isEmpty(); i++) {
            game.settlementManager.fastTick(game, 2f);
        }
        assertTrue(game.settlementManager.counterattacks.missions.isEmpty(),
                "bounded dormant missions resolve, report and clean up");
        assertEquals(loaded, game.world.loadedCount(),
                "dormant travel and cleanup do not require destination chunks");
        assertFalse(targets.isEmpty());
    }

    private static Settlement settlement(Game game, int x, int z,
                                         boolean occupied, int defenders) {
        int rx = SettlementPlanner.regionOfBlock(x);
        int rz = SettlementPlanner.regionOfBlock(z);
        long id = Settlement.packId(rx, rz) ^ (((long) x) << 17) ^ z;
        int y = game.world.generator.heightAt(x, z) + 1;
        Settlement settlement = new Settlement(id, rx, rz, SettlementType.FORT,
                new Vec3i(x, y, z), HumanFaction.HEADHUNTERS,
                occupied ? Settlement.Alignment.FRIENDLY : Settlement.Alignment.HOSTILE);
        settlement.cleared = occupied;
        settlement.occupied = occupied;
        if (occupied) {
            settlement.factionId = HumanFaction.FRONTIER;
            settlement.commandNeutralized = true;
            settlement.alarmNeutralized = true;
            settlement.centralObjectiveControlled = true;
            for (int i = 0; i < defenders; i++) {
                settlement.residents.add(new Settlement.Resident(
                        "QA defender " + i, NpcArchetype.GUARD));
            }
        }
        return settlement;
    }
}
