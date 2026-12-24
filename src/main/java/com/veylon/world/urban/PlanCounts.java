package com.veylon.world.urban;

/**
 * How many plans of each kind a city has built ({@link UrbanWorldState#planned}). A plan answered
 * from a cache is not counted; one rebuilt after eviction is counted again. With it a test can say
 * that a stretch of play planned no building without reading a clock.
 *
 * @param regions district plans
 * @param routes route catalogues
 * @param buildings whole validated buildings, the dearest single plan
 * @param sites regions looked up for their survivor camp, refuge and compounds. Each of those is
 *              planned when it is first asked for, and shows in the buildings it needed.
 * @param segments transit segments
 * @param budgets threat budgets
 * @param ecologies growth sites and habitats of a region
 * @param vehicles burnt-out cars of a region
 * @param relays the relay mast, once in a world unless its plans are forgotten
 */
public record PlanCounts(long regions, long routes, long buildings, long sites, long segments, long budgets,
                         long ecologies, long vehicles, long relays) {
    /** Nothing planned. */
    public static final PlanCounts NONE = new PlanCounts(0, 0, 0, 0, 0, 0, 0, 0, 0);

    /** What was planned since {@code earlier}. */
    public PlanCounts since(PlanCounts earlier) {
        return new PlanCounts(regions - earlier.regions, routes - earlier.routes, buildings - earlier.buildings,
                sites - earlier.sites, segments - earlier.segments, budgets - earlier.budgets,
                ecologies - earlier.ecologies, vehicles - earlier.vehicles, relays - earlier.relays);
    }

    /** Both counts together. */
    public PlanCounts plus(PlanCounts other) {
        return new PlanCounts(regions + other.regions, routes + other.routes, buildings + other.buildings,
                sites + other.sites, segments + other.segments, budgets + other.budgets,
                ecologies + other.ecologies, vehicles + other.vehicles, relays + other.relays);
    }
}
