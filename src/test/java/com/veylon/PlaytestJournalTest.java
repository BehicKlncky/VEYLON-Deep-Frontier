package com.veylon;

import com.sun.management.ThreadMXBean;
import com.veylon.PlaytestFormat.Claimed;
import com.veylon.PlaytestFormat.Ended;
import com.veylon.PlaytestFormat.From;
import com.veylon.PlaytestFormat.How;
import com.veylon.PlaytestFormat.Refuge;
import com.veylon.PlaytestFormat.SaveTrigger;
import com.veylon.PlaytestFormat.Woke;
import com.veylon.ai.Quest;
import com.veylon.entity.GameMode;
import com.veylon.entity.HarmSource;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.save.SaveStamp;
import com.veylon.settlement.NpcArchetype;
import com.veylon.util.Vec3i;
import com.veylon.world.Biome;
import com.veylon.world.BlockType;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.CommsComponents;
import com.veylon.world.urban.LootTables;
import com.veylon.world.urban.UrbanContainers;
import com.veylon.world.urban.UrbanDistrict;
import com.veylon.world.urban.UrbanMissions;
import com.veylon.world.urban.UrbanPlaces;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The playtest journal (0.9.2 milestone 07) against a real headless world: the exact text of every
 * line, what makes a line due, where a session begins and ends, and that a journal which is off,
 * forbidden or cannot be written leaves nothing behind. Which system calls which event is not
 * tested here.
 */
class PlaytestJournalTest {

    private static final long SEED = 20_260_731L;
    private static final Vec3i CELL = new Vec3i(18, 45, -33);
    private static final Pattern LINE = Pattern.compile("[a-z]+( [a-z-]+=[A-Za-z0-9_.,:+-]+)+");

    @TempDir
    Path dir;

    private Instant now = Instant.parse("2026-12-24T10:15:30Z");

    private Path folder() {
        return dir.resolve("data").resolve("playtest");
    }

    /** A world with the journal permitted and chosen, but no session yet; every fact a line shows is fixed. */
    private Game world(WorldKind kind) {
        Game g = new Game();
        g.newWorld(SEED, true, kind, GameMode.SURVIVAL);
        g.appState = Game.AppState.PLAYING;
        g.saves.playtest().useFolder(folder(), PlaytestJournalFile.CAP);
        g.saves.playtest().useClock(() -> now);
        g.saves.playtest().permit(true);
        g.saves.playtest().settings().enabled = true;
        g.saves.restorePlayTime(812.9);
        g.player.pos.set(12.5f, 41f, 30.5f);
        g.player.biome = Biome.MEADOW;
        g.player.district = kind == WorldKind.CITY ? UrbanDistrict.RESIDENTIAL : null;
        return g;
    }

    /** The same with a session open and its start line taken out of the way. */
    private Game playing(WorldKind kind) {
        Game g = world(kind);
        int before = Files.exists(folder()) ? lines().size() : 0;
        g.saves.playtest().start(From.NEW);
        g.saves.playtest().frame(); // the area settles on the player's own
        assertEquals(before + 1, lines().size(), "one start line, and a frame adds nothing");
        return g;
    }

    /** Every line of the current file but its header. */
    private List<String> lines() {
        return lines("journal.txt");
    }

    private List<String> lines(String name) {
        try {
            String text = Files.readString(folder().resolve(name), StandardCharsets.US_ASCII);
            assertTrue(text.startsWith(PlaytestFormat.HEADER + "\n"), text);
            assertTrue(text.endsWith("\n"), text);
            assertFalse(text.contains("\r"), text);
            return text.lines().skip(1).toList();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private void assertNewLines(int before, String... expected) {
        List<String> all = lines();
        assertEquals(String.join("\n", expected), String.join("\n", all.subList(before, all.size())));
    }

    private static void time(Game g, int day, int hour, int minute) {
        g.time.totalMinutes = (day - 1) * 1440 + hour * 60 + minute;
    }

    private static void harm(Game g, HarmSource source, NpcArchetype role, float amount) {
        g.player.harm.add(source, role, g.player.health, amount);
        g.player.health -= amount;
    }

    // ------------------------------------------------------------------
    // The session
    // ------------------------------------------------------------------

    @Test
    void aSessionInACityStartsAndEnds() {
        Game g = world(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        String area = g.world.urban.districtAt(12, 30).id;
        g.player.district = null; // as a new world leaves it until the first tick
        journal.start(From.NEW);
        now = now.plusSeconds(3_600);
        g.saves.countPlay(100);
        time(g, 1, 10, 40);
        g.saves.autosave().stageElapsed(61.7);
        journal.end(Ended.TITLE);
        assertFalse(journal.writing());
        assertEquals(List.of(
                "start day=1 time=08:00 play=812 version=" + SaveStamp.buildVersion() + " format=1"
                        + " session=20261224T101530Z-1 utc=2026-12-24T10:15:30Z from=new world=city seed=20260731"
                        + " mode=survival marked=false slot=1 area=" + area + " at=12,41,30 relay=none",
                "end day=1 time=10:40 play=912 session=20261224T101530Z-1 utc=2026-12-24T11:15:30Z reason=title unsaved=61"),
                lines());

        journal.end(Ended.QUIT);
        assertEquals(2, lines().size(), "a session ends once");
        journal.start(From.LOAD);
        assertTrue(lines().getLast().contains(" session=20261224T111530Z-2 "), "each session has its own name");
    }

    @Test
    void aSessionInTheWildernessNamesItsBiomeAndItsBeacon() {
        Game g = world(WorldKind.WILDERNESS);
        g.world.beaconStage = 1;
        g.restoreGameMode(GameMode.CREATIVE, true, false);
        g.player.pos.set(-0.5f, 41f, 30.5f);
        g.saves.playtest().start(From.RESTORE);
        assertEquals("start day=1 time=08:00 play=812 version=" + SaveStamp.buildVersion() + " format=1"
                + " session=20261224T101530Z-1 utc=2026-12-24T10:15:30Z from=restore world=wilderness seed=20260731"
                + " mode=creative marked=true slot=1 area=" + PlaytestFormat.id(g.world.biomeAt(-1, 30))
                + " at=-1,41,30 beacon=crystal", lines().getFirst());
    }

    @Test
    void aLoadedWorldWritesNoneOfItsPast() {
        Game g = world(WorldKind.CITY);
        time(g, 4, 9, 0);
        harm(g, HarmSource.COLD, null, 7); // before the journal was turned on
        UrbanMissions ledger = g.world.urban.missions;
        ledger.accept(UrbanMissions.Kind.LANDMARK, 7, 8, 100).status = UrbanMissions.Status.COMPLETED;
        UrbanMissions.Comms comms = ledger.comms;
        comms.rumoured = comms.relayFound = comms.radioBuilt = comms.complete = true;
        comms.recovered = CommsComponents.ALL;
        comms.codes = UrbanMissions.CODES_STRONGHOLD;
        comms.installed = UrbanMissions.RELAY_REPAIRED;
        comms.broadcast = 60;
        g.saves.playtest().start(From.LOAD);
        for (int i = 0; i < 3; i++) {
            g.saves.playtest().frame();
        }
        assertEquals(1, lines().size(), lines()::toString);
        assertTrue(lines().getFirst().endsWith(" relay=rumoured,found,part_transmitter,part_cells,part_antenna,"
                + "codes_stronghold,fitted_antenna,fitted_cells,radio_built,broadcast_started,complete"), lines()::toString);
    }

    @Test
    void aCrashNamesTheExceptionAndNotItsMessage() {
        Game g = playing(WorldKind.WILDERNESS);
        g.saves.playtest().crashed(new AccessDeniedException("C:\\Users\\someone\\saves\\slot-1.sav"));
        assertNewLines(1, "end day=1 time=08:00 play=812 session=20261224T101530Z-1 utc=2026-12-24T10:15:30Z"
                + " reason=crash error=AccessDeniedException unsaved=0");
    }

    // ------------------------------------------------------------------
    // The events
    // ------------------------------------------------------------------

    @Test
    void theEventsOfACityHaveTheirExactText() {
        Game g = playing(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        time(g, 1, 21, 30);
        journal.container(How.SEARCHED, LootTables.Table.KITCHEN, BlockType.CRATE, BuildingPlan.Family.APARTMENT,
                UrbanContainers.Owner.ABANDONED, true, UrbanDistrict.COMMERCIAL, CELL);
        journal.container(How.SALVAGED, LootTables.Table.CLINIC, BlockType.CRATE, BuildingPlan.Family.CLINIC,
                UrbanContainers.Owner.SURVIVOR, false, null, CELL);
        journal.refuge(Claimed.CLAIMED, BuildingPlan.Family.SHOP, -1, 2, CELL);
        journal.refuge(Claimed.RELEASED, BuildingPlan.Family.SHOP, 0, 1, CELL);
        journal.slept(true, 0.8512f, Refuge.TIGHT);
        time(g, 2, 5, 30);
        g.player.fatigue = 3.4f;
        journal.woke(Woke.RESTED);
        journal.woke(Woke.EARLY); // nobody sleeps any more
        journal.saved(SaveTrigger.WAKE, true, 83.6);
        journal.saved(SaveTrigger.MANUAL, false, 4.2);
        assertNewLines(1,
                "container day=1 time=21:30 play=812 how=searched kind=kitchen block=crate building=apartment"
                        + " owner=abandoned result=found area=commercial at=18,45,-33",
                "container day=1 time=21:30 play=812 how=salvaged kind=clinic block=crate building=clinic"
                        + " owner=survivor result=empty area=outside at=18,45,-33",
                "claim day=1 time=21:30 play=812 action=claimed building=shop floor=-1 claims=2 area=residential at=18,45,-33",
                "claim day=1 time=21:30 play=812 action=released building=shop floor=0 claims=1 area=residential at=18,45,-33",
                "sleep day=1 time=21:30 play=812 bed=true quality=0.85 refuge=tight area=residential",
                "wake day=2 time=05:30 play=812 reason=rested minutes=480 fatigue=3",
                "save day=2 time=05:30 play=812 trigger=wake ok=true ms=84",
                "save day=2 time=05:30 play=812 trigger=manual ok=false ms=4");
    }

    @Test
    void aWildernessContainerIsOpenedNotSearched() {
        Game g = playing(WorldKind.WILDERNESS);
        g.saves.playtest().opened(BlockType.CRATE, false, CELL);
        g.saves.playtest().opened(BlockType.CRATE, true, CELL);
        assertNewLines(1,
                "container day=1 time=08:00 play=812 how=opened kind=crate changed=false area=meadow at=18,45,-33",
                "container day=1 time=08:00 play=812 how=opened kind=crate changed=true area=meadow at=18,45,-33");
    }

    @Test
    void aMorningWritesTheNeedsAndThePackOnce() {
        Game g = playing(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        for (int i = 0; i < g.player.inventory.size(); i++) {
            g.player.inventory.set(i, null);
        }
        g.player.inventory.set(0, new ItemStack(ItemType.DRIED_BERRY, 3));
        g.player.inventory.set(1, new ItemStack(ItemType.WATERSKIN_CLEAN, 2));
        g.player.inventory.set(2, new ItemStack(ItemType.DRIED_MEAT, 2));
        g.player.health = 90.6f;
        g.player.hunger = 64.4f;
        g.player.thirst = 57.5f;
        g.player.fatigue = 12;
        g.player.place = UrbanPlaces.Place.REFUGE;
        time(g, 2, 5, 59);
        journal.frame();
        assertEquals(1, lines().size(), "not before six");
        time(g, 2, 6, 0);
        journal.frame();
        journal.frame();
        time(g, 5, 7, 12); // days skipped at once are one morning, the last
        g.player.place = UrbanPlaces.Place.NONE;
        journal.frame();
        assertNewLines(1,
                "morning day=2 time=06:00 play=812 area=residential place=refuge health=91 food=64 water=58 fatigue=12"
                        + " pack-food=5 pack-water=2",
                "morning day=5 time=07:12 play=812 area=residential place=none health=91 food=64 water=58 fatigue=12"
                        + " pack-food=5 pack-water=2");
    }

    @Test
    void harmIsWrittenBySourceInTheAreaItWasTakenIn() {
        Game g = playing(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        harm(g, HarmSource.VEILBOUND, null, 6);
        harm(g, HarmSource.VEILBOUND, null, 6);
        harm(g, HarmSource.PEOPLE, NpcArchetype.SCAVENGER, 4);
        harm(g, HarmSource.PEOPLE, NpcArchetype.GUARD, 8);
        harm(g, HarmSource.PEOPLE, null, 5);
        harm(g, HarmSource.SMOKE, null, 0.04f); // too little to say
        journal.frame();
        assertEquals(1, lines().size(), "a hit is no line of its own");
        g.player.district = UrbanDistrict.CIVIC;
        journal.frame();
        harm(g, HarmSource.COLD, null, 1.25f);
        journal.saved(SaveTrigger.TIMER, true, 80);
        journal.end(Ended.QUIT);
        assertNewLines(1,
                "damage day=1 time=08:00 play=812 source=veilbound amount=12.0 area=residential",
                "damage day=1 time=08:00 play=812 source=people by=guard amount=8.0 area=residential",
                "damage day=1 time=08:00 play=812 source=people by=scavenger amount=4.0 area=residential",
                "damage day=1 time=08:00 play=812 source=people amount=5.0 area=residential",
                "damage day=1 time=08:00 play=812 source=cold amount=1.3 area=civic",
                "save day=1 time=08:00 play=812 trigger=timer ok=true ms=80",
                "end day=1 time=08:00 play=812 session=20261224T101530Z-1 utc=2026-12-24T10:15:30Z reason=quit unsaved=0");
        assertEquals(0f, g.player.harm.of(HarmSource.VEILBOUND), "taken once");
    }

    @Test
    void aDeathNamesItsCauseEndsTheSleepAndCountsOnce() {
        Game g = playing(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        journal.slept(false, 0.3f, Refuge.EXPOSED);
        time(g, 1, 9, 10);
        g.player.pos.set(140.2f, 41f, -21.1f);
        g.player.hunger = 60;
        g.player.thirst = 51;
        harm(g, HarmSource.PEOPLE, NpcArchetype.SCAVENGER, 150);
        journal.died();
        journal.died(); // woken nowhere, so dead again without having lived
        g.player.pos.set(12.5f, 41f, 30.5f);
        journal.respawned();
        journal.respawned();
        String home = g.world.urban.districtAt(12, 30).id;
        assertNewLines(1,
                "sleep day=1 time=08:00 play=812 bed=false quality=0.30 refuge=exposed area=residential",
                "damage day=1 time=09:10 play=812 source=people by=scavenger amount=100.0 area=residential",
                "wake day=1 time=09:10 play=812 reason=death minutes=70 fatigue=0",
                "death day=1 time=09:10 play=812 cause=people by=scavenger area=residential place=none at=140,41,-22"
                        + " food=60 water=51",
                "respawn day=1 time=09:10 play=812 area=" + home + " at=12,41,30");

        int before = lines().size();
        g.player.health = 1;
        harm(g, HarmSource.STARVATION, null, 1);
        journal.died();
        assertNewLines(before,
                "damage day=1 time=09:10 play=812 source=starvation amount=1.0 area=" + home,
                "death day=1 time=09:10 play=812 cause=starvation area=residential place=none at=12,41,30 food=60 water=51");
    }

    // ------------------------------------------------------------------
    // What a frame compares
    // ------------------------------------------------------------------

    @Test
    void everyFactOfTheRelayIsWrittenOnceWhateverItsOrder() {
        Game g = playing(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        UrbanMissions.Comms comms = g.world.urban.missions.comms;
        comms.recovered = CommsComponents.Kind.CELLS.bit;
        journal.frame();
        // The relay found with the antenna in hand: one click sets four facts.
        comms.installed = UrbanMissions.RELAY_ANTENNA;
        comms.recovered |= CommsComponents.Kind.ANTENNA.bit;
        comms.relayFound = comms.rumoured = true;
        journal.frame();
        comms.codes = UrbanMissions.CODES_REFUGE;
        comms.installed = UrbanMissions.RELAY_REPAIRED;
        comms.radioBuilt = true;
        journal.frame();
        comms.broadcast = 0.05f;
        journal.frame();
        comms.broadcast = 60;
        comms.complete = true;
        g.appState = Game.AppState.VICTORY; // the completing tick stops the simulation
        journal.frame();
        journal.frame();
        String at = "relay day=1 time=08:00 play=812 stage=";
        assertNewLines(1, at + "part_cells parts=1", at + "rumoured", at + "found", at + "part_antenna parts=2",
                at + "fitted_antenna", at + "part_transmitter parts=3", at + "codes_refuge", at + "fitted_cells",
                at + "radio_built", at + "broadcast_started", at + "complete");
    }

    @Test
    void aMissionIsWrittenAtEveryStatusItReaches() {
        Game g = playing(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        UrbanMissions ledger = g.world.urban.missions;
        UrbanMissions.Mission clinic = ledger.accept(UrbanMissions.Kind.CLINIC_SUPPLIES, 7, 8, 480);
        journal.frame();
        UrbanMissions.Mission aid = ledger.accept(UrbanMissions.Kind.HIDDEN_AID, 9, 8, 480);
        clinic.status = UrbanMissions.Status.READY;
        journal.frame();
        clinic.status = UrbanMissions.Status.COMPLETED;
        aid.status = UrbanMissions.Status.FAILED;
        aid.failure = UrbanMissions.Failure.TARGET_DEAD;
        journal.frame();
        String at = "mission day=1 time=08:00 play=812 kind=";
        assertNewLines(1, at + "clinic_supplies status=accepted", at + "clinic_supplies status=ready",
                at + "hidden_aid status=accepted", at + "clinic_supplies status=completed",
                at + "hidden_aid status=failed reason=target_dead");
    }

    @Test
    void theBeaconAndTheRequestAreFollowedInTheWilderness() {
        Game g = playing(WorldKind.WILDERNESS);
        PlaytestJournal journal = g.saves.playtest();
        for (int stage : new int[]{0, 1, 2, 3, -1}) {
            g.world.beaconStage = stage;
            journal.frame();
        }
        Quest hunt = new Quest(Quest.Type.HUNT_PREDATOR, null, 1, 600, 5, null, 0, "Someone Named")
                .bind("a", "b", 1, "c");
        g.faction.quest = hunt;
        journal.frame();
        hunt.advance("kill", 1);
        journal.frame();
        hunt.status = Quest.Status.COMPLETED; // handed in, forgotten and followed by the next within a frame
        Quest scout = new Quest(Quest.Type.INVESTIGATE, null, 1, 600, 5, null, 0, "Someone Named")
                .bind("d", "b", 1, "c");
        g.faction.quest = scout;
        journal.frame();
        scout.fail("Someone Named is dead");
        g.faction.quest = null;
        journal.frame();
        journal.frame();
        String beacon = "beacon day=1 time=08:00 play=812 stage=", request = "request day=1 time=08:00 play=812 kind=";
        assertNewLines(1, beacon + "placed", beacon + "crystal", beacon + "wired", beacon + "lit", beacon + "dismantled",
                request + "hunt_predator status=active", request + "hunt_predator status=ready_to_turn_in",
                request + "hunt_predator status=completed", request + "investigate status=active",
                request + "investigate status=failed");
    }

    @Test
    void aSwitchToCreativeIsWrittenAfterTheHarmOfSurvival() {
        Game g = playing(WorldKind.WILDERNESS);
        harm(g, HarmSource.FALL, null, 9);
        g.restoreGameMode(GameMode.CREATIVE, true, false);
        g.saves.playtest().frame();
        g.restoreGameMode(GameMode.SURVIVAL, true, false);
        g.saves.playtest().frame();
        assertNewLines(1, "damage day=1 time=08:00 play=812 source=fall amount=9.0 area=meadow",
                "mode day=1 time=08:00 play=812 mode=creative marked=true",
                "mode day=1 time=08:00 play=812 mode=survival marked=true");
    }

    // ------------------------------------------------------------------
    // Off, forbidden, full and failing
    // ------------------------------------------------------------------

    /** Every event method, one after another. */
    private static void everything(Game g) {
        PlaytestJournal journal = g.saves.playtest();
        harm(g, HarmSource.FIRE, null, 5);
        journal.container(How.SEARCHED, LootTables.Table.DESK, BlockType.CRATE, BuildingPlan.Family.OFFICE,
                UrbanContainers.Owner.ABANDONED, true, UrbanDistrict.CIVIC, CELL);
        journal.opened(BlockType.CRATE, true, CELL);
        journal.refuge(Claimed.HOME, BuildingPlan.Family.SHOP, 0, 1, CELL);
        journal.slept(true, 1, Refuge.NONE);
        journal.woke(Woke.DISTURBED);
        journal.saved(SaveTrigger.RETURN, true, 1);
        g.time.totalMinutes += 1440;
        g.world.beaconStage++;
        journal.frame();
        journal.died();
        journal.respawned();
        journal.end(Ended.TITLE);
    }

    @Test
    void aJournalThatIsOffOrForbiddenMakesNeitherFileNorFolder() throws IOException {
        Game g = world(WorldKind.WILDERNESS);
        PlaytestJournal journal = g.saves.playtest();
        journal.settings().enabled = false;
        journal.start(From.NEW);
        everything(g);
        assertTrue(journal.apply(), "and off is no failure");

        journal.settings().enabled = true;
        journal.permit(false);
        journal.start(From.NEW);
        everything(g);
        assertTrue(journal.apply());
        assertFalse(journal.writing() || journal.stopped());
        try (var files = Files.list(dir)) {
            assertEquals(List.of(), files.toList());
        }
        assertFalse(new Game().saves.playtest().permitted(), "a game nobody ran, such as a load's trial");
        assertFalse(new Game().saves.playtest().settings().enabled);
    }

    @Test
    void anAutomatedSessionWritesOnlyWhenTheEnvironmentAsks() {
        assertTrue(PlaytestJournal.permitted(false, null));
        assertTrue(PlaytestJournal.permitted(false, " "));
        assertFalse(PlaytestJournal.permitted(true, null));
        assertTrue(PlaytestJournal.permitted(true, " ON "));
        assertFalse(PlaytestJournal.permitted(false, "off"));
        assertThrows(IllegalArgumentException.class, () -> PlaytestJournal.permitted(true, "yes"));

        PlaytestJournal journal = new Game().saves.playtest();
        journal.startSession(false, null);
        assertTrue(journal.permitted());
        assertFalse(journal.settings().enabled, "permitted, and still off until the player chooses it");
        journal.startSession(true, "on");
        assertTrue(journal.permitted() && journal.settings().enabled, "asked for, whatever the player chose");
        journal.startSession(true, null);
        assertFalse(journal.permitted());
    }

    @Test
    void theChoiceTakesEffectOnApplyInTheMiddleOfAWorld() {
        Game g = world(WorldKind.WILDERNESS);
        PlaytestJournal journal = g.saves.playtest();
        assertTrue(journal.apply());
        assertFalse(journal.writing(), "a world that is in no slot is not the player's");
        assertEquals(List.of(), lines(), "but the file is ready");
        g.saves.activate(2);
        assertTrue(journal.apply());
        assertTrue(journal.apply(), "already on");
        journal.settings().enabled = false;
        journal.frame();
        assertTrue(journal.writing(), "an edited row is not yet a choice");
        assertTrue(journal.apply());
        assertFalse(journal.writing());
        assertEquals(2, lines().size());
        assertTrue(lines().get(0).contains(" from=enabled ") && lines().get(0).contains(" slot=2 "), lines()::toString);
        assertTrue(lines().get(1).contains(" reason=disabled "), lines()::toString);
    }

    @Test
    void aFullFileIsPutAsideAndTheNextStartsWithTheSession() throws IOException {
        Game g = world(WorldKind.CITY);
        PlaytestJournal journal = g.saves.playtest();
        journal.useFolder(folder(), 1_500);
        journal.start(From.NEW);
        String start = lines().getFirst();
        g.world.urban.missions.comms.rumoured = true;
        journal.frame();
        time(g, 3, 9, 5);
        for (int i = 0; i < 60; i++) {
            journal.saved(SaveTrigger.MANUAL, true, i);
        }
        journal.end(Ended.QUIT);
        String again = start.replace("day=1 time=08:00", "day=3 time=09:05").replace("from=new", "from=rotation")
                .replace("relay=none", "relay=rumoured");
        int saves = 0;
        for (String name : List.of("journal.txt", "journal-1.txt", "journal-2.txt")) {
            assertEquals(again, lines(name).getFirst(), name + " stands alone");
            assertTrue(Files.size(folder().resolve(name)) <= 1_500, name);
            saves += (int) lines(name).stream().filter(l -> l.startsWith("save ")).count();
        }
        assertTrue(saves > 20 && saves < 60, "the oldest lines are lost: " + saves);
        assertTrue(lines().getLast().startsWith("end "));

        // A file that is full when a session starts makes room without a second start line.
        Files.writeString(folder().resolve("journal.txt"), "x".repeat(1_490) + "\n");
        journal.start(From.LOAD);
        assertEquals(1, lines().size());
        assertTrue(lines().getFirst().contains(" from=load "));
    }

    @Test
    void aLineThatWasCutOffDoesNotSwallowTheNext() throws IOException {
        Files.createDirectories(folder());
        Files.writeString(folder().resolve("journal.txt"), PlaytestFormat.HEADER + "\nmorning day=3 ti");
        Game g = world(WorldKind.WILDERNESS);
        g.saves.playtest().start(From.LOAD);
        assertEquals("morning day=3 ti", lines().getFirst());
        assertTrue(lines().get(1).startsWith("start day=1 "));
        assertEquals(2, lines().size());
    }

    /** What {@code action} prints on the error stream. */
    private static List<String> errors(Runnable action) {
        PrintStream before = System.err;
        ByteArrayOutputStream caught = new ByteArrayOutputStream();
        System.setErr(new PrintStream(caught, true, StandardCharsets.UTF_8));
        try {
            action.run();
        } finally {
            System.setErr(before);
        }
        return caught.toString(StandardCharsets.UTF_8).lines().toList();
    }

    @Test
    void aFolderThatCannotBeWrittenStopsTheJournalWithOneLine() throws IOException {
        Files.createDirectories(folder());
        Runnable writable = readOnly(folder());
        try {
            assertThrows(IOException.class, () -> Files.createFile(folder().resolve("probe")), "precondition: read-only");
            Game g = world(WorldKind.WILDERNESS);
            PlaytestJournal journal = g.saves.playtest();
            List<String> said = errors(() -> {
                journal.start(From.NEW);
                everything(g);
            });
            assertEquals(1, said.size(), said::toString);
            assertTrue(said.getFirst().startsWith("[playtest] the journal could not be written and has stopped: "));
            assertTrue(journal.stopped());
            assertFalse(journal.writing());
            assertTrue(journal.settings().enabled, "the player's choice stays");
            errors(() -> assertFalse(journal.apply(), "the screen that turns it on can say so"));
            g.saves.activate(1);
            errors(() -> assertFalse(journal.apply(), "in a world as well"));
        } finally {
            writable.run();
        }
        try (var files = Files.list(folder())) {
            assertEquals(List.of(), files.toList());
        }
    }

    /** Takes the right to create anything in {@code folder}; the result gives it back. */
    private static Runnable readOnly(Path folder) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class);
        if (view == null) {
            assertTrue(folder.toFile().setWritable(false));
            return () -> assertTrue(folder.toFile().setWritable(true));
        }
        List<AclEntry> before = view.getAcl();
        List<AclEntry> denied = new ArrayList<>(before);
        denied.addFirst(AclEntry.newBuilder().setType(AclEntryType.DENY).setPrincipal(view.getOwner())
                .setPermissions(AclEntryPermission.ADD_FILE, AclEntryPermission.ADD_SUBDIRECTORY).build());
        view.setAcl(denied);
        return () -> {
            try {
                view.setAcl(before);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        };
    }

    @Test
    void aWriteThatFailsInTheMiddleOfAFrameStopsTheJournalAndNotTheGame() {
        Game g = playing(WorldKind.WILDERNESS);
        PlaytestJournal journal = g.saves.playtest();
        g.world.beaconStage = 0;
        g.faction.quest = new Quest(Quest.Type.INVESTIGATE, null, 1, 600, 5, null, 0, "").bind("a", "b", 1, "c");
        List<String> said = errors(() -> {
            Thread.currentThread().interrupt(); // closes the channel under the next write
            try {
                journal.frame();
            } finally {
                assertTrue(Thread.interrupted());
            }
            everything(g);
        });
        assertEquals(1, said.size(), said::toString);
        assertTrue(journal.stopped());
        assertEquals(1, lines().size(), "what was written stays");

        journal.start(From.RELOAD);
        assertFalse(journal.stopped(), "the next session tries again");
        assertEquals(2, lines().size());
    }

    // ------------------------------------------------------------------
    // Nothing personal, nothing changed, nothing allocated
    // ------------------------------------------------------------------

    @Test
    void noLineHoldsAPathASpaceInAValueOrWhoIsPlaying() {
        for (WorldKind kind : WorldKind.values()) {
            everything(playing(kind));
        }
        List<String> all = lines();
        assertTrue(all.size() > 20, all::toString);
        for (String line : all) {
            assertTrue(LINE.matcher(line).matches(), line);
            assertFalse(line.contains("=unfit"), line);
        }
        String text = String.join("\n", all);
        assertFalse(text.contains(dir.getFileName().toString()), text);
    }

    @Test
    void theJournalLogsNothingAndRegistersNothing() {
        for (WorldKind kind : WorldKind.values()) {
            Game g = world(kind);
            List<String> log = List.copyOf(g.eventLog.all());
            int settlements = g.world.settlements.size();
            g.saves.playtest().start(From.NEW);
            everything(g);
            assertEquals(log, g.eventLog.all());
            assertEquals(settlements, g.world.settlements.size());
        }
    }

    @Test
    void anIdleFrameAllocatesNothing() {
        for (WorldKind kind : WorldKind.values()) {
            Game g = playing(kind);
            PlaytestJournal journal = g.saves.playtest();
            if (kind == WorldKind.CITY) {
                for (int i = 0; i < UrbanMissions.MAX_RECORDS; i++) { // the longest list a world can hold
                    g.world.urban.missions.accept(UrbanMissions.Kind.CLINIC_SUPPLIES, 1_000 + i, 1, 480).status =
                            UrbanMissions.Status.COMPLETED;
                }
            } else {
                g.faction.quest = new Quest(Quest.Type.INVESTIGATE, null, 1, 600, 5, null, 0, "").bind("a", "b", 1, "c");
            }
            journal.frame();
            int written = lines().size();
            ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
            long thread = Thread.currentThread().threadId();
            for (int i = 0; i < 5_000; i++) {
                journal.frame();
            }
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < 5_000; i++) {
                harm(g, HarmSource.COLD, null, 0.001f);
                journal.frame();
            }
            long bytes = (bean.getThreadAllocatedBytes(thread) - before) / 5_000;
            System.out.println("playtest journal, idle frame in the " + kind.label() + ": " + bytes + " bytes");
            assertTrue(bytes <= 64, bytes + " bytes a frame");
            assertEquals(written, lines().size());
            journal.end(Ended.QUIT);
        }
    }
}
