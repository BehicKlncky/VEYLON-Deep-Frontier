package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.entity.HarmSource;
import com.veylon.entity.PlayerMovementSystem;
import com.veylon.world.Chunk;

import java.util.Locale;

/**
 * What the release smoke checks only in Creative: that nothing hurts the player, that mode, mark and
 * flight survive the isolated load, and that a short flight crosses loaded terrain. These
 * observations belong to the automated session, so a smoke load must not erase them;
 * {@link #beginSession} resets them. They never consume an outcome RNG stream.
 */
final class SmokeFlight {
    /** The smoke flight starts after the isolated load and ends before the fortress route moves the player. */
    private static final double SMOKE_FLIGHT_START_SECONDS = 5.2;
    private static final double SMOKE_FLIGHT_END_SECONDS = 6.8;
    private static final double SMOKE_FLIGHT_CLIMB_SECONDS = 1.0;
    /** Blocks east of its start, more than the whole run, that a city's smoke flight is lifted clear of. */
    private static final int SMOKE_FLIGHT_REACH = 48;
    private static final float EAST_YAW = 90f;

    private final Game game;
    private final PlayerMovementSystem.Command flight = new PlayerMovementSystem.Command();
    private boolean creative;
    private boolean damaged;
    private boolean restored;
    private int samples;

    // The flight itself.
    private double lastFlightSample = -1;
    private int flightFrames;
    private int chunksCrossed;
    private int lastChunkX;
    private int lastChunkZ;
    private boolean enteredUnloaded;
    private boolean smokeFlightEnded;

    SmokeFlight(Game game) { this.game = game; }

    void beginSession() {
        creative = game.player != null && game.player.abilities.invulnerable();
        damaged = false;
        restored = false;
        samples = 0;
        lastFlightSample = -1;
        flightFrames = 0;
        chunksCrossed = 0;
        enteredUnloaded = false;
        smokeFlightEnded = false;
    }

    void sampleBody() {
        if (!creative) return;
        samples++;
        damaged |= game.player == null || game.player.dead
                || game.player.health != game.player.maxHealth || game.player.damageFlash != 0;
    }

    void beforeSave() {
        if (!creative) return;
        game.player.abilities.setFlying(true);
        game.player.hurt(200, false);
        game.player.hurtPhysical(game, 200, true, HarmSource.UNKNOWN);
        sampleBody();
    }

    void afterLoad(boolean loaded) {
        if (!creative) return;
        restored = loaded && game.gameMode() == GameMode.CREATIVE && game.creativeMarked()
                && game.player.abilities.flying();
        sampleBody();
        game.player.abilities.setFlying(false);
    }

    /** R14 smoke exercise: a short fast flight east that must cross terrain on loaded columns. */
    void updateSmokeFlight(double elapsed) {
        if (!creative || elapsed < SMOKE_FLIGHT_START_SECONDS || smokeFlightEnded) return;
        if (elapsed > SMOKE_FLIGHT_END_SECONDS) {
            game.player.abilities.setFlying(false);
            smokeFlightEnded = true;
            return;
        }
        if (flightFrames == 0) {
            game.player.abilities.setFlying(true);
            liftClearOfTheCity();
        }
        boolean climb = elapsed < SMOKE_FLIGHT_START_SECONDS + SMOKE_FLIGHT_CLIMB_SECONDS;
        flight.set(EAST_YAW, true, false, false, false, true, false, climb, false);
        fly(flightStep(elapsed));
    }

    /**
     * A city starts the player in its refuge, under a roof and between walls, where the smoke's
     * flight east keeps colliding and, on some seeds, crosses no chunk at all (0.9.1 B18). In a city
     * the flight therefore starts two blocks above the highest loaded column on its way east, staged
     * and printed; the wilderness starts in the open and is unchanged.
     */
    private void liftClearOfTheCity() {
        if (!game.world.isUrban()) return;
        int x = (int) Math.floor(game.player.pos.x), z = (int) Math.floor(game.player.pos.z);
        int top = (int) Math.floor(game.player.pos.y);
        for (int dx = 0; dx <= SMOKE_FLIGHT_REACH; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Chunk chunk = game.world.getChunk(Math.floorDiv(x + dx, Chunk.SX), Math.floorDiv(z + dz, Chunk.SZ));
                if (chunk != null) {
                    top = Math.max(top, chunk.height(Math.floorMod(x + dx, Chunk.SX), Math.floorMod(z + dz, Chunk.SZ)));
                }
            }
        }
        float from = game.player.pos.y;
        game.player.pos.y = Math.max(from, top + 2f);
        game.player.vel.zero();
        System.out.println(String.format(Locale.ROOT,
                "[smoke] staged city flight start above the roofs east: y %.1f -> %.1f", from, game.player.pos.y));
    }

    void appendSmokeFailure(StringBuilder failure) {
        if (!creative) return;
        System.out.println("[smoke] creative={mode=" + game.gameMode().id
                + ",marked=" + game.creativeMarked() + ",restoredModeMarkFlight=" + restored
                + ",damaged=" + damaged + ",bodySamples=" + samples
                + ",flightFrames=" + flightFrames + ",flightChunks=" + chunksCrossed
                + ",enteredUnloaded=" + enteredUnloaded + "}");
        if (!restored) failure.append("Creative mode, mark or flight did not survive load; ");
        if (damaged || samples == 0) failure.append("Creative damage/death check failed; ");
        if (flightFrames == 0 || chunksCrossed == 0 || enteredUnloaded) {
            failure.append("Creative smoke flight did not cross loaded terrain; ");
        }
    }

    private float flightStep(double elapsed) {
        float dt = lastFlightSample < 0 ? 0f : (float) Math.min(0.1, elapsed - lastFlightSample);
        lastFlightSample = elapsed;
        return dt;
    }

    private void fly(float dt) {
        if (flightFrames == 0) {
            lastChunkX = chunkX();
            lastChunkZ = chunkZ();
        }
        game.applyMovementCommand(flight, dt);
        flightFrames++;
        int cx = chunkX(), cz = chunkZ();
        enteredUnloaded |= game.world.getChunk(cx, cz) == null;
        if (cx != lastChunkX || cz != lastChunkZ) {
            chunksCrossed++;
            lastChunkX = cx;
            lastChunkZ = cz;
        }
    }

    private int chunkX() {
        return Math.floorDiv((int) Math.floor(game.player.pos.x), Chunk.SX);
    }

    private int chunkZ() {
        return Math.floorDiv((int) Math.floor(game.player.pos.z), Chunk.SZ);
    }
}
