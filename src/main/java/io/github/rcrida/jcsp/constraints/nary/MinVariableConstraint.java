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
 * An n-ary constraint that compares the minimum value among a set of numeric variables to a
 * variable target, rather than a fixed bound: {@code min(v1, v2, ..., vn) <op> target}. The
 * variable-target sibling of {@link MinConstraint}, mirroring {@link MaxVariableConstraint}'s own
 * shape — see that class's Javadoc for why this needs its own class rather than folding {@link
 * #target} into {@link MinConstraint} with a nullable field.
 * <p>
 * {@link #propagate} delegates to {@link ExtremumPropagation#narrowMaxAgainstTarget} via the same
 * {@code min(x) = -max(-x)} coordinate transform {@link MinConstraint} already uses against a
 * fixed bound: negate+swap every maxed variable's bounds and {@code target}'s own bounds, flip the
 * operator, then un-transform the narrowed result back to real bounds before ever touching an
 * actual {@link Domain}.
 * <p>
 * When {@link #operator} is {@link Operator#EQ} and every one of {@link #minedVariables} plus
 * {@link #target} has a {@link DiscreteDomain} (no continuous {@link
 * io.github.rcrida.jcsp.domains.BoundedDomain} variable involved), {@link #propagate} delegates
 * instead to {@link ExtremumPropagation#propagateEqCoverage} (negated) for genuine value-level
 * generalized arc consistency — see that method's own Javadoc for why {@code EQ} specifically
 * (unlike {@code LEQ}/{@code GEQ}) needs more than bounds reasoning to avoid an "achievable by
 * bound but not literally present anywhere" gap.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class MinVariableConstraint<N extends Number> extends NaryConstraint implements Propagatable {
    @Getter @NonNull private final Set<Variable<N>> minedVariables;
    /** {@link #minedVariables} as a list, derived when this constraint is built. */
    @EqualsAndHashCode.Exclude List<Variable<N>> terms;
    @Getter @NonNull private final Variable<N> target;
    @Getter @NonNull private final Operator operator;

    public static <N extends Number> MinVariableConstraint<N> of(@NonNull Set<Variable<N>> variables,
                                                                    @NonNull Operator operator,
                                                                    @NonNull Variable<N> target) {
        Set<Variable<?>> allVars = new LinkedHashSet<>(variables);
        allVars.add(target);
        return MinVariableConstraint.<N>builder()
                .variables(allVars)
                .minedVariables(variables)
                .target(target)
                .operator(operator)
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        double min = minedVariables.stream()
                .mapToDouble(v -> assignment.getValue(v).orElseThrow().doubleValue())
                .min().orElseThrow();
        double targetValue = assignment.getValue(target).orElseThrow().doubleValue();
        return operator.compare(min, targetValue);
    }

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
            return ExtremumPropagation.propagateEqCoverage(terms, doms, target, targetDomain, true);
        }

        double[] extremumMins = new double[n];
        double[] extremumMaxs = new double[n];
        for (int i = 0; i < n; i++) {
            extremumMins[i] = -NumericBounds.max(doms[i]);
            extremumMaxs[i] = -NumericBounds.min(doms[i]);
        }
        double extremumTLo = -NumericBounds.max(targetDomain);
        double extremumTHi = -NumericBounds.min(targetDomain);

        var narrowed = ExtremumPropagation.narrowMaxAgainstTarget(
                extremumMins, extremumMaxs, extremumTLo, extremumTHi, ExtremumPropagation.flip(operator));
        if (narrowed.isEmpty()) return Optional.empty();
        var result = narrowed.get();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (!NumericBounds.narrowInto(updated, target, targetDomain, -result.targetHi(), -result.targetLo())) {
            return Optional.empty();
        }
        for (int i = 0; i < n; i++) {
            if (!NumericBounds.narrowInto(updated, terms.get(i), doms[i], -result.maxs()[i], -result.mins()[i])) return Optional.empty();
        }

        return Optional.of(updated);
    }

    /**
     * Same shape as {@link MaxVariableConstraint#explainInfeasible} — both of {@link #propagate}'s
     * bounds-only infeasibility checks are derived purely from every cited variable's current
     * bounding range (the transform's negation doesn't change that), so {@link
     * RangeNogoodConstraint#fromCurrentBounds} is always a sound explanation whenever every domain
     * can be safely cited as a range. That citation isn't sound for the {@link
     * ExtremumPropagation#propagateEqCoverage} path's own infeasibility, though (an empty achievable
     * target set from a gapped discrete domain), so this falls back to {@link
     * ValueSetNogoodConstraint#fromCurrentState}, which cites every variable's exact current value
     * set (gaps and all) and is sound regardless of which of {@link #propagate}'s two paths actually
     * detected the conflict.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return RangeNogoodConstraint.fromCurrentBounds(getVariables(), domains)
                .or(() -> ValueSetNogoodConstraint.fromCurrentState(getVariables(), domains));
    }

    @Override
    public String getRelation() {
        String varNames = minedVariables.stream().map(Object::toString).sorted().collect(Collectors.joining(", "));
        return "min(" + varNames + ") " + operator.symbol + " " + target;
    }

    public abstract static class MinVariableConstraintBuilder<N extends Number, C extends MinVariableConstraint<N>, B extends MinVariableConstraintBuilder<N, C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /** Stored in ascending {@link Variable#getIndex()} order, as the scope is. */
        public B minedVariables(Set<Variable<N>> minedVariables) {
            this.minedVariables = Scope.byIndex(minedVariables);
            return self();
        }

        /** Set only by {@link MinVariableConstraintBuilderImpl#build}, from {@link #minedVariables}. */
        private B terms(List<Variable<N>> terms) {
            this.terms = terms;
            return self();
        }
    }

    private static final class MinVariableConstraintBuilderImpl<N extends Number>
            extends MinVariableConstraintBuilder<N, MinVariableConstraint<N>, MinVariableConstraintBuilderImpl<N>> {
        /** Derives {@link #terms} from the mined variables, then builds. */
        @Override
        public MinVariableConstraint<N> build() {
            MinVariableConstraintBuilder<N, ?, ?> builder = this;
            builder.terms(List.copyOf(builder.minedVariables));
            return new MinVariableConstraint<>(this);
        }
    }
}
