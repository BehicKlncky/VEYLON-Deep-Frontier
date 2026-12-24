package com.veylon.entity;

import com.veylon.settlement.NpcArchetype;

import java.util.Arrays;

/**
 * The health the player has lost, summed by {@link HarmSource} since the playtest journal last took
 * the sums, and the source that ended the player's life. It is kept whether or not a journal is
 * written, so both run the same code, and it is only ever read by the journal: nothing in the
 * simulation may ask for it, and no save holds it. Adding to it allocates nothing.
 */
public final class HarmTally {

    private final float[] bySource = new float[HarmSource.values().length];
    /** The part of {@link HarmSource#PEOPLE} whose attacker's role is known. */
    private final float[] byRole = new float[NpcArchetype.values().length];
    private HarmSource fatal = HarmSource.UNKNOWN;
    private NpcArchetype fatalRole;

    /**
     * Health about to be subtracted. Only health that was there counts, so a blow of 50 against 3
     * adds 3. The fatal source is the one that takes health from above zero to zero or below, not
     * the last one of the tick: others may still subtract from a body that is already dead.
     *
     * @param role   the attacker's role for {@link HarmSource#PEOPLE}; null when unknown, or for
     *               any other source
     * @param health the health before the subtraction
     * @param amount what will be subtracted
     */
    public void add(HarmSource source, NpcArchetype role, float health, float amount) {
        if (health <= 0 || !(amount > 0)) {
            return;
        }
        float lost = Math.min(amount, health);
        NpcArchetype attacker = source == HarmSource.PEOPLE ? role : null;
        bySource[source.ordinal()] += lost;
        if (attacker != null) {
            byRole[attacker.ordinal()] += lost;
        }
        if (health - amount <= 0) {
            fatal = source;
            fatalRole = attacker;
        }
    }

    /** Health lost to {@code source} since the last {@link #clear}. */
    public float of(HarmSource source) {
        return bySource[source.ordinal()];
    }

    /** The part of {@link HarmSource#PEOPLE} that people of {@code role} took. */
    public float of(NpcArchetype role) {
        return byRole[role.ordinal()];
    }

    /** What last took the player's last health; {@link HarmSource#UNKNOWN} before the first time. */
    public HarmSource fatal() {
        return fatal;
    }

    /** The role of the person who did, or null when it was nobody or nobody knows. */
    public NpcArchetype fatalRole() {
        return fatalRole;
    }

    /** Starts the sums again; the fatal source stays. */
    public void clear() {
        Arrays.fill(bySource, 0);
        Arrays.fill(byRole, 0);
    }
}
