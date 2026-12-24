package com.veylon.world.urban;

import com.veylon.world.BlockType;

/**
 * The block each planned surface stamps at the street datum.
 *
 * <p>{@link UrbanChunkStamper} lays this mapping, and later passes replace part
 * of it. {@link UrbanBuildingStamper} stamps the buildings over their lots, so no
 * lot, entrance or stair-core block of the mapping shows in a finished city.
 * {@link UrbanOverlayStamper} changes the ground of checkpoints, contamination and
 * overgrowth, {@link UrbanRouteStamper} opens the sidewalk over a station's stair,
 * and {@link UrbanEcologyStamper} spreads a growth site's membrane.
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
            case ROADWAY -> BlockType.ASPHALT;
            case LANE_MARK -> BlockType.SAND;
            case CROSSWALK -> BlockType.CLAY;
            // A canal's causeway is paved like the squares.
            case SIDEWALK, PASSAGE, PLAZA, ENTRANCE, BRIDGE -> BlockType.PAVING;
            case MEDIAN, COURTYARD, PARK, TREE_BED -> BlockType.GRASS;
            case ALLEY, COURTYARD_PATH, PARK_PATH -> BlockType.GRAVEL;
            case LOT -> BlockType.DIRT;
            case LOT_EDGE, STAIR_CORE, YARD -> BlockType.CONCRETE;
            case CANAL -> BlockType.WATER;
            // The flat datum beyond the planned city; no plan holds it.
            case DATUM -> BlockType.STONE_BRICK;
            // A finished plan has no void; fill it solid rather than leave a hole.
            case VOID -> FILL;
        };
    }
}
