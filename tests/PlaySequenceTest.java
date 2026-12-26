package dev.qingying.viewer;

import static dev.qingying.viewer.PlaySequence.*;

/** Pure end-of-media policy checks. Times use the same monotonic millisecond scale as the player. */
public final class PlaySequenceTest {
    private static final long NOW = 4_800_000_123L;
    private static int checks;

    private static void check(boolean result, String message) {
        ++checks;
        if (!result) throw new AssertionError(message);
    }

    private static void decisions() {
        // Columns correspond to standalone, first, last and middle positions respectively.
        int[][] whenAuto = {
            {STOP, NEXT, STOP, NEXT},
            {REPLAY, REPLAY, REPLAY, REPLAY},
            {STOP, NEXT, FIRST, NEXT}
        };
        for (boolean automatic : new boolean[]{false, true}) {
            for (int mode : new int[]{NONE, SINGLE, LIST}) {
                for (int position = 0; position < 4; position++) {
                    boolean next = (position & 1) != 0;
                    boolean previous = (position & 2) != 0;
                    int expected = automatic ? whenAuto[mode][position] : (mode == SINGLE ? REPLAY : STOP);
                    String where = "mode=" + mode + ", auto=" + automatic + ", position=" + position;
                    PlaySequence q = new PlaySequence();
                    check(q.end(mode, automatic, next, previous, NOW) == expected, "Normal " + where);
                    q.setMinutes(-1, NOW);
                    check(!q.timedOut(NOW + 90_000_000L), "Wait for the actual end " + where);
                    check(q.end(mode, automatic, next, previous, NOW + 90_000_000L) == STOP,
                        "End-of-item timer supersedes repeat and next " + where);
                    check(q.until == 0 && q.end(mode, automatic, next, previous, NOW + 90_000_001L) == expected,
                        "End-of-item timer should be consumed once " + where);
                    q.setMinutes(15, NOW);
                    long deadline = NOW + 900_000L;
                    check(q.end(mode, automatic, next, previous, deadline - 1) == expected,
                        "Timer stopped early " + where);
                    check(q.until == deadline, "Timer was changed by an earlier end " + where);
                    check(q.end(mode, automatic, next, previous, deadline) == STOP && q.until == 0,
                        "Deadline must take priority " + where);
                    check(q.end(mode, automatic, next, previous, deadline + 1) == expected,
                        "Expired timer should not repeat " + where);
                }
            }
        }
    }

    private static void durations() {
        PlaySequence q = new PlaySequence();
        check(q.until == 0 && !q.continuing && !q.timedOut(NOW), "New sequence starts empty");
        for (int minutes = 1; minutes <= 720; minutes++) {
            long deadline = NOW + minutes * 60_000L;
            q.setMinutes(minutes, NOW);
            check(q.until == deadline, "Minutes-to-milliseconds conversion " + minutes);
            check(!q.timedOut(deadline - 1), "Before expiry " + minutes);
            check(q.timedOut(deadline), "Exact expiry " + minutes);
            check(q.timedOut(deadline + 150_000L), "Delayed wake " + minutes);
            q.setMinutes(0, NOW);
            check(q.until == 0 && !q.timedOut(deadline + 1), "Cancellation " + minutes);
        }
        q.setMinutes(30, NOW);
        for (int invalid : new int[]{-2, 721, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            try {
                q.setMinutes(invalid, NOW);
                throw new AssertionError("Invalid duration accepted " + invalid);
            } catch (IllegalArgumentException expected) {
                check(q.until == NOW + 1_800_000L, "Invalid input changed active timer");
            }
        }
    }

    private static void queue() {
        PlaySequence shared = new PlaySequence();
        shared.setMinutes(15, NOW);
        shared.continuing = true;
        check(shared.end(LIST, true, true, false, NOW + 240_000L) == NEXT, "First to second");
        check(shared.end(LIST, true, false, true, NOW + 420_000L) == FIRST, "Wrap to first");
        check(shared.end(SINGLE, true, true, false, NOW + 760_000L) == REPLAY, "Repeat current item");
        check(shared.continuing && shared.until == NOW + 900_000L, "Queue must share one deadline");
        check(shared.end(LIST, true, true, false, NOW + 920_000L) == STOP, "Wake after deadline");
        check(!shared.timedOut(NOW + 920_000L), "Consumed deadline was not cleared");
        shared.setMinutes(-1, NOW);
        shared.setMinutes(60, NOW + 500L);
        check(shared.end(NONE, true, true, false, NOW + 1000L) == NEXT, "Replace end-of-item timer");
        shared.setMinutes(1, NOW + 60_000L);
        check(shared.end(LIST, true, false, true, NOW + 120_000L) == STOP, "Replace running timer");
        shared.setMinutes(-1, NOW);
        shared.setMinutes(0, NOW + 500L);
        check(shared.end(SINGLE, false, false, false, NOW + 600L) == REPLAY, "Cancel end-of-item timer");
    }

    public static void main(String[] args) {
        decisions();
        durations();
        queue();
        System.out.println("PASS " + checks + " playback queue, repeat and sleep timer checks.");
    }
}
