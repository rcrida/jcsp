package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.domains.ObjectDomains;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

public class NumericBoundsTest {
    final Variable.Factory F = new Variable.Factory();

    Variable<Integer> v1 = F.create("v1");
    Variable<Integer> v2 = F.create("v2");
    Variable<Integer> t = F.create("t");

    @Test
    void narrowInto_recordsANarrowedDomain() {
        Map<Variable<?>, Domain<?>> updated = new java.util.HashMap<>();
        assertThat(NumericBounds.narrowInto(updated, v1, IntRangeDomain.of(0, 9), 2, 4)).isTrue();
        assertThat(updated).containsExactly(Map.entry(v1, IntRangeDomain.of(2, 4)));
    }

    @Test
    void narrowInto_recordsNothingWhenUnchanged() {
        Map<Variable<?>, Domain<?>> updated = new java.util.HashMap<>();
        assertThat(NumericBounds.narrowInto(updated, v1, IntRangeDomain.of(2, 4), 0, 9)).isTrue();
        assertThat(updated).isEmpty();
    }

    @Test
    void narrowInto_reportsAGappedDomainLeftWithNoValue() {
        Map<Variable<?>, Domain<?>> updated = new java.util.HashMap<>();
        assertThat(NumericBounds.narrowInto(updated, v1, NumericDiscreteDomain.of(0, 5), 2, 3)).isFalse();
        assertThat(updated).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_uniformCoefficients_narrowsTargetFromVariables() {
        // v1=3, v2=4 (singleton), coefficients [1,1] -> target forced to exactly 7
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(3, 3), v2, IntRangeDomain.of(4, 4), t, IntRangeDomain.of(0, 50));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, 1.0}, t, Operator.EQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(t)).isEqualTo(IntRangeDomain.of(7, 7));
    }

    @Test
    void propagateWeightedSumVsTarget_negativeCoefficient_narrowsTargetFromVariables() {
        // v1=5, v2=2 (singleton), coefficients [1,-1] -> v1 - v2 == target -> target forced to 3
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(5, 5), v2, IntRangeDomain.of(2, 2), t, IntRangeDomain.of(-20, 20));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, -1.0}, t, Operator.EQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(t)).isEqualTo(IntRangeDomain.of(3, 3));
    }

    @Test
    void propagateWeightedSumVsTarget_negativeCoefficient_narrowsVariableFromTarget() {
        // v1 open [0,10], v2=2 (singleton), target=3 (singleton), coefficients [1,-1]
        // -> v1 - 2 == 3 -> v1 forced to exactly 5
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(0, 10), v2, IntRangeDomain.of(2, 2), t, IntRangeDomain.of(3, 3));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, -1.0}, t, Operator.EQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(v1)).isEqualTo(IntRangeDomain.of(5, 5));
    }

    @Test
    void propagateWeightedSumVsTarget_leq_onlyNarrowsRelevantDirection() {
        // v1 <= target; v1 in [0,10], target in [0,3] -> v1 narrows to [0,3], target unaffected
        // (LEQ only constrains an upper bound on v1 and a lower bound on target, and target's
        // own lower bound already satisfies that trivially)
        var domains = Map.<Variable<?>, Domain<?>>of(v1, IntRangeDomain.of(0, 10), t, IntRangeDomain.of(0, 3));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1), new double[]{1.0}, t, Operator.LEQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(v1)).isEqualTo(IntRangeDomain.of(0, 3));
        assertThat(result.get()).doesNotContainKey(t);
    }

    @Test
    void propagateWeightedSumVsTarget_geq_narrowsVariableLowerBound() {
        // v1 >= target; v1 open [0,10], target=7 (singleton) -> v1's lower bound raised to 7,
        // upper bound left unconstrained by GEQ
        var domains = Map.<Variable<?>, Domain<?>>of(v1, IntRangeDomain.of(0, 10), t, IntRangeDomain.of(7, 7));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1), new double[]{1.0}, t, Operator.GEQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(v1)).isEqualTo(IntRangeDomain.of(7, 10));
    }

    @Test
    void propagateWeightedSumVsTarget_geq_infeasible() {
        // v1 in [0,2] (max 2), target in [5,10] (min 5) -> v1 can never reach target's minimum
        var domains = Map.<Variable<?>, Domain<?>>of(v1, IntRangeDomain.of(0, 2), t, IntRangeDomain.of(5, 10));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1), new double[]{1.0}, t, Operator.GEQ, domains);
        assertThat(result).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_leq_infeasible() {
        // v1=5 (singleton), target in [0,2] (max 2) -> v1 can never be <= target
        var domains = Map.<Variable<?>, Domain<?>>of(v1, IntRangeDomain.of(5, 5), t, IntRangeDomain.of(0, 2));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1), new double[]{1.0}, t, Operator.LEQ, domains);
        assertThat(result).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_eq_infeasible_targetTooLow() {
        // v1=5, v2=5 (min sum 10), target max 2 -> target can never reach the sum's minimum
        // (the opposite direction from noOverlapPossible, which has target too high)
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(5, 5), v2, IntRangeDomain.of(5, 5), t, IntRangeDomain.of(0, 2));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, 1.0}, t, Operator.EQ, domains);
        assertThat(result).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_infeasible_narrowedVariableDomainGapped() {
        // Overall aggregate range allows a solution (v1+v2 could be 3), but v1's own domain is
        // {0,10} (gapped, no 3) -- distinct infeasibility path from the aggregate check: the
        // per-variable narrowed range [3,3] simply doesn't overlap v1's actual domain values.
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, NumericDiscreteDomain.of(0, 10),
                v2, IntRangeDomain.of(0, 0), t, IntRangeDomain.of(3, 3));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, 1.0}, t, Operator.EQ, domains);
        assertThat(result).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_infeasible_narrowedTargetDomainGapped() {
        // v1=3, v2=0 (sum forced to 3), but target's domain is {0,10} (gapped, no 3) -- same
        // distinct infeasibility path as above, but for target's own narrowing instead.
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(3, 3), v2, IntRangeDomain.of(0, 0),
                t, NumericDiscreteDomain.of(0, 10));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, 1.0}, t, Operator.EQ, domains);
        assertThat(result).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_negativeCoefficientVariable_getsNarrowed() {
        // v1=5 (singleton), v2 open [0,10], target=3 (singleton), coefficients [1,-1]
        // -> 5 - v2 == 3 -> v2 forced to exactly 2 (the negative-coefficient variable itself
        // narrows here, unlike the other negative-coefficient tests above where only v1 or the
        // target narrowed)
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(5, 5), v2, IntRangeDomain.of(0, 10), t, IntRangeDomain.of(3, 3));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, -1.0}, t, Operator.EQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(v2)).isEqualTo(IntRangeDomain.of(2, 2));
    }

    @Test
    void propagateWeightedSumVsTarget_geq_negativeCoefficientVariable_getsNarrowed() {
        // v1 - v2 >= target; v1=10 (singleton), v2 open [0,10], target=3 (singleton)
        // -> 10 - v2 >= 3 -> v2 <= 7
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(10, 10), v2, IntRangeDomain.of(0, 10), t, IntRangeDomain.of(3, 3));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, -1.0}, t, Operator.GEQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(v2)).isEqualTo(IntRangeDomain.of(0, 7));
    }

    @Test
    void propagateWeightedSumVsTarget_leq_negativeCoefficientVariable_getsNarrowed() {
        // v1 - v2 <= target; v1=10 (singleton), v2 open [0,10], target=3 (singleton)
        // -> 10 - v2 <= 3 -> v2 >= 7
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(10, 10), v2, IntRangeDomain.of(0, 10), t, IntRangeDomain.of(3, 3));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, -1.0}, t, Operator.LEQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(v2)).isEqualTo(IntRangeDomain.of(7, 10));
    }

    @Test
    void propagateWeightedSumVsTarget_zeroCoefficient_variableUntouched() {
        // v1 has coefficient 0 -> contributes nothing and is never narrowed, regardless of target
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(0, 10), v2, IntRangeDomain.of(0, 10), t, IntRangeDomain.of(5, 5));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{0.0, 1.0}, t, Operator.EQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get()).doesNotContainKey(v1);
        assertThat(result.get().get(v2)).isEqualTo(IntRangeDomain.of(5, 5));
    }

    @Test
    void propagateWeightedSumVsTarget_infeasible_noOverlapPossible() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(0, 2), v2, IntRangeDomain.of(0, 2), t, IntRangeDomain.of(100, 200));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, -1.0}, t, Operator.EQ, domains);
        assertThat(result).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_nonPropagatingOperator_isNoOp() {
        // NEQ isn't one of {EQ, LEQ, GEQ} -- always a no-op, even for domains that would be
        // infeasible under EQ
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(0, 2), v2, IntRangeDomain.of(0, 2), t, IntRangeDomain.of(100, 200));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, 1.0}, t, Operator.NEQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagateWeightedSumVsTarget_wideDomains_noChange() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                v1, IntRangeDomain.of(0, 10), v2, IntRangeDomain.of(0, 10), t, IntRangeDomain.of(0, 20));
        var result = NumericBounds.propagateWeightedSumVsTarget(
                List.of(v1, v2), new double[]{1.0, 1.0}, t, Operator.EQ, domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    /** Its early return when no term's range exceeds the slack changes no result. */
    @Test
    void propagateWeightedSumVsTarget_matchesNarrowingEveryTerm() {
        var random = new java.util.Random(1);
        List<Variable<Integer>> pool = List.of(v1, v2, F.create("v3"), F.create("v4"));
        Operator[] operators = {Operator.EQ, Operator.LEQ, Operator.GEQ};
        for (int trial = 0; trial < 20_000; trial++) {
            int n = 1 + random.nextInt(pool.size());
            List<Variable<Integer>> variables = pool.subList(0, n);
            double[] coefficients = new double[n];
            Map<Variable<?>, Domain<?>> domains = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) {
                coefficients[i] = random.nextInt(7) - 3;
                domains.put(variables.get(i), randomDomain(random));
            }
            domains.put(t, randomDomain(random));
            Operator operator = operators[random.nextInt(operators.length)];
            assertThat(NumericBounds.propagateWeightedSumVsTarget(variables, coefficients, t, operator, domains))
                    .isEqualTo(narrowingEveryTerm(variables, coefficients, operator, domains));
        }
    }

    private static Domain<Integer> randomDomain(java.util.Random random) {
        int min = random.nextInt(11) - 5;
        if (random.nextBoolean()) return IntRangeDomain.of(min, min + random.nextInt(6));
        return NumericDiscreteDomain.of(min, min + 1 + random.nextInt(3), min + 5 + random.nextInt(3));
    }

    /** {@link NumericBounds#propagateWeightedSumVsTarget}'s narrowing, tried on every term. */
    @SuppressWarnings("unchecked")
    private Optional<Map<Variable<?>, Domain<?>>> narrowingEveryTerm(
            List<Variable<Integer>> variables, double[] coefficients, Operator operator, Map<Variable<?>, Domain<?>> domains) {
        int n = variables.size();
        double[] mins = new double[n];
        double[] maxs = new double[n];
        Domain<Integer> target = (Domain<Integer>) domains.get(t);
        double targetMin = NumericBounds.min(target), targetMax = NumericBounds.max(target);
        double totalMin = -targetMax, totalMax = -targetMin;
        for (int i = 0; i < n; i++) {
            Domain<Integer> domain = (Domain<Integer>) domains.get(variables.get(i));
            double low = coefficients[i] * NumericBounds.min(domain), high = coefficients[i] * NumericBounds.max(domain);
            mins[i] = Math.min(low, high);
            maxs[i] = Math.max(low, high);
            totalMin += mins[i];
            totalMax += maxs[i];
        }
        if ((operator != Operator.GEQ && 0 < totalMin) || (operator != Operator.LEQ && 0 > totalMax)) return Optional.empty();
        Map<Variable<?>, Domain<?>> updated = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) {
            if (coefficients[i] == 0) continue;
            double upper = operator != Operator.GEQ ? -(totalMin - mins[i]) : Double.POSITIVE_INFINITY;
            double lower = operator != Operator.LEQ ? -(totalMax - maxs[i]) : Double.NEGATIVE_INFINITY;
            double newMin = coefficients[i] > 0 ? lower / coefficients[i] : upper / coefficients[i];
            double newMax = coefficients[i] > 0 ? upper / coefficients[i] : lower / coefficients[i];
            if (!NumericBounds.narrowInto(updated, variables.get(i), (Domain<Integer>) domains.get(variables.get(i)), newMin, newMax)) {
                return Optional.empty();
            }
        }
        double newMin = operator != Operator.GEQ ? totalMin + targetMax : Double.NEGATIVE_INFINITY;
        double newMax = operator != Operator.LEQ ? totalMax + targetMin : Double.POSITIVE_INFINITY;
        if (!NumericBounds.narrowInto(updated, t, target, newMin, newMax)) return Optional.empty();
        return Optional.of(updated);
    }

    @Test
    void narrow_aDiscreteDomainThatIsNotNumeric_deletesOutsideTheBounds() {
        assertThat(NumericBounds.narrow(ObjectDomains.holding(1, 2, 3), 0, 5)).isEmpty();
        assertThat(NumericBounds.narrow(ObjectDomains.holding(1, 2, 3), 2, 2)).contains(NumericDiscreteDomain.of(2));
    }
}
