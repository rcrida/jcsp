package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.solver.local.RaceLocalSolver;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Singular;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * An n-ary constraint defined by a set of permitted tuples: the combined values of the
 * constrained variables must match one of the allowed {@link Valuation}s.
 * <p>
 * Each tuple is expressed as a {@link Valuation}, so variable order is irrelevant; {@link #of} keeps
 * each as {@link Valuation#copyOf}, which holds no solve state.
 * All tuples must contain exactly the same variable set.
 * For partial assignments the constraint is optimistically satisfied.
 * <p>
 * Equivalent to MiniZinc's {@code table(x, t)} constraint.
 * <p>
 * The hash code is computed once and cached: it covers every tuple, and a problem rebuilt with this
 * constraint (as branch-and-bound does for each objective bound) hashes it again.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true, cacheStrategy = EqualsAndHashCode.CacheStrategy.LAZY)
public class NaryTuplesConstraint extends NaryConstraint implements Propagatable {
    @Getter @Singular Set<Valuation> tuples;

    /**
     * Lazily-built, immutable inverted index from {@link #tuples}: each variable's {@link Column}
     * gives, per value, a bit set over tuple positions with bit {@code j} set iff {@code tuples}'
     * {@code j}-th tuple assigns {@code v = val}. Computed once
     * per constraint instance (a pure function of the immutable {@link #tuples} field) and read-only
     * thereafter, so it's safe to share across concurrently-executing search threads (e.g. {@link
     * RaceLocalSolver} runs multiple local-search strategies over the
     * same constraint objects in parallel) with no synchronization beyond the initial
     * compare-and-set -- unlike classic STR2 (Lecoutre 2011), which relies on a mutable
     * "current tuple list" restored via search-backtracking hooks, a shape that doesn't fit this
     * codebase's stateless {@code propagate(domains) -> domains} contract or its concurrent-solving
     * usage. Excluded from {@code equals}/{@code hashCode} (mirrors {@link #tuples} itself already
     * determining constraint identity) and from the {@code @SuperBuilder}-generated builder, since a
     * field with a direct initializer and no {@code @Builder.Default} is a Lombok-builder-invisible
     * derived field, not a settable one -- exactly what's wanted here (every instance starts with its
     * own fresh, empty cache).
     */
    @EqualsAndHashCode.Exclude
    private final AtomicReference<TupleIndex> supportIndex = new AtomicReference<>();

    /**
     * {@link #supportIndex}'s content: the variables in {@link #getVariables()} order, and for each
     * a {@link Column} of its values' supports as bit sets {@code words} long, bit {@code j} for the
     * {@code j}-th tuple. Plain {@code long[]} words rather than {@link java.util.BitSet}s, whose bookkeeping
     * on every {@code or} cost more than the words themselves on small tables.
     */
    private record TupleIndex(Variable<?>[] variables, Column[] columns, int words) {
    }

    /**
     * One variable's values' supports, found by offset from {@code min} when every value is an
     * {@link Integer} spanning at most {@link BinaryTableSupport#MAX_SPAN}, else by hash.
     */
    private record Column(int min, long @Nullable [][] byOffset, @Nullable Map<Object, long[]> byValue) {
        long @Nullable [] support(Object value) {
            if (byOffset == null) return byValue.get(value);
            if (!(value instanceof Integer integer)) return null;
            long offset = (long) integer - min;
            return offset >= 0 && offset < byOffset.length ? byOffset[(int) offset] : null;
        }
    }
    /**
     * {@link BinaryTableSupport}'s value-indexed support when this is a two-variable table of
     * integers, else empty; built once, on first propagation, like {@link #supportIndex}.
     */
    @EqualsAndHashCode.Exclude
    private final AtomicReference<Optional<BinaryTableSupport>> binarySupport = new AtomicReference<>();

    private Optional<BinaryTableSupport> binarySupport() {
        Optional<BinaryTableSupport> existing = binarySupport.get();
        if (existing != null) return existing;
        binarySupport.compareAndSet(null, BinaryTableSupport.of(List.copyOf(getVariables()), tuples));
        return binarySupport.get();
    }

    private TupleIndex supportIndex() {
        TupleIndex existing = supportIndex.get();
        if (existing != null) return existing;
        supportIndex.compareAndSet(null, buildSupportIndex());
        return supportIndex.get();
    }

    private TupleIndex buildSupportIndex() {
        Variable<?>[] variables = getVariables().toArray(new Variable<?>[0]);
        int words = (tuples.size() + 63) >>> 6;
        List<Map<Object, long[]>> byValue = new ArrayList<>(variables.length);
        for (int k = 0; k < variables.length; k++) byValue.add(new LinkedHashMap<>());
        int position = 0;
        for (Valuation tuple : tuples) {
            for (int k = 0; k < variables.length; k++) {
                Object value = tuple.getValue(variables[k]).orElseThrow();
                byValue.get(k).computeIfAbsent(value, key -> new long[words])[position >>> 6] |= 1L << position;
            }
            position++;
        }
        Column[] columns = new Column[variables.length];
        for (int k = 0; k < variables.length; k++) columns[k] = column(byValue.get(k));
        return new TupleIndex(variables, columns, words);
    }

    private static Column column(Map<Object, long[]> byValue) {
        long min = Long.MAX_VALUE, max = Long.MIN_VALUE;
        for (Object value : byValue.keySet()) {
            if (!(value instanceof Integer integer)) return new Column(0, null, byValue);
            min = Math.min(min, integer);
            max = Math.max(max, integer);
        }
        if (max - min >= BinaryTableSupport.MAX_SPAN) return new Column(0, null, byValue);
        long[][] byOffset = new long[(int) (max - min + 1)][];
        for (Map.Entry<Object, long[]> entry : byValue.entrySet()) {
            byOffset[(int) ((Integer) entry.getKey() - min)] = entry.getValue();
        }
        return new Column((int) min, byOffset, null);
    }

    public static NaryTuplesConstraint of(@NonNull Set<? extends Valuation> tuples) {
        assert !tuples.isEmpty() : "tuples must not be empty";
        Set<Variable<?>> variables = tuples.iterator().next().variables();
        assert tuples.stream().allMatch(tuple -> tuple.variables().equals(variables))
                : "all tuples must contain exactly the same variables";
        return NaryTuplesConstraint.builder()
                .variables(variables)
                .tuples(tuples.stream().map(Valuation::copyOf).toList())
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        return tuples.contains(assignment.partialValuation(getVariables()));
    }

    /**
     * Generalised arc consistency for the table constraint, via {@link #supportIndex}: a tuple is
     * "live" if every one of its values is still present in the corresponding variable's domain --
     * computed here as the bit-set intersection, across every variable, of the union of that
     * variable's currently-live values' own support bitsets. If the intersection is empty no tuple
     * remains live and the constraint is infeasible (checked incrementally, one variable at a time,
     * so an early domain wipeout skips building the rest). Otherwise, for each variable, any domain
     * value whose own support bitset doesn't intersect the live set has no support and is pruned.
     * <p>
     * A two-variable table of integers goes to {@link BinaryTableSupport} instead, which prunes the
     * same values without a pass over every tuple.
     */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Optional<BinaryTableSupport> binary = binarySupport();
        return binary.isPresent() ? binary.get().propagate(domains) : propagateByTuples(domains);
    }

    /** {@link #propagate} by the tuple-indexed {@link #supportIndex}, whatever the arity. */
    Optional<Map<Variable<?>, Domain<?>>> propagateByTuples(@NonNull Map<Variable<?>, Domain<?>> domains) {
        TupleIndex index = supportIndex();
        Variable<?>[] variables = index.variables();
        int words = index.words();
        // Each variable's domain and the support of each of its values in iteration order, so the
        // second pass below reads them back instead of repeating every lookup.
        DiscreteDomain<?>[] domainOf = new DiscreteDomain<?>[variables.length];
        long[][][] supportOf = new long[variables.length][][];
        long[] live = new long[words];
        for (int position = 0; position < variables.length; position++) {
            Column column = index.columns()[position];
            DiscreteDomain<?> dom = (DiscreteDomain<?>) domains.get(variables[position]);
            Collection<?> values = dom.asCollection();
            long[][] supports = new long[values.size()][];
            long[] union = position == 0 ? live : new long[words];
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

    /**
     * {@link #propagate} already reports infeasibility purely from {@code liveTuples} being empty
     * against the current domains, with no requirement that any variable be singleton, so
     * {@link RangeNogoodConstraint#fromCurrentBounds} — citing each variable's current bounding
     * interval — is tried first: it's sound here for the same propagator-agnostic reason it's
     * sound for any {@link Propagatable}, per its own Javadoc, not because of anything specific to
     * tuple support. Falls back to {@link Propagatable#allSingletonReason}'s fully collective
     * ground reason only when it can't safely cite some variable's domain as a range (e.g. a
     * gapped domain, common here since {@link #propagate} prunes individual unsupported values
     * rather than contiguous ranges) — a partial subset can't rule out an unlisted open-domain
     * variable still finding support from some tuple.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return RangeNogoodConstraint.fromCurrentBounds(getVariables(), domains)
                .or(() -> GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(getVariables(), domains)));
    }

    @Override
    public String getRelation() {
        var sortedVars = getVariables().stream()
                .sorted(Comparator.comparing(Object::toString))
                .toList();
        return "{" + tuples.stream()
                .map(a -> sortedVars.stream()
                        .map(v -> a.getValue(v).orElseThrow().toString())
                        .collect(Collectors.joining(", ", "(", ")")))
                .sorted()
                .collect(Collectors.joining(", ")) + "}";
    }
}
