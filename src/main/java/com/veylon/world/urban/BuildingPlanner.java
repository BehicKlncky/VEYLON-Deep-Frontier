package com.veylon.world.urban;

import com.veylon.world.urban.BuildingPlan.Family;
import com.veylon.world.urban.BuildingPlan.Variant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pure parcel-to-building planning, with a finite validated repair sequence. */
public final class BuildingPlanner {
    public static final int MAX_ATTEMPTS = 3;
    public record Result(BuildingPlan plan, int attempts, List<String> repairs,
                         AccessibilityValidator.Report validation) {
        public Result { repairs = List.copyOf(repairs); }
    }

    private BuildingPlanner() { }

    /**
     * A building of the starter superblock, the refuge included: a finished walk-up (template four)
     * without routes, a shop on a commercial lot and an apartment house on any other. It stands
     * intact, and an apartment house has its first basement.
     */
    private static Result planStarter(ParcelPlan parcel) {
        Family family = parcel.use() == ParcelPlan.Use.COMMERCIAL ? Family.SHOP : Family.APARTMENT;
        int storeys = family == Family.SHOP ? Math.min(2, parcel.maxStoreys()) : Math.min(5, parcel.maxStoreys());
        return repair(BuildingTemplates.propose(parcel, family, Variant.INTACT, storeys,
                family == Family.APARTMENT, false));
    }

    /**
     * The city's buildings (milestone 14). The starter superblock, the refuge included, keeps
     * finished walk-ups without routes. Every other parcel is planned with its routes (template
     * seven): it has its district's family, storeys and variant, an apartment always gets its first
     * basement, and {@link RouteTemplates} overlays the parcel's routes on every attempt of the same
     * finite repair sequence.
     *
     * <p>Only when all three attempts fail, the sequence runs once more without the parapet
     * openings that face the stair house (attempts four to six, package 25, D-248): such an opening
     * is a notch nobody on the roof can reach, so every attempt with it failed and its building
     * could not be planned at all. A parcel with a valid plan among the first three attempts never
     * reaches this step.
     */
    public static Result planRoutes(ParcelPlan parcel, DistrictPlan district, RouteCatalogue routes) {
        if (UrbanStarterSite.isNeighbour(parcel)) { return planStarter(parcel); }
        RouteCatalogue.Expect expect = routes.expected(parcel.index());
        RouteCatalogue.Features features = routes.features(parcel.index());
        boolean flooded = district.district == UrbanDistrict.FLOODED;
        List<String> repairs = new ArrayList<>();
        Result planned = routeAttempts(parcel, expect, features, flooded, repairs, 0);
        if (planned != null) { return planned; }
        RouteCatalogue.Features reachable = features.withoutOpeningsFacingTheBulkhead(expect);
        if (reachable != features) {
            planned = routeAttempts(parcel, expect, reachable, flooded, repairs, MAX_ATTEMPTS);
            if (planned != null) { return planned; }
        }
        throw new IllegalStateException("no valid building in finite fallback: " + repairs);
    }

    /** The finite repair sequence with one set of route features; null when every attempt fails. */
    private static Result routeAttempts(ParcelPlan parcel, RouteCatalogue.Expect expect,
                                        RouteCatalogue.Features features, boolean flooded, List<String> repairs,
                                        int earlier) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            Variant variant = attempt == 1 ? expect.variant() : Variant.INTACT;
            BuildingPlan candidate = RouteTemplates.apply(BuildingTemplates.propose(parcel, expect.family(),
                    variant, expect.storeys(), expect.basement(), attempt == 3), expect, features, flooded);
            AccessibilityValidator.Report report = AccessibilityValidator.inspect(candidate);
            if (report.ok()) { return new Result(candidate, earlier + attempt, repairs, report); }
            repairs.add("attempt=" + (earlier + attempt) + " " + identity(candidate) + " " + report.summary());
        }
        return null;
    }

    /** Candidate, intact alternate, then minimal rooms on the same footprint and vertical envelope. */
    public static Result repair(BuildingPlan candidate) {
        List<String> repairs = new ArrayList<>();
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            AccessibilityValidator.Report report = AccessibilityValidator.inspect(candidate);
            if (report.ok()) { return new Result(candidate, attempt, repairs, report); }
            repairs.add("attempt=" + attempt + " " + identity(candidate) + " " + report.summary());
            if (attempt < MAX_ATTEMPTS) {
                candidate = BuildingTemplates.propose(candidate.parcel(), candidate.family(), Variant.INTACT,
                        candidate.storeys(), candidate.basement(), attempt == 2);
            }
        }
        throw new IllegalStateException("no valid building in finite fallback: " + repairs);
    }

    /**
     * What an agent needs to find a failing template without scanning the city: its name and
     * number, family and variant, the parcel's canonical id, frontage, size and storeys.
     */
    public static String identity(BuildingPlan plan) {
        ParcelPlan p = plan.parcel();
        return String.format(Locale.ROOT, "template=%s revision=%d family=%s variant=%s parcel=%s facing=%s"
                        + " size=%dx%d storeys=%d basement=%b", plan.template(), plan.templateRevision(),
                plan.family(), plan.variant(), UrbanIds.format(p.id()), p.frontage(), p.width(), p.depth(),
                plan.storeys(), plan.basement());
    }
}
