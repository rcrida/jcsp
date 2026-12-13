package io.github.rcrida.jcsp.constraints.nary;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Value-level generalized-arc-consistency narrowing for {@code Σ coeffs[i]*vars[i] == bound} over
 * discrete domains — strictly stronger than {@link LinearBoundPropagation}'s own bounds-only
 * {@code EQ} pass, which only reasons about {@code totalMin}/{@code totalMax} and can leave a
 * value in a variable's domain that is numerically within range but not actually reachable by any
 * combination of the other variables' current values (e.g. {@code x1 ∈ {0,3}, x2 ∈ {0,5},
 * x1+x2==4}: bounds consistency sees the achievable range {@code [0,8]}, which contains {@code 4},
 * but no real combination of live values sums to it). {@link LinearBoundPropagation}'s {@code
 * LEQ}/{@code GEQ} passes need no such treatment for the same reason {@link
 * ExtremumPropagation#narrowMaxEqCoverage} documents for {@code max}/{@code min}: an inequality
 * only needs <em>some</em> achievable value to exist, and each variable's own true extreme is
 * always a real, currently-present value — no coverage gap is possible there. Only {@code EQ}
 * needs this.
 * <p>
 * {@link #computeSubsetSumCoverage} is a forward-backward DP over reachable partial sums, the same
 * shape as {@link RegularConstraint}'s forward-backward DP over reachable/productive automaton
 * states, just over achievable sums instead of DFA states: {@code forward[i]} is the set of sums
 * achievable using terms {@code 0..i-1}, {@code backward[i]} the mirror image using terms {@code
 * i..n-1}. A candidate value {@code v} for term {@code i} is GAC-supported iff {@code bound -
 * coeffs[i]*v} is expressible as {@code s1 + s2} for some {@code s1} reachable in {@code
 * forward[i]} and {@code s2} reachable in {@code backward[i+1]}.
 * <p>
 * Deliberately a pure array-level module (no {@link io.github.rcrida.jcsp.domains.Domain}/{@link
 * io.github.rcrida.jcsp.variables.Variable} dependency) — {@link LinearBoundPropagation} owns
 * extracting live values from real domains and narrowing them back, the same split {@link
 * ExtremumPropagation}'s own {@code narrowMaxEqCoverage}/{@code propagateEqCoverage} pair uses,
 * just carried one step further here since this class needs no {@code Domain}-level counterpart at
 * all.
 */
final class SubsetSumCoveragePropagation {
    private SubsetSumCoveragePropagation() {}

    /**
     * Cap on the achievable-sum range ({@code totalMax - totalMin + 1}) {@link
     * #computeSubsetSumCoverage} is willing to build reachability bitsets over. A nonzero integer
     * coefficient maps each of a variable's own distinct live values to a distinct point within
     * this range, so this single cap also bounds live-value enumeration cost per variable —
     * no separate per-domain cardinality guard is needed. Starting value chosen to comfortably
     * cover the XCSP3 competition corpus instances this pass was added for (targets in the
     * hundreds); revisit after benchmarking a wider corpus.
     */
    static final int MAX_REACHABLE_RANGE = 200_000;

    /**
     * Whether {@link #computeSubsetSumCoverage} is worth attempting: the achievable-sum range is
     * small enough for its reachability bitsets to stay bounded. Does <em>not</em> check the
     * operator itself — {@link LinearBoundPropagation} only calls this once it has already
     * restricted to the {@code EQ} case, the only one with a coverage gap to close.
     *
     * @param totalMin the constraint's own achievable minimum sum (as {@link
     *                  LinearBoundPropagation} already computes for its bounds pass)
     * @param totalMax the constraint's own achievable maximum sum
     */
    static boolean eligible(int totalMin, int totalMax) {
        long range = (long) totalMax - totalMin + 1;
        return range <= MAX_REACHABLE_RANGE;
    }

    /**
     * Forward-backward subset-sum DP. {@code values.get(i)} is term {@code i}'s own currently-live
     * values (parallel to {@code coeffs}); {@code minContribs[i]}/{@code maxContribs[i]} are each
     * term's own achievable contribution range ({@code coeffs[i]*v} minimized/maximized over its
     * <em>declared</em> domain — safe to pass a wider range than {@code values.get(i)}'s actual
     * live set, e.g. from before a sibling bounds-consistency pass narrowed it, since every real
     * {@code v} in {@code values.get(i)} was already in that wider domain and so still satisfies
     * {@code coeffs[i]*v >= minContribs[i]}, the invariant the DP's own offset arithmetic relies
     * on to keep every bitset index non-negative).
     *
     * @return {@link Optional#empty()} if no combination reaches {@code bound} at all (a case
     *         bounds consistency alone can miss for gapped domains); otherwise, for every term and
     *         parallel to its {@code values}, whether each value is retained, or {@code null} for a
     *         term that retains them all, so a caller can skip it — a term whose retained set
     *         comes back empty also signals infeasibility, since that term's own values were
     *         tested against a bound-consistent, in-range {@code bound}, so an empty result there
     *         is real, not an artifact of the initial range check
     */
    static Optional<boolean[][]> computeSubsetSumCoverage(
            List<int[]> values, int[] coeffs, int[] minContribs, int[] maxContribs, int bound) {
        int n = coeffs.length;

        // cumMin[i]/cumMax[i]: achievable range using terms 0..i-1 (forward[i]'s own offset/width).
        int[] cumMin = new int[n + 1];
        int[] cumMax = new int[n + 1];
        for (int i = 0; i < n; i++) {
            cumMin[i + 1] = cumMin[i] + minContribs[i];
            cumMax[i + 1] = cumMax[i] + maxContribs[i];
        }
        // sufMin[i]/sufMax[i]: achievable range using terms i..n-1 (backward[i]'s own offset/width).
        int[] sufMin = new int[n + 1];
        int[] sufMax = new int[n + 1];
        for (int i = n - 1; i >= 0; i--) {
            sufMin[i] = sufMin[i + 1] + minContribs[i];
            sufMax[i] = sufMax[i + 1] + maxContribs[i];
        }

        int[][] deltas = new int[n][];
        for (int i = 0; i < n; i++) deltas[i] = deltas(values.get(i), coeffs[i], minContribs[i]);

        long[][] forward = new long[n + 1][];
        forward[0] = new long[] {1L};
        for (int i = 0; i < n; i++) {
            forward[i + 1] = shiftedUnion(forward[i], deltas[i], Math.abs(coeffs[i]), cumMax[i + 1] - cumMin[i + 1] + 1);
        }

        long[][] backward = new long[n + 1][];
        backward[n] = new long[] {1L};
        for (int i = n - 1; i >= 0; i--) {
            backward[i] = shiftedUnion(backward[i + 1], deltas[i], Math.abs(coeffs[i]), sufMax[i] - sufMin[i] + 1);
        }

        boolean[][] kept = new boolean[n][];
        for (int i = 0; i < n; i++) {
            // v is supported when some a in forward[i] and b in backward[i + 1] have a + b = target,
            // the sum v leaves to the other terms. With backward[i + 1] reversed (bit last - b for b),
            // that is forward[i] meeting the reversal shifted by last - target, tested per value
            // with an early exit rather than building every a + b.
            int last = sufMax[i + 1] - sufMin[i + 1];
            long[] reversed = reversed(backward[i + 1], last + 1);
            int offset = cumMin[i] + sufMin[i + 1];

            int[] termValues = values.get(i);
            boolean[] keptForTerm = new boolean[termValues.length];
            int keptCount = 0;
            for (int k = 0; k < termValues.length; k++) {
                int shift = last - (bound - coeffs[i] * termValues[k] - offset);
                keptForTerm[k] = shift >= 0
                        ? meetsShifted(forward[i], reversed, shift)
                        : meetsShifted(reversed, forward[i], -shift);
                if (keptForTerm[k]) keptCount++;
            }
            if (keptCount == 0) return Optional.empty();
            kept[i] = keptCount == termValues.length ? null : keptForTerm;
        }

        return Optional.of(kept);
    }

    /**
     * Each value's contribution above the term's minimum, ascending. Distinct values give distinct
     * deltas for a nonzero coefficient; a zero one gives equal deltas, which {@link #shiftedUnion}
     * takes as one run of step zero.
     */
    private static int[] deltas(int[] values, int coeff, int minContrib) {
        int[] deltas = new int[values.length];
        for (int k = 0; k < values.length; k++) deltas[k] = coeff * values[k] - minContrib;
        Arrays.sort(deltas);
        return deltas;
    }

    /**
     * The union of {@code reachable} shifted by each of {@code deltas}, as a bit set {@code width}
     * bits wide. Deltas {@code step} apart are taken as one run and shifted by doubling, so a term
     * over an integer range costs about {@code log2} of its size in whole-word shifts rather than one
     * bit-by-bit pass per value.
     */
    private static long[] shiftedUnion(long[] reachable, int[] deltas, int step, int width) {
        long[] result = new long[wordsFor(width)];
        long[] run = new long[result.length];
        for (int start = 0, end; start < deltas.length; start = end) {
            end = start + 1;
            while (end < deltas.length && deltas[end] - deltas[end - 1] == step) end++;
            Arrays.fill(run, 0L);
            System.arraycopy(reachable, 0, run, 0, reachable.length);
            // run |= run << step, << 2·step, ... until it holds shifts 0, step, ..., (count - 1)·step.
            int count = end - start;
            int covered = 1;
            while (covered * 2 <= count) {
                orShifted(run, run, covered * step);
                covered *= 2;
            }
            if (covered < count) orShifted(run, run, (count - covered) * step);
            orShifted(run, result, deltas[start]);
        }
        return result;
    }

    /**
     * {@code bits} mirrored within {@code width} bits: bit {@code width - 1 - j} for each bit {@code j},
     * which must lie below {@code width}; {@code bits} is {@code width} bits wide, as the DP sizes it.
     */
    private static long[] reversed(long[] bits, int width) {
        int words = bits.length;
        long[] mirrored = new long[words];
        for (int w = 0; w < words; w++) mirrored[words - 1 - w] = Long.reverse(bits[w]);
        // mirrored holds bit j at words * 64 - 1 - j; move it down to width - 1 - j.
        int drop = words * 64 - width;
        if (drop == 0) return mirrored;
        long[] result = new long[words];
        for (int w = 0; w < words; w++) {
            result[w] = mirrored[w] >>> drop;
            if (w + 1 < words) result[w] |= mirrored[w + 1] << (64 - drop);
        }
        return result;
    }

    /** Whether some {@code a} has bit {@code a} of {@code left} and bit {@code a + shift} of {@code right}. */
    private static boolean meetsShifted(long[] left, long[] right, int shift) {
        int wordShift = shift >>> 6;
        int bitShift = shift & 63;
        for (int w = 0; w < left.length && w + wordShift < right.length; w++) {
            int r = w + wordShift;
            long aligned = right[r] >>> bitShift;
            if (bitShift != 0 && r + 1 < right.length) aligned |= right[r + 1] << (64 - bitShift);
            if ((left[w] & aligned) != 0) return true;
        }
        return false;
    }

    /**
     * {@code target |= source << shift}, dropping bits past {@code target}'s end. Walks downwards so
     * that {@code source} may be {@code target}: every write lands at or above the word being read,
     * and a word below has not been read yet.
     */
    private static void orShifted(long[] source, long[] target, int shift) {
        int wordShift = shift >>> 6;
        int bitShift = shift & 63;
        for (int i = Math.min(source.length - 1, target.length - 1 - wordShift); i >= 0; i--) {
            long word = source[i];
            int j = i + wordShift;
            target[j] |= word << bitShift;
            if (bitShift != 0 && j + 1 < target.length) target[j + 1] |= word >>> (64 - bitShift);
        }
    }

    private static int wordsFor(int bits) {
        return (bits + 63) >>> 6;
    }
}
