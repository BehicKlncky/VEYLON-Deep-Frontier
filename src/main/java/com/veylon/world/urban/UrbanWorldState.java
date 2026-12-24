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
 * <p>The layout revision is the city's, {@value UrbanRevision#LAYOUT_ECONOMY}. The content revision
 * is always {@value UrbanRevision#ECONOMY_CONTENT} and is resolved separately: bootstrap resolves
 * it for a fresh world before any chunk generates, while a load leaves it unresolved until the
 * {@code urban.meta} section has been read and checked. Until then reading it throws, and the
 * container ledger and the encounter and site directors stand still, so the blocks a load restores
 * first are never taken for changes made in play.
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

    /**
     * Region plans kept at once, and as many of every other plan a region has one of (DESIGN §10,
     * package 03). The widest view and what is planned ahead of it reach nine regions (0.9.2
     * milestone 06); the rest is for those left behind and those that errands and saves name.
     */
    public static final int MAX_REGION_PLANS = 24;
    /**
     * Pure building plans only; no fixture or container state lives in this cache. The widest view
     * and what is planned ahead of it hold about 300, and a cache they fill drops what they need next.
     */
    public static final int MAX_BUILDING_PLANS = 512;
    /** Transit segments kept at once; a region reads two, a junction chunk four. */
    public static final int MAX_TRANSIT_SEGMENTS = 64;
    /**
     * Route catalogues (one per cached region, at most {@value #MAX_REGION_PLANS}) and transit
     * segments kept at once, the runtime snapshot's {@code routePlans} cap.
     */
    public static final int MAX_ROUTE_PLANS = MAX_REGION_PLANS + MAX_TRANSIT_SEGMENTS;

    private static final int UNRESOLVED = 0;
    /** Districts remembered at once: eight by eight regions, more than any frame reads. */
    private static final int DISTRICT_SLOTS = 64;

    private final long seed;
    private final BoundedPlanCache<Long, DistrictPlan> regionPlans;
    private final BoundedPlanCache<Long, BuildingPlan> buildingPlans;
    /** Each region's route catalogue, beside its plan. */
    private final BoundedPlanCache<Long, RouteCatalogue> routeCatalogues;
    private final BoundedPlanCache<Long, TransitNetwork.Segment> transitSegments;
    /** Each region's growth sites and wildlife habitats, beside its plan. */
    private final BoundedPlanCache<Long, EcologySites> ecologySites;
    /** Each region's survivor camp and hidden refuge, beside its plan. */
    private final BoundedPlanCache<Long, SurvivorSites> survivorSites;
    /** Each region's burnt-out cars, beside its plan. */
    private final BoundedPlanCache<Long, VehicleSites> vehicleSites;
    /** The parcels each region's threat budget occupies (milestone 24). */
    private final BoundedPlanCache<Long, java.util.List<Integer>> threatBudgets;
    private int contentRevision = UNRESOLVED;
    /** Persistent sparse state, separate from evictable pure plan caches. */
    public final UrbanContainers containers = new UrbanContainers();
    /** The stations and hidden cellars this world's survivor has found (milestone 14). */
    public final UrbanDiscovery discovery = new UrbanDiscovery();
    /** The strength left in damaged barricades and in braced doors (milestone 18). */
    public final UrbanFortifications fortifications = new UrbanFortifications();
    /** The storeys the survivor has claimed as refuges, and home (milestone 18). */
    public final UrbanRefuges refuges = new UrbanRefuges();
    /** The water drawn from each building's taps, and the refuge devices (milestone 19). */
    public final UrbanUtilities utilities = new UrbanUtilities();
    /** What the survivor has learned and done toward the city's communications (milestone 20). */
    public final UrbanMissions missions = new UrbanMissions();
    /** The districts walked and buildings entered, which the map labels (milestone 21). */
    public final UrbanVisits visits = new UrbanVisits();
    /** What the plans say about the places those records name, kept so that a save plans nothing. */
    public final PlanFacts facts = new PlanFacts(this);
    /** The districts of the regions last asked for, one slot each, told apart by their region's id. */
    private final UrbanDistrict[] districts = new UrbanDistrict[DISTRICT_SLOTS];
    private final long[] districtRegions = new long[DISTRICT_SLOTS];
    /** The starter refuge with its courtyard's utilities, planned once on first need. */
    private UrbanStarterSite starter;
    /** The world's relay mast, planned once on first need (milestone 20). */
    private RelaySites.Site relay;
    private boolean relayPlanned;
    /** Times the relay was planned, for {@link #planned}. */
    private long relaysPlanned;
    /**
     * The starter refuge and its ground-floor respawn anchor (milestone 08): the
     * fallback respawn behind the claimed refuges, and its ground floor is the first claim.
     */
    public long refugeBuilding;
    public com.veylon.util.Vec3i refugeAnchor;
    public boolean refugeSectionRestored;

    public UrbanWorldState(long seed) {
        this.seed = seed;
        this.regionPlans = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.buildingPlans = new BoundedPlanCache<>(MAX_BUILDING_PLANS);
        this.routeCatalogues = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.transitSegments = new BoundedPlanCache<>(MAX_TRANSIT_SEGMENTS);
        this.ecologySites = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.survivorSites = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.vehicleSites = new BoundedPlanCache<>(MAX_REGION_PLANS);
        this.threatBudgets = new BoundedPlanCache<>(MAX_REGION_PLANS);
    }

    /** The layout the city builds, which a save records in {@code urban.meta}. */
    public int layoutRevision() {
        return UrbanRevision.LAYOUT_ECONOMY;
    }

    public boolean contentRevisionResolved() {
        return contentRevision != UNRESOLVED;
    }

    /**
     * @throws IllegalStateException while a load has not yet checked the save's revision
     */
    public int contentRevision() {
        if (contentRevision == UNRESOLVED) {
            throw new IllegalStateException("urban content revision is not resolved yet");
        }
        return contentRevision;
    }

    /**
     * Opens this world's content: from now on it rolls the city's one content revision,
     * {@value UrbanRevision#ECONOMY_CONTENT}. A world resolves it exactly once.
     *
     * @throws IllegalStateException if the revision was already resolved
     */
    public void resolveContentRevision() {
        if (contentRevision != UNRESOLVED) {
            throw new IllegalStateException("urban content revision is already resolved ("
                    + contentRevision + ")");
        }
        contentRevision = UrbanRevision.ECONOMY_CONTENT;
    }

    // ---- generation ----------------------------------------------------------

    /** Generates one chunk of the city; writes only inside it. */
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
        if (district.district == UrbanDistrict.CIVIC) {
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
        return regionPlans.get(key, ignored -> CityPlanner.planDistricts(seed, rx, rz));
    }

    public int cachedBuildingPlans() { return buildingPlans.size(); }

    /** A validated whole-building proposal, or null outside every parcel. */
    public BuildingPlan buildingAt(int x, int z) {
        ParcelPlan parcel = parcelAt(x, z);
        if (parcel == null) { return null; }
        // The family follows the parcel's own (pure, cached) district plan, and its routes come from
        // the region's cached catalogue.
        return buildingPlans.get(UrbanIds.building(parcel.id(), 0), ignored ->
                BuildingPlanner.planRoutes(parcel, planAt(x, z), routes(StreetNetwork.regionOf(x),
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
     * The planned lock of a compound gate leaf (milestone 17): keyed, as its guards keep it;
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
     * The survivor sites of a region, cached; each is planned when it is first asked for. Pure, and
     * rebuilt identically after eviction; the people's state lives elsewhere.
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

    /**
     * The city's relay mast, planned on first need, which bootstrap has as the world is made or
     * loaded, and kept: one record, pure and rebuilt identically in any session; null only on a seed
     * no test has found, where no civic roof leaves room for it.
     */
    public RelaySites.Site relay() {
        if (!relayPlanned) {
            relay = RelaySites.plan(seed, this);
            relayPlanned = true;
            relaysPlanned++;
        }
        return relay;
    }

    /**
     * The starter refuge and its courtyard's fire and collector, planned on first need and kept:
     * every hostile body that would appear anywhere asks how near it is, and every save checks the
     * respawn anchor against it, long after region (0, 0) and the refuge have left the caches.
     */
    UrbanStarterSite starterSite() {
        if (starter == null) { starter = UrbanStarterSite.plan(this); }
        return starter;
    }

    /** Whether a cell is the relay's cabinet or mast. Plans only. */
    public boolean relayAt(int x, int y, int z) {
        RelaySites.Site r = relay();
        return r != null && r.holds(x, y, z);
    }

    /** Vehicle plans currently cached, for the runtime bounds snapshot; never above {@value #MAX_REGION_PLANS}. */
    public int cachedVehiclePlans() {
        return vehicleSites.size();
    }

    /** One transit segment, planned once and cached; absent beyond the planned city. */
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
     * The parcel indices a region's threat budget occupies, planned once and cached
     * (urban milestone 24). The planner is pure in the region's plans, so an evicted budget comes
     * back identical.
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

    /** Whether a plan is cached whole, marking it as just used. For {@link CityLookAhead} alone. */
    boolean holds(CityLookAhead.Unit unit, long key) {
        return switch (unit) {
            case DISTRICT -> regionPlans.held(key) != null;
            case ROUTES -> routeCatalogues.held(key) != null;
            case BUILDING -> buildingPlans.held(key) != null;
            case SITES -> {
                SurvivorSites sites = survivorSites.held(key);
                yield sites != null && sites.allPlanned();
            }
            case SEGMENT -> transitSegments.held(key) != null;
            case VEHICLES -> vehicleSites.held(key) != null;
            case ECOLOGY -> ecologySites.held(key) != null;
            case BUDGET -> threatBudgets.held(key) != null;
        };
    }

    /**
     * The plans built since this state was made, by kind: planned, not looked up. An instrument
     * for tests and QA; nothing in the game may ask what is planned already.
     */
    public PlanCounts planned() {
        return new PlanCounts(regionPlans.planned(), routeCatalogues.planned(), buildingPlans.planned(),
                survivorSites.planned(), transitSegments.planned(), threatBudgets.planned(),
                ecologySites.planned(), vehicleSites.planned(), relaysPlanned);
    }

    /**
     * Drops every cached plan and the relay, as if all had been evicted. For tests and QA: the
     * plans come back identical, so nothing but time may differ afterwards. {@link #planned}
     * counts on, and the starter site and the {@link #facts}, which no travel evicts, stay.
     */
    public void forgetPlans() {
        regionPlans.clear();
        buildingPlans.clear();
        routeCatalogues.clear();
        transitSegments.clear();
        ecologySites.clear();
        survivorSites.clear();
        vehicleSites.clear();
        threatBudgets.clear();
        java.util.Arrays.fill(districts, null);
        relay = null;
        relayPlanned = false;
    }

    /**
     * Takes over the cached plans of another state of this seed and its {@link #facts} about them,
     * and leaves it with none. Both are pure, so this only saves planning them again: a load that has
     * proved a save in a throwaway world hands what it planned there to the world it then builds.
     * Nothing else moves: every ledger, the refuge's identity and the content revision stay each
     * world's own.
     *
     * @throws IllegalArgumentException if the other state plans another seed's city
     */
    public void takePlans(UrbanWorldState from) {
        if (from.seed != seed) { throw new IllegalArgumentException("plans of another seed's city"); }
        regionPlans.takeAll(from.regionPlans);
        buildingPlans.takeAll(from.buildingPlans);
        routeCatalogues.takeAll(from.routeCatalogues);
        transitSegments.takeAll(from.transitSegments);
        ecologySites.takeAll(from.ecologySites);
        survivorSites.takeAll(from.survivorSites);
        for (SurvivorSites sites : survivorSites.plans()) { sites.movedTo(this); }
        vehicleSites.takeAll(from.vehicleSites);
        threatBudgets.takeAll(from.threatBudgets);
        if (from.starter != null) { starter = from.starter; }
        if (from.relayPlanned) {
            relay = from.relay;
            relayPlanned = true;
        }
        facts.takeAll(from.facts);
        from.forgetPlans();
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

    /**
     * The district identity of a column's region, or null beyond the planned city. It is the
     * {@link DistrictMap}'s, which a region's plan is built from, so no region is planned to answer:
     * the mesher asks for every column, and every searched container's temperature asks each slow tick.
     */
    public UrbanDistrict districtAt(int x, int z) {
        int rx = StreetNetwork.regionOf(x), rz = StreetNetwork.regionOf(z);
        return CityPlanner.isPlannable(rx, rz) ? districtOf(rx, rz) : null;
    }

    /** The district of a plannable region. The map scans two rings near the spawn, so answers are kept. */
    private UrbanDistrict districtOf(int rx, int rz) {
        int slot = rx & 7 | (rz & 7) << 3;
        long region = UrbanIds.district(rx, rz);
        if (districts[slot] == null || districtRegions[slot] != region) {
            districts[slot] = DistrictMap.districtOf(seed, rx, rz);
            districtRegions[slot] = region;
        }
        return districts[slot];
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
