package com.veylon;

import com.veylon.gfx.FrameProfiler;
import com.veylon.gfx.GraphicsSettings;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.qa.RuntimeBudgetSnapshot;
import com.veylon.save.SaveSlots;
import com.veylon.settlement.Settlement;
import com.veylon.settlement.SettlementPlanner;
import com.veylon.settlement.SettlementType;
import com.veylon.simulation.WeatherSystem;
import com.veylon.util.AppPaths;
import com.veylon.world.BlockType;
import com.veylon.world.Chunk;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * The release smoke, which ships with the game so that a package can be checked as players get it.
 *
 * <p>{@code VEYLON_SMOKE=<seconds>} runs a scripted session and then throws if
 * anything went wrong, so a broken build fails packaging rather than shipping.
 * The script exercises the parts most likely to break silently: a world edit
 * and an equip, an isolated save, a load of that save, an ignited log stack
 * under a forced storm to stress fire and weather together, and, in the wilderness, a fortress
 * approach. Its phases are wall-clock scheduled rather than frame-counted, so
 * the same script covers the same ground on fast and slow machines.
 *
 * <p>{@link AutomatedRunDriver} creates it only when {@code VEYLON_SMOKE} is set, so an ordinary
 * session neither samples nor allocates anything here.
 */
final class ReleaseSmoke {

    private static final double MIN_SMOKE_SECONDS = 6;
    private static final int FORTRESS_SEARCH_RADIUS_REGIONS = 24;
    private static final double FORTRESS_APPROACH_SECONDS = 12.0;

    private final Game game;
    /** What the smoke adds in Creative: the body must stay unhurt and a short flight cross terrain. */
    private final SmokeFlight flight;
    private double smokeSeconds = MIN_SMOKE_SECONDS;
    /** Optional device exercise emits sound only; it cannot damage entities or change terrain. */
    private final boolean audioQa;
    private double nextAudioProbe;

    private int smokePhase;
    private boolean smokeSaveOk;
    private boolean smokeLoadOk;
    private String smokeGateFailure;
    /**
     * The release smoke's own folder of slots (0.9.1 milestone 04): it saves into and loads slot 1
     * there through the slots' own path, backups included, and never touches the player's slots,
     * since it runs without an isolated data directory.
     */
    private final SaveSlots smokeSlots =
            new SaveSlots(AppPaths.dataDirectory().resolve("build/qa/smoke-slots"));

    // Render statistics sampled across the run.
    private long profiledRenderFrames;
    private long drawCallSum;
    private double triangleSum;
    private int peakDrawCalls;
    private long peakTriangles;
    private int peakParticles;
    private int peakChunks;
    private long particleDrawCallSum;
    private int peakParticleDrawCalls;
    private int peakResidentChunkMeshes;

    /** Dedicated release-smoke sample while streaming toward a generated fortress. */
    private final FrameProfiler fortressApproachProfiler = new FrameProfiler();
    private final Vector3f fortressApproachStart = new Vector3f();
    private final Vector3f fortressApproachEnd = new Vector3f();
    private Settlement smokeFortress;
    private double fortressApproachStarted;
    private boolean fortressApproaching;
    private boolean fortressApproachComplete;
    private long fortressApproachMeshStart;
    private int fortressApproachChunkStart;

    /**
     * @param seconds {@code VEYLON_SMOKE}: how long the session runs before it reports
     * @param audioQa whether {@code VEYLON_AUDIO_QA=1} asks for the audio device exercise too
     */
    ReleaseSmoke(Game game, String seconds, boolean audioQa) {
        this.game = game;
        this.flight = new SmokeFlight(game);
        this.audioQa = audioQa;
        try {
            smokeSeconds = Math.max(MIN_SMOKE_SECONDS, Double.parseDouble(seconds));
        } catch (NumberFormatException ignored) {
            // An unparseable duration means "just run the default length".
        }
    }

    /** Clears smoke-run accumulators before the loop starts sampling. */
    void begin() {
        flight.beginSession();
        fortressApproachProfiler.reset();
        smokeFortress = null;
        fortressApproaching = false;
        fortressApproachComplete = false;
    }

    /** Adds the frame just rendered to the statistics the report prints. */
    void sampleRenderStats() {
        if (game.world == null || !game.appState.rendersWorld()) {
            return;
        }
        profiledRenderFrames++;
        int uiDraws = game.ui.drawCallsLastFrame();
        drawCallSum += game.renderer.drawCalls + uiDraws;
        triangleSum += game.renderer.trianglesRendered;
        peakDrawCalls = Math.max(peakDrawCalls, game.renderer.drawCalls + uiDraws);
        peakTriangles = Math.max(peakTriangles, game.renderer.trianglesRendered);
        peakParticles = Math.max(peakParticles, game.renderer.particlesDrawn);
        peakChunks = Math.max(peakChunks, game.renderer.chunksRendered);
        particleDrawCallSum += game.renderer.particleDrawCalls;
        peakParticleDrawCalls = Math.max(peakParticleDrawCalls, game.renderer.particleDrawCalls);
        peakResidentChunkMeshes = Math.max(peakResidentChunkMeshes, Chunk.meshedChunks());
    }

    /**
     * Advances the scripted session after a frame. A Creative death ends play, so the body is
     * sampled before the guard that waits for it.
     */
    void advance(double elapsed, double now) {
        flight.sampleBody();
        if (game.world == null || game.appState != Game.AppState.PLAYING) {
            return;
        }
        flight.updateSmokeFlight(elapsed);
        if (audioQa && elapsed > nextAudioProbe) {
            nextAudioProbe = elapsed + 1;
            game.audio.scheduleThunder(game.player.pos.x + 60, game.player.pos.y, game.player.pos.z);
            for (int i = 0; i < 24; i++) game.audio.playFootstep(BlockType.GRASS, false);
            game.audio.playExplosion(game.player.pos.x + 12, game.player.pos.y - 3, game.player.pos.z);
            for (int i = 0; i < 3; i++) game.audio.playGunshot(i == 0,
                    game.player.pos.x + 12 + i, game.player.pos.y - 3, game.player.pos.z);
        }
        if (smokePhase == 0 && elapsed > 2.5) {
            smokePhase = 1;
            game.world.setBlock((int) game.player.pos.x + 2, (int) game.player.pos.y + 1,
                    (int) game.player.pos.z + 2, BlockType.TORCH, true);
            game.player.inventory.add(ItemType.HIDE_COAT, 1);
            equipFromInventoryFirst(ItemType.HIDE_COAT);
            flight.beforeSave();
            smokeSaveOk = smokeSlots.save(game, 1);
            System.out.println("[smoke] isolated save=" + smokeSaveOk + " path=" + smokeSlots.current(1));
        }
        if (smokePhase == 1 && elapsed > 4.0) {
            smokePhase = 2;
            if (audioQa) game.audio.scheduleThunder(game.player.pos.x + 500, game.player.pos.y, game.player.pos.z);
            smokeLoadOk = smokeSlots.open(game, 1).loaded();
            flight.afterLoad(smokeLoadOk);
            if (audioQa && game.audio.pendingWeatherSounds() != 0) {
                throw new IllegalStateException("Old-world weather audio survived load");
            }
            System.out.println("[smoke] isolated load=" + smokeLoadOk + " path=" + smokeSlots.current(1));
        }
        if (smokePhase == 2 && elapsed > 5.0) {
            smokePhase = 3;
            igniteStressStack();
        }
        if (smokePhase == 3 && elapsed > 7.0) {
            smokePhase = 4;
            beginSmokeFortressApproach(now);
        }
        if (elapsed > smokeSeconds) {
            game.window.pollGlErrors("smoke-gate");
            smokeGateFailure = emitSmokeReport(smokeSeconds, smokeSaveOk, smokeLoadOk);
            game.window.requestClose();
        }
    }

    /** Stresses fire and storm together: a small wooden stack, then a torch to it. */
    private void igniteStressStack() {
        int fx = (int) game.player.pos.x + 4;
        int fz = (int) game.player.pos.z + 4;
        // A city's column top may be a tree crown; its plan knows the ground.
        int fy = (game.world.isUrban() ? game.world.urban.groundY(fx, fz)
                : game.world.surfaceHeight(fx, fz)) + 1;
        game.world.setBlock(fx, fy, fz, BlockType.LOG, true);
        game.world.setBlock(fx, fy + 1, fz, BlockType.LOG, true);
        game.world.setBlock(fx + 1, fy, fz, BlockType.PLANK, true);
        game.fire.ignite(game, fx, fy, fz);
        System.out.println("[smoke] ignited log stack at " + fx + "," + fy + "," + fz);
        game.weather.next = WeatherSystem.Weather.STORM;
        game.weather.blend = 0.6f;
    }

    /** Moves the first matching equippable stack from the inventory into its slot. */
    private void equipFromInventoryFirst(ItemType type) {
        for (int i = 0; i < game.player.inventory.size(); i++) {
            ItemStack s = game.player.inventory.get(i);
            if (s != null && s.type == type && s.type.isEquippable()) {
                game.player.inventory.set(i, null);
                game.player.equipment[s.type.equipSlot.ordinal()] = s;
                return;
            }
        }
    }

    /** Samples the dedicated fortress-approach profiler while the route is active. */
    void recordFortressApproach(double rawDt, double now) {
        if (!fortressApproaching) {
            return;
        }
        fortressApproachProfiler.record(rawDt);
        updateSmokeFortressApproach(now);
    }

    /**
     * Emits the benchmark/smoke report and returns a failure description, or
     * {@code null} when every release gate passed.
     */
    private String emitSmokeReport(double duration, boolean saveOk, boolean loadOk) {
        FrameProfiler.Snapshot timing = game.frameProfiler.snapshot();
        FrameProfiler.Snapshot fortressTiming = fortressApproachProfiler.snapshot();
        double avgDraws = profiledRenderFrames == 0 ? 0 : drawCallSum / (double) profiledRenderFrames;
        double avgTriangles = profiledRenderFrames == 0 ? 0 : triangleSum / profiledRenderFrames;
        double avgParticleDraws = profiledRenderFrames == 0 ? 0
                : particleDrawCallSum / (double) profiledRenderFrames;
        boolean iconsOk = game.ui.iconAtlas().itemIconCount() == ItemType.values().length
                && game.ui.iconAtlas().validationErrors().isEmpty();
        boolean glOk = game.window.glErrorCount() == 0 && game.window.glDebugErrorCount() == 0;
        boolean target60 = timing.averageFps() >= 60.0;
        double minimumFps = Math.max(60.0, configuredMinimumSmokeFps());
        boolean performanceOk = timing.averageFps() >= minimumFps;
        boolean materialsOk = com.veylon.gfx.MaterialRegistry.errors().isEmpty();
        RuntimeBudgetSnapshot runtime = RuntimeBudgetSnapshot.capture(game);
        boolean runtimeBoundsOk = runtime.withinHardLimits();
        boolean fortressApproachOk = game.world.isUrban()
                || fortressApproachComplete && smokeFortress != null
                && fortressTiming.frames() > 0 && fortressTiming.averageFps() >= 60.0;

        System.out.printf(Locale.ROOT,
                "[benchmark] resolution=%dx%d duration=%.1fs seed=%d avgFps=%.1f avgMs=%.2f "
                        + "p95Ms=%.2f p99Ms=%.2f maxMs=%.2f target60=%s minFps=%.1f performanceGate=%s%n",
                game.window.framebufferWidth(), game.window.framebufferHeight(), duration,
                game.sessionSeed, timing.averageFps(), timing.averageMs(), timing.p95Ms(),
                timing.p99Ms(), timing.maxMs(), target60, minimumFps, performanceOk);
        GraphicsSettings settings = game.renderer.settings;
        System.out.printf(Locale.ROOT,
                "[benchmark] settings={renderDistance=%d shadows=%d bloom=%s fxaa=%s particles=%.2f "
                        + "fov=%.0f uiScale=%.2f vsync=%s fullscreen=%s motion=%.2f}%n",
                settings.renderDistance, settings.shadowQuality, settings.bloom, settings.fxaa,
                settings.particleDensity, settings.fov, settings.uiScale, settings.vsync,
                settings.fullscreen, settings.motion);
        System.out.printf(Locale.ROOT,
                "[benchmark] avgDrawCalls=%.1f peakDrawCalls=%d avgTriangles=%.0f peakTriangles=%d "
                        + "peakChunks=%d peakParticles=%d particleSubmissionsAvg=%.2f "
                        + "particleSubmissionsPeak=%d loadedChunks=%d liveParticles=%d%n",
                avgDraws, peakDrawCalls, avgTriangles, peakTriangles, peakChunks, peakParticles,
                avgParticleDraws, peakParticleDrawCalls, game.world.loadedCount(),
                game.particles.count);
        System.out.printf(Locale.ROOT,
                "[benchmark] chunkMeshes={rebuilt=%d deleted=%d peakResident=%d loadedBlockChunks=%d}%n",
                game.renderer.chunkMeshRebuildsTotal, game.chunkMeshDeletes,
                peakResidentChunkMeshes, game.world.loadedCount());
        System.out.println("[benchmark] context=" + game.window.glContextSummary());
        System.out.println("[smoke] save=" + saveOk + " load=" + loadOk
                + " assets={materials=" + com.veylon.gfx.MaterialRegistry.materialCount()
                + " fontGlyphs=" + game.ui.fontRenderer().glyphCount()
                + " itemIcons=" + game.ui.iconAtlas().itemIconCount() + "/" + ItemType.values().length + "}"
                + " glErrors=" + game.window.glErrorCount()
                + " khrErrors=" + game.window.glDebugErrorCount()
                + " creatures=" + game.entities.creatureCount() + " npcs=" + game.entities.npcCount()
                + " tracks=" + game.entities.tracks.size() + " fires=" + game.fire.count());
        System.out.println("[smoke] runtime=" + runtime.occupancySummary()
                + " withinHardLimits=" + runtimeBoundsOk);
        System.out.println("[smoke] hardLimits={" + RuntimeBudgetSnapshot.hardLimitSummary() + "}");
        System.out.println("[smoke] fortressPlan=" + deterministicFortressSnapshot());
        System.out.printf(Locale.ROOT,
                "[smoke] fortressApproach={complete=%s,id=%s,frames=%d,avgFps=%.1f,"
                        + "p95Ms=%.2f,p99Ms=%.2f,maxMs=%.2f,meshRebuilds=%d,"
                        + "loadedChunkDelta=%d} target60=%s%n",
                fortressApproachComplete,
                smokeFortress == null ? "none" : Long.toUnsignedString(smokeFortress.id),
                fortressTiming.frames(), fortressTiming.averageFps(), fortressTiming.p95Ms(),
                fortressTiming.p99Ms(), fortressTiming.maxMs(),
                Math.max(0, game.renderer.chunkMeshRebuildsTotal - fortressApproachMeshStart),
                game.world.loadedCount() - fortressApproachChunkStart, fortressApproachOk);

        StringBuilder failure = new StringBuilder();
        flight.appendSmokeFailure(failure);
        if (!saveOk) failure.append("isolated save failed; ");
        if (!loadOk) failure.append("isolated load failed; ");
        if (!materialsOk) failure.append("material validation failed; ");
        if (!iconsOk) failure.append("item icon validation failed; ");
        if (!performanceOk) failure.append(String.format(Locale.ROOT,
                "average FPS %.1f below required %.1f; ", timing.averageFps(), minimumFps));
        if (!glOk) failure.append("OpenGL errors observed; ");
        if (!runtimeBoundsOk) failure.append("runtime collection limit exceeded; ");
        if (!fortressApproachOk) {
            failure.append("generated-fortress approach did not sustain 60 FPS; ");
        }
        return failure.isEmpty() ? null : failure.toString();
    }

    /**
     * Starts the deterministic smoke route outside the nearest planned fortress.
     * The route remains outside the wall so it measures normal chunk streaming,
     * settlement activation, structure meshing and rendering without fabricating
     * a cleared/disabled combat state.
     */
    private void beginSmokeFortressApproach(double now) {
        Settlement planned = nearestPlannedFortress();
        if (planned == null) {
            System.out.println("[smoke] no fortress found for approach inside "
                    + FORTRESS_SEARCH_RADIUS_REGIONS + " regions");
            return;
        }
        smokeFortress = game.world.settlementForRegion(planned.regionX, planned.regionZ);
        if (smokeFortress == null || smokeFortress.type != SettlementType.FORTRESS) {
            smokeFortress = null;
            System.out.println("[smoke] planned fortress failed deterministic registration");
            return;
        }
        game.world.layoutFor(smokeFortress);

        float dx = game.spawnPos.x - (smokeFortress.center.x() + 0.5f);
        float dz = game.spawnPos.z - (smokeFortress.center.z() + 0.5f);
        float length = (float) Math.sqrt(dx * dx + dz * dz);
        if (length < 0.001f) {
            dx = 0;
            dz = 1;
            length = 1;
        }
        dx /= length;
        dz /= length;
        float centerX = smokeFortress.center.x() + 0.5f;
        float centerZ = smokeFortress.center.z() + 0.5f;
        fortressApproachStart.set(centerX + dx * 180f, 0, centerZ + dz * 180f);
        fortressApproachEnd.set(centerX + dx * 65f, 0, centerZ + dz * 65f);
        fortressApproachStarted = now;
        fortressApproachMeshStart = game.renderer.chunkMeshRebuildsTotal;
        fortressApproachChunkStart = game.world.loadedCount();
        fortressApproachProfiler.reset();
        fortressApproaching = true;
        placeSmokePlayerAt(fortressApproachStart.x, fortressApproachStart.z);
        System.out.println("[smoke] fortress approach started id="
                + Long.toUnsignedString(smokeFortress.id) + " center="
                + smokeFortress.center.x() + "," + smokeFortress.center.z());
    }

    private void updateSmokeFortressApproach(double now) {
        float progress = (float) Math.min(1.0,
                Math.max(0.0, (now - fortressApproachStarted) / FORTRESS_APPROACH_SECONDS));
        float x = fortressApproachStart.x
                + (fortressApproachEnd.x - fortressApproachStart.x) * progress;
        float z = fortressApproachStart.z
                + (fortressApproachEnd.z - fortressApproachStart.z) * progress;
        placeSmokePlayerAt(x, z);
        if (progress >= 1f) {
            fortressApproaching = false;
            fortressApproachComplete = true;
            System.out.println("[smoke] fortress approach completed at distance="
                    + Math.round(Math.sqrt(
                            smokeFortress.distSqTo(game.player.pos.x, game.player.pos.z))));
        }
    }

    private void placeSmokePlayerAt(float x, float z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        float y = game.world.generator.heightAt(blockX, blockZ) + 1.4f;
        game.player.pos.set(x, y, z);
        game.player.vel.zero();
    }

    /**
     * Stable planner-level fortress marker for comparing smoke runs without
     * mutating the loaded-chunk frontier merely to collect the metric.
     */
    private String deterministicFortressSnapshot() {
        Settlement settlement = nearestPlannedFortress();
        if (game.world.isUrban()) {
            return "{available=false,world=city}";
        }
        if (settlement == null) {
            return "{available=false,searchRadiusRegions=" + FORTRESS_SEARCH_RADIUS_REGIONS + "}";
        }
        double distance = Math.sqrt(settlement.distSqTo(game.spawnPos.x, game.spawnPos.z));
        boolean registered = game.world.settlements.containsKey(settlement.id);
        return String.format(Locale.ROOT,
                "{available=true,id=%d,region=%d,%d,center=%d,%d,distance=%.0f,registered=%s}",
                settlement.id, settlement.regionX, settlement.regionZ,
                settlement.center.x(), settlement.center.z(), distance, registered);
    }

    private Settlement nearestPlannedFortress() {
        if (game.world == null || game.world.isUrban()) {
            return null;
        }
        int originRx = SettlementPlanner.regionOfBlock((int) Math.floor(game.spawnPos.x));
        int originRz = SettlementPlanner.regionOfBlock((int) Math.floor(game.spawnPos.z));
        for (int radius = 0; radius <= FORTRESS_SEARCH_RADIUS_REGIONS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    Settlement settlement = SettlementPlanner.plan(
                            game.world.seed, game.world.generator, originRx + dx, originRz + dz);
                    if (settlement == null || settlement.type != SettlementType.FORTRESS) {
                        continue;
                    }
                    return settlement;
                }
            }
        }
        return null;
    }

    /** Optional stricter release gate layered over the mandatory 60 FPS target. */
    private double configuredMinimumSmokeFps() {
        String configured = System.getenv("VEYLON_MIN_FPS");
        if (configured == null || configured.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Double.parseDouble(configured.trim()));
        } catch (NumberFormatException e) {
            System.err.println("[smoke] ignoring invalid VEYLON_MIN_FPS='" + configured + "'");
            return 0;
        }
    }

    /**
     * Fails the build if the smoke session found anything wrong. Called after
     * resource teardown, so GL errors raised by deletion are counted too — that
     * is a real class of leak and the last chance to see it.
     */
    void assertGatePassed() {
        if (game.window.glErrorCount() != 0 || game.window.glDebugErrorCount() != 0) {
            smokeGateFailure = smokeGateFailure == null
                    ? "OpenGL errors observed during resource cleanup"
                    : smokeGateFailure + "OpenGL errors observed during resource cleanup; ";
        }
        if (smokeGateFailure != null) {
            throw new IllegalStateException("Graphics smoke gate failed: " + smokeGateFailure);
        }
    }
}
