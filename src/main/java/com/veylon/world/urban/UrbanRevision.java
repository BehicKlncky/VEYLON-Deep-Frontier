package com.veylon.world.urban;

import com.veylon.world.World;

/**
 * Which revision of urban layout and urban content a world was created under,
 * and which ones this build can still honour (urban-survival decision D-04).
 *
 * <h2>Two kinds of revision</h2>
 *
 * <p>The <b>layout revision</b> covers everything a save re-derives instead of
 * storing: blocks, plans and the stable ids in {@link UrbanIds}. It is fixed by
 * the generator version, one urban generator per layout revision, so it is
 * known the moment a save's header is read and before bootstrap generates a
 * single chunk. A change that would alter an existing world's blocks, plans or
 * ids — a reshaped template, a new rule, catalogue growth that changes what an
 * existing parcel stamps — is never made under an existing generator. It adds
 * a new generator version and layout revision, and the old one either keeps
 * producing its old output (pinned by {@code WorldGeneratorFingerprintTest}) or
 * is retired.
 *
 * <p>The <b>content revision</b> covers what is rolled rather than stamped:
 * loot, encounter and trade tables. It never shapes geometry. The city's is
 * {@value #ECONOMY_CONTENT}: a new world records it before any chunk generates,
 * saves keep it in the {@code urban.meta} section, and a load restores it from
 * there once it has checked it.
 *
 * <p>Under the current-version save policy (0.9.2) a retired layout leaves the
 * supported generator set ({@link World#isSupportedGenerator}), and a save
 * naming it is refused.
 */
public final class UrbanRevision {

    /** Layout revision of {@link World#GEN_URBAN}: the street datum and nothing else. */
    public static final int LAYOUT_DATUM_PLACEHOLDER = 1;
    /**
     * Layout revision of {@link World#GEN_URBAN_STREETS}: the street network,
     * districts and reserved parcels of {@link CityPlanner}, with no buildings.
     */
    public static final int LAYOUT_STREET_NETWORK = 2;
    /** Frozen building template revision one, without building stamping (milestone 05). */
    public static final int LAYOUT_BUILDING_PLANS = 3;
    /** Frozen catalogue used by generator 6; later catalogues append another constant. */
    public static final int BUILDING_TEMPLATE_WALKUPS = 1;
    /** Generated, furnished apartments and shops (milestone 06). */
    public static final int LAYOUT_GENERATED_APARTMENTS = 4;
    /** Frozen furnishings and abandonment overlays, preserving catalogue one. */
    public static final int BUILDING_TEMPLATE_FURNISHED = 2;
    /** Milestone 06 native-QA refinement; earlier generated stairs remain frozen. */
    public static final int LAYOUT_SHAPED_STAIRS = 5;
    public static final int BUILDING_TEMPLATE_SHAPED_STAIRS = 3;
    public static final int LAYOUT_STARTER = 6;
    public static final int BUILDING_TEMPLATE_STARTER = 4;
    public static final int LAYOUT_ENCOUNTERS = 7;
    /**
     * Commercial and civic catalogue (milestone 12): template four's walk-ups and starter
     * superblock unchanged, plus six specialist families on the same skeleton.
     */
    public static final int BUILDING_TEMPLATE_CIVIC = 5;
    /** Layout of {@link World#GEN_URBAN_CIVIC}: layout seven plus template five. */
    public static final int LAYOUT_CIVIC = 8;
    /**
     * Layout of {@link World#GEN_URBAN_DISTRICTS}, six districts (milestone 13):
     * {@link DistrictMap} identities, district superblocks and uses, and the
     * {@link UrbanOverlay} raster, on the unchanged layout-two street lattice.
     */
    public static final int LAYOUT_DISTRICTS = 9;
    /**
     * The district catalogue (milestone 13): which family and variant each parcel of a
     * six-district plan carries. Its plans are template-four walk-ups and template-five
     * commercial and civic buildings, so it selects proven geometry rather than adding any.
     */
    public static final int BUILDING_TEMPLATE_DISTRICTS = 6;
    /**
     * Layout of {@link World#GEN_URBAN_UNDERGROUND}, underground and rooftop routes (milestone
     * 14): layout nine's six-district city plan,
     * unchanged, plus the {@link TransitNetwork} under the boundary avenues and the service
     * passages and roof connectors between buildings.
     */
    public static final int LAYOUT_UNDERGROUND = 10;
    /**
     * The route catalogue (milestone 14): the district catalogue's plans with basements under
     * every walk-up apartment outside the starter superblock, service doors, hidden cellars,
     * guarded parapets, stair bulkheads, fire escapes and roof connectors.
     */
    public static final int BUILDING_TEMPLATE_ROUTES = 7;
    /**
     * Layout of {@link World#GEN_URBAN_ECOLOGY}, alien ecology and city wildlife (milestone 15):
     * layout ten exactly (city, routes, transit and template seven), plus the quarantine's growth
     * sites ({@link EcologySites}). Wildlife habitats are plan metadata and stamp nothing.
     */
    public static final int LAYOUT_ECOLOGY = 11;
    /**
     * Layout of {@link World#GEN_URBAN_SURVIVORS}, survivor camps and hidden civilians
     * (milestone 16): layout eleven exactly, plus each region's {@link SurvivorSites}. A site
     * is plan metadata over buildings that already exist; it stamps nothing.
     */
    public static final int LAYOUT_SURVIVORS = 12;
    /**
     * Layout of {@link World#GEN_URBAN_STRONGHOLDS}, guarded strongholds and a raider yard
     * (milestone 17): layout twelve, plus each region's {@link CompoundClaims}. A claimed
     * parcel keeps its family and template-seven plan but is held (or, for a raider yard's back
     * way, unheld), and {@link UrbanCompoundStamper} closes the compound's passages or alley
     * mouths with a barricade and a gate.
     */
    public static final int LAYOUT_STRONGHOLDS = 13;
    /**
     * Layout of {@link World#GEN_URBAN_REFUGES}, safehouses, salvage and fortification (milestone
     * 18): layout thirteen exactly, plus each region's burnt-out cars ({@link VehicleSites}),
     * stamped by {@link UrbanVehicleStamper} into one lane of its local streets.
     */
    public static final int LAYOUT_REFUGES = 14;
    /**
     * Layout of {@link World#GEN_URBAN_UTILITIES}, water, power and refuge utilities (milestone 19):
     * layout fourteen exactly, every block, plan and id, under the utility rules: a building's taps
     * share the finite stale water left in its pipes ({@link UrbanUtilities}), and generators, work
     * lamps and water purifiers are put down from salvage. It stamps nothing new.
     */
    public static final int LAYOUT_UTILITIES = 15;
    /**
     * Layout of {@link World#GEN_URBAN_MISSIONS}, urban missions and the long-term objective (milestone
     * 20): layout fifteen exactly, every block, plan and id, plus the old relay mast ({@link RelaySites})
     * on the roof of one building in the civic precinct nearest the spawn, which the communications
     * objective repairs. Missions, rumours and the broadcast are rules over that city.
     */
    public static final int LAYOUT_MISSIONS = 16;
    /**
     * Layout of {@link World#GEN_URBAN_ECONOMY}, the survival economy (milestone 23): layout sixteen
     * exactly, every block, plan and id, under the economy's rules and with content revision
     * {@value #ECONOMY_CONTENT}'s supplies. It stamps nothing new.
     */
    public static final int LAYOUT_ECONOMY = 17;

    /**
     * The city's content revision (milestone 23): scarcer, purpose-led tables and lean starter
     * reservations. A save records it in {@code urban.meta} and {@code urban.containers}, and the loot
     * rolls hash it.
     */
    public static final int ECONOMY_CONTENT = 4;

    /** The urban generator the development selector creates: the newest layout. */
    public static final int DEVELOPMENT_GENERATOR = World.GEN_URBAN_ECONOMY;

    private UrbanRevision() {
    }

    /**
     * The layout revision an urban generator version builds.
     *
     * @throws IllegalArgumentException for a generator that is not urban
     */
    public static int layoutRevisionOf(int generatorVersion) {
        return switch (generatorVersion) {
            case World.GEN_URBAN -> LAYOUT_DATUM_PLACEHOLDER;
            case World.GEN_URBAN_STREETS -> LAYOUT_STREET_NETWORK;
            case World.GEN_URBAN_PLANS -> LAYOUT_BUILDING_PLANS;
            case World.GEN_URBAN_APARTMENTS -> LAYOUT_GENERATED_APARTMENTS;
            case World.GEN_URBAN_SHAPED_STAIRS -> LAYOUT_SHAPED_STAIRS;
            case World.GEN_URBAN_STARTER -> LAYOUT_STARTER;
            case World.GEN_URBAN_ENCOUNTERS -> LAYOUT_ENCOUNTERS;
            case World.GEN_URBAN_CIVIC -> LAYOUT_CIVIC;
            case World.GEN_URBAN_DISTRICTS -> LAYOUT_DISTRICTS;
            case World.GEN_URBAN_UNDERGROUND -> LAYOUT_UNDERGROUND;
            case World.GEN_URBAN_ECOLOGY -> LAYOUT_ECOLOGY;
            case World.GEN_URBAN_SURVIVORS -> LAYOUT_SURVIVORS;
            case World.GEN_URBAN_STRONGHOLDS -> LAYOUT_STRONGHOLDS;
            case World.GEN_URBAN_REFUGES -> LAYOUT_REFUGES;
            case World.GEN_URBAN_UTILITIES -> LAYOUT_UTILITIES;
            case World.GEN_URBAN_MISSIONS -> LAYOUT_MISSIONS;
            case World.GEN_URBAN_ECONOMY -> LAYOUT_ECONOMY;
            default -> throw new IllegalArgumentException(
                    "generator " + generatorVersion + " is not an urban generator");
        };
    }

    /** Resolved from the saved generator before bootstrap; zero means no building catalogue. */
    public static int buildingTemplateRevisionOf(int generatorVersion) {
        return switch (generatorVersion) {
            case World.GEN_URBAN, World.GEN_URBAN_STREETS -> 0;
            case World.GEN_URBAN_PLANS -> BUILDING_TEMPLATE_WALKUPS;
            case World.GEN_URBAN_APARTMENTS -> BUILDING_TEMPLATE_FURNISHED;
            case World.GEN_URBAN_SHAPED_STAIRS -> BUILDING_TEMPLATE_SHAPED_STAIRS;
            case World.GEN_URBAN_STARTER, World.GEN_URBAN_ENCOUNTERS -> BUILDING_TEMPLATE_STARTER;
            case World.GEN_URBAN_CIVIC -> BUILDING_TEMPLATE_CIVIC;
            case World.GEN_URBAN_DISTRICTS -> BUILDING_TEMPLATE_DISTRICTS;
            case World.GEN_URBAN_UNDERGROUND, World.GEN_URBAN_ECOLOGY, World.GEN_URBAN_SURVIVORS,
                 World.GEN_URBAN_STRONGHOLDS, World.GEN_URBAN_REFUGES, World.GEN_URBAN_UTILITIES,
                 World.GEN_URBAN_MISSIONS, World.GEN_URBAN_ECONOMY
                    -> BUILDING_TEMPLATE_ROUTES;
            default -> throw new IllegalArgumentException("not an urban generator " + generatorVersion);
        };
    }

}
