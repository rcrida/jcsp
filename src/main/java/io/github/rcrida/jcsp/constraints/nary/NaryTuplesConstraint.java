package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Entailable;
import io.github.rcrida.jcsp.constraints.IncrementalPropagatable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.solver.local.RaceLocalSolver;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
public class NaryTuplesConstraint extends NaryConstraint implements IncrementalPropagatable<LiveTuples>, Entailable {
    @Getter Set<Valuation> tuples;

    /**
     * The {@link TupleSupportIndex} of {@link #tuples}, built with this constraint and shared by
     * concurrent solves (e.g. {@link RaceLocalSolver}'s strategies): immutable but for its residues,
     * hints any solve may overwrite. The live tuples a fixpoint keeps between calls are a {@link
     * LiveTuples} state handed over with the domains instead.
     */
    @EqualsAndHashCode.Exclude TupleSupportIndex supportIndex;

    /**
     * {@link BinaryTableSupport}'s value-indexed support when this is a two-variable table of
     * integers, else empty; built with this constraint, like {@link #supportIndex}.
     */
    @EqualsAndHashCode.Exclude Optional<BinaryTableSupport> binarySupport;

    private Optional<BinaryTableSupport> binarySupport() {
        return binarySupport;
    }

    /** Derives {@link #binarySupport} from this constraint's own fields, when it is built. */
    private Optional<BinaryTableSupport> buildBinarySupport() {
        return BinaryTableSupport.of(List.copyOf(getVariables()), tuples);
    }

    private TupleSupportIndex supportIndex() {
        return supportIndex;
    }

    private TupleSupportIndex buildSupportIndex() {
        return TupleSupportIndex.of(getVariables(), tuples, Valuation::getValueOrNull);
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

    /** Whether no tuple is live, without building the pruned domains {@link #propagate} would. */
    @Override
    public boolean isNecessarilyViolated(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Optional<BinaryTableSupport> binary = binarySupport();
        return binary.isPresent() ? binary.get().noneLive(domains) : supportIndex().noneLive(domains);
    }

    /**
     * Exact: the tuples are distinct, so the domains satisfy the table everywhere exactly when every
     * combination of their values is a live tuple. A product of domains larger than the table can't
     * be, and needs only whether any tuple is live.
     */
    @Override
    public Entailment entailment(Map<Variable<?>, Domain<?>> domains) {
        long product = 1;
        for (Variable<?> variable : getVariables()) {
            product *= domains.get(variable).size();
            if (product > tuples.size()) {
                return isNecessarilyViolated(domains) ? Entailment.VIOLATED : Entailment.OPEN;
            }
        }
        long live = supportIndex().liveCount(domains);
        return live == 0 ? Entailment.VIOLATED : live == product ? Entailment.SATISFIED : Entailment.OPEN;
    }

    /** {@link #propagate} by the tuple-indexed {@link #supportIndex}, whatever the arity. */
    Optional<Map<Variable<?>, Domain<?>>> propagateByTuples(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return supportIndex().propagate(domains);
    }

    /** Over at least {@link TupleSupportIndex#MIN_STATE_ARITY} variables. */
    @Override
    public boolean keepsState() {
        return getVariables().size() >= TupleSupportIndex.MIN_STATE_ARITY;
    }

    /** The live tuples over {@code domains}; none for a table {@link BinaryTableSupport} propagates. */
    @Override
    public LiveTuples initialState(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return binarySupport().isPresent() ? LiveTuples.none() : supportIndex().initialState(domains);
    }

    @Override
    public void update(@NonNull LiveTuples state, @NonNull Variable<?> variable,
                       @NonNull Map<Variable<?>, Domain<?>> domains) {
        if (binarySupport().isEmpty()) supportIndex().update(state, variable, domains);
    }

    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagateFrom(@NonNull Map<Variable<?>, Domain<?>> domains,
                                                                @NonNull LiveTuples state) {
        Optional<BinaryTableSupport> binary = binarySupport();
        return binary.isPresent() ? binary.get().propagate(domains) : supportIndex().propagateFrom(domains, state);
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

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.QUADRATIC;
    }

    /** {@inheritDoc} Generalised arc consistency. */
    @Override
    public boolean isIdempotent() {
        return true;
    }

    /** Hides the derived fields' setters: {@link NaryTuplesConstraintBuilderImpl#build} sets them. */
    public abstract static class NaryTuplesConstraintBuilder<C extends NaryTuplesConstraint, B extends NaryTuplesConstraintBuilder<C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /**
         * Copies {@code tuples} once, in their order, into the unmodifiable set the constraint keeps,
         * which its constructor assigns as it is: {@link NaryTuplesConstraintBuilderImpl#build}
         * constructs twice, and a {@code @Singular} field would copy every tuple each time.
         */
        public B tuples(@NonNull Collection<? extends Valuation> tuples) {
            this.tuples = Collections.unmodifiableSet(new LinkedHashSet<>(tuples));
            return self();
        }

        private B supportIndex(TupleSupportIndex supportIndex) {
            this.supportIndex = supportIndex;
            return self();
        }
        private B binarySupport(Optional<BinaryTableSupport> binarySupport) {
            this.binarySupport = binarySupport;
            return self();
        }
    }

    private static final class NaryTuplesConstraintBuilderImpl
            extends NaryTuplesConstraintBuilder<NaryTuplesConstraint, NaryTuplesConstraintBuilderImpl> {
        /** Builds a draft to read the normalised fields from, derives what they determine, then builds. */
        @Override
        public NaryTuplesConstraint build() {
            NaryTuplesConstraintBuilder<?, ?> builder = this;
            NaryTuplesConstraint draft = new NaryTuplesConstraint(this);
            builder.supportIndex(draft.buildSupportIndex());
            builder.binarySupport(draft.buildBinarySupport());
            return new NaryTuplesConstraint(this);
        }
    }
}
