package com.veylon.world.urban;

import com.veylon.world.Chunk;

/**
 * The urban state of the city: its layout and content revisions, its bounded caches of district,
 * building, route, site and wreck plans, and the plan queries built on them.
 *
 * <p>{@code World} owns exactly one of these when it is the city and none otherwise, so the
 * wilderness never carries urban state, and a new world or a load — each a new {@code World} —
 * can never inherit the previous world's.
 *
 * <p>The layout revision follows from the generator version at construction. The content revision
 * is resolved separately: bootstrap records the current one for a fresh world before any chunk
 * generates, while a load leaves it unresolved until the {@code urban.meta} section has been read.
 * Reading it before then throws, so content can never be rolled against a revision a save is about
 * to replace.
 *
 * <h2>Plans and queries</h2>
 *
 * <p>District plans are pure, so the cache holds at most
 * {@value #MAX_REGION_PLANS} of them and rebuilds an evicted one identically;
 * nothing persistent lives there. The queries answer from the plan, never from
 * the column top, because {@code World.surfaceHeight} reports whatever is
 * highest — a tree crown, or a roof:
 * <ul>
 *   <li>{@link #groundY}: the walkable ground slab of a column (the street
 *       datum);</li>
 *   <li>{@link UrbanDatum#slabY} and {@link UrbanDatum#floorContaining}: the
 *       floors of the datum;</li>
 *   <li>{@link #plannedRoofY}: the storey envelope over a parcel — a
 *       reservation — and the ground elsewhere;</li>
 *   <li>{@link #surfaceAt}, {@link #parcelAt} and {@link #districtAt}: plan
 *       metadata for a column.</li>
 * </ul>
 * Queries never generate chunks and never touch world blocks.
 */
public final class UrbanWorldState {

    /** Region plans kept at once (DESIGN §10, package 03). */
    public static final int MAX_REGION_PLANS = 16;
    /** Pure building plans only; no fixture or container state lives in this cache. */
    public static final int MAX_BUILDING_PLANS = 256;
    /** Transit segments of layout ten kept at once; a region reads two, a junction chunk four. */
    public static final int MAX_TRANSIT_SEGMENTS = 64;
    /**
     * Route catalogues (one per cached region, at most {@value #MAX_REGION_PLANS}) and transit
     * segments kept at once, the runtime snapshot's {@code routePlans} cap.
     */
    public static final int MAX_ROUTE_PLANS = MAX_REGION_PLANS + MAX_TRANSIT_SEGMENTS;

    private static final int UNRESOLVED = 0;

    private final long seed;
    private final int layoutRevision;
    private final BoundedPlanCache<Long, DistrictPlan> regionPlans;
    private final int buildingTemplateRevision;
    private final BoundedPlanCache<Long, BuildingPlan> buildingPlans;
    /** Layout ten: each region's route catalogue, beside its plan. */
    private final BoundedPlanCache<Long, RouteCatalogue> routeCatalogues;
    private final BoundedPlanCache<Long, TransitNetwork.Segment> transitSegments;
    /** Layout eleven: each region's growth sites and wildlife habitats, beside its plan. */
    private final BoundedPlanCache<Long, EcologySites> ecologySites;
    /** Layout twelve: each region's survivor camp and hidden refuge, beside its plan. */
    private final BoundedPlanCache<Long, SurvivorSites> survivorSites;
    /** Layout fourteen: each region's burnt-out cars, beside its plan. */
    private final BoundedPlanCache<Long, VehicleSites> vehicleSites;
    /** Encounter catalogues three to six: the parcels each region's threat budget occupies (milestone 24). */
    private final BoundedPlanCache<Long, java.util.List<Integer>> threatBudgets;
    private int contentRevision = UNRESOLVED;
    /** Persistent sparse state, separate from evictable pure plan caches. */
    public final UrbanContainers containers = new UrbanContainers();
    /** Layout ten: the stations and hidden cellars this world's survivor has found. */
    public final UrbanDiscovery discovery = new UrbanDiscovery();
    /** Layout fourteen: the strength left in damaged barricades and in braced doors (milestone 18). */
    public final UrbanFortifications fortifications = new UrbanFortifications();
    /** Layout fourteen: the storeys the survivor has claimed as refuges, and home (milestone 18). */
    public final UrbanRefuges refuges = new UrbanRefuges();
    /** Layout fifteen: the water drawn from each building's taps (milestone 19). */
    public final UrbanUtilities utilities = new UrbanUtilities();
    /** Layout sixteen: what the survivor has learned and done toward the city's communications (milestone 20). */
    public final UrbanMissions missions = new UrbanMissions();
    /** Layout sixteen: the districts walked and buildings entered, which the map labels (milestone 21). */
    public final UrbanVisits visits = new UrbanVisits();
    /** Layout sixteen: the world's relay mast, planned once on first need (milestone 20). */
    private RelaySites.Site relay;
    private boolean relayPlanned;
    /**
     * The starter refuge and its ground-floor respawn anchor (milestone 08). In layout fourteen it
     * is the fallback respawn behind the claimed refuges, and its ground floor is the first claim.
     */
    public long refugeBuilding;
    public com.veylon.util.Vec3i refugeAnchor;
    public boolean refugeSectionRestored;

    /**
     * @throws IllegalArgumentException for a generator that is not the city
     */
    public UrbanWorldState(long seed, int generatorVersion) {
        if (!com.veylon.world.World.isUrbanGenerator(generatorVersion)) {
            throw new IllegalArgumentException("generator " + generatorVersion + " is not the city");
        }
        this.seed = seed;
        this.layoutRevision = UrbanRevision.layoutRevisionOf(generatorVersion);
        this.buildingTemplateRevision = UrbanRevision.buildingTemplateRevisionOf(generatorVersion);
        this.regionPlans = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.buildingPlans = new BoundedPlanCache<>(MAX_BUILDING_PLANS);
        this.routeCatalogues = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.transitSegments = new BoundedPlanCache<>(MAX_TRANSIT_SEGMENTS);
        this.ecologySites = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.survivorSites = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.vehicleSites = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.threatBudgets = new BoundedPlanCache<>(MAX_REGION_PLANS);
    }

    public int layoutRevision() {
        return layoutRevision;
    }

    public boolean contentRevisionResolved() {
        return contentRevision != UNRESOLVED;
    }

    /**
     * @throws IllegalStateException while a load has not yet restored the revision
     */
    public int contentRevision() {
        if (contentRevision == UNRESOLVED) {
            throw new IllegalStateException("urban content revision is not resolved yet");
        }
        return contentRevision;
    }

    /**
     * Fixes this world's content revision. A world resolves it exactly once.
     *
     * @throws IllegalArgumentException for a revision this build cannot honour
     * @throws IllegalStateException if the revision was already resolved
     */
    public void resolveContentRevision(int revision) {
        UrbanRevision.requireSupportedContent(revision);
        if (revision < 3) {
            throw new IllegalArgumentException("starter layout requires urban content revision 3 or later");
        }
        // The city rolls the economy's supplies alone (milestone 23).
        if (revision != UrbanRevision.ECONOMY_CONTENT) {
            throw new IllegalArgumentException("economy layout requires urban content revision "
                    + UrbanRevision.ECONOMY_CONTENT);
        }
        if (contentRevision != UNRESOLVED) {
            throw new IllegalStateException("urban content revision is already resolved ("
                    + contentRevision + ")");
        }
        contentRevision = revision;
    }

    // ---- generation ----------------------------------------------------------

    /** Generates one chunk of this world's urban layout; writes only inside it. */
    public void stamp(Chunk chunk, float soilMoisture) {
        int rx = StreetNetwork.regionOf(chunk.cx * Chunk.SX);
        int rz = StreetNetwork.regionOf(chunk.cz * Chunk.SZ);
        if (!CityPlanner.isPlannable(rx, rz)) {
            UrbanChunkStamper.stampDatum(chunk, soilMoisture);
            return;
        }
        DistrictPlan district = regionPlan(rx, rz);
        UrbanChunkStamper.stamp(chunk, district, soilMoisture);
        UrbanBuildingStamper.stamp(chunk, district, this);
        UrbanOverlayStamper.stamp(chunk, district);
        if (rx == 0 && rz == 0) { UrbanStarterSite.of(this).stamp(chunk); }
        // Routes come last: tunnels under the avenues, then what buildings declared outside them.
        UrbanRouteStamper.stamp(chunk, district, this);
        // A compound's barricades and gate close passages and alley mouths no route uses.
        UrbanCompoundStamper.stamp(chunk, sites(rx, rz));
        // Wrecks stand in one lane of a local street, clear of every other plan.
        UrbanVehicleStamper.stamp(chunk, vehicles(rx, rz));
        // Growth last of all: its carpet and node lie over the courtyard and square.
        UrbanEcologyStamper.stamp(chunk, ecology(rx, rz));
        // The relay mast stands on its roof over everything.
        if (DistrictMap.districtOf(seed, rx, rz) == UrbanDistrict.CIVIC) {
            RelaySites.Site r = relay();
            if (r != null && r.rx() == rx && r.rz() == rz) { RelaySites.stamp(chunk, r); }
        }
    }

    // ---- plan queries ------------------------------------------------------

    /**
     * The plan of a region, built on first request and kept in the bounded cache.
     *
     * @throws IllegalArgumentException for a region urban ids cannot name
     */
    public DistrictPlan regionPlan(int rx, int rz) {
        long key = UrbanIds.district(rx, rz);
        // The six districts on the layout-two street lattice.
        return regionPlans.get(key, ignored -> CityPlanner.planDistricts(seed, rx, rz));
    }

    public int buildingTemplateRevision() { return buildingTemplateRevision; }

    public int cachedBuildingPlans() { return buildingPlans.size(); }

    /** A validated whole-building proposal, or null outside every parcel. */
    public BuildingPlan buildingAt(int x, int z) {
        ParcelPlan parcel = parcelAt(x, z);
        if (parcel == null) { return null; }
        // The family follows the parcel's own (pure, cached) district plan, and template seven adds
        // the region's routes from its cached catalogue.
        return buildingPlans.get(UrbanIds.building(parcel.id(), 0), ignored ->
                BuildingPlanner.planRoutes(seed, parcel, planAt(x, z), routes(StreetNetwork.regionOf(x),
                        StreetNetwork.regionOf(z))).plan());
    }

    /**
     * The route catalogue of a region: its service passages, hidden cellar, fire
     * escapes and roof connectors. Pure and rebuilt identically after eviction.
     */
    public RouteCatalogue routes(int rx, int rz) {
        return routeCatalogues.get(UrbanIds.district(rx, rz), ignored -> {
            DistrictPlan plan = regionPlan(rx, rz);
            return RouteCatalogue.of(seed, plan, CompoundClaims.of(seed, plan));
        });
    }

    /**
     * The planned lock of a compound gate leaf (layout thirteen): keyed, as its guards keep it;
     * {@link com.veylon.world.FixtureStates#LOCK_NONE} for any other cell. Plans only.
     */
    public int compoundLockAt(int x, int y, int z) {
        CompoundSites.Gate gate = gateAt(x, z);
        return gate != null && gate.leaf(x, y, z) ? com.veylon.world.FixtureStates.LOCK_KEYED
                : com.veylon.world.FixtureStates.LOCK_NONE;
    }

    /** The words on a compound's gate sign at a column, or null where none stands. */
    public String compoundSignAt(int x, int z) {
        if (!CityPlanner.isPlannable(StreetNetwork.regionOf(x), StreetNetwork.regionOf(z))) {
            return null;
        }
        for (CompoundSites.Compound c : sites(StreetNetwork.regionOf(x), StreetNetwork.regionOf(z)).compounds()) {
            if (c.sign().x() == x && c.sign().z() == z) { return c.signText(); }
        }
        return null;
    }

    private CompoundSites.Gate gateAt(int x, int z) {
        if (!CityPlanner.isPlannable(StreetNetwork.regionOf(x), StreetNetwork.regionOf(z))) {
            return null;
        }
        for (CompoundSites.Compound c : sites(StreetNetwork.regionOf(x), StreetNetwork.regionOf(z)).compounds()) {
            if (c.gate().column(x, z)) { return c.gate(); }
        }
        return null;
    }

    /**
     * The growth sites and wildlife habitats of a region, planned once and cached.
     * Pure, and rebuilt identically after eviction.
     */
    public EcologySites ecology(int rx, int rz) {
        return ecologySites.get(UrbanIds.district(rx, rz), ignored -> EcologySites.of(seed, regionPlan(rx, rz)));
    }

    /** Ecology plans currently cached, for the runtime bounds snapshot; never above {@value #MAX_REGION_PLANS}. */
    public int cachedEcologyPlans() {
        return ecologySites.size();
    }

    /**
     * The survivor camp and hidden refuge of a region, planned once and cached.
     * Pure, and rebuilt identically after eviction; the people's state lives elsewhere.
     */
    public SurvivorSites sites(int rx, int rz) {
        return survivorSites.get(UrbanIds.district(rx, rz), ignored -> SurvivorSites.of(seed, regionPlan(rx, rz), this));
    }

    /** Site plans currently cached, for the runtime bounds snapshot; never above {@value #MAX_REGION_PLANS}. */
    public int cachedSitePlans() {
        return survivorSites.size();
    }

    /**
     * The burnt-out cars of a region, planned once and cached; {@link VehicleSites#NONE} outside the
     * planned city. Pure, and rebuilt identically after eviction.
     */
    public VehicleSites vehicles(int rx, int rz) {
        if (!CityPlanner.isPlannable(rx, rz)) { return VehicleSites.NONE; }
        return vehicleSites.get(UrbanIds.district(rx, rz), ignored -> VehicleSites.of(seed, regionPlan(rx, rz), sites(rx, rz)));
    }

    /** The wreck holding a cell, or null. Plans only. */
    public VehicleSites.Wreck wreckAt(int x, int y, int z) {
        return vehicles(StreetNetwork.regionOf(x), StreetNetwork.regionOf(z)).wreckAt(x, y, z);
    }

    /** Vehicle plans currently cached, for the runtime bounds snapshot; never above {@value #MAX_REGION_PLANS}. */
    /**
     * The city's relay mast, planned on first need and kept: one record, pure and rebuilt
     * identically in any session; null only on a seed no test has found, where no civic roof leaves
     * room for it.
     */
    public RelaySites.Site relay() {
        if (!relayPlanned) {
            relay = RelaySites.plan(seed, this);
            relayPlanned = true;
        }
        return relay;
    }

    /** Whether a cell is the relay's cabinet or mast. Plans only. */
    public boolean relayAt(int x, int y, int z) {
        RelaySites.Site r = relay();
        return r != null && r.holds(x, y, z);
    }

    public int cachedVehiclePlans() {
        return vehicleSites.size();
    }

    /** One transit segment of layout ten, planned once and cached; absent beyond the planned city. */
    public TransitNetwork.Segment segment(boolean northSouth, int line, int index) {
        return transitSegments.get(TransitNetwork.key(northSouth, line, index),
                ignored -> TransitNetwork.plan(seed, northSouth, line, index, this::regionPlan));
    }

    /** The segment a band position belongs to. */
    public TransitNetwork.Segment segment(TransitNetwork.Band band) {
        return segment(band.northSouth(), band.line(), band.index());
    }

    /**
     * The transit station whose footprint holds a column, or null: only boundary-avenue columns
     * can have one. Reads plans, never chunks.
     */
    public TransitStation stationAt(int x, int z) {
        for (boolean northSouth : new boolean[]{true, false}) {
            TransitNetwork.Band band = TransitNetwork.band(northSouth, x, z);
            if (band == null || !CityPlanner.isPlannable(StreetNetwork.regionOf(x), StreetNetwork.regionOf(z))) { continue; }
            TransitNetwork.Segment s = segment(band);
            if (s.present() && s.station().containsColumn(x, z)) { return s.station(); }
        }
        return null;
    }

    /**
     * Route catalogues and transit segments currently cached, for the runtime bounds snapshot;
     * never above {@value #MAX_ROUTE_PLANS}.
     */
    public int cachedRoutePlans() {
        return routeCatalogues.size() + transitSegments.size();
    }

    /**
     * The parcel indices a region's threat budget occupies under encounter catalogues three to six,
     * planned once and cached (urban milestone 24). The planner is pure in the region's plans, so an
     * evicted budget comes back identical.
     */
    public java.util.List<Integer> threatBudget(int rx, int rz, java.util.function.Supplier<java.util.List<Integer>> planner) {
        return threatBudgets.get(UrbanIds.district(rx, rz), ignored -> java.util.List.copyOf(planner.get()));
    }

    /** Threat budgets currently cached, for the runtime bounds snapshot; never above {@value #MAX_REGION_PLANS}. */
    public int cachedThreatBudgets() {
        return threatBudgets.size();
    }

    /** Region plans currently cached; never above {@value #MAX_REGION_PLANS}. */
    public int cachedRegionPlans() {
        return regionPlans.size();
    }

    /** The planned surface of a column; {@link UrbanSurface#DATUM} where nothing is planned. */
    public UrbanSurface surfaceAt(int x, int z) {
        DistrictPlan plan = planAt(x, z);
        return plan == null ? UrbanSurface.DATUM : plan.surfaceAt(x, z);
    }

    /** The walkable ground slab of a column; feet stand one block above it. */
    public int groundY(int x, int z) {
        return UrbanDatum.STREET_Y;
    }

    /**
     * The slab y of the storey envelope reserved over a column: the parcel's
     * planned roof inside a parcel, the ground elsewhere.
     */
    public int plannedRoofY(int x, int z) {
        ParcelPlan parcel = parcelAt(x, z);
        return parcel == null ? groundY(x, z) : parcel.plannedRoofY();
    }

    /**
     * The plan of a building by its stable id, through its region's parcel; null when the id names
     * no planned building. Plans only: no chunk is generated.
     */
    public BuildingPlan buildingById(long building) {
        if (!UrbanIds.isValid(building) || UrbanIds.kind(building) != UrbanIds.Kind.BUILDING) { return null; }
        int rx = UrbanIds.regionX(building), rz = UrbanIds.regionZ(building);
        if (!CityPlanner.isPlannable(rx, rz)) { return null; }
        ParcelPlan parcel = regionPlan(rx, rz).parcel(UrbanIds.parcelIndex(building));
        if (parcel == null) { return null; }
        BuildingPlan plan = buildingAt(parcel.x0(), parcel.z0());
        return plan != null && plan.id() == building ? plan : null;
    }

    /** The reserved parcel covering a column, or null. */
    public ParcelPlan parcelAt(int x, int z) {
        DistrictPlan plan = planAt(x, z);
        return plan == null ? null : plan.parcelAt(x, z);
    }

    /** The district identity of a column's region, or null where nothing is planned. */
    public UrbanDistrict districtAt(int x, int z) {
        DistrictPlan plan = planAt(x, z);
        return plan == null ? null : plan.district;
    }

    /**
     * {x, z} of the column a new player stands on: in front of the starter
     * refuge's courtyard door.
     */
    public int[] spawnColumn() {
        return regionPlan(0, 0).spawnAnchor();
    }

    private DistrictPlan planAt(int x, int z) {
        int rx = StreetNetwork.regionOf(x);
        int rz = StreetNetwork.regionOf(z);
        return CityPlanner.isPlannable(rx, rz) ? regionPlan(rx, rz) : null;
    }
}
