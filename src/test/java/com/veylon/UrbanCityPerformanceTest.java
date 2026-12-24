package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.entity.PlayerMovementSystem;
import com.veylon.gfx.MaterialRegistry;
import com.veylon.qa.RuntimeBudgetSnapshot;
import com.veylon.save.SaveSystem;
import com.veylon.simulation.SimulationScheduler;
import com.veylon.simulation.WeatherSystem.Weather;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.Chunk;
import com.veylon.world.ChunkMesher;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.DistrictMap;
import com.veylon.world.urban.DistrictPlan;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.PlanCounts;
import com.veylon.world.urban.StreetNetwork;
import com.veylon.world.urban.UrbanDistrict;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the dense city costs, part by part, measured through production entry points on the
 * city (seed 20260731): world startup; planning, chunk generation, light
 * lists and CPU meshing per chunk in each district; the streaming half of a frame at walking and
 * flight pace; the simulation half in an apartment, a basement, a transit platform, a stronghold
 * yard, a quarantine growth site and a storm with a building fire; and a long journey's retained
 * chunks, heap and save growth (urban milestone 24). Two more measure what 0.9.2 milestone 06
 * improves: the slow ticks of travel into unseen regions, counted and timed one by one, and saves
 * and loads of a city as more of it is explored.
 *
 * <p>Rendering needs a GL context the test JVM does not have, so GPU work, uploads, draw calls and
 * frame pacing come from the native {@code urban_performance} scene instead. Meshing here is the
 * CPU half of a rebuild ({@link ChunkMesher#tessellate}), with the real material catalog.
 *
 * <p>Wall-clock figures depend on the host, so this runs only in its own opt-in worker
 * ({@code cityPerformanceTest}), apart from the calibrated {@code performanceTest} figures it would
 * otherwise disturb, and under the launcher's 2 GiB heap. Its assertions are coarse targets taken
 * from the 60 fps frame (DESIGN §17 of the urban records), not calibrated budgets.
 */
@Tag("performance")
@Tag("city-performance")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class UrbanCityPerformanceTest {
    static final long SEED = 20260731L;
    static final float DT = 1f / 60f;
    /** Above every roof, mast and treetop of the city: flight never collides with a building. */
    static final float CRUISE_Y = 90f;
    /** One frame at 60 fps, in milliseconds. */
    static final double FRAME_MS = 1000.0 / 60.0;

    // ---- Targets of 0.9.2 milestone 06 ----------------------------------------------------------
    // They come from the 60 fps frame, and the planners of 0.9.1 miss every one of them. What the
    // owner's idle host measured on both sides is in docs/PERFORMANCE_BENCHMARKS.md.
    /** Slow ticks over 8.33 ms on one leg, each tick at its fastest over the repetitions. */
    static final int TARGET_SLOW_TICKS_OVER_HALF_A_FRAME = 0;
    /** The same in the worst single repetition of the leg: one, since the host may pause in a tick. */
    static final int TARGET_SLOW_TICKS_OVER_HALF_A_FRAME_IN_ONE_RUN = 1;
    /** Whole buildings planned inside the slow ticks of one leg, in its worst repetition; no clock involved. */
    static final long TARGET_BUILDINGS_PLANNED_IN_SLOW_TICKS = 0;
    /** Median milliseconds of a cold save after eight kilometres: one frame. */
    static final double TARGET_COLD_SAVE_MS = FRAME_MS;
    /** Median cold save after eight kilometres over the median after one. */
    static final double TARGET_COLD_SAVE_GROWTH = 1.5;
    /**
     * Median milliseconds of a load after eight kilometres, into a fresh game or with F9. It checks every
     * place the save names against its plan, so it still grows with them; a quarter of a second keeps
     * it short behind the loading card or after a key.
     */
    static final double TARGET_LOAD_MS = 250;

    // ------------------------------------------------------------------
    // 1. Startup
    // ------------------------------------------------------------------

    @Test
    @Order(1)
    void worldStartup() {
        long t = System.nanoTime();
        Game cold = city(GameMode.SURVIVAL);
        double coldMs = ms(t);
        report("startup", "cold newWorld=%.1fms chunks=%d regionPlans=%d buildingPlans=%d heapMiB=%.1f",
                coldMs, cold.world.loadedCount(), cold.world.urban.cachedRegionPlans(),
                cold.world.urban.cachedBuildingPlans(), mib(heapAfterGc()));
        Samples warm = new Samples();
        for (int i = 0; i < 3; i++) {
            t = System.nanoTime();
            city(GameMode.SURVIVAL);
            warm.add(ms(t));
        }
        report("startup", "warm newWorld %s", warm);
    }

    // ------------------------------------------------------------------
    // 2. Planning, generation, light lists and meshing per chunk
    // ------------------------------------------------------------------

    @Test
    @Order(2)
    void planningGenerationLightsAndMeshingPerChunk() {
        MaterialRegistry.initCatalog();
        ChunkMesher mesher = new ChunkMesher();
        Map<UrbanDistrict, int[]> regions = new EnumMap<>(UrbanDistrict.class);
        regions.put(UrbanDistrict.RESIDENTIAL, new int[]{0, 0}); // the spawn region, starter block included
        for (int r = 1; r < 12 && regions.size() < UrbanDistrict.values().length; r++) {
            for (int rx = -r; rx <= r; rx++) {
                for (int rz = -r; rz <= r; rz++) {
                    if (Math.max(Math.abs(rx), Math.abs(rz)) == r) {
                        regions.putIfAbsent(DistrictMap.districtOf(SEED, rx, rz), new int[]{rx, rz});
                    }
                }
            }
        }
        Samples allGen = new Samples(), allMesh = new Samples();
        for (var entry : regions.entrySet()) {
            int rx = entry.getValue()[0], rz = entry.getValue()[1];
            World w = new World(SEED, WorldKind.CITY);
            long t = System.nanoTime();
            DistrictPlan plan = w.urban.regionPlan(rx, rz);
            double regionMs = ms(t);
            t = System.nanoTime();
            int buildings = 0;
            for (ParcelPlan parcel : plan.parcels()) {
                if (w.urban.buildingAt(parcel.x0(), parcel.z0()) != null) { buildings++; }
            }
            double buildingMs = ms(t);
            t = System.nanoTime();
            w.urban.routes(rx, rz);
            w.urban.sites(rx, rz).sites(); // each is planned when it is asked for
            w.urban.vehicles(rx, rz);
            w.urban.ecology(rx, rz);
            double sitesMs = ms(t);
            Samples gen = new Samples(), lights = new Samples(), mesh = new Samples();
            int cx0 = rx * StreetNetwork.REGION_SIZE / Chunk.SX, cz0 = rz * StreetNetwork.REGION_SIZE / Chunk.SZ;
            int span = StreetNetwork.REGION_SIZE / Chunk.SX;
            long emitters = 0, props = 0, vertices = 0;
            for (int cz = cz0; cz < cz0 + span; cz++) {
                for (int cx = cx0; cx < cx0 + span; cx++) {
                    t = System.nanoTime();
                    Chunk c = w.getOrCreateChunk(cx, cz);
                    gen.add(ms(t));
                    t = System.nanoTime();
                    c.rebuildLights(w);
                    lights.add(ms(t));
                    emitters += c.lights.size();
                    props += props(c);
                }
            }
            for (int cz = cz0 + 1; cz < cz0 + span - 1; cz++) {
                for (int cx = cx0 + 1; cx < cx0 + span - 1; cx++) {
                    Chunk c = w.getChunk(cx, cz);
                    t = System.nanoTime();
                    mesher.tessellate(w, c);
                    mesh.add(ms(t));
                    vertices += mesher.opaqueFloats() / 14 + mesher.waterFloats() / 6;
                }
            }
            allGen.addAll(gen);
            allMesh.addAll(mesh);
            report("chunk", "%s region=%d,%d plan=%.2fms buildings=%d in %.2fms sites+routes=%.2fms",
                    entry.getKey().id, rx, rz, regionMs, buildings, buildingMs, sitesMs);
            report("chunk", "%s generate %s", entry.getKey().id, gen);
            report("chunk", "%s lights %s emitters/chunk=%.1f props/chunk=%.1f", entry.getKey().id, lights,
                    emitters / (double) gen.count(), props / (double) gen.count());
            report("chunk", "%s tessellate %s vertices/chunk=%.0f", entry.getKey().id, mesh,
                    vertices / (double) mesh.count());
        }
        report("chunk", "all-districts generate %s", allGen);
        report("chunk", "all-districts tessellate %s", allMesh);
        // Coarse guards, as TickProfileTest keeps: a city chunk generates, and its mesh is built, within
        // one 60 fps frame at the 95th percentile. They catch a cost grown by an order of magnitude; the
        // frame-level streaming target is the streaming test's.
        assertTrue(allGen.pct(0.95) < FRAME_MS, "city chunk generation p95 above a whole frame: " + allGen);
        assertTrue(allMesh.pct(0.95) < FRAME_MS, "city chunk tessellation p95 above a whole frame: " + allMesh);

        // What one retained city chunk costs the heap, arrays, light lists and object overhead together.
        World w = new World(SEED, WorldKind.CITY);
        w.ensureChunks(8, 8, 2, 10_000); // plans first, so only chunks are counted below
        long before = heapAfterGc();
        int added = 0;
        for (int cx = 40; cx < 72; cx++) {
            for (int cz = -16; cz < 16; cz++) {
                w.getOrCreateChunk(cx, cz);
                added++;
            }
        }
        long after = heapAfterGc();
        report("memory", "retained city chunk=%.0f bytes (%d chunks, fixed arrays %d bytes each)",
                (after - before) / (double) added, added, Chunk.SX * Chunk.SY * Chunk.SZ + 2 * 256 * 4);
    }

    // ------------------------------------------------------------------
    // 3. The streaming half of a frame
    // ------------------------------------------------------------------

    @Test
    @Order(3)
    void streamingAtWalkingAndFlightPace() {
        stream("walk", PlayerMovementSystem.WALK_SPEED, 60);
        stream("sprint", PlayerMovementSystem.SPRINT_SPEED, 60);
        stream("flight", PlayerMovementSystem.FLY_FAST_SPEED, 60);
    }

    private void stream(String label, float speed, int seconds) {
        MaterialRegistry.initCatalog();
        ChunkMesher mesher = new ChunkMesher();
        Game g = city(GameMode.CREATIVE);
        g.player.abilities.setFlying(true);
        float x = g.player.pos.x, z = g.player.pos.z;
        Samples sim = new Samples(), gen = new Samples(), select = new Samples(), mesh = new Samples(),
                ahead = new Samples(), visible = new Samples(), frame = new Samples();
        int generated = 0, meshed = 0, holes = 0;
        for (int f = 0; f < seconds * 60; f++) {
            x += speed * DT;
            g.player.pos.set(x, CRUISE_Y, z);
            g.player.vel.zero();
            long t0 = System.nanoTime();
            g.playStep(DT, DT);
            long t1 = System.nanoTime();
            generated += HeadlessCityFrame.stream(g);
            long t2 = System.nanoTime();
            int pcx = Math.floorDiv((int) g.player.pos.x, 16), pcz = Math.floorDiv((int) g.player.pos.z, 16);
            List<Chunk> dirty = g.renderer.selectDirty(g.world, pcx, pcz, ChunkStreaming.MESH_PER_FRAME);
            long t3 = System.nanoTime();
            for (int i = 0; i < dirty.size(); i++) {
                mesher.tessellate(g.world, dirty.get(i));
                dirty.get(i).dirty = false;
                meshed++;
            }
            long t4 = System.nanoTime();
            HeadlessCityFrame.lookAhead(g, t4 - t1); // yields after a long frame, as in the game
            long t5 = System.nanoTime();
            g.renderer.selectVisible(g.world, pcx, pcz);
            long t6 = System.nanoTime();
            sim.add((t1 - t0) / 1e6);
            gen.add((t2 - t1) / 1e6);
            select.add((t3 - t2) / 1e6);
            mesh.add((t4 - t3) / 1e6);
            ahead.add((t5 - t4) / 1e6);
            visible.add((t6 - t5) / 1e6);
            frame.add((t6 - t0) / 1e6);
            holes += hole(g.world, pcx, pcz) ? 1 : 0;
        }
        report("stream", "%s speed=%.1f b/s seconds=%d generated=%d meshed=%d holeFrames=%d retained=%d",
                label, speed, seconds, generated, meshed, holes, g.world.loadedCount());
        report("stream", "%s simulation %s", label, sim);
        report("stream", "%s generation %s", label, gen);
        report("stream", "%s dirty-select %s", label, select);
        report("stream", "%s tessellate %s", label, mesh);
        report("stream", "%s look-ahead %s", label, ahead);
        report("stream", "%s visible-select %s", label, visible);
        report("stream", "%s cpu-frame %s", label, frame);
        // Target (milestone 24): streaming, with its planning ahead since 0.9.2, and the simulation
        // together keep under half a 60 fps frame at the 99th percentile, leaving the other half to
        // rendering, the interface and the swap.
        assertTrue(frame.pct(0.99) < FRAME_MS / 2, label + " streaming CPU frame p99 above half a frame: " + frame);
        assertTrue(RuntimeBudgetSnapshot.capture(g).withinHardLimits(), RuntimeBudgetSnapshot.capture(g).occupancySummary());
    }

    /** A chunk within two of the eye is missing or unmeshed: a visible hole in a native frame. */
    private static boolean hole(World w, int pcx, int pcz) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Chunk c = w.getChunk(pcx + dx, pcz + dz);
                if (c == null || c.dirty) { return true; }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 4. The simulation half in the dense scenes
    // ------------------------------------------------------------------

    @Test
    @Order(4)
    void simulationInTheDenseScenes() {
        Game g = city(GameMode.SURVIVAL);
        UrbanAtmosphereTourPlan atmosphere = UrbanAtmosphereTourPlan.of(g.world);
        UrbanUndergroundTourPlan underground = UrbanUndergroundTourPlan.of(g.world);
        UrbanStrongholdTourPlan strongholds = UrbanStrongholdTourPlan.of(g.world);
        Map<String, Vec3i> scenes = new LinkedHashMap<>();
        scenes.put("street", atmosphere.streets().get(UrbanDistrict.RESIDENTIAL).stand());
        scenes.put("apartment-kitchen", atmosphere.apartment().get("kitchen").stand());
        scenes.put("apartment-basement", atmosphere.apartment().get("basement").stand());
        scenes.put("transit-platform", underground.station().platform());
        scenes.put("stronghold-yard", strongholds.stronghold().yard());
        scenes.put("quarantine-growth", atmosphere.growth().stand());
        scenes.put("storm-fire", atmosphere.apartment().get("kitchen").stand());
        for (var scene : scenes.entrySet()) {
            Vec3i at = scene.getValue();
            g.world.ensureChunks(at.x(), at.z(), g.renderer.renderRadius(), 10_000);
            pose(g, at);
            boolean storm = scene.getKey().equals("storm-fire");
            g.weather.current = g.weather.next = storm ? Weather.STORM : Weather.CLEAR;
            g.weather.blend = 1f;
            g.weather.changeTimer = 4000f;
            int lit = storm ? igniteAround(g, at, 40) : 0;
            Samples step = new Samples();
            for (int f = 0; f < 13 * 60; f++) {
                keepAlive(g, at);
                long t = System.nanoTime();
                g.playStep(DT, DT);
                if (f >= 3 * 60) { step.add(ms(t)); }
                g.world.ensureChunks((int) g.player.pos.x, (int) g.player.pos.z, g.renderer.renderRadius(), 2);
            }
            Samples fast = new Samples(), medium = new Samples(), slow = new Samples();
            int queries = 0, expansions = 0, deferred = 0;
            for (int i = 0; i < 60; i++) {
                keepAlive(g, at);
                long t = System.nanoTime();
                g.fastTick(SimulationScheduler.FAST_DT);
                fast.add(ms(t));
                queries += g.world.navigation.budget.queries();
                expansions += g.world.navigation.budget.expansions();
                deferred += g.world.navigation.budget.deferred();
                if (i % 10 == 0) {
                    t = System.nanoTime();
                    g.mediumTick(SimulationScheduler.MEDIUM_DT);
                    medium.add(ms(t));
                }
                if (i % 30 == 0) {
                    t = System.nanoTime();
                    g.slowTick(SimulationScheduler.SLOW_DT);
                    slow.add(ms(t));
                }
            }
            RuntimeBudgetSnapshot snap = RuntimeBudgetSnapshot.capture(g);
            report("scene", "%s at=%s npcs=%d infected=%d creatures=%d aliens=%d fires=%d lit=%d particles=%d"
                            + " noise=%d sounds=%d emitters3x3=%d",
                    scene.getKey(), at, g.entities.npcCount(), snap.npcs().infected(), g.entities.creatureCount(),
                    snap.activeAliens(), g.fire.count(), lit, g.particles.count, snap.noiseEvents(),
                    soundsPlayed(g), emitters(g.world, at));
            report("scene", "%s frame-step %s", scene.getKey(), step);
            report("scene", "%s fast-tick %s paths={queries=%d,expanded=%d,deferred=%d} over 60 ticks",
                    scene.getKey(), fast, queries, expansions, deferred);
            report("scene", "%s medium-tick %s slow-tick %s", scene.getKey(), medium, slow);
            assertTrue(snap.withinHardLimits(), snap.occupancySummary());
        }
    }

    private static void pose(Game g, Vec3i at) {
        g.player.pos.set(at.x() + .5f, at.y() + .001f, at.z() + .5f);
        g.player.vel.zero();
        g.player.onGround = true;
    }

    /** Staged: the measurement wants the pressure of a pursuit, not its outcome. */
    private static void keepAlive(Game g, Vec3i at) {
        g.player.health = g.player.maxHealth;
        g.appState = Game.AppState.PLAYING;
        if (g.player.pos.distanceSquared(at.x() + .5f, at.y(), at.z() + .5f) > 64) { pose(g, at); }
    }

    private static int igniteAround(Game g, Vec3i at, int wanted) {
        int lit = 0;
        for (int dy = -1; dy <= 3 && lit < wanted; dy++) {
            for (int dx = -8; dx <= 8 && lit < wanted; dx++) {
                for (int dz = -8; dz <= 8 && lit < wanted; dz++) {
                    int x = at.x() + dx, y = at.y() + dy, z = at.z() + dz;
                    if (g.world.getBlock(x, y, z).flammable && g.fire.ignite(g, x, y, z)) { lit++; }
                }
            }
        }
        return lit;
    }

    private static int soundsPlayed(Game g) {
        int n = 0;
        for (int p : g.ambience.soundscape.played) { n += p; }
        return n;
    }

    private static int emitters(World w, Vec3i at) {
        int n = 0, cx = Math.floorDiv(at.x(), 16), cz = Math.floorDiv(at.z(), 16);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Chunk c = w.getChunk(cx + dx, cz + dz);
                n += c == null ? 0 : c.lights.size();
            }
        }
        return n;
    }

    // ------------------------------------------------------------------
    // 5. A long journey: retained chunks, heap, ledgers and the save
    // ------------------------------------------------------------------

    @Test
    @Order(5)
    void longTravelRetentionHeapAndSaveGrowth(@TempDir Path dir) throws Exception {
        Game g = city(GameMode.CREATIVE);
        g.player.abilities.setFlying(true);
        int radius = g.renderer.renderRadius();
        float x = g.player.pos.x, z = g.player.pos.z;
        float speed = PlayerMovementSystem.FLY_FAST_SPEED;
        // 0.9.1 milestone 05: every save goes through a slot, F5 and autosave alike, with the backup
        // copy and rotation; the first save after each kilometre is the one an autosave would make.
        com.veylon.save.SaveSlots slots = new com.veylon.save.SaveSlots(dir.resolve("saves"));
        g.saves.useSlots(slots);
        g.saves.activate(1);
        Path save = slots.current(1);
        report("travel", "start retained=%d heapMiB=%.1f speed=%.1f b/s radius=%d", g.world.loadedCount(),
                mib(heapAfterGc()), speed, radius);
        int searched = 0;
        for (int km = 1; km <= 8; km++) {
            Samples frame = new Samples(), scans = new Samples();
            int frames = Math.round(1000f / speed / DT);
            for (int f = 0; f < frames; f++) {
                x += speed * DT;
                g.player.pos.set(x, CRUISE_Y, z);
                g.player.vel.zero();
                long t0 = System.nanoTime();
                g.playStep(DT, DT);
                long stepped = System.nanoTime();
                HeadlessCityFrame.stream(g);
                HeadlessCityFrame.lookAhead(g, System.nanoTime() - stepped);
                long t1 = System.nanoTime();
                int pcx = Math.floorDiv((int) g.player.pos.x, 16), pcz = Math.floorDiv((int) g.player.pos.z, 16);
                g.renderer.selectDirty(g.world, pcx, pcz, ChunkStreaming.MESH_PER_FRAME);
                g.renderer.selectVisible(g.world, pcx, pcz);
                long t2 = System.nanoTime();
                frame.add((t1 - t0) / 1e6);
                scans.add((t2 - t1) / 1e6);
            }
            searched += searchNearestBuilding(g, (int) x, (int) z);
            long t = System.nanoTime();
            assertTrue(g.saves.saveActive(), "the travelled world saves into its slot");
            double saveMs = ms(t);
            long bytes = Files.size(save);
            Game loaded = new Game();
            t = System.nanoTime();
            assertTrue(SaveSystem.load(loaded, save), "the travelled world loads");
            double loadMs = ms(t);
            int loadedChunks = loaded.world.loadedCount();
            loaded = null;
            RuntimeBudgetSnapshot snap = RuntimeBudgetSnapshot.capture(g);
            report("travel", "km=%d retained=%d evicted=%d pinned=%d heapMiB=%.1f regionPlans=%d buildingPlans=%d encounterRecords=%d"
                            + " sites=%d visits=%d containers=%d edits=%d fixtures=%d searched=%d",
                    km, g.world.loadedCount(), g.streaming.retention.evicted, g.streaming.retention.pinnedLastPass,
                    mib(heapAfterGc()), snap.urbanRegionPlans(), snap.urbanBuildingPlans(),
                    snap.urbanEncounterRecords(), snap.urbanSiteRecords(), snap.visitedPlaces(),
                    g.world.urban.containers.size(), g.world.changedBlocks.size(), g.world.fixtures.size(), searched);
            report("travel", "km=%d save=%d bytes in %.1fms (slot, backups rotated) load=%.1fms (%d chunks regenerated)"
                    + " step+stream+ahead %s chunk-scans %s", km, bytes, saveMs, loadMs, loadedChunks, frame, scans);
            // Target (milestone 24): the journey holds a bounded city, whatever its length. A checkpoint's
            // building search may generate a few chunks between two passes.
            assertTrue(g.world.loadedCount() <= ChunkRetention.RETAIN_LIMIT + 32, "retained chunks unbounded: " + g.world.loadedCount());
            assertTrue(snap.withinHardLimits(), snap.occupancySummary());
        }
    }

    /**
     * Touches every container of the building nearest the eye through the production first search
     * ({@code UrbanContainers.touch}), as a survivor emptying one building a kilometre would.
     */
    private static int searchNearestBuilding(Game g, int x, int z) {
        for (int r = 0; r <= 96; r += 4) {
            for (int[] d : new int[][]{{r, 0}, {-r, 0}, {0, r}, {0, -r}, {r, r}, {-r, -r}, {r, -r}, {-r, r}}) {
                BuildingPlan b = g.world.urban.buildingAt(x + d[0], z + d[1]);
                if (b == null) { continue; }
                g.world.ensureChunks(x + d[0], z + d[1], 2, 10_000);
                int n = 0;
                for (BuildingPlan.Fixture f : b.fixtures()) {
                    if (f.kind() == BuildingPlan.FixtureKind.CONTAINER && g.world.isColumnLoaded(f.position().x(), f.position().z())
                            && g.world.urban.containers.touch(g.world, f.position()) != null) { n++; }
                }
                if (n > 0) { return n; }
            }
        }
        return 0;
    }

    // ------------------------------------------------------------------
    // 6. Slow ticks across regions nobody has seen
    // ------------------------------------------------------------------

    /** Frames from 240, 120 and 60 fps: a slow tick longer than the last alone drops a frame. */
    private static final double[] OVER_MS = {1000.0 / 240, 1000.0 / 120, 1000.0 / 60};
    /** Frames of the first second, which hold the opening burst of chunks and what is planned round the start. */
    private static final int OPENING_FRAMES = 60;
    /** Times each leg is flown or walked, each in a new world. */
    private static final int REPETITIONS = 3;
    /** Blocks between the turns of the turning flight: two regions. */
    private static final int TURN_BLOCKS = 512;

    /** The way a leg goes: the offset from its start after so many blocks. */
    private enum Way {
        STRAIGHT {
            @Override float x(float blocks) { return blocks; }
            @Override float z(float blocks) { return 0; }
        },
        /** Crosses into five unseen regions at a corner instead of three at an edge. */
        DIAGONAL {
            @Override float x(float blocks) { return blocks * (float) Math.sqrt(.5); }
            @Override float z(float blocks) { return blocks * (float) Math.sqrt(.5); }
        },
        /** East, south, east, south: every heading is wrong again after {@link #TURN_BLOCKS}. */
        TURNING {
            @Override float x(float blocks) {
                int turns = (int) (blocks / TURN_BLOCKS);
                return (turns + 1) / 2 * TURN_BLOCKS + (turns % 2 == 0 ? blocks % TURN_BLOCKS : 0);
            }
            @Override float z(float blocks) {
                int turns = (int) (blocks / TURN_BLOCKS);
                return turns / 2 * TURN_BLOCKS + (turns % 2 == 1 ? blocks % TURN_BLOCKS : 0);
            }
        };
        abstract float x(float blocks);
        abstract float z(float blocks);
    }

    /**
     * Travel into regions nobody has seen, at every pace and in the shapes a planner finds hardest,
     * each leg {@value #REPETITIONS} times in a new Creative city above the roofs. No chunk is
     * meshed, nothing is saved. What the figures of a leg mean:
     * <ul>
     *   <li>{@code slow-tick}: how long each slow tick took by itself, which comes once in ten seconds;
     *       {@code simulation}, {@code generation}, {@code look-ahead} and {@code cpu-frame} are the
     *       control and simulation step it runs in, the frame's chunk generation, its planning ahead of
     *       the traveller, and all three together.</li>
     *   <li>{@code over8.33={raw=5/6/5 paired=5}}: how many took longer than that many milliseconds in
     *       each repetition, and how many did even at their fastest. The fastest is the fair figure only
     *       while tick 7 does the same work every time, so that a pause of the host is all that differs.
     *       A planner with a time budget ends that: work that falls into another frame each time leaves
     *       every frame a repetition in which it was cheap, and {@code paired} hides what all three paid.
     *       Then judge {@code generation}, {@code look-ahead} and {@code cpu-frame} by {@code raw}.</li>
     *   <li>{@code pairs}: {@code alike} if every tick or frame planned the same in each repetition, or how
     *       many did not, which is when {@code paired} may not be trusted. It sees whole plans only.</li>
     *   <li>{@code plans in}: the plans built inside slow ticks, inside medium ticks, by chunk generation
     *       on demand, ahead of demand and elsewhere in the step, by kind: the work itself, which no
     *       other program can disturb. {@code buildings=49/47/49} is a count the repetitions do not
     *       agree on; a single number is the same in all.</li>
     *   <li>{@code gcs}, {@code gcMs}: the collections of each repetition after its first second, and
     *       their milliseconds, which are in the frames they fell into.</li>
     *   <li>{@code first-second}: the longest frame of the first second and what it planned, kept out of
     *       every other figure, because the city's start is not travel.</li>
     * </ul>
     */
    @Test
    @Order(6)
    void slowTicksAcrossUnseenRegions() {
        // Unmeasured: the first kilometre of a JVM is the compiler's.
        new Journey(PlayerMovementSystem.FLY_FAST_SPEED, Way.STRAIGHT, 1_000).travel();
        // The straight legs are shorter than wanted, so that this test and the next stay under about 70
        // seconds together; the output says so. The last number is the length to restore with more time.
        slowTicks("walk", PlayerMovementSystem.WALK_SPEED, Way.STRAIGHT, 2_048, 4_000);
        slowTicks("sprint", PlayerMovementSystem.SPRINT_SPEED, Way.STRAIGHT, 2_048, 4_000);
        slowTicks("flight", PlayerMovementSystem.FLY_FAST_SPEED, Way.STRAIGHT, 6_000, 8_000);
        slowTicks("flight-diagonal", PlayerMovementSystem.FLY_FAST_SPEED, Way.DIAGONAL, 2_000, 2_000);
        slowTicks("flight-turning", PlayerMovementSystem.FLY_FAST_SPEED, Way.TURNING, 2_048, 2_048);
    }

    private void slowTicks(String label, float speed, Way way, int blocks, int wanted) {
        List<Journey> runs = new ArrayList<>();
        for (int i = 0; i < REPETITIONS; i++) {
            Journey run = new Journey(speed, way, blocks);
            run.travel();
            runs.add(run);
        }
        Journey first = runs.getFirst();
        report("slow", "%s speed=%.1f b/s blocks=%d%s frames=%d seams=%d slowTicks=%d mediumTicks=%d repetitions=%d gcs=%s gcMs=%s",
                label, speed, blocks, blocks < wanted ? " (shortened from " + wanted + ")" : "", first.frame.length, first.seams,
                first.slow.length, first.mediumTicks, REPETITIONS,
                counts(runs, r -> r.gcs), counts(runs, r -> r.gcMs));
        Late slow = overs(label, "slow-tick", runs.stream().map(r -> r.slow).toList());
        overs(label, "simulation", runs.stream().map(r -> r.step).toList());
        overs(label, "generation", runs.stream().map(r -> r.generation).toList());
        overs(label, "look-ahead", runs.stream().map(r -> r.lookAhead).toList());
        overs(label, "cpu-frame", runs.stream().map(r -> r.frame).toList());
        report("slow", "%s plans in slow-ticks %s %s", label, plans(runs, r -> r.inSlow), buildings(runs, r -> r.slow));
        report("slow", "%s plans in medium-ticks %s", label, plans(runs, r -> r.inMedium));
        report("slow", "%s plans in generation %s %s", label, plans(runs, r -> r.inGeneration), buildings(runs, r -> r.generation));
        report("slow", "%s plans in look-ahead %s %s", label, plans(runs, r -> r.inLookAhead), buildings(runs, r -> r.lookAhead));
        report("slow", "%s plans in the rest of the step %s", label, plans(runs, r -> r.elsewhere));
        report("slow", "%s first-second longest cpu-frame=%s simulation=%s generation=%s look-ahead=%s medium-tick=%sms; planned in medium-ticks %s in generation %s in look-ahead %s in the rest %s",
                label, each(runs, r -> r.openingFrame), each(runs, r -> r.openingStep), each(runs, r -> r.openingGeneration),
                each(runs, r -> r.openingLookAhead), each(runs, r -> r.openingMedium), plans(runs, r -> r.openingInMedium),
                plans(runs, r -> r.openingInGeneration), plans(runs, r -> r.openingInLookAhead), plans(runs, r -> r.openingElsewhere));
        for (Journey run : runs) {
            assertEquals(first.slow.length, run.slow.length, label + ": a repetition runs the same slow ticks");
        }
        int due = (int) (blocks / speed / SimulationScheduler.SLOW_DT);
        assertTrue(Math.abs(first.slow.length - due) <= 1, label + ": one slow tick in ten seconds, " + due + " due: " + first.slow.length);
        assertTrue(first.mediumTicks > first.slow.length, label + ": medium ticks are counted: " + first.mediumTicks);
        assertTrue(first.inGeneration.plus(first.inSlow).plus(first.inLookAhead).buildings() > 0, label + ": the way is unseen, so somebody plans its buildings");
        assertTrue(slow.paired <= TARGET_SLOW_TICKS_OVER_HALF_A_FRAME,
                label + ": slow ticks over half a frame at their fastest: " + slow.paired);
        assertTrue(slow.worstRun <= TARGET_SLOW_TICKS_OVER_HALF_A_FRAME_IN_ONE_RUN,
                label + ": slow ticks over half a frame in one repetition: " + slow.worstRun);
        long planned = runs.stream().mapToLong(r -> r.inSlow.buildings()).max().orElse(0);
        assertTrue(planned <= TARGET_BUILDINGS_PLANNED_IN_SLOW_TICKS,
                label + ": buildings planned inside the slow ticks of one repetition: " + planned);
    }

    /** What took longer than half a frame: at its fastest over the repetitions, and in the worst of them. */
    private record Late(int paired, int worstRun) { }

    /** Prints one quantity over the repetitions with its counts over each threshold, and whether the repetitions planned alike. */
    private static Late overs(String label, String quantity, List<Cost[]> costs) {
        Samples all = new Samples();
        List<double[]> runs = costs.stream().map(run -> Arrays.stream(run).mapToDouble(Cost::ms).toArray()).toList();
        double[] fastest = runs.getFirst().clone();
        for (double[] run : runs) {
            for (int i = 0; i < run.length; i++) {
                all.add(run[i]);
                fastest[i] = Math.min(fastest[i], run[i]);
            }
        }
        int unlike = 0;
        for (int i = 0; i < fastest.length; i++) {
            PlanCounts first = costs.getFirst()[i].plans;
            for (Cost[] run : costs) {
                if (!run[i].plans.equals(first)) {
                    unlike++;
                    break;
                }
            }
        }
        StringBuilder counts = new StringBuilder();
        for (double ms : OVER_MS) {
            counts.append(String.format(Locale.ROOT, " over%.2f={raw=%s paired=%d}", ms,
                    String.join("/", runs.stream().map(r -> Integer.toString(over(r, ms))).toList()), over(fastest, ms)));
        }
        report("slow", "%s %s %s pairedMax=%.3f%s pairs=%s", label, quantity, all, Arrays.stream(fastest).max().orElse(0), counts,
                unlike == 0 ? "alike" : unlike + " of " + fastest.length + " planned otherwise: judge by raw");
        return new Late(over(fastest, FRAME_MS / 2), runs.stream().mapToInt(r -> over(r, FRAME_MS / 2)).max().orElse(0));
    }

    private static int over(double[] values, double ms) {
        return (int) Arrays.stream(values).filter(v -> v > ms).count();
    }

    private static String each(List<Journey> runs, java.util.function.ToDoubleFunction<Journey> figure) {
        return String.join("/", runs.stream().map(r -> String.format(Locale.ROOT, "%.1f", figure.applyAsDouble(r))).toList());
    }

    /** A count of each repetition, or the one number they share. */
    private static <T> String counts(List<T> runs, java.util.function.ToLongFunction<T> count) {
        List<String> each = runs.stream().map(r -> Long.toString(count.applyAsLong(r))).toList();
        return each.stream().distinct().count() == 1 ? each.getFirst() : String.join("/", each);
    }

    private static String plans(List<Journey> runs, java.util.function.Function<Journey, PlanCounts> where) {
        return plans(runs.stream().map(where).toArray(PlanCounts[]::new));
    }

    private static String plans(PlanCounts... runs) {
        List<PlanCounts> p = List.of(runs);
        return "{regions=" + counts(p, PlanCounts::regions) + " routes=" + counts(p, PlanCounts::routes)
                + " buildings=" + counts(p, PlanCounts::buildings) + " sites=" + counts(p, PlanCounts::sites)
                + " segments=" + counts(p, PlanCounts::segments) + " budgets=" + counts(p, PlanCounts::budgets)
                + " ecologies=" + counts(p, PlanCounts::ecologies) + " vehicles=" + counts(p, PlanCounts::vehicles)
                + " relays=" + counts(p, PlanCounts::relays) + "}";
    }

    /** How many of a leg's ticks or frames planned a building, and the most that one of them planned. */
    private static String buildings(List<Journey> runs, java.util.function.Function<Journey, Cost[]> part) {
        List<Cost[]> costs = runs.stream().map(part).toList();
        return "planningABuilding=" + counts(costs, run -> Arrays.stream(run).filter(c -> c.plans.buildings() > 0).count())
                + " of " + costs.getFirst().length
                + " mostBuildings=" + counts(costs, run -> Arrays.stream(run).mapToLong(c -> c.plans.buildings()).max().orElse(0));
    }

    private static long collections() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(b -> Math.max(0, b.getCollectionCount())).sum();
    }

    private static long collectionMillis() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(b -> Math.max(0, b.getCollectionTime())).sum();
    }

    /** One slow tick, frame or part of a frame: how long it took and what it planned. */
    private record Cost(double ms, PlanCounts plans) {
        Cost {
            // Nearly every frame plans nothing: they share one count.
            if (plans.equals(PlanCounts.NONE)) { plans = PlanCounts.NONE; }
        }
    }

    /**
     * One leg travelled once. It keeps the figures and nothing of the game they were measured in: that
     * holds its city by many ways, and the next repetition must not run beside a dead one in the heap.
     */
    private static final class Journey {
        private final float speed;
        private final Way way;
        /** Every frame after the first second, and its three parts. */
        final Cost[] step, generation, lookAhead, frame;
        /** Every slow tick, once the leg is travelled. */
        Cost[] slow;
        PlanCounts inSlow = PlanCounts.NONE, inMedium = PlanCounts.NONE, inGeneration = PlanCounts.NONE,
                inLookAhead = PlanCounts.NONE, elsewhere = PlanCounts.NONE;
        PlanCounts openingInMedium, openingInGeneration, openingInLookAhead, openingElsewhere;
        double openingFrame, openingStep, openingGeneration, openingLookAhead, openingMedium;
        int seams, mediumTicks;
        /** Garbage collections after the first second, and their milliseconds. */
        long gcs, gcMs;
        private PlanCounts lastSlow = PlanCounts.NONE;

        Journey(float speed, Way way, int blocks) {
            this.speed = speed;
            this.way = way;
            int frames = Math.round(blocks / speed / DT) - OPENING_FRAMES;
            step = new Cost[frames];
            generation = new Cost[frames];
            lookAhead = new Cost[frames];
            frame = new Cost[frames];
        }

        void travel() { new City().travel(); }

        /** The game itself, which notes what its own ticks plan. */
        private final class City extends Game {
            @Override public void mediumTick(float dt) {
                PlanCounts before = world.urban.planned();
                super.mediumTick(dt);
                inMedium = inMedium.plus(world.urban.planned().since(before));
            }

            @Override public void slowTick(float dt) {
                PlanCounts before = world.urban.planned();
                super.slowTick(dt);
                lastSlow = world.urban.planned().since(before);
                inSlow = inSlow.plus(lastSlow);
            }

            void travel() {
                newWorld(SEED, true, WorldKind.CITY, GameMode.CREATIVE);
                appState = AppState.PLAYING;
                player.abilities.setFlying(true);
                float x0 = player.pos.x, z0 = player.pos.z;
                long region = region();
                long mediumsBefore = scheduler.mediumTicks();
                List<Cost> slows = new ArrayList<>();
                for (int f = -OPENING_FRAMES; f < frame.length; f++) {
                    if (f == 0) {
                        openingInMedium = inMedium;
                        openingInGeneration = inGeneration;
                        openingInLookAhead = inLookAhead;
                        openingElsewhere = elsewhere;
                        inMedium = inGeneration = inLookAhead = elsewhere = PlanCounts.NONE;
                        mediumsBefore = scheduler.mediumTicks();
                        gcs = -collections();
                        gcMs = -collectionMillis();
                    }
                    float gone = speed * DT * (f + OPENING_FRAMES + 1);
                    long slowsBefore = scheduler.slowTicks();
                    PlanCounts before = world.urban.planned(), ticked = inSlow.plus(inMedium);
                    long t0 = System.nanoTime();
                    HeadlessCityFrame.play(this, x0 + way.x(gone), CRUISE_Y, z0 + way.z(gone));
                    double stepMs = ms(t0);
                    PlanCounts stepped = world.urban.planned();
                    elsewhere = elsewhere.plus(stepped.since(before).since(inSlow.plus(inMedium).since(ticked)));
                    long t1 = System.nanoTime();
                    HeadlessCityFrame.stream(this);
                    double generationMs = ms(t1);
                    PlanCounts generated = world.urban.planned().since(stepped);
                    inGeneration = inGeneration.plus(generated);
                    long t2 = System.nanoTime();
                    HeadlessCityFrame.lookAhead(this);
                    double lookAheadMs = ms(t2);
                    PlanCounts ahead = world.urban.planned().since(stepped).since(generated);
                    inLookAhead = inLookAhead.plus(ahead);
                    if (scheduler.slowTicks() > slowsBefore) { slows.add(new Cost(scheduler.slowNanos() / 1e6, lastSlow)); }
                    if (region != region()) {
                        region = region();
                        seams++;
                    }
                    if (f < 0) {
                        openingStep = Math.max(openingStep, stepMs);
                        openingGeneration = Math.max(openingGeneration, generationMs);
                        openingLookAhead = Math.max(openingLookAhead, lookAheadMs);
                        openingFrame = Math.max(openingFrame, stepMs + generationMs + lookAheadMs);
                        openingMedium = Math.max(openingMedium, scheduler.mediumNanos() / 1e6);
                        continue;
                    }
                    step[f] = new Cost(stepMs, stepped.since(before));
                    generation[f] = new Cost(generationMs, generated);
                    lookAhead[f] = new Cost(lookAheadMs, ahead);
                    frame[f] = new Cost(stepMs + generationMs + lookAheadMs, world.urban.planned().since(before));
                }
                gcs += collections();
                gcMs += collectionMillis();
                slow = slows.toArray(Cost[]::new);
                mediumTicks = (int) (scheduler.mediumTicks() - mediumsBefore);
                RuntimeBudgetSnapshot snap = RuntimeBudgetSnapshot.capture(this);
                assertTrue(snap.withinHardLimits(), snap.occupancySummary());
            }

            private long region() {
                return World.key(StreetNetwork.regionOf((int) Math.floor(player.pos.x)), StreetNetwork.regionOf((int) Math.floor(player.pos.z)));
            }
        }
    }

    // ------------------------------------------------------------------
    // 7. Saving and loading a city as more of it is explored
    // ------------------------------------------------------------------

    /**
     * A flight of eight kilometres that searches one building in each, saved and loaded after 1, 2,
     * 4 and 8. What the figures of a kilometre mean:
     * <ul>
     *   <li>{@code cold-save}: a save with no plan in the caches, as an autosave meets a city whose
     *       earlier places were left long ago; {@code warm-save}: one straight after another, so what is
     *       left is writing. Both go through the slot, with the backups rotated.</li>
     *   <li>{@code fresh-load}: the save opened from the title, with no world to protect.</li>
     *   <li>{@code f9-load}: the save opened over the world being played, which is read twice, first into
     *       an isolated game that proves it; {@code first} is over the journey's own full world, the rest
     *       over the one just loaded.</li>
     *   <li>{@code plans}: the plans one of them built, by kind; for a load those of the world that stays,
     *       so F9's proof plans about as many again. The journey goes on in the world F9 opened, whose
     *       slow ticks start over: it meets other people than the journey of the test above.</li>
     *   <li>{@code growth}: how much longer the median took after eight kilometres than after one, as a
     *       ratio and for each place the save gained.</li>
     *   <li>{@code discarded}: the saves and loads before the first kilometre's figures, which warm the
     *       compiler up and count nowhere. A slow first kilometre would make the growth look small.</li>
     * </ul>
     * They warm up most of the way, not all of it: only the unfiltered {@code cityPerformanceTest}, where
     * six tests have run before this one, gives a growth that a target may be set from or held against.
     */
    @Test
    @Order(7)
    void saveAndLoadAcrossAnExploredCity(@TempDir Path dir) throws Exception {
        Game g = city(GameMode.CREATIVE);
        g.player.abilities.setFlying(true);
        com.veylon.save.SaveSlots slots = new com.veylon.save.SaveSlots(dir.resolve("saves"));
        g.saves.useSlots(slots);
        g.saves.activate(1);
        Path save = slots.current(1);
        float x = g.player.pos.x, z = g.player.pos.z, speed = PlayerMovementSystem.FLY_FAST_SPEED;
        Samples coldAtOne = null, loadAtOne = null, cold = null, load = null, over = null;
        int placesAtOne = 0, places = 0, searched = 0;
        for (int km = 1; km <= 8; km++) {
            for (int f = 0; f < Math.round(1000f / speed / DT); f++) {
                x += speed * DT;
                HeadlessCityFrame.frame(g, x, CRUISE_Y, z);
            }
            searched += searchNearestBuilding(g, (int) x, (int) z);
            if (Integer.bitCount(km) != 1) { continue; }
            RuntimeBudgetSnapshot snap = RuntimeBudgetSnapshot.capture(g);
            places = snap.urbanEncounterRecords() + snap.urbanSiteRecords() + snap.visitedPlaces() + g.world.urban.containers.size();
            if (km == 1) {
                Samples coldSaves = new Samples(), loads = new Samples();
                for (int i = 0; i < 10; i++) {
                    g.world.urban.forgetPlans();
                    timedSave(g, coldSaves);
                }
                for (int i = 0; i < 5; i++) { timedLoad(save, loads); }
                report("save", "km=1 discarded cold-save %s fresh-load %s", spread(coldSaves), spread(loads));
            }
            cold = new Samples();
            load = new Samples();
            over = new Samples();
            Samples warm = new Samples();
            PlanCounts coldPlans = null, warmPlans = null, loadPlans = null;
            for (int i = 0; i < 5; i++) {
                g.world.urban.forgetPlans();
                coldPlans = timedSave(g, cold);
            }
            for (int i = 0; i < 3; i++) { warmPlans = timedSave(g, warm); }
            long bytes = Files.size(save);
            for (int i = 0; i < 3; i++) { loadPlans = timedLoad(save, load); }
            int chunks = g.world.loadedCount();
            for (int i = 0; i < 3; i++) {
                long t = System.nanoTime();
                assertTrue(g.saves.openActive().loaded(), "F9 opens the slot over the live city");
                over.add(ms(t));
            }
            g.player.abilities.setFlying(true);
            report("save", "km=%d bytes=%d places=%d (encounters=%d sites=%d visits=%d containers=%d) edits=%d searched=%d retained=%d",
                    km, bytes, places, snap.urbanEncounterRecords(), snap.urbanSiteRecords(), snap.visitedPlaces(),
                    g.world.urban.containers.size(), g.world.changedBlocks.size(), searched, chunks);
            report("save", "km=%d cold-save %s plans=%s", km, spread(cold), plans(coldPlans));
            report("save", "km=%d warm-save %s plans=%s", km, spread(warm), plans(warmPlans));
            report("save", "km=%d fresh-load %s plans=%s", km, spread(load), plans(loadPlans));
            report("save", "km=%d f9-load %s first=%.1f plans=%s", km, spread(over), over.first(), plans(g.world.urban.planned()));
            if (km == 1) {
                coldAtOne = cold;
                loadAtOne = load;
                placesAtOne = places;
            }
        }
        double saveGrowth = cold.pct(.5) / coldAtOne.pct(.5), loadGrowth = load.pct(.5) / loadAtOne.pct(.5);
        int gained = Math.max(1, places - placesAtOne);
        report("save", "growth 1 to 8 km: cold-save x%.2f, %.3fms a place; fresh-load x%.2f, %.3fms a place; %d places gained",
                saveGrowth, (cold.pct(.5) - coldAtOne.pct(.5)) / gained, loadGrowth, (load.pct(.5) - loadAtOne.pct(.5)) / gained,
                places - placesAtOne);
        assertTrue(places > placesAtOne, "the journey explores: " + placesAtOne + " places, then " + places);
        assertTrue(cold.pct(.5) <= TARGET_COLD_SAVE_MS, "cold save after eight kilometres: " + spread(cold));
        assertTrue(saveGrowth <= TARGET_COLD_SAVE_GROWTH, "cold saves grow with the city explored: x" + saveGrowth);
        assertTrue(load.pct(.5) <= TARGET_LOAD_MS, "load after eight kilometres: " + spread(load));
        assertTrue(over.pct(.5) <= TARGET_LOAD_MS, "F9 after eight kilometres: " + spread(over));
    }

    /** Saves into the active slot, adds its milliseconds to {@code into} and returns what it planned. */
    private static PlanCounts timedSave(Game g, Samples into) {
        PlanCounts before = g.world.urban.planned();
        long t = System.nanoTime();
        assertTrue(g.saves.saveActive(), "the travelled city saves into its slot");
        into.add(ms(t));
        return g.world.urban.planned().since(before);
    }

    /** Loads a save into a fresh game, adds its milliseconds to {@code into} and returns what it planned. */
    private static PlanCounts timedLoad(Path save, Samples into) {
        Game fresh = new Game();
        long t = System.nanoTime();
        assertTrue(SaveSystem.load(fresh, save), "the travelled city loads");
        into.add(ms(t));
        return fresh.world.urban.planned();
    }

    private static String spread(Samples s) {
        return String.format(Locale.ROOT, "{n=%d min=%.1f median=%.1f max=%.1f}ms", s.count(), s.pct(0), s.pct(.5), s.pct(1));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    static Game city(GameMode mode) {
        Game g = new Game();
        g.newWorld(SEED, true, WorldKind.CITY, mode);
        g.appState = Game.AppState.PLAYING;
        return g;
    }

    private static int props(Chunk c) {
        int n = 0;
        for (int y = 0; y < Chunk.SY; y++) {
            for (int lz = 0; lz < Chunk.SZ; lz++) {
                for (int lx = 0; lx < Chunk.SX; lx++) {
                    BlockType t = c.get(lx, y, lz);
                    if (t != BlockType.AIR && t.shape != BlockType.Shape.CUBE && t.shape != BlockType.Shape.LIQUID) { n++; }
                }
            }
        }
        return n;
    }

    static double ms(long start) { return (System.nanoTime() - start) / 1e6; }

    static double mib(long bytes) { return bytes / (1024.0 * 1024.0); }

    static long heapAfterGc() {
        for (int i = 0; i < 3; i++) { System.gc(); }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    static void report(String area, String format, Object... args) {
        System.out.println("[city-perf] " + area + " " + String.format(Locale.ROOT, format, args));
    }

    /** Millisecond samples, summarised as the native reports are: mean, p50, p95, p99 and max. */
    static final class Samples {
        private double[] v = new double[256];
        private int n;

        void add(double ms) {
            if (n == v.length) { v = Arrays.copyOf(v, n * 2); }
            v[n++] = ms;
        }

        void addAll(Samples other) {
            for (int i = 0; i < other.n; i++) { add(other.v[i]); }
        }

        int count() { return n; }

        double first() { return v[0]; }

        double pct(double fraction) {
            if (n == 0) { return 0; }
            double[] sorted = Arrays.copyOf(v, n);
            Arrays.sort(sorted);
            return sorted[Math.max(0, Math.min(n - 1, (int) Math.ceil(fraction * n) - 1))];
        }

        @Override
        public String toString() {
            double sum = 0, max = 0;
            for (int i = 0; i < n; i++) { sum += v[i]; max = Math.max(max, v[i]); }
            return String.format(Locale.ROOT, "{n=%d mean=%.3f p50=%.3f p95=%.3f p99=%.3f max=%.3f}",
                    n, n == 0 ? 0 : sum / n, pct(.5), pct(.95), pct(.99), max);
        }
    }
}
