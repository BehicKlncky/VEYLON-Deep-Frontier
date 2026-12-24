package com.veylon.world.urban;

import com.veylon.world.BlockType;
import com.veylon.world.VoxelAccess;
import com.veylon.world.World;
import com.veylon.world.urban.BuildingPlan.Family;
import com.veylon.world.urban.BuildingPlan.Fixture;
import com.veylon.world.urban.BuildingPlan.FixtureKind;
import com.veylon.world.urban.BuildingPlan.Function;
import com.veylon.world.urban.BuildingPlan.Variant;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BuildingFurnishingTest {
    /** What a survivor finds to search in a walk-up (urban D-63). */
    private static final int MAX_ROOM_FIXTURES = 6, MAX_ROOM_CONTAINERS = 3, MIN_FLAT_CONTAINERS = 3,
            MAX_FLAT_CONTAINERS = 6;

    @Test
    void generatedProofRefusesUnloadedColumnsBeforeReadingTheirAir() {
        UrbanWorldState city = new UrbanWorldState(7, World.GEN_URBAN_ECONOMY);
        DistrictPlan district = city.regionPlan(0, 0);
        BuildingPlan plan = city.buildingAt(district.refuge().x0(), district.refuge().z0());
        VoxelAccess unloaded = new VoxelAccess() {
            @Override public boolean isColumnLoaded(int x, int z) { return false; }
            @Override public BlockType getBlock(int x, int y, int z) {
                fail("unavailable columns must never be treated as generated AIR");
                return BlockType.AIR;
            }
        };
        AccessibilityValidator.Report report = AccessibilityValidator.inspectGenerated(plan, district, unloaded);
        assertFalse(report.ok());
        assertEquals(0, report.cellsExamined());
        assertTrue(report.messages().size() <= AccessibilityValidator.MAX_MESSAGES);
        assertTrue(report.messages().stream().allMatch(m -> m.startsWith("LOADED:")));
    }

    @Test
    void generatedProofAllowsNeighbourCellsInTheHaloWhileProposalOwnershipStaysStrict() {
        UrbanWorldState city = new UrbanWorldState(7, World.GEN_URBAN_ECONOMY);
        DistrictPlan district = city.regionPlan(0, 0);
        BuildingPlan plan = city.buildingAt(district.refuge().x0(), district.refuge().z0());
        PlanVolume volume = plan.voxels();
        PlanVolume.Builder neighbour = volume.edit();
        for (int y = 41; y <= volume.maxY; y++) {
            neighbour.set(volume.x0, y, volume.z0, BlockType.BRICK);
        }
        PlanVolume actual = neighbour.build();
        assertFalse(AccessibilityValidator.inspect(plan.withVoxels(actual), district).ok(),
                "a proposal may never claim its approach halo");
        AccessibilityValidator.Report report = AccessibilityValidator.inspectGenerated(plan, district, actual);
        assertTrue(report.ok(), report.summary());
        assertEquals(volume.cellCount(), report.cellsExamined());
    }

    @Test
    void furnishedFamilyOrientationSizeAndAbandonmentMatrixRetainsPhysicalEntryAndReturnRoutes() {
        EnumSet<BlockType> furniture = EnumSet.noneOf(BlockType.class);
        for (int[] size : new int[][]{{12, 12}, {12, 16}, {16, 20}, {20, 24}, {32, 32}}) {
            for (ParcelPlan.Side side : ParcelPlan.Side.values()) {
                for (Variant variant : Variant.values()) {
                    for (Family family : new Family[]{Family.APARTMENT, Family.SHOP}) {
                        for (boolean minimal : new boolean[]{false, true}) {
                            ParcelPlan parcel = BuildingPlannerTest.parcel(size[0], size[1], side, 14, 14);
                            int storeys = family == Family.SHOP ? 2 : 5;
                            BuildingPlan plan = BuildingFurnishing.apply(BuildingTemplates.skeleton(parcel, family,
                                    variant, storeys, family == Family.APARTMENT, minimal));
                            AccessibilityValidator.Report report = AccessibilityValidator.inspect(plan);
                            assertTrue(report.ok(), family + " " + side + " " + variant + " " + size[0] + "x"
                                    + size[1] + " minimal=" + minimal + " " + report.summary());
                            assertFurnishingBounds(plan);
                            assertEquals(plan, BuildingFurnishing.apply(BuildingTemplates.skeleton(parcel, family,
                                    variant, storeys, family == Family.APARTMENT, minimal)));
                            assertTrue(report.cellsExamined() <= PlanVolume.MAX_CELLS);
                            assertTrue(report.transitions() <= AccessibilityValidator.MAX_TRANSITIONS);
                            for (Fixture fixture : plan.fixtures()) {
                                if (fixture.kind() == FixtureKind.FURNITURE) { furniture.add(fixture.block()); }
                                if (fixture.kind() == FixtureKind.CONTAINER) {
                                    assertNotNull(BuildingFurnishing.containerUse(plan, fixture));
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(furniture.containsAll(EnumSet.of(BlockType.CAMP_BED, BlockType.RAIN_COLLECTOR,
                BlockType.TABLE, BlockType.SHEET_METAL, BlockType.DEBRIS, BlockType.BUSH)));
    }

    @Test
    void everyParcelInTheCitysSixSeedEightRegionMatrixHasAccessibleFurnishedInteriors() {
        int checked = 0, repaired = 0;
        EnumSet<ParcelPlan.Use> uses = EnumSet.noneOf(ParcelPlan.Use.class);
        EnumSet<Function> functions = EnumSet.noneOf(Function.class);
        for (long seed : BuildingPlannerTest.SEEDS) {
            UrbanWorldState city = new UrbanWorldState(seed, World.GEN_URBAN_ECONOMY);
            for (int[] coordinate : new int[][]{{0, 0}, {-1, -1}, {1, -1}, {-1, 1}, {2, 3}, {-3, -2},
                    {4096, -4096}, {-4097, 4095}}) {
                DistrictPlan district = city.regionPlan(coordinate[0], coordinate[1]);
                RouteCatalogue routes = city.routes(coordinate[0], coordinate[1]);
                for (ParcelPlan parcel : district.parcels()) {
                    BuildingPlanner.Result result = BuildingPlanner.planRoutes(parcel, district, routes);
                    assertTrue(result.validation().ok());
                    assertTrue(AccessibilityValidator.inspect(result.plan(), district).ok(),
                            "seed=" + seed + " parcel=" + UrbanIds.format(parcel.id()));
                    if (result.plan().family().walkUp()) { assertFurnishingBounds(result.plan()); }
                    for (BuildingPlan.Floor floor : result.plan().floors()) {
                        for (BuildingPlan.Room room : floor.rooms()) { functions.addAll(room.functions()); }
                    }
                    uses.add(parcel.use());
                    repaired += result.attempts() > 1 ? 1 : 0;
                    checked++;
                }
            }
        }
        assertEquals(EnumSet.allOf(ParcelPlan.Use.class), uses, "service parcels also have real interiors");
        assertTrue(functions.containsAll(EnumSet.range(Function.ENTRY, Function.BASEMENT_UTILITY)),
                "the walk-ups keep their twelve functions");
        System.out.println("furnished-building-city-matrix plans=" + checked + " repaired=" + repaired);
    }

    @Test
    void roomFunctionsHaveDistinctVisibleFurnitureAndContextualSearchReservations() {
        BuildingPlan plan = BuildingFurnishing.apply(BuildingTemplates.skeleton(BuildingPlannerTest.example().parcel(),
                Family.APARTMENT, Variant.INTACT, 3, true, false));
        for (BuildingPlan.Floor floor : plan.floors()) {
            if (floor.index() < 0 || floor.index() == plan.storeys()) { continue; }
            for (BuildingPlan.Room room : floor.rooms()) {
                List<Fixture> furnishings = plan.fixtures().stream()
                        .filter(f -> UrbanIds.parent(f.id()) == room.id()).toList();
                assertTrue(furnishings.size() <= MAX_ROOM_FIXTURES);
                if (room.functions().contains(Function.BEDROOM)) {
                    assertTrue(furnishings.stream().anyMatch(f -> f.block() == BlockType.CAMP_BED));
                    Fixture wardrobe = furnishings.stream().filter(f -> f.kind() == FixtureKind.CONTAINER)
                            .findFirst().orElseThrow();
                    assertEquals(BuildingFurnishing.ContainerUse.WARDROBE, BuildingFurnishing.containerUse(plan, wardrobe));
                }
                if (room.functions().contains(Function.KITCHEN)) {
                    assertTrue(furnishings.stream().anyMatch(f -> f.block() == BlockType.CABINET));
                    assertTrue(furnishings.stream().anyMatch(f -> f.block() == BlockType.TABLE));
                    assertTrue(furnishings.stream().anyMatch(f -> f.block() == BlockType.RAIN_COLLECTOR));
                }
                if (room.functions().contains(Function.BATHROOM)) {
                    assertTrue(furnishings.stream().anyMatch(f -> f.block() == BlockType.RAIN_COLLECTOR));
                }
            }
        }
    }

    @Test
    void damagedPartitionAndSparseGrowthNeverMoveStructuralReservationsOrSearchableIdentities() {
        ParcelPlan parcel = BuildingPlannerTest.example().parcel();
        BuildingPlan intact = BuildingFurnishing.apply(BuildingTemplates.skeleton(parcel, Family.APARTMENT,
                Variant.INTACT, 3, true, false));
        BuildingPlan damaged = BuildingFurnishing.apply(BuildingTemplates.skeleton(parcel, Family.APARTMENT,
                Variant.DAMAGED, 3, true, false));
        assertEquals(intact.floors(), damaged.floors());
        assertEquals(intact.stairs(), damaged.stairs());
        for (Fixture fixture : intact.fixtures()) {
            Fixture other = damaged.fixtures().stream().filter(f -> f.id() == fixture.id()).findFirst().orElseThrow();
            assertEquals(fixture.position(), other.position());
            assertEquals(fixture.target(), other.target());
            if (fixture.kind() == FixtureKind.CONTAINER) {
                assertEquals(fixture.kind(), other.kind());
                assertEquals(fixture.block(), other.block());
            }
        }
        int partitionHoles = 0, plants = 0;
        PlanVolume a = intact.voxels(), b = damaged.voxels();
        for (int x = parcel.x0(); x <= parcel.x1(); x++) {
            for (int z = parcel.z0(); z <= parcel.z1(); z++) {
                for (int y = a.minY; y <= a.maxY; y++) {
                    if (a.getBlock(x, y, z) == BlockType.PLASTER && b.getBlock(x, y, z) == BlockType.AIR) {
                        partitionHoles++;
                    }
                    if (b.getBlock(x, y, z) == BlockType.BUSH) { plants++; }
                }
            }
        }
        assertEquals(6, partitionHoles, "two upper partition cells removed from each of three domestic floors");
        assertEquals(1, plants, "one growth at the damaged ground facade, no indoor thicket");
        assertTrue(AccessibilityValidator.inspect(damaged).ok());
    }

    /** A walk-up's searchable budget: no room is crowded, and every flat holds three to six containers. */
    private static void assertFurnishingBounds(BuildingPlan plan) {
        for (BuildingPlan.Floor floor : plan.floors()) {
            int flat = 0;
            for (BuildingPlan.Room room : floor.rooms()) {
                List<Fixture> furnishings = plan.fixtures().stream()
                        .filter(f -> UrbanIds.parent(f.id()) == room.id()).toList();
                int containers = (int) furnishings.stream().filter(f -> f.kind() == FixtureKind.CONTAINER).count();
                String at = BuildingPlanner.identity(plan) + " room " + UrbanIds.format(room.id());
                assertTrue(furnishings.size() <= MAX_ROOM_FIXTURES, at + " fixtures " + furnishings.size());
                assertTrue(containers <= MAX_ROOM_CONTAINERS, at + " containers " + containers);
                flat += containers;
            }
            boolean domestic = floor.index() >= 0 && floor.index() < plan.storeys()
                    && (plan.family() == Family.APARTMENT || floor.index() > 0);
            if (domestic) {
                assertTrue(flat >= MIN_FLAT_CONTAINERS && flat <= MAX_FLAT_CONTAINERS,
                        BuildingPlanner.identity(plan) + " storey " + floor.index() + " containers " + flat);
            }
        }
    }
}
