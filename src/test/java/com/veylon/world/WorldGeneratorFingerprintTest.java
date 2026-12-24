package com.veylon.world;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what the city and the wilderness generate, as the current version makes them, against
 * recorded values.
 *
 * <h2>Why this is different from the determinism tests</h2>
 *
 * <p>{@code DeepCaveGenTest.sameSeedProducesIdenticalDeepChunks} builds two
 * worlds from one seed <em>with the same build</em> and compares them. That
 * catches order dependence and unseeded state, and it is worth having — but it
 * compares the code against itself. Reshape every world on the planet and it
 * stays green, because both sides move together.
 *
 * <h2>When a pin moves</h2>
 *
 * <p>What generation makes is part of the save contract. A save stores what changed and makes the
 * rest again from its seed and its {@link WorldKind}, so a change in generation silently rewrites
 * the world under every existing save: the shelter someone dug into a hillside opens onto a
 * different hillside.
 *
 * <ul>
 *   <li>If the change was not meant to alter what is generated, it is a bug. A refactor or an
 *       optimization leaves every value here as it is.</li>
 *   <li>If it was, re-record the pins that moved. When a release has shipped the current save epoch,
 *       raise it too ({@link com.veylon.save.SaveHeader#EPOCH}): the new build must refuse the
 *       saves it would open into another world. {@code SaveEpochGuardTest} digests the same
 *       fingerprints and will demand it.</li>
 * </ul>
 *
 * <p>There is one city and one wilderness. No older generator is kept for older saves, so there is
 * never a second set of pins for either. Each pin names its world rather than the default one, so
 * it cannot follow the default to the other.
 */
class WorldGeneratorFingerprintTest {

    /**
     * Seeds chosen to cover contrasting ground: one arbitrary, one that places
     * chunks at negative coordinates (where floor-versus-truncate bugs live),
     * and one small seed.
     */
    private static final long[] SEEDS = {20_260_731L, -4_242L, 7L};

    /**
     * The city: each kind of {@link WorldFingerprints}, measured on {@code 2f78150} (0.9.1). Its
     * column queries equal the wilderness's: the city reads the same noise.
     */
    private static final List<Pin> CITY_PINS = List.of(
            pin("terrain", seed -> WorldFingerprints.terrain(seed, WorldKind.CITY),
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
            pin("column queries", seed -> WorldFingerprints.columnQueries(seed, WorldKind.CITY),
                    0xc7e914449117bdd9L, 0x82273c0c999fcdc6L, 0xde29e867023f323cL));

    /**
     * The wilderness: its blocks and POIs, recorded on {@code 3414dbf} (2026-07-31), and its
     * per-column queries. The queries (heightAt, biomeAt and the cave zones) are read far outside
     * chunk generation, by settlement planning, spawn placement, plant growth and temperature, so
     * their own pin attributes a change to them rather than to the terrain.
     */
    private static final List<Pin> WILDERNESS_PINS = List.of(
            pin("terrain", seed -> WorldFingerprints.terrain(seed, WorldKind.WILDERNESS),
                    0xd9696cfbb47f6234L, 0x677f1e5e437f686eL, 0xee26b953c30e802dL),
            pin("column queries", seed -> WorldFingerprints.columnQueries(seed, WorldKind.WILDERNESS),
                    0xc7e914449117bdd9L, 0x82273c0c999fcdc6L, 0xde29e867023f323cL));

    @Test
    void theCityMatchesEveryRecordedFingerprint() {
        assertPinned("city", CITY_PINS);
    }

    @Test
    void theWildernessMatchesEveryRecordedFingerprint() {
        assertPinned("wilderness", WILDERNESS_PINS);
    }

    private static void assertPinned(String world, List<Pin> pins) {
        List<String> moved = new ArrayList<>();
        for (Pin pin : pins) {
            for (int i = 0; i < SEEDS.length; i++) {
                long actual = pin.fingerprint().of(SEEDS[i]);
                if (actual != pin.recorded()[i]) {
                    moved.add(String.format("%s, seed %d: recorded 0x%016xL, generated 0x%016xL",
                            pin.kind(), SEEDS[i], pin.recorded()[i], actual));
                }
            }
        }
        assertTrue(moved.isEmpty(), () -> """
                What the %s generates has changed:
                  %s

                What generation makes is part of the save contract: a save stores what changed and
                makes the rest again from its seed, so this rewrites the world under every save.

                If the change was not meant to alter what is generated, it is a bug: a refactor or
                an optimization must be bit-identical.
                If it was, re-record these pins with the values above, and raise the save epoch
                (SaveHeader.EPOCH) when a release has shipped the current one. SaveEpochGuardTest
                digests the same fingerprints and will demand it.""".formatted(
                world, String.join("\n  ", moved)));
    }

    /** One kind of fingerprint and its recorded value for each of {@link #SEEDS}. */
    private record Pin(String kind, Fingerprint fingerprint, long[] recorded) {
    }

    /** A function of {@link WorldFingerprints}: a fingerprint of what one world makes from a seed. */
    @FunctionalInterface
    private interface Fingerprint {
        long of(long seed);
    }

    private static Pin pin(String kind, Fingerprint fingerprint, long... recorded) {
        return new Pin(kind, fingerprint, recorded);
    }

    @Test
    void theFingerprintWouldNoticeASingleChangedBlock() {
        // A fingerprint that ignored most of the chunk would pass forever.
        World world = new World(SEEDS[0], WorldKind.WILDERNESS);
        Chunk chunk = world.getOrCreateChunk(0, 0);
        long before = WorldFingerprints.chunk(chunk);

        int y = chunk.height(4, 4);
        chunk.set(4, y, 4, chunk.get(4, y, 4) == BlockType.STONE
                ? BlockType.DIRT : BlockType.STONE);

        assertNotEquals(before, WorldFingerprints.chunk(chunk),
                "one changed block must move the fingerprint");
    }
}
