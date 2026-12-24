package com.veylon;

import com.veylon.entity.GameMode;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.Chunk;
import com.veylon.world.VoxelClearance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Waking in a city whose ground floor is built over for as far as the search for a safe cell goes.
 * The search used to give up there: the player stayed dead, the card came back every three seconds,
 * and only the title led out of it.
 */
class UrbanBlockedRespawnTest {
    private static final float DT = 1f / 20f;

    @TempDir
    Path dir;

    /** A city session, journaled, with a block standing in every cell the ground-floor search looks at. */
    private Game blocked() {
        Game g = SurvivorWorldArena.session(SurvivorWorldArena.SEED, GameMode.SURVIVAL);
        g.saves.playtest().useFolder(dir.resolve("playtest"), PlaytestJournalFile.CAP);
        g.saves.playtest().permit(true);
        g.saves.playtest().settings().enabled = true;
        g.saves.playtest().start(PlaytestFormat.From.NEW);
        Vec3i anchor = g.world.urban.refugeAnchor;
        g.world.ensureChunks(anchor.x(), anchor.z(), 3, 10_000);
        for (int dx = -32; dx <= 32; dx++) {
            for (int dz = -32; dz <= 32; dz++) {
                g.world.setBlock(anchor.x() + dx, 41, anchor.z() + dz, BlockType.CONCRETE, true);
            }
        }
        return g;
    }

    /** Dies and lets the death card's timer run out, as {@link Game}'s frame does, for a while. */
    private static int deaths(Game g, float seconds) {
        g.player.killBy(false);
        int cards = 0;
        for (float t = 0; t < seconds; t += DT) {
            boolean before = g.appState == Game.AppState.DEATH;
            if (before && (g.deathTimer -= DT) <= 0) {
                g.respawn();
                g.appState = Game.AppState.PLAYING;
                before = false;
            }
            g.playStep(DT, DT);
            if (!before && g.appState == Game.AppState.DEATH) {
                cards++;
            }
        }
        return cards;
    }

    @Test
    void theSurvivorWakesAboveABlockedGroundFloorInsteadOfStayingDead() throws Exception {
        Game g = blocked();
        assertEquals(1, deaths(g, 10), "one death, one card");
        assertFalse(g.player.dead);
        assertTrue(g.player.health > 0);
        Vec3i anchor = g.world.urban.refugeAnchor;
        assertTrue(g.player.pos.y > 41.9f, "above the blocks: " + g.player.pos);
        assertTrue(anchor.distSq(g.player.pos.x, anchor.y(), g.player.pos.z) < 4, "at the refuge itself: " + g.player.pos);
        assertFalse(VoxelClearance.collides(g.world, g.player.pos.x, g.player.pos.y + 0.01f, g.player.pos.z, .6f, 1.8f, true),
                "standing free");
        List<String> lines = Files.readAllLines(dir.resolve("playtest/journal.txt"));
        assertEquals(1, lines.stream().filter(l -> l.startsWith("death ")).count(), lines::toString);
        assertEquals(1, lines.stream().filter(l -> l.startsWith("respawn ")).count(), lines::toString);
    }

    @Test
    void aColumnWithNowhereToStandIsPassedOver() {
        Game g = blocked();
        Vec3i anchor = g.world.urban.refugeAnchor;
        for (int y = 42; y < Chunk.SY; y++) {
            g.world.setBlock(anchor.x(), y, anchor.z(), BlockType.CONCRETE, true);
        }
        g.world.setBlock(anchor.x(), Chunk.SY - 1, anchor.z(), BlockType.TORCH, true);
        assertEquals(1, deaths(g, 10));
        assertFalse(g.player.dead);
        assertTrue(g.player.pos.y > 41.9f && g.player.pos.y < 60, "beside it, not on top of the world: " + g.player.pos);
    }

    @Test
    void anOpenGroundFloorIsStillWhereTheyWake() {
        Game g = SurvivorWorldArena.session(SurvivorWorldArena.SEED, GameMode.SURVIVAL);
        Vec3i anchor = g.world.urban.refugeAnchor;
        for (int y = 41; y <= 42; y++) {
            g.world.setBlock(anchor.x(), y, anchor.z(), BlockType.CONCRETE, true);
        }
        assertEquals(1, deaths(g, 5));
        assertFalse(g.player.dead);
        assertEquals(41, g.player.pos.y, 0.1f, "beside the blocked bed, on the ground floor");
    }
}
