package com.veylon.entity;

import com.veylon.settlement.NpcArchetype;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The sums of health lost that the playtest journal reads (0.9.2 milestone 07). */
class HarmTallyTest {

    private final HarmTally tally = new HarmTally();

    @Test
    void healthLostAddsUpBySource() {
        tally.add(HarmSource.FALL, null, 100, 12.5f);
        tally.add(HarmSource.FALL, null, 87.5f, 2.5f);
        tally.add(HarmSource.COLD, null, 85, 1);
        assertEquals(15f, tally.of(HarmSource.FALL));
        assertEquals(1f, tally.of(HarmSource.COLD));
        assertEquals(0f, tally.of(HarmSource.HEAT));
        tally.clear();
        for (HarmSource source : HarmSource.values()) {
            assertEquals(0f, tally.of(source));
        }
    }

    @Test
    void peopleAreOneSourceAndTheirRolesAPartOfIt() {
        tally.add(HarmSource.PEOPLE, NpcArchetype.BRUTE, 100, 10);
        tally.add(HarmSource.PEOPLE, null, 90, 5);
        tally.add(HarmSource.ARROW, NpcArchetype.BRUTE, 85, 7);
        assertEquals(15f, tally.of(HarmSource.PEOPLE));
        assertEquals(10f, tally.of(NpcArchetype.BRUTE), "a role is kept for blows only");
        tally.clear();
        assertEquals(0f, tally.of(NpcArchetype.BRUTE));
    }

    @Test
    void onlyHealthThatWasThereCounts() {
        tally.add(HarmSource.BLAST, null, 3, 50);
        tally.add(HarmSource.BLEEDING, null, -47, 1);
        tally.add(HarmSource.SMOKE, null, 0, 1);
        assertEquals(3f, tally.of(HarmSource.BLAST));
        assertEquals(0f, tally.of(HarmSource.BLEEDING));
        assertEquals(0f, tally.of(HarmSource.SMOKE));
    }

    @Test
    void theFatalSourceIsTheOneThatCrossedZero() {
        assertEquals(HarmSource.UNKNOWN, tally.fatal());
        tally.add(HarmSource.STARVATION, null, 0.5f, 0.25f);
        assertEquals(HarmSource.UNKNOWN, tally.fatal(), "still alive");
        tally.add(HarmSource.COLD, null, 0.25f, 0.25f);
        tally.add(HarmSource.BLEEDING, null, 0, 1);
        assertEquals(HarmSource.COLD, tally.fatal(), "to zero exactly, whatever drains the dead afterwards");
        assertNull(tally.fatalRole());

        tally.clear();
        assertEquals(HarmSource.COLD, tally.fatal(), "taking the sums does not forget the death");
        tally.add(HarmSource.PEOPLE, NpcArchetype.SCAVENGER, 4, 6);
        assertEquals(HarmSource.PEOPLE, tally.fatal());
        assertEquals(NpcArchetype.SCAVENGER, tally.fatalRole());
        tally.add(HarmSource.FIRE, null, 55, 60);
        assertNull(tally.fatalRole(), "the next death has its own");
    }

    @Test
    void everyDrainingAfflictionIsASourceAndNoIdRepeats() {
        Set<String> ids = new HashSet<>();
        for (HarmSource source : HarmSource.values()) {
            assertTrue(source.id.matches("[a-z_]+") && ids.add(source.id), source.id);
        }
        for (Affliction affliction : Affliction.values()) {
            if (affliction != Affliction.SPRAIN) { // which hurts nothing
                assertDoesNotThrow(() -> HarmSource.valueOf(affliction.name()));
            }
        }
    }
}
