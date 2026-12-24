package com.veylon.qa;

import com.veylon.PlaytestFormat;
import com.veylon.PlaytestFormat.Event;
import com.veylon.PlaytestFormat.Key;
import com.veylon.PlaytestFormat.RelayStage;
import com.veylon.entity.GameMode;
import com.veylon.simulation.TimeConstants;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What {@link PlaytestReport} knows of the files it was given: their journals, the sessions in them
 * and, for every world, the events that still hold.
 *
 * <p>A journal is one tester's file with the older ones that were put aside from it. A world is one
 * kind, seed and slot within a journal, from its {@code from=new} on. A load takes a world back to the
 * play time of its save, so what the journal wrote after that save moves out of {@link World#events}
 * into {@link World#takenBack}: it happened to the tester and no longer to the world.
 *
 * <p>Nothing here throws over a line: one that is cut off or altered is counted and left out, and so
 * are an event and a key this build does not know.
 */
final class PlaytestReportInput {

    /** A journal's files from the oldest to the current one, as the game names them. */
    private static final List<String> SET = List.of("journal-2.txt", "journal-1.txt", "journal.txt");
    /** The line that names a file's format, up to the number. */
    private static final String HEADER = PlaytestFormat.HEADER.substring(0, PlaytestFormat.HEADER.lastIndexOf(' '));
    /** The bytes of UTF-8's byte order mark. */
    private static final String MARK = "\u00EF\u00BB\u00BF";
    /** The starts that open a save. */
    private static final Set<String> LOADS = Set.of(PlaytestFormat.id(PlaytestFormat.From.LOAD),
            PlaytestFormat.id(PlaytestFormat.From.RESTORE), PlaytestFormat.id(PlaytestFormat.From.RELOAD));
    /** Seconds a clock may be put right by, which no figure in days shows. */
    private static final int CLOCK_SLACK = 60;
    /** How far below a named folder journals are looked for. */
    private static final int DEPTH = 4;
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_-]{0,40}");
    private static final Pattern NUMBER = Pattern.compile("-?\\d{1,15}(\\.\\d{1,9})?");
    /** As the game writes it. {@link Instant} reads more, up to years no calendar date can hold. */
    private static final Pattern UTC = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
    private static final Pattern CELL = Pattern.compile("-?\\d{1,9},-?\\d{1,9},-?\\d{1,9}");
    private static final Map<String, Event> EVENTS = new HashMap<>();
    private static final Map<String, Key> KEYS = new HashMap<>();
    /** What the report reads of an event. A line without it was cut off or altered. */
    private static final Map<Event, Set<Key>> NEEDED = new EnumMap<>(Event.class);
    /** Keys whose value the report calculates with. */
    private static final Set<Key> NUMBERS = EnumSet.of(Key.SLOT, Key.HEALTH, Key.FOOD, Key.WATER, Key.PACK_FOOD,
            Key.PACK_WATER, Key.AMOUNT, Key.QUALITY, Key.MS);

    static {
        for (Event event : Event.values()) {
            EVENTS.put(event.id, event);
            NEEDED.put(event, switch (event) {
                case START -> EnumSet.of(Key.SESSION, Key.UTC, Key.FROM, Key.WORLD, Key.SEED, Key.MODE, Key.SLOT);
                case END -> EnumSet.of(Key.SESSION, Key.UTC, Key.REASON);
                case MORNING -> EnumSet.of(Key.HEALTH, Key.FOOD, Key.WATER, Key.PACK_FOOD, Key.PACK_WATER);
                case DAMAGE -> EnumSet.of(Key.SOURCE, Key.AMOUNT, Key.AREA);
                case DEATH -> EnumSet.of(Key.CAUSE, Key.AREA, Key.AT);
                case RESPAWN -> EnumSet.noneOf(Key.class);
                case CONTAINER -> EnumSet.of(Key.HOW, Key.KIND, Key.AREA, Key.AT);
                case SLEEP -> EnumSet.of(Key.BED, Key.QUALITY, Key.REFUGE);
                case WAKE -> EnumSet.of(Key.REASON);
                case CLAIM -> EnumSet.of(Key.ACTION);
                case MISSION, REQUEST -> EnumSet.of(Key.KIND, Key.STATUS);
                case RELAY, BEACON -> EnumSet.of(Key.STAGE);
                case SAVE -> EnumSet.of(Key.TRIGGER, Key.OK, Key.MS);
                case MODE -> EnumSet.of(Key.MODE);
            });
        }
        for (Key key : Key.values()) {
            KEYS.put(key.id, key);
        }
    }

    /** One tester's files, oldest first. */
    record Journal(int number, List<Path> files) {
    }

    /** One line that was understood. {@code minute} is the clock since day 1, 00:00. */
    record Line(Event event, int day, int minute, long play, Map<Key, String> values) {
        String get(Key key) {
            return values.get(key);
        }

        String get(Key key, String otherwise) {
            return values.getOrDefault(key, otherwise);
        }

        double number(Key key) {
            return Double.parseDouble(values.get(key));
        }

        boolean is(Key key, Enum<?> value) {
            return PlaytestFormat.id(value).equals(values.get(key));
        }

        /** The {@link Key#AT} cell. */
        int[] cell() {
            return Stream.of(values.get(Key.AT).split(",")).mapToInt(Integer::parseInt).toArray();
        }

        /** The stage of a {@link Event#RELAY} line. */
        RelayStage relay() {
            return relayStage(values.get(Key.STAGE));
        }
    }

    /** One world played by one process, from its start line to its end line or its last sign of life. */
    static final class Session {
        final Journal journal;
        final World world;
        final String id;
        final String version;
        final Instant began;
        final long firstPlay;
        /** The file that held its real start is gone, and this one opens with a rotation's line. */
        final boolean beheaded;
        long lastPlay;
        /** The end line, or null. */
        Line end;

        private Session(Journal journal, World world, Line start, boolean beheaded) {
            this.journal = journal;
            this.world = world;
            this.beheaded = beheaded;
            id = start.get(Key.SESSION);
            version = start.get(Key.VERSION, PlaytestFormat.NONE);
            began = Instant.parse(start.get(Key.UTC));
            firstPlay = lastPlay = start.play;
        }

        long played() {
            return lastPlay - firstPlay;
        }

        /** The wall clock at a moment of play; a pause is not play, so this can be early. */
        Instant when(long play) {
            return began.plusSeconds(play - firstPlay);
        }

        /** The last moment the session is known to have run. */
        Instant ended() {
            return end == null ? when(lastPlay) : Instant.parse(end.get(Key.UTC));
        }
    }

    /** An event in its world. */
    static final class Entry {
        final Line line;
        final Session session;
        /** Seconds of play before this start that were never written: the journal was off. */
        final long unseen;
        /** Whether it happened in Survival. */
        boolean survival;
        /** Days of the clock passed in Survival, in this world and journal, up to here. */
        double days;
        /** Seconds of play up to here, without the stretches in Creative. */
        long played;

        private Entry(Line line, Session session, long unseen) {
            this.line = line;
            this.session = session;
            this.unseen = unseen;
        }

        /** Whether the journal was off just before it, so that nobody knows what passed since the line before. */
        boolean gap() {
            return unseen > 0;
        }
    }

    /** One world of one journal. */
    static final class World {
        final int number;
        final Journal journal;
        final String kind;
        final long seed;
        final long slot;
        /** Whether the journal holds its beginning. */
        final boolean whole;
        final List<Session> sessions = new ArrayList<>();
        /** What still holds, in order. */
        final List<Entry> events = new ArrayList<>();
        /** What a load undid. */
        final List<Entry> takenBack = new ArrayList<>();
        /** Loads that undid something, and the written seconds of play they undid. */
        int rewinds;
        long secondsTakenBack;
        /** Seconds of the play that still holds which the journal never saw, after its own beginning. */
        long unseen;
        /** Relay stages that were reached while the journal was off. */
        final Set<RelayStage> reachedUnseen = EnumSet.noneOf(RelayStage.class);
        double survivalDays;
        long survivalSeconds;
        double creativeDays;
        long creativeSeconds;

        private World(int number, Journal journal, Line start) {
            this.number = number;
            this.journal = journal;
            kind = start.get(Key.WORLD);
            seed = Long.parseLong(start.get(Key.SEED));
            slot = Long.parseLong(start.get(Key.SLOT));
            whole = start.is(Key.FROM, PlaytestFormat.From.NEW);
        }

        /**
         * Whether the tester's clock was set back while this world was played or between two sessions of
         * it, so that no real date in it can be measured from another. Play never runs ahead of the
         * wall clock, so a session cannot end before its play is over, nor the next begin before that.
         */
        boolean clockSetBack() {
            Instant before = Instant.MIN;
            for (Session session : sessions) {
                if (session.began.plusSeconds(CLOCK_SLACK).isBefore(before)
                        || session.ended().plusSeconds(CLOCK_SLACK).isBefore(session.when(session.lastPlay))) {
                    return true;
                }
                before = session.ended();
            }
            return false;
        }

        Entry first() {
            return events.getFirst();
        }

        Entry last() {
            return events.getLast();
        }

        private void open(Line start, Session session) {
            long skipped = events.isEmpty() ? 0 : takeBack(start.play, LOADS.contains(start.get(Key.FROM)));
            unseen += skipped;
            sessions.add(session);
            events.add(new Entry(start, session, skipped));
        }

        /**
         * The world goes on from {@code play}. The save a load opened wrote its own line at that
         * second; without one, as for a world's first save, only the seconds can tell.
         *
         * @return the seconds between what is left and {@code play} that were never written
         */
        private long takeBack(long play, boolean loaded) {
            int keep = events.size();
            while (keep > 0 && events.get(keep - 1).line.play > play) {
                keep--;
            }
            for (int i = keep - 1; loaded && i >= 0 && events.get(i).line.play == play; i--) {
                Line line = events.get(i).line;
                if (line.event == Event.SAVE && "true".equals(line.get(Key.OK))) {
                    keep = i + 1;
                    break;
                }
            }
            keep = Math.max(keep, 1); // the world's own beginning stays
            List<Entry> undone = events.subList(keep, events.size());
            long left = events.get(keep - 1).line.play, end = last().line.play;
            // It may go back to a moment with the journal off, or past one: neither was seen.
            long skipped = play > end || !undone.isEmpty() && undone.getFirst().gap() ? play - left : 0;
            long lost = end - Math.max(play, left);
            for (Entry e : undone) {
                unseen -= e.unseen;
                lost -= Math.min(e.unseen, e.line.play - play);
            }
            if (lost > 0 || undone.stream().anyMatch(e -> e.line.event != Event.END)) {
                rewinds++;
                secondsTakenBack += Math.max(0, lost);
            }
            takenBack.addAll(undone);
            undone.clear();
            return skipped > 1 ? skipped : 0; // a second may be lost to rounding
        }

        /** Goes along what still holds and says which mode every stretch was played in. */
        private void measure() {
            Set<RelayStage> known = EnumSet.noneOf(RelayStage.class);
            boolean survival = true;
            Entry before = null;
            for (Entry e : events) {
                if (before != null && !e.gap()) {
                    double days = Math.max(0, e.line.minute - before.line.minute) / (double) TimeConstants.MINUTES_PER_DAY;
                    long seconds = Math.max(0, e.line.play - before.line.play);
                    if (survival) {
                        survivalDays += days;
                        survivalSeconds += seconds;
                    } else {
                        creativeDays += days;
                        creativeSeconds += seconds;
                    }
                }
                if (e.line.event == Event.START) {
                    survival = isSurvival(e.line);
                    for (String id : e.line.get(Key.RELAY, PlaytestFormat.NONE).split(",")) {
                        RelayStage stage = relayStage(id);
                        if (stage != null && known.add(stage)) {
                            reachedUnseen.add(stage);
                        }
                    }
                } else if (e.line.event == Event.RELAY) {
                    known.add(e.line.relay());
                }
                e.survival = survival;
                e.days = survivalDays;
                e.played = e.line.play - creativeSeconds;
                if (e.line.event == Event.MODE) {
                    survival = isSurvival(e.line);
                }
                before = e;
            }
        }

        private static boolean isSurvival(Line line) {
            return GameMode.SURVIVAL.id.equals(line.get(Key.MODE));
        }
    }

    final List<Journal> journals = new ArrayList<>();
    final List<Session> sessions = new ArrayList<>();
    final List<World> worlds = new ArrayList<>();
    /** Files that were read and gave no line to any session. */
    final List<Path> fruitless = new ArrayList<>();
    /** Text files in a searched folder that are no journal by name or header, by their real path. */
    final Map<Path, Path> passedOver = new LinkedHashMap<>();
    /** Lines that were cut off or altered. */
    int broken;
    /** Good lines that belong to no session. */
    int astray;
    final Map<String, Integer> unknownEvents = new TreeMap<>();
    final Map<String, Integer> unknownKeys = new TreeMap<>();
    /** The highest format number met. */
    int format = PlaytestFormat.VERSION;

    private PlaytestReportInput() {
    }

    /**
     * Reads every journal in {@code paths}, each a file or a folder to search.
     *
     * @throws IOException if a path cannot be read or a folder holds no journal
     */
    static PlaytestReportInput read(List<Path> paths) throws IOException {
        PlaytestReportInput input = new PlaytestReportInput();
        for (List<Path> files : input.journals(paths)) {
            Journal journal = new Journal(input.journals.size() + 1, files);
            input.journals.add(journal);
            input.read(journal);
        }
        input.worlds.forEach(World::measure);
        return input;
    }

    // ------------------------------------------------------------------
    // The files
    // ------------------------------------------------------------------

    /**
     * The files of each journal, oldest first. The game's three names in one folder are one journal;
     * any other name is a journal of its own, so that files of several testers can lie side by side.
     */
    private Collection<List<Path>> journals(List<Path> paths) throws IOException {
        Map<Path, List<Path>> journals = new LinkedHashMap<>();
        Set<Path> met = new HashSet<>();
        for (Path path : paths) {
            for (Path file : files(path)) {
                Path real = file.toRealPath();
                if (met.add(real)) {
                    boolean named = SET.contains(real.getFileName().toString());
                    journals.computeIfAbsent(named ? real.getParent() : real, ignored -> new ArrayList<>()).add(file);
                }
            }
        }
        passedOver.keySet().removeAll(met);
        for (List<Path> files : journals.values()) {
            files.sort((a, b) -> Integer.compare(SET.indexOf(a.getFileName().toString()),
                    SET.indexOf(b.getFileName().toString())));
        }
        return journals.values();
    }

    /**
     * The path itself, or the journals in that folder and below. The game's own names are taken
     * whatever is in them: a tester may have cut the first line, or saved in another encoding.
     */
    private List<Path> files(Path path) throws IOException {
        if (Files.isRegularFile(path)) {
            return List.of(path);
        }
        if (!Files.isDirectory(path)) {
            throw new NoSuchFileException(path.toString());
        }
        List<Path> found = new ArrayList<>();
        try (Stream<Path> below = Files.walk(path, DEPTH)) {
            for (Path file : below.filter(PlaytestReportInput::isText).sorted().toList()) {
                if (SET.contains(file.getFileName().toString()) || holdsHeader(file)) {
                    found.add(file);
                } else {
                    passedOver.put(file.toRealPath(), file);
                }
            }
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        if (found.isEmpty()) {
            throw new NoSuchFileException(path.toString(), null, "no playtest journal in this folder");
        }
        return found;
    }

    private static boolean isText(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".txt") && Files.isRegularFile(path);
    }

    /**
     * Whether a line of it is a journal's header, whatever the file is called now. The game writes
     * the header again further down where the first line was lost, so every line counts.
     */
    private static boolean holdsHeader(Path path) throws IOException {
        // One byte is one character here, so any file can be read; a byte order mark is three.
        try (BufferedReader in = Files.newBufferedReader(path, StandardCharsets.ISO_8859_1)) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (line.startsWith(HEADER) || line.startsWith(MARK + HEADER)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Some editors put a byte order mark before the text. */
    private static String withoutMark(String text) {
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    // ------------------------------------------------------------------
    // The lines
    // ------------------------------------------------------------------

    private void read(Journal journal) throws IOException {
        Map<List<Object>, World> live = new HashMap<>();
        Session open = null;
        for (Path file : journal.files) {
            String text = withoutMark(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            List<String> lines = text.lines().toList();
            boolean fruitful = false;
            for (int i = 0; i < lines.size(); i++) {
                String row = lines.get(i).strip();
                if (row.isEmpty() || row.startsWith(PlaytestFormat.COMMENT)) {
                    continue;
                }
                Line line = parse(row);
                boolean cut = i == lines.size() - 1 && !text.endsWith("\n") && !text.endsWith("\r");
                if (line != null && cut && line.event != Event.END) {
                    broken++; // whole or not, nobody can tell; an end line's last number is not used
                    line = null;
                }
                if (line != null) {
                    int before = astray;
                    open = add(journal, live, open, line);
                    fruitful |= astray == before;
                }
            }
            if (!fruitful) {
                fruitless.add(file);
            }
        }
    }

    /** Takes a line into its world and returns the session that is open after it. */
    private Session add(Journal journal, Map<List<Object>, World> live, Session open, Line line) {
        if (line.event == Event.START) {
            boolean rotation = line.is(Key.FROM, PlaytestFormat.From.ROTATION);
            if (rotation && open != null && open.id.equals(line.get(Key.SESSION))) {
                return open;
            }
            List<Object> key = List.of(line.get(Key.WORLD), line.get(Key.SEED), line.get(Key.SLOT));
            World world = line.is(Key.FROM, PlaytestFormat.From.NEW) ? null : live.get(key);
            if (world == null) {
                world = new World(worlds.size() + 1, journal, line);
                worlds.add(world);
                live.put(key, world);
            }
            Session session = new Session(journal, world, line, rotation);
            sessions.add(session);
            world.open(line, session);
            format = Math.max(format, (int) Math.min(999, formatOf(line)));
            return session;
        }
        if (open == null || line.event == Event.END && !open.id.equals(line.get(Key.SESSION))) {
            astray++;
            return open;
        }
        open.world.events.add(new Entry(line, open, 0));
        open.lastPlay = Math.max(open.lastPlay, line.play);
        if (line.event == Event.END) {
            open.end = line;
            return null;
        }
        return open;
    }

    private static long formatOf(Line start) {
        String text = start.get(Key.FORMAT, "");
        return text.matches("\\d{1,9}") ? Long.parseLong(text) : 0;
    }

    /** The line, or null after counting why it cannot be used. */
    private Line parse(String row) {
        String[] words = row.split(" ");
        Map<Key, String> values = new EnumMap<>(Key.class);
        List<String> strange = new ArrayList<>();
        Event event = EVENTS.get(words[0]);
        boolean good = NAME.matcher(words[0]).matches() && words.length > PlaytestFormat.COMMON.size();
        for (int i = 1; good && i < words.length; i++) {
            int equals = words[i].indexOf('=');
            String name = equals < 0 ? "" : words[i].substring(0, equals);
            String value = words[i].substring(equals + 1);
            Key key = KEYS.get(name);
            good = NAME.matcher(name).matches() && PlaytestFormat.plain(value);
            if (key == null || event != null && !event.keys.contains(key) && !PlaytestFormat.COMMON.contains(key)) {
                strange.add(name);
            } else {
                good &= values.put(key, value) == null && fits(key, value);
            }
        }
        good = good && values.keySet().containsAll(PlaytestFormat.COMMON)
                && (event == null || values.keySet().containsAll(NEEDED.get(event)));
        if (!good) {
            broken++;
            return null;
        }
        if (event == Event.RELAY && relayStage(values.get(Key.STAGE)) == null) {
            unknownEvents.merge(event.id + "/" + values.get(Key.STAGE), 1, Integer::sum);
            return null;
        }
        if (event == null) {
            unknownEvents.merge(words[0], 1, Integer::sum);
            return null;
        }
        strange.forEach(name -> unknownKeys.merge(name, 1, Integer::sum));
        int day = Integer.parseInt(values.get(Key.DAY));
        String time = values.get(Key.TIME);
        int minute = (day - 1) * TimeConstants.MINUTES_PER_DAY + Integer.parseInt(time.substring(0, 2)) * 60
                + Integer.parseInt(time.substring(3));
        return new Line(event, day, minute, Long.parseLong(values.get(Key.PLAY)), values);
    }

    /** Whether a value the report calculates with can be read. */
    private static boolean fits(Key key, String value) {
        return switch (key) {
            case DAY -> value.matches("[1-9]\\d{0,5}");
            case TIME -> value.matches("([01]\\d|2[0-3]):[0-5]\\d");
            case PLAY, SLOT -> value.matches("\\d{1,12}");
            case AT -> CELL.matcher(value).matches();
            case SEED -> value.matches("-?\\d{1,19}") && new java.math.BigInteger(value).bitLength() < Long.SIZE;
            case UTC -> {
                try {
                    yield UTC.matcher(value).matches() && Instant.parse(value) != null;
                } catch (DateTimeParseException e) {
                    yield false;
                }
            }
            default -> !NUMBERS.contains(key) || NUMBER.matcher(value).matches();
        };
    }

    private static RelayStage relayStage(String id) {
        for (RelayStage stage : RelayStage.values()) {
            if (PlaytestFormat.id(stage).equals(id)) {
                return stage;
            }
        }
        return null;
    }
}
