package com.veylon;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The words of the playtest journal's file (0.9.2 milestone 07), shared by {@link PlaytestJournal},
 * which writes them, and the report that reads them.
 *
 * <p>One event is one line: {@code <event> day=2 time=06:00 play=912 key=value ...}, in ASCII with
 * single spaces. {@code play} is whole real seconds of play in this world, over every session. A
 * value holds no space, no slash and no quote, and anything else that is not plain becomes
 * {@value #UNFIT}, so no path can reach the file. No event is given text the player typed; the one
 * exception is the world's seed, which is the number itself where a whole number was typed. Events,
 * keys and values are only ever added: a reader skips the ones it does not know.
 */
public final class PlaytestFormat {

    /** The number a changed meaning of an event or a key would raise. */
    public static final int VERSION = 1;
    /** What a line that is no event starts with. */
    public static final String COMMENT = "#";
    /** Every file's first line, or a later one where the first was lost. */
    public static final String HEADER = COMMENT + " VEYLON playtest journal, format " + VERSION;
    /** The value where there is nothing to name. */
    public static final String NONE = "none";
    /** The area where a city plans nothing. */
    public static final String OUTSIDE = "outside";
    /** What stands in for a value that is not plain. */
    public static final String UNFIT = "unfit";

    private static final Pattern PLAIN = Pattern.compile("[A-Za-z0-9_.,:+-]{1,200}");

    /** What a value says; the id stands before the equals sign. */
    public enum Key {
        /** The day the clock shows; a world starts on day 1. */
        DAY,
        /** The clock's hour and minute. */
        TIME,
        /** Whole real seconds of play in this world so far. */
        PLAY,
        /** The build that wrote the session. */
        VERSION,
        /** {@link PlaytestFormat#VERSION}. */
        FORMAT,
        /** The session: its start in UTC and a counter, the same in every line that carries it. */
        SESSION,
        /** The wall clock in UTC, to the second. */
        UTC,
        /** How the session began: a {@link From}. */
        FROM,
        /** The world kind's label. */
        WORLD,
        /** The world's seed: a number the player typed as typed, words only as their hash. */
        SEED,
        /** The game mode's id. */
        MODE,
        /** Whether the world has ever been in Creative. */
        MARKED,
        SLOT,
        /** The city district, or {@link #OUTSIDE}; in the wilderness the biome. */
        AREA,
        /** A cell: {@code x,y,z}. */
        AT,
        /** In a start line the {@link RelayStage}s reached before it, with commas, or none. */
        RELAY,
        /** In a start line the {@link BeaconStage} reached before it, or none. */
        BEACON,
        REASON,
        /** The class of what ended a crashed session; never its message. */
        ERROR,
        /** Real seconds of play since the last save that was written: what the next load takes back. */
        UNSAVED,
        /** The route place underfoot, or none. */
        PLACE,
        HEALTH,
        /** 0 to 100, 100 is full. */
        FOOD,
        /** 0 to 100, 100 is full. */
        WATER,
        /** 0 to 100, 0 is rested. */
        FATIGUE,
        /** Things to eat in the pack. */
        PACK_FOOD,
        /** Skins of clean water in the pack. */
        PACK_WATER,
        /** What took the health: a harm source's id. */
        SOURCE,
        /** Who did, where the source is people and the role is known. */
        BY,
        /** Health lost, to a tenth. */
        AMOUNT,
        CAUSE,
        /** How a container gave up its contents: a {@link How}. */
        HOW,
        KIND, BLOCK, BUILDING, OWNER,
        /** Whether a container held anything: found or empty. */
        RESULT,
        /** Whether the block was placed after the world was made. */
        CHANGED,
        /** Whether the sleeper lay in a camp bed. */
        BED,
        /** How well the place was scored for sleeping, 0.1 to 1. */
        QUALITY,
        /** What a sleeper's refuge was like: a {@link Refuge}. */
        REFUGE,
        /** Minutes of the clock slept. */
        MINUTES,
        ACTION, FLOOR,
        /** Refuges held after the action. */
        CLAIMS,
        STATUS, STAGE,
        /** Kinds of relay part recovered so far. */
        PARTS,
        TRIGGER, OK,
        /** Milliseconds a save took. */
        MS;

        public final String id = name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The keys every event starts with, in this order. */
    public static final List<Key> COMMON = List.of(Key.DAY, Key.TIME, Key.PLAY);

    /**
     * An event with the keys that may follow {@link #COMMON}, in the order they are written. The
     * comments name the keys a line may leave out.
     */
    public enum Event {
        /** A world is played from here on. RELAY stands in a city, BEACON in the wilderness. */
        START(Key.VERSION, Key.FORMAT, Key.SESSION, Key.UTC, Key.FROM, Key.WORLD, Key.SEED, Key.MODE,
                Key.MARKED, Key.SLOT, Key.AREA, Key.AT, Key.RELAY, Key.BEACON),
        /** The world was let go. ERROR stands after a crash; a killed game writes no end at all. */
        END(Key.SESSION, Key.UTC, Key.REASON, Key.ERROR, Key.UNSAVED),
        /** The first moment at or past 06:00 of a day. */
        MORNING(Key.AREA, Key.PLACE, Key.HEALTH, Key.FOOD, Key.WATER, Key.FATIGUE, Key.PACK_FOOD,
                Key.PACK_WATER),
        /** Health lost to one source in one area since the last such line. BY may be missing. */
        DAMAGE(Key.SOURCE, Key.BY, Key.AMOUNT, Key.AREA),
        /** BY may be missing. */
        DEATH(Key.CAUSE, Key.BY, Key.AREA, Key.PLACE, Key.AT, Key.FOOD, Key.WATER),
        RESPAWN(Key.AREA, Key.AT),
        /** An opened one has KIND, CHANGED, AREA and AT; the others have all but CHANGED. */
        CONTAINER(Key.HOW, Key.KIND, Key.BLOCK, Key.BUILDING, Key.OWNER, Key.RESULT, Key.CHANGED,
                Key.AREA, Key.AT),
        SLEEP(Key.BED, Key.QUALITY, Key.REFUGE, Key.AREA),
        WAKE(Key.REASON, Key.MINUTES, Key.FATIGUE),
        CLAIM(Key.ACTION, Key.BUILDING, Key.FLOOR, Key.CLAIMS, Key.AREA, Key.AT),
        /** REASON stands after a failure. */
        MISSION(Key.KIND, Key.STATUS, Key.REASON),
        /** One fact of the relay objective. PARTS stands with a part. */
        RELAY(Key.STAGE, Key.PARTS),
        /** One step of the wilderness objective. */
        BEACON(Key.STAGE),
        /** A wilderness request. */
        REQUEST(Key.KIND, Key.STATUS),
        SAVE(Key.TRIGGER, Key.OK, Key.MS),
        MODE(Key.MODE, Key.MARKED);

        public final String id = name().toLowerCase(Locale.ROOT);
        public final List<Key> keys;

        Event(Key... keys) {
            this.keys = List.of(keys);
        }
    }

    /** How a session began. */
    public enum From {
        NEW, LOAD, RESTORE,
        /** F9 over the live world. */
        RELOAD,
        /** The journal was turned on while the world was played. */
        ENABLED,
        /** No session began: the full file was put aside, and this line lets the new one stand alone. */
        ROTATION
    }

    /** Why a session ended. */
    public enum Ended {
        TITLE,
        /** Another save was loaded over the world. */
        LOAD,
        QUIT, CRASH,
        /** The journal was turned off while the world was played. */
        DISABLED
    }

    /** How a container gave up its contents. */
    public enum How {
        SEARCHED,
        /** Taken apart before its search was done. */
        SALVAGED,
        /** Opened in the wilderness, which knows no search: the same one may be opened again. */
        OPENED
    }

    /** What the place slept in was as a refuge. */
    public enum Refuge { TIGHT, EXPOSED, NONE }

    /** Why a sleep ended. */
    public enum Woke { RESTED, EARLY, ATTACKED, FIRE, DISTURBED, DEATH }

    /** What was done about a refuge. */
    public enum Claimed { CLAIMED, RELEASED, HOME }

    /** Where a mission stands. */
    public enum MissionStatus { ACCEPTED, READY, COMPLETED, FAILED }

    /** The relay objective's facts; they come true in any order, each once. */
    public enum RelayStage {
        RUMOURED, FOUND, PART_TRANSMITTER, PART_CELLS, PART_ANTENNA, CODES_STRONGHOLD, CODES_REFUGE,
        FITTED_ANTENNA, FITTED_CELLS, RADIO_BUILT, BROADCAST_STARTED, COMPLETE;

        final int bit = 1 << ordinal();
    }

    /** The beacon's steps, in the order of {@code World.beaconStage} from 0; then its loss. */
    public enum BeaconStage { PLACED, CRYSTAL, WIRED, LIT, DISMANTLED }

    /** What asked for a save. */
    public enum SaveTrigger {
        WAKE, CLAIM, TIMER,
        /** F5. */
        MANUAL,
        /** The save on the way back to the title. */
        RETURN
    }

    private PlaytestFormat() {
    }

    /** The word a value uses for a constant: its name in lower case, or {@link #NONE} for null. */
    public static String id(Enum<?> value) {
        return value == null ? NONE : value.name().toLowerCase(Locale.ROOT);
    }

    /** Whether {@code value} may stand in a line as it is. */
    public static boolean plain(String value) {
        return value != null && PLAIN.matcher(value).matches();
    }

    /** A moment as the file writes it: {@code 2026-12-24T10:15:30Z}. */
    public static String utc(Instant moment) {
        return moment.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    /**
     * One event's line under construction. It takes the event's own keys, in their order, each at
     * most once.
     */
    public static final class Line {
        private final Event event;
        private final StringBuilder text = new StringBuilder(160);
        private int last = -1;

        public Line(Event event, int day, int hour, int minute, long play) {
            this.event = event;
            text.append(event.id);
            append(Key.DAY, Integer.toString(day));
            append(Key.TIME, clock(hour, minute));
            append(Key.PLAY, Long.toString(play));
        }

        private static String clock(int hour, int minute) {
            return (hour < 10 ? "0" : "") + hour + (minute < 10 ? ":0" : ":") + minute;
        }

        /** A word, written as it is when it is {@linkplain PlaytestFormat#plain plain}. */
        public Line with(Key key, String value) {
            int at = event.keys.indexOf(key);
            if (at <= last) {
                throw new IllegalArgumentException(key.id + " does not belong here in a " + event.id
                        + " line; its keys are " + Arrays.toString(event.keys.toArray()));
            }
            last = at;
            append(key, plain(value) ? value : UNFIT);
            return this;
        }

        public Line with(Key key, Enum<?> value) {
            return with(key, id(value));
        }

        public Line with(Key key, long value) {
            return with(key, Long.toString(value));
        }

        public Line with(Key key, boolean value) {
            return with(key, Boolean.toString(value));
        }

        /** A number with a fixed count of decimals and a point, whatever the player's language. */
        public Line with(Key key, double value, int decimals) {
            return with(key, String.format(Locale.ROOT, "%." + decimals + "f", value));
        }

        /** A cell. */
        public Line at(int x, int y, int z) {
            return with(Key.AT, x + "," + y + "," + z);
        }

        private void append(Key key, String value) {
            text.append(' ').append(key.id).append('=').append(value);
        }

        /** The line, without its line break. */
        @Override
        public String toString() {
            return text.toString();
        }
    }
}
