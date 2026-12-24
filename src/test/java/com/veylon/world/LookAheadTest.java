package com.veylon.world;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The look-ahead queue by itself, with work that is only numbers: it knows no city. Time is a clock
 * the test turns, so every frame is the same on any host.
 */
class LookAheadTest {
    private long now;
    /** What asking the clock costs: a whole frame's budget lets one unit run, nothing lets all. */
    private long tick = LookAhead.FRAME_NANOS;
    private final LookAhead ahead = new LookAhead(() -> now += tick);
    private int asked;

    /** Work that notes what it plans and holds it for ever, or until it is told to forget. */
    private final class Numbers implements LookAhead.Kind {
        final Set<Long> done = new HashSet<>();
        final List<Long> order = new ArrayList<>();
        final Set<Long> failing = new HashSet<>(), opening = new HashSet<>();
        int tried;

        @Override public boolean ready(long key) { return done.contains(key); }

        @Override public boolean plan(long key) {
            tried++;
            if (failing.contains(key)) { throw new IllegalStateException("no plan for " + key); }
            done.add(key);
            order.add(key);
            return opening.contains(key);
        }
    }

    private final Numbers numbers = new Numbers();

    private void wishes(BiConsumer<TravelWindow, LookAhead> wish) {
        ahead.begin(List.of((window, queue) -> {
            asked++;
            wish.accept(window, queue);
        }));
    }

    private void stand() { stand(8); }

    private void stand(float x) { ahead.frame(x, 8, 7); }

    @Test
    void theMostUrgentGoesFirstEqualOnesAsOfferedAndOneUnitAFrameAtLeast() {
        wishes((w, q) -> {
            for (long key : new long[]{50, 30, 31, 10, 32}) { q.offer(numbers, key, (int) (key / 10), 0); }
        });
        for (int left = 4; left >= 0; left--) {
            stand();
            assertEquals(left, ahead.queued(), "a budget long spent still lets one unit start");
        }
        assertEquals(List.of(10L, 30L, 31L, 32L, 50L), numbers.order);
        stand();
        assertEquals(1, asked, "a player who stands is asked about once");
    }

    /** Two sources that know nothing of each other's kinds: nearer ground goes first, then the order on it. */
    @Test
    void sourcesShareOneMeasureOfNeed() {
        LookAhead.Source first = (w, q) -> {
            for (int steps = 2; steps >= 0; steps--) {
                for (int order = 7; order >= 0; order -= 7) { q.offer(numbers, 100 * steps + order, steps, order); }
            }
        };
        LookAhead.Source second = (w, q) -> {
            for (int steps = 0; steps <= 2; steps++) { q.offer(numbers, 100 * steps + 3, steps, 3); }
        };
        ahead.begin(List.of(first, second));
        for (int i = 0; i < 9; i++) { stand(); }
        assertEquals(List.of(0L, 3L, 7L, 100L, 103L, 107L, 200L, 203L, 207L), numbers.order);
    }

    @Test
    void aFrameStartsUnitsUntilItsBudgetIsSpentAndNeverCutsOneShort() {
        tick = LookAhead.FRAME_NANOS / 4;
        wishes((w, q) -> { for (long key = 0; key < 10; key++) { q.offer(numbers, key, 0, 0); } });
        stand();
        assertEquals(4, numbers.order.size(), "started at 0, 1/4, 1/2 and 3/4 of the budget");
        stand();
        assertEquals(8, numbers.order.size());
        stand();
        assertEquals(10, numbers.order.size());
    }

    @Test
    void whatSomebodyPlannedMeanwhileIsNotPlannedAgainAndCostsNoUnit() {
        wishes((w, q) -> { for (long key = 0; key < 5; key++) { q.offer(numbers, key, 0, 0); } });
        stand();
        numbers.done.addAll(List.of(1L, 2L, 3L));
        stand();
        assertEquals(List.of(0L, 4L), numbers.order);
        assertEquals(0, ahead.queued());
    }

    @Test
    void aUnitThatOpensMoreHasTheSourcesAskedAgain() {
        numbers.opening.add(1L);
        wishes((w, q) -> {
            q.offer(numbers, 1, 5, 0);
            if (numbers.ready(1)) { q.offer(numbers, 2, 0, 0); }
            q.offer(numbers, 3, 9, 0);
        });
        for (int i = 0; i < 3; i++) { stand(); }
        assertEquals(List.of(1L, 2L, 3L), numbers.order, "what became nameable took its place by priority");
        assertEquals(2, asked);
    }

    @Test
    void aUnitThatThrowsEndsNoFrameIsNotTriedAgainAndLeavesTheThrowingToWhoeverNeedsIt() {
        numbers.failing.add(1L);
        wishes((w, q) -> { for (long key = 0; key < 3; key++) { q.offer(numbers, key, 0, 0); } });
        for (int i = 0; i < 10; i++) { ahead.frame(8 + 16 * i, 8, 7); }
        assertEquals(List.of(0L, 2L), numbers.order);
        assertEquals(3, numbers.tried, "once each, though the sources offered it in every chunk");
        assertEquals(1, ahead.failures());
        assertTrue(asked >= 10);
        ahead.begin(List.of((w, q) -> q.offer(numbers, 1, 0, 0)));
        stand();
        assertEquals(4, numbers.tried, "another world may try it");
    }

    @Test
    void theFailuresRememberedAreBounded() {
        for (long key = 0; key < 3 * LookAhead.MAX_REFUSED; key++) { numbers.failing.add(key); }
        wishes((w, q) -> { for (long key = 0; key < 3 * LookAhead.MAX_REFUSED; key++) { q.offer(numbers, key, 0, 0); } });
        for (int i = 0; i < 1_000; i++) { stand(); }
        assertEquals(0, ahead.queued(), "every one was tried and dropped");
        assertEquals(3 * LookAhead.MAX_REFUSED, numbers.tried);
    }

    @Test
    void theQueueStopsAtItsCapKeepsTheMostUrgentAndComesBackForTheRest() {
        int offered = 3 * LookAhead.MAX_QUEUED;
        wishes((w, q) -> {
            for (long key = 0; key < offered; key++) {
                q.offer(numbers, key, (int) (offered - key), 0);
                assertTrue(q.queued() <= LookAhead.MAX_QUEUED);
            }
        });
        stand();
        assertEquals(LookAhead.MAX_QUEUED - 1, ahead.queued());
        for (int i = 1; i < offered; i++) { stand(); }
        assertEquals(offered, numbers.order.size(), "one unit a frame, none lost");
        for (int i = 0; i < offered; i++) { assertEquals(offered - 1L - i, numbers.order.get(i), "in the order of need"); }
        stand();
        assertEquals(3, asked, "asked again only when the queue was empty");
    }

    /** Whether a unit opens more work or not, and whether the wishes fit the queue or not. */
    @Test
    void aWindowThatWantsMoreThanTheCachesHoldDoesNotPlanForEver() {
        for (boolean opens : new boolean[]{false, true}) {
            for (int wanted : new int[]{9, 2 * LookAhead.MAX_QUEUED}) {
                // Keeps the last eight, so one of nine is always missing.
                List<Long> kept = new ArrayList<>();
                LookAhead.Kind forgetful = new LookAhead.Kind() {
                    @Override public boolean ready(long key) { return kept.contains(key); }
                    @Override public boolean plan(long key) {
                        numbers.tried++;
                        kept.add(key);
                        if (kept.size() > 8) { kept.removeFirst(); }
                        return opens;
                    }
                };
                wishes((w, q) -> { for (long key = 0; key < wanted; key++) { q.offer(forgetful, key, 0, 0); } });
                String what = wanted + " wanted, a unit opens more: " + opens;
                for (int pass = 0; pass < 2; pass++) {
                    numbers.tried = 0;
                    // The second window is the next chunk's, which gets as much again.
                    for (int i = 0; i < 5_000; i++) { stand(8 + 16 * pass); }
                    assertEquals(0, ahead.queued(), what);
                    assertTrue(numbers.tried > 0 && numbers.tried <= LookAhead.MAX_A_WINDOW, what + ": planned " + numbers.tried);
                    int before = asked;
                    stand(8 + 16 * pass);
                    assertEquals(before, asked, what + ": and asks nobody any more");
                }
            }
        }
    }

    @Test
    void aJumpDropsWhatTheWayWantedAndAsksWhereThePlayerIsNow() {
        wishes((w, q) -> { for (long key = 0; key < 9; key++) { q.offer(numbers, w.centreX() * 100L + key, 0, 0); } });
        stand();
        assertEquals(8, ahead.queued());
        ahead.frame(1_000, 8, 7);
        assertEquals(8, ahead.queued());
        assertEquals(List.of(0L, 99_200L), numbers.order, "nothing more of the place left behind");
        ahead.begin(List.of());
        assertEquals(0, ahead.queued(), "another world starts empty");
        stand();
        assertEquals(2, numbers.order.size(), "and one without sources plans nothing");
    }

    @Test
    void anIdleFrameAllocatesNothingAndAsksNobody() {
        wishes((w, q) -> { for (long key = 0; key < 20; key++) { q.offer(numbers, key, 0, 0); } });
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId(), before = 0;
        int frames = 30_000;
        for (int i = -5_000; i < frames; i++) {
            if (i == 0) { before = bean.getThreadAllocatedBytes(thread); }
            // On the spot and back and forth inside a chunk, too little to tell a heading.
            ahead.frame(8 + (i & 3) * .5f, 8, 7);
        }
        long allocated = bean.getThreadAllocatedBytes(thread) - before;
        assertEquals(1, asked);
        assertTrue(allocated < 4_096, frames + " idle frames allocated " + allocated + " bytes");
    }
}
