package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Generalised arc consistency for a table, shared by {@link NaryTuplesConstraint} and
 * {@link NaryStarredTuplesConstraint}. For each scope variable, a {@link Column} holds the support
 * of each of its values as a bit set {@link #words} longs wide, bit {@code j} for the {@code j}-th
 * tuple, plus the tuples starred there, which support every value. Plain {@code long[]} words
 * rather than {@link java.util.BitSet}s, whose bookkeeping on every {@code or} cost more than the
 * words themselves on small tables.
 */
final class TupleSupportIndex {

    /** A tuple's cell at a variable, or {@code null} where the tuple is starred. */
    @FunctionalInterface
    interface Cells<T> {
        @Nullable Object cell(T tuple, Variable<?> variable);
    }

    /**
     * One variable's values' supports, found by offset from {@code min} when every value is an
     * {@link Integer} spanning at most {@link BinaryTableSupport#MAX_SPAN}, else by hash; and the
     * tuples starred at it, {@code null} when there are none.
     */
    private record Column(int min, long @Nullable [][] byOffset, @Nullable Map<Object, long[]> byValue,
                          long @Nullable [] starred) {
        long @Nullable [] support(Object value) {
            if (byOffset == null) return byValue.get(value);
            if (!(value instanceof Integer integer)) return null;
            long offset = (long) integer - min;
            return offset >= 0 && offset < byOffset.length ? byOffset[(int) offset] : null;
        }
    }

    private final Variable<?>[] variables;
    private final Column[] columns;
    private final int words;

    private TupleSupportIndex(Variable<?>[] variables, Column[] columns, int words) {
        this.variables = variables;
        this.columns = columns;
        this.words = words;
    }

    /** The index of {@code tuples} over {@code scope}, reading each cell through {@code cells}. */
    static <T> TupleSupportIndex of(@NonNull Collection<? extends Variable<?>> scope,
                                    @NonNull Collection<? extends T> tuples, @NonNull Cells<T> cells) {
        Variable<?>[] variables = scope.toArray(new Variable<?>[0]);
        int words = (tuples.size() + 63) >>> 6;
        List<Map<Object, long[]>> byValue = new ArrayList<>(variables.length);
        long[][] starred = new long[variables.length][];
        for (int k = 0; k < variables.length; k++) byValue.add(new LinkedHashMap<>());
        int position = 0;
        for (T tuple : tuples) {
            for (int k = 0; k < variables.length; k++) {
                Object value = cells.cell(tuple, variables[k]);
                long[] bits = value == null
                        ? (starred[k] == null ? starred[k] = new long[words] : starred[k])
                        : byValue.get(k).computeIfAbsent(value, key -> new long[words]);
                bits[position >>> 6] |= 1L << position;
            }
            position++;
        }
        Column[] columns = new Column[variables.length];
        for (int k = 0; k < variables.length; k++) columns[k] = column(byValue.get(k), starred[k]);
        return new TupleSupportIndex(variables, columns, words);
    }

    private static Column column(Map<Object, long[]> byValue, long @Nullable [] starred) {
        if (byValue.isEmpty()) return new Column(0, new long[0][], null, starred);   // starred in every tuple
        long min = Long.MAX_VALUE, max = Long.MIN_VALUE;
        for (Object value : byValue.keySet()) {
            if (!(value instanceof Integer integer)) return new Column(0, null, byValue, starred);
            min = Math.min(min, integer);
            max = Math.max(max, integer);
        }
        if (max - min >= BinaryTableSupport.MAX_SPAN) return new Column(0, null, byValue, starred);
        long[][] byOffset = new long[(int) (max - min + 1)][];
        for (Map.Entry<Object, long[]> entry : byValue.entrySet()) {
            byOffset[(int) ((Integer) entry.getKey() - min)] = entry.getValue();
        }
        return new Column((int) min, byOffset, null, starred);
    }

    /**
     * A tuple is live if each of its cells is starred or still in its variable's domain: the
     * intersection, across variables, of the starred tuples and the union of the live values'
     * supports. None live is infeasibility, checked one variable at a time so an early wipeout
     * skips the rest. Otherwise a variable with a live tuple starred at it keeps every value, and
     * any other drops each value whose support misses the live set.
     */
    Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        // Each variable's domain and the support of each of its values in iteration order, so the
        // second pass below reads them back instead of repeating every lookup.
        DiscreteDomain<?>[] domainOf = new DiscreteDomain<?>[variables.length];
        long[][][] supportOf = new long[variables.length][][];
        long[] live = new long[words];
        for (int position = 0; position < variables.length; position++) {
            Column column = columns[position];
            DiscreteDomain<?> dom = (DiscreteDomain<?>) domains.get(variables[position]);
            Collection<?> values = dom.asCollection();
            long[][] supports = new long[values.size()][];
            long[] union = position == 0 ? live : new long[words];
            if (column.starred() != null) System.arraycopy(column.starred(), 0, union, 0, words);
            int k = 0;
            for (Object value : values) {
                long[] support = column.support(value);
                supports[k++] = support;
                if (support != null) {
                    for (int w = 0; w < words; w++) union[w] |= support[w];
                }
            }
            domainOf[position] = dom;
            supportOf[position] = supports;
            long any = 0;
            for (int w = 0; w < words; w++) any |= position == 0 ? live[w] : (live[w] &= union[w]);
            if (any == 0) return Optional.empty();
        }

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int position = 0; position < variables.length; position++) {
            long[] starred = columns[position].starred();
            if (starred != null && intersects(starred, live)) continue;
            DiscreteDomain<?> dom = domainOf[position];
            long[][] supports = supportOf[position];
            List<Object> unsupported = null;
            int k = 0;
            for (Object value : dom.asCollection()) {
                long[] support = supports[k++];
                if (support == null || !intersects(support, live)) {
                    if (unsupported == null) unsupported = new ArrayList<>();
                    unsupported.add(value);
                }
            }
            if (unsupported != null) {
                var builder = dom.toBuilder();
                for (Object value : unsupported) builder.delete(value);
                updated.put(variables[position], builder.build());
            }
        }
        return Optional.of(updated);
    }

    private static boolean intersects(long[] support, long[] live) {
        for (int w = 0; w < live.length; w++) {
            if ((support[w] & live[w]) != 0) return true;
        }
        return false;
    }
}
