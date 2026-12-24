package com.veylon.settlement;

import com.veylon.Game;
import com.veylon.entity.GameMode;
import com.veylon.util.Vec3i;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.CityPlanner;
import com.veylon.world.urban.CompoundSites;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.PlanCounts;
import com.veylon.world.urban.StreetNetwork;
import com.veylon.world.urban.SurvivorSites;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The slow tick asks only for the sites of regions within reach (0.9.2 milestone 06), and registers
 * exactly those it registered when it asked all nine regions round the player.
 */
class UrbanSiteReachTest {
    private static final long[] SEEDS = {20260731L, -4242L, 7L};

    @Test
    void everyAnchorAndCompoundCellLiesWhereTheSkippedTestsLook() {
        int compounds = 0;
        for (long seed : SEEDS) {
            var city = new com.veylon.world.World(seed, WorldKind.CITY).urban;
            for (int rz = -4; rz <= 4; rz++) {
                for (int rx = -4; rx <= 4; rx++) {
                    SurvivorSites sites = city.sites(rx, rz);
                    for (SurvivorSites.Site s : sites.sites()) {
                        assertEquals(rx, StreetNetwork.regionOf(s.anchor().x()), "an anchor lies in its own region");
                        assertEquals(rz, StreetNetwork.regionOf(s.anchor().z()), "an anchor lies in its own region");
                    }
                    for (CompoundSites.Compound c : sites.compounds()) {
                        compounds++;
                        ParcelPlan.Rect b = c.site().bounds();
                        List<ParcelPlan.Rect> held = new ArrayList<>(c.lots());
                        held.addAll(c.yard());
                        held.add(c.porch());
                        for (ParcelPlan.Rect r : held) {
                            assertTrue(b.contains(r.x0(), r.z0()) && b.contains(r.x1(), r.z1()), r + " leaves " + b);
                        }
                        for (int z = b.z0() - 8; z <= b.z1() + 8; z++) {
                            for (int x = b.x0() - 8; x <= b.x1() + 8; x++) {
                                if (b.contains(x, z)) { continue; }
                                for (int y = 30; y < 90; y++) {
                                    assertEquals(CompoundSites.Zone.OUTSIDE, c.zoneAt(x, y, z), "beyond its block");
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(compounds >= 2 * SEEDS.length, "strongholds and raider yards were looked at: " + compounds);
    }

    @Test
    void aRegionOutOfReachHoldsNoCellInReachHoweverFarOut() {
        Random rng = new Random(6);
        int inReach = 0;
        for (int i = 0; i < 400_000; i++) {
            // Up to the edge of the planned city, where a float no longer tells neighbouring cells apart.
            float scale = (float) Math.pow(2, 8 + rng.nextInt(17));
            float x = (rng.nextFloat() * 2 - 1) * scale, z = (rng.nextFloat() * 2 - 1) * scale;
            int rx = StreetNetwork.regionOf((int) Math.floor(x)) + rng.nextInt(3) - 1;
            int rz = StreetNetwork.regionOf((int) Math.floor(z)) + rng.nextInt(3) - 1;
            int ax = StreetNetwork.regionOrigin(rx) + rng.nextInt(256), az = StreetNetwork.regionOrigin(rz) + rng.nextInt(256);
            double dx = x - (ax + .5f), dz = z - (az + .5f);
            if (dx * dx + dz * dz > UrbanSiteDirector.ACTIVATE * UrbanSiteDirector.ACTIVATE) { continue; }
            inReach++;
            assertTrue(StreetNetwork.distSqToRegion(x, z, rx, rz) <= StreetNetwork.skipReachSq(x, z, UrbanSiteDirector.ACTIVATE),
                    "player " + x + "," + z + " region " + rx + "," + rz + " anchor " + ax + "," + az);
        }
        assertTrue(inReach > 10_000, "enough anchors in reach: " + inReach);
    }

    @Test
    void theSlowTickRegistersWhatAskingAllNineRegionsWouldAndPlansNoRegionOutOfReach() {
        int registered = 0, skipped = 0;
        for (long seed : SEEDS) {
            Game g = new Game();
            g.newWorld(seed, true, WorldKind.CITY, GameMode.CREATIVE);
            Random rng = new Random(seed);
            for (int i = 0; i < 16; i++) {
                float x = rng.nextInt(3_000) - 1_500 + .25f, z = rng.nextInt(3_000) - 1_500 + .75f;
                g.player.pos.set(x, 41, z);
                g.world.ensureChunks((int) x, (int) z, 7, 10_000);
                List<Long> expected = new ArrayList<>();
                for (UrbanSite s : UrbanSiteDirector.sites(g.world)) { expected.add(s.id); }
                int rx = StreetNetwork.regionOf((int) Math.floor(x)), rz = StreetNetwork.regionOf((int) Math.floor(z));
                int near = 0;
                for (int d = 0; d < 9; d++) {
                    if (StreetNetwork.distSqToRegion(x, z, rx + d % 3 - 1, rz + d / 3 - 1) <= 98 * 98) { near++; }
                }
                g.world.urban.forgetPlans();
                PlanCounts before = g.world.urban.planned();
                new UrbanSiteDirector().slowTick(g, 10f);
                long planned = g.world.urban.planned().since(before).sites();
                assertTrue(planned <= near, planned + " regions planned their sites, " + near + " are in reach");
                skipped += 9 - near;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (!CityPlanner.isPlannable(rx + dx, rz + dz)) { continue; }
                        for (SurvivorSites.Site s : g.world.urban.sites(rx + dx, rz + dz).sites()) {
                            Vec3i a = s.anchor();
                            if (g.player.distSqTo(a.x() + .5f, a.y(), a.z() + .5f) <= 96 * 96
                                    && g.world.isColumnLoaded(a.x(), a.z()) && !expected.contains(s.id())) {
                                expected.add(s.id());
                                registered++;
                            }
                        }
                    }
                }
                expected.sort(null);
                assertEquals(expected, UrbanSiteDirector.sites(g.world).stream().map(s -> s.id).toList());
            }
        }
        assertTrue(registered > 20, "sites were registered on the way: " + registered);
        assertTrue(skipped > 100, "and most regions were left alone: " + skipped);
    }
}
