package io.github.rcrida.jcsp.solver.backtrackingsearch;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.control.SolverLimits;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.InconclusiveSearchException;
import io.github.rcrida.jcsp.solver.Inference;
import io.github.rcrida.jcsp.solver.LimitExceededException;
import io.github.rcrida.jcsp.solver.RestartRandomization;
import io.github.rcrida.jcsp.solver.RestartsExhaustedException;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.solver.SolverCancelledException;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.LeastConstrainingValueOrderer;
import io.github.rcrida.jcsp.solver.backtrackingsearch.selector.AdaptiveVariableSelector;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.DomainValuesOrderer;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DomWdegLubySearchTest {

    private final Variable.Factory VF = new Variable.Factory();

    // ── Luby sequence ───────────────────────────────────────────────────────

    @Test
    void lubySequenceFirst15Terms() {
        long[] expected = {1, 1, 2, 1, 1, 2, 4, 1, 1, 2, 1, 1, 2, 4, 8};
        for (int k = 1; k <= 15; k++) {
            assertThat(DomWdegLubySearch.luby(k))
                    .as("luby(%d)", k)
                    .isEqualTo(expected[k - 1]);
        }
    }

    @Test
    void lubyIsPowerOf2AtRunBoundaries() {
        assertThat(DomWdegLubySearch.luby(1)).isEqualTo(1);
        assertThat(DomWdegLubySearch.luby(3)).isEqualTo(2);
        assertThat(DomWdegLubySearch.luby(7)).isEqualTo(4);
        assertThat(DomWdegLubySearch.luby(15)).isEqualTo(8);
        assertThat(DomWdegLubySearch.luby(31)).isEqualTo(16);
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static DomWdegLubySearch solver() {
        return DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build();
    }

    /**
     * Adds a variable fixed to a value of its own, assigned at the root without a node, so the
     * problem's values are not interchangeable and {@link InterchangeableValues} leaves the search
     * alone: the restart tests below need a colouring refuted the long way.
     */
    private ConstraintSatisfactionProblem.ConstraintSatisfactionProblemBuilder withoutInterchangeableValues(
            ConstraintSatisfactionProblem.ConstraintSatisfactionProblemBuilder builder, String name) {
        return builder.variableDomain(VF.create(name), IntRangeDomain.of(0, 0));
    }

    // ── Solving ─────────────────────────────────────────────────────────────

    @Test
    void solvesSimpleTwoVariableCSP() {
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .variableDomain(y, IntRangeDomain.of(1, 3))
                .notEqualsConstraint(x, y)
                .build();

        Optional<Assignment> solution = solver().getSolution(csp);

        assertThat(solution).isPresent();
        int xv = solution.get().getValue(x).orElseThrow();
        int yv = solution.get().getValue(y).orElseThrow();
        assertThat(xv).isNotEqualTo(yv);
    }

    @Test
    void getSolution_searchDepthIsNotBoundedByTheThreadStack() throws InterruptedException {
        // The search is as deep as the number of branching decisions. Recursing once per decision
        // overflowed a default 2MB stack at about 3,500 variables (bmc-ibm-3-04_X2 has 14,930); a
        // 256KB stack reaches the same failure at a depth cheap enough to build in a unit test.
        int variables = 1500;
        var builder = ConstraintSatisfactionProblem.builder();
        for (int i = 0; i < variables; i++) {
            builder.variableDomain(VF.<Integer>create("deep" + i), IntRangeDomain.of(0, 1));
        }
        ConstraintSatisfactionProblem csp = builder.build();
        var result = new AtomicReference<Optional<Assignment>>();
        var failure = new AtomicReference<Throwable>();
        var thread = new Thread(null, () -> {
            try {
                result.set(solver().getSolution(csp));
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "small-stack", 256 * 1024);
        thread.start();
        thread.join();

        assertThat(failure.get()).isNull();
        assertThat(result.get()).hasValueSatisfying(solution -> assertThat(solution.size()).isEqualTo(variables));
    }

    @Test
    void getSolution_childWhoseForcedAssignmentFailsOutright_isAFailedCandidate() {
        // The inference pins b to a's value without checking the constraint between them, so the
        // conflict only surfaces when the child node assigns the variable that is now forced.
        Variable<Integer> a = VF.create("forcedA");
        Variable<Integer> b = VF.create("forcedB");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 2))
                .variableDomain(b, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(a, b)
                .build();
        Inference pinsBToA = (problem, variable, assignment) -> {
            if (!variable.equals(a)) return Optional.of(problem);
            int value = assignment.getValue(a).orElseThrow();
            return Optional.of(problem.withDomain(b, IntRangeDomain.of(value, value)));
        };
        DomWdegLubySearch search = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(pinsBToA)
                .build();

        assertThat(search.getSolution(csp)).isEmpty();
    }

    @Test
    void returnsEmptyForUnsatisfiableCSP() {
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 1))
                .variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y)
                .build();

        assertThat(solver().getSolution(csp)).isEmpty();
    }

    @Test
    void statisticsRemainReadableAfterGenuineUnsatViaGetSolution() {
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 1))
                .variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y)
                .build();
        Statistics statistics = new Statistics();
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .statistics(statistics)
                .build();

        assertThat(limited.getSolution(csp)).isEmpty();

        // Genuine UNSAT carries no Statistics in its return value (Optional.empty()) -- the whole
        // point of the shared statistics field is that the caller already holds this same live
        // reference regardless, so it's still readable and reflects real search activity.
        assertThat(statistics.getNodesExplored()).isGreaterThan(0);
    }

    @Test
    void statisticsRemainReadableAfterEmptyGetSolutionsStream() {
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 1))
                .variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y)
                .build();
        Statistics statistics = new Statistics();
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .statistics(statistics)
                .build();

        assertThat(limited.getSolutions(csp).findFirst()).isEmpty();

        assertThat(statistics.getNodesExplored()).isGreaterThan(0);
    }

    @Test
    void solves4Queens() {
        int n = 4;
        @SuppressWarnings("unchecked")
        Variable<Integer>[] queens = new Variable[n];
        for (int i = 0; i < n; i++) queens[i] = VF.create("q" + i);

        var builder = ConstraintSatisfactionProblem.builder();
        for (Variable<Integer> q : queens) builder.variableDomain(q, IntRangeDomain.of(1, n));
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                final int diff = j - i;
                builder.notEqualsConstraint(queens[i], queens[j]);
                builder.biPredicateConstraint(queens[i], queens[j],
                        (a, b) -> Math.abs((int) a - (int) b) != diff);
            }
        }

        Optional<Assignment> solution = solver().getSolution(builder.build());

        assertThat(solution).isPresent();
        Assignment a = solution.get();
        List<Integer> placed = List.of(
                a.getValue(queens[0]).orElseThrow(),
                a.getValue(queens[1]).orElseThrow(),
                a.getValue(queens[2]).orElseThrow(),
                a.getValue(queens[3]).orElseThrow());
        assertThat(placed).doesNotHaveDuplicates();
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                assertThat(Math.abs(placed.get(i) - placed.get(j))).isNotEqualTo(j - i);
            }
        }
    }

    @Test
    void nogoodLearningDisabled_solvesWithoutRecordingNogoods() {
        // Same CSP as nogoodsLearnedStatisticIncrementsOnFailedBranch: with
        // DefaultValueOrderer, y=1 fails deterministically (z's domain wiped, a backtrack) before
        // y=2 succeeds -- covering both outcomes of Inference.withoutReasonTracking's wrapped
        // applyWithReason (its own apply() delegate returning empty vs present) in one
        // deterministic run, and confirming nothing ever gets recorded into the store.
        Variable<Integer> x = VF.create("nlx");
        Variable<Integer> y = VF.create("nly");
        Variable<Integer> z = VF.create("nlz");
        ConstraintSatisfactionProblem csp = failThenSucceedCsp(x, y, z);

        NogoodStore store = new NogoodStore();
        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer.INSTANCE)
                .inference(Inference.withoutReasonTracking(Solver.Factory.FULL_PROPAGATION_INFERENCE))
                .nogoodStore(store)
                .build();

        Optional<Assignment> solution = solver.getSolution(csp);

        assertThat(solution).isPresent();
        assertThat(solution.get().getValue(y).orElseThrow()).isEqualTo(2);
        assertThat(solution.get().getStatistics().getNogoodsLearned()).isZero();
        assertThat(solution.get().getStatistics().getBacktracks()).isGreaterThan(0);
        assertThat(store.apply(csp)).isEqualTo(csp);
    }

    @Test
    void solvesWithTightBudgetViaRestarts() {
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 5))
                .variableDomain(y, IntRangeDomain.of(1, 5))
                .notEqualsConstraint(x, y)
                .build();

        DomWdegLubySearch tightSolver = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build();

        assertThat(tightSolver.getSolution(csp)).isPresent();
    }

    @Test
    void stagnantRestartsEventuallyDiscardTheWeightsAndThePhaseMemory() {
        // Six variables pairwise different over five values: unsatisfiable, and big enough
        // (5^6 nodes) that a one-failure Luby budget is exceeded again and again rather than the
        // tree being exhausted. At most five variables can ever be assigned, so bestDepth reaches
        // 5 in the first restart and then plateaus — every later restart is stagnant, and the run
        // of them trips STAGNANT_RESTART_LIMIT, which discards both the accumulated weights and
        // the remembered path (see PhaseMemory#reset for why the path is the one that matters).
        var builder = ConstraintSatisfactionProblem.builder();
        List<Variable<Integer>> vars = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Variable<Integer> v = VF.create("v" + i);
            vars.add(v);
            builder.variableDomain(v, IntRangeDomain.of(1, 5));
        }
        for (int i = 0; i < vars.size(); i++) {
            for (int j = i + 1; j < vars.size(); j++) {
                builder.notEqualsConstraint(vars.get(i), vars.get(j));
            }
        }
        ConstraintSatisfactionProblem csp = withoutInterchangeableValues(builder, "fixedStagnant").build();

        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(40)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build();

        // The problem really is unsatisfiable, but this configuration never proved it -- every
        // restart was cut off by its one-failure budget -- so the honest answer is "inconclusive",
        // not Optional.empty() (ADR-0043).
        assertThatThrownBy(() -> solver.getSolution(csp)).isInstanceOf(RestartsExhaustedException.class);
    }

    @Test
    void anInterleavedScheduleProvesWhatTheLubyScheduleCannotAtTheSameRestartCount() {
        // The same unsatisfiable problem as the test above. Within 200 restarts the Luby schedule's
        // budgets stay too small to exhaust the tree; the interleaved schedule's geometric track
        // reaches one long enough, and proves it at restart 46.
        var builder = ConstraintSatisfactionProblem.builder();
        List<Variable<Integer>> vars = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Variable<Integer> v = VF.create("iv" + i);
            vars.add(v);
            builder.variableDomain(v, IntRangeDomain.of(1, 5));
        }
        for (int i = 0; i < vars.size(); i++) {
            for (int j = i + 1; j < vars.size(); j++) {
                builder.notEqualsConstraint(vars.get(i), vars.get(j));
            }
        }
        ConstraintSatisfactionProblem csp = withoutInterchangeableValues(builder, "fixedInterleaved").build();

        DomWdegLubySearch luby = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(200)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build();
        DomWdegLubySearch interleaved = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(200)
                .restartSchedule(RestartSchedule.INTERLEAVED)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build();

        assertThatThrownBy(() -> luby.getSolution(csp)).isInstanceOf(RestartsExhaustedException.class);
        assertThat(interleaved.getSolution(csp)).isEmpty();
    }

    @Test
    void aRestartThatReachesANewDeepestAssignmentClearsTheStagnationCount() {
        // Four variables pairwise different over three values: unsatisfiable, but only provably so
        // below three successful descents (binary ≠ gives no root-level Hall reasoning). So the
        // first restart records depth 3 before exhausting its one-failure budget, and the second
        // restart sees bestDepth > 0 — the progress branch — rather than counting as stagnant.
        Variable<Integer> w = VF.create("w");
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        Variable<Integer> z = VF.create("z");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(w, IntRangeDomain.of(1, 3))
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .variableDomain(y, IntRangeDomain.of(1, 3))
                .variableDomain(z, IntRangeDomain.of(1, 3))
                .notEqualsConstraint(w, x).notEqualsConstraint(w, y).notEqualsConstraint(w, z)
                .notEqualsConstraint(x, y).notEqualsConstraint(x, z)
                .notEqualsConstraint(y, z)
                .variableDomain(VF.create("fixedProgress"), IntRangeDomain.of(0, 0))
                .build();

        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(5)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build();

        assertThatThrownBy(() -> solver.getSolution(csp)).isInstanceOf(RestartsExhaustedException.class);
    }

    /**
     * Neither domain starts as a singleton: a variable already down to one value is assigned
     * without a node of its own, so a conflict among such variables is caught without any inference
     * to learn a nogood from. Dom/wdeg decides {@code y} first (the only variable with two
     * constraints), and both of its values wipe {@code z} out.
     */
    private static ConstraintSatisfactionProblem alwaysWipesOutCsp(Variable<Integer> x, Variable<Integer> y,
                                                                    Variable<Integer> z) {
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .variableDomain(z, IntRangeDomain.of(3, 4))
                .notEqualsConstraint(x, y)
                .equalsConstraint(y, z)
                .build();
    }

    /**
     * As {@link #alwaysWipesOutCsp} but with {@code z∈{2,3}}: {@code y=1} fails by wipeout and
     * {@code y=2} succeeds, forcing {@code x=1} and {@code z=2}.
     */
    private static ConstraintSatisfactionProblem failThenSucceedCsp(Variable<Integer> x, Variable<Integer> y,
                                                                     Variable<Integer> z) {
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .variableDomain(z, IntRangeDomain.of(2, 3))
                .notEqualsConstraint(x, y)
                .equalsConstraint(y, z)
                .build();
    }

    @Test
    void exhaustsAllRestartsWhenBudgetAlwaysExceeded() {
        // y∈{1,2} can never equal z∈{3,4} → every MAC attempt fails immediately.
        // With lubyUnit=1, maxRestarts=1: the first restart exceeds its budget on the first
        // inference failure, the loop exits, and getSolution throws after exhausting all restarts.
        // Covers: BudgetExceeded thrown, catch block, loop exhaustion, log.warn path.
        ConstraintSatisfactionProblem csp = alwaysWipesOutCsp(VF.create("x"), VF.create("y"), VF.create("z"));

        DomWdegLubySearch extremelyTightSolver = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(1)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build();

        assertThatThrownBy(() -> extremelyTightSolver.getSolution(csp))
                .isInstanceOf(RestartsExhaustedException.class)
                .isInstanceOf(InconclusiveSearchException.class)
                .hasMessageContaining("exhausted 1 restarts");
    }

    @Test
    void backtrackingWhenInferenceCannotDetectDeadEnd() {
        // N-ary predicate constraints are not propagated by MAC/inference, so
        // searchOne must recurse into dead-end subtrees and backtrack.
        // Specifically: x=1 leads to a subtree with no solution (1+?+?≠6 for
        // y,z∈{1,2}), so searchOne returns empty and the outer loop must
        // continue to x=2 — covering the result.isPresent() → false branch.
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        Variable<Integer> z = VF.create("z");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .variableDomain(z, IntRangeDomain.of(1, 2))
                .predicateConstraint(Set.of(x, y, z), a ->
                        (int) a.getValue(x).orElseThrow()
                      + (int) a.getValue(y).orElseThrow()
                      + (int) a.getValue(z).orElseThrow() == 6)
                .build();

        assertThat(solver().getSolution(csp)).hasValueSatisfying(a -> {
            assertThat((int) a.getValue(x).orElseThrow()).isEqualTo(2);
            assertThat((int) a.getValue(y).orElseThrow()).isEqualTo(2);
            assertThat((int) a.getValue(z).orElseThrow()).isEqualTo(2);
        });
    }

    // ── Nogood learning ───────────────────────────────────────────────────────

    @Test
    void prepopulatedNogoodPrunesBranchDuringGetSolutions() {
        // x ∈ {1,2}, y ∈ {1,2}, x≠y → two solutions: (1,2) and (2,1).
        // Pre-loading nogood {x=1} prunes the x=1 branch entirely, leaving only (2,1).
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(x, y)
                .build();

        NogoodStore store = new NogoodStore();
        store.record(GroundNogoodConstraint.of(java.util.Map.of(x, 1)));

        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .nogoodStore(store)
                .build();

        List<Assignment> solutions = solver.getSolutions(csp).toList();
        assertThat(solutions).hasSize(1);
        assertThat(solutions.get(0).getValue(x).orElseThrow()).isEqualTo(2);
    }

    @Test
    void prepopulatedNogoodsBlockAllBranchesDuringGetSolution() {
        // x ∈ {1,2}, y ∈ {1,2}, x≠y — nogoods blocking both root choices make problem
        // appear unsolvable even though the CSP itself is satisfiable.
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(x, y)
                .build();

        NogoodStore store = new NogoodStore();
        store.record(GroundNogoodConstraint.of(java.util.Map.of(x, 1)));
        store.record(GroundNogoodConstraint.of(java.util.Map.of(x, 2)));

        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .nogoodStore(store)
                .build();

        assertThat(solver.getSolution(csp)).isEmpty();
    }

    @Test
    void nogoodsAreRecordedDuringSearch() {
        // y=1 passes isConsistent (z is unassigned) but MAC then wipes out z's domain
        // (y=z has no support in {2,3}) → inference failure → a nogood is recorded covering
        // the current assignment.
        ConstraintSatisfactionProblem csp = failThenSucceedCsp(VF.create("x"), VF.create("y"), VF.create("z"));

        NogoodStore store = new NogoodStore();
        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .nogoodStore(store)
                .build();

        solver.getSolutions(csp).toList();
        assertThat(store.size()).isGreaterThan(0);
    }

    @Test
    void nogoodsLearnedStatisticIncrementsOnFailedBranch() {
        // y ∈ {1,2} carries two constraints, so dom/wdeg selects it first. With ascending value
        // order, y=1 is tried first — it passes isConsistent but MAC wipes out z's domain (y=z has
        // no support in {2,3}) → nogood recorded, backtrack to y=2 → solution (1,2,2). The failed
        // y=1 branch and the successful y=2 branch share the same root Statistics.
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        Variable<Integer> z = VF.create("z");
        ConstraintSatisfactionProblem csp = failThenSucceedCsp(x, y, z);

        NogoodStore store = new NogoodStore();
        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .nogoodStore(store)
                .build();

        List<Assignment> solutions = solver.getSolutions(csp).toList();
        assertThat(solutions).hasSize(1);
        assertThat(solutions.get(0).getValue(y).orElseThrow()).isEqualTo(2);
        assertThat(solutions.get(0).getStatistics().getNogoodsLearned()).isGreaterThan(0);
    }

    @Test
    void getSolutionUsesInferenceProvidedReasonNotRawAssignment() {
        // Same setup as alwaysWipesOutCsp, via getSolution() (the Luby-restart path; both values of
        // y fail, so the problem is proven unsatisfiable), and with a custom Inference (decorating
        // FULL_PROPAGATION_INFERENCE) whose applyWithReason always reports the sentinel {x=99}
        // instead of whatever the real failure would derive. If inferOrExplain recorded
        // next.getValues() directly rather than trusting inference's own reason, the store would
        // hold a nogood over {y=1}, not {x=99}.
        Variable<Integer> x = VF.create("x");
        Variable<Integer> y = VF.create("y");
        ConstraintSatisfactionProblem csp = alwaysWipesOutCsp(x, y, VF.create("z"));

        Inference sentinelInference = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem c, Variable<?> variable, Assignment assignment) {
                return Solver.Factory.FULL_PROPAGATION_INFERENCE.apply(c, variable, assignment);
            }

            @Override
            public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem c, Variable<?> variable, Assignment assignment) {
                ConsistencyResult result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(c, variable, assignment);
                return result.isInfeasible()
                        ? ConsistencyResult.infeasible(GroundNogoodConstraint.of(java.util.Map.of(x, 99)))
                        : result;
            }
        };

        NogoodStore store = new NogoodStore();
        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(sentinelInference)
                .nogoodStore(store)
                .build();

        assertThat(solver.getSolution(csp)).isEmpty();
        var constraints = store.apply(csp).getConstraints();
        assertThat(constraints).contains(GroundNogoodConstraint.of(java.util.Map.of(x, 99)));
        assertThat(constraints).doesNotContain(GroundNogoodConstraint.of(java.util.Map.of(y, 1)));
    }

    @Test
    void nogoodExplanationQualityDependsOnWhetherImpossibleVariableIsAlreadySingleton() {
        // Two deliberately conflicting cardinality constraints over {a,b,c} (each in {1,2,3,4}):
        // "exactly 1 of {a,b,c} equals 1" and "exactly 1 of {b,c} equals 2". Deciding a=2 (excluded
        // from the first target) leaves b,c genuinely open; deciding b=3 (excluded from both
        // targets) forces c=1 via the first constraint (the only remaining candidate for target 1)
        // -- but c=1 excludes it from target 2 too, so the second constraint's own propagation (in
        // the SAME fixpoint pass) then finds no candidate left for target 2 and fails. Crucially,
        // c is NEVER explicitly decided by search here -- it's forced purely by propagation.
        //
        // Both w=10 and w=20 hit this same conflict shape (for b=3 and b=4), giving 4 opportunities
        // to learn a nogood, but only the first two calls to reach it produce the general, reusable
        // reason {b:3, c:1} / {b:4, c:1}. Without last-conflict reasoning, whichever subtree ran
        // second used to inherit those two already-learned nogoods only as domain pruning (value 1
        // removed from c) -- their propagation prunes value 1 from c's domain before CountConstraint
        // ever runs, so c becomes "impossible" (can't be 1) but is left with {2,3,4}, not singleton.
        // CountConstraint#explainInfeasible can only cite an impossible variable when it's singleton
        // (Propagatable#allSingletonReason): the nogood format is equality-only ("variable = value"),
        // with no way to express "variable != value" as a literal, so a non-singleton impossible
        // variable simply can't be cited soundly. That branch's explanation used to fall back to the
        // full assignment ({w:10, a:2, b:3} etc.) -- still sound, just not general enough to be
        // reused -- so the second subtree independently recorded its own (looser) pair, 4 distinct
        // nogoods in total.
        //
        // With last-conflict reasoning (DomWdegVariableSelector#recordConflict) now steering
        // DomWdegLubySearch, the second subtree (w=20) re-selects b immediately, the same variable
        // the first subtree (w=10) last failed on -- so it retries the exact same b=3/b=4 assignments
        // in the same order as the first subtree did. The two general nogoods learned under w=10
        // ({b:3,c:1}/{b:4,c:1}) then reject those same assignments directly via NogoodFixpointConsistency
        // before CountConstraint's own (previously degraded) explanation path is ever reached a
        // second time -- confirmed by inspecting NogoodStore's contents directly (both nogoods
        // present, both the general {b,c} form, none falling back to a full-assignment reason). Net
        // result: only the 2 general nogoods get learned at all now, not 4 -- last-conflict's more
        // consistent search-path shape across subtrees happens to improve nogood reuse here, not
        // just search-order efficiency.
        Variable<Integer> w  = VF.create("nw");
        Variable<Integer> a  = VF.create("na");
        Variable<Integer> b  = VF.create("nb");
        Variable<Integer> c  = VF.create("nc");
        Variable<Integer> d1 = VF.create("nd1");
        Variable<Integer> d2 = VF.create("nd2");
        Variable<Integer> d3 = VF.create("nd3");
        // w needs a smaller domainSize/weightedDegree ratio than a (2/1=2) so dom/wdeg picks it
        // first, creating two separate subtrees; three dummy notEquals constraints against
        // singleton decoys give w weighted degree 3, ratio 2/3.
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(w, NumericDiscreteDomain.of(10, 20))
                .variableDomain(a, IntRangeDomain.of(1, 2))
                .variableDomain(b, IntRangeDomain.of(1, 4))
                .variableDomain(c, IntRangeDomain.of(1, 4))
                .variableDomain(d1, IntRangeDomain.of(99, 99))
                .variableDomain(d2, IntRangeDomain.of(99, 99))
                .variableDomain(d3, IntRangeDomain.of(99, 99))
                .notEqualsConstraint(w, d1)
                .notEqualsConstraint(w, d2)
                .notEqualsConstraint(w, d3)
                .countConstraint(Set.of(a, b, c), 1, io.github.rcrida.jcsp.constraints.Operator.EQ, 1)
                .countConstraint(Set.of(b, c), 2, io.github.rcrida.jcsp.constraints.Operator.EQ, 1)
                .build();

        NogoodStore store = new NogoodStore();
        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .nogoodStore(store)
                // The subtrees above follow the variable-order tie-break; ranking ties by degree
                // takes a different path, which this test does not describe.
                .selectorFactory(io.github.rcrida.jcsp.solver.backtrackingsearch.selector.AdaptiveVariableSelector
                        .Factory.cutsetFirst(io.github.rcrida.jcsp.solver.backtrackingsearch.selector.TieBreak.Factory.RANDOM))
                .build();

        List<Assignment> solutions = solver.getSolutions(csp).toList();
        assertThat(solutions).hasSize(12); // 2 (w) x 6 (valid a,b,c combos)
        assertThat(store.size()).isEqualTo(2);
    }

    // ── Builder validation ────────────────────────────────────────────────────

    @Test
    void builderRejectsNonPositiveLubyUnit() {
        assertThatThrownBy(() -> DomWdegLubySearch.builder()
                .lubyUnit(0)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lubyUnit");
    }

    @Test
    void builderRejectsNonPositiveMaxRestarts() {
        assertThatThrownBy(() -> DomWdegLubySearch.builder()
                .maxRestarts(0)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxRestarts");
    }

    // ── Limits ────────────────────────────────────────────────────────────────

    private ConstraintSatisfactionProblem fourQueensCsp() {
        int n = 4;
        var builder = ConstraintSatisfactionProblem.builder();
        @SuppressWarnings("unchecked")
        Variable<Integer>[] queens = new Variable[n];
        for (int i = 0; i < n; i++) queens[i] = builder.createVariable("q" + i, IntRangeDomain.of(1, n));
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                final int diff = j - i;
                builder.notEqualsConstraint(queens[i], queens[j]);
                builder.biPredicateConstraint(queens[i], queens[j],
                        (a, b) -> Math.abs((int) a - (int) b) != diff);
            }
        }
        return builder.build();
    }

    @Test
    void nodeLimitStopsGetSolution() {
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .limits(SolverLimits.ofNodes(1))
                .build();

        assertThatThrownBy(() -> limited.getSolution(fourQueensCsp()))
                .isInstanceOf(LimitExceededException.class)
                .extracting(e -> ((LimitExceededException) e).getStatistics())
                .isNotNull();
    }

    @Test
    void timeLimitStopsGetSolution() {
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .limits(SolverLimits.ofTime(Duration.ofNanos(1)))
                .build();

        assertThatThrownBy(() -> limited.getSolution(fourQueensCsp()))
                .isInstanceOf(LimitExceededException.class)
                .extracting(e -> ((LimitExceededException) e).getStatistics())
                .isNotNull();
    }

    @Test
    void nodeLimitStopsGetSolutions() {
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .limits(SolverLimits.ofNodes(1))
                .build();

        assertThat(limited.getSolutions(fourQueensCsp()).findFirst()).isEmpty();
    }

    @Test
    void cancellationStopsGetSolutions() {
        // Constructed directly (bypassing Solver.Factory/PropagationFixpointSolver) so a
        // pre-cancelled token reaches searchStream's own direct check on the very first candidate,
        // rather than being intercepted earlier during preprocessing (see BoundSolverCancellationTest
        // for that distinction at the full-chain level).
        var cancellation = new Cancellation();
        cancellation.cancel();
        DomWdegLubySearch cancelled = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .cancellation(cancellation)
                .build();

        assertThat(cancelled.getSolutions(fourQueensCsp()).findFirst()).isEmpty();
    }

    @Test
    void timeLimitStopsGetSolutions() {
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .limits(SolverLimits.ofTime(Duration.ofNanos(1)))
                .build();

        assertThat(limited.getSolutions(fourQueensCsp()).findFirst()).isEmpty();
    }

    @Test
    void limitExceededStatisticsIncludeBacktracksAndNogoodsLearned() {
        // Same CSP as nogoodsLearnedStatisticIncrementsOnFailedBranch: y=1 fails (a
        // nogood is recorded and the branch backtracks), y=2 succeeds. A node limit of 2 lets that
        // failed y=1 branch fully resolve -- recording the backtrack and the nogood -- before the
        // limit fires on the very next node (the y=2 attempt). Before the fix, searchOne's
        // limit-exceeded path reported a fresh, zeroed Statistics here (backtracks=0,
        // nogoodsLearned=0) despite this real activity already having happened; it should now
        // reuse the real accumulated Statistics instead.
        ConstraintSatisfactionProblem csp = failThenSucceedCsp(VF.create("x"), VF.create("y"), VF.create("z"));

        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .domainValuesOrderer(io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .limits(SolverLimits.ofNodes(2))
                .build();

        assertThatThrownBy(() -> limited.getSolution(csp))
                .isInstanceOf(LimitExceededException.class)
                .extracting(e -> ((LimitExceededException) e).getStatistics())
                .satisfies(rawStats -> {
                    Statistics stats = (Statistics) rawStats;
                    assertThat(stats.getNodesExplored()).isEqualTo(2);
                    assertThat(stats.getBacktracks()).isGreaterThan(0);
                    assertThat(stats.getNogoodsLearned()).isGreaterThan(0);
                });
    }

    @Test
    void nodeLimitAccumulatesAcrossLubyRestarts() {
        // lubyUnit=1 forces many restarts (budget sequence 1,1,2,...).
        // With nodeLimit=2, the cumulative count across restarts hits the limit
        // after at most 2 node assignments total, so 4-queens (needs many more) throws.
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .limits(SolverLimits.ofNodes(2))
                .build();

        assertThatThrownBy(() -> limited.getSolution(fourQueensCsp()))
                .isInstanceOf(LimitExceededException.class)
                .extracting(e -> ((LimitExceededException) e).getStatistics())
                .isNotNull();
    }

    @Test
    void restartsStatisticRecordedIncrementally_notOnlyOnSuccess() {
        // statistics.addRestarts used to be called only once, on the success path, batching up
        // (k - 1) restarts -- so a solve that ended any other way (limit hit, cancellation, or
        // genuine restart exhaustion) always reported zero restarts even after several had
        // actually completed. lubyUnit=1 forces tiny per-restart budgets (1, 1, 2, ...); nodeLimit=3
        // reliably cuts the search off after the first two restarts have already exhausted their
        // budgets (verified empirically: 4-queens under this exact config restarts twice within its
        // first 3 nodes), so the exception's carried Statistics must already show restarts=2, not 0.
        DomWdegLubySearch limited = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .limits(SolverLimits.ofNodes(3))
                .build();

        assertThatThrownBy(() -> limited.getSolution(fourQueensCsp()))
                .isInstanceOf(LimitExceededException.class)
                .extracting(e -> ((LimitExceededException) e).getStatistics())
                .satisfies(rawStats -> {
                    Statistics stats = (Statistics) rawStats;
                    assertThat(stats.getRestarts()).isEqualTo(2);
                });
    }

    // ── Restart randomization ───────────────────────────────────────────────

    @Test
    void seededRestartRandomizationIsReproducibleAcrossRuns() {
        // lubyUnit=1 forces many restarts over fourQueensCsp (see nodeLimitAccumulatesAcrossLubyRestarts's
        // own comment), so tie-break draws actually get exercised across a genuinely multi-restart search.
        // Same seed, two entirely separate solver instances -> identical node count.
        DomWdegLubySearch solverA = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .restartRandomization(RestartRandomization.seeded(42L))
                .build();
        DomWdegLubySearch solverB = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .restartRandomization(RestartRandomization.seeded(42L))
                .build();

        Optional<Assignment> solutionA = solverA.getSolution(fourQueensCsp());
        Optional<Assignment> solutionB = solverB.getSolution(fourQueensCsp());

        assertThat(solutionA).isPresent();
        assertThat(solutionB).isPresent();
        assertThat(solutionA.get().getStatistics().getNodesExplored())
                .isEqualTo(solutionB.get().getStatistics().getNodesExplored());
    }

    @Test
    void restartRandomizationDefaultsToNoneAndReseedsSelectorEachRestartAttempt() {
        // A RestartRandomization that counts invocations, still returning null (RestartRandomization.NONE's
        // own behaviour) -- confirms getSolution() calls it once per restart attempted, independent of
        // whether DomWdegLubySearchBuilder's own default (NONE, unlike SolverConfig's) is left in place.
        AtomicInteger calls = new AtomicInteger();
        RestartRandomization counting = restartIndex -> {
            calls.incrementAndGet();
            return null;
        };

        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .restartRandomization(counting)
                .build();

        assertThat(solver.getSolution(fourQueensCsp())).isPresent();
        assertThat(calls.get()).isGreaterThan(0);
    }

    // ── SolverListener ───────────────────────────────────────────────────────

    @Test
    void listenerReceivesNodeExploredBacktrackNogoodLearnedAndSolutionFoundEvents() {
        // Same CSP as nogoodsLearnedStatisticIncrementsOnFailedBranch: y=1 fails (a
        // backtrack plus a recorded nogood), y=2 succeeds -- gives at least one of every event to
        // assert on, and lets onNodeExplored/onBacktrack/onNogoodLearned counts be cross-checked
        // exactly against the same Statistics counters DomWdegLubySearch already maintains.
        ConstraintSatisfactionProblem csp = failThenSucceedCsp(VF.create("lx"), VF.create("ly"), VF.create("lz"));

        AtomicInteger nodesExplored = new AtomicInteger();
        AtomicInteger backtracks = new AtomicInteger();
        AtomicInteger nogoodsLearned = new AtomicInteger();
        List<Assignment> solutionsFound = new CopyOnWriteArrayList<>();
        SolverListener recorder = new SolverListener() {
            @Override
            public void onNodeExplored(Variable<?> variable, Object value, Assignment assignment) {
                nodesExplored.incrementAndGet();
            }

            @Override
            public void onBacktrack(Variable<?> variable, Assignment assignment) {
                backtracks.incrementAndGet();
            }

            @Override
            public void onNogoodLearned(NogoodConstraint nogood) {
                nogoodsLearned.incrementAndGet();
            }

            @Override
            public void onSolutionFound(Assignment solution) {
                solutionsFound.add(solution);
            }
        };

        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .listener(recorder)
                .build();

        List<Assignment> solutions = solver.getSolutions(csp).toList();

        assertThat(solutions).hasSize(1);
        assertThat(nodesExplored.get()).isEqualTo(solutions.get(0).getStatistics().getNodesExplored());
        assertThat(backtracks.get()).isEqualTo(solutions.get(0).getStatistics().getBacktracks());
        assertThat(nogoodsLearned.get()).isEqualTo(solutions.get(0).getStatistics().getNogoodsLearned());
        assertThat(nogoodsLearned.get()).isGreaterThan(0);
        assertThat(solutionsFound).containsExactly(solutions.get(0));
    }

    @Test
    void listenerReceivesOnRestartWhenBudgetExceeded() {
        // Same lubyUnit=1/fourQueensCsp shape as nodeLimitAccumulatesAcrossLubyRestarts, whose own
        // comment establishes that this configuration reliably forces multiple Luby restarts.
        List<Integer> restarts = new CopyOnWriteArrayList<>();
        SolverListener recorder = new SolverListener() {
            @Override
            public void onRestart(int restartNumber) {
                restarts.add(restartNumber);
            }
        };

        DomWdegLubySearch tightSolver = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .listener(recorder)
                .build();

        assertThat(tightSolver.getSolution(fourQueensCsp())).isPresent();
        assertThat(restarts).isNotEmpty();
    }

    @Test
    void domainValuesOrdererIsToldOfEachRestart() {
        List<Integer> told = new CopyOnWriteArrayList<>();
        List<Integer> restarts = new CopyOnWriteArrayList<>();
        DomainValuesOrderer orderer = new DomainValuesOrderer() {
            @Override
            public java.util.stream.Stream<?> order(ConstraintSatisfactionProblem csp,
                                                    Variable<?> variable, Assignment assignment) {
                return LeastConstrainingValueOrderer.INSTANCE.order(csp, variable, assignment);
            }

            @Override
            public void onRestart(int restart) {
                told.add(restart);
            }
        };
        SolverListener recorder = new SolverListener() {
            @Override
            public void onRestart(int restartNumber) {
                restarts.add(restartNumber);
            }
        };

        DomWdegLubySearch tightSolver = DomWdegLubySearch.builder()
                .lubyUnit(1)
                .maxRestarts(512)
                .domainValuesOrderer(orderer)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .listener(recorder)
                .build();

        assertThat(tightSolver.getSolution(fourQueensCsp())).isPresent();
        // The listener hears of each run that was abandoned; the orderer is also told of the last
        // one, which found the solution.
        assertThat(restarts).isNotEmpty();
        assertThat(told).containsExactlyElementsOf(
                java.util.stream.IntStream.rangeClosed(1, restarts.size() + 1).boxed().toList());
    }

    @Test
    void searchStream_cancellationDuringInference_convertsToEmptyStream_notThrown() {
        // Simulates a SolverCancelledException surfacing from deep inside FixpointPropagation's
        // "between propagators" check (reached via inference.applyWithReason) while getSolutions()
        // (the stream path) is running -- unlike getSolution()'s Luby-restart path, searchStream
        // must catch this and convert it to Stream.empty(), never letting it propagate.
        Variable<Integer> x = VF.create("cancelinferx");
        var csp = ConstraintSatisfactionProblem.builder().variableDomain(x, IntRangeDomain.of(1, 2)).build();

        Statistics statistics = new Statistics();
        Inference alwaysCancels = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem c, Variable<?> variable, Assignment assignment) {
                throw new SolverCancelledException(statistics);
            }

            @Override
            public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem c, Variable<?> variable, Assignment assignment) {
                throw new SolverCancelledException(statistics);
            }
        };

        DomWdegLubySearch solver = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(alwaysCancels)
                .build();

        assertThat(solver.getSolutions(csp).toList()).isEmpty();
    }

    // ── injected variable ordering ──────────────────────────────────────────

    /**
     * A selector that ignores every hook and always picks the last-declared unassigned variable --
     * the opposite end of {@code getVariableDomains()} from where dom/wdeg's tie-break starts, and
     * about as far from dom/wdeg as an ordering gets.
     */
    private static final AdaptiveVariableSelector.Factory LAST_DECLARED = constraints -> (csp, assignment) -> {
        Variable<?> last = null;
        for (Variable<?> v : csp.getVariableDomains().keySet()) {
            if (!assignment.isAssigned(v)) last = v;
        }
        return last;
    };

    @Test
    void injectedSelectorFactory_ordersTheSearchWithoutChangingItsAnswers() {
        Variable<Integer> a = VF.create("inj_a"), b = VF.create("inj_b"), c = VF.create("inj_c");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .variableDomain(c, IntRangeDomain.of(1, 3))
                .allDiffConstraint(Set.of(a, b, c))
                .build();

        List<Assignment> byDefault = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .build().getSolutions(csp).toList();
        List<Assignment> injected = DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .selectorFactory(LAST_DECLARED)
                .build().getSolutions(csp).toList();

        // Six permutations either way: an ordering decides what is explored when, never what is
        // reachable. Compared as sets, since the order solutions arrive in is exactly what differs.
        assertThat(injected).hasSize(6).containsExactlyInAnyOrderElementsOf(byDefault);
    }

    @Test
    void injectedSelectorFactory_isConsultedByTheRestartingSearchToo() {
        Variable<Integer> a = VF.create("injr_a"), b = VF.create("injr_b");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 2))
                .variableDomain(b, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(a, b)
                .build();

        AtomicInteger built = new AtomicInteger();
        AdaptiveVariableSelector.Factory counting = constraints -> {
            built.incrementAndGet();
            return LAST_DECLARED.createSelector(constraints);
        };

        assertThat(DomWdegLubySearch.builder()
                .domainValuesOrderer(LeastConstrainingValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .selectorFactory(counting)
                .build().getSolution(csp)).isPresent();
        assertThat(built).hasValue(1);
    }
}
