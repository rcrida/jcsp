package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.constraints.PropagationCost;

/**
 * The constraints waiting to propagate in one fixpoint: a first-in, first-out queue per {@link
 * PropagationCost} level, each entry naming a {@link FixpointConsistency.Run} and a constraint's
 * position in it. {@link #pop} takes the oldest entry of the cheapest level that has one, so a dear
 * constraint runs only once nothing cheaper is waiting. See ADR-0091.
 */
public final class PropagationQueue {
    private final long[][] items = new long[PropagationCost.values().length][16];
    private final int[] head = new int[items.length];
    private final int[] size = new int[items.length];
    /** Bit {@code l} set while level {@code l} has an entry. */
    private int nonEmpty;

    /** Queues constraint {@code position} of run {@code run} at {@code level}. */
    public void push(PropagationCost level, int run, int position) {
        int l = level.ordinal();
        long[] ring = items[l];
        if (size[l] == ring.length) {   // lengths stay powers of two, so a mask wraps an index
            long[] grown = new long[ring.length * 2];
            for (int k = 0; k < size[l]; k++) grown[k] = ring[(head[l] + k) & (ring.length - 1)];
            items[l] = ring = grown;
            head[l] = 0;
        }
        ring[(head[l] + size[l]) & (ring.length - 1)] = ((long) run << 32) | position;
        size[l]++;
        nonEmpty |= 1 << l;
    }

    /**
     * Takes the oldest entry of the cheapest level that has one: its run in the high 32 bits and
     * its position in the low, read back by {@link #run} and {@link #position}. {@code -1} when
     * nothing is queued.
     */
    public long pop() {
        if (nonEmpty == 0) return -1;
        int l = Integer.numberOfTrailingZeros(nonEmpty);
        long[] ring = items[l];
        long entry = ring[head[l]];
        head[l] = (head[l] + 1) & (ring.length - 1);
        if (--size[l] == 0) nonEmpty &= ~(1 << l);
        return entry;
    }

    /** The run of an entry {@link #pop} returned. */
    public static int run(long entry) {
        return (int) (entry >>> 32);
    }

    /** The position of an entry {@link #pop} returned. */
    public static int position(long entry) {
        return (int) entry;
    }
}
