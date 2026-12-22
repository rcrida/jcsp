package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.NonFinal;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Generalised arc consistency for a two-variable table, indexed by value rather than by tuple: each
 * value of one variable holds a bit mask of the other variable's values it is paired with, so a
 * value is supported when its mask meets the mask of the other variable's current domain. Each value
 * also remembers the word where it last found support (a residue), so a check usually reads one
 * word. {@link NaryTuplesConstraint}'s tuple-indexed propagation instead ORs a mask over every
 * tuple for each value in a domain, on every call.
 * <p>
 * Built only when every value is an {@link Integer} and each variable's values span at most {@link
 * #MAX_SPAN}, so a value finds its bit by array offset rather than hashing. Immutable but for the
 * residues, which are written without synchronisation: a stale or raced residue only starts the
 * search for support at a different word.
 */
final class BinaryTableSupport {
    /** The widest range of one variable's values that is indexed by array offset. */
    static final int MAX_SPAN = 1 << 20;

    private final Variable<?> first;
    private final Variable<?> second;
    private final Side firstSide;
    private final Side secondSide;

    private BinaryTableSupport(Variable<?> first, Variable<?> second, Side firstSide, Side secondSide) {
        this.first = first;
        this.second = second;
        this.firstSide = firstSide;
        this.secondSide = secondSide;
    }

    /**
     * The support index for a table over {@code variables}, or {@link Optional#empty()} unless there
     * are exactly two and their values qualify.
     */
    static Optional<BinaryTableSupport> of(@NonNull List<Variable<?>> variables, @NonNull Collection<Valuation> tuples) {
        if (variables.size() != 2) return Optional.empty();
        Variable<?> first = variables.get(0);
        Variable<?> second = variables.get(1);
        List<Object> firstValues = new ArrayList<>(tuples.size());
        List<Object> secondValues = new ArrayList<>(tuples.size());
        for (Valuation tuple : tuples) {
            firstValues.add(tuple.getValue(first).orElseThrow());
            secondValues.add(tuple.getValue(second).orElseThrow());
        }
        Optional<Side> firstSide = Side.of(firstValues);
        Optional<Side> secondSide = Side.of(secondValues);
        if (firstSide.isEmpty() || secondSide.isEmpty()) return Optional.empty();
        Side a = firstSide.get();
        Side b = secondSide.get();
        a.pairWith(b);
        b.pairWith(a);
        for (int t = 0; t < firstValues.size(); t++) {
            int bitA = a.bitOf(firstValues.get(t));
            int bitB = b.bitOf(secondValues.get(t));
            a.partners[bitA][bitB >>> 6] |= 1L << bitB;
            b.partners[bitB][bitA >>> 6] |= 1L << bitA;
        }
        return Optional.of(new BinaryTableSupport(first, second, a, b));
    }

    /** The same contract and result as {@link NaryTuplesConstraint#propagate}. */
    Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        DiscreteDomain<?> firstDomain = (DiscreteDomain<?>) domains.get(first);
        DiscreteDomain<?> secondDomain = (DiscreteDomain<?>) domains.get(second);
        long[] firstMask = firstSide.mask(firstDomain);
        long[] secondMask = secondSide.mask(secondDomain);
        List<Object> firstUnsupported = firstSide.unsupported(firstDomain, secondMask);
        if (firstUnsupported.size() == firstDomain.size()) return Optional.empty();
        List<Object> secondUnsupported = secondSide.unsupported(secondDomain, firstMask);
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        prune(updated, first, firstDomain, firstUnsupported);
        prune(updated, second, secondDomain, secondUnsupported);
        return Optional.of(updated);
    }

    /**
     * Whether {@link #propagate} would find no pair of values left: a test for the first variable's
     * first value with a partner, without building the pruned domains.
     */
    boolean noneLive(@NonNull Map<Variable<?>, Domain<?>> domains) {
        long[] secondMask = secondSide.mask((DiscreteDomain<?>) domains.get(second));
        for (Object value : ((DiscreteDomain<?>) domains.get(first)).asCollection()) {
            int bit = firstSide.bitOf(value);
            if (bit >= 0 && firstSide.meets(bit, secondMask)) return false;
        }
        return true;
    }

    private static void prune(Map<Variable<?>, Domain<?>> updated, Variable<?> variable,
                              DiscreteDomain<?> domain, List<Object> unsupported) {
        if (unsupported.isEmpty()) return;
        var builder = domain.toBuilder();
        for (Object value : unsupported) builder.delete(value);
        updated.put(variable, builder.build());
    }

    /** One variable's values: the bit each is numbered by, and the other variable's partners of each. */
    private static final class Side {
        private final int min;
        /** {@code bitOf[value - min]}: the value's bit, or {@code -1} for one the table never uses. */
        private final int[] bitOf;
        private final int bits;
        @NonFinal private long[][] partners = new long[0][];
        @NonFinal private int[] residue = new int[0];

        private Side(int min, int[] bitOf, int bits) {
            this.min = min;
            this.bitOf = bitOf;
            this.bits = bits;
        }

        static Optional<Side> of(List<Object> values) {
            long min = Long.MAX_VALUE;
            long max = Long.MIN_VALUE;
            for (Object value : values) {
                if (!(value instanceof Integer integer)) return Optional.empty();
                min = Math.min(min, integer);
                max = Math.max(max, integer);
            }
            if (max - min >= MAX_SPAN) return Optional.empty();
            int[] bitOf = new int[(int) (max - min + 1)];
            Arrays.fill(bitOf, -1);
            int bits = 0;
            for (Object value : values) {
                int offset = (int) ((Integer) value - min);
                if (bitOf[offset] < 0) bitOf[offset] = bits++;
            }
            return Optional.of(new Side((int) min, bitOf, bits));
        }

        void pairWith(Side other) {
            partners = new long[bits][(other.bits + 63) >>> 6];
            residue = new int[bits];
        }

        int bitOf(Object value) {
            if (!(value instanceof Integer integer)) return -1;
            long offset = (long) integer - min;
            return offset >= 0 && offset < bitOf.length ? bitOf[(int) offset] : -1;
        }

        /** The bits of {@code domain}'s values that the table uses. */
        long[] mask(DiscreteDomain<?> domain) {
            long[] mask = new long[(bits + 63) >>> 6];
            for (Object value : domain.asCollection()) {
                int bit = bitOf(value);
                if (bit >= 0) mask[bit >>> 6] |= 1L << bit;
            }
            return mask;
        }

        /** {@code domain}'s values with no partner in {@code otherMask}. */
        List<Object> unsupported(DiscreteDomain<?> domain, long[] otherMask) {
            List<Object> unsupported = new ArrayList<>();
            for (Object value : domain.asCollection()) {
                int bit = bitOf(value);
                if (bit < 0 || !meets(bit, otherMask)) unsupported.add(value);
            }
            return unsupported;
        }

        private boolean meets(int bit, long[] otherMask) {
            long[] mine = partners[bit];
            int last = residue[bit];
            if ((mine[last] & otherMask[last]) != 0) return true;
            for (int word = 0; word < mine.length; word++) {
                if ((mine[word] & otherMask[word]) != 0) {
                    residue[bit] = word;
                    return true;
                }
            }
            return false;
        }
    }
}
