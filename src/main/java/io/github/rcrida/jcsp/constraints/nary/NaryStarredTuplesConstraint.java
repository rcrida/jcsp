package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.IncrementalPropagatable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The starred-tuple sibling of {@link NaryTuplesConstraint}: each tuple may leave some positions
 * unconstrained via the {@link #STAR} sentinel ("don't care") rather than requiring every
 * position to name a concrete value. Unlike expanding a starred tuple into the full cross-product
 * of its wildcard positions' domains -- combinatorial, and the exact reason plain {@link
 * NaryTuplesConstraint} declines starred input -- this class treats {@link #STAR} natively
 * throughout both {@link #isSatisfiedBy} and {@link #propagate}: a starred position never gets
 * checked against a domain and never constrains what that variable may take.
 * <p>
 * Added for XCSP3's {@code extension} construct's {@code STARRED_TUPLES} case (a {@code *} entry
 * in {@code <supports>}), confirmed via a real competition instance ({@code
 * PrizeCollecting-15-3-5-0.xml.lzma}) linking a 15-element successor array to a 15-element
 * position array through a table with 16 columns where all but 2-3 are starred per row -- exactly
 * the shape a cross-product expansion could never materialise.
 * <p>
 * The hash code is computed once and cached: it covers every tuple, and a problem rebuilt with this
 * constraint (as branch-and-bound does for each objective bound) hashes it again.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true, cacheStrategy = EqualsAndHashCode.CacheStrategy.LAZY)
public class NaryStarredTuplesConstraint extends NaryConstraint implements IncrementalPropagatable<LiveTuples> {
    /**
     * Sentinel marking a "don't care" position -- matches any value without constraining it.
     * Reference-compared everywhere (never {@code equals}), and never printed directly -- {@link
     * #getRelation} renders it as a literal {@code "*"} itself rather than delegating to this
     * object's own {@code toString()} -- so a plain {@code Object} is enough; a custom {@code
     * toString()} override here would be unreachable dead code.
     */
    public static final Object STAR = new Object();

    /** The tuples, each naming only its non-starred cells: a scope variable missing from a tuple is starred there. */
    @Getter Set<Map<Variable<?>, Object>> tuples;

    /** {@link #tuples} indexed for {@link #propagate} when this constraint is built, as {@link NaryTuplesConstraint} does. */
    @EqualsAndHashCode.Exclude TupleSupportIndex supportIndex;

    /** Tuples that each name every variable of the scope, with {@link #STAR} for a starred cell. */
    public static NaryStarredTuplesConstraint of(@NonNull Set<Map<Variable<?>, Object>> tuples) {
        assert !tuples.isEmpty() : "tuples must not be empty";
        var variableSets = tuples.stream().map(Map::keySet).collect(Collectors.toSet());
        assert variableSets.size() == 1 : "all tuples must contain exactly the same variables";
        Set<Map<Variable<?>, Object>> sparse = new LinkedHashSet<>();
        for (Map<Variable<?>, Object> tuple : tuples) {
            Map<Variable<?>, Object> cells = new LinkedHashMap<>(tuple);
            cells.values().removeIf(cell -> cell == STAR);
            sparse.add(cells);
        }
        return of(variableSets.iterator().next(), sparse);
    }

    /**
     * Tuples over {@code scope} that each name only their non-starred cells, which is much smaller
     * for a wide table that stars most of each row.
     */
    public static NaryStarredTuplesConstraint of(@NonNull Collection<? extends Variable<?>> scope,
                                                 @NonNull Set<Map<Variable<?>, Object>> tuples) {
        assert !tuples.isEmpty() : "tuples must not be empty";
        assert tuples.stream().allMatch(t -> scope.containsAll(t.keySet()) && !t.containsValue(STAR))
                : "tuples must name only scope variables, and no stars";
        return NaryStarredTuplesConstraint.builder()
                .variables(scope)
                .tuples(tuples)
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        return tuples.stream().anyMatch(t -> t.entrySet().stream()
                .allMatch(e -> e.getValue().equals(assignment.getValue(e.getKey()).orElseThrow())));
    }

    /**
     * The same generalised-arc-consistency shape as {@link NaryTuplesConstraint#propagate}, with
     * {@link #STAR} treated as automatically satisfied at both steps: a tuple starred at {@code v}
     * is live regardless of {@code v}'s current domain (liveness check), and -- since a tuple that
     * doesn't constrain {@code v} at all supports every value {@code v}'s domain currently holds
     * -- a variable with any live starred-at-{@code v} tuple is fully supported without needing to
     * enumerate its domain at all, skipped rather than pruned to a materialised union. Both are
     * read from a {@link TupleSupportIndex}.
     */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return supportIndex().propagate(domains);
    }

    /** Whether no tuple is live, without building the pruned domains {@link #propagate} would. */
    @Override
    public boolean isNecessarilyViolated(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return supportIndex().noneLive(domains);
    }

    /** Over at least {@link TupleSupportIndex#MIN_STATE_ARITY} variables. */
    @Override
    public boolean keepsState() {
        return getVariables().size() >= TupleSupportIndex.MIN_STATE_ARITY;
    }

    @Override
    public LiveTuples initialState(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return supportIndex().initialState(domains);
    }

    @Override
    public void update(@NonNull LiveTuples state, @NonNull Variable<?> variable,
                       @NonNull Map<Variable<?>, Domain<?>> domains) {
        supportIndex().update(state, variable, domains);
    }

    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagateFrom(@NonNull Map<Variable<?>, Domain<?>> domains,
                                                                @NonNull LiveTuples state) {
        return supportIndex().propagateFrom(domains, state);
    }

    private TupleSupportIndex supportIndex() {
        return supportIndex;
    }

    /** Derives {@link #supportIndex} from this constraint's own fields, when it is built. */
    private TupleSupportIndex buildSupportIndex() {
        return TupleSupportIndex.of(getVariables(), tuples, Map::get);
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
        return "{" + tuples.stream()
                .map(t -> sortedVars.stream()
                        .map(v -> t.containsKey(v) ? t.get(v).toString() : "*")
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

    /** Hides the derived fields' setters: {@link NaryStarredTuplesConstraintBuilderImpl#build} sets them. */
    public abstract static class NaryStarredTuplesConstraintBuilder<C extends NaryStarredTuplesConstraint, B extends NaryStarredTuplesConstraintBuilder<C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /**
         * Copies {@code tuples} once, in their order, into the unmodifiable set the constraint keeps,
         * which its constructor assigns as it is: {@link NaryStarredTuplesConstraintBuilderImpl#build}
         * constructs twice, and a {@code @Singular} field would copy every tuple each time.
         */
        public B tuples(@NonNull Collection<? extends Map<Variable<?>, Object>> tuples) {
            this.tuples = Collections.unmodifiableSet(new LinkedHashSet<>(tuples));
            return self();
        }

        private B supportIndex(TupleSupportIndex supportIndex) {
            this.supportIndex = supportIndex;
            return self();
        }
    }

    private static final class NaryStarredTuplesConstraintBuilderImpl
            extends NaryStarredTuplesConstraintBuilder<NaryStarredTuplesConstraint, NaryStarredTuplesConstraintBuilderImpl> {
        /** Builds a draft to read the normalised fields from, derives what they determine, then builds. */
        @Override
        public NaryStarredTuplesConstraint build() {
            NaryStarredTuplesConstraintBuilder<?, ?> builder = this;
            NaryStarredTuplesConstraint draft = new NaryStarredTuplesConstraint(this);
            builder.supportIndex(draft.buildSupportIndex());
            return new NaryStarredTuplesConstraint(this);
        }
    }
}
