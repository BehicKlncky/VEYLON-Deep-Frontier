package com.veylon.world.urban;

import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.World;

import java.util.List;

/**
 * What the planners say about the places a city's records name (0.9.2 milestone 06): the few numbers
 * a save compares each record with, kept after the plans they came from have left their caches.
 *
 * <p>Every writer of a city section checks its records against the plans before the last good save is
 * replaced (urban D-250). The plans of a place far away are long evicted, so each save planned every
 * region it had ever named again, and its time grew with the city explored. A fact is tens of bytes,
 * so there is room for one beside every record.
 *
 * <ul>
 *   <li><b>Only a planner's answer is ever kept.</b> No method takes a fact, or a record to copy one
 *       from: each asks the plans what they say of an id or a cell, and keeps that. A record is only
 *       compared with the answer, so one that went wrong after its fact was kept is still refused, and
 *       a fact asked for with a wrong id finds nothing.</li>
 *   <li><b>One way to ask.</b> The codecs of saving and loading ask here. What is not known is planned
 *       then and there, so an answer never depends on what happens to be kept. Play asks once, when a
 *       container is touched, a site or an encounter registered or a device put down, while the plans are
 *       at hand.</li>
 *   <li><b>"No such place" is never kept</b>: it refuses the save or the load that asked.</li>
 *   <li><b>Bounded</b> by the ledgers whose records it describes, least recently asked out first, and
 *       planned again identically when missed. What this gives up is catching a planner that answers
 *       differently the second time: a load, which starts without facts, and the generation pins catch
 *       that.</li>
 * </ul>
 * Owned by its {@link UrbanWorldState}; main thread only. Nothing here is saved.
 */
public final class PlanFacts {
    /** Encounter records a city keeps ({@code UrbanEncounterDirector.MAX_RECORDS}). */
    public static final int MAX_ENCOUNTERS = 32_768;
    /** Registered survivor sites ({@code UrbanSiteDirector.MAX_SITES}) and both parties of every mission. */
    public static final int MAX_SITES = 1_024 + 2 * UrbanMissions.MAX_RECORDS;
    /** Tapped buildings and the clinics missions name. */
    public static final int MAX_BUILDINGS = UrbanUtilities.MAX_TAPPED + UrbanMissions.MAX_RECORDS;
    /** Every fact at once, the runtime snapshot's {@code planFacts} cap. */
    public static final int MAX_FACTS = UrbanContainers.MAX_ENTRIES + MAX_ENCOUNTERS + MAX_SITES + MAX_BUILDINGS
            + UrbanRefuges.MAX_CLAIMS + UrbanUtilities.MAX_DEVICES + UrbanMissions.MAX_RECORDS;

    /**
     * A planned container: its fixture id, cell and block, its building, whether survivors own what is
     * in it and how long it takes to search.
     */
    public record Container(long id, Vec3i position, BlockType block, long building, boolean survivors,
                            float searchSeconds) { }

    /** A planned encounter: its species and, for a creature, where it may go. */
    public record Encounter(UrbanSpecies species, Habitat habitat) { }

    /** A planned building: its family and the litres its taps held. */
    public record Building(BuildingPlan.Family family, int litres) { }

    /** A planned storey that can be claimed: its slab and its building's parcel. */
    public record Storey(int slabY, ParcelPlan.Rect lot) { }

    private final UrbanWorldState state;
    private final BoundedPlanCache<Long, Container> containers = new BoundedPlanCache<>(UrbanContainers.MAX_ENTRIES);
    private final BoundedPlanCache<Long, Encounter> encounters = new BoundedPlanCache<>(MAX_ENCOUNTERS);
    private final BoundedPlanCache<Long, SurvivorSites.Site> sites = new BoundedPlanCache<>(MAX_SITES);
    private final BoundedPlanCache<Long, Building> buildings = new BoundedPlanCache<>(MAX_BUILDINGS);
    private final BoundedPlanCache<Long, Storey> storeys = new BoundedPlanCache<>(UrbanRefuges.MAX_CLAIMS);
    private final BoundedPlanCache<Vec3i, Long> wirings = new BoundedPlanCache<>(UrbanUtilities.MAX_DEVICES);
    private final BoundedPlanCache<Long, Long> modules = new BoundedPlanCache<>(UrbanMissions.MAX_RECORDS);
    /** The one whole plan kept: the respawn anchor may be any free cell of the refuge's ground floor. */
    private BuildingPlan starterRefuge;
    /** The parcel of the starter block's one threat, or {@link #UNASKED}; -1 is an answer. */
    private int starterThreat = UNASKED;
    private static final int UNASKED = Integer.MIN_VALUE;

    PlanFacts(UrbanWorldState state) {
        this.state = state;
    }

    /**
     * What the plans say about the container of an id, or null when the cell plans no container of that
     * id. The cell only says where to look: whoever asks compares it with the answer's.
     */
    public Container container(World world, long id, Vec3i position) {
        return containers.find(id, ignored -> {
            UrbanContainers.Planned plan = UrbanContainers.planned(world, position);
            return plan == null || plan.fixture().id() != id ? null : of(world, plan);
        });
    }

    /** The fact of a container just planned, kept from now on. */
    Container container(World world, UrbanContainers.Planned plan) {
        return containers.get(plan.fixture().id(), ignored -> of(world, plan));
    }

    private static Container of(World world, UrbanContainers.Planned plan) {
        BuildingPlan.Fixture f = plan.fixture();
        return new Container(f.id(), f.position(), f.block(), plan.building().id(),
                UrbanContainers.survivorOwned(world, plan), LootTables.searchSeconds(plan.table()));
    }

    /**
     * What the plans say about an encounter id.
     *
     * @throws IllegalArgumentException when it names no planned encounter
     */
    public Encounter encounter(World world, long id) {
        return encounters.get(id, ignored -> {
            EncounterAnchors.Anchor anchor = EncounterAnchors.resolve(world, id);
            return new Encounter(anchor.species(), anchor.habitat());
        });
    }

    /** The planned site a building id names, or null ({@link SurvivorSites#resolve}). */
    public SurvivorSites.Site site(long id) {
        return sites.find(id, ignored -> SurvivorSites.resolve(state, id));
    }

    /** What the plans say about a building id, or null when it names no planned building. */
    public Building building(long id) {
        return buildings.find(id, ignored -> {
            BuildingPlan plan = state.buildingById(id);
            return plan == null ? null : new Building(plan.family(), UrbanUtilities.capacity(plan));
        });
    }

    /** The storey a floor id names, or null for a roof, a station's floor or no planned one. */
    public Storey storey(long floor) {
        return storeys.find(floor, ignored -> {
            BuildingPlan plan = state.buildingById(UrbanIds.parent(floor));
            if (plan == null || plan.family() == BuildingPlan.Family.TRANSIT) { return null; }
            for (BuildingPlan.Floor f : plan.floors()) {
                if (f.id() == floor && f.index() < plan.storeys()) {
                    return new Storey(f.slabY(), SurvivorSites.rect(plan.parcel()));
                }
            }
            return null;
        });
    }

    /** The building a cell is wired into, or {@link UrbanIds#NONE} ({@link UrbanUtilities#buildingOf}). */
    public long wiring(World world, Vec3i cell) {
        Long building = wirings.find(cell, ignored -> named(UrbanUtilities.buildingOf(world, cell)));
        return building == null ? UrbanIds.NONE : building;
    }

    /** The container a stronghold keeps its transmitter in, or {@link UrbanIds#NONE} ({@link CommsComponents}). */
    public long module(long stronghold) {
        Long container = modules.find(stronghold, ignored -> named(CommsComponents.strongholdModule(state, stronghold)));
        return container == null ? UrbanIds.NONE : container;
    }

    private static Long named(long id) {
        return id == UrbanIds.NONE ? null : id;
    }

    /** The starter refuge's plan. */
    public BuildingPlan starterRefuge() {
        if (starterRefuge == null) { starterRefuge = UrbanStarterSite.of(state).refuge(); }
        return starterRefuge;
    }

    /** The parcel of the starter apartment that keeps a threat, chosen once ({@link EncounterAnchors}). */
    int starterThreat(World world) {
        if (starterThreat == UNASKED) { starterThreat = EncounterAnchors.starterThreat(world); }
        return starterThreat;
    }

    /** Facts kept now, for the runtime bounds snapshot; never above {@value #MAX_FACTS}. */
    public int size() {
        return all().stream().mapToInt(BoundedPlanCache::size).sum();
    }

    /** Forgets every fact. For tests: each is planned again, identically, when it is next asked for. */
    public void forget() {
        for (BoundedPlanCache<?, ?> cache : all()) { cache.clear(); }
        starterRefuge = null;
        starterThreat = UNASKED;
    }

    private List<BoundedPlanCache<?, ?>> all() {
        return List.of(containers, encounters, sites, buildings, storeys, wirings, modules);
    }

    /** Takes over the facts of another state of the same seed, which is left with none. */
    void takeAll(PlanFacts from) {
        containers.takeAll(from.containers);
        encounters.takeAll(from.encounters);
        sites.takeAll(from.sites);
        buildings.takeAll(from.buildings);
        storeys.takeAll(from.storeys);
        wirings.takeAll(from.wirings);
        modules.takeAll(from.modules);
        starterRefuge = from.starterRefuge;
        starterThreat = from.starterThreat;
        from.starterRefuge = null;
        from.starterThreat = UNASKED;
    }
}
