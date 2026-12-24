package com.veylon;

import com.veylon.world.Chunk;
import com.veylon.world.World;
import com.veylon.world.urban.UrbanWorldState;
import com.veylon.world.urban.UrbanStarterSite;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.VoxelClearance;
import com.veylon.util.Vec3i;

/**
 * The urban branch of {@link WorldBootstrap}.
 *
 * <p>An urban world gets no crash camp, no camp NPCs and no camp faction
 * track: {@code setupCamp} flattens a pad from the column top, which in a city
 * is a roof (decision D-22). The spawn comes from the plan, never from the
 * column top: the starter refuge's supported ground-floor bedroom and its saved
 * anchor, behind the refuge the survivor last slept in.
 */
final class UrbanBootstrap {

    /** Chunks generated around the spawn before the first frame. */
    private static final int SPAWN_RADIUS_CHUNKS = 5;

    /** The feet of anyone on a ground floor or a street. */
    private static final int GROUND_FLOOR = 41;
    /** How far round the starter refuge a respawn looks for an open ground-floor cell. */
    private static final int RESPAWN_RADIUS = 32;
    private static final int RESPAWN_CELLS = (2 * RESPAWN_RADIUS + 1) * (2 * RESPAWN_RADIUS + 1);

    private UrbanBootstrap() {
    }

    /** Generates around the spawn and stands the player in the starter refuge. */
    static void placePlayerInRefuge(Game game, boolean fresh) {
        World world = game.world;
        UrbanWorldState urban = world.urban;
        int[] column = urban.spawnColumn();
        world.ensureChunks(column[0], column[1], SPAWN_RADIUS_CHUNKS, 10_000);
        var site = UrbanStarterSite.of(urban);
        Vec3i anchor = site.refuge().fixtures().stream()
                .filter(f -> f.position().y() == 41 && f.block() == com.veylon.world.BlockType.CAMP_BED)
                .map(BuildingPlan.Fixture::target).findFirst().orElseThrow();
        if (!safe(world, anchor)) { throw new IllegalStateException("unsafe planned starter refuge"); }
        game.spawnPos.set(anchor.x() + .5f, anchor.y() + .05f, anchor.z() + .5f);
        game.player.pos.set(game.spawnPos);
        game.camera.yaw = 90; game.camera.pitch = 4;
        // The HUD's first frame and the first medium tick ask where the relay stands.
        urban.relay();
        if (fresh) {
            urban.refugeBuilding = site.refuge().id(); urban.refugeAnchor = anchor;
            world.campfireFuel.put(site.fire(), 240f);
            world.collectorWater.put(site.collector(), 3f);
            // The starter refuge's ground floor is the first claimed refuge and home.
            game.refuges.claimStarter(site.refuge(), anchor);
        }
    }

    static boolean safe(World world, Vec3i p) {
        return p.y() == GROUND_FLOOR && world.isColumnLoaded(p.x(), p.z()) && standable(world, p.x(), p.y(), p.z());
    }

    private static boolean standable(World world, int x, int y, int z) {
        return world.getBlock(x, y - 1, z).solid
                && !VoxelClearance.collides(world, x + .5f, y + .05f, z + .5f, .6f, 1.8f, true);
    }

    /**
     * Stands the respawn at home, else on the loaded street or ground-floor cell nearest the starter
     * refuge, one of at most {@value #RESPAWN_CELLS}. When every one of those is built over, the
     * survivor wakes above the blocks: a search that gave up would leave them dead for good.
     */
    static void restoreRespawn(Game game) {
        var urban = game.world.urban;
        // Wake at home, the claimed refuge last slept in, before the starter refuge.
        if (game.refuges.restoreRespawn()) { return; }
        Vec3i anchor = urban.refugeAnchor;
        if (anchor == null) {
            int[] column = urban.spawnColumn();
            anchor = new Vec3i(column[0], GROUND_FLOOR, column[1]);
        }
        game.world.ensureChunks(anchor.x(), anchor.z(), 2, 10_000);
        Vec3i cell = nearest(game.world, anchor, GROUND_FLOOR, GROUND_FLOOR);
        if (cell == null) {
            cell = nearest(game.world, anchor, GROUND_FLOOR + 1, Chunk.SY);
            game.log("The ground floor is blocked. You wake above it.");
        }
        if (cell == null) { cell = anchor; } // no floor at all in the whole area: wake, and fall to what is left
        game.spawnPos.set(cell.x() + .5f, cell.y() + .05f, cell.z() + .5f);
    }

    /** The first standable cell from y0 up to y1, in the loaded column nearest the anchor that has one. */
    private static Vec3i nearest(World world, Vec3i anchor, int y0, int y1) {
        for (int r = 0; r <= RESPAWN_RADIUS; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) { continue; }
                    int x = anchor.x() + dx, z = anchor.z() + dz;
                    if (!world.isColumnLoaded(x, z)) { continue; }
                    for (int y = y0; y <= y1; y++) {
                        if (standable(world, x, y, z)) { return new Vec3i(x, y, z); }
                    }
                }
            }
        }
        return null;
    }
}
