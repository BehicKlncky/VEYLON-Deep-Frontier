package com.veylon.qa;

import com.veylon.PlaytestFormat;
import com.veylon.PlaytestFormat.BeaconStage;
import com.veylon.PlaytestFormat.Claimed;
import com.veylon.PlaytestFormat.Ended;
import com.veylon.PlaytestFormat.Event;
import com.veylon.PlaytestFormat.How;
import com.veylon.PlaytestFormat.Key;
import com.veylon.PlaytestFormat.MissionStatus;
import com.veylon.PlaytestFormat.RelayStage;
import com.veylon.entity.HarmSource;
import com.veylon.qa.PlaytestReportInput.Entry;
import com.veylon.qa.PlaytestReportInput.Journal;
import com.veylon.qa.PlaytestReportInput.Line;
import com.veylon.qa.PlaytestReportInput.Session;
import com.veylon.qa.PlaytestReportInput.World;
import com.veylon.simulation.TimeConstants;
import com.veylon.world.WorldKind;
import com.veylon.world.urban.BuildingPlan;
import com.veylon.world.urban.UrbanMissions;
import com.veylon.world.urban.UrbanWorldState;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * Sums up one or more playtest journals (0.9.2 milestone 07) for whoever balances the game: plain
 * ASCII, a screen or two, in the order of the questions that only a person's play can answer (urban
 * DESIGN 16.5). Testers send files and never run this; it is not in the shipped game.
 *
 * <pre>
 * gradlew playtestReport --args="path/to/playtest another/journal.txt"
 * </pre>
 *
 * <p>A folder stands for every journal in it and below. City and wilderness have sections of their
 * own. Play in Creative and play that a load took back are left out of every figure but their own.
 * {@link PlaytestReportInput} reads the files and decides both.
 */
public final class PlaytestReport {

    /** Widest line written; only a path may pass it. */
    static final int WIDTH = 110;
    /** A rate over less than half a day says more about the clock than about the play. */
    private static final double LEAST_DAYS = 0.5;
    /** The rows of a table before the rest is added up. */
    private static final int ROWS = 8;
    private static final int WORLD_ROWS = 12;
    private static final int MORNING_ROWS = 10;
    /** Below this a morning's food or water is called low, of 100. */
    private static final int LOW = 30;
    /** The clock at day 2, 06:00, when the first night is over. */
    private static final int FIRST_MORNING = TimeConstants.MINUTES_PER_DAY + 6 * TimeConstants.MINUTES_PER_HOUR;
    /** Harm that comes from what was eaten and drunk, or was not. */
    private static final Set<String> WANT = Set.of(HarmSource.STARVATION.id, HarmSource.DEHYDRATION.id,
            HarmSource.FOOD_POISONING.id);

    private final PlaytestReportInput input;
    private final StringBuilder text = new StringBuilder(8_192);
    /** The plans of the cities met, by seed, for telling one building from another. */
    private final Map<Long, UrbanWorldState> cities = new HashMap<>();

    private PlaytestReport(PlaytestReportInput input) {
        this.input = input;
    }

    /** Prints the report on the files and folders named, or says what is wrong and exits with 1. */
    public static void main(String[] args) {
        if (args.length == 0) {
            System.err.println("Name the journals to read, files or folders: "
                    + "gradlew playtestReport --args=\"path/to/playtest another/journal.txt\"");
            System.exit(1);
        }
        try {
            System.out.print(report(Arrays.stream(args).map(Path::of).toList()));
        } catch (IOException | InvalidPathException e) {
            System.err.println("Could not read the journals: " + e);
            System.exit(1);
        }
    }

    /**
     * The report on every journal in {@code paths}.
     *
     * @throws IOException if a path cannot be read or a folder holds no journal
     */
    static String report(List<Path> paths) throws IOException {
        return new PlaytestReport(PlaytestReportInput.read(paths)).write();
    }

    private String write() {
        head();
        if (!input.worlds.isEmpty()) {
            worlds();
            for (String kind : kinds()) {
                Group group = new Group(kind);
                if (group.any()) {
                    survival(group);
                }
            }
            kinds().forEach(this::creative);
        }
        return text.toString().replaceAll("[^\\n -~]", "?");
    }

    /** The kinds of world met, the city first. */
    private List<String> kinds() {
        return input.worlds.stream().map(w -> w.kind).distinct()
                .sorted(Comparator.comparing((String kind) -> !kind.equals(WorldKind.CITY.label()))
                        .thenComparing(Comparator.naturalOrder())).toList();
    }

    // ------------------------------------------------------------------
    // What was read
    // ------------------------------------------------------------------

    private void head() {
        out("VEYLON PLAYTEST REPORT");
        Set<LocalDate> dates = new TreeSet<>();
        input.sessions.forEach(s -> dates.addAll(dates(s)));
        Set<String> versions = new TreeSet<>();
        input.sessions.forEach(s -> versions.add(s.version));
        out("%s, %s, %s, %s of play on %s (UTC), version %s", count(input.journals.size(), "journal"),
                count(input.sessions.size(), "session"), count(input.worlds.size(), "world"),
                clock(input.sessions.stream().mapToLong(Session::played).sum()), count(dates.size(), "date"),
                versions.isEmpty() ? PlaytestFormat.NONE : String.join(", ", versions));
        for (Journal journal : input.journals) {
            out("  %d  %s%s", journal.number(), journal.files().getLast(),
                    journal.files().size() > 1 ? " with " + count(journal.files().size() - 1, "older file") : "");
        }
        if (input.sessions.isEmpty()) {
            out("No session was found in these files.");
        }
        unusual();
    }

    /** Everything that makes the figures say less than they seem to. Nothing unusual prints nothing. */
    private void unusual() {
        input.fruitless.forEach(file -> out("  no play found (empty, no start line or another encoding): %s", file));
        if (!input.passedOver.isEmpty()) {
            list("not read", input.passedOver.values(), Path::toString, " (neither named nor begun as a journal)");
        }
        List<Session> open = input.sessions.stream().filter(s -> s.end == null).toList();
        if (!open.isEmpty()) {
            list("no end line", open, s -> s.id + " after " + clock(s.played()),
                    " (crash, kill, power cut or still running)");
        }
        List<Session> crashed = input.sessions.stream()
                .filter(s -> s.end != null && s.end.is(Key.REASON, Ended.CRASH)).toList();
        if (!crashed.isEmpty()) {
            list("crashed", crashed, s -> s.id + " by " + s.end.get(Key.ERROR, "an unnamed error"), "");
        }
        int rewinds = input.worlds.stream().mapToInt(w -> w.rewinds).sum();
        if (rewinds > 0) {
            List<Entry> undone = input.worlds.stream().flatMap(w -> w.takenBack.stream()).toList();
            out("  taken back by %s: %s of play with %s, %s and %.0f health lost; counted only here",
                    count(rewinds, "load"), clock(input.worlds.stream().mapToLong(w -> w.secondsTakenBack).sum()),
                    count(number(undone, Event.DEATH), "death"), count(number(undone, Event.CONTAINER), "container"),
                    undone.stream().filter(e -> e.line.event() == Event.DAMAGE)
                            .mapToDouble(e -> e.line.number(Key.AMOUNT)).sum());
        }
        long unseen = input.worlds.stream().mapToLong(w -> w.unseen).sum();
        if (unseen > 0) {
            out("  never written: %s of play between sessions, with the journal off", clock(unseen));
        }
        List<World> setBack = input.worlds.stream().filter(World::clockSetBack).toList();
        if (!setBack.isEmpty()) {
            list("clock set back", setBack, w -> "world " + w.number, " (its real days are left out)");
        }
        int beheaded = (int) input.sessions.stream().filter(s -> s.beheaded).count();
        if (beheaded > 0) {
            out("  begins too late: %s, whose older file is missing", count(beheaded, "session"));
        }
        Set<List<Object>> ids = new HashSet<>();
        int twice = (int) input.sessions.stream().filter(s -> !ids.add(List.of(s.id, s.world.seed))).count();
        if (twice > 0) {
            out("  counted twice: %s that two of these journals hold; was one sent again?", count(twice, "session"));
        }
        if (input.format > PlaytestFormat.VERSION) {
            out("  newer format: %d, and this report knows %d", input.format, PlaytestFormat.VERSION);
        }
        if (input.broken + input.astray > 0) {
            out("  left out: %s cut off or altered, %s outside a session", count(input.broken, "line"),
                    count(input.astray, "line"));
        }
        if (!input.unknownEvents.isEmpty()) {
            list("unknown events", input.unknownEvents.entrySet(), e -> e.getKey() + " " + e.getValue(), "");
        }
        if (!input.unknownKeys.isEmpty()) {
            list("unknown keys", input.unknownKeys.entrySet(), e -> e.getKey() + " " + e.getValue(), "");
        }
    }

    /** One line that names at most three. */
    private <T> void list(String label, Collection<T> all, Function<T, String> name, String after) {
        out("  %s: %d%s: %s%s", label, all.size(), after,
                String.join(", ", all.stream().limit(3).map(name).toList()), all.size() > 3 ? ", ..." : "");
    }

    private static Set<LocalDate> dates(Session session) {
        return Set.copyOf(List.of(session.began.atZone(ZoneOffset.UTC).toLocalDate(),
                session.ended().atZone(ZoneOffset.UTC).toLocalDate()));
    }

    private void worlds() {
        out("");
        out("WORLDS (days lived and time played are Survival's; dates are real ones)");
        List<String[]> rows = new ArrayList<>();
        rows.add(row("world", "journal", "kind", "seed", "slot", "from", "to", "lived", "played", "dates", "deaths",
                "creative"));
        for (World w : input.worlds.stream().limit(WORLD_ROWS).toList()) {
            Set<LocalDate> dates = new HashSet<>();
            w.sessions.forEach(s -> dates.addAll(dates(s)));
            rows.add(row(w.number, w.journal.number(), w.kind, w.seed, w.slot,
                    w.whole ? "new" : "day " + w.first().line.day(), "day " + w.last().line.day(),
                    decimal(w.survivalDays), clock(w.survivalSeconds), dates.size(),
                    number(w.events.stream().filter(e -> e.survival).toList(), Event.DEATH),
                    w.creativeSeconds > 0 || w.creativeDays > 0 ? clock(w.creativeSeconds) : "-"));
        }
        table(rows);
        if (input.worlds.size() > WORLD_ROWS) {
            out("  and %d more", input.worlds.size() - WORLD_ROWS);
        }
    }

    // ------------------------------------------------------------------
    // Survival, by question
    // ------------------------------------------------------------------

    /** What happened in Survival in every world of a kind. */
    private final class Group {
        final String kind;
        final boolean city;
        final List<World> worlds;
        final List<Fact> facts = new ArrayList<>();
        final double days;
        final long seconds;

        Group(String kind) {
            this.kind = kind;
            city = kind.equals(WorldKind.CITY.label());
            worlds = input.worlds.stream().filter(w -> w.kind.equals(kind)
                    && w.events.stream().anyMatch(e -> e.survival)).toList();
            for (World w : worlds) {
                w.events.stream().filter(e -> e.survival).forEach(e -> facts.add(new Fact(w, e)));
            }
            days = worlds.stream().mapToDouble(w -> w.survivalDays).sum();
            seconds = worlds.stream().mapToLong(w -> w.survivalSeconds).sum();
        }

        boolean any() {
            return !worlds.isEmpty();
        }

        List<Fact> of(Event event) {
            return facts.stream().filter(f -> f.line().event() == event).toList();
        }

        /** A sum as a rate; a dash where too little was lived to have one. */
        String aDay(double sum) {
            return days < LEAST_DAYS ? "-" : decimal(sum / days);
        }
    }

    /** An event and its world. */
    private record Fact(World world, Entry entry) {
        Line line() {
            return entry.line;
        }
    }

    private void survival(Group g) {
        out("");
        out("%s, SURVIVAL: %s, %s lived, %s played", g.kind.toUpperCase(Locale.ROOT), count(g.worlds.size(), "world"),
                days(g.days), clock(g.seconds));
        scarcity(g);
        rhythm(g);
        threat(g);
        if (g.city) {
            bandScan(g);
            relay(g);
        } else {
            beacon(g);
        }
        errands(g);
        saves(g);
    }

    private void question(int number, String title) {
        out("");
        out("%d. %s", number, title);
    }

    private void scarcity(Group g) {
        question(1, "Is scarcity tense or tedious? (needs of 100, 100 is full; pack in things to eat, skins of water)");
        List<Fact> mornings = g.of(Event.MORNING);
        if (mornings.isEmpty()) {
            out("  no morning was seen");
        } else {
            mornings(mornings);
            out("  low mornings, of %d: food under %d on %d, water under %d on %d; pack without food %d, without water %d",
                    mornings.size(), LOW, mornings.stream().filter(f -> f.line().number(Key.FOOD) < LOW).count(), LOW,
                    mornings.stream().filter(f -> f.line().number(Key.WATER) < LOW).count(),
                    mornings.stream().filter(f -> f.line().number(Key.PACK_FOOD) == 0).count(),
                    mornings.stream().filter(f -> f.line().number(Key.PACK_WATER) == 0).count());
        }
        Map<String, Double> want = new TreeMap<>();
        for (Fact f : g.of(Event.DAMAGE)) {
            if (WANT.contains(f.line().get(Key.SOURCE))) {
                want.merge(f.line().get(Key.SOURCE), f.line().number(Key.AMOUNT), Double::sum);
            }
        }
        out("  health lost to want: %s", want.isEmpty() ? "none" : largest(want));
    }

    /** The average of the worlds on each morning; a long game has several mornings to a row. */
    private void mornings(List<Fact> mornings) {
        int first = mornings.stream().mapToInt(f -> f.line().day()).min().orElseThrow();
        int last = mornings.stream().mapToInt(f -> f.line().day()).max().orElseThrow();
        int step = (last - first) / MORNING_ROWS + 1;
        List<String[]> rows = new ArrayList<>();
        rows.add(row("morning", "seen", "health", "food", "water", "pack food", "pack water"));
        for (int day = first; day <= last; day += step) {
            int from = day, to = Math.min(last, day + step - 1);
            List<Fact> seen = mornings.stream().filter(f -> f.line().day() >= from && f.line().day() <= to).toList();
            if (!seen.isEmpty()) { // several may have been slept through
                rows.add(row("day " + from + (to > from ? "-" + to : ""), seen.size(), average(seen, Key.HEALTH, 0),
                        average(seen, Key.FOOD, 0), average(seen, Key.WATER, 0), average(seen, Key.PACK_FOOD, 1),
                        average(seen, Key.PACK_WATER, 1)));
            }
        }
        table(rows);
    }

    private static String average(List<Fact> facts, Key key, int decimals) {
        return String.format(Locale.ROOT, "%." + decimals + "f",
                facts.stream().mapToDouble(f -> f.line().number(key)).average().orElse(0));
    }

    private void rhythm(Group g) {
        List<Fact> searches = containers(g.facts);
        if (g.city) {
            question(2, "Is one building a day the right rhythm?");
            buildings(g, searches);
        } else {
            question(2, "How much is there to open in a day?");
        }
        Map<List<Object>, Integer> daily = new HashMap<>();
        searches.forEach(f -> daily.merge(List.of(f.world().number, f.line().day()), 1, Integer::sum));
        String most = daily.entrySet().stream().max(Map.Entry.<List<Object>, Integer>comparingByValue()
                        .thenComparing(e -> -(int) e.getKey().get(0)).thenComparing(e -> -(int) e.getKey().get(1)))
                .map(e -> ", most " + e.getValue() + " (world " + e.getKey().get(0) + ", day " + e.getKey().get(1) + ")")
                .orElse("");
        List<Fact> rolled = searches.stream().filter(f -> f.line().get(Key.RESULT) != null).toList();
        long found = rolled.stream().filter(f -> f.line().get(Key.RESULT).equals("found")).count();
        long salvaged = searches.stream().filter(f -> f.line().is(Key.HOW, How.SALVAGED)).count();
        out("  containers %d, %s a day%s%s%s", searches.size(), g.aDay(searches.size()), most,
                rolled.isEmpty() ? "" : "; " + percent(found, rolled.size()) + " held something",
                salvaged == 0 ? "" : ", " + salvaged + " taken apart instead of searched");
        Grid grid = new Grid();
        searches.forEach(f -> grid.add(f.line().get(Key.KIND) + (placed(f) ? " (placed)" : ""), f.line().get(Key.AREA), 1));
        table("kind", grid, g);
        nights(g);
    }

    /**
     * Each container once: a finished search or salvage happens once a world, but the wilderness lets
     * the same crate be opened again, so there the place counts.
     */
    private static List<Fact> containers(List<Fact> facts) {
        Set<List<Object>> opened = new HashSet<>();
        return facts.stream().filter(f -> f.line().event() == Event.CONTAINER)
                .filter(f -> !f.line().is(Key.HOW, How.OPENED)
                        || opened.add(List.of(f.world().number, f.line().get(Key.AT)))).toList();
    }

    /** Whether the block was put there after the world was made, so that it is no find. */
    private static boolean placed(Fact container) {
        return "true".equals(container.line().get(Key.CHANGED));
    }

    /**
     * Buildings by the city's own plan of the seed. One whose family is not the journal's was planned
     * by a build that made another city, and is not counted.
     */
    private void buildings(Group g, List<Fact> searches) {
        Set<List<Long>> buildings = new HashSet<>();
        Map<Integer, Set<Long>> each = new TreeMap<>();
        int nowhere = 0;
        for (Fact f : searches) {
            OptionalLong building = building(f);
            if (building.isEmpty()) {
                nowhere++;
            } else if (buildings.add(List.of((long) f.world().number, building.getAsLong()))) {
                each.computeIfAbsent(f.line().day(), ignored -> new HashSet<>()).add(building.getAsLong());
            }
        }
        int inside = searches.size() - nowhere;
        out("  buildings searched %d, %s a day%s%s", buildings.size(), g.aDay(buildings.size()),
                buildings.isEmpty() ? "" : ", " + decimal((double) inside / buildings.size()) + " containers in each",
                nowhere == 0 ? "" : "; " + count(nowhere, "container") + " in no building this build plans");
    }

    private OptionalLong building(Fact search) {
        int[] at = search.line().cell();
        try {
            BuildingPlan plan = cities.computeIfAbsent(search.world().seed, UrbanWorldState::new).buildingAt(at[0], at[2]);
            return plan != null && search.line().is(Key.BUILDING, plan.family()) ? OptionalLong.of(plan.id())
                    : OptionalLong.empty();
        } catch (RuntimeException e) {
            return OptionalLong.empty(); // a cell no city has, from an altered line
        }
    }

    private void nights(Group g) {
        List<Fact> sleeps = g.of(Event.SLEEP);
        if (!sleeps.isEmpty()) {
            Map<String, Integer> woken = new TreeMap<>();
            g.of(Event.WAKE).forEach(f -> woken.merge(f.line().get(Key.REASON), 1, Integer::sum));
            out("  sleeps %d: %d in a camp bed, %d in a refuge shut tight, quality %s; woken: %s", sleeps.size(),
                    sleeps.stream().filter(f -> "true".equals(f.line().get(Key.BED))).count(),
                    sleeps.stream().filter(f -> f.line().is(Key.REFUGE, PlaytestFormat.Refuge.TIGHT)).count(),
                    average(sleeps, Key.QUALITY, 2), woken.isEmpty() ? "never" : join(woken, Object::toString));
        }
        List<Fact> claims = g.of(Event.CLAIM);
        if (!claims.isEmpty()) {
            out("  refuges: %d claimed, %d given up, home chosen %s", with(claims, Claimed.CLAIMED),
                    with(claims, Claimed.RELEASED), count(with(claims, Claimed.HOME), "time"));
        }
    }

    private static long with(List<Fact> claims, Claimed action) {
        return claims.stream().filter(f -> f.line().is(Key.ACTION, action)).count();
    }

    private void threat(Group g) {
        question(3, "Is the threat fair, at the start and after it?");
        List<World> begun = g.worlds.stream().filter(w -> w.whole && w.first().survival).toList();
        if (begun.isEmpty()) {
            out("  no world was begun in these journals, so its start is not known");
        } else {
            Map<String, Double> harm = new TreeMap<>();
            int deaths = 0, partly = 0;
            for (World w : begun) {
                boolean missed = false;
                for (Entry e : w.events) {
                    missed |= e.gap();
                    // By the line and not the hour: the night's harm is written just before it. A journal
                    // switched on again on a later day has no such line for the first morning.
                    if (e.line.event() == Event.MORNING
                            || e.line.event() == Event.START && e.line.minute() >= FIRST_MORNING) {
                        break;
                    }
                    if (e.survival && e.line.event() == Event.DAMAGE) {
                        harm.merge(source(e.line), e.line.number(Key.AMOUNT) / begun.size(), Double::sum);
                    }
                    deaths += e.survival && e.line.event() == Event.DEATH ? 1 : 0;
                }
                partly += missed ? 1 : 0;
            }
            out("  before the first morning (%s): %s, health lost a world: %s", count(begun.size(), "world"),
                    count(deaths, "death"), harm.isEmpty() ? "none" : largest(harm));
            if (partly > 0) {
                out("  the journal was off for a part of that time in %s", count(partly, "world"));
            }
        }
        firstDeaths(g);
        Grid deaths = new Grid();
        g.of(Event.DEATH).forEach(f -> deaths.add(cause(f.line()), f.line().get(Key.AREA), 1));
        if (!deaths.rows.isEmpty()) {
            out("  deaths");
            table("cause", deaths, g);
        }
        Grid harm = new Grid();
        g.of(Event.DAMAGE).forEach(f -> harm.add(source(f.line()), f.line().get(Key.AREA), f.line().number(Key.AMOUNT)));
        if (!harm.rows.isEmpty()) {
            out("  health lost");
            table("source", harm, g);
        }
    }

    private void firstDeaths(Group g) {
        int alive = 0, told = 0;
        double longest = 0;
        for (World w : g.worlds) {
            Entry first = null;
            double since = 0;
            for (Entry e : w.events) {
                if (e.survival && e.line.event() == Event.DEATH) {
                    longest = Math.max(longest, e.days - since);
                    since = e.days;
                    first = first == null ? e : first;
                }
            }
            longest = Math.max(longest, w.survivalDays - since);
            if (first == null) {
                alive++;
            } else if (told++ < 3) {
                out("  first death in world %d: day %d at %s, by %s in %s%s", w.number, first.line.day(),
                        first.line.get(Key.TIME), cause(first.line), first.line.get(Key.AREA), distance(w, first.line));
            }
        }
        out("  worlds without a death %d of %d; longest life %s", alive, g.worlds.size(), days(longest));
    }

    /** How far from where the world began, along the ground. */
    private static String distance(World world, Line death) {
        if (!world.whole || world.first().line.get(Key.AT) == null) {
            return "";
        }
        int[] a = world.first().line.cell(), b = death.cell();
        return String.format(Locale.ROOT, ", %.0f blocks from the start", Math.hypot(a[0] - b[0], a[2] - b[2]));
    }

    private static String cause(Line death) {
        return named(death, Key.CAUSE);
    }

    private static String source(Line damage) {
        return named(damage, Key.SOURCE);
    }

    private static String named(Line line, Key key) {
        return line.get(key) + (line.get(Key.BY) == null ? "" : "/" + line.get(Key.BY));
    }

    // ------------------------------------------------------------------
    // The objective
    // ------------------------------------------------------------------

    private void bandScan(Group g) {
        question(4, String.format(Locale.ROOT, "Is the band scan a fair cost? (%.0fs on the air with the codes, %.0fs without)",
                UrbanMissions.BROADCAST_SECONDS, UrbanMissions.SCAN_SECONDS));
        Air with = new Air("with the codes"), without = new Air("without them");
        for (World w : g.worlds) {
            Set<RelayStage> known = new HashSet<>(w.reachedUnseen);
            Entry started = null;
            Air air = null;
            for (Entry e : w.events) {
                if (e.line.event() == Event.RELAY) {
                    RelayStage stage = e.line.relay();
                    known.add(stage);
                    if (stage == RelayStage.BROADCAST_STARTED && e.survival) {
                        started = e;
                        air = known.contains(RelayStage.CODES_REFUGE) || known.contains(RelayStage.CODES_STRONGHOLD)
                                ? with : without;
                        air.begun++;
                    } else if (stage == RelayStage.COMPLETE && started != null) {
                        air.took.add((double) (e.played - started.played));
                        started = null;
                    } else if (started != null && air == without
                            && (stage == RelayStage.CODES_REFUGE || stage == RelayStage.CODES_STRONGHOLD)) {
                        air.helped++;
                    }
                } else if (e.line.event() == Event.DEATH && started != null && e.survival) {
                    air.deaths++;
                }
            }
        }
        if (with.begun + without.begun == 0) {
            out("  nobody went on the air");
            return;
        }
        for (Air air : List.of(with, without)) {
            if (air.begun > 0) {
                out("  %s: %s, %d done%s, %s meanwhile%s", air.name, count(air.begun, "world"),
                        air.took.size(), air.took.isEmpty() ? "" : " in " + clock((long) middle(air.took)) + " of play",
                        count(air.deaths, "death"), air.helped == 0 ? "" : "; the codes came during it in " + air.helped);
            }
        }
    }

    /** The worlds that went on the air one way. */
    private static final class Air {
        final String name;
        final List<Double> took = new ArrayList<>();
        int begun;
        int deaths;
        int helped;

        Air(String name) {
            this.name = name;
        }
    }

    private void relay(Group g) {
        question(5, "How many real days does the relay take? (time played and days since the world began)");
        List<Step> steps = new ArrayList<>();
        for (RelayStage stage : RelayStage.values()) {
            Step step = new Step(PlaytestFormat.id(stage));
            for (World w : g.worlds) {
                step.unseen += w.reachedUnseen.contains(stage) ? 1 : 0;
                w.events.stream().filter(e -> e.survival && e.line.event() == Event.RELAY && e.line.relay() == stage)
                        .findFirst().ifPresent(e -> step.add(w, e));
            }
            steps.add(step);
        }
        steps(g, steps, "nobody heard of the relay");
    }

    private void beacon(Group g) {
        question(4, "How many real days does the beacon take? (time played and days since the world began)");
        List<Step> steps = new ArrayList<>();
        for (BeaconStage stage : BeaconStage.values()) {
            Step step = new Step(PlaytestFormat.id(stage));
            for (World w : g.worlds) {
                w.events.stream().filter(e -> e.survival && e.line.event() == Event.BEACON
                        && e.line.is(Key.STAGE, stage)).findFirst().ifPresent(e -> step.add(w, e));
            }
            steps.add(step);
        }
        steps(g, steps, "nobody placed a beacon");
    }

    /** One stage of an objective in every world that reached it. */
    private static final class Step {
        final String name;
        final List<Double> played = new ArrayList<>();
        final List<Double> day = new ArrayList<>();
        /** Real days since the world was begun, where its beginning is in the journal and the clock ran on. */
        final List<Double> real = new ArrayList<>();
        /** Worlds that reached it while the journal was off, so nobody knows when. */
        int unseen;

        Step(String name) {
            this.name = name;
        }

        void add(World world, Entry entry) {
            played.add((double) entry.played);
            day.add((double) entry.line.day());
            if (world.whole && !world.clockSetBack()) {
                real.add(Duration.between(world.sessions.getFirst().began, entry.session.when(entry.line.play()))
                        .toSeconds() / 86_400.0);
            }
        }
    }

    private void steps(Group g, List<Step> steps, String none) {
        if (steps.stream().allMatch(s -> s.played.isEmpty() && s.unseen == 0)) {
            out("  %s", none);
            return;
        }
        boolean several = steps.stream().anyMatch(s -> s.played.size() > 1);
        List<String[]> rows = new ArrayList<>();
        rows.add(several ? row("stage", "worlds", "played: middle", "quickest", "slowest", "game day", "real days: middle", "slowest")
                : row("stage", "worlds", "played", "game day", "real days"));
        for (Step s : steps) {
            if (s.played.isEmpty() && s.unseen == 0) {
                continue;
            }
            String worlds = s.played.size() + s.unseen + " of " + g.worlds.size();
            String played = clock(s.played, PlaytestReport::middle), day = whole(s.day), real = real(s.real, PlaytestReport::middle);
            rows.add(several ? row(s.name, worlds, played, clock(s.played, Collections::min),
                    clock(s.played, Collections::max), day, real, real(s.real, Collections::max))
                    : row(s.name, worlds, played, day, real));
        }
        table(rows);
        if (steps.stream().anyMatch(s -> s.unseen > 0)) {
            out("  a world that reached a step with the journal off is counted and has no time");
        }
        longestWait(g);
    }

    /** Where a tester went longest without a step forward, which is where to ask what was unclear. */
    private void longestWait(Group g) {
        long longest = -1;
        String where = "";
        for (World w : g.worlds) {
            Entry from = w.first();
            String step = w.whole ? "the start" : "the journal's start";
            boolean done = w.reachedUnseen.contains(RelayStage.COMPLETE);
            for (Entry e : w.events) {
                boolean stage = e.line.event() == Event.RELAY || e.line.event() == Event.BEACON;
                if (done || !(stage && e.survival) && e != w.last()) {
                    continue; // a step made in Creative ends no wait
                }
                String next = stage ? e.line.get(Key.STAGE) : "the journal's end";
                if (e.played - from.played > longest) {
                    longest = e.played - from.played;
                    where = "from " + step + " to " + next + " in world " + w.number;
                }
                from = e;
                step = next;
                done = next.equals(PlaytestFormat.id(RelayStage.COMPLETE)) || next.equals(PlaytestFormat.id(BeaconStage.LIT));
            }
        }
        if (longest >= 0) {
            out("  longest wait between steps: %s of play, %s", clock(longest), where);
        }
    }

    private void errands(Group g) {
        Event event = g.city ? Event.MISSION : Event.REQUEST;
        List<Fact> all = g.of(event);
        if (all.isEmpty()) {
            return;
        }
        Grid grid = new Grid();
        all.forEach(f -> grid.add(f.line().get(Key.KIND), f.line().get(Key.STATUS), 1));
        out("");
        out("%s", g.city ? "Missions" : "Requests");
        List<String> statuses = new ArrayList<>(all.stream().map(f -> f.line().get(Key.STATUS)).distinct().toList());
        List<String[]> rows = new ArrayList<>();
        statuses.addFirst("kind");
        rows.add(statuses.toArray(String[]::new));
        grid.rows.forEach((kind, cells) -> {
            List<String> row = new ArrayList<>(List.of(kind));
            statuses.stream().skip(1).forEach(s -> row.add(String.format(Locale.ROOT, "%.0f", cells.getOrDefault(s, 0.0))));
            rows.add(row.toArray(String[]::new));
        });
        table(rows);
        Map<String, Integer> reasons = new TreeMap<>();
        all.stream().filter(f -> f.line().is(Key.STATUS, MissionStatus.FAILED) && f.line().get(Key.REASON) != null)
                .forEach(f -> reasons.merge(f.line().get(Key.REASON), 1, Integer::sum));
        if (!reasons.isEmpty()) {
            out("  failed by: %s", join(reasons, Object::toString));
        }
    }

    private void saves(Group g) {
        List<Fact> saves = g.of(Event.SAVE);
        if (saves.isEmpty()) {
            return;
        }
        Map<String, Integer> triggers = new TreeMap<>();
        saves.forEach(f -> triggers.merge(f.line().get(Key.TRIGGER), 1, Integer::sum));
        out("");
        out("Saves %d: %s; failed %d, slowest %.0f ms", saves.size(), join(triggers, Object::toString),
                saves.stream().filter(f -> !"true".equals(f.line().get(Key.OK))).count(),
                saves.stream().mapToDouble(f -> f.line().number(Key.MS)).max().orElse(0));
    }

    // ------------------------------------------------------------------
    // Creative
    // ------------------------------------------------------------------

    private void creative(String kind) {
        List<Fact> facts = new ArrayList<>();
        double days = 0;
        long seconds = 0;
        int worlds = 0;
        for (World w : input.worlds) {
            if (w.kind.equals(kind)) {
                List<Fact> here = w.events.stream().filter(e -> !e.survival).map(e -> new Fact(w, e)).toList();
                worlds += here.isEmpty() ? 0 : 1;
                facts.addAll(here);
                days += w.creativeDays;
                seconds += w.creativeSeconds;
            }
        }
        if (worlds == 0) {
            return;
        }
        out("");
        out("%s, CREATIVE (in no figure above): %s, %s passed, %s played", kind.toUpperCase(Locale.ROOT),
                count(worlds, "world"), days(days), clock(seconds));
        Map<String, Integer> events = new LinkedHashMap<>();
        events.put("containers", containers(facts).size());
        for (Event event : List.of(Event.SLEEP, Event.CLAIM, Event.MISSION, Event.REQUEST, Event.RELAY, Event.BEACON)) {
            events.put(event.id + " lines", (int) facts.stream().filter(f -> f.line().event() == event).count());
        }
        events.values().removeIf(n -> n == 0);
        if (!events.isEmpty()) {
            out("  %s", join(events, Object::toString));
        }
    }

    // ------------------------------------------------------------------
    // Text
    // ------------------------------------------------------------------

    /** Sums by a row's and a column's name. */
    private static final class Grid {
        final Map<String, Map<String, Double>> rows = new TreeMap<>();

        void add(String row, String column, double amount) {
            rows.computeIfAbsent(row, ignored -> new TreeMap<>()).merge(column, amount, Double::sum);
        }

        static double sum(Map<String, Double> row) {
            return row.values().stream().mapToDouble(Double::doubleValue).sum();
        }
    }

    /** A grid, the largest row and column first, with every row's sum and what that is a day. */
    private void table(String corner, Grid grid, Group g) {
        if (grid.rows.isEmpty()) {
            return;
        }
        Map<String, Double> columns = new TreeMap<>();
        grid.rows.values().forEach(row -> row.forEach((column, sum) -> columns.merge(column, sum, Double::sum)));
        List<String> names = largestFirst(columns, Double::doubleValue);
        List<String> order = largestFirst(grid.rows, Grid::sum);
        List<String[]> rows = new ArrayList<>();
        List<String> head = new ArrayList<>(List.of(corner));
        head.addAll(names);
        head.addAll(List.of("all", "a day"));
        rows.add(head.toArray(String[]::new));
        boolean rest = order.size() > ROWS + 1;
        for (String name : rest ? order.subList(0, ROWS) : order) {
            rows.add(line(name, grid.rows.get(name), names, g));
        }
        if (rest) {
            Map<String, Double> others = new HashMap<>();
            order.subList(ROWS, order.size()).forEach(name -> grid.rows.get(name)
                    .forEach((column, sum) -> others.merge(column, sum, Double::sum)));
            rows.add(line((order.size() - ROWS) + " others", others, names, g));
        }
        if (order.size() > 1) {
            rows.add(line("all", columns, names, g));
        }
        table(rows);
    }

    private static <T> List<String> largestFirst(Map<String, T> sums, ToDoubleFunction<T> size) {
        return sums.entrySet().stream().sorted(Comparator.comparingDouble((Map.Entry<String, T> e) ->
                -size.applyAsDouble(e.getValue())).thenComparing(Map.Entry::getKey)).map(Map.Entry::getKey).toList();
    }

    private static String[] line(String name, Map<String, Double> cells, List<String> columns, Group g) {
        List<String> row = new ArrayList<>(List.of(name));
        columns.forEach(c -> row.add(cells.containsKey(c) ? String.format(Locale.ROOT, "%.0f", cells.get(c)) : "."));
        row.add(String.format(Locale.ROOT, "%.0f", Grid.sum(cells)));
        row.add(g.aDay(Grid.sum(cells)));
        return row.toArray(String[]::new);
    }

    private static String[] row(Object... cells) {
        return Arrays.stream(cells).map(Object::toString).toArray(String[]::new);
    }

    /** Columns as wide as their widest cell: the first to the left, the others to the right. */
    private void table(List<String[]> rows) {
        int[] widths = new int[rows.getFirst().length];
        for (String[] row : rows) {
            for (int i = 0; i < row.length; i++) {
                widths[i] = Math.max(widths[i], row[i].length());
            }
        }
        for (String[] row : rows) {
            StringBuilder line = new StringBuilder("  ");
            for (int i = 0; i < row.length; i++) {
                String space = " ".repeat(widths[i] - row[i].length());
                line.append(i == 0 ? row[i] + space : "  " + space + row[i]);
            }
            out("%s", line.toString().stripTrailing());
        }
    }

    private void out(String format, Object... values) {
        text.append(String.format(Locale.ROOT, format, values)).append('\n');
    }

    private static <T> String join(Map<String, T> values, Function<T, String> value) {
        return String.join(", ", values.entrySet().stream().map(e -> e.getKey() + " " + value.apply(e.getValue())).toList());
    }

    /** The five largest sums and the rest as one. */
    private static String largest(Map<String, Double> sums) {
        List<String> order = largestFirst(sums, Double::doubleValue);
        double rest = order.stream().skip(5).mapToDouble(sums::get).sum();
        return String.join(", ", order.stream().limit(5).map(name -> name + " " + decimal(sums.get(name))).toList())
                + (order.size() > 5 ? ", others " + decimal(rest) : "");
    }

    private static int number(List<Entry> entries, Event event) {
        return (int) entries.stream().filter(e -> e.line.event() == event).count();
    }

    private static String count(long number, String thing) {
        return number + " " + thing + (number == 1 ? "" : "s");
    }

    private static String percent(long part, long whole) {
        return Math.round(100.0 * part / whole) + "%";
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String days(double days) {
        return decimal(days) + " days";
    }

    /** Seconds as {@code 3h05m}, {@code 14m} or {@code 40s}. */
    private static String clock(long seconds) {
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        return minutes < 60 ? minutes + "m" : String.format(Locale.ROOT, "%dh%02dm", minutes / 60, minutes % 60);
    }

    private static String clock(List<Double> seconds, Function<List<Double>, Double> pick) {
        return seconds.isEmpty() ? "-" : clock(Math.round(pick.apply(seconds)));
    }

    private static String real(List<Double> days, Function<List<Double>, Double> pick) {
        return days.isEmpty() ? "-" : decimal(pick.apply(days));
    }

    private static String whole(List<Double> days) {
        return days.isEmpty() ? "-" : String.format(Locale.ROOT, "%.0f", middle(days));
    }

    /** The middle value, or the mean of the two in the middle. */
    private static double middle(List<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        int half = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(half) : (sorted.get(half - 1) + sorted.get(half)) / 2;
    }
}
