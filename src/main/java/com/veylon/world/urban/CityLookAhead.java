package com.veylon.world.urban;

import com.veylon.world.LookAhead;
import com.veylon.world.TravelWindow;
import com.veylon.world.World;

import java.util.Arrays;

/**
 * What the city's streets ahead will need planned (0.9.2 milestone 06): the {@link LookAhead} source
 * that names the plans {@link UrbanWorldState#stamp} asks for as a chunk generates, and those the
 * slow tick asks for round the player.
 *
 * <p>A region's plans build on one another, so they are offered as they become nameable: its
 * district plan, then its route catalogue, then everything else. Work on the same row of chunks goes
 * in the order of {@link Unit}: the buildings, a region's survivor sites once the buildings that can
 * belong to them are there, and so on. A camp takes the first of its candidates that will do, nearly
 * always the first of all, so only that one is offered; the site plan tries any others itself.
 *
 * <p>It asks {@link UrbanWorldState#holds} what is cached, which nothing else may, and builds plans only
 * through the accessors everybody uses.
 */
public final class CityLookAhead implements LookAhead.Source {
    /** The kinds of plan, in the order one row of chunks wants them. */
    enum Unit { DISTRICT, ROUTES, BUILDING, SITES, SEGMENT, VEHICLES, ECOLOGY, BUDGET }

    private static final Unit[] UNITS = Unit.values();
    /** The regions beside the player's, whose parcels the encounter scan counts: last of all. */
    private static final int NEIGHBOUR = TravelWindow.LEAD_CHUNKS + 1;

    private final World world;
    private final UrbanWorldState city;
    private final LookAhead.Kind[] kinds = new LookAhead.Kind[UNITS.length];
    /** How soon each building of the region being looked at is needed; {@link TravelWindow#OUT} for not yet. */
    private final int[] needed = new int[UrbanIds.MAX_PARCEL + 1];

    public CityLookAhead(World world) {
        this.world = world;
        this.city = world.urban;
        for (Unit unit : UNITS) { kinds[unit.ordinal()] = new CityKind(unit); }
    }

    /** One kind of plan. Its key is the plan's own cache key: a district, building or segment id. */
    private final class CityKind implements LookAhead.Kind {
        private final Unit unit;

        CityKind(Unit unit) {
            this.unit = unit;
        }

        @Override public boolean ready(long key) {
            return city.holds(unit, key);
        }

        /** An expression over every unit, so that a new one without its plan does not compile. */
        @Override public boolean plan(long key) {
            // A segment's key is no id, so it holds no region to read.
            int rx = unit == Unit.SEGMENT ? 0 : UrbanIds.regionX(key), rz = unit == Unit.SEGMENT ? 0 : UrbanIds.regionZ(key);
            return switch (unit) {
                case DISTRICT -> {
                    city.regionPlan(rx, rz);
                    yield true;
                }
                case ROUTES -> {
                    city.routes(rx, rz);
                    city.sites(rx, rz); // which names the sites' buildings and plans none
                    yield true;
                }
                case BUILDING -> {
                    city.buildingById(key);
                    yield false;
                }
                case SITES -> {
                    city.sites(rx, rz).sites();
                    yield false;
                }
                case SEGMENT -> {
                    city.segment(TransitNetwork.northSouth(key), TransitNetwork.line(key), TransitNetwork.index(key));
                    yield false;
                }
                case VEHICLES -> {
                    city.vehicles(rx, rz);
                    yield false;
                }
                case ECOLOGY -> {
                    city.ecology(rx, rz);
                    yield false;
                }
                case BUDGET -> {
                    EncounterAnchors.threatBudget(world, city.regionPlan(rx, rz));
                    yield false;
                }
            };
        }

        @Override public String toString() {
            return unit.name();
        }
    }

    private void offer(LookAhead queue, Unit unit, long key, int steps) {
        queue.offer(kinds[unit.ordinal()], key, steps, unit.ordinal());
    }

    @Override public void wish(TravelWindow window, LookAhead queue) {
        int rx0 = StreetNetwork.regionOf(window.minX()), rx1 = StreetNetwork.regionOf(window.maxX());
        int rz0 = StreetNetwork.regionOf(window.minZ()), rz1 = StreetNetwork.regionOf(window.maxZ());
        for (int rz = rz0; rz <= rz1; rz++) {
            for (int rx = rx0; rx <= rx1; rx++) {
                if (CityPlanner.isPlannable(rx, rz)) { region(window, queue, rx, rz); }
            }
        }
        // The avenues between them, both sides of each, the outermost edges included.
        for (int rz = rz0; rz <= rz1 + 1; rz++) {
            for (int rx = rx0; rx <= rx1 + 1; rx++) {
                segment(window, queue, true, rx, rz);
                segment(window, queue, false, rz, rx);
            }
        }
        int rx = StreetNetwork.regionOf(window.centreX()), rz = StreetNetwork.regionOf(window.centreZ());
        for (int i = 0; i < 9; i++) {
            int nx = rx + i % 3 - 1, nz = rz + i / 3 - 1;
            if (CityPlanner.isPlannable(nx, nz)) { offer(queue, Unit.DISTRICT, UrbanIds.district(nx, nz), NEIGHBOUR); }
        }
    }

    private void region(TravelWindow window, LookAhead queue, int rx, int rz) {
        int x0 = StreetNetwork.regionOrigin(rx), z0 = StreetNetwork.regionOrigin(rz), last = StreetNetwork.REGION_SIZE - 1;
        int first = window.steps(x0, z0, x0 + last, z0 + last);
        if (first == TravelWindow.OUT) { return; }
        long id = UrbanIds.district(rx, rz);
        if (!city.holds(Unit.DISTRICT, id)) {
            offer(queue, Unit.DISTRICT, id, first);
            return;
        }
        if (!city.holds(Unit.ROUTES, id)) {
            offer(queue, Unit.ROUTES, id, first);
            return;
        }
        DistrictPlan district = city.regionPlan(rx, rz);
        RouteCatalogue routes = city.routes(rx, rz);
        Arrays.fill(needed, TravelWindow.OUT);
        for (ParcelPlan p : district.parcels()) { need(p.index(), window.steps(p.x0(), p.z0(), p.x1(), p.z1())); }
        // A route's outside part is stamped only where the buildings at both its ends declare it.
        for (RouteCatalogue.Corridor c : routes.corridors()) {
            int steps = window.steps(c.x0(), c.z0() - 1, c.x1(), c.z1() + 1);
            need(c.west().parcel(), steps);
            need(c.east().parcel(), steps);
        }
        for (RouteCatalogue.FireEscape f : routes.fireEscapes()) {
            int x = f.ladderTop().x(), z = f.ladderTop().z();
            need(f.parcel(), window.steps(x - 1, z - 1, x + 1, z + 1));
        }
        for (RouteCatalogue.Connector c : routes.connectors()) {
            if (!c.bridge()) { continue; }
            int steps = window.steps(c.x0(), c.z0() - 1, c.x1(), c.z1() + 1);
            need(c.a().parcel(), steps);
            need(c.b().parcel(), steps);
        }
        // The first chunk of a region asks for its sites, wherever in it their buildings stand.
        need(city.sites(rx, rz).likelyCamp(), first);
        need(routes.hiddenCellar(), first);
        compound(routes.claims().stronghold(), first);
        compound(routes.claims().raiders(), first);
        for (ParcelPlan p : district.parcels()) {
            if (needed[p.index()] != TravelWindow.OUT) {
                offer(queue, Unit.BUILDING, UrbanIds.building(p.id(), 0), needed[p.index()]);
            }
        }
        offer(queue, Unit.SITES, id, first);
        offer(queue, Unit.VEHICLES, id, first);
        offer(queue, Unit.ECOLOGY, id, first);
        // The budget leaves the region's own station its share, wherever that stands.
        TransitNetwork.Frame own = EncounterAnchors.ownedFrame(rx, rz);
        offer(queue, Unit.SEGMENT, TransitNetwork.key(own.northSouth(), own.line(), own.index()), first);
        offer(queue, Unit.BUDGET, id, first);
    }

    private void compound(CompoundClaims.Claim claim, int steps) {
        if (claim == null) { return; }
        for (int parcel : claim.members()) { need(parcel, steps); }
        need(claim.backWay(), steps);
    }

    /** Notes when a building is needed; -1 is no parcel. */
    private void need(int parcel, int steps) {
        if (parcel < 0 || steps == TravelWindow.OUT) { return; }
        if (needed[parcel] == TravelWindow.OUT || steps < needed[parcel]) { needed[parcel] = steps; }
    }

    private void segment(TravelWindow window, LookAhead queue, boolean northSouth, int line, int index) {
        if (!TransitNetwork.candidate(line)) { return; }
        int edge = StreetNetwork.regionOrigin(line), along = StreetNetwork.regionOrigin(index);
        int low = edge - TransitNetwork.BAND, high = edge + TransitNetwork.BAND - 1, end = along + StreetNetwork.REGION_SIZE - 1;
        int steps = northSouth ? window.steps(low, along, high, end) : window.steps(along, low, end, high);
        if (steps == TravelWindow.OUT) { return; }
        int[] owner = TransitNetwork.region(northSouth, line, index, TransitNetwork.ownerPositive(northSouth, index));
        if (!CityPlanner.isPlannable(owner[0], owner[1])) { return; }
        long id = UrbanIds.district(owner[0], owner[1]);
        // The segment is planned on its owner's sidewalk.
        if (city.holds(Unit.DISTRICT, id)) {
            offer(queue, Unit.SEGMENT, TransitNetwork.key(northSouth, line, index), steps);
        } else {
            offer(queue, Unit.DISTRICT, id, steps);
        }
    }
}
