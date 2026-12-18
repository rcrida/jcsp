package io.github.rcrida.jcsp.solver.examples;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.Solver;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.val;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Demonstrates InverseConstraint for bidirectional task assignment.
 *
 * <p>Four engineers are each assigned exactly one of four tasks (a permutation), all numbered
 * from 0. Each engineer has a restricted skill set, modelled as their domain:
 * <ul>
 *   <li>Engineer 0: tasks {0, 1}</li>
 *   <li>Engineer 1: tasks {1, 2}</li>
 *   <li>Engineer 2: tasks {2, 3}</li>
 *   <li>Engineer 3: tasks {0, 3}</li>
 * </ul>
 *
 * <p>The {@code inverse} constraint links the forward mapping ({@code task[i]} = task for
 * engineer {@code i}) to the backward mapping ({@code lead[j]} = engineer leading task
 * {@code j}), enabling efficient lookup in both directions and bidirectional propagation.
 *
 * <p>Combined with AllDiff on {@code task}, exactly two valid assignments exist:
 * <pre>
 *   [0, 1, 2, 3] → engineers 0..3 lead tasks 0..3 respectively
 *   [1, 2, 3, 0] → engineer 3 leads task 0; 0 leads task 1; 1 leads task 2; 2 leads task 3
 * </pre>
 */
public class TaskAssignmentInverseTest {
    static final Variable.Factory F = new Variable.Factory();
    static final int N = 4;

    // task[i] = task (0..N-1) assigned to engineer i
    static final Variable<Integer> task0 = F.create("task0");
    static final Variable<Integer> task1 = F.create("task1");
    static final Variable<Integer> task2 = F.create("task2");
    static final Variable<Integer> task3 = F.create("task3");

    // lead[j] = engineer (0..N-1) leading task j
    static final Variable<Integer> lead0 = F.create("lead0");
    static final Variable<Integer> lead1 = F.create("lead1");
    static final Variable<Integer> lead2 = F.create("lead2");
    static final Variable<Integer> lead3 = F.create("lead3");

    static final List<Variable<Integer>> tasks = List.of(task0, task1, task2, task3);
    static final List<Variable<Integer>> leads = List.of(lead0, lead1, lead2, lead3);

    static ConstraintSatisfactionProblem buildProblem() {
        return ConstraintSatisfactionProblem.builder()
                // Skill domains: each engineer can only do certain tasks
                .variableDomain(task0, NumericDiscreteDomain.of(0, 1))
                .variableDomain(task1, NumericDiscreteDomain.of(1, 2))
                .variableDomain(task2, NumericDiscreteDomain.of(2, 3))
                .variableDomain(task3, NumericDiscreteDomain.of(0, 3))
                // Inverse mapping: knowing which engineer leads each task
                .variableDomain(lead0, IntRangeDomain.of(0, N - 1))
                .variableDomain(lead1, IntRangeDomain.of(0, N - 1))
                .variableDomain(lead2, IntRangeDomain.of(0, N - 1))
                .variableDomain(lead3, IntRangeDomain.of(0, N - 1))
                // Each engineer gets a different task (permutation)
                .allDiffConstraint(Set.of(task0, task1, task2, task3))
                // Bidirectional consistency: task[i]==j ↔ lead[j]==i
                .inverseConstraint(tasks, leads)
                .build();
    }

    @Test
    void exactlyTwoSolutions() {
        val solutions = Solver.Factory.INSTANCE.createSolver(buildProblem()).getSolutions().toList();
        assertThat(solutions).hasSize(2);
    }

    @Test
    void solutionsAreValid() {
        val solutions = Solver.Factory.INSTANCE.createSolver(buildProblem()).getSolutions().toList();

        assertThat(solutions).allSatisfy(sol -> {
            // task[i] gives engineer i's task, and lead[task] must give engineer i back
            for (int i = 0; i < N; i++) {
                int task = sol.getValue(tasks.get(i)).orElseThrow();
                int engineer = sol.getValue(leads.get(task)).orElseThrow();
                assertThat(engineer).isEqualTo(i);
            }
        });
    }

    @Test
    void firstSolution_engineersFollowSkillDomains() {
        val solutions = Solver.Factory.INSTANCE.createSolver(buildProblem()).getSolutions().toList();

        assertThat(solutions).allSatisfy(sol -> {
            // Each engineer's assigned task must be in their skill domain
            assertThat(sol.getValue(task0).orElseThrow()).isIn(0, 1);
            assertThat(sol.getValue(task1).orElseThrow()).isIn(1, 2);
            assertThat(sol.getValue(task2).orElseThrow()).isIn(2, 3);
            assertThat(sol.getValue(task3).orElseThrow()).isIn(0, 3);
        });
    }

    @Test
    void knownAssignments() {
        val solutions = Solver.Factory.INSTANCE.createSolver(buildProblem()).getSolutions().toList();

        // Solution A: [0,1,2,3] — engineer i leads task i, inverse is identity
        assertThat(solutions).anySatisfy(sol -> {
            assertThat(sol.getValue(task0)).hasValue(0);
            assertThat(sol.getValue(task1)).hasValue(1);
            assertThat(sol.getValue(task2)).hasValue(2);
            assertThat(sol.getValue(task3)).hasValue(3);
            assertThat(sol.getValue(lead0)).hasValue(0);
            assertThat(sol.getValue(lead1)).hasValue(1);
            assertThat(sol.getValue(lead2)).hasValue(2);
            assertThat(sol.getValue(lead3)).hasValue(3);
        });

        // Solution B: [1,2,3,0] — cyclic shift; engineer 3 leads task 0
        assertThat(solutions).anySatisfy(sol -> {
            assertThat(sol.getValue(task0)).hasValue(1);
            assertThat(sol.getValue(task1)).hasValue(2);
            assertThat(sol.getValue(task2)).hasValue(3);
            assertThat(sol.getValue(task3)).hasValue(0);
            assertThat(sol.getValue(lead0)).hasValue(3);
            assertThat(sol.getValue(lead1)).hasValue(0);
            assertThat(sol.getValue(lead2)).hasValue(1);
            assertThat(sol.getValue(lead3)).hasValue(2);
        });
    }
}
