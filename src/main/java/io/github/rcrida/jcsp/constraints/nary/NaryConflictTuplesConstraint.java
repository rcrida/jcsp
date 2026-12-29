package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The negative-tuple sibling of {@link NaryTuplesConstraint}: {@link #conflicts} lists forbidden
 * combinations rather than permitted ones, with everything else implicitly allowed. Unlike
 * materialising the complement (the full cross-product of every constrained variable's domain,
 * minus {@link #conflicts} -- combinatorial, and the reason a plain conflict-table mapping was
 * declined for any arity above 1, see {@code Xcsp3CallbackHandler#buildCtrExtension(String,
 * XVarInteger[], int[][], boolean, java.util.Set)}), {@link #propagate} never enumerates that
 * complement: a value is unsupported exactly when the number of still-live conflicts fixing that
 * value equals the product of every <em>other</em> constrained variable's current domain size --
 * by a pigeonhole argument (a same-cardinality subset of a finite set must be the whole set), that
 * count can only ever be reached when literally every possible completion is separately listed as
 * a conflict, which is both necessary and sufficient for "no valid completion exists". This is
 * exact GAC, not a sound-but-incomplete approximation, with no dependence on domain size at all.
 * <p>
 * {@link #propagate} routes that reasoning through {@link #conflictIndex}, the direct counterpart of
 * {@link NaryTuplesConstraint}'s own bitset support index (docs/adr/0021), for the same
 * reason and with the same payoff: deciding which conflicts are still live becomes word-parallel
 * intersection of {@code long[]} bitsets rather than a nested per-conflict, per-variable stream scan whose every
 * step cost a map lookup, an {@link Optional} allocation and a domain membership test. Not an
 * asymptotic change, but that per-conflict overhead is what dominated -- a single XCSP3 instance
 * ({@code driverlogw-09.xml.lzma}) builds 17,447 of these, and 60% of a JFR profile's samples on it
 * fell inside this one method, split across the two lambdas the scan allocated per call.
 * <p>
 * Added for XCSP3's {@code extension} construct's {@code positive="false"} case, confirmed via a
 * real competition instance ({@code driverlogw-09.xml.lzma}, over 1300 binary conflict-table
 * constraints) that previously threw {@code UnsupportedXcsp3ConstraintException} unconditionally.
 * <p>
 * The hash code is computed once and cached: it covers every tuple, and a problem rebuilt with this
 * constraint (as branch-and-bound does for each objective bound) hashes it again.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true, cacheStrategy = EqualsAndHashCode.CacheStrategy.LAZY)
public class NaryConflictTuplesConstraint extends NaryConstraint implements Propagatable {
    @Getter Set<Valuation> conflicts;

    /**
     * Lazily-built, immutable inverted index from {@link #conflicts}: {@code
     * byValue[k].get(val)} is a bitset of {@code long} words over conflict positions, with bit {@code j}
     * set iff the {@code j}-th conflict assigns {@code variables[k] = val}. The exact counterpart of {@link
     * NaryTuplesConstraint}'s own support index -- identical structure, identical build, identical
     * lifecycle (computed once per constraint instance from the immutable {@link #conflicts} field,
     * read-only thereafter, so it is safe to share across concurrently-executing search threads with
     * no synchronization beyond the initial compare-and-set) -- only the meaning of a set bit differs:
     * there a bit records a permitted combination, here a forbidden one. See {@link
     * NaryTuplesConstraint}'s own field Javadoc for why this shape rather than STR2's mutable
     * current-tuple list, and docs/adr/0021 for the decision.
     */
    @EqualsAndHashCode.Exclude ConflictIndex conflictIndex;

    /**
     * The inverted index above, with the constraint's variables fixed in an array and {@code byValue}
     * aligned to it, so a propagation walks arrays instead of the constraint's own variable and conflict
     * sets: both are wrapped in {@code Collections.unmodifiableSet}, and iterating the
     * variables and asking the conflicts for their size through those wrappers was a fifth of this
     * method's time.
     */
    private record ConflictIndex(Variable<?>[] variables, Map<Object, long[]>[] byValue, int words) {
    }

    private ConflictIndex conflictIndex() {
        return conflictIndex;
    }

    @SuppressWarnings("unchecked")
    private ConflictIndex buildConflictIndex() {
        Variable<?>[] variables = getVariables().toArray(new Variable<?>[0]);
        Map<Object, long[]>[] byValue = new Map[variables.length];
        for (int k = 0; k < variables.length; k++) byValue[k] = new HashMap<>();
        int words = (conflicts.size() + 63) >>> 6;
        int position = 0;
        for (Valuation conflict : conflicts) {
            for (int k = 0; k < variables.length; k++) {
                Object value = conflict.getValue(variables[k]).orElseThrow();
                byValue[k].computeIfAbsent(value, key -> new long[words])[position >>> 6] |= 1L << position;
            }
            position++;
        }
        return new ConflictIndex(variables, byValue, words);
    }

    /** How many of {@code live}'s conflicts assign the value {@code support} was indexed under. */
    private static long liveOccurrences(long[] support, long[] live) {
        long count = 0;
        for (int w = 0; w < live.length; w++) count += Long.bitCount(support[w] & live[w]);
        return count;
    }

    public static NaryConflictTuplesConstraint of(@NonNull Set<? extends Valuation> conflicts) {
        assert !conflicts.isEmpty() : "conflicts must not be empty";
        Set<Variable<?>> variables = conflicts.iterator().next().variables();
        assert conflicts.stream().allMatch(conflict -> conflict.variables().equals(variables))
                : "all conflict tuples must contain exactly the same variables";
        return NaryConflictTuplesConstraint.builder()
                .variables(variables)
                .conflicts(conflicts.stream().map(Valuation::copyOf).toList())
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        return !conflicts.contains(assignment.partialValuation(getVariables()));
    }

    /**
     * See the class Javadoc for the pigeonhole argument this relies on. {@code
     * otherDomainProduct}'s multiplication short-circuits the moment the running product exceeds
     * {@link #conflicts}'s own size (an upper bound on any single value's live-conflict count): at
     * that point no value of {@code v} could possibly be fully covered, so {@code v} is skipped
     * entirely without finishing the (potentially overflow-prone, for wide constraints) product.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        ConflictIndex index = conflictIndex();
        Variable<?>[] vars = index.variables();
        long[] live = null;
        long[] union = new long[index.words()];
        for (int k = 0; k < vars.length; k++) {
            Map<Object, long[]> conflictsByValue = index.byValue()[k];
            long[] target = live == null ? new long[index.words()] : union;
            if (live != null) Arrays.fill(union, 0L);
            for (Object value : ((DiscreteDomain<?>) domains.get(vars[k])).asCollection()) {
                long[] occurrences = conflictsByValue.get(value);
                if (occurrences == null) continue;
                for (int w = 0; w < target.length; w++) target[w] |= occurrences[w];
            }
            long any = 0;
            if (live == null) {
                live = target;
                for (long word : live) any |= word;
            } else {
                for (int w = 0; w < live.length; w++) any |= live[w] &= union[w];
            }
            // No conflict survives, so nothing is forbidden any more and every combination is
            // allowed -- the opposite of NaryTuplesConstraint, where an empty live set means no
            // permitted tuple remains and the constraint is infeasible.
            if (any == 0) return Optional.of(Map.of());
        }

        long maxPossibleCount = 0;
        for (long word : live) maxPossibleCount += Long.bitCount(word);
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int k = 0; k < vars.length; k++) {
            long otherDomainProduct = 1;
            boolean tooLargeToMatter = false;
            for (int other = 0; other < vars.length; other++) {
                if (other == k) continue;
                otherDomainProduct *= domains.get(vars[other]).size();
                if (otherDomainProduct > maxPossibleCount) { tooLargeToMatter = true; break; }
            }
            if (tooLargeToMatter) continue;

            Map<Object, long[]> conflictsByValue = index.byValue()[k];
            DiscreteDomain<Object> dom = (DiscreteDomain<Object>) domains.get(vars[k]);
            DiscreteDomain.Builder<Object> builder = null;
            for (Object value : dom.asCollection()) {
                long[] occurrences = conflictsByValue.get(value);
                // A value appearing in no conflict at all is trivially supported: otherDomainProduct
                // is at least 1 here, since a non-empty `live` means every variable's domain still
                // holds at least that surviving conflict's own value.
                if (occurrences == null) continue;
                if (liveOccurrences(occurrences, live) == otherDomainProduct) {
                    if (builder == null) builder = dom.toBuilder();
                    builder.delete(value);
                }
            }
            if (builder == null) continue;

            var narrowed = builder.build();
            if (narrowed.isEmpty()) return Optional.empty();
            updated.put(vars[k], narrowed);
        }
        return Optional.of(updated);
    }

    /** Mirrors {@link NaryTuplesConstraint#explainInfeasible}'s own reasoning exactly. */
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
        return "NOT IN {" + conflicts.stream()
                .map(a -> sortedVars.stream()
                        .map(v -> a.getValue(v).orElseThrow().toString())
                        .collect(Collectors.joining(", ", "(", ")")))
                .sorted()
                .collect(Collectors.joining(", ")) + "}";
    }

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.QUADRATIC;
    }

    /** {@inheritDoc} Generalised arc consistency. */
    @Override
    public boolean isIdempotent() {
        return true;
    }

    /** Hides the derived fields' setters: {@link NaryConflictTuplesConstraintBuilderImpl#build} sets them. */
    public abstract static class NaryConflictTuplesConstraintBuilder<C extends NaryConflictTuplesConstraint, B extends NaryConflictTuplesConstraintBuilder<C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /**
         * Copies {@code conflicts} once, in their order, into the unmodifiable set the constraint
         * keeps, which its constructor assigns as it is: {@link NaryConflictTuplesConstraintBuilderImpl#build}
         * constructs twice, and a {@code @Singular} field would copy every conflict each time.
         */
        public B conflicts(@NonNull Collection<? extends Valuation> conflicts) {
            this.conflicts = Collections.unmodifiableSet(new LinkedHashSet<>(conflicts));
            return self();
        }

        private B conflictIndex(ConflictIndex conflictIndex) {
            this.conflictIndex = conflictIndex;
            return self();
        }
    }

    private static final class NaryConflictTuplesConstraintBuilderImpl
            extends NaryConflictTuplesConstraintBuilder<NaryConflictTuplesConstraint, NaryConflictTuplesConstraintBuilderImpl> {
        /** Builds a draft to read the normalised fields from, derives what they determine, then builds. */
        @Override
        public NaryConflictTuplesConstraint build() {
            NaryConflictTuplesConstraintBuilder<?, ?> builder = this;
            NaryConflictTuplesConstraint draft = new NaryConflictTuplesConstraint(this);
            builder.conflictIndex(draft.buildConflictIndex());
            return new NaryConflictTuplesConstraint(this);
        }
    }
}
