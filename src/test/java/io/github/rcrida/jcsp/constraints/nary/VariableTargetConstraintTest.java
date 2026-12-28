package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class VariableTargetConstraintTest {
    // Created so the target's index falls between the terms'.
    static final Variable.Factory F = new Variable.Factory();
    static final Variable<Integer> A = F.create("a_vt");
    static final Variable<Integer> T = F.create("t_vt");
    static final Variable<Integer> B = F.create("b_vt");
    static final Variable<Boolean> P = F.create("p_vt");
    static final Variable<Boolean> Q = F.create("q_vt");

    @Test void scopeIsTheTermsPlusTheTargetInIndexOrder() {
        MaxVariableConstraint<Integer> c = MaxVariableConstraint.of(new LinkedHashSet<>(List.of(B, A)), Operator.EQ, T);
        assertThat(c.getVariables()).containsExactly(A, T, B);
        assertThat(c.getTerms()).containsExactly(A, B);
        assertThat(c.getTarget()).isEqualTo(T);
        assertThat(c.getOperator()).isEqualTo(Operator.EQ);
    }

    @Test void aTargetThatIsAlsoATermIsInTheScopeOnceButStaysATerm() {
        MaxVariableConstraint<Integer> c = MaxVariableConstraint.of(Set.of(A, B), Operator.EQ, A);
        assertThat(c.getVariables()).containsExactly(A, B);
        assertThat(c.getTerms()).containsExactly(A, B);
    }

    @Test void termsFollowTheTypedFieldsOrder() {
        Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
        coefficients.put(B, 2);
        coefficients.put(A, 3);
        LinearVariableConstraint<Integer> linear = LinearVariableConstraint.of(coefficients, Operator.EQ, T);
        assertThat(linear.getTerms()).containsExactlyElementsOf(linear.getCoefficients().keySet());

        AbsoluteDifferenceVariableConstraint<Integer> dist = AbsoluteDifferenceVariableConstraint.of(B, A, Operator.EQ, T);
        assertThat(dist.getTerms()).containsExactly(B, A);
    }

    @Test void booleanTermsTakeANumericTarget() {
        Map<Variable<Boolean>, Integer> coefficients = new LinkedHashMap<>();
        coefficients.put(Q, 1);
        coefficients.put(P, 2);
        LinearBooleanVariableConstraint<Integer> c = LinearBooleanVariableConstraint.of(coefficients, Operator.LEQ, T);
        assertThat(c.getTerms()).containsExactly(P, Q);
        assertThat(c.getVariables()).containsExactly(T, P, Q);
    }

    @Test void absoluteDifferenceTakesItsOperandsInEitherOrder() {
        AbsoluteDifferenceVariableConstraint<Integer> rightFirst = AbsoluteDifferenceVariableConstraint.<Integer>builder()
                .right(B).left(A).operator(Operator.EQ).target(T).build();
        assertThat(rightFirst.getTerms()).containsExactly(A, B);
        assertThat(rightFirst).isEqualTo(AbsoluteDifferenceVariableConstraint.of(A, B, Operator.EQ, T));
    }

    @Test void equalityIgnoresTheDerivedTerms() {
        SumVariableConstraint<Integer> one = SumVariableConstraint.of(Set.of(A, B), Operator.EQ, T);
        SumVariableConstraint<Integer> two = SumVariableConstraint.of(new LinkedHashSet<>(List.of(B, A)), Operator.EQ, T);
        assertThat(one).isEqualTo(two).hasSameHashCodeAs(two);
        assertThat(one).isNotEqualTo(SumVariableConstraint.of(Set.of(A, B), Operator.LEQ, T));
        assertThat(one).isNotEqualTo(SumVariableConstraint.of(Set.of(A, T), Operator.EQ, B));
    }
}
