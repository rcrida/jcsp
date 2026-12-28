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

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The {@link LinearBooleanBoundConstraint} sibling for when the right-hand side is itself a
 * decision variable rather than a fixed bound: {@code a1*b1 + a2*b2 + ... <op> target}. Mirrors
 * {@link LinearVariableConstraint}'s relationship to {@link LinearBoundConstraint} — see {@link
 * LinearBooleanBoundConstraint}'s Javadoc for why this needs its own name rather than an overload
 * of {@code linearConstraint}/{@code linearBooleanConstraint} itself.
 * <p>
 * {@link #target}'s own domain is folded into the same zero-sum feasibility window as {@link
 * LinearBoundConstraint}/{@link LinearVariableConstraint} use for their numeric-only case (target
 * as an implicit {@code -1}-coefficient term, narrowed via {@link NumericBounds#narrow}); each
 * boolean's own narrowing still goes through {@link LinearBooleanSupport}, since {@code target}'s
 * domain is numeric but the coefficient variables' domains are not.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class LinearBooleanVariableConstraint<N extends Number> extends VariableTargetConstraint<Boolean, N> {
    @Getter @NonNull private final Map<Variable<Boolean>, N> coefficients;
    /** {@link #coefficients}' values parallel to {@link #terms}, derived when this constraint is built. */
    @EqualsAndHashCode.Exclude double[] termCoefficients;

    public static <N extends Number> LinearBooleanVariableConstraint<N> of(@NonNull Map<Variable<Boolean>, N> coefficients,
                                                                             @NonNull Operator operator,
                                                                             @NonNull Variable<N> target) {
        return LinearBooleanVariableConstraint.<N>builder()
                .coefficients(coefficients)
                .target(target)
                .operator(operator)
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        N targetValue = assignment.getValue(getTarget()).orElseThrow();
        return getOperator().compare(LinearBooleanSupport.weightedSumOfTrue(coefficients, assignment, targetValue), targetValue);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Operator operator = getOperator();
        if (operator != Operator.EQ && operator != Operator.LEQ && operator != Operator.GEQ) {
            return Optional.of(Map.of());
        }

        List<Variable<Boolean>> terms = getTerms();
        int n = terms.size();
        double[] minContribs = new double[n];
        double[] maxContribs = new double[n];

        for (int i = 0; i < n; i++) {
            DiscreteDomain<Boolean> dom = (DiscreteDomain<Boolean>) domains.get(terms.get(i));
            var range = LinearBooleanSupport.contributionRange(dom, termCoefficients[i]);
            minContribs[i] = range.min();
            maxContribs[i] = range.max();
        }

        Variable<N> target = getTarget();
        Domain<N> targetDomain = (Domain<N>) domains.get(target);
        double targetMin = NumericBounds.min(targetDomain), targetMax = NumericBounds.max(targetDomain);
        // target is the (n+1)th term, coefficient -1; the whole sum (booleans + target) must equal 0.
        double targetMinContrib = -targetMax, targetMaxContrib = -targetMin;

        double totalMin = targetMinContrib, totalMax = targetMaxContrib;
        for (int i = 0; i < n; i++) { totalMin += minContribs[i]; totalMax += maxContribs[i]; }

        if ((operator == Operator.EQ && (0 < totalMin || 0 > totalMax)) ||
            (operator == Operator.LEQ && 0 < totalMin) ||
            (operator == Operator.GEQ && 0 > totalMax)) return Optional.empty();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int i = 0; i < n; i++) {
            Variable<Boolean> var = terms.get(i);
            DiscreteDomain<Boolean> dom = (DiscreteDomain<Boolean>) domains.get(var);
            // Already resolved: skip rather than re-derive the same singleton every fixpoint round,
            // which would report a spurious "change" and never let the fixpoint loop terminate.
            if (dom.size() < 2) continue;

            double restMin = totalMin - minContribs[i];
            double restMax = totalMax - maxContribs[i];
            boolean falseOk = LinearBooleanSupport.feasible(operator, 0, restMin, restMax, 0);
            boolean trueOk = LinearBooleanSupport.feasible(operator, termCoefficients[i], restMin, restMax, 0);
            if (!falseOk && !trueOk) return Optional.empty();

            LinearBooleanSupport.narrowed(dom, falseOk, trueOk).ifPresent(pruned -> updated.put(var, pruned));
        }

        double restMin = totalMin - targetMinContrib;
        double restMax = totalMax - targetMaxContrib;
        double newMin = (operator != Operator.GEQ) ? (0 - restMin) / -1.0 : Double.NEGATIVE_INFINITY;
        double newMax = (operator != Operator.LEQ) ? (0 - restMax) / -1.0 : Double.POSITIVE_INFINITY;
        if (!NumericBounds.narrowInto(updated, target, targetDomain, newMin, newMax)) return Optional.empty();

        return Optional.of(updated);
    }

    /**
     * Same shape as {@link LinearVariableConstraint#explainInfeasible}: the weighted sum's
     * violation depends on the combined contribution of every variable (including {@link
     * #target}, already folded into {@link #getVariables()}), not any single one in isolation.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(getVariables(), domains));
    }

    @Override
    public String getRelation() {
        String terms = coefficients.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(Object::toString)))
                .map(e -> e.getValue() + "*" + e.getKey())
                .collect(Collectors.joining(" + "));
        return terms + " " + getOperator().symbol + " " + getTarget();
    }

    public abstract static class LinearBooleanVariableConstraintBuilder<N extends Number, C extends LinearBooleanVariableConstraint<N>, B extends LinearBooleanVariableConstraintBuilder<N, C, B>>
            extends VariableTargetConstraint.VariableTargetConstraintBuilder<Boolean, N, C, B> {
        /**
         * Stored in ascending {@link Variable#getIndex()} order, as the scope is; its variables are
         * the terms, and its values give {@link #termCoefficients}.
         */
        public B coefficients(Map<Variable<Boolean>, N> coefficients) {
            this.coefficients = Scope.byIndex(coefficients);
            termCoefficients(NumericBounds.doubleValues(this.coefficients));
            return terms(this.coefficients.keySet());
        }

        /** Set only by {@link #coefficients}; declared so that Lombok generates no public setter for it. */
        private void termCoefficients(double[] termCoefficients) {
            this.termCoefficients = termCoefficients;
        }
    }
}
