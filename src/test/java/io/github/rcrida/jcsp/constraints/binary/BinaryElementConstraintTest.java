package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

public class BinaryElementConstraintTest {
    static final Variable.Factory F = new Variable.Factory();
    static final Variable<Integer> INDEX = F.create("index");
    static final Variable<String> RESULT = F.create("result");
    static final List<String> ARRAY = List.of("alpha", "beta", "gamma");

    BinaryElementConstraint<String> constraint;

    @BeforeEach
    void setUp() {
        constraint = BinaryElementConstraint.of(INDEX, RESULT, ARRAY);
    }

    @Test
    void hasSupportAlongArc_agreesWithTryingEveryValue() {
        Random random = new Random(20261208);
        Variable<Integer> index = F.create("supportIndex"), result = F.create("supportResult");
        for (int trial = 0; trial < 300; trial++) {
            List<Integer> array = new ArrayList<>();
            for (int i = 0, n = 1 + random.nextInt(8); i < n; i++) array.add(random.nextInt(5));
            var element = BinaryElementConstraint.of(index, result, array);
            DiscreteDomain<Integer> indices = randomSubset(random, -1, array.size() + 1);
            DiscreteDomain<Integer> results = randomSubset(random, -1, 6);
            for (int i : indices.toList()) {
                assertThat(element.hasSupportAlongArc(true, i, results))
                        .isEqualTo(results.toList().stream().anyMatch(r -> element.isSatisfiedBy(i, r)));
            }
            for (int r : results.toList()) {
                assertThat(element.hasSupportAlongArc(false, r, indices))
                        .isEqualTo(indices.toList().stream().anyMatch(i -> element.isSatisfiedBy(i, r)));
            }
        }
    }

    private static DiscreteDomain<Integer> randomSubset(Random random, int min, int max) {
        List<Integer> values = new ArrayList<>();
        for (int v = min; v <= max; v++) if (random.nextBoolean()) values.add(v);
        if (values.isEmpty()) values.add(min);
        return NumericDiscreteDomain.of(values.toArray(Integer[]::new));
    }

    @Test
    void validIndex_matchingResult_satisfied() {
        assertThat(constraint.isSatisfiedBy(0, "alpha")).isTrue();
        assertThat(constraint.isSatisfiedBy(1, "beta")).isTrue();
        assertThat(constraint.isSatisfiedBy(2, "gamma")).isTrue();
    }

    @Test
    void validIndex_nonMatchingResult_notSatisfied() {
        assertThat(constraint.isSatisfiedBy(0, "beta")).isFalse();
        assertThat(constraint.isSatisfiedBy(1, "gamma")).isFalse();
        assertThat(constraint.isSatisfiedBy(2, "alpha")).isFalse();
    }

    @Test
    void outOfBoundsIndex_notSatisfied() {
        assertThat(constraint.isSatisfiedBy(-1, "alpha")).isFalse();
        assertThat(constraint.isSatisfiedBy(3, "alpha")).isFalse();
    }

    @Test
    void partialAssignment_satisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(INDEX, 0)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(RESULT, "alpha")))).isTrue();
    }

    @Test
    void testToString() {
        assertThat(constraint.toString()).isEqualTo("<(index, result), result = [alpha, beta, gamma][index]>");
    }

    @Test
    void of_createsEquivalentConstraint() {
        assertThat(BinaryElementConstraint.of(INDEX, RESULT, ARRAY)).isEqualTo(constraint);
    }

    @Test
    void solver_elementConstraint_exactSolutions() {
        // result must equal the array value at the given index; each index maps to exactly one result.
        var resultDomain = DiscreteDomain.<String>builder().values(ARRAY).build();
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(INDEX, IntRangeDomain.of(0, 2))
                .variableDomain(RESULT, resultDomain)
                .elementConstraint(INDEX, RESULT, ARRAY)
                .build();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp).getSolutions()).hasSize(3);
    }
}
