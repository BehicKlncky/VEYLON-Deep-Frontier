package com.veylon.world;

import java.util.Locale;

/**
 * The two worlds VEYLON makes: the abandoned city and the wilderness. Whoever makes a world names
 * the kind it wants, and {@link World#kind} says which one a world is.
 *
 * <p>A save's header keeps a kind as its {@link #storedId}, and this is the one place that maps the
 * two. The ids are the numbers of the generators that first made each world, so they are not
 * consecutive, and they never change or go to another world: a save would open into the wrong one.
 * Every other id is refused ({@link #ofStoredId}); 1, 2 and 4–19 named the generators retired in
 * 0.9.2. Nothing stores a constant's ordinal.
 *
 * <p>What a kind generates from a seed is part of the save contract, because a save keeps only what
 * changed and the world is made again under it. {@code WorldGeneratorFingerprintTest} pins both.
 */
public enum WorldKind {
    /**
     * The abandoned city of {@link com.veylon.world.urban.CityPlanner}: its streets, buildings,
     * routes and sites, under the rules of the survival economy. The ordinary new world since 0.9.0.
     */
    CITY(20),
    /**
     * The wilderness: forests, caves, settlements and the beacon, as every release from 0.3.0 to
     * 0.8.1 made it. NEW FRONTIER offers it beside the city as the legacy world.
     */
    WILDERNESS(3);

    /** The kind of every new world unless something names the other. */
    public static final WorldKind DEFAULT = CITY;

    /** The id a save's header keeps for this kind. */
    public final int storedId;

    WorldKind(int storedId) {
        this.storedId = storedId;
    }

    /** The kind in lower case, for QA output and logs: {@code city} or {@code wilderness}. */
    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The kind a save's header names, or null for an id that names none this build can make. */
    public static WorldKind ofStoredId(int id) {
        for (WorldKind kind : values()) {
            if (kind.storedId == id) {
                return kind;
            }
        }
        return null;
    }
}
