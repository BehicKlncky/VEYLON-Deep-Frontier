package com.veylon;

import com.veylon.PlaytestFormat.BeaconStage;
import com.veylon.PlaytestFormat.Claimed;
import com.veylon.PlaytestFormat.Ended;
import com.veylon.PlaytestFormat.Event;
import com.veylon.PlaytestFormat.From;
import com.veylon.PlaytestFormat.How;
import com.veylon.PlaytestFormat.Key;
import com.veylon.PlaytestFormat.Line;
import com.veylon.PlaytestFormat.MissionStatus;
import com.veylon.PlaytestFormat.Refuge;
import com.veylon.PlaytestFormat.RelayStage;
import com.veylon.PlaytestFormat.SaveTrigger;
import com.veylon.PlaytestFormat.Woke;
import com.veylon.ai.Quest;
import com.veylon.entity.GameMode;
import com.veylon.entity.HarmSource;
import com.veylon.entity.HarmTally;
import com.veylon.entity.Player;
import com.veylon.item.ItemStack;
import com.veylon.item.ItemType;
import com.veylon.save.PlaytestSettings;
import com.veylon.save.SaveStamp;
import com.veylon.settlement.NpcArchetype;
import com.veylon.simulation.TimeConstants;
import com.veylon.util.AppPaths;
import com.veylon.util.Vec3i;
import com.veylon.world.BlockType;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.CommsComponents;
import com.veylon.world.urban.LootTables;
import com.veylon.world.urban.UrbanContainers;
import com.veylon.world.urban.UrbanDistrict;
import com.veylon.world.urban.UrbanMissions;

import java.io.IOException;
import java.nio.file.Path;
import java.time.InstantSource;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The playtest journal (0.9.2 milestone 07): a plain-text record of how a world plays, which a
 * tester can read and send, in {@code playtest/journal.txt} of the data directory. The player turns
 * it on in the options; until then neither the file nor its folder exists. {@link PlaytestFormat}
 * has the words. It is not the city map's journal.
 *
 * <p>A session runs from {@link #start} to {@link #end}, one world played by one process. In between
 * the systems call the event methods with what they already hold, and {@link #frame} compares the
 * facts that have too many writers to follow one by one: the relay, the missions, the beacon, the
 * request in hand, the mode, the area and the morning. Every method returns at once while no session
 * is open.
 *
 * <p>Like {@link Autosave} there is one for each {@link Game} and it is inert until permitted:
 * {@link AutomatedRunDriver} permits it for a player's session and, only when
 * {@code VEYLON_JOURNAL=on} asks, for an automated one. A game that was never run writes nothing,
 * and neither does the one a load proves a save in.
 *
 * <p>The journal reads the game and never changes it: it draws no random number, logs nothing (the
 * event log is saved), asks for no settlement or site that asking would register, and builds no
 * chunk. The one thing it writes back is {@link HarmTally#clear}, which exists for it. A failure
 * stops it until the next session with one line on the console and never reaches the frame.
 */
public final class PlaytestJournal {

    /** The journal's folder in the data directory. */
    static final String FOLDER = "playtest";
    /** The hour a day's needs are written: after an ordinary night's wake at 05:30. */
    static final int MORNING_HOUR = 6;
    /** Sums that would be written as 0.0 are left out. */
    private static final float LEAST_HARM = 0.05f;

    private final Game game;
    private PlaytestSettings settings = new PlaytestSettings();
    private boolean permitted;
    private Path folder = AppPaths.dataDirectory().resolve(FOLDER);
    private long cap = PlaytestJournalFile.CAP;
    private InstantSource clock = InstantSource.system();

    /** The open session's file, or null while no session is open. */
    private PlaytestJournalFile file;
    /** Whether the journal should be writing and cannot. */
    private boolean stopped;
    private int sessions;
    private String session;

    // What the open session last wrote, which the next frame is compared with.
    /** The district or biome the tally's harm was taken in; null in an unplanned part of a city. */
    private Enum<?> area;
    private long mornings;
    private GameMode mode;
    private boolean marked;
    /** {@link RelayStage} bits. */
    private int relay;
    /** The live view of a city's missions, and each one's status as written. */
    private List<UrbanMissions.Mission> missions = List.of();
    private final UrbanMissions.Status[] missionStatus = new UrbanMissions.Status[UrbanMissions.MAX_RECORDS];
    private int beacon;
    private Quest request;
    private Quest.Status requestStatus;
    /** A death was written and no respawn since. */
    private boolean dead;
    /** The clock when the open sleep began, or negative. */
    private double asleepSince = -1;

    PlaytestJournal(Game game) {
        this.game = game;
    }

    // ------------------------------------------------------------------
    // Permission and the player's choice
    // ------------------------------------------------------------------

    /**
     * Called once when the game starts: reads the player's choice and decides whether this process
     * may write a journal at all.
     *
     * @param automated whether any {@code VEYLON_*} scene, capture, route or smoke run drives it
     * @param override  {@code VEYLON_JOURNAL}: "on" turns the journal on for this process whatever
     *                  the player chose, "off" forbids it, null follows {@code automated}
     */
    void startSession(boolean automated, String override) {
        settings = PlaytestSettings.loadOrDefaults();
        permitted = permitted(automated, override);
        if (permitted && override != null && !override.isBlank()) {
            settings.enabled = true;
        }
        if (automated) {
            System.out.println("[playtest] automated session: journal " + (permitted ? "on"
                    : "off (VEYLON_JOURNAL=on turns it on)"));
        }
    }

    /** A player's session may write; an automated one only when {@code VEYLON_JOURNAL=on} asks. */
    static boolean permitted(boolean automated, String override) {
        if (override == null || override.isBlank()) {
            return !automated;
        }
        return switch (override.trim().toLowerCase(Locale.ROOT)) {
            case "on" -> true;
            case "off" -> false;
            default -> throw new IllegalArgumentException("VEYLON_JOURNAL must be on or off: " + override);
        };
    }

    /** The explicit switch for a test or a scene: whether this process may write a journal. */
    void permit(boolean permitted) {
        this.permitted = permitted;
    }

    public boolean permitted() {
        return permitted;
    }

    /** Points the journal at another folder, with files of at most {@code cap} bytes. */
    void useFolder(Path folder, long cap) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.cap = cap;
    }

    /** A test's wall clock. */
    void useClock(InstantSource clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** The choice the options screen edits. An edit does nothing until {@link #apply}. */
    public PlaytestSettings settings() {
        return settings;
    }

    /** Whether a session is open and being written. */
    public boolean writing() {
        return file != null;
    }

    /** Whether the journal is on but could not be written, and so has stopped. */
    public boolean stopped() {
        return stopped;
    }

    /**
     * Puts the edited choice into effect. Turned off, it ends the open session. Turned on, it begins
     * one if a world of the player's is live, and otherwise makes the file ready, so a folder that
     * cannot be written shows now and not after an evening of play.
     *
     * @return false when the journal is on and cannot be written here
     */
    public boolean apply() {
        if (!settings.enabled) {
            end(Ended.DISABLED);
            stopped = false;
            return true;
        }
        if (!permitted || writing()) {
            return true;
        }
        if (game.world != null && game.saves.bound()) {
            start(From.ENABLED);
            return !stopped;
        }
        stopped = false;
        try (PlaytestJournalFile ready = new PlaytestJournalFile(folder, cap)) {
            ready.open();
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
        return !stopped;
    }

    // ------------------------------------------------------------------
    // The session
    // ------------------------------------------------------------------

    /**
     * The live world is played from here on: called once it is complete, with its clock, player, mode
     * and play time restored. What it already holds becomes the state later frames are compared with,
     * so a load writes none of its past.
     */
    void start(From from) {
        release();
        if (!permitted || !settings.enabled || game.world == null || game.player == null) {
            return;
        }
        stopped = false;
        file = new PlaytestJournalFile(folder, cap);
        try {
            sessions++;
            session = PlaytestFormat.utc(clock.instant()).replace("-", "").replace(":", "") + "-" + sessions;
            area = areaUnderfoot();
            mornings = mornings();
            mode = game.gameMode();
            marked = game.creativeMarked();
            beacon = game.world.beaconStage;
            request = game.faction.quest;
            requestStatus = request == null ? null : request.status;
            if (city()) {
                relay = relayStages(game.world.urban.missions.comms);
                missions = game.world.urban.missions.missions();
                for (int i = 0; i < missions.size() && i < missionStatus.length; i++) {
                    missionStatus[i] = missions.get(i).status;
                }
            }
            game.player.harm.clear();
            append(startLine(from), true);
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
    }

    /** The world is about to be let go; called while it can still be read. */
    void end(Ended reason) {
        end(reason, null);
    }

    /** An exception is ending the game. Only its class is written: a message may hold a path. */
    void crashed(Throwable error) {
        end(Ended.CRASH, error.getClass().getSimpleName());
    }

    private void end(Ended reason, String error) {
        if (!writing()) {
            return;
        }
        flushHarm();
        write(() -> {
            Line line = line(Event.END).with(Key.SESSION, session)
                    .with(Key.UTC, PlaytestFormat.utc(clock.instant())).with(Key.REASON, reason);
            if (error != null) {
                line.with(Key.ERROR, error);
            }
            return line.with(Key.UNSAVED, (long) game.saves.autosave().secondsSinceSave());
        });
        release();
    }

    /** Closes the file and forgets the world, so nothing of it is kept alive. */
    private void release() {
        PlaytestJournalFile open = file;
        file = null;
        area = null;
        mode = null;
        relay = 0;
        missions = List.of();
        Arrays.fill(missionStatus, null);
        request = null;
        requestStatus = null;
        dead = false;
        asleepSince = -1;
        if (open != null) {
            try {
                open.close();
            } catch (IOException e) {
                report(e);
            }
        }
    }

    private void fail(Exception e) {
        release();
        report(e);
    }

    private void report(Exception e) {
        if (!stopped) {
            System.err.println("[playtest] the journal could not be written and has stopped: " + e);
        }
        stopped = true;
    }

    // ------------------------------------------------------------------
    // The frame
    // ------------------------------------------------------------------

    /**
     * The end of a frame: writes what became true since the last one. It runs on paused frames and
     * behind the end cards too, because the tick that completes the objective is also the one that
     * stops the simulation. A frame with nothing to write allocates nothing.
     */
    void frame() {
        if (!writing() || game.world == null || game.player == null) {
            return;
        }
        try {
            compareArea();
            compareMode();
            compareMorning();
            if (city()) {
                compareRelay(game.world.urban.missions.comms);
                compareMissions();
            } else {
                compareBeacon();
                compareRequest();
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /** Harm belongs to the area it was taken in, so its sums are written on the way out. */
    private void compareArea() {
        Enum<?> now = area();
        if (now != area) {
            flushHarm();
            area = now;
        }
    }

    private void compareMode() {
        if (game.gameMode() != mode || game.creativeMarked() != marked) {
            flushHarm();
            GameMode now = game.gameMode();
            boolean nowMarked = game.creativeMarked();
            write(() -> line(Event.MODE).with(Key.MODE, now.id).with(Key.MARKED, nowMarked));
            mode = now;
            marked = nowMarked;
        }
    }

    /** One line however many mornings were slept or skipped through. */
    private void compareMorning() {
        long now = mornings();
        if (now <= mornings) {
            return;
        }
        mornings = now;
        flushHarm();
        write(() -> {
            Player p = game.player;
            return line(Event.MORNING).with(Key.AREA, areaId(area())).with(Key.PLACE, p.place)
                    .with(Key.HEALTH, whole(p.health)).with(Key.FOOD, whole(p.hunger))
                    .with(Key.WATER, whole(p.thirst)).with(Key.FATIGUE, whole(p.fatigue))
                    .with(Key.PACK_FOOD, packFood(p)).with(Key.PACK_WATER, p.inventory.count(ItemType.WATERSKIN_CLEAN));
        });
    }

    /** The mornings the clock has passed since day 1. */
    private long mornings() {
        return (long) Math.floor((game.time.totalMinutes - MORNING_HOUR * TimeConstants.MINUTES_PER_HOUR)
                / TimeConstants.MINUTES_PER_DAY);
    }

    private void compareRelay(UrbanMissions.Comms comms) {
        int now = relayStages(comms);
        if ((now & ~relay) == 0) {
            return;
        }
        for (RelayStage stage : RelayStage.values()) {
            if ((now & ~relay & stage.bit) != 0) {
                write(() -> {
                    Line line = line(Event.RELAY).with(Key.STAGE, stage);
                    return switch (stage) {
                        case PART_TRANSMITTER, PART_CELLS, PART_ANTENNA -> line.with(Key.PARTS, comms.partsRecovered());
                        default -> line;
                    };
                });
                relay |= stage.bit;
            }
        }
    }

    /** The objective's facts as {@link RelayStage} bits; a fitted part counts as recovered. */
    private static int relayStages(UrbanMissions.Comms c) {
        boolean antenna = (c.installed & UrbanMissions.RELAY_ANTENNA) != 0;
        boolean cells = (c.installed & UrbanMissions.RELAY_CELLS) != 0;
        return bit(RelayStage.RUMOURED, c.rumoured) | bit(RelayStage.FOUND, c.relayFound)
                | bit(RelayStage.PART_TRANSMITTER, c.radioBuilt || has(c, CommsComponents.Kind.TRANSMITTER))
                | bit(RelayStage.PART_CELLS, cells || has(c, CommsComponents.Kind.CELLS))
                | bit(RelayStage.PART_ANTENNA, antenna || has(c, CommsComponents.Kind.ANTENNA))
                | bit(RelayStage.CODES_STRONGHOLD, c.codes == UrbanMissions.CODES_STRONGHOLD)
                | bit(RelayStage.CODES_REFUGE, c.codes == UrbanMissions.CODES_REFUGE)
                | bit(RelayStage.FITTED_ANTENNA, antenna) | bit(RelayStage.FITTED_CELLS, cells)
                | bit(RelayStage.RADIO_BUILT, c.radioBuilt) | bit(RelayStage.BROADCAST_STARTED, c.broadcast > 0)
                | bit(RelayStage.COMPLETE, c.complete);
    }

    private static boolean has(UrbanMissions.Comms comms, CommsComponents.Kind part) {
        return (comms.recovered & part.bit) != 0;
    }

    private static int bit(RelayStage stage, boolean reached) {
        return reached ? stage.bit : 0;
    }

    /** Mission records are only ever added, so each keeps its place in the list. */
    private void compareMissions() {
        for (int i = 0; i < missions.size() && i < missionStatus.length; i++) {
            UrbanMissions.Mission mission = missions.get(i);
            if (mission.status != missionStatus[i]) {
                missionStatus[i] = mission.status;
                writeMission(mission);
            }
        }
    }

    private void writeMission(UrbanMissions.Mission mission) {
        write(() -> {
            Line line = line(Event.MISSION).with(Key.KIND, mission.kind).with(Key.STATUS, switch (mission.status) {
                case ACTIVE -> MissionStatus.ACCEPTED;
                case READY -> MissionStatus.READY;
                case COMPLETED -> MissionStatus.COMPLETED;
                case FAILED -> MissionStatus.FAILED;
            });
            return mission.status == UrbanMissions.Status.FAILED ? line.with(Key.REASON, mission.failure) : line;
        });
    }

    private void compareBeacon() {
        int now = game.world.beaconStage;
        if (now != beacon) {
            write(() -> line(Event.BEACON).with(Key.STAGE, now < 0 ? BeaconStage.DISMANTLED : beaconStage(now)));
            beacon = now;
        }
    }

    private static BeaconStage beaconStage(int stage) {
        return stage < 0 ? null : BeaconStage.values()[Math.min(stage, BeaconStage.LIT.ordinal())];
    }

    /** The faction forgets a request in the call that settles it, so the last one is looked at again. */
    private void compareRequest() {
        Quest now = game.faction.quest;
        if (request != null && request.status != requestStatus) {
            writeRequest(request);
        }
        if (now != request && now != null) {
            writeRequest(now);
        }
        if (!writing()) {
            return; // a failure has just let the world go
        }
        request = now;
        requestStatus = now == null ? null : now.status;
    }

    private void writeRequest(Quest quest) {
        write(() -> line(Event.REQUEST).with(Key.KIND, quest.type).with(Key.STATUS, quest.status));
    }

    // ------------------------------------------------------------------
    // The events
    // ------------------------------------------------------------------

    /**
     * The player died; called before anything of the death is cleared. A player who could not be
     * woken dies again without having lived, which is not another death.
     */
    void died() {
        if (!writing() || dead) {
            return;
        }
        flushHarm();
        woke(Woke.DEATH);
        write(() -> {
            Player p = game.player;
            Line line = line(Event.DEATH).with(Key.CAUSE, p.harm.fatal().id);
            if (p.harm.fatalRole() != null) {
                line.with(Key.BY, p.harm.fatalRole().id);
            }
            return feet(line.with(Key.AREA, areaId(area())).with(Key.PLACE, p.place))
                    .with(Key.FOOD, whole(p.hunger)).with(Key.WATER, whole(p.thirst));
        });
        dead = true;
    }

    /** The player lives again and stands where they woke. */
    void respawned() {
        if (!writing() || !dead) {
            return;
        }
        dead = false;
        write(() -> {
            area = areaUnderfoot();
            return feet(line(Event.RESPAWN).with(Key.AREA, areaId(area)));
        });
    }

    /**
     * A city container gave up its contents to a finished search, or to being taken apart before one.
     *
     * @param kind     the loot question its contents were rolled from
     * @param building the family of the building it stands in
     * @param found    whether it held anything
     * @param district the container's district, or null where nothing is planned
     */
    void container(How how, LootTables.Table kind, BlockType block, BuildingPlan.Family building,
                   UrbanContainers.Owner owner, boolean found, UrbanDistrict district, Vec3i at) {
        write(() -> line(Event.CONTAINER).with(Key.HOW, how).with(Key.KIND, kind).with(Key.BLOCK, block)
                .with(Key.BUILDING, building).with(Key.OWNER, owner).with(Key.RESULT, found ? "found" : "empty")
                .with(Key.AREA, areaId(district)).at(at.x(), at.y(), at.z()));
    }

    /**
     * A wilderness container was opened, for the first time or again.
     *
     * @param changed whether its block was placed after the world was made
     */
    void opened(BlockType block, boolean changed, Vec3i at) {
        write(() -> line(Event.CONTAINER).with(Key.HOW, How.OPENED).with(Key.KIND, block).with(Key.CHANGED, changed)
                .with(Key.AREA, areaId(area())).at(at.x(), at.y(), at.z()));
    }

    /** The player lay down, past every refusal. */
    void slept(boolean campBed, float quality, Refuge refuge) {
        if (!writing()) {
            return;
        }
        flushHarm();
        write(() -> line(Event.SLEEP).with(Key.BED, campBed).with(Key.QUALITY, quality, 2).with(Key.REFUGE, refuge)
                .with(Key.AREA, areaId(area())));
        asleepSince = game.time.totalMinutes;
    }

    /** The sleep ended; nothing while no sleep is open. */
    void woke(Woke reason) {
        if (asleepSince < 0) {
            return;
        }
        double minutes = game.time.totalMinutes - asleepSince;
        asleepSince = -1;
        write(() -> line(Event.WAKE).with(Key.REASON, reason).with(Key.MINUTES, (long) minutes)
                .with(Key.FATIGUE, whole(game.player.fatigue)));
    }

    /**
     * The player claimed a refuge, gave one up or made one home.
     *
     * @param claims the refuges held afterwards
     */
    void refuge(Claimed action, BuildingPlan.Family building, int floor, int claims, Vec3i at) {
        write(() -> line(Event.CLAIM).with(Key.ACTION, action).with(Key.BUILDING, building).with(Key.FLOOR, floor)
                .with(Key.CLAIMS, claims).with(Key.AREA, areaId(area())).at(at.x(), at.y(), at.z()));
    }

    /** A save was tried; the first save of a new world is part of its start and not an event. */
    void saved(SaveTrigger trigger, boolean ok, double millis) {
        if (!writing()) {
            return;
        }
        flushHarm();
        write(() -> line(Event.SAVE).with(Key.TRIGGER, trigger).with(Key.OK, ok).with(Key.MS, Math.round(millis)));
    }

    // ------------------------------------------------------------------
    // Lines
    // ------------------------------------------------------------------

    /**
     * Writes one line for every source that took health since the last time and starts the sums
     * again. People have a line for each role and one without for blows nobody named.
     */
    private void flushHarm() {
        if (!writing() || game.player == null) {
            return;
        }
        HarmTally harm = game.player.harm;
        for (HarmSource source : HarmSource.values()) {
            float left = harm.of(source);
            if (left < LEAST_HARM) {
                continue;
            }
            if (source == HarmSource.PEOPLE) {
                for (NpcArchetype role : NpcArchetype.values()) {
                    float part = harm.of(role);
                    if (part >= LEAST_HARM) {
                        writeHarm(source, role, part);
                        left -= part;
                    }
                }
            }
            if (left >= LEAST_HARM) {
                writeHarm(source, null, left);
            }
        }
        harm.clear();
    }

    private void writeHarm(HarmSource source, NpcArchetype role, float amount) {
        write(() -> {
            Line line = line(Event.DAMAGE).with(Key.SOURCE, source.id);
            if (role != null) {
                line.with(Key.BY, role.id);
            }
            return line.with(Key.AMOUNT, amount, 1).with(Key.AREA, areaId(area));
        });
    }

    private Line startLine(From from) {
        Line line = line(Event.START).with(Key.VERSION, SaveStamp.buildVersion())
                .with(Key.FORMAT, PlaytestFormat.VERSION).with(Key.SESSION, session)
                .with(Key.UTC, PlaytestFormat.utc(clock.instant())).with(Key.FROM, from)
                .with(Key.WORLD, game.world.kind.label()).with(Key.SEED, game.world.seed).with(Key.MODE, mode.id)
                .with(Key.MARKED, marked).with(Key.SLOT, game.saves.activeSlot()).with(Key.AREA, areaId(area));
        feet(line);
        return city() ? line.with(Key.RELAY, relayText()) : line.with(Key.BEACON, beaconStage(beacon));
    }

    private String relayText() {
        StringBuilder text = new StringBuilder();
        for (RelayStage stage : RelayStage.values()) {
            if ((relay & stage.bit) != 0) {
                text.append(text.isEmpty() ? "" : ",").append(PlaytestFormat.id(stage));
            }
        }
        return text.isEmpty() ? PlaytestFormat.NONE : text.toString();
    }

    private Line line(Event event) {
        return new Line(event, game.time.day(), game.time.hour(), game.time.minute(),
                (long) game.saves.playSeconds());
    }

    private Line feet(Line line) {
        Player p = game.player;
        return line.at((int) Math.floor(p.pos.x), (int) Math.floor(p.pos.y), (int) Math.floor(p.pos.z));
    }

    /** Builds and appends a line of the open session; whatever goes wrong ends it, not the frame. */
    private void write(Supplier<Line> line) {
        if (!writing()) {
            return;
        }
        try {
            append(line.get(), false);
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
    }

    /** @param first whether this is the session's own start, which needs no other before it */
    private void append(Line line, boolean first) throws IOException {
        String text = line.toString();
        if (file.makeRoom(text) && !first) {
            file.append(startLine(From.ROTATION).toString());
        }
        file.append(text);
    }

    // ------------------------------------------------------------------
    // Reading the game
    // ------------------------------------------------------------------

    private boolean city() {
        return game.world.urban != null;
    }

    /** The area the player's last fast tick found: a field, so asking plans nothing. */
    private Enum<?> area() {
        return city() ? game.player.district : game.player.biome;
    }

    /** The area of the player's own column, for a moment no tick has followed yet. */
    private Enum<?> areaUnderfoot() {
        int x = (int) Math.floor(game.player.pos.x), z = (int) Math.floor(game.player.pos.z);
        return city() ? game.world.urban.districtAt(x, z) : game.world.biomeAt(x, z);
    }

    private static String areaId(Enum<?> area) {
        return area == null ? PlaytestFormat.OUTSIDE : PlaytestFormat.id(area);
    }

    private static int packFood(Player p) {
        int food = 0;
        for (int i = 0; i < p.inventory.size(); i++) {
            ItemStack stack = p.inventory.get(i);
            if (stack != null && stack.type.isEdible()) {
                food += stack.count;
            }
        }
        return food;
    }

    private static int whole(float value) {
        return Math.max(0, Math.round(value));
    }
}
