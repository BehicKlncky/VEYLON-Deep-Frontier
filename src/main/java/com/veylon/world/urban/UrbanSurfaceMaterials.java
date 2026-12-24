package com.veylon.world.urban;

import com.veylon.world.BlockType;

/**
 * The block each planned surface stamps at the street datum.
 *
 * <p>{@link UrbanChunkStamper} lays this mapping first. {@link UrbanBuildingStamper}
 * then lays finished materials over the roadways, sidewalks, passages, plazas,
 * causeways and yards and stamps the buildings over their lots, so what a
 * finished city keeps from here is the lane marks, crosswalks, medians, alleys,
 * paths, lawns and tree beds, and the flat datum beyond the planned city.
 *
 * <p>The mapping is part of the city's output: changing it changes what every
 * city generates.
 */
public final class UrbanSurfaceMaterials {

    /** Fill under every urban column, y 0 to the street datum. */
    public static final BlockType FILL = BlockType.STONE;
    public static final BlockType TRUNK = BlockType.LOG;
    public static final BlockType CANOPY = BlockType.LEAVES;

    private UrbanSurfaceMaterials() {
    }

    /** The block a surface stamps at the street datum. */
    public static BlockType blockFor(UrbanSurface surface) {
        return switch (surface) {
            case ROADWAY -> BlockType.BASALT;
            case LANE_MARK -> BlockType.SAND;
            case CROSSWALK -> BlockType.CLAY;
            case SIDEWALK, PASSAGE, PLAZA, DATUM -> BlockType.STONE_BRICK;
            case MEDIAN, COURTYARD, PARK, TREE_BED -> BlockType.GRASS;
            case ALLEY, COURTYARD_PATH, PARK_PATH -> BlockType.GRAVEL;
            case LOT -> BlockType.DIRT;
            case LOT_EDGE -> BlockType.STONE;
            case ENTRANCE -> BlockType.PLANK;
            case STAIR_CORE -> BlockType.RUIN_STONE;
            // The flooded and industrial districts' open superblocks.
            case CANAL -> BlockType.WATER;
            case BRIDGE -> BlockType.STONE_BRICK;
            case YARD -> BlockType.GRAVEL;
            // A finished plan has no void; fill it solid rather than leave a hole.
            case VOID -> FILL;
        };
    }
}
