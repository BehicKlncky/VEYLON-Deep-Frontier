package com.veylon.world;

import java.util.List;
import java.util.function.LongSupplier;

/**
 * Plans ahead of the traveller (0.9.2 milestone 06): a small queue of pure planning work, done a
 * little in every frame before chunk generation or a tick needs it.
 *
 * <p><b>It decides only when, never what.</b> A unit of work is a plan that is a function of the seed
 * and a key, asked for through the same accessor everybody else uses, which keeps it in its bounded
 * cache. Whoever needs a plan the queue has not reached builds it on the spot as if there were no
 * queue, and no game code may ask whether a plan is there. So the clock, the frame rate and the
 * order of the work change no block, no person and no save. The queue draws no random number,
 * generates no chunk and touches no ledger, and nothing that does may be put in it.
 *
 * <p><b>What it knows.</b> Nothing about cities. A {@link Source} looks at the {@link TravelWindow} and
 * offers units, each a {@link Kind}, a key and how soon it is needed; a kind says whether a key is done
 * and does one. A new sort of plan is a new kind that some source offers. All sources share one
 * measure of need, {@link TravelWindow#steps}, so no source has to know what the others offer.
 *
 * <p><b>What it costs.</b> The sources are asked only when the player enters another chunk, turns,
 * jumps or changes the render distance, and again when a unit has opened up more; the list they give
 * replaces the one before. A frame starts units until {@link #FRAME_NANOS} have passed, the first
 * whatever the time, and never cuts one short, so it takes at most that and one unit. With an empty
 * queue a frame is a few comparisons and allocates nothing.
 *
 * <p><b>What is bounded.</b> At most {@link #MAX_QUEUED} units wait; when more are offered the least
 * urgent are left out and asked for again once the queue is empty. One window has at most
 * {@link #MAX_A_WINDOW} units started for it. A unit that throws is remembered,
 * the last {@link #MAX_REFUSED} of them, and not tried again: the caller that really needs the plan
 * meets the exception as it always did. Main thread only.
 */
public final class LookAhead {
    /** Units waiting at once; the runtime snapshot's {@code plansAhead} cap. */
    public static final int MAX_QUEUED = 256;
    /** Units remembered as failed. */
    static final int MAX_REFUSED = 64;
    /** No unit is started once a frame has planned this long. */
    public static final long FRAME_NANOS = 1_000_000;
    /**
     * Units started for one window at most; the rest is left to whoever needs it. A window that wants
     * more than the caches hold drops plans as it makes them and would otherwise plan for ever, with
     * the player standing still. The city's widest view wants about 400.
     */
    static final int MAX_A_WINDOW = 4 * MAX_QUEUED;

    /** One sort of planning work. */
    public interface Kind {
        /** Whether a key's plan is cached, marking it as just used, since the window still wants it. Plans nothing. */
        boolean ready(long key);

        /** Plans a key, whole. Returns whether that lets the sources offer work they could not name before. */
        boolean plan(long key);
    }

    /** Knows what a stretch of the world will need. */
    public interface Source {
        /** Offers, through {@link #offer}, the work the window wants. Plans nothing. */
        void wish(TravelWindow window, LookAhead queue);
    }

    private final LongSupplier clock;
    private final TravelWindow window = new TravelWindow();
    private List<Source> sources = List.of();
    private final Kind[] kinds = new Kind[MAX_QUEUED];
    private final long[] keys = new long[MAX_QUEUED];
    /** The steps above, then the order in the row, the order of the offers below. */
    private final long[] ranks = new long[MAX_QUEUED];
    private int queued, offers;
    /** Units started since the window last changed. */
    private int started;
    /** The sources must be asked again; some of what they offered did not fit. */
    private boolean stale, cut;
    private final Kind[] refusedKinds = new Kind[MAX_REFUSED];
    private final long[] refusedKeys = new long[MAX_REFUSED];
    private int refused;
    private int failures;

    /** @param clock nanoseconds, {@code System::nanoTime} but in a test that wants every frame alike */
    public LookAhead(LongSupplier clock) {
        this.clock = clock;
    }

    /** Starts over for another world, whose sources these are; none for a world with nothing to plan. */
    public void begin(List<Source> sources) {
        this.sources = List.copyOf(sources);
        window.reset();
        clear();
        java.util.Arrays.fill(refusedKinds, null);
        refused = failures = 0;
    }

    private void clear() {
        java.util.Arrays.fill(kinds, null);
        queued = offers = started = 0;
        stale = cut = false;
    }

    /**
     * One frame's planning, with the player at a point and streaming keeping {@code radius} chunks
     * round it.
     */
    public void frame(float x, float z, int radius) {
        if (sources.isEmpty()) { return; }
        if (window.follow(x, z, radius)) {
            if (window.jumped()) { clear(); }
            stale = true;
            started = 0;
        }
        if (!stale && queued == 0 && !cut) { return; }
        long start = clock.getAsLong();
        do {
            if (stale) { ask(); }
            int next = next();
            if (next < 0 && cut) {
                ask();
                next = next();
            }
            if (next < 0 || started == MAX_A_WINDOW) {
                clear(); // idle until the window changes
                return;
            }
            started++;
            Kind kind = kinds[next];
            long key = keys[next];
            remove(next);
            try {
                stale |= kind.plan(key);
            } catch (RuntimeException e) {
                refuse(kind, key);
            }
        } while (clock.getAsLong() - start < FRAME_NANOS);
    }

    /** Units waiting; never above {@link #MAX_QUEUED}. */
    public int queued() {
        return queued;
    }

    /** Whether a unit waits that the streamed square itself needs, not only the way ahead of it. */
    public boolean lacksNow() {
        for (int i = 0; i < queued; i++) {
            if (ranks[i] >>> 48 == 0) { return true; }
        }
        return false;
    }

    /** Units that threw in this world. For tests: a frame passes over them and nothing else tells. */
    public int failures() {
        return failures;
    }

    // ---- the queue ---------------------------------------------------------------------------

    private void ask() {
        java.util.Arrays.fill(kinds, null);
        queued = offers = 0;
        stale = cut = false;
        for (int i = 0; i < sources.size(); i++) { sources.get(i).wish(window, this); }
    }

    /**
     * Offers one unit, for a source inside {@link Source#wish}. What is ready or has failed is passed
     * over. The ground needed soonest goes first, whichever source names it; on the same ground the
     * lowest order goes first, and equal ones as offered.
     *
     * @param steps how soon the ground is needed, as {@link TravelWindow#steps} measures it; at most 32,767
     * @param order the unit's turn among those of the same steps, 0 to 65,535
     */
    public void offer(Kind kind, long key, int steps, int order) {
        if (kind.ready(key) || isRefused(kind, key)) { return; }
        long rank = (long) steps << 48 | (long) order << 32 | offers++;
        int slot = queued;
        if (queued == MAX_QUEUED) {
            cut = true;
            slot = 0;
            for (int i = 1; i < queued; i++) {
                if (ranks[i] > ranks[slot]) { slot = i; }
            }
            if (ranks[slot] < rank) { return; }
        } else {
            queued++;
        }
        kinds[slot] = kind;
        keys[slot] = key;
        ranks[slot] = rank;
    }

    /** The most urgent unit that nobody has planned meanwhile, or -1; the ones somebody has are dropped. */
    private int next() {
        while (queued > 0) {
            int best = 0;
            for (int i = 1; i < queued; i++) {
                if (ranks[i] < ranks[best]) { best = i; }
            }
            if (!kinds[best].ready(keys[best])) { return best; }
            remove(best);
        }
        return -1;
    }

    private void remove(int slot) {
        queued--;
        kinds[slot] = kinds[queued];
        keys[slot] = keys[queued];
        ranks[slot] = ranks[queued];
        kinds[queued] = null;
    }

    private void refuse(Kind kind, long key) {
        failures++;
        refusedKinds[refused % MAX_REFUSED] = kind;
        refusedKeys[refused % MAX_REFUSED] = key;
        refused = (refused + 1) % MAX_REFUSED;
    }

    private boolean isRefused(Kind kind, long key) {
        for (int i = 0; i < MAX_REFUSED; i++) {
            if (refusedKinds[i] == kind && refusedKeys[i] == key) { return true; }
        }
        return false;
    }
}
