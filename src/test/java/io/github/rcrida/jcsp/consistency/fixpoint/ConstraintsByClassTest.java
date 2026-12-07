package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ConstraintsByClassTest {
    private final Variable.Factory variableFactory = new Variable.Factory();

    /** Constraints of three classes, interleaved, so a type spanning two classes must be re-merged. */
    private ConstraintSatisfactionProblem interleaved() {
        var builder = ConstraintSatisfactionProblem.builder();
        List<Variable<Integer>> variables = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Variable<Integer> variable = variableFactory.create("x" + i);
            variables.add(variable);
            builder.variableDomain(variable, IntRangeDomain.of(0, 9));
        }
        for (int i = 0; i + 1 < variables.size(); i++) {
            Variable<Integer> left = variables.get(i);
            Variable<Integer> right = variables.get(i + 1);
            switch (i % 3) {
                case 0 -> builder.constraint(BinaryNotEqualsConstraint.of(left, right));
                case 1 -> builder.constraint(BinaryOffsetConstraint.of(left, 1, Operator.LEQ, right));
                default -> builder.constraint(SumBoundConstraint.of(Set.of(left, right), Operator.LEQ, 12));
            }
        }
        return builder.build();
    }

    @Test
    void instancesOf_matchesAFilterOfTheConstraintsInTheirOrder() {
        ConstraintSatisfactionProblem csp = interleaved();
        ConstraintsByClass grouped = ConstraintsByClass.of(csp);

        for (Class<?> type : List.of(Constraint.class, BinaryConstraint.class, BinaryNotEqualsConstraint.class,
                SumBoundConstraint.class, LinearBoundConstraint.class)) {
            assertThat(List.<Object>copyOf(grouped.instancesOf(type))).as(type.getSimpleName())
                    .containsExactlyElementsOf(csp.getConstraints().stream().filter(type::isInstance).toList());
        }
        assertThat(grouped.instancesOf(BinaryConstraint.class)).hasSize(5);
        assertThat(grouped.instancesOf(LinearBoundConstraint.class)).isEmpty();
    }

    @Test
    void of_reusesTheGroupingUntilTheConstraintSetChanges() {
        ConstraintSatisfactionProblem csp = interleaved();
        ConstraintsByClass grouped = ConstraintsByClass.of(csp);
        Variable<?> first = csp.getVariableDomains().keySet().iterator().next();
        ConstraintSatisfactionProblem withNogood = csp.withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(first, 0))));

        assertThat(ConstraintsByClass.of(csp)).isSameAs(grouped);
        ConstraintsByClass regrouped = ConstraintsByClass.of(withNogood);
        assertThat(regrouped).isNotSameAs(grouped);
        assertThat(regrouped.instancesOf(GroundNogoodConstraint.class)).hasSize(1);
    }
}
