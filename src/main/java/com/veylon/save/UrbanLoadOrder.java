package com.veylon.save;

import com.veylon.Game;
import com.veylon.util.Vec3i;
import com.veylon.world.Chunk;
import com.veylon.world.urban.PlanFacts;
import com.veylon.world.urban.StreetNetwork;
import com.veylon.world.urban.UrbanIds;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The order in which a load plans a city (0.9.2 milestone 06): region by region, everything the save
 * names there at once.
 *
 * <p>A save holds its block edits in hash order and its places section by section, each sorted by id.
 * Read as they come, they walk the same regions again and again, and past the few regions the plan
 * caches hold, each walk plans every region anew. So before the first edit is applied, the load looks
 * ahead at what the save's sections name, and {@link #prepare} goes through the regions once: it
 * generates the chunks the edits and the searched containers need and asks
 * {@link com.veylon.world.urban.PlanFacts} about every container, encounter, site, tapped building,
 * device and mission. The readers then find their answers kept.
 *
 * <p>This only moves work. It judges no record: one that names no planned place is passed over and
 * left to the section's own reader, which checks every record as before, and without the look ahead
 * the same load plans the same things later. A section of another version, with more rows than its
 * reader takes or with bytes that do not end with its last row is passed over whole, so a file that
 * is refused in the end has had no more places planned for it than the ledgers can hold. It applies
 * no edit and restores no record; edits, like every record, are applied in the file's order. More
 * chunks stand by then than used to, so a restored cell may wake water across a chunk border that
 * slept before. City water lies above {@link com.veylon.world.World#SEA_LEVEL}, where it only falls,
 * within its own column.
 */
final class UrbanLoadOrder {
    /** What a section names, read from its payload; whatever its reader would refuse may be thrown. */
    @FunctionalInterface
    interface Names {
        void read(DataInputStream in, UrbanLoadOrder order) throws IOException;
    }

    private record Place(int rx, int rz, Runnable ask) { }

    private final Game game;
    private final PlanFacts facts;
    private final List<Place> places = new ArrayList<>();

    private UrbanLoadOrder(Game game) {
        this.game = game;
        this.facts = game.world.urban.facts;
    }

    /**
     * Plans the city a save names and generates the chunks its edits and containers need.
     *
     * @param edits   the block edits, {x, y, z, block} each, none applied yet
     * @param payload the whole save, in which the sections are looked up
     * @param again   whether the world took over the plans of a proof that went through the same regions;
     *                the caches hold the last of them, so this pass starts from there
     */
    static void prepare(Game game, List<int[]> edits, byte[] payload, boolean again) {
        UrbanLoadOrder order = new UrbanLoadOrder(game);
        for (int[] e : edits) {
            order.at(e[0], e[2], () -> order.chunk(e[0], e[2]));
        }
        Map<String, byte[]> sections = V3ExtensionSections.lookAhead(payload);
        order.names(sections.get(UrbanContainersSection.ID), UrbanContainersSection::names);
        order.names(sections.get(UrbanPopulationSection.ID), UrbanPopulationSection::names);
        order.names(sections.get(UrbanSitesSection.ID), UrbanSitesSection::names);
        order.names(sections.get(UrbanUtilitiesSection.ID), UrbanUtilitiesSection::names);
        order.names(sections.get(UrbanMissionsSection.ID), UrbanMissionsSection::names);
        Comparator<Place> byRegion = Comparator.comparingInt(Place::rx).thenComparingInt(Place::rz);
        // Stable: inside a region the edits' chunks come first, then the sections as named above.
        order.places.sort(again ? byRegion.reversed() : byRegion);
        for (Place p : order.places) { p.ask.run(); }
    }

    private void names(byte[] payload, Names section) {
        if (payload == null) { return; }
        int before = places.size();
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            section.read(in, this);
            if (in.available() != 0) { throw new IOException("trailing bytes"); }
        } catch (IOException damaged) {
            // The section's own reader refuses it and says why; nothing it named is planned for that.
            places.subList(before, places.size()).clear();
        }
    }

    private void chunk(int x, int z) {
        game.world.getOrCreateChunk(Math.floorDiv(x, Chunk.SX), Math.floorDiv(z, Chunk.SZ));
    }

    private void at(int x, int z, Runnable ask) {
        places.add(new Place(StreetNetwork.regionOf(x), StreetNetwork.regionOf(z), ask));
    }

    private void at(long id, Runnable ask) {
        if (UrbanIds.isValid(id)) { places.add(new Place(UrbanIds.regionX(id), UrbanIds.regionZ(id), ask)); }
    }

    // ---- what the sections name ----------------------------------------------------------------

    /** A generated container and, while it stands, the chunk that holds it. */
    void container(long id, Vec3i cell, boolean live) {
        at(cell.x(), cell.z(), () -> {
            PlanFacts.Container plan = facts.container(game.world, id, cell);
            if (plan != null && live && plan.position().equals(cell)) { chunk(cell.x(), cell.z()); }
        });
    }

    void encounter(long id) {
        at(id, () -> {
            try {
                facts.encounter(game.world, id);
            } catch (IllegalArgumentException unplanned) {
                // urban.population refuses it.
            }
        });
    }

    void site(long id) {
        at(id, () -> facts.site(id));
    }

    void building(long id) {
        at(id, () -> facts.building(id));
    }

    void device(Vec3i cell) {
        at(cell.x(), cell.z(), () -> facts.wiring(game.world, cell));
    }

    void module(long stronghold) {
        at(stronghold, () -> facts.module(stronghold));
    }
}
