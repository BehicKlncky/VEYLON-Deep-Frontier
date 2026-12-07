package com.veylon.world.urban;

import com.veylon.world.World;

/**
 * The revision numbers the city still records: the layout and content numbers a save keeps in
 * {@code urban.meta}, and the building template numbers its plans carry (0.9.2 decisions D-09 and
 * D-10). None of them selects behaviour any more: there is one city, and it builds one way.
 *
 * <p>The <b>layout</b> number, {@value #LAYOUT_ECONOMY}, covers everything a save re-derives instead
 * of storing: blocks, plans and the stable ids in {@link UrbanIds}. A save records it and a load
 * refuses any other. Under the current-version save policy a change to the city's blocks, plans or
 * ids changes the one city; it adds no generator and no revision.
 *
 * <p>The <b>building template</b> numbers are plan data. A {@link BuildingPlan} names the step that
 * finished it, which tells kinds of plan apart and which the plan fingerprints hash. Six names no
 * plan: it was the district catalogue, which chose among the plans of four and five.
 *
 * <p>The <b>content</b> number covers what is rolled rather than stamped: loot, encounter and trade
 * tables. It never shapes geometry. The city's is {@value #ECONOMY_CONTENT}: a new world records it
 * before any chunk generates, saves keep it in the {@code urban.meta} section, and a load restores it
 * from there once it has checked it.
 *
 * <p>The hash inputs that were once revisions are fixed domains now, in {@link UrbanDomains}.
 */
public final class UrbanRevision {

    /** A walk-up's skeleton: shell, floors, stairs and doors, before anything else ({@link BuildingTemplates}). */
    public static final int BUILDING_TEMPLATE_WALKUPS = 1;
    /** A skeleton with its furnishings and abandonment overlay ({@link BuildingFurnishing}). */
    public static final int BUILDING_TEMPLATE_FURNISHED = 2;
    /** A furnished walk-up with its shaped stairs ({@code BuildingStairShapes}). */
    public static final int BUILDING_TEMPLATE_SHAPED_STAIRS = 3;
    /** A finished walk-up, the starter superblock's included ({@link UrbanStarterSite}). */
    public static final int BUILDING_TEMPLATE_STARTER = 4;
    /** A commercial or civic family on the walk-up skeleton ({@link CivicTemplates}). */
    public static final int BUILDING_TEMPLATE_CIVIC = 5;
    /**
     * A building planned with its routes: basements, service doors, hidden cellars, guarded parapets,
     * stair bulkheads, fire escapes and roof connectors ({@link RouteTemplates}); also a transit
     * station.
     */
    public static final int BUILDING_TEMPLATE_ROUTES = 7;

    /** The city's layout (milestone 23's number), which a save records in {@code urban.meta}. */
    public static final int LAYOUT_ECONOMY = 17;

    /**
     * The city's content revision (milestone 23): scarcer, purpose-led tables and lean starter
     * reservations. A save records it in {@code urban.meta} and {@code urban.containers}; the loot
     * rolls hash the same number as {@link UrbanDomains#LOOT}.
     */
    public static final int ECONOMY_CONTENT = 4;

    /** The urban generator the development selector creates: the city. */
    public static final int DEVELOPMENT_GENERATOR = World.GEN_URBAN_ECONOMY;

    private UrbanRevision() {
    }

}
