package com.veylon;

import com.veylon.PlaytestFormat.Event;
import com.veylon.PlaytestFormat.Key;
import com.veylon.PlaytestFormat.Line;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** The words of the playtest journal's file (0.9.2 milestone 07). */
class PlaytestFormatTest {

    /** Journals testers have sent keep their meaning, so this list only grows. */
    @Test
    void everyEventKeepsItsNameAndItsKeys() {
        assertEquals(List.of("day", "time", "play"), PlaytestFormat.COMMON.stream().map(k -> k.id).toList());
        assertEquals("""
                start version format session utc from world seed mode marked slot area at relay beacon
                end session utc reason error unsaved
                morning area place health food water fatigue pack-food pack-water
                damage source by amount area
                death cause by area place at food water
                respawn area at
                container how kind block building owner result changed area at
                sleep bed quality refuge area
                wake reason minutes fatigue
                claim action building floor claims area at
                mission kind status reason
                relay stage parts
                beacon stage
                request kind status
                save trigger ok ms
                mode mode marked""",
                Arrays.stream(Event.values()).map(e -> e.id + " "
                        + e.keys.stream().map(k -> k.id).collect(Collectors.joining(" ")))
                        .collect(Collectors.joining("\n")));
    }

    @Test
    void aLineIsTheEventTheClockAndItsValues() {
        assertEquals("save day=2 time=05:07 play=509 trigger=wake ok=true ms=84",
                new Line(Event.SAVE, 2, 5, 7, 509).with(Key.TRIGGER, PlaytestFormat.SaveTrigger.WAKE)
                        .with(Key.OK, true).with(Key.MS, 84).toString());
        assertEquals("respawn day=1 time=23:59 play=0 at=-12,41,30",
                new Line(Event.RESPAWN, 1, 23, 59, 0).at(-12, 41, 30).toString());
        assertEquals("2026-12-24T10:15:30Z", PlaytestFormat.utc(Instant.parse("2026-12-24T10:15:30.987Z")));
        assertEquals("2026-12-24T10:15:00Z", PlaytestFormat.utc(Instant.parse("2026-12-24T10:15:00Z")));
    }

    @Test
    void nothingButPlainWordsGetsIntoALine() {
        for (String odd : new String[]{"C:\\Users\\someone\\saves", "/Users/someone/Library", "..\\saves", "two words",
                "a\nstart", "a\tb", "a=b", "\"a\"", "", "büro", "x".repeat(201), null}) {
            assertEquals("mission day=1 time=08:00 play=0 kind=unfit",
                    new Line(Event.MISSION, 1, 8, 0, 0).with(Key.KIND, odd).toString(), odd);
        }
        for (String plain : new String[]{"0.9.2", "development", "0.9.2-rc1+build.5", "2026-12-24T10:15:30Z",
                "12,-41,30", "two_words"}) {
            assertTrue(PlaytestFormat.plain(plain), plain);
        }
    }

    @Test
    void aLineTakesItsOwnKeysInOrderAndOnce() {
        assertThrows(IllegalArgumentException.class, () -> new Line(Event.BEACON, 1, 8, 0, 0).with(Key.SLOT, 1));
        assertThrows(IllegalArgumentException.class, () -> new Line(Event.SAVE, 1, 8, 0, 0)
                .with(Key.OK, true).with(Key.TRIGGER, "wake"));
        assertThrows(IllegalArgumentException.class, () -> new Line(Event.SAVE, 1, 8, 0, 0)
                .with(Key.OK, true).with(Key.OK, true));
    }

    @Test
    void numbersAndWordsAreTheSameInEveryLanguage() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.of("tr", "TR"));
            assertEquals("sleep day=1 time=08:00 play=0 bed=true quality=0.85 refuge=tight",
                    new Line(Event.SLEEP, 1, 8, 0, 0).with(Key.BED, true).with(Key.QUALITY, 0.85f, 2)
                            .with(Key.REFUGE, PlaytestFormat.Refuge.TIGHT).toString());
            assertEquals("civic", PlaytestFormat.id(com.veylon.world.urban.UrbanDistrict.CIVIC));
            assertEquals("none", PlaytestFormat.id(null));
        } finally {
            Locale.setDefault(before);
        }
    }
}
