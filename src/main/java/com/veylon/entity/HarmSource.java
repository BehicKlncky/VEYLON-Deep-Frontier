package com.veylon.entity;

/**
 * What takes health from the player, one constant for every way the game does it. The id is what
 * the playtest journal writes, so it never changes; nothing saves a constant and nothing in the
 * simulation asks for one.
 */
public enum HarmSource {
    /** A landing after a fall. */
    FALL("fall"),
    /** The flames on the player's own body, whatever lit them. */
    FIRE("fire"),
    /** An explosion. */
    BLAST("blast"),
    ARROW("arrow"),
    BULLET("bullet"),
    /** A pane broken with a bare hand. */
    GLASS("glass"),
    VEILBOUND("veilbound"),
    BREACHER("breacher"),
    VEILMAW("veilmaw"),
    ASHWOLF("ashwolf"),
    THORNHORN("thornhorn"),
    GLOOMSTALKER("gloomstalker"),
    /** A blow from a person, of whatever side. */
    PEOPLE("people"),
    STARVATION("starvation"),
    DEHYDRATION("dehydration"),
    COLD("cold"),
    HEAT("heat"),
    /** The afflictions that drain health, by {@link Affliction}. */
    BLEEDING("bleeding"),
    INFECTION("infection"),
    BURN("burn"),
    FOOD_POISONING("food_poisoning"),
    SICKNESS("sickness"),
    SMOKE("smoke"),
    /** Harm nobody named: tests, QA staging and the smoke's check that a Creative body takes none. */
    UNKNOWN("unknown");

    public final String id;

    HarmSource(String id) {
        this.id = id;
    }
}
