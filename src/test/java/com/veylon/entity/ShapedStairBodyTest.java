package com.veylon.entity;

import com.veylon.world.BlockType;
import com.veylon.world.World;
import com.veylon.world.WorldKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShapedStairBodyTest {
    @Test
    void aFallenBodyRestsOnTheLowTreadAndProjectionDoesNotPushItIntoTheMissingCube() {
        World world = new World(7, WorldKind.CITY);
        world.getOrCreateChunk(0, 0);
        clear(world);
        world.setBlock(8, 50, 8, BlockType.STAIRS_EAST, true);
        RagdollCollision collision = new RagdollCollision();
        collision.move(world, 8.2f, 52, 8.5f, 0, -2, 0, .1f, .1f);
        assertTrue(collision.grounded);
        assertEquals(50.6f, collision.y, .002f);
        assertFalse(collision.blocked(world, 8.2f, 50.8f, 8.5f, .1f, .1f));
        collision.project(world, 8.2f, 50.8f, 8.5f, .1f);
        assertEquals(50.8f, collision.y, .001f);
        collision.project(world, 8.2f, 50.55f, 8.5f, .1f);
        assertTrue(collision.grounded);
        assertEquals(50.6f, collision.y, .01f);
    }

    /** Clears the cells around the tread: the city stands there, where the datum held air. */
    static void clear(World world) {
        for (int x = 4; x <= 12; x++) {
            for (int z = 4; z <= 12; z++) {
                for (int y = 46; y <= 56; y++) {
                    world.setBlock(x, y, z, BlockType.AIR, true);
                }
            }
        }
    }
}
