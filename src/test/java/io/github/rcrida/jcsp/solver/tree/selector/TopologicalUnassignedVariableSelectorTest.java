package io.github.rcrida.jcsp.solver.tree.selector;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.constraints.binary.Arc;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TopologicalUnassignedVariableSelectorTest {
    static final Variable.Factory FACTORY = new Variable.Factory();
    static final Domain<Integer> DOMAIN = NumericDiscreteDomain.of(1, 2, 3);
    static final Variable<Integer> A = FACTORY.create("A");
    static final Variable<Integer> B = FACTORY.create("B");
    static final List<Arc> ARCS = List.of(Arc.of(A, B));
    static final ConstraintSatisfactionProblem TCSP = ConstraintSatisfactionProblem.builder()
            .variableDomain(A, DOMAIN)
            .variableDomain(B, DOMAIN)
            .notEqualsConstraint(A, B)
            .build();
    TopologicalUnassignedVariableSelector selector = new TopologicalUnassignedVariableSelector(ARCS);

    static Stream<Arguments> select() {
        return Stream.of(
                Arguments.of(Assignment.empty(), B),
                Arguments.of(Assignment.of(Map.of(A, 1)), B)
        );
    }

    @ParameterizedTest
    @MethodSource
    void select(Assignment assignment, Variable<?> expected) {
        assertThat(selector.select(TCSP, assignment)).isEqualTo(expected);
    }

    @Test
    void select_illegal() {
        assertThatThrownBy(() -> selector.select(TCSP, Assignment.of(Map.of(A, 1, B, 2))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No unassigned arc found");
    }

    @Test
    void select_assertIsTree() {
        assertThatThrownBy(() -> selector.select(ConstraintSatisfactionProblem.builder().build(), Assignment.empty()))
                .isInstanceOf(AssertionError.class);
    }
}
