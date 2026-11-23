package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DisjunctionConstraintTest {
    private static final Variable.Factory FACTORY = new Variable.Factory();
    private static final Variable<Integer> M1 = FACTORY.create("m1");
    private static final Variable<Integer> M2 = FACTORY.create("m2");
    private static final Variable<Integer> S1 = FACTORY.create("s1");
    private static final Variable<Integer> S2 = FACTORY.create("s2");

    /** m1 != m2, or s1 + 3 <= s2, or s2 + 2 <= s1: two tasks on different machines or not overlapping. */
    private static final DisjunctionConstraint NO_OVERLAP = DisjunctionConstraint.of(List.of(
            BinaryNotEqualsConstraint.of(M1, M2),
            BinaryOffsetConstraint.of(S1, 3, Operator.LEQ, S2),
            BinaryOffsetConstraint.of(S2, 2, Operator.LEQ, S1)));

    private static Map<Variable<?>, Domain<?>> domains(Domain<?> m1, Domain<?> m2, Domain<?> s1, Domain<?> s2) {
        return Map.of(M1, m1, M2, m2, S1, s1, S2, s2);
    }

    @Test
    void of_coversEveryDisjunctsVariables() {
        assertThat(NO_OVERLAP.getVariables()).containsExactlyInAnyOrder(M1, M2, S1, S2);
        assertThat(NO_OVERLAP.getDisjuncts()).hasSize(3);
        assertThat(NO_OVERLAP.getRelation()).isEqualTo("or(3 relations)");
    }

    @Test
    void of_assertsTwoPropagatableDisjuncts() {
        assertThatThrownBy(() -> DisjunctionConstraint.of(List.of(BinaryNotEqualsConstraint.of(M1, M2))))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> DisjunctionConstraint.of(List.of(BinaryNotEqualsConstraint.of(M1, M2),
                io.github.rcrida.jcsp.constraints.unary.UnaryPredicateConstraint.of(S1, v -> v > 0))))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void isSatisfiedBy_holdsWhenAnyDisjunctDoes() {
        assertThat(NO_OVERLAP.isSatisfiedBy(Valuation.of(Map.of(M1, 1, M2, 2, S1, 0, S2, 0)))).isTrue();
        assertThat(NO_OVERLAP.isSatisfiedBy(Valuation.of(Map.of(M1, 1, M2, 1, S1, 0, S2, 3)))).isTrue();
        assertThat(NO_OVERLAP.isSatisfiedBy(Valuation.of(Map.of(M1, 1, M2, 1, S1, 0, S2, 1)))).isFalse();
        assertThat(NO_OVERLAP.isSatisfiedBy(Valuation.of(Map.of(M1, 1, M2, 1)))).isTrue();
    }

    @Test
    void propagate_twoDisjunctsStillPossible_narrowsNothing() {
        var result = NO_OVERLAP.propagate(domains(IntRangeDomain.of(1, 2), IntRangeDomain.of(1, 2),
                IntRangeDomain.of(0, 9), IntRangeDomain.of(0, 9)));
        assertThat(result).hasValueSatisfying(updates -> assertThat(updates).isEmpty());
    }

    @Test
    void propagate_onlyOneDisjunctLeft_propagatesIt() {
        // Same machine, and s2 cannot come first (s2 + 2 <= s1 needs s1 >= 2), so s1 + 3 <= s2.
        var result = NO_OVERLAP.propagate(domains(IntRangeDomain.of(1, 1), IntRangeDomain.of(1, 1),
                IntRangeDomain.of(0, 1), IntRangeDomain.of(0, 9)));
        assertThat(result).hasValueSatisfying(updates ->
                assertThat(((NumericDomain<?>) updates.get(S2)).getMin().intValue()).isEqualTo(3));
    }

    @Test
    void propagate_everyDisjunctInfeasible_failsWithAnExplanation() {
        Map<Variable<?>, Domain<?>> domains = domains(IntRangeDomain.of(1, 1), IntRangeDomain.of(1, 1),
                IntRangeDomain.of(0, 1), IntRangeDomain.of(0, 1));
        assertThat(NO_OVERLAP.propagate(domains)).isEmpty();
        assertThat(NO_OVERLAP.explainInfeasible(domains)).isPresent();
    }

    @Test
    void propagate_aDisjunctThatMustHold_endsPropagation() {
        // m1 != m2 must hold (m1 is fixed outside m2's domain), so the other disjunct is left alone.
        var constraint = DisjunctionConstraint.of(List.of(
                BinaryNotEqualsConstraint.of(M1, M2),
                BinaryOffsetConstraint.of(S1, 3, Operator.LEQ, S2)));
        Map<Variable<?>, Domain<?>> domains = Map.of(M1, IntRangeDomain.of(1, 1), M2, IntRangeDomain.of(3, 4),
                S1, IntRangeDomain.of(0, 9), S2, IntRangeDomain.of(0, 9));
        assertThat(constraint.isNecessarilySatisfied(domains)).isTrue();
        assertThat(constraint.propagate(domains)).hasValueSatisfying(updates -> assertThat(updates).isEmpty());
        assertThat(NO_OVERLAP.isNecessarilySatisfied(domains(IntRangeDomain.of(1, 2), IntRangeDomain.of(1, 2),
                IntRangeDomain.of(0, 9), IntRangeDomain.of(0, 9)))).isFalse();
    }

    @Test
    void equalDisjunctions_areEqual() {
        var again = DisjunctionConstraint.of(List.of(
                BinaryNotEqualsConstraint.of(M1, M2),
                BinaryOffsetConstraint.of(S1, 3, Operator.LEQ, S2),
                BinaryOffsetConstraint.of(S2, 2, Operator.LEQ, S1)));
        assertThat(again).isEqualTo(NO_OVERLAP).hasSameHashCodeAs(NO_OVERLAP);
    }
}
