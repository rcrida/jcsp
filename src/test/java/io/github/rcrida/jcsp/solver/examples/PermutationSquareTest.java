package io.github.rcrida.jcsp.solver.examples;
import io.github.rcrida.jcsp.solver.Solver;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.val;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Permutation involution puzzle modelled as a CSP using {@code elementVariableConstraint}.
 *
 * <p>An involution is a permutation p of {0..n-1} that equals its own inverse:
 * {@code p(p(i)) == i} for every i. The {@code elementVariableConstraint}
 * binds each result variable to {@code p[p[i]]}, which is then fixed to i.
 *
 * <p>The 10 involutions of {0,1,2,3} are:
 * <ul>
 *   <li>[0,1,2,3] — identity</li>
 *   <li>[1,0,2,3], [2,1,0,3], [3,1,2,0], [0,2,1,3], [0,3,2,1], [0,1,3,2] — one transposition</li>
 *   <li>[1,0,3,2], [2,3,0,1], [3,2,1,0] — two disjoint transpositions</li>
 * </ul>
 */
public class PermutationSquareTest {
    static final Variable.Factory F = new Variable.Factory();

    static final Variable<Integer> P0 = F.create("p0");
    static final Variable<Integer> P1 = F.create("p1");
    static final Variable<Integer> P2 = F.create("p2");
    static final Variable<Integer> P3 = F.create("p3");
    static final List<Variable<Integer>> P = List.of(P0, P1, P2, P3);

    // r[i] = p[p[i]]; constrained to equal i
    static final Variable<Integer> R0 = F.create("r0");
    static final Variable<Integer> R1 = F.create("r1");
    static final Variable<Integer> R2 = F.create("r2");
    static final Variable<Integer> R3 = F.create("r3");

    static ConstraintSatisfactionProblem problem() {
        val domain = IntRangeDomain.of(0, 3);
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(P0, domain).variableDomain(P1, domain)
                .variableDomain(P2, domain).variableDomain(P3, domain)
                .variableDomain(R0, domain).variableDomain(R1, domain)
                .variableDomain(R2, domain).variableDomain(R3, domain)
                .allDiffConstraint(Set.of(P0, P1, P2, P3))   // p is a permutation
                .elementVariableConstraint(P0, R0, P)         // r0 = p[p0]
                .elementVariableConstraint(P1, R1, P)         // r1 = p[p1]
                .elementVariableConstraint(P2, R2, P)         // r2 = p[p2]
                .elementVariableConstraint(P3, R3, P)         // r3 = p[p3]
                .equalsConstraint(R0, 0)                      // p(p(0)) = 0
                .equalsConstraint(R1, 1)                      // p(p(1)) = 1
                .equalsConstraint(R2, 2)                      // p(p(2)) = 2
                .equalsConstraint(R3, 3)                      // p(p(3)) = 3
                .build();
    }

    @Test
    void involutions_of_4_elements() {
        val solutions = Solver.Factory.INSTANCE.createSolver(problem()).getSolutions().toList();
        assertThat(solutions).hasSize(10);
        solutions.forEach(System.out::println);
    }
}
