package com.veylon.world;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where work is wanted ahead of a traveller: by position alone, in chunks, heading by heading. */
class TravelWindowTest {
    private static final int[][] HEADINGS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** A window at a chunk with a heading, reached as a traveller would. */
    private static TravelWindow at(int cx, int cz, int radius, int[] heading) {
        TravelWindow w = new TravelWindow();
        float x = cx * 16 + 8.5f, z = cz * 16 + 8.5f;
        w.follow(x - heading[0] * 5, z - heading[1] * 5, radius);
        w.follow(x, z, radius);
        return w;
    }

    @Test
    void stepsCountTheChunkRowsUntilGroundIsStreamed() {
        Random rng = new Random(6);
        for (int[] h : HEADINGS) {
            for (int i = 0; i < 4_000; i++) {
                int radius = 5 + rng.nextInt(7), cx = rng.nextInt(41) - 20, cz = rng.nextInt(41) - 20;
                TravelWindow w = at(cx, cz, radius, h);
                int x0 = cx * 16 + rng.nextInt(640) - 320, z0 = cz * 16 + rng.nextInt(640) - 320;
                int x1 = x0 + rng.nextInt(40), z1 = z0 + rng.nextInt(40);
                int expected = TravelWindow.OUT;
                for (int k = TravelWindow.LEAD_CHUNKS; k >= 0; k--) {
                    if (streamed(cx + k * h[0], cz + k * h[1], radius, x0, z0, x1, z1)) { expected = k; }
                }
                if (streamed(cx, cz, radius + 1, x0, z0, x1, z1) && (expected == TravelWindow.OUT || expected > TravelWindow.ASIDE)) {
                    expected = TravelWindow.ASIDE;
                }
                assertEquals(expected, w.steps(x0, z0, x1, z1), h[0] + "," + h[1] + " radius " + radius);
                if (expected != TravelWindow.OUT) {
                    assertTrue(x1 >= w.minX() && x0 <= w.maxX() && z1 >= w.minZ() && z0 <= w.maxZ(), "inside the bounds it names");
                }
            }
        }
    }

    /** Whether any cell of the ground lies in a chunk that streaming keeps round a chunk. */
    private static boolean streamed(int cx, int cz, int radius, int x0, int z0, int x1, int z1) {
        for (int z = cz - radius; z <= cz + radius; z++) {
            for (int x = cx - radius; x <= cx + radius; x++) {
                if (x1 >= x * 16 && x0 <= x * 16 + 15 && z1 >= z * 16 && z0 <= z * 16 + 15) { return true; }
            }
        }
        return false;
    }

    @Test
    void itChangesOnlyWithTheChunkTheHeadingTheRadiusOrAJump() {
        TravelWindow w = new TravelWindow();
        assertTrue(w.follow(8, 8, 7), "the first point is new");
        assertTrue(w.jumped());
        assertFalse(w.follow(8, 8, 7), "standing still");
        assertFalse(w.follow(10, 8, 7), "two blocks tell no heading");
        assertFalse(w.jumped());
        assertTrue(w.follow(12.5f, 8, 7), "four do: east");
        assertFalse(w.follow(15, 9, 7), "on in the same chunk");
        assertTrue(w.follow(16.1f, 9, 7), "the next chunk");
        assertFalse(w.follow(17, 9.5f, 7));
        assertTrue(w.follow(17, 13.5f, 7), "a turn to the south");
        assertTrue(w.follow(17, 13.5f, 8), "another render distance");
        assertFalse(w.follow(17, 13.5f, 8));
        assertTrue(w.follow(17 + 33, 13.5f, 8), "a teleport");
        assertTrue(w.jumped());
        assertEquals(TravelWindow.OUT, w.steps((3 + 8 + 2) * 16, 0, (3 + 8 + 2) * 16, 0), "and it has no heading yet");
    }

    @Test
    void theHeadingIsTheNearestOfEight() {
        for (int degrees = 0; degrees < 360; degrees += 5) {
            double a = Math.toRadians(degrees);
            TravelWindow w = new TravelWindow();
            w.follow(8, 8, 7);
            // Within the chunk, so only the heading can bring the rows ahead in.
            w.follow(8 + (float) Math.cos(a) * 6.5f, 8 + (float) Math.sin(a) * 6.5f, 7);
            double eighth = Math.toRadians(Math.round(degrees / 45.0) * 45);
            int dx = (int) Math.round(Math.cos(eighth)), dz = (int) Math.round(Math.sin(eighth));
            int x = dx * (7 + 4) * 16, z = dz * (7 + 4) * 16;
            assertEquals(TravelWindow.LEAD_CHUNKS, w.steps(x, z, x, z), degrees + " degrees");
        }
    }
}
