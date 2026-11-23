package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NegatableTest {
    private static final Variable.Factory FACTORY = new Variable.Factory();
    private static final Variable<Integer> X = FACTORY.create("x");
    private static final Variable<Integer> Y = FACTORY.create("y");

    private static List<Constraint> negatables() {
        List<Constraint> constraints = new ArrayList<>();
        constraints.add(BinaryEqualsConstraint.of(X, Y));
        constraints.add(BinaryNotEqualsConstraint.of(X, Y));
        for (Operator operator : Operator.values()) {
            constraints.add(BinaryOffsetConstraint.of(X, 1, operator, Y));
            constraints.add(AbsoluteDifferenceConstraint.of(X, Y, operator, 1));
            constraints.add(UnaryComparatorConstraint.of(X, operator, 2));
            if (operator != Operator.NEQ) constraints.add(BinaryComparatorConstraint.of(X, operator, Y));
        }
        return constraints;
    }

    @Test
    void eachNegation_holdsForExactlyTheValuesItsConstraintRejects() {
        for (Constraint constraint : negatables()) {
            Constraint negation = ((Negatable) constraint).negation();
            assertThat(negation.getVariables()).as("%s", constraint).isEqualTo(constraint.getVariables());
            for (int x = 0; x <= 3; x++) {
                for (int y = 0; y <= 3; y++) {
                    Valuation values = Valuation.of(Map.of(X, x, Y, y));
                    assertThat(negation.isSatisfiedBy(values)).as("%s at x=%d, y=%d", constraint, x, y)
                            .isNotEqualTo(constraint.isSatisfiedBy(values));
                }
            }
        }
    }

    @Test
    void anEqualityComparison_negatesToADisequality() {
        assertThat(BinaryComparatorConstraint.of(X, Operator.EQ, Y).negation()).isEqualTo(BinaryNotEqualsConstraint.of(X, Y));
    }
}
