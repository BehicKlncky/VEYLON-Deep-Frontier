package com.veylon.world.urban;

/**
 * The fixed hash domains of the city: the number every {@link UrbanHash} roll takes after the
 * seed. Most were once the layout, building template or content revision whose rolls they
 * opened; the encounter domain was a bare literal. The city keeps every number as it was, because
 * changing one would regenerate every city. They are domains of one city, never revisions:
 * nothing selects behaviour by them.
 *
 * <p>Two domains share a number with plan data or save bytes of their own ({@link UrbanRevision}):
 * a walk-up's {@link #BUILDING_SELECTION} is the furnished template's number and {@link #LOOT} the
 * content revision a save records. Each part keeps its own name.
 */
public final class UrbanDomains {
    /** An infected body's first heading and the pick of {@link EncounterAnchors#selected}. */
    public static final int ENCOUNTERS = 1;
    /** The street lattice, the superblock subdivisions and the street trees. */
    public static final int STREETS = 2;
    /** A walk-up's abandonment variant and first basement. */
    public static final int BUILDING_SELECTION = 2;
    /** Container rolls and the starter block's reservations. */
    public static final int LOOT = 4;
    /** The commercial and civic families: variants, basements and frontage signs. */
    public static final int CIVIC_CATALOGUE = 5;
    /** The district catalogue: which family and variant a parcel's district gives it. */
    public static final int DISTRICT_CATALOGUE = 6;
    /** The district map, district planning, overlays and each region's threat budget. */
    public static final int DISTRICTS = 9;
    /** Transit tunnels and stations, and the routes through and between buildings. */
    public static final int TRANSIT = 10;
    /** The quarantine's growth sites, Breachers and city wildlife. */
    public static final int ECOLOGY = 11;
    /** Survivor camps, their stashes, trade and the hidden civilians. */
    public static final int SURVIVORS = 12;
    /** Guarded compounds, their claims and gate signs. */
    public static final int STRONGHOLDS = 13;
    /** Burnt-out cars and what salvage yields. */
    public static final int SALVAGE = 14;
    /** The relay mast and its parts. */
    public static final int RELAY = 16;

    private UrbanDomains() {
    }
}
