package com.veylon.world;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what the generator actually produces, against recorded values.
 *
 * <h2>Why this is different from the determinism tests</h2>
 *
 * <p>{@code DeepCaveGenTest.sameSeedProducesIdenticalDeepChunks} builds two
 * worlds from one seed <em>with the same build</em> and compares them. That
 * catches order dependence and unseeded state, and it is worth having — but it
 * compares the code against itself. Reshape every world on the planet and it
 * stays green, because both sides move together.
 *
 * <p>Terrain is not an implementation detail here. It is the save format. Saves
 * store deltas and re-derive structure from the seed and the generator version
 * recorded in the save, so a change in generator output silently rewrites the
 * terrain under every existing save pinned to that version: the shelter
 * someone dug into a hillside opens onto a different hillside.
 *
 * <p>So these fingerprints are recorded constants. If a change moves one, that
 * is the test working. The response is a deliberate decision — either the
 * change was not meant to alter output and is wrong, or it was. Under the
 * owner's save policy (0.9.1 O1) only the generators new worlds use, the
 * wilderness's 3 and the city's 20, may then change: re-record their pins, and
 * {@code SaveEpochGuardTest}, which digests the same fingerprints through
 * {@link WorldFingerprints}, decides whether the save epoch must rise. No new
 * generator version is added to keep an old save's world: 0.9.2 retired every other
 * generator, 1, 2 and 4–19, with its pins.
 *
 * <p>Each pin names its generator explicitly rather than "the current one":
 * the generator new worlds use and the generators a save may name are
 * different questions, and a pin that followed the default would silently
 * re-point at a new generator when the default moves.
 *
 * <p>Generator {@code GEN_CAVE_IDENTITIES} (3) was recorded 2026-07-31 at
 * {@code 3414dbf}, before the v0.5.0 generator optimizations.
 */
class WorldGeneratorFingerprintTest {

    /**
     * Seeds chosen to cover contrasting ground: one arbitrary, one that places
     * chunks at negative coordinates (where floor-versus-truncate bugs live),
     * and one small seed. Each fingerprint below is over four chunks.
     */
    private static final long[] SEEDS = {20_260_731L, -4_242L, 7L};

    private static final long[] TERRAIN_FINGERPRINTS = {
            0xd9696cfbb47f6234L, 0x677f1e5e437f686eL, 0xee26b953c30e802dL};

    private static final long[] COLUMN_QUERY_FINGERPRINTS = {
            0xc7e914449117bdd9L, 0x82273c0c999fcdc6L, 0xde29e867023f323cL};

    /**
     * Generator 20, the city every new city world is built with: each kind of
     * {@link WorldFingerprints}, measured on {@code 2f78150} (0.9.1) by 0.9.2 milestone 01 and
     * pinned here before the pins of generators 4–19, which covered parts of this city, are retired
     * (0.9.2 D-13). Its column queries equal the wilderness's: the city reads the same noise.
     */
    private static final List<Pin> CITY_PINS = List.of(
            pin("terrain", WorldFingerprints::terrain,
                    0xb9036588174436d2L, 0x80223cc179da0afbL, 0x2aba8a39e5c77757L),
            pin("street plans", WorldFingerprints::streetPlans,
                    0xac689e14183008bcL, 0x7a13452a8e7ed9f9L, 0x2f837887b9bbb30cL),
            pin("building plans", WorldFingerprints::buildingPlans,
                    0xb80763b64ac57e1eL, 0x736ab4750d631341L, 0xfe117dbe676a8e66L),
            pin("furnished buildings", WorldFingerprints::furnishedBuildings,
                    0xe92dd73e70f86936L, 0x1bb603fbcef21c85L, 0xdf916de722bfbb8dL),
            pin("districts", WorldFingerprints::districts,
                    0xdb419af656c21f7fL, 0xe39ff9511602d687L, 0x9e70a89c1415ac4bL),
            pin("routes", WorldFingerprints::routes,
                    0x1ef3497d881038faL, 0xe3ff041873124fd6L, 0x81faa688c0675baeL),
            pin("ecology plans", WorldFingerprints::ecologyPlans,
                    0xd597caa1a7b79d04L, 0x1c85c2c0ef3d9a1eL, 0xf8e5c6fe62b7addeL),
            pin("encounter anchors", WorldFingerprints::ecologyAnchors,
                    0x941fd7236ab1ddf2L, 0xbd5abadd6a7d9f9cL, 0xa892bc58c9e374edL),
            pin("survivor sites", WorldFingerprints::survivorSites,
                    0xd3ea364591b8b1adL, 0xff4a13963b7e3d69L, 0x68b0910c940f93a8L),
            pin("compounds", WorldFingerprints::compounds,
                    0x8bd36bfeca2d66b8L, 0x215cd4c07258f90aL, 0x35f0cd95a186be60L),
            pin("compound chunks", WorldFingerprints::compoundChunks,
                    0xefccb539249bc24cL, 0x92dadb31446b4242L, 0xc444381a488ff68aL),
            pin("wrecks", WorldFingerprints::vehicles,
                    0x9d00f321b44c234eL, 0xe04266f32dd7abdbL, 0xb83f5b8e2f88b2ecL),
            pin("wreck chunks", WorldFingerprints::vehicleChunks,
                    0x239a0a97d395c20dL, 0x8e19509e968a91f3L, 0x61c8f5407890e29cL),
            pin("relay", WorldFingerprints::relay,
                    0xa69545d61a0ae1f7L, 0x900bb3142bc8a524L, 0x81ca4e455a8f8685L),
            pin("relay chunk", WorldFingerprints::relayChunk,
                    0x6c583644a421997fL, 0xf7d3584d05da8759L, 0xc9142dbd24c3d5c3L),
            pin("column queries", WorldFingerprints::columnQueries,
                    0xc7e914449117bdd9L, 0x82273c0c999fcdc6L, 0xde29e867023f323cL));

    @Test
    void theCityMatchesEveryRecordedFingerprint() {
        List<String> moved = new ArrayList<>();
        for (Pin pin : CITY_PINS) {
            for (int i = 0; i < SEEDS.length; i++) {
                long actual = pin.fingerprint().of(SEEDS[i], World.GEN_URBAN_ECONOMY);
                if (actual != pin.recorded()[i]) {
                    moved.add(String.format("%s, seed %d: recorded 0x%016xL, generated 0x%016xL",
                            pin.kind(), SEEDS[i], pin.recorded()[i], actual));
                }
            }
        }
        assertTrue(moved.isEmpty(), () -> """
                The city (generator 20) changed:
                  %s

                Generator 20 is what every new city world generates. A refactor, an optimization
                or the retirement of an older generator must leave it bit-identical (0.9.2 D-02):
                if the change was not meant to alter the city, it is a bug. A change meant to
                alter it re-records these pins, and SaveEpochGuardTest decides whether the save
                epoch must rise.""".formatted(String.join("\n  ", moved)));
    }

    /** One kind of fingerprint and its recorded value for each of {@link #SEEDS}. */
    private record Pin(String kind, Fingerprint fingerprint, long[] recorded) {
    }

    /** A function of {@link WorldFingerprints}: a fingerprint of what a generator makes from a seed. */
    @FunctionalInterface
    private interface Fingerprint {
        long of(long seed, int generatorVersion);
    }

    private static Pin pin(String kind, Fingerprint fingerprint, long... recorded) {
        return new Pin(kind, fingerprint, recorded);
    }

    @Test
    void generatedTerrainMatchesTheRecordedFingerprint() {
        assertTerrainPinned(World.GEN_CAVE_IDENTITIES, TERRAIN_FINGERPRINTS);
    }

    private static void assertTerrainPinned(int generatorVersion, long[] recorded) {
        List<String> moved = new ArrayList<>();
        for (int i = 0; i < SEEDS.length; i++) {
            long actual = WorldFingerprints.terrain(SEEDS[i], generatorVersion);
            if (actual != recorded[i]) {
                moved.add(String.format("seed %d: recorded 0x%016xL, generated 0x%016xL",
                        SEEDS[i], recorded[i], actual));
            }
        }
        assertTrue(moved.isEmpty(), () -> """
                Generator %d output changed for %d of %d seeds:
                  %s

                Terrain is part of the save contract: saves re-derive it from the
                seed plus the generator version they recorded, so this rewrites the
                world under every existing save pinned to generator %d.

                If the change was not meant to alter output, it is a bug -- a
                refactor or optimization must be bit-identical. Only the generators
                new worlds use (3 and 20) may change on purpose: re-record their pins
                and let SaveEpochGuardTest decide whether the save epoch must rise.""".formatted(
                generatorVersion, moved.size(), SEEDS.length, String.join("\n  ", moved),
                generatorVersion));
    }

    @Test
    void columnQueriesMatchTheRecordedFingerprint() {
        // heightAt, biomeAt and the cave-zone derivation are consulted far
        // outside chunk generation -- by settlement planning, spawn placement,
        // plant growth and temperature. They are fingerprinted separately so a
        // change there is attributed to the query rather than to the terrain.
        List<String> moved = new ArrayList<>();
        for (int i = 0; i < SEEDS.length; i++) {
            long actual = WorldFingerprints.columnQueries(SEEDS[i], World.GEN_CAVE_IDENTITIES);
            if (actual != COLUMN_QUERY_FINGERPRINTS[i]) {
                moved.add(String.format("seed %d: recorded 0x%016xL, generated 0x%016xL",
                        SEEDS[i], COLUMN_QUERY_FINGERPRINTS[i], actual));
            }
        }
        assertTrue(moved.isEmpty(),
                () -> "per-column terrain queries changed:\n  " + String.join("\n  ", moved));
    }

    @Test
    void theFingerprintWouldNoticeASingleChangedBlock() {
        // A fingerprint that ignored most of the chunk would pass forever.
        World world = new World(SEEDS[0], World.GEN_CAVE_IDENTITIES);
        Chunk chunk = world.getOrCreateChunk(0, 0);
        long before = WorldFingerprints.chunk(chunk);

        int y = chunk.height(4, 4);
        chunk.set(4, y, 4, chunk.get(4, y, 4) == BlockType.STONE
                ? BlockType.DIRT : BlockType.STONE);

        assertNotEquals(before, WorldFingerprints.chunk(chunk),
                "one changed block must move the fingerprint");
    }
}
