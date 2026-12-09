package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;

import static org.assertj.core.api.Assertions.assertThat;

/** A constraint iterates its variables in index order, however its caller's collections iterate. */
class ScopeOrderTest {
    private final Variable.Factory factory = new Variable.Factory();
    private final Variable<Integer> a = factory.create("a");
    private final Variable<Integer> b = factory.create("b");
    private final Variable<Integer> c = factory.create("c");

    @Test
    void aScopeGivenOutOfOrderIsIteratedInIndexOrder() {
        var scope = new LinkedHashSet<>(List.of(c, a, b));
        assertThat(SumBoundConstraint.of(scope, Operator.EQ, 3).getVariables()).containsExactly(a, b, c);
    }

    @Test
    void aConcreteConstraintsScopeIsSequenced() {
        SequencedSet<Variable<?>> scope = SumBoundConstraint.of(new LinkedHashSet<>(List.of(c, a, b)), Operator.EQ, 3).getVariables();
        assertThat(scope.getFirst()).isEqualTo(a);
        assertThat(scope.reversed()).containsExactly(c, b, a);
    }

    @Test
    void anEmptyScopeIsEmpty() {
        assertThat(AllDiffConstraint.builder().variable(a).clearVariables().build().getVariables()).isEmpty();
        assertThat(AllDiffConstraint.builder().clearVariables().build().getVariables()).isEmpty();
    }

    @Test
    void theBuilderOrdersTheScopeAsTheFactoryDoes() {
        var constraint = AllDiffConstraint.builder().variable(c).variable(a).variable(b).build();
        assertThat(constraint.getVariables()).containsExactly(a, b, c);
    }

    @Test
    void coefficientsFollowTheScopesOrder() {
        var coefficients = new LinkedHashMap<Variable<Integer>, Integer>();
        coefficients.put(c, 3);
        coefficients.put(a, 1);
        var constraint = LinearBoundConstraint.of(coefficients, Operator.LEQ, 4);
        assertThat(constraint.getCoefficients().keySet()).containsExactly(a, c);
        assertThat(constraint.getVariables()).containsExactly(a, c);
    }

    @Test
    void variableTargetSiblingsOrderTheirOperands() {
        var target = factory.<Integer>create("t");
        var constraint = SumVariableConstraint.of(new LinkedHashSet<>(List.of(c, a)), Operator.EQ, target);
        assertThat(constraint.getSummedVariables()).containsExactly(a, c);
    }
}
