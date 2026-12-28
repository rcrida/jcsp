package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Scope;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An n-ary constraint that compares the maximum value among a set of numeric variables to a
 * variable target, rather than a fixed bound: {@code max(v1, v2, ..., vn) <op> target}. The
 * sibling of {@link MaxConstraint} for when the right-hand side is itself a decision variable —
 * see {@link SumVariableConstraint}'s own Javadoc for why this needs its own class rather than
 * folding {@link #target} into {@link MaxConstraint} with a nullable field ({@link MaxConstraint}
 * extends {@link UniformNaryConstraint}, whose {@code isSatisfiedBy} is {@code final}).
 * <p>
 * For partial assignments the constraint is optimistically satisfied — only evaluated once every
 * maxed variable and {@link #target} are all assigned. Unlike {@link SumVariableConstraint},
 * {@link #isSatisfiedBy} never needs to synthesize a typed {@code N} result — a plain {@code
 * double} comparison via {@link Operator#compare(Object, Object)} is enough, since a maximum never
 * needs to reconstruct an exact numeric value the way a sum's total does.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class MaxVariableConstraint<N extends Number> extends NaryConstraint implements Propagatable {
    @Getter @NonNull private final Set<Variable<N>> maxedVariables;
    /** {@link #maxedVariables} as a list, derived when this constraint is built. */
    @EqualsAndHashCode.Exclude List<Variable<N>> terms;
    @Getter @NonNull private final Variable<N> target;
    @Getter @NonNull private final Operator operator;

    public static <N extends Number> MaxVariableConstraint<N> of(@NonNull Set<Variable<N>> variables,
                                                                   @NonNull Operator operator,
                                                                   @NonNull Variable<N> target) {
        Set<Variable<?>> allVars = new LinkedHashSet<>(variables);
        allVars.add(target);
        return MaxVariableConstraint.<N>builder()
                .variables(allVars)
                .maxedVariables(variables)
                .target(target)
                .operator(operator)
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        double max = maxedVariables.stream()
                .mapToDouble(v -> assignment.getValue(v).orElseThrow().doubleValue())
                .max().orElseThrow();
        double targetValue = assignment.getValue(target).orElseThrow().doubleValue();
        return operator.compare(max, targetValue);
    }

    /**
     * Bounds-consistency propagation for {@code max(vars) <op> target}. Only {@link Operator#EQ},
     * {@link Operator#LEQ}, and {@link Operator#GEQ} propagate (matching {@link
     * NumericBounds#propagateWeightedSumVsTarget} and every other target-comparing propagator in
     * this codebase) — {@link Operator#LT}/{@link Operator#GT}/{@link Operator#NEQ} are checked
     * only via {@link #isSatisfiedBy} at solution time.
     * <p>
     * The achievable range of {@code max(vars)} over the current box is {@code [mLo, mHi]}, where
     * {@code mLo = max_i(min_i)} (setting every variable to its own minimum still leaves the
     * variable with the largest minimum determining the max — it can never go lower) and {@code
     * mHi = max_i(max_i)} (achieved by whichever variable's own maximum is largest). From there:
     * <ul>
     *   <li><b>{@link #target} narrowing</b>: a target value below {@code mLo} can never satisfy
     *       {@code max(vars) <= target} (LEQ/EQ), so {@link #target}'s lower bound rises to
     *       {@code mLo}; a target value above {@code mHi} can never satisfy {@code max(vars) >=
     *       target} (GEQ/EQ), so its upper bound falls to {@code mHi}.</li>
     *   <li><b>Variable upper-clip</b> (LEQ/EQ): if any {@code var_i} could exceed {@link
     *       #target}'s current maximum, then {@code var_i} alone would force {@code max(vars) >
     *       target} regardless of every other variable, so its own maximum clips down to {@link
     *       #target}'s current maximum — the same reasoning {@link MaxConstraint}'s own upper pass
     *       uses against a fixed bound, just substituting {@link #target}'s bound for the constant.</li>
     *   <li><b>Variable lower-force</b> (GEQ/EQ): if only one {@code var_i} can still reach {@link
     *       #target}'s current minimum, that variable must actually reach it (the same "single
     *       reacher" reasoning {@link MaxConstraint}'s own lower pass uses).</li>
     * </ul>
     * Each of these is independently sound from the domains {@link #propagate} was called with,
     * regardless of the others — so using {@link #target}'s bounds <em>before</em> this call's own
     * target-narrowing step (rather than threading the narrowed value through) doesn't cost
     * soundness, only a little tightness within a single call; the surrounding fixpoint loop calls
     * this again until nothing changes. Given the earlier infeasibility checks pass, target
     * narrowing is provably never empty: {@code mLo <= mHi} always (the variable achieving {@code
     * mLo} also has its own maximum {@code >= mLo}, and that maximum is itself {@code <= mHi}), so
     * the new target range's bounds never cross.
     * <p>
     * When {@link #operator} is {@link Operator#EQ} and every one of {@link #maxedVariables} plus
     * {@link #target} has a {@link DiscreteDomain} (no continuous {@link
     * io.github.rcrida.jcsp.domains.BoundedDomain} variable involved), this delegates instead to
     * {@link ExtremumPropagation#propagateEqCoverage} for genuine value-level generalized arc
     * consistency — see that method's own Javadoc for why {@code EQ} specifically (unlike {@code
     * LEQ}/{@code GEQ}) needs more than bounds reasoning to avoid an "achievable by bound but not
     * literally present anywhere" gap.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        if (operator != Operator.EQ && operator != Operator.LEQ && operator != Operator.GEQ) {
            return Optional.of(Map.of());
        }

        int n = terms.size();
        Domain<N>[] doms = new Domain[n];
        for (int i = 0; i < n; i++) doms[i] = (Domain<N>) domains.get(terms.get(i));
        Domain<N> targetDomain = (Domain<N>) domains.get(target);

        if (ExtremumPropagation.eqCoverageEligible(operator, doms, targetDomain)) {
            return ExtremumPropagation.propagateEqCoverage(terms, doms, target, targetDomain, false);
        }
        double[] mins = new double[n];
        double[] maxs = new double[n];
        for (int i = 0; i < n; i++) {
            mins[i] = NumericBounds.min(doms[i]);
            maxs[i] = NumericBounds.max(doms[i]);
        }
        double tLo = NumericBounds.min(targetDomain), tHi = NumericBounds.max(targetDomain);

        var narrowed = ExtremumPropagation.narrowMaxAgainstTarget(mins, maxs, tLo, tHi, operator);
        if (narrowed.isEmpty()) return Optional.empty();
        var result = narrowed.get();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (!NumericBounds.narrowInto(updated, target, targetDomain, result.targetLo(), result.targetHi())) {
            return Optional.empty();
        }
        for (int i = 0; i < n; i++) {
            if (!NumericBounds.narrowInto(updated, terms.get(i), doms[i], result.mins()[i], result.maxs()[i])) return Optional.empty();
        }

        return Optional.of(updated);
    }

    /**
     * {@link #propagate}'s bounds-only infeasibility checks ({@code mLo > tHi}, {@code mHi < tLo})
     * are derived purely from every cited variable's current bounding range, so {@link
     * RangeNogoodConstraint#fromCurrentBounds} is always a sound explanation whenever every domain
     * can be safely cited as a range (same shape as {@link SumVariableConstraint#explainInfeasible}).
     * That citation isn't sound for the {@link ExtremumPropagation#propagateEqCoverage} path's own
     * infeasibility, though (an empty achievable target set from a gapped discrete domain — bounds
     * alone can look feasible there), so this falls back to {@link
     * ValueSetNogoodConstraint#fromCurrentState}, which cites every variable's exact current value
     * set (gaps and all) rather than a bounding range and is sound regardless of which of {@link
     * #propagate}'s two paths actually detected the conflict.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return RangeNogoodConstraint.fromCurrentBounds(getVariables(), domains)
                .or(() -> ValueSetNogoodConstraint.fromCurrentState(getVariables(), domains));
    }

    @Override
    public String getRelation() {
        String varNames = maxedVariables.stream().map(Object::toString).sorted().collect(Collectors.joining(", "));
        return "max(" + varNames + ") " + operator.symbol + " " + target;
    }

    public abstract static class MaxVariableConstraintBuilder<N extends Number, C extends MaxVariableConstraint<N>, B extends MaxVariableConstraintBuilder<N, C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /** Stored in ascending {@link Variable#getIndex()} order, as the scope is. */
        public B maxedVariables(Set<Variable<N>> maxedVariables) {
            this.maxedVariables = Scope.byIndex(maxedVariables);
            return self();
        }

        /** Set only by {@link MaxVariableConstraintBuilderImpl#build}, from {@link #maxedVariables}. */
        private B terms(List<Variable<N>> terms) {
            this.terms = terms;
            return self();
        }
    }

    private static final class MaxVariableConstraintBuilderImpl<N extends Number>
            extends MaxVariableConstraintBuilder<N, MaxVariableConstraint<N>, MaxVariableConstraintBuilderImpl<N>> {
        /** Derives {@link #terms} from the maxed variables, then builds. */
        @Override
        public MaxVariableConstraint<N> build() {
            MaxVariableConstraintBuilder<N, ?, ?> builder = this;
            builder.terms(List.copyOf(builder.maxedVariables));
            return new MaxVariableConstraint<>(this);
        }
    }
}
