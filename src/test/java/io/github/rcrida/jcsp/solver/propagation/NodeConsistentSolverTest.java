package io.github.rcrida.jcsp.solver.propagation;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class NodeConsistentSolverTest {
    final Variable.Factory F = new Variable.Factory();

    @Test
    void innerSeesDomainsNarrowedByUnaryConstraints() {
        Variable<Integer> x = F.create("x"), y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 5))
                .variableDomain(y, IntRangeDomain.of(1, 5))
                .comparatorConstraint(x, Operator.GEQ, 4)
                .build();
        List<ConstraintSatisfactionProblem> seen = new ArrayList<>();
        var solver = NodeConsistentSolver.builder().inner(p -> {
            seen.add(p);
            return Stream.empty();
        }).build();

        assertThat(solver.getSolutions(csp)).isEmpty();

        assertThat(seen).singleElement().satisfies(p -> {
            assertThat(p.getDomain(x)).isEqualTo(IntRangeDomain.of(4, 5));
            assertThat(p.getDomain(y)).isEqualTo(IntRangeDomain.of(1, 5));
        });
    }

    @Test
    void unaryWipeout_returnsEmptyWithoutCallingInner() {
        Variable<Integer> x = F.create("x");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .comparatorConstraint(x, Operator.GEQ, 4)
                .build();
        List<ConstraintSatisfactionProblem> seen = new ArrayList<>();
        var solver = NodeConsistentSolver.builder().inner(p -> {
            seen.add(p);
            return Stream.empty();
        }).build();

        assertThat(solver.getSolutions(csp)).isEmpty();
        assertThat(seen).isEmpty();
    }
}
