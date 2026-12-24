package com.veylon.qa;

import com.veylon.PlaytestFormat;
import com.veylon.PlaytestSample;
import com.veylon.entity.GameMode;
import com.veylon.entity.HarmSource;
import com.veylon.util.Vec3i;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.LootTables;
import com.veylon.world.urban.ParcelPlan;
import com.veylon.world.urban.UrbanWorldState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The report on playtest journals (0.9.2 milestone 07): what it counts, what it leaves out and that
 * no damage to a file stops it. Lines are compared with their runs of spaces reduced to one.
 */
class PlaytestReportTest {

    private static final String A = "20261224T101530Z-1", B = "20261225T200000Z-1";

    @TempDir
    Path dir;

    /** Writes lines as the game does and returns the file. */
    private Path journal(String name, String... lines) throws IOException {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, PlaytestFormat.HEADER + "\n" + String.join("\n", lines) + "\n");
    }

    private static String start(String at, String session, String utc, String from, String rest) {
        return "start " + at + " version=0.9.2 format=1 session=" + session + " utc=" + utc + " from=" + from + " " + rest;
    }

    /** A city's start in the first slot; {@code relay} lists the stages already reached. */
    private static String city(String at, String session, String utc, String from, String relay) {
        return start(at, session, utc, from, "world=city seed=20260731 mode=survival marked=false slot=1"
                + " area=residential at=12,41,30 relay=" + relay);
    }

    private static String end(String at, String session, String utc, String reason) {
        return "end " + at + " session=" + session + " utc=" + utc + " reason=" + reason + " unsaved=0";
    }

    private static String morning(String at, int food, int water, int packFood) {
        return "morning " + at + " area=residential place=refuge health=90 food=" + food + " water=" + water
                + " fatigue=5 pack-food=" + packFood + " pack-water=1";
    }

    private static String search(String at, String kind, String area, String cell) {
        return "container " + at + " how=searched kind=" + kind + " block=crate building=apartment owner=abandoned"
                + " result=found area=" + area + " at=" + cell;
    }

    private static String report(Path... paths) throws IOException {
        String text = PlaytestReport.report(List.of(paths));
        assertTrue(text.matches("[\\n -~]*"), text);
        assertFalse(text.contains("NaN") || text.contains("Infinity"), text);
        text.lines().filter(l -> !l.contains(".txt")).forEach(l -> // only a path may be longer
                assertTrue(l.length() <= PlaytestReport.WIDTH, l));
        return text.replaceAll(" +", " ");
    }

    private static void assertSays(String report, String... lines) {
        List<String> all = report.lines().map(String::strip).toList();
        for (String line : lines) {
            assertTrue(all.contains(line), "missing: " + line + "\n" + report);
        }
    }

    /** From day 1, 08:00 to day 2, 20:00: a day and a half, with a death on day one. */
    private Path first(String name) throws IOException {
        return journal(name,
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                search("day=1 time=09:00 play=40", "kitchen", "residential", "9000001,45,1"),
                search("day=1 time=09:30 play=60", "kitchen", "commercial", "9000002,45,1"),
                "damage day=1 time=13:20 play=200 source=veilbound amount=60.0 area=residential",
                "damage day=1 time=13:20 play=200 source=people by=raider amount=40.0 area=residential",
                "death day=1 time=13:20 play=200 cause=people by=raider area=residential place=none at=15,41,34 food=60 water=51",
                "respawn day=1 time=13:20 play=200 area=residential at=12,41,30",
                "relay day=1 time=20:00 play=450 stage=rumoured",
                morning("day=2 time=06:00 play=800", 20, 50, 0),
                "damage day=2 time=20:00 play=1350 source=cold amount=30.0 area=industrial",
                end("day=2 time=20:00 play=1350", A, "2026-12-24T10:45:30Z", "title"));
    }

    @Test
    void twoTestersAreSummed() throws IOException {
        Path one = first("ann/journal.txt");
        Path two = journal("bob/journal.txt",
                city("day=1 time=08:00 play=0", "20261224T101531Z-1", "2026-12-24T10:15:31Z", "new", "none"),
                search("day=2 time=09:00 play=940", "fridge", "residential", "9000001,45,1"),
                morning("day=2 time=09:00 play=940", 60, 70, 4),
                "relay day=3 time=07:00 play=1500 stage=rumoured",
                end("day=3 time=08:00 play=1800", "20261224T101531Z-1", "2026-12-24T10:45:31Z", "quit"));
        String report = report(one, two);
        assertSays(report,
                "2 journals, 2 sessions, 2 worlds, 52m of play on 1 date (UTC), version 0.9.2",
                "1 1 city 20260731 1 new day 2 1.5 22m 1 1 -",
                "2 2 city 20260731 1 new day 3 2.0 30m 1 0 -",
                "CITY, SURVIVAL: 2 worlds, 3.5 days lived, 52m played",
                // needs: the mean of both on the second morning
                "day 2 2 90 40 60 2.0 1.0",
                "low mornings, of 2: food under 30 on 1, water under 30 on 0; pack without food 1, without water 0",
                // three searches in three and a half days
                "containers 3, 0.9 a day, most 2 (world 1, day 1); 100% held something",
                "kitchen 1 1 2 0.6",
                "fridge 1 . 1 0.3",
                "all 2 1 3 0.9",
                "before the first morning (2 worlds): 1 death, health lost a world: veilbound 30.0, people/raider 20.0",
                "first death in world 1: day 1 at 13:20, by people/raider in residential, 5 blocks from the start",
                "worlds without a death 1 of 2; longest life 2.0 days",
                "people/raider 1 1 0.3",
                "veilbound 60 . 60 17.1",
                "cold . 30 30 8.6",
                "nobody went on the air",
                // the quicker and the slower, and between them the mean
                "rumoured 2 of 2 16m 7m 25m 2 0.0 0.0");
        assertFalse(report.contains("counted twice"), report);
        // A folder above both is the same as naming them, and naming a file twice changes nothing.
        assertEquals(tail(report), tail(report(dir)));
        assertEquals(tail(report), tail(report(one, two, one, dir)));
    }

    /** A report without its list of files. */
    private static String tail(String report) {
        return report.substring(report.indexOf("WORLDS"));
    }

    @Test
    void aFileSentTwiceUnderTwoNamesIsPointedOut() throws IOException {
        assertSays(report(first("a.txt"), first("b.txt")),
                "counted twice: 1 session that two of these journals hold; was one sent again?");
    }

    @Test
    void aRotatedSetIsOneSessionInOrder() throws IOException {
        // Written in the order a folder does not list them in, and named newest first.
        Path newest = journal("set/journal.txt",
                city("day=3 time=09:00 play=2000", A, "2026-12-24T11:15:30Z", "rotation", "rumoured,found"),
                end("day=3 time=10:00 play=2037", A, "2026-12-24T11:16:07Z", "quit"));
        Path middle = journal("set/journal-1.txt",
                city("day=2 time=09:00 play=1000", A, "2026-12-24T10:45:30Z", "rotation", "rumoured"),
                "relay day=2 time=10:00 play=1037 stage=found");
        Path oldest = journal("set/journal-2.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                "relay day=1 time=09:00 play=37 stage=rumoured");
        String report = report(newest, middle, oldest);
        assertSays(report, "1 journal, 1 session, 1 world, 33m of play on 1 date (UTC), version 0.9.2",
                "1 1 city 20260731 1 new day 3 2.1 33m 1 0 -",
                "rumoured 1 of 1 37s 1 0.0", "found 1 of 1 17m 2 0.0",
                "longest wait between steps: 16m of play, from rumoured to found in world 1");
        assertEquals(tail(report), tail(report(dir.resolve("set"))));

        // Without the oldest file the session is still there, and what came before is not guessed at.
        Files.delete(oldest);
        String beheaded = report(dir.resolve("set"));
        assertSays(beheaded, "1 journal, 1 session, 1 world, 17m of play on 1 date (UTC), version 0.9.2",
                "begins too late: 1 session, whose older file is missing",
                "1 1 city 20260731 1 day 2 day 3 1.0 17m 1 0 -",
                "rumoured 1 of 1 - - -", "found 1 of 1 17m 2 -",
                "no world was begun in these journals, so its start is not known");
    }

    @Test
    void aSessionWithoutAnEndCountsToItsLastLine() throws IOException {
        Path file = journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                "save day=1 time=20:00 play=450 trigger=timer ok=true ms=84",
                city("day=1 time=20:00 play=450", B, "2026-12-25T20:00:00Z", "load", "none"),
                end("day=2 time=08:00 play=900", B, "2026-12-25T20:07:30Z", "crash").replace(" unsaved", " error=SomeError unsaved"));
        assertSays(report(file), "1 journal, 2 sessions, 1 world, 15m of play on 2 dates (UTC), version 0.9.2",
                "no end line: 1 (crash, kill, power cut or still running): " + A + " after 7m",
                "crashed: 1: " + B + " by SomeError",
                "1 1 city 20260731 1 new day 2 1.0 15m 2 0 -");
    }

    @Test
    void damagedLinesAreCountedAndTheRestStillRead() throws IOException {
        Path whole = first("whole.txt");
        String text = Files.readString(whole);
        String expected = tail(report(whole));

        // As an editor or a mail program may return it.
        Path windows = dir.resolve("windows.txt");
        Files.writeString(windows, "\uFEFF" + text.replace("\n", "\r\n"), StandardCharsets.UTF_8);
        assertEquals(expected, tail(report(windows)));
        assertFalse(report(windows).contains("left out"));

        // What a crash of the machine leaves behind, in the middle and at the end.
        List<String> lines = new ArrayList<>(text.lines().toList());
        lines.add(3, "morning day=2 ti");
        lines.add(5, "container day=1 time=09:30 play=60 how=searched kind=kitchen block=crate building=apartment"
                + " owner=abandoned result=found area=commercial at=9000003,4");
        lines.add(6, "damage day=1 time=25:00 play=60 source=cold amount=3.0 area=civic");
        lines.add(7, "damage day=1 time=09:30 play=60 source=cold amount=many area=civic");
        Path cut = Files.writeString(dir.resolve("cut.txt"), String.join("\n", lines) + "\nsave day=2 time=20:00 play=1350 trigg");
        String report = report(cut);
        assertEquals(expected, tail(report));
        assertSays(report, "left out: 5 lines cut off or altered, 0 lines outside a session");

        // A moment no calendar holds, and one that is none: the start is lost, and so is its session.
        for (String utc : List.of("+1000000000-12-31T23:59:59Z", "2026-13-24T10:15:30Z", "2026-12-24T10:15:30.5Z")) {
            Path odd = Files.writeString(dir.resolve("odd.txt"), text.replaceFirst("2026-12-24T10:15:30Z", utc));
            assertSays(report(odd), "left out: 1 line cut off or altered, 10 lines outside a session");
        }

        // A last line without its line break may be short of a digit; only an end loses nothing by it.
        assertEquals(expected, tail(report(Files.writeString(dir.resolve("end.txt"), text.stripTrailing()))));
        Path last = Files.writeString(dir.resolve("last.txt"),
                text.substring(0, text.indexOf("end day")) + "damage day=2 time=20:00 play=1351 source=cold amount=1.0 area=resid");
        assertFalse(report(last).contains("resid "), report(last));
        assertSays(report(last), "left out: 1 line cut off or altered, 0 lines outside a session");
    }

    @Test
    void whatALaterVersionAddsIsCountedAndIgnored() throws IOException {
        Path whole = first("whole.txt");
        String text = Files.readString(whole).replace("format=1", "format=2")
                .replace("amount=60.0", "amount=60.0 armour=3")
                + "weather day=2 time=20:00 play=1350 kind=storm\nweather day=2 time=20:01 play=1350 kind=clear\n";
        String later = report(Files.writeString(dir.resolve("later.txt"), text));
        assertEquals(tail(report(whole)), tail(later));
        assertSays(later, "unknown events: 1: weather 2", "unknown keys: 1: armour 1",
                "newer format: 2, and this report knows 1");
    }

    @Test
    void playThatALoadTookBackIsCountedApart() throws IOException {
        String save = "save day=2 time=05:30 play=800 trigger=wake ok=true ms=84";
        Path file = journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                search("day=1 time=09:00 play=40", "kitchen", "residential", "9000001,45,1"),
                "relay day=2 time=05:30 play=800 stage=rumoured", save,
                // the same second as the save and after it, then a failed save, which nothing can load
                "relay day=2 time=05:31 play=800 stage=found",
                morning("day=2 time=06:00 play=820", 10, 10, 0),
                search("day=2 time=09:00 play=900", "kitchen", "residential", "9000002,45,1"),
                "save day=2 time=09:00 play=900 trigger=timer ok=false ms=5",
                "damage day=2 time=10:00 play=1000 source=blast amount=90.5 area=civic",
                "death day=2 time=10:00 play=1000 cause=blast area=civic place=none at=1,1,1 food=5 water=5",
                end("day=2 time=10:00 play=1000", A, "2026-12-24T10:32:10Z", "load"),
                city("day=2 time=05:30 play=800", "20261224T103210Z-2", "2026-12-24T10:32:10Z", "reload", "rumoured"),
                morning("day=2 time=06:00 play=820", 80, 80, 6),
                "relay day=2 time=20:00 play=1350 stage=found",
                end("day=2 time=20:00 play=1350", "20261224T103210Z-2", "2026-12-24T10:41:20Z", "quit"));
        String report = report(file);
        assertSays(report, "1 journal, 2 sessions, 1 world, 25m of play on 1 date (UTC), version 0.9.2",
                "taken back by 1 load: 3m of play with 1 death, 1 container and 91 health lost; counted only here",
                "1 1 city 20260731 1 new day 2 1.5 22m 1 0 -",
                "day 2 1 90 80 80 6.0 1.0",
                "containers 1, 0.7 a day, most 1 (world 1, day 1); 100% held something",
                "worlds without a death 1 of 1; longest life 1.5 days",
                "rumoured 1 of 1 13m 2 0.0", "found 1 of 1 22m 2 0.0");
        assertFalse(report.contains("blast") || report.contains("health lost\n"), report);
    }

    @Test
    void anOrdinaryReturnAndLoadTakesNothingBackAndAnOlderBackupMore() throws IOException {
        String save = "save day=2 time=08:00 play=900 trigger=return ok=true ms=84";
        String[] played = {city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                search("day=1 time=20:00 play=450", "kitchen", "residential", "9000001,45,1"), save,
                end("day=2 time=08:00 play=900", A, "2026-12-24T10:30:30Z", "title"),
                city("day=2 time=08:00 play=900", B, "2026-12-26T20:00:00Z", "load", "none"),
                "relay day=2 time=20:00 play=1350 stage=rumoured",
                end("day=2 time=20:00 play=1350", B, "2026-12-26T20:07:30Z", "title")};
        Path file = journal("journal.txt", played);
        String report = report(file);
        assertFalse(report.contains("taken back"), report);
        assertSays(report, "1 1 city 20260731 1 new day 2 1.5 22m 2 0 -", "rumoured 1 of 1 22m 2 2.4");

        // The world's own first save, which has no line: everything after its first second is gone.
        List<String> more = new ArrayList<>(List.of(played));
        more.add(city("day=1 time=08:00 play=0", "20261226T210000Z-2", "2026-12-26T21:00:00Z", "restore", "none"));
        more.add(end("day=1 time=08:00 play=0", "20261226T210000Z-2", "2026-12-26T21:00:09Z", "title"));
        assertSays(report(journal("journal.txt", more.toArray(String[]::new))),
                "taken back by 1 load: 22m of play with 0 deaths, 1 container and 0 health lost; counted only here",
                "1 1 city 20260731 1 new day 1 0.0 0s 2 0 -");
    }

    @Test
    void aNewWorldInTheSameSlotIsAnotherWorld() throws IOException {
        Path file = journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                end("day=2 time=08:00 play=900", A, "2026-12-24T10:30:30Z", "title"),
                city("day=1 time=08:00 play=0", B, "2026-12-25T20:00:00Z", "new", "none"),
                end("day=1 time=20:00 play=450", B, "2026-12-25T20:07:30Z", "title"));
        assertSays(report(file), "1 1 city 20260731 1 new day 2 1.0 15m 1 0 -", "2 1 city 20260731 1 new day 1 0.5 7m 1 0 -");
    }

    @Test
    void playWithTheJournalOffIsNamedAndNotCounted() throws IOException {
        Path file = journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                end("day=1 time=20:00 play=450", A, "2026-12-24T10:23:00Z", "disabled"),
                city("day=4 time=20:00 play=3150", B, "2026-12-25T20:00:00Z", "enabled", "rumoured,codes_refuge"),
                "relay day=5 time=08:00 play=3600 stage=broadcast_started",
                "relay day=5 time=09:36 play=3660 stage=complete",
                end("day=5 time=09:36 play=3660", B, "2026-12-25T20:08:30Z", "title"));
        assertSays(report(file), "never written: 45m of play between sessions, with the journal off",
                "1 1 city 20260731 1 new day 5 1.1 16m 2 0 -",
                "rumoured 1 of 1 - - -", "complete 1 of 1 1h01m 5 1.4",
                "with the codes: 1 world, 1 done in 1m of play, 0 deaths meanwhile");
    }

    @Test
    void aLoadIntoPlayWithTheJournalOffCountsOnlyWhatWasWritten() throws IOException {
        String again = "20261225T210000Z-2";
        List<String> lines = new ArrayList<>(List.of(
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                end("day=1 time=18:40 play=400", A, "2026-12-24T10:22:10Z", "disabled"),
                city("day=4 time=08:00 play=2700", B, "2026-12-25T20:00:00Z", "enabled", "none"),
                "damage day=4 time=09:00 play=2738 source=veilbound amount=40.0 area=residential",
                end("day=4 time=10:00 play=2775", B, "2026-12-25T20:01:15Z", "load")));
        int whole = lines.size();
        // The save was made at 2250, while nothing was written.
        lines.add(city("day=3 time=20:00 play=2250", again, "2026-12-25T21:00:00Z", "reload", "none"));
        lines.add(end("day=3 time=21:36 play=2310", again, "2026-12-25T21:01:00Z", "title"));
        assertSays(report(journal("journal.txt", lines.toArray(String[]::new))),
                "taken back by 1 load: 1m of play with 0 deaths, 0 containers and 40 health lost; counted only here",
                "never written: 30m of play between sessions, with the journal off",
                "1 1 city 20260731 1 new day 3 0.5 7m 2 0 -");

        // Back past that stretch: it no longer holds, and the play before it was written to the end.
        lines.subList(whole, lines.size()).clear();
        lines.add(city("day=1 time=16:00 play=300", again, "2026-12-25T21:00:00Z", "reload", "none"));
        lines.add(end("day=1 time=17:36 play=360", again, "2026-12-25T21:01:00Z", "title"));
        String past = report(journal("journal.txt", lines.toArray(String[]::new)));
        assertSays(past, "taken back by 1 load: 2m of play with 0 deaths, 0 containers and 40 health lost; counted only here",
                "1 1 city 20260731 1 new day 1 0.4 6m 2 0 -");
        assertFalse(past.contains("never written"), past);
    }

    @Test
    void aClockThatWasSetBackGivesNoRealDays() throws IOException {
        String[] played = {city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                "relay day=1 time=20:00 play=450 stage=rumoured",
                end("day=2 time=08:00 play=900", A, "2026-12-24T10:30:30Z", "title"),
                city("day=2 time=08:00 play=900", B, "2026-12-19T10:15:30Z", "load", "rumoured"),
                "relay day=2 time=20:00 play=1350 stage=found",
                end("day=2 time=20:00 play=1350", B, "2026-12-19T10:23:00Z", "title")};
        Path between = journal("ann.txt", played);
        assertSays(report(between), "clock set back: 1 (its real days are left out): world 1",
                "rumoured 1 of 1 7m 1 -", "found 1 of 1 22m 2 -");

        // The other worlds keep theirs, and the middle and the slowest are of them alone.
        played[3] = city("day=2 time=08:00 play=900", B, "2026-12-26T10:15:30Z", "load", "rumoured");
        played[5] = end("day=2 time=20:00 play=1350", B, "2026-12-26T10:23:00Z", "title");
        String both = report(between, journal("bob.txt", played));
        assertSays(both, "clock set back: 1 (its real days are left out): world 1", "found 2 of 2 22m 22m 22m 2 2.0 2.0");

        // Within a session, and by a second or two, as a clock is put right over the network.
        played[2] = end("day=2 time=08:00 play=900", A, "2026-12-24T09:30:30Z", "title");
        assertSays(report(journal("cem.txt", played)), "clock set back: 1 (its real days are left out): world 1");
        played[2] = end("day=2 time=08:00 play=900", A, "2026-12-24T10:30:28Z", "title");
        assertFalse(report(journal("cem.txt", played)).contains("clock set back"));
    }

    @Test
    void theBandScanIsToldFromABroadcastWithCodes() throws IOException {
        String[] air = {"relay day=2 time=08:00 play=900 stage=broadcast_started",
                "death day=2 time=09:00 play=937 cause=people area=civic place=none at=1,1,1 food=5 water=5",
                "relay day=2 time=16:00 play=1200 stage=complete"};
        Path scan = journal("scan.txt", city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                air[0], air[1], air[2], end("day=2 time=16:00 play=1200", A, "2026-12-24T10:35:30Z", "title"));
        Path unfinished = journal("unfinished.txt", city("day=1 time=08:00 play=0", B, "2026-12-25T20:00:00Z", "new", "none"),
                air[0], "relay day=2 time=09:00 play=937 stage=codes_refuge",
                end("day=2 time=09:00 play=937", B, "2026-12-25T20:15:37Z", "title"));
        assertSays(report(scan, unfinished),
                "4. Is the band scan a fair cost? (60s on the air with the codes, 240s without)",
                "without them: 2 worlds, 1 done in 5m of play, 1 death meanwhile; the codes came during it in 1");
    }

    @Test
    void creativeStretchesStayOutOfSurvivalFigures() throws IOException {
        Path file = journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                search("day=1 time=20:00 play=450", "kitchen", "residential", "9000001,45,1"),
                "mode day=2 time=08:00 play=900 mode=creative marked=true",
                search("day=2 time=20:00 play=1000", "clinic", "civic", "9000002,45,1"),
                morning("day=5 time=06:00 play=1100", 100, 100, 99),
                "relay day=5 time=07:00 play=1200 stage=rumoured",
                "mode day=5 time=08:00 play=1300 mode=survival marked=true",
                "relay day=5 time=20:00 play=1750 stage=found",
                end("day=5 time=20:00 play=1750", A, "2026-12-24T10:44:40Z", "title"));
        String report = report(file);
        assertSays(report, "1 1 city 20260731 1 new day 5 1.5 22m 1 0 6m",
                "CITY, SURVIVAL: 1 world, 1.5 days lived, 22m played", "no morning was seen",
                "containers 1, 0.7 a day, most 1 (world 1, day 1); 100% held something",
                "found 1 of 1 22m 5 0.0", // not the 29 minutes that hold the Creative ones
                "CITY, CREATIVE (in no figure above): 1 world, 3.0 days passed, 6m played",
                "containers 1, relay lines 1");
        assertFalse(report.contains("clinic") || report.contains("rumoured "), report);

        String only = report(journal("only.txt", city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none")
                .replace("mode=survival", "mode=creative"), end("day=2 time=08:00 play=900", A, "2026-12-24T10:30:30Z", "title")));
        assertFalse(only.contains("SURVIVAL:"), only);
        assertSays(only, "CITY, CREATIVE (in no figure above): 1 world, 1.0 days passed, 15m played");
    }

    @Test
    void theWildernessCountsPlacesAndHasItsOwnSection() throws IOException {
        String wild = "world=wilderness seed=7 mode=survival marked=false slot=2 area=meadow at=0,41,0 beacon=none";
        String open = " how=opened kind=crate changed=";
        Path file = journal("journal.txt",
                start("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", wild),
                "container day=1 time=09:00 play=40" + open + "false area=meadow at=5,41,5",
                "container day=1 time=10:00 play=80" + open + "false area=meadow at=5,41,5",
                "container day=1 time=11:00 play=120" + open + "false area=marsh at=50,41,5",
                "container day=1 time=12:00 play=160" + open + "true area=meadow at=6,41,5",
                "container day=1 time=13:00 play=200" + open + "true area=meadow at=6,41,5",
                "beacon day=2 time=07:00 play=870 stage=placed",
                "request day=2 time=07:30 play=880 kind=hunt_predator status=active",
                end("day=2 time=08:00 play=900", A, "2026-12-24T10:30:30Z", "quit"));
        String report = report(first("city.txt"), file);
        assertSays(report, "WILDERNESS, SURVIVAL: 1 world, 1.0 days lived, 15m played",
                "containers 3, 3.0 a day, most 3 (world 2, day 1)",
                "crate 1 1 2 2.0", "crate (placed) 1 . 1 1.0", "placed 1 of 1 14m 2 0.0", "hunt_predator 1",
                "CITY, SURVIVAL: 1 world, 1.5 days lived, 22m played");
        String wilderness = report.substring(report.indexOf("WILDERNESS, SURVIVAL"));
        assertFalse(wilderness.contains("building") || wilderness.contains("relay"), wilderness);
    }

    @Test
    void theEdgesOfADayGiveNoWildRates() throws IOException {
        // Dead within the first hour, and a session that ends the moment it starts.
        Path file = journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T23:59:50Z", "new", "none"),
                search("day=1 time=08:16 play=10", "kitchen", "residential", "9000001,45,1"),
                "death day=1 time=08:48 play=30 cause=fall area=residential place=roof at=12,41,30 food=99 water=99",
                "save day=1 time=08:48 play=30 trigger=return ok=true ms=84",
                end("day=1 time=08:48 play=30", A, "2026-12-25T00:00:20Z", "title"),
                city("day=1 time=08:48 play=30", B, "2026-12-25T20:00:00Z", "load", "none"),
                end("day=1 time=08:48 play=30", B, "2026-12-25T20:00:01Z", "title"));
        assertSays(report(file), "1 journal, 2 sessions, 1 world, 30s of play on 2 dates (UTC), version 0.9.2",
                "1 1 city 20260731 1 new day 1 0.0 30s 2 1 -",
                "containers 1, - a day, most 1 (world 1, day 1); 100% held something", "kitchen 1 1 -", "fall 1 1 -",
                "worlds without a death 0 of 1; longest life 0.0 days", "no morning was seen");
    }

    @Test
    void theStartLastsToTheFirstMorningsLine() throws IOException {
        // A night awake: its harm has no line of its own until the morning, which shares the minute.
        assertSays(report(journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                "damage day=2 time=06:00 play=825 source=cold amount=12.5 area=residential",
                morning("day=2 time=06:00 play=825", 40, 40, 2),
                "damage day=2 time=06:01 play=826 source=veilbound amount=40.0 area=residential")),
                "before the first morning (1 world): 0 deaths, health lost a world: cold 12.5");

        // Switched off in the evening and on again on a later day: that day's harm is not the start's.
        String again = "20261224T103000Z-2";
        String off = report(journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                "damage day=1 time=09:36 play=60 source=fall amount=5.0 area=residential",
                end("day=1 time=10:40 play=100", A, "2026-12-24T10:17:10Z", "disabled"),
                city("day=1 time=16:00 play=300", again, "2026-12-24T10:30:00Z", "enabled", "none"),
                "damage day=1 time=17:36 play=360 source=cold amount=2.5 area=residential",
                end("day=1 time=18:40 play=400", again, "2026-12-24T10:31:40Z", "disabled"),
                city("day=4 time=08:00 play=2700", B, "2026-12-25T20:00:00Z", "enabled", "none"),
                "damage day=4 time=09:36 play=2760 source=veilbound amount=40.0 area=residential",
                end("day=4 time=10:40 play=2800", B, "2026-12-25T20:01:40Z", "title")));
        assertSays(off, "before the first morning (1 world): 0 deaths, health lost a world: fall 5.0, cold 2.5",
                "the journal was off for a part of that time in 1 world");
    }

    @Test
    void morningsThatWereSleptThroughLeaveAHoleAndNotAZero() throws IOException {
        List<String> lines = new ArrayList<>(List.of(
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                "sleep day=1 time=23:50 play=590 bed=false quality=0.40 refuge=exposed area=residential",
                // past midnight and past six in one sleep
                morning("day=2 time=06:00 play=593", 40, 40, 2),
                "wake day=2 time=07:10 play=594 reason=rested minutes=440 fatigue=0",
                morning("day=4 time=07:12 play=600", 60, 60, 2)));
        assertSays(report(journal("journal.txt", lines.toArray(String[]::new))),
                "day 2 1 90 40 40 2.0 1.0", "day 4 1 90 60 60 2.0 1.0",
                "1 1 city 20260731 1 new day 4 3.0 10m 1 0 -",
                "sleeps 1: 0 in a camp bed, 0 in a refuge shut tight, quality 0.40; woken: rested 1");
        for (int day = 5; day <= 25; day++) {
            lines.add(morning("day=" + day + " time=06:00 play=" + day * 900, 50, day == 25 ? 20 : 50, 2));
        }
        String longer = report(journal("journal.txt", lines.toArray(String[]::new)));
        assertSays(longer, "day 2-4 2 90 50 50 2.0 1.0", "day 23-25 3 90 50 40 2.0 1.0");
        assertTrue(longer.lines().filter(l -> l.startsWith(" day ")).count() <= 10, longer);
    }

    @Test
    void refugesAreCountedWithoutASleep() throws IOException {
        String claim = " building=apartment floor=1 claims=2 area=residential at=18,45,-33";
        String report = report(journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                "claim day=1 time=09:36 play=60 action=claimed" + claim,
                "claim day=1 time=09:36 play=60 action=home" + claim,
                end("day=1 time=10:40 play=100", A, "2026-12-24T10:17:10Z", "title")));
        assertSays(report, "refuges: 1 claimed, 0 given up, home chosen 1 time");
        assertFalse(report.contains("sleeps"), report);
    }

    @Test
    void buildingsAreToldApartByTheCitysOwnPlan() throws IOException {
        UrbanWorldState city = new UrbanWorldState(PlaytestSample.SEED);
        List<ParcelPlan> homes = city.regionPlan(0, 0).parcels().stream()
                .filter(p -> city.buildingAt(p.x0(), p.z0()).family() == BuildingPlan.Family.APARTMENT).limit(2).toList();
        String one = homes.get(0).x0() + ",45," + homes.get(0).z0(), same = homes.get(0).x1() + ",50," + homes.get(0).z1();
        String other = homes.get(1).x0() + ",45," + homes.get(1).z0();
        Path file = journal("journal.txt",
                city("day=1 time=08:00 play=0", A, "2026-12-24T10:15:30Z", "new", "none"),
                search("day=1 time=09:00 play=40", "kitchen", "residential", one),
                search("day=1 time=09:10 play=50", "bathroom", "residential", same),
                search("day=2 time=09:00 play=900", "kitchen", "residential", other),
                search("day=2 time=09:10 play=910", "kitchen", "residential", one).replace("apartment", "school"),
                search("day=2 time=09:20 play=920", "kitchen", "residential", "2000000000,45,2000000000"),
                end("day=3 time=08:00 play=1800", A, "2026-12-24T10:45:30Z", "title"));
        assertSays(report(file), "buildings searched 2, 1.0 a day, 1.5 containers in each;"
                + " 1 container in no building this build plans", "left out: 1 line cut off or altered, 0 lines outside a session");
    }

    @Test
    void theGamesOwnWriterIsRead() throws IOException {
        UrbanWorldState plans = new UrbanWorldState(PlaytestSample.SEED);
        ParcelPlan home = plans.regionPlan(0, 0).parcels().stream()
                .filter(p -> plans.buildingAt(p.x0(), p.z0()).family() == BuildingPlan.Family.APARTMENT).findFirst().orElseThrow();
        Path folder = dir.resolve("playtest");
        PlaytestSample play = new PlaytestSample(folder, 1_400, WorldKind.CITY); // small files, so that they rotate
        play.play(100);
        play.search(LootTables.Table.KITCHEN, BuildingPlan.Family.APARTMENT, true, new Vec3i(home.x0(), 45, home.z0()));
        play.search(LootTables.Table.FRIDGE, BuildingPlan.Family.APARTMENT, false, new Vec3i(home.x0() + 1, 45, home.z0()));
        play.claim(new Vec3i(home.x0(), 45, home.z0()));
        play.game.world.urban.missions.comms.rumoured = true;
        play.play(350); // 20:00
        play.sleepTo(8);
        play.harm(HarmSource.VEILBOUND, 25);
        play.harm(HarmSource.COLD, 80);
        play.die();
        play.game.world.urban.missions.comms.relayFound = true;
        play.play(225); // 14:00 of day 2
        play.mode(GameMode.CREATIVE);
        play.play(300);
        play.quit();
        assertTrue(Files.exists(folder.resolve("journal-1.txt")), "the set was meant to rotate");
        assertFalse(Files.exists(folder.resolve("journal-2.txt")), "and nothing to be lost");

        String report = report(folder);
        assertFalse(report.contains("left out:") || report.contains("unknown"), report);
        assertSays(report, "1 journal, 1 session, 1 world, 16m of play on 1 date (UTC), version "
                        + System.getProperty("veylon.version"),
                "1 1 city 20260731 1 new day 2 1.3 11m 1 1 5m",
                "buildings searched 1, 0.8 a day, 2.0 containers in each",
                "containers 2, 1.6 a day, most 2 (world 1, day 1); 50% held something",
                "sleeps 1: 1 in a camp bed, 1 in a refuge shut tight, quality 0.85; woken: rested 1",
                "refuges: 1 claimed, 0 given up, home chosen 0 times",
                "first death in world 1: day 2 at 08:00, by cold in residential, 0 blocks from the start",
                "cold 75 75 60.0", "veilbound 25 25 20.0",
                "rumoured 1 of 1 7m 1 0.0", "found 1 of 1 11m 2 0.0",
                "Saves 1: wake 1; failed 0, slowest 80 ms",
                "CITY, CREATIVE (in no figure above): 1 world, 0.3 days passed, 5m played");
    }

    @Test
    void theGamesOwnWriterIsReadInTheWilderness() throws IOException {
        Path folder = dir.resolve("playtest");
        PlaytestSample play = new PlaytestSample(folder, 1 << 20, WorldKind.WILDERNESS);
        play.open(new Vec3i(5, 41, 5));
        play.open(new Vec3i(5, 41, 5));
        play.play(900);
        play.game.world.beaconStage = 0;
        play.play(1);
        play.quit();
        assertSays(report(folder), "WILDERNESS, SURVIVAL: 1 world, 1.0 days lived, 15m played",
                "containers 1, 1.0 a day, most 1 (world 1, day 1)", "placed 1 of 1 15m 2 0.0");
    }

    @Test
    void aSearchedFolderNamesEveryFileItCouldNotUse() throws IOException {
        Path whole = first("ann/journal.txt");
        String text = Files.readString(whole);
        String[] parts = text.split("\n", 3); // the header, the start line and the rest
        for (String name : List.of("bob", "cem", "dee")) {
            Files.createDirectories(dir.resolve(name));
        }
        Files.writeString(dir.resolve("bob/journal.txt"), parts[1] + "\n" + parts[2]);
        Path wide = Files.writeString(dir.resolve("cem/journal.txt"), "\uFEFF" + text, StandardCharsets.UTF_16LE);
        Path headless = Files.writeString(dir.resolve("dee/journal.txt"), parts[0] + "\n" + parts[2]);
        Path renamed = Files.writeString(dir.resolve("eve.txt"), parts[1] + "\n" + parts[2]);
        String report = report(dir);
        assertSays(report, "4 journals, 2 sessions, 2 worlds, 45m of play on 1 date (UTC), version 0.9.2",
                "no play found (empty, no start line or another encoding): " + wide,
                "no play found (empty, no start line or another encoding): " + headless,
                "not read: 1 (no journal by name or header): " + renamed);

        // A file that is named itself is read whatever it is called.
        String named = report(dir, renamed);
        assertFalse(named.contains("not read:"), named);
        assertSays(named, "5 journals, 3 sessions, 3 worlds, 1h07m of play on 1 date (UTC), version 0.9.2");
        assertFalse(report(whole).contains("no play found in"));
    }

    @Test
    void aFolderWhoseFormatLineWasCutOffAndWrittenAgainIsRead() throws IOException {
        Path folder = Files.createDirectories(dir.resolve("playtest"));
        Files.writeString(folder.resolve("journal.txt"), "# VEYLON playt");
        PlaytestSample play = new PlaytestSample(folder, 1 << 20, WorldKind.WILDERNESS);
        play.play(900);
        play.quit();
        String report = report(folder);
        assertSays(report, "WILDERNESS, SURVIVAL: 1 world, 1.0 days lived, 15m played");
        assertFalse(report.contains("left out:"), report);
    }

    @Test
    void nothingToReadIsSaidPlainly() throws IOException {
        assertThrows(NoSuchFileException.class, () -> report(dir.resolve("missing")));
        assertThrows(NoSuchFileException.class, () -> report(dir), "a folder without a journal");
        Files.writeString(dir.resolve("notes.txt"), "Dear developer\n");
        assertThrows(NoSuchFileException.class, () -> report(dir));
        assertSays(report(journal("empty.txt")), "No session was found in these files.");
        assertSays(report(dir.resolve("notes.txt")), "left out: 1 line cut off or altered, 0 lines outside a session");
        assertSays(report(journal("stray.txt", morning("day=2 time=06:00 play=800", 20, 50, 0))),
                "left out: 0 lines cut off or altered, 1 line outside a session");
    }
}
