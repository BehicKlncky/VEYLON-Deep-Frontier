package com.veylon;

import com.veylon.PlaytestFormat.Event;
import com.veylon.entity.GameMode;
import com.veylon.entity.HarmSource;
import com.veylon.save.SaveSlots;
import com.veylon.save.SessionSave;
import com.veylon.simulation.TimePreset;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_F5;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_F9;

/**
 * The playtest journal written by play itself (0.9.2 milestone 07): which system writes which line,
 * once and at the right moment, through the frame step and the keys; and that a world played with
 * the journal on ends exactly as the same world played with it off. What the lines look like is
 * {@link PlaytestJournalTest}'s.
 */
class PlaytestSessionTest {

    @TempDir
    Path dir;

    /** Turns the journal on, writing into this test's folder. */
    private Consumer<Game> on() {
        return g -> {
            g.saves.playtest().useFolder(dir.resolve("playtest"), PlaytestJournalFile.CAP);
            g.saves.playtest().permit(true);
            g.saves.playtest().settings().enabled = true;
        };
    }

    private ScriptedPlay play(WorldKind kind) {
        return new ScriptedPlay(kind, dir.resolve("on"), on());
    }

    private List<String> lines() {
        try {
            return Files.readString(dir.resolve("playtest/journal.txt"), StandardCharsets.US_ASCII).lines().skip(1).toList();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** The lines of some events, without their day, time and play. */
    private List<String> lines(Event... events) {
        Set<String> wanted = new TreeSet<>();
        for (Event e : events) {
            wanted.add(PlaytestFormat.id(e));
        }
        List<String> found = new ArrayList<>();
        for (String line : lines()) {
            String event = line.substring(0, line.indexOf(' '));
            if (wanted.contains(event)) {
                found.add(event + line.substring(line.indexOf(' ', line.indexOf(" play=") + 1)));
            }
        }
        return found;
    }

    private static String value(String line, String key) {
        for (String word : line.split(" ")) {
            if (word.startsWith(key + "=")) {
                return word.substring(key.length() + 1);
            }
        }
        return null;
    }

    private static BuildingPlan.Fixture container(BuildingPlan b, int index) {
        return b.fixtures().stream().filter(f -> f.kind() == BuildingPlan.FixtureKind.CONTAINER)
                .skip(index).findFirst().orElseThrow();
    }

    private static Vec3i feet(Game g) {
        return new Vec3i((int) Math.floor(g.player.pos.x), (int) Math.floor(g.player.pos.y + .01f),
                (int) Math.floor(g.player.pos.z));
    }

    // ------------------------------------------------------------------
    // On and off
    // ------------------------------------------------------------------

    @ParameterizedTest
    @EnumSource(WorldKind.class)
    void aWorldPlayedWithTheJournalOnEndsAsItDoesWithItOff(WorldKind kind) {
        ScriptedPlay written = play(kind).perform();
        ScriptedPlay off = new ScriptedPlay(kind, dir.resolve("off"),
                g -> g.saves.playtest().useFolder(dir.resolve("nothing"), PlaytestJournalFile.CAP)).perform();

        assertTrue(lines().size() > 20, "a journal was written: " + lines().size());
        assertFalse(Files.exists(dir.resolve("nothing")), "and none by the other");
        assertEquals(written.trace, off.trace, "every frame's needs, wounds and place are the same");
        assertEquals(written.kept.size(), off.kept.size());
        for (int i = 0; i < off.kept.size(); i++) {
            // First what a save shows late or never, because F9 seeds the world anew.
            assertEquals(off.unsaved.get(i), written.unsaved.get(i),
                    "the random streams, the chunks and the settlements at station " + i);
            assertArrayEquals(off.kept.get(i), written.kept.get(i), "the save at station " + i);
        }
        assertEquals(off.g.eventLog.all(), written.g.eventLog.all(), "the log says nothing of it");
        for (HarmSource source : HarmSource.values()) {
            assertTrue(off.g.player.harm.of(source) >= written.g.player.harm.of(source),
                    "the sums run on without a journal to take them: " + source);
        }
        // And both go on alike from here.
        written.play(5);
        off.play(5);
        assertEquals(ScriptedPlay.unsaved(off.g), ScriptedPlay.unsaved(written.g));
        assertArrayEquals(SessionSave.bytes(off.g, dir.resolve("a.sav")), SessionSave.bytes(written.g, dir.resolve("b.sav")));
    }

    @ParameterizedTest
    @EnumSource(WorldKind.class)
    void oneScriptedSessionWritesEveryEventOfItsWorld(WorldKind kind) {
        ScriptedPlay s = play(kind).perform();
        assertTrue(s.g.switchGameMode(GameMode.CREATIVE));
        s.play(1);
        s.g.frontend.returnToTitle();

        EnumSet<Event> expected = EnumSet.allOf(Event.class);
        expected.removeAll(kind == WorldKind.CITY ? EnumSet.of(Event.BEACON, Event.REQUEST)
                : EnumSet.of(Event.CLAIM, Event.MISSION, Event.RELAY));
        EnumSet<Event> found = EnumSet.noneOf(Event.class);
        for (String line : lines()) {
            for (Event e : Event.values()) {
                if (line.startsWith(PlaytestFormat.id(e) + " ")) {
                    found.add(e);
                }
            }
            assertFalse(line.contains("unfit") || line.contains("Someone"), line);
        }
        assertEquals(expected, found);

        List<String> bounds = lines(Event.START, Event.END);
        assertEquals(List.of("new", "load", "reload", "title"),
                bounds.stream().map(l -> value(l, l.startsWith("start") ? "from" : "reason")).toList());
        List<String> causes = lines(Event.DEATH).stream().map(l -> value(l, "cause")).toList();
        assertEquals(2, causes.size(), causes::toString);
        assertEquals("fall", causes.getFirst());
        assertTrue(Set.of("starvation", "dehydration", "bleeding").contains(causes.getLast()), causes::toString);
        assertEquals(2, lines(Event.RESPAWN).size());
        Set<String> sources = new TreeSet<>(lines(Event.DAMAGE).stream().map(l -> value(l, "source")).toList());
        assertTrue(sources.containsAll(kind == WorldKind.CITY ? Set.of("fall", "veilbound") : Set.of("fall", "ashwolf", "blast")),
                sources::toString);
        List<String> saves = lines(Event.SAVE).stream().map(l -> value(l, "trigger")).toList();
        assertEquals(kind == WorldKind.CITY ? List.of("claim", "wake", "manual") : List.of("wake", "manual"), saves);
        assertEquals(List.of("mode mode=creative marked=true"), lines(Event.MODE));
    }

    // ------------------------------------------------------------------
    // Containers
    // ------------------------------------------------------------------

    @Test
    void aSearchIsWrittenOnceAcrossAnInterruptionAndAReload() {
        ScriptedPlay s = play(WorldKind.CITY);
        Game g = s.g;
        BuildingPlan.Fixture cupboard = container(RefugeWorldArena.neighbour(g), 0);
        Vec3i at = cupboard.position();
        SurvivorWorldArena.standAt(g, cupboard.target());
        assertTrue(g.openCrateAt(at));
        s.play(0.5f);
        s.press(GLFW_KEY_ESCAPE);
        assertEquals(List.of(), lines(Event.CONTAINER), "an interrupted search has found nothing yet");
        s.press(GLFW_KEY_F5);
        s.press(GLFW_KEY_F9);
        assertTrue(g.openCrateAt(at));
        assertTrue(g.crateSearching(), "and is taken up again after the load");
        for (int i = 0; i < 400 && g.crateSearching(); i++) {
            s.frame();
        }
        s.press(GLFW_KEY_ESCAPE);
        assertTrue(g.openCrateAt(at), "opened again");
        s.play(1);
        s.press(GLFW_KEY_ESCAPE);
        s.press(GLFW_KEY_F5);
        s.press(GLFW_KEY_F9);
        assertTrue(g.openCrateAt(at));
        s.play(1);
        List<String> found = lines(Event.CONTAINER);
        assertEquals(1, found.size(), found::toString);
        assertTrue(found.getFirst().startsWith("container how=searched kind="), found::toString);
        assertTrue(found.getFirst().endsWith(" at=" + at.x() + "," + at.y() + "," + at.z()), found::toString);
        assertEquals("apartment", value(found.getFirst(), "building"));
        assertEquals("abandoned", value(found.getFirst(), "owner"));
    }

    @Test
    void takingAnUnsearchedContainerApartIsWrittenAndASearchedOneIsNot() {
        ScriptedPlay s = play(WorldKind.CITY);
        Game g = s.g;
        BuildingPlan house = RefugeWorldArena.neighbour(g);
        BuildingPlan.Fixture first = RefugeWorldArena.piece(house, 0, BlockType.CABINET);
        SurvivorWorldArena.standAt(g, first.target());
        assertTrue(g.completePlayerBlockBreak(first.position()), "broken up: " + g.eventLog.recent(1));
        List<String> found = lines(Event.CONTAINER);
        assertEquals(1, found.size(), found::toString);
        assertTrue(found.getFirst().startsWith("container how=salvaged kind=") && found.getFirst().contains(" block=cabinet "),
                found::toString);

        BuildingPlan.Fixture second = RefugeWorldArena.piece(house, 1, BlockType.CABINET);
        SurvivorWorldArena.standAt(g, second.target());
        assertTrue(g.openCrateAt(second.position()));
        for (int i = 0; i < 400 && g.crateSearching(); i++) {
            s.frame();
        }
        g.closeScreens();
        assertTrue(g.completePlayerBlockBreak(second.position()));
        assertEquals(List.of("salvaged", "searched"),
                lines(Event.CONTAINER).stream().map(l -> value(l, "how")).toList(), "one line for each container");
    }

    @Test
    void thePlayersOwnStorageIsNoSearch() {
        ScriptedPlay s = play(WorldKind.CITY);
        Game g = s.g;
        Vec3i feet = feet(g);
        Vec3i own = feet.offset(1, 0, 0);
        g.world.setBlock(own.x(), own.y(), own.z(), BlockType.CRATE, true);
        assertTrue(g.openCrateAt(own));
        s.play(1);
        s.press(GLFW_KEY_ESCAPE);
        assertTrue(g.completePlayerBlockBreak(own));
        assertEquals(List.of(), lines(Event.CONTAINER));
    }

    @Test
    void aWildernessCrateIsWrittenAtEveryOpeningWithWhoPutItThere() {
        ScriptedPlay s = play(WorldKind.WILDERNESS);
        Game g = s.g;
        Vec3i feet = feet(g), own = feet.offset(1, 0, 0), given = feet.offset(-1, 0, 0);
        g.world.setBlock(own.x(), own.y(), own.z(), BlockType.CRATE, true);
        g.world.setBlock(given.x(), given.y(), given.z(), BlockType.CRATE, false);
        assertFalse(g.openCrateAt(feet), "nothing to open");
        for (Vec3i p : List.of(own, given, given)) {
            assertTrue(g.openCrateAt(p));
            s.press(GLFW_KEY_ESCAPE);
        }
        assertEquals(List.of("true", "false", "false"),
                lines(Event.CONTAINER).stream().map(l -> value(l, "changed")).toList());
        assertTrue(lines(Event.CONTAINER).getFirst().startsWith("container how=opened kind=crate "));
    }

    // ------------------------------------------------------------------
    // Mornings and nights
    // ------------------------------------------------------------------

    @Test
    void aMorningComesByPlayBySleepAndByACreativeJump() {
        ScriptedPlay s = play(WorldKind.WILDERNESS);
        Game g = s.g;
        g.time.totalMinutes = 1440 + 359;
        s.play(1);
        assertEquals(1, lines(Event.MORNING).size(), "played into it");
        assertEquals("2", value(lines().stream().filter(l -> l.startsWith("morning")).toList().getLast(), "day"));

        // Asleep from the third evening until well past six, because the sleeper only rests when it is light.
        g.entities.creatures.clear();
        g.time.totalMinutes = 2 * 1440 + 5 * 60;
        s.play(0.2f);
        g.player.fatigue = 90;
        g.startSleep(false);
        assertTrue(g.sleeping, () -> "asleep: " + g.eventLog.recent(2));
        for (int i = 0; i < 2_000 && g.sleeping; i++) {
            s.frame();
        }
        assertFalse(g.sleeping);
        assertEquals(2, lines(Event.MORNING).size(), "slept through it: " + g.time.hourF());

        assertTrue(g.switchGameMode(GameMode.CREATIVE));
        g.creativeControls.setTime(TimePreset.NOON);
        s.play(0.2f);
        g.creativeControls.setTime(TimePreset.NOON);
        s.play(0.2f);
        assertEquals(3, lines(Event.MORNING).size(), () -> "jumped over it: " + lines(Event.MORNING));
        assertEquals("100", value(lines(Event.MORNING).getLast(), "food"));
    }

    @Test
    void aNightEndsWithTheReasonTheSleeperWoke() {
        ScriptedPlay s = play(WorldKind.WILDERNESS);
        Game g = s.g;
        g.entities.creatures.clear();
        g.time.advanceToNextHour(22);
        g.startSleep(true);
        s.play(0.5f);
        s.press(GLFW_KEY_ESCAPE);
        assertFalse(g.sleeping);
        // Struck, then set alight, while asleep.
        for (HarmSource source : List.of(HarmSource.ASHWOLF, HarmSource.FIRE)) {
            g.entities.creatures.clear();
            g.startSleep(false);
            assertTrue(g.sleeping, () -> source + ": " + g.eventLog.recent(1));
            s.play(0.2f);
            if (source == HarmSource.FIRE) {
                g.combustion.ignite(g, g.player, com.veylon.entity.CombustionSource.DIRECT_HIT, 1, false, 0,
                        g.player.pos.x, g.player.pos.y + 1, g.player.pos.z);
            } else {
                g.player.hurtPhysical(g, 6, false, source);
            }
            s.play(0.2f);
            assertFalse(g.sleeping);
            g.combustion.clear(g.player);
            s.play(1);
        }
        // And one that kills them.
        g.entities.creatures.clear();
        g.startSleep(false);
        assertTrue(g.sleeping);
        s.play(0.2f);
        g.player.health = 0.01f;
        g.player.thirst = 0;
        g.player.hunger = 0;
        s.play(0.2f);
        assertEquals(Game.AppState.DEATH, g.appState);
        assertEquals(List.of("early", "attacked", "fire", "death"),
                lines(Event.WAKE).stream().map(l -> value(l, "reason")).toList());
        assertEquals(4, lines(Event.SLEEP).size());
        assertEquals("true", value(lines(Event.SLEEP).getFirst(), "bed"));
        assertEquals("none", value(lines(Event.SLEEP).getFirst(), "refuge"));
    }

    // ------------------------------------------------------------------
    // Refuges
    // ------------------------------------------------------------------

    @Test
    void aClaimAMoveOfHomeAndAGiveUpAreWrittenAndTheStarterRefugeIsNot() {
        ScriptedPlay s = play(WorldKind.CITY);
        Game g = s.g;
        assertEquals(1, g.world.urban.refuges.size(), "the starter refuge is the city's, not a choice");
        BuildingPlan house = RefugeWorldArena.neighbour(g);
        BuildingPlan.Fixture one = RefugeWorldArena.fixture(house, 1, f -> f.block() == BlockType.CAMP_BED);
        BuildingPlan.Fixture two = RefugeWorldArena.fixture(house, 2, f -> f.block() == BlockType.CAMP_BED);
        for (BuildingPlan.Fixture bed : List.of(one, two)) {
            SurvivorWorldArena.standAt(g, bed.target());
            g.player.crouching = true;
            SurvivorWorldArena.pressF(g, bed.position());
        }
        SurvivorWorldArena.standAt(g, one.target());
        g.player.crouching = false;
        g.refuges.atBed(one.position()); // home again
        g.refuges.atBed(one.position()); // it is already
        g.player.crouching = true;
        g.refuges.atBed(one.position());
        assertEquals(3, lines(Event.CLAIM).size(), "the first press only asks");
        g.refuges.atBed(one.position());
        List<String> claims = lines(Event.CLAIM);
        assertEquals(List.of("claimed 1 2", "claimed 2 3", "home 1 3", "released 1 2"), claims.stream()
                .map(l -> value(l, "action") + " " + value(l, "floor") + " " + value(l, "claims")).toList());
        assertTrue(claims.stream().allMatch(l -> "apartment".equals(value(l, "building"))), claims::toString);
    }

    // ------------------------------------------------------------------
    // Session boundaries
    // ------------------------------------------------------------------

    @Test
    void f9EndsTheSessionAndBeginsAnotherAndTheGameThatProvesTheSaveWritesNothing() {
        ScriptedPlay s = play(WorldKind.WILDERNESS);
        s.press(GLFW_KEY_F5);
        s.play(2);
        int before = lines().size();
        s.press(GLFW_KEY_F9);
        List<String> added = lines().subList(before, lines().size());
        assertEquals(2, added.size(), added::toString);
        assertTrue(added.get(0).startsWith("end ") && added.get(0).contains(" reason=load "), added::toString);
        assertEquals("2", value(added.get(0), "unsaved"), "what the load took back");
        assertTrue(added.get(1).startsWith("start ") && added.get(1).contains(" from=reload "), added::toString);
        assertTrue(Integer.parseInt(value(added.get(1), "play")) < Integer.parseInt(value(added.get(0), "play")),
                "the play time is the save's again");
        assertNotEquals(value(added.get(0), "session"), value(added.get(1), "session"));
    }

    @Test
    void playSinceAFailedAutosaveIsNotTakenForSavedPlay() throws IOException {
        ScriptedPlay s = play(WorldKind.WILDERNESS);
        s.press(GLFW_KEY_F5);
        s.play(3);
        Path taken = Files.writeString(dir.resolve("taken"), "a file where the slots' folder should be");
        s.g.saves.useSlots(new SaveSlots(taken.resolve("saves")));
        s.g.saves.autosave().stageElapsed(s.g.saves.autosave().settings().intervalSeconds());
        s.play(3);
        assertEquals("save trigger=timer ok=false", lines(Event.SAVE).getLast().replaceAll(" ms=.*", ""));
        s.g.frontend.returnToTitle();
        assertEquals("6", value(lines(Event.END).getLast(), "unsaved"), "counted from F5");
    }

    @Test
    void aRefusedF9WritesNothing() throws IOException {
        ScriptedPlay s = play(WorldKind.WILDERNESS);
        Path slot = s.g.saves.slots().current(1);
        byte[] bytes = Files.readAllBytes(slot);
        bytes[bytes.length - 1] ^= 1;
        Files.write(slot, bytes);
        List<String> before = lines();
        s.press(GLFW_KEY_F9);
        assertEquals(before, lines(), "a damaged save");
        Files.delete(slot);
        s.press(GLFW_KEY_F9);
        assertEquals(before, lines(), "an empty slot");
        assertTrue(s.g.saves.playtest().writing(), "the live world's session goes on");
    }

    @Test
    void aWorldFromTheTitleIsJournaledFromItsStartToItsReturn() {
        SaveSlots slots = new SaveSlots(dir.resolve("saves"));
        Game g = new Game();
        g.saves.useSlots(slots);
        on().accept(g);
        g.newWorld(ScriptedPlay.SEED, true, WorldKind.WILDERNESS);
        assertFalse(g.saves.playtest().writing(), "a world nobody started in a slot, such as a scene's");
        g.saves.startIn(3);
        g.appState = Game.AppState.PLAYING;
        g.frontend.applyReturnPrompt(com.veylon.ui.ReturnToTitlePrompt.Action.SAVE_AND_RETURN);
        assertEquals(Game.AppState.TITLE, g.appState);
        assertFalse(g.saves.playtest().writing());
        assertTrue(g.saves.load(3).loaded());
        g.frontend.returnToTitle();
        g.frontend.returnToTitle();
        assertEquals(List.of("start new 3", "save return true", "end title 0", "start load 3", "end title 0"),
                lines().stream().map(l -> switch (l.substring(0, l.indexOf(' '))) {
                    case "start" -> "start " + value(l, "from") + " " + value(l, "slot");
                    case "save" -> "save " + value(l, "trigger") + " " + value(l, "ok");
                    default -> "end " + value(l, "reason") + " " + value(l, "unsaved");
                }).toList());
    }
}
