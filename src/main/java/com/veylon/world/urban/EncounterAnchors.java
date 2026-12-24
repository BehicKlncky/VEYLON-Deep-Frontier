package com.veylon.world.urban;

import com.veylon.util.Vec3i;
import com.veylon.world.World;
import com.veylon.world.urban.BuildingPlan.Family;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The city's encounter plan: which buildings, stations and open ground hold a body, and which
 * species it is.
 *
 * <p>Every planning region has its district's threat budget
 * ({@link DistrictRules.Profile#threatMin} to {@link DistrictRules.Profile#threatMax} anchors,
 * DESIGN §4.3), two anchors per building. The station a region owns and the quarantine's growth
 * sites take their share first; the rest goes to unheld buildings outside the starter superblock:
 * clinics and security posts first, then the others by a stable hash. Each keeps the approach of its
 * street door and one ground-floor room: a walk-up its first living room or kitchen, a clinic or
 * security post its lobby (the encounter cost of secured medicine and ammunition), any other
 * specialist building its main back room.
 *
 * <p>In the starter superblock one apartment keeps a walk-up's two slots, and each apartment there
 * takes one building off the spawn region's budget. Wildlife is never part of a budget.
 */
public final class EncounterAnchors {
    /**
     * One planned body: its stable encounter id, the building (or ecology site) it belongs to, the
     * cell it appears at, whether that cell is indoors, its species and, for a creature, where it
     * may go; a Veilbound or a Breacher has no habitat.
     */
    public record Anchor(long id, long building, Vec3i cell, boolean indoor, UrbanSpecies species, Habitat habitat) {
        public Anchor(long id, long building, Vec3i cell, boolean indoor) {
            this(id, building, cell, indoor, UrbanSpecies.VEILBOUND, null);
        }

        Anchor as(UrbanSpecies other) {
            return new Anchor(id, building, cell, indoor, other, habitat);
        }
    }
    private EncounterAnchors() { }

    public static List<Anchor> forParcel(World world, ParcelPlan parcel) {
        if (!UrbanStarterSite.isNeighbour(parcel)) {
            return budgeted(world, parcel);
        }
        // Only an apartment can be the one: the block's shop and its refuge need no search.
        if (parcel.use() != ParcelPlan.Use.RESIDENTIAL || parcel.index() != world.urban.facts.starterThreat(world)) {
            return List.of();
        }
        return walkUp(world.urban.buildingAt(parcel.x0(), parcel.z0()));
    }

    /**
     * The one starter apartment that keeps a walk-up's two slots (milestone 23): the one whose street
     * door lies farthest from the refuge's courtyard door (ties by parcel index), so the first session
     * meets the one or two bodies DESIGN §4.4 asks for. Pure in the plans, and read from every apartment
     * of the block, so {@link PlanFacts} asks once.
     */
    static int starterThreat(World world) {
        UrbanStarterSite site = UrbanStarterSite.of(world.urban);
        Vec3i door = site.refuge().approaches().getLast();
        int best = -1;
        long bestDistance = -1;
        for (ParcelPlan parcel : world.urban.regionPlan(0, 0).parcels()) {
            if (!UrbanStarterSite.isNeighbour(parcel) || parcel.use() != ParcelPlan.Use.RESIDENTIAL) { continue; }
            BuildingPlan plan = world.urban.buildingAt(parcel.x0(), parcel.z0());
            Vec3i street = plan.approaches().getFirst();
            long dx = street.x() - door.x(), dz = street.z() - door.z(), distance = dx * dx + dz * dz;
            if (distance > bestDistance) {
                best = parcel.index();
                bestDistance = distance;
            }
        }
        return best;
    }

    /** A walk-up's two slots: the street approach and the first ground-floor living room or kitchen. */
    private static List<Anchor> walkUp(BuildingPlan plan) {
        for (var floor : plan.floors()) {
            if (floor.index() != 0) { continue; }
            for (var room : floor.rooms()) {
                if (!room.functions().contains(BuildingPlan.Function.LIVING)
                        && !room.functions().contains(BuildingPlan.Function.KITCHEN)) { continue; }
                return List.of(new Anchor(UrbanIds.encounter(room.id(), 0), plan.id(),
                                plan.approaches().getFirst(), false),
                        new Anchor(UrbanIds.encounter(room.id(), 1), plan.id(), room.anchor(), true));
            }
        }
        return List.of();
    }

    private static boolean guarded(Family family) {
        return family == Family.CLINIC || family == Family.SECURITY;
    }

    private static List<Anchor> specialist(BuildingPlan plan) {
        int roomIndex = guarded(plan.family()) ? 0 : 6;
        for (var floor : plan.floors()) {
            if (floor.index() != 0) { continue; }
            for (var room : floor.rooms()) {
                if (UrbanIds.roomIndex(room.id()) != roomIndex) { continue; }
                return List.of(new Anchor(UrbanIds.encounter(room.id(), 0), plan.id(), plan.approaches().getFirst(), false),
                        new Anchor(UrbanIds.encounter(room.id(), 1), plan.id(), room.anchor(), true));
            }
        }
        return List.of();
    }

    /** A building inside its region's budget keeps its two slots, any other none. */
    private static List<Anchor> budgeted(World world, ParcelPlan parcel) {
        DistrictPlan district = world.urban.regionPlan(UrbanIds.regionX(parcel.id()), UrbanIds.regionZ(parcel.id()));
        List<Integer> chosen = threatBudget(world, district);
        if (!chosen.contains(parcel.index())) { return List.of(); }
        BuildingPlan plan = world.urban.buildingAt(parcel.x0(), parcel.z0());
        if (plan.variant() == BuildingPlan.Variant.OCCUPIED) { return List.of(); }
        List<Anchor> anchors = plan.family().walkUp() ? walkUp(plan) : specialist(plan);
        if (breacher(world.seed, district, plan)) {
            List<Anchor> out = new ArrayList<>();
            for (Anchor a : anchors) {
                out.add(a.indoor() ? a : a.as(UrbanSpecies.BREACHER));
            }
            return out;
        }
        return anchors;
    }

    /**
     * The parcels a region's budget keeps. Every parcel of a region asks for the same budget, and the
     * director asks a parcel at a time: the choice is planned once and cached beside the region's plan
     * (milestone 24).
     */
    static List<Integer> threatBudget(World world, DistrictPlan district) {
        return world.urban.threatBudget(district.rx, district.rz, () -> chosen(world, district));
    }

    /** The parcel indices a region's budget keeps for its buildings, after its station and growth sites. Pure. */
    private static List<Integer> chosen(World world, DistrictPlan district) {
        List<Integer> chosen = budget(world.seed, district, world.urban.routes(district.rx, district.rz));
        if (!forStation(world, district.rx, district.rz).isEmpty() && !chosen.isEmpty()) {
            // The station spends one building's share of the district budget first.
            chosen = chosen.subList(0, chosen.size() - 1);
        }
        if (district.district == UrbanDistrict.QUARANTINE && !chosen.isEmpty()) {
            // The quarantine's Veilmaws are part of its threat budget, one building's
            // share (two anchors) for every two growth sites, rounded up, keeping one building.
            int sites = world.urban.ecology(district.rx, district.rz).growthSites().size();
            chosen = chosen.subList(0, chosen.size() - Math.min(chosen.size() - 1, (sites + 1) / 2));
        }
        return chosen;
    }

    /**
     * The parcel indices a region's budget occupies: half its district's anchor
     * budget in buildings, less the spawn region's starter slots, chosen among unheld buildings
     * outside the starter superblock, clinics and security posts first. Families and variants are the
     * region's route catalogue's, which has worked them out for every parcel and where a compound's
     * claims decide the variant, so its held buildings are never candidates. Pure.
     */
    static List<Integer> budget(long seed, DistrictPlan district, RouteCatalogue routes) {
        DistrictRules.Profile rules = DistrictRules.of(district.district);
        int anchors = UrbanHash.range(rules.threatMin(), rules.threatMax(), seed, UrbanDomains.DISTRICTS,
                UrbanSalts.DISTRICT_THREATS, district.rx, district.rz, 0);
        int buildings = Math.max(1, anchors / 2);
        List<ParcelPlan> candidates = new ArrayList<>();
        for (ParcelPlan parcel : district.parcels()) {
            if (UrbanStarterSite.isNeighbour(parcel)) {
                if (parcel.use() == ParcelPlan.Use.RESIDENTIAL) { buildings--; }
                continue;
            }
            if (routes.expected(parcel.index()).variant() != BuildingPlan.Variant.OCCUPIED) {
                candidates.add(parcel);
            }
        }
        candidates.sort(Comparator.comparing((ParcelPlan p) -> !guarded(routes.expected(p.index()).family()))
                .thenComparing(p -> UrbanHash.mix(seed, UrbanDomains.DISTRICTS, UrbanSalts.DISTRICT_THREATS,
                        p.id(), 1, 0), Long::compareUnsigned));
        List<Integer> chosen = new ArrayList<>();
        for (int i = 0; i < candidates.size() && i < buildings; i++) {
            chosen.add(candidates.get(i).index());
        }
        return chosen;
    }

    /**
     * The two slots of the station a region owns (milestone 14), outside the spawn region: the
     * street at the top of its stair and its platform. They are part of the district's threat
     * budget, which spends one building's share on them first.
     */
    public static List<Anchor> forStation(World world, int rx, int rz) {
        if (rx == 0 && rz == 0) { return List.of(); }
        TransitStation station = ownedStation(world, rx, rz);
        if (station == null) { return List.of(); }
        BuildingPlan plan = station.plan();
        BuildingPlan.Room platform = plan.floors().getFirst().rooms().getFirst();
        return List.of(new Anchor(UrbanIds.encounter(platform.id(), 0), plan.id(), plan.approaches().getFirst(), false),
                new Anchor(UrbanIds.encounter(platform.id(), 1), plan.id(), platform.anchor(), true));
    }

    /**
     * One in three budgeted buildings of the industrial yards, the civic precinct and the
     * quarantine keeps a Breacher at its street door instead of a Veilbound (milestone 15); its
     * indoor slot stays a Veilbound. Never in the starter superblock, whose slots are planned apart.
     */
    static boolean breacher(long seed, DistrictPlan district, BuildingPlan plan) {
        return (district.district == UrbanDistrict.INDUSTRIAL || district.district == UrbanDistrict.CIVIC
                || district.district == UrbanDistrict.QUARANTINE)
                && UrbanHash.range(0, 2, seed, UrbanDomains.ECOLOGY, UrbanSalts.BREACHER, plan.id(), 0, 0) == 0;
    }

    /**
     * The living slots of one superblock (milestone 15): its growth site's Veilmaw,
     * its wildlife ({@link EcologySites}) and, for one courtyard block in three outside the
     * quarantine, a flock of Skitterwings over the roof of its tallest walk-up of three storeys or
     * more. Every slot belongs to the superblock's ecology site id. Empty beyond the planned city.
     */
    public static List<Anchor> forEcology(World world, int rx, int rz, int superblock) {
        return forEcology(world, rx, rz, superblock, (x, z) -> true);
    }

    /** Columns a caller can use a body at. */
    @FunctionalInterface
    public interface Columns {
        boolean include(int x, int z);
    }

    /**
     * As {@link #forEcology(World, int, int, int)}, but for a roof flock none of whose Skitterwings
     * appears in a wanted column: that one is left out before the building under it is planned. The
     * other slots are all there, wanted or not.
     */
    public static List<Anchor> forEcology(World world, int rx, int rz, int superblock, Columns wanted) {
        if (!CityPlanner.isPlannable(rx, rz)) { return List.of(); }
        DistrictPlan district = world.urban.regionPlan(rx, rz);
        long site = UrbanIds.building(UrbanIds.parcel(district.districtId,
                superblock * ParcelPlan.SLOTS_PER_SUPERBLOCK + EcologySites.ID_SLOT), 0);
        List<Anchor> out = new ArrayList<>();
        for (EcologySites.Slot s : world.urban.ecology(rx, rz).slots(superblock)) {
            out.add(new Anchor(s.encounterId(), site, s.cell(), false, s.species(), s.habitat()));
        }
        roofFlock(world, district, superblock, site, out, wanted);
        return out;
    }

    private static void roofFlock(World world, DistrictPlan district, int superblock, long site, List<Anchor> out,
                                  Columns wanted) {
        SuperblockPlan sb = district.superblock(superblock);
        if (sb.kind() != SuperblockPlan.Kind.COURTYARD_HOUSING || district.district == UrbanDistrict.QUARANTINE
                || district.rx == 0 && district.rz == 0 && superblock == CityPlanner.STARTER_BLOCK
                || UrbanHash.unit(world.seed, UrbanDomains.ECOLOGY, UrbanSalts.WILDLIFE_ROOF,
                district.rx, district.rz, superblock) >= 1.0 / 3) {
            return;
        }
        ParcelPlan tallest = null;
        for (ParcelPlan p : district.parcels()) {
            if (p.superblock() == superblock && p.use() == ParcelPlan.Use.RESIDENTIAL
                    && (tallest == null || p.maxStoreys() > tallest.maxStoreys())) {
                tallest = p;
            }
        }
        if (tallest == null) { return; }
        int cx = (tallest.x0() + tallest.x1()) / 2, cz = (tallest.z0() + tallest.z1()) / 2;
        boolean any = false;
        for (int i = 0; i < EcologySites.FLOCK; i++) { any |= wanted.include(cx - 1 + 2 * i, cz); }
        if (!any) { return; }
        BuildingPlan plan = world.urban.buildingAt(tallest.x0(), tallest.z0());
        if (plan == null || !plan.family().walkUp() || plan.storeys() < 3) { return; }
        int roof = plan.roofY();
        Habitat air = Habitat.area(tallest.x0(), tallest.z0(), tallest.x1(), tallest.z1(), roof + 2, roof + 10);
        for (int i = 0; i < EcologySites.FLOCK; i++) {
            out.add(new Anchor(EcologySites.encounterId(district, superblock, EcologySites.ROOM_ROOF, i), site,
                    new Vec3i(cx - 1 + 2 * i, roof + 5, cz), false, UrbanSpecies.SKITTERWING, air));
        }
    }

    /** The station of the one candidate segment a region owns, or null when that segment is absent. */
    public static TransitStation ownedStation(World world, int rx, int rz) {
        TransitNetwork.Frame f = ownedFrame(rx, rz);
        TransitNetwork.Segment s = world.urban.segment(f.northSouth(), f.line(), f.index());
        return s.present() ? s.station() : null;
    }

    /**
     * The ground both slots of a region's station lie on if it has one: the region's half of the
     * avenue along the one candidate segment it owns. Plans nothing.
     */
    public static ParcelPlan.Rect stationGround(int rx, int rz) {
        TransitNetwork.Frame f = ownedFrame(rx, rz);
        int m = TransitNetwork.BAND - 1, a = StreetNetwork.REGION_SIZE - 1;
        return new ParcelPlan.Rect(Math.min(f.x(0, 0), f.x(m, a)), Math.min(f.z(0, 0), f.z(m, a)),
                Math.max(f.x(0, 0), f.x(m, a)), Math.max(f.z(0, 0), f.z(m, a)));
    }

    /** The one candidate segment a region owns, on the region's side of its line. */
    static TransitNetwork.Frame ownedFrame(int rx, int rz) {
        int ns = TransitNetwork.candidate(rx) ? rx : rx + 1, ew = TransitNetwork.candidate(rz) ? rz : rz + 1;
        boolean positive = TransitNetwork.ownerPositive(true, rz);
        return java.util.Arrays.equals(TransitNetwork.region(true, ns, rz, positive), new int[]{rx, rz})
                ? new TransitNetwork.Frame(true, ns, rz, positive)
                : new TransitNetwork.Frame(false, ew, rx, TransitNetwork.ownerPositive(false, rx));
    }

    /** Resolves against the plan, never accepts a merely well-shaped arbitrary id. */
    public static Anchor resolve(World world, long id) {
        UrbanIds.requireKind(id, UrbanIds.Kind.ENCOUNTER);
        if (EcologySites.isEcologyId(id)) {
            int superblock = UrbanIds.parcelIndex(id) / ParcelPlan.SLOTS_PER_SUPERBLOCK;
            // Only a roof flock's own id needs the building under it.
            boolean roof = UrbanIds.roomIndex(id) == EcologySites.ROOM_ROOF;
            for (Anchor anchor : forEcology(world, UrbanIds.regionX(id), UrbanIds.regionZ(id), superblock, (x, z) -> roof)) {
                if (anchor.id == id) { return anchor; }
            }
            throw new IllegalArgumentException("encounter has no planned ecology anchor");
        }
        if (UrbanIds.floorIndex(id) == -2 && UrbanIds.parcelIndex(id) % ParcelPlan.SLOTS_PER_SUPERBLOCK == TransitStation.ID_SLOT) {
            for (Anchor anchor : forStation(world, UrbanIds.regionX(id), UrbanIds.regionZ(id))) {
                if (anchor.id == id) { return anchor; }
            }
            throw new IllegalArgumentException("encounter has no planned station anchor");
        }
        if (UrbanIds.floorIndex(id) != 0 || UrbanIds.slotIndex(id) > 1) {
            throw new IllegalArgumentException("invalid encounter floor or slot");
        }
        for (var parcel : world.urban.regionPlan(UrbanIds.regionX(id), UrbanIds.regionZ(id)).parcels()) {
            if (parcel.index() != UrbanIds.parcelIndex(id)) { continue; }
            for (Anchor anchor : forParcel(world, parcel)) {
                if (anchor.id == id) { return anchor; }
            }
        }
        throw new IllegalArgumentException("encounter has no planned anchor");
    }
}
