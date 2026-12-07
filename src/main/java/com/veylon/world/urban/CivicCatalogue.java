package com.veylon.world.urban;

import com.veylon.world.urban.BuildingPlan.Family;
import com.veylon.world.urban.BuildingPlan.Variant;

import java.util.List;

/**
 * The commercial and civic families of template five (milestone 12, D-98) and the
 * per-building choices the city's catalogues take from it: a building's variant, a first
 * basement, the fallback chain of a family whose envelope does not fit its parcel, and the
 * names on frontage and gate signs. Pure: a function of the seed and stable parcel or building
 * ids, with its own salts, so neither visit order nor cache eviction can change a building.
 * Which family a parcel carries is {@link DistrictCatalogue}'s choice.
 *
 * <p>A family whose envelope does not fit the parcel falls back along a finite chain that ends
 * in the walk-up catalogue, which fits every parcel.
 */
public final class CivicCatalogue {
    /** Every commercial and civic family, in declaration order. */
    public static final List<Family> FAMILIES = List.of(Family.GROCERY, Family.CLINIC, Family.SCHOOL,
            Family.OFFICE, Family.SECURITY, Family.WAREHOUSE);
    /** Original colony names painted on frontage signs; presentation only. */
    private static final String[] NAMES = {"Halvard", "Meridian", "Corvane", "Tessaly", "Brightwater",
        "Lumen", "Kestrel", "Ashgrove", "Northlight", "Varrow", "Selden", "Orrin", "Calder", "Wrenfield",
        "Quillon", "Dunmore"};
    private static final int REVISION = UrbanRevision.BUILDING_TEMPLATE_CIVIC;

    private CivicCatalogue() { }

    /**
     * The next, smaller family to try; every chain ends at the parcel's walk-up. Specialist
     * families fall back to a grocer, so a misfit never multiplies dispensaries or armouries.
     */
    static Family fallback(Family family, ParcelPlan parcel) {
        return switch (family) {
            case SCHOOL -> Family.OFFICE;
            case OFFICE, SECURITY, WAREHOUSE, CLINIC -> Family.GROCERY;
            case GROCERY, APARTMENT, SHOP -> walkUp(parcel);
            case TRANSIT -> throw new IllegalArgumentException("a station has no parcel to fall back on");
        };
    }

    private static Family walkUp(ParcelPlan parcel) {
        return parcel.use() == ParcelPlan.Use.COMMERCIAL ? Family.SHOP : Family.APARTMENT;
    }

    /** Intact 35 %, damaged 25 %, picked clean 25 %, partially occupied 15 % (initial values). */
    public static Variant variant(long seed, ParcelPlan parcel) {
        int roll = UrbanHash.range(0, 99, seed, REVISION, UrbanSalts.CIVIC_VARIANT, parcel.id(), 0, 0);
        return roll < 35 ? Variant.INTACT : roll < 60 ? Variant.DAMAGED
                : roll < 85 ? Variant.PICKED_CLEAN : Variant.OCCUPIED;
    }

    /** Schools and office blocks may keep a first basement for plant rooms and archives. */
    public static boolean basement(long seed, Family family, ParcelPlan parcel) {
        return CivicTemplates.envelope(family).basements()
                && UrbanHash.range(0, 1, seed, REVISION, UrbanSalts.CIVIC_BASEMENT, parcel.id(), 0, 0) == 1;
    }

    /** An original colony name for a compound's gate sign (milestone 17); presentation only. */
    static String colonyName(long seed, long id) {
        return NAMES[UrbanHash.range(0, NAMES.length - 1, seed, UrbanRevision.LAYOUT_STRONGHOLDS, UrbanSalts.COMPOUND_GATE,
                id, 1, 0)];
    }

    /** The words on a building's frontage sign, or null for a walk-up, which has none. */
    public static String signText(long seed, BuildingPlan plan) {
        if (plan.family().walkUp()) { return null; }
        String name = NAMES[UrbanHash.range(0, NAMES.length - 1, seed, REVISION, UrbanSalts.CIVIC_NAME, plan.id(), 0, 0)];
        return switch (plan.family()) {
            case GROCERY -> name + (plan.template().startsWith("convenience") ? " Corner Market" : " Grocers");
            case CLINIC -> name + " Clinic & Pharmacy";
            case SCHOOL -> name + " Colony School";
            case OFFICE -> name + " House offices";
            case SECURITY -> name + " Security Post";
            case WAREHOUSE -> name + " Depot & Workshop";
            case APARTMENT, SHOP, TRANSIT -> null;
        };
    }
}
