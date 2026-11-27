package com.veylon.save;

import com.veylon.Game;
import com.veylon.entity.GameMode;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.World;
import com.veylon.world.urban.DistrictMap;
import com.veylon.world.urban.DistrictPlan;
import com.veylon.world.urban.UrbanDatum;
import com.veylon.world.urban.UrbanDistrict;
import com.veylon.world.urban.UrbanOverlay;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The districts of the city (milestone 13): what a survivor does to the districts' overlays
 * (scraping contamination, breaching a cordon, draining a flooded street) survives a save and a
 * load as ordinary recorded edits.
 */
class UrbanDistrictSaveTest {
    private static final int Y = UrbanDatum.STREET_Y;
    @TempDir Path directory;

    @Test
    void scrapedContaminationABreachedCordonAndADrainedStreetStayThatWay() throws Exception {
        long seed = 20260731L;
        Game g = new Game();
        g.newWorld(seed, true, World.GEN_URBAN_ECONOMY, GameMode.SURVIVAL);
        Vec3i tainted = first(g, seed, UrbanDistrict.QUARANTINE, UrbanOverlay.CONTAMINATED, Y);
        Vec3i fence = first(g, seed, UrbanDistrict.QUARANTINE, UrbanOverlay.FENCE, Y + 1);
        Vec3i water = first(g, seed, UrbanDistrict.FLOODED, UrbanOverlay.STANDING_WATER, Y + 1);
        assertSame(BlockType.CONTAMINATED_GROUND, g.world.getBlock(tainted.x(), tainted.y(), tainted.z()));
        assertSame(BlockType.SHEET_METAL, g.world.getBlock(fence.x(), fence.y(), fence.z()));
        assertSame(BlockType.WATER, g.world.getBlock(water.x(), water.y(), water.z()));
        g.world.setBlock(tainted.x(), tainted.y(), tainted.z(), BlockType.AIR, true);
        g.world.setBlock(fence.x(), fence.y(), fence.z(), BlockType.AIR, true);
        g.world.setBlock(fence.x(), fence.y() + 1, fence.z(), BlockType.AIR, true);
        g.world.setBlock(water.x(), water.y(), water.z(), BlockType.AIR, true);

        Path path = directory.resolve("edited.sav");
        assertTrue(SaveSystem.save(g, path));
        assertTrue(SaveSystem.load(g, path));
        for (Vec3i cell : new Vec3i[]{tainted, fence, water}) {
            g.world.getOrCreateChunk(Math.floorDiv(cell.x(), 16), Math.floorDiv(cell.z(), 16));
            assertSame(BlockType.AIR, g.world.getBlock(cell.x(), cell.y(), cell.z()), "still cleared at " + cell);
        }
        assertSame(BlockType.AIR, g.world.getBlock(fence.x(), fence.y() + 1, fence.z()));
        // The rest of the overlay regenerates exactly as planned.
        Vec3i other = first(g, seed, UrbanDistrict.QUARANTINE, UrbanOverlay.CONTAMINATED, Y, tainted);
        assertSame(BlockType.CONTAMINATED_GROUND, g.world.getBlock(other.x(), other.y(), other.z()));
    }

    private static Vec3i first(Game g, long seed, UrbanDistrict district, UrbanOverlay overlay, int y, Vec3i... skip) {
        for (int rz = -3; rz <= 3; rz++) {
            for (int rx = -3; rx <= 3; rx++) {
                if (DistrictMap.districtOf(seed, rx, rz) != district) {
                    continue;
                }
                DistrictPlan plan = g.world.urban.regionPlan(rx, rz);
                for (int z = plan.originZ(); z < plan.originZ() + 256; z++) {
                    for (int x = plan.originX(); x < plan.originX() + 256; x++) {
                        Vec3i cell = new Vec3i(x, y, z);
                        if (plan.overlayAt(x, z) != overlay || java.util.Arrays.asList(skip).contains(cell)) {
                            continue;
                        }
                        g.world.getOrCreateChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
                        return cell;
                    }
                }
            }
        }
        throw new AssertionError("no " + overlay + " in a " + district + " region");
    }
}
