package io.github.rcrida.jcsp.solver.optimization;

import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.solver.Inference;
import io.github.rcrida.jcsp.solver.LinearObjective;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.solver.SolverCancelledException;
import lombok.val;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.SmallStack;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.control.SolverLimits;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.backtrackingsearch.RestartNogoods;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer;
import io.github.rcrida.jcsp.solver.backtrackingsearch.selector.AdaptiveVariableSelector;
import io.github.rcrida.jcsp.solver.backtrackingsearch.selector.MinimumRemainingValuesSelector;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.PhaseMemory;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.DomainValuesOrderer;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class BranchAndBoundSolverTest {
    static final Variable.Factory F = new Variable.Factory();

    static final Variable<Integer> X = F.create("x");
    static final Variable<Integer> Y = F.create("y");
    static final Variable<Integer> Z = F.create("z");

    // Minimise x+y+z subject to allDiff; domain {1..5}.
    // Only one optimal solution: {x=1, y=2, z=3} (or permutations) with sum=6.
    static final ConstraintSatisfactionProblem CSP = ConstraintSatisfactionProblem.builder()
            .variableDomain(X, IntRangeDomain.of(1, 5))
            .variableDomain(Y, IntRangeDomain.of(1, 5))
            .variableDomain(Z, IntRangeDomain.of(1, 5))
            .allDiffConstraint(java.util.Set.of(X, Y, Z))
            .build();

    static int sum(Assignment a) {
        return a.getValue(X).orElse(0) + a.getValue(Y).orElse(0) + a.getValue(Z).orElse(0);
    }

    static BranchAndBoundSolver solver(ToDoubleFunction<Assignment> objective) {
        return solver(objective, SolverLimits.unlimited());
    }

    static BranchAndBoundSolver solver(ToDoubleFunction<Assignment> objective, SolverLimits limits) {
        return BranchAndBoundSolver.builder()
                .objective(objective)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .limits(limits)
                .build();
    }

    @Test
    void optimize_findsMinimumSum() {
        val result = solver(a -> sum(a)).getSolution(CSP);
        assertThat(result).isPresent();
        assertThat(sum(result.get())).isEqualTo(6);
    }

    @Test
    void getSolutions_returnsImprovingStream() {
        val improving = solver(a -> sum(a)).getSolutions(CSP).toList();
        assertThat(improving).isNotEmpty();
        for (int i = 1; i < improving.size(); i++) {
            assertThat(sum(improving.get(i))).isLessThan(sum(improving.get(i - 1)));
        }
        assertThat(sum(improving.getLast())).isEqualTo(6);
    }

    @Test
    void searchDepthIsNotBoundedByTheThreadStack() throws InterruptedException {
        // Unconstrained, so every variable is a decision of its own: one search level each. Recursing
        // about fifteen frames a level overflowed a default 2MB stack some 4,500 levels down (PSP1).
        int depth = 2_000;
        ConstraintSatisfactionProblem.ConstraintSatisfactionProblemBuilder builder = ConstraintSatisfactionProblem.builder();
        Variable<Integer> last = null;
        for (int i = 0; i < depth; i++) {
            last = builder.createVariable("v" + i, NumericDiscreteDomain.of(0, 1));
        }
        ConstraintSatisfactionProblem csp = builder.build();
        Variable<Integer> objectiveVariable = last;
        // Reads one variable, so a node costs O(1); all zeros, the first dive, is optimal.
        assertThat(SmallStack.call(() -> solver(a -> a.getValue(objectiveVariable).orElse(0)).getSolution(csp)))
                .hasValueSatisfying(solution -> assertThat(solution.size()).isEqualTo(depth));
    }

    // ── Fail-driven restarts ─────────────────────────────────────────────────

    private static BranchAndBoundSolver restarting(long base, double growth, Statistics statistics,
                                                   SolverListener listener, Cancellation cancellation) {
        return BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .restartFailBase(base)
                .restartGrowth(growth)
                .statistics(statistics)
                .listener(listener)
                .cancellation(cancellation)
                .build();
    }

    @Test
    void restartingStillDrainsToTheOptimum() {
        Statistics statistics = new Statistics();
        var restarts = new CopyOnWriteArrayList<Integer>();
        SolverListener listener = new SolverListener() {
            @Override
            public void onRestart(int restartNumber) {
                restarts.add(restartNumber);
            }
        };

        List<Assignment> improving = restarting(1, 2.0, statistics, listener, Cancellation.NEVER)
                .getSolutions(CSP).toList();

        assertThat(sum(improving.getLast())).isEqualTo(6);
        for (int i = 1; i < improving.size(); i++) {
            assertThat(sum(improving.get(i))).isLessThan(sum(improving.get(i - 1)));
        }
        assertThat(restarts).isNotEmpty().startsWith(1);
        assertThat(statistics.getRestarts()).isEqualTo(restarts.size());
    }

    @Test
    void anAbandonedRunRecordsWhatItRefutedAndTheSearchStillDrainsToTheOptimum() {
        Statistics statistics = new Statistics();
        NogoodStore store = new NogoodStore();
        var learned = new CopyOnWriteArrayList<Object>();
        SolverListener listener = new SolverListener() {
            @Override
            public void onNogoodLearned(io.github.rcrida.jcsp.constraints.nary.NogoodConstraint nogood) {
                learned.add(nogood);
            }
        };

        List<Assignment> improving = BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .restartFailBase(1)
                .restartGrowth(2.0)
                .restartNogoods(RestartNogoods.always(8))
                .nogoodStore(store)
                .statistics(statistics)
                .listener(listener)
                .build()
                .getSolutions(CSP).toList();

        assertThat(sum(improving.getLast())).isEqualTo(6);
        assertThat(statistics.getRestarts()).isPositive();
        assertThat(learned).isNotEmpty().hasSize((int) statistics.getNogoodsLearned());
        assertThat(store.size()).isPositive();
    }

    @Test
    void restartsRecordNothingWhenRestartNogoodsAreOff() {
        Statistics statistics = new Statistics();
        NogoodStore store = new NogoodStore();

        BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .restartFailBase(1)
                .restartGrowth(2.0)
                .nogoodStore(store)
                .statistics(statistics)
                .build()
                .getSolutions(CSP).toList();

        assertThat(statistics.getRestarts()).isPositive();
        assertThat(statistics.getNogoodsLearned()).isZero();
        assertThat(store.size()).isZero();
    }

    @Test
    void domainValuesOrdererIsToldOfEachRestart() {
        var told = new CopyOnWriteArrayList<Integer>();
        var restarts = new CopyOnWriteArrayList<Integer>();
        DomainValuesOrderer orderer = new DomainValuesOrderer() {
            @Override
            public java.util.stream.Stream<?> order(ConstraintSatisfactionProblem csp,
                                                    Variable<?> variable, Assignment assignment) {
                return DefaultValueOrderer.INSTANCE.order(csp, variable, assignment);
            }

            @Override
            public void onRestart(int restart) {
                told.add(restart);
            }
        };
        SolverListener listener = new SolverListener() {
            @Override
            public void onRestart(int restartNumber) {
                restarts.add(restartNumber);
            }
        };

        BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(orderer)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .restartFailBase(1)
                .restartGrowth(2.0)
                .listener(listener)
                .build()
                .getSolutions(CSP).toList();

        // The listener hears of each run that was abandoned; the orderer is also told of the last,
        // un-aborted one that ends the search.
        assertThat(restarts).isNotEmpty();
        assertThat(told).containsExactlyElementsOf(
                java.util.stream.IntStream.rangeClosed(1, restarts.size() + 1).boxed().toList());
    }

    @Test
    void aGenerousCutoffNeverRestarts() {
        Statistics statistics = new Statistics();

        List<Assignment> improving = restarting(1_000_000, 2.0, statistics, SolverListener.NONE, Cancellation.NEVER)
                .getSolutions(CSP).toList();

        assertThat(sum(improving.getLast())).isEqualTo(6);
        assertThat(statistics.getRestarts()).isZero();
    }

    @Test
    void cancellationAtTheCutoffEndsTheStreamInsteadOfStartingAnotherRun() {
        var cancellation = new Cancellation();
        Statistics statistics = new Statistics();
        SolverListener listener = new SolverListener() {
            @Override
            public void onBacktrack(Variable<?> variable, Assignment assignment) {
                cancellation.cancel();
            }
        };

        restarting(1, 2.0, statistics, listener, cancellation).getSolutions(CSP).toList();

        assertThat(statistics.getRestarts()).isZero();
    }

    @Test
    void failBudgetGrowsGeometricallyAndSaturates() {
        assertThat(BranchAndBoundSolver.failBudget(50, 1.3, 1)).isEqualTo(50);
        assertThat(BranchAndBoundSolver.failBudget(10, 2.0, 4)).isEqualTo(80);
        assertThat(BranchAndBoundSolver.failBudget(50, 1.3, 1_000_000)).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void aCutoffThatCannotGrowIsRejectedBecauseItWouldNeverProveAnything() {
        assertThatThrownBy(() -> restarting(0, 2.0, new Statistics(), SolverListener.NONE, Cancellation.NEVER)
                .getSolutions(CSP)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> restarting(1, 1.0, new Statistics(), SolverListener.NONE, Cancellation.NEVER)
                .getSolutions(CSP)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void earlyTermination_returnsApproximateSolution() {
        val first = solver(a -> sum(a)).getSolutions(CSP).findFirst();
        assertThat(first).isPresent();
        assertThat(sum(first.get())).isLessThanOrEqualTo(12);
    }

    // ── Limits ────────────────────────────────────────────────────────────────

    @Test
    void nodeLimitStopsOptimizationStream() {
        val result = solver(a -> sum(a), SolverLimits.ofNodes(1)).getSolutions(CSP).findFirst();
        assertThat(result).isEmpty();
    }

    @Test
    void timeLimitStopsOptimizationStream() {
        val result = solver(a -> sum(a), SolverLimits.ofTime(Duration.ofNanos(1))).getSolutions(CSP).findFirst();
        assertThat(result).isEmpty();
    }

    @Test
    void forcedVariablesThatConflictEndTheSearchWithoutASolution() {
        // Both domains are already singletons, so they are assigned together at the root; the batch
        // check rejects the pair before any node is branched on.
        Variable<Integer> x = F.create("forcedx");
        Variable<Integer> y = F.create("forcedy");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 1))
                .variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y)
                .build();

        assertThat(solver(a -> 0.0).getSolutions(csp).toList()).isEmpty();
    }

    // ── Cancellation ─────────────────────────────────────────────────────────

    @Test
    void cancellationDuringInference_convertsToEmptyStream_notThrown() {
        // Simulates SolverCancelledException surfacing from deep inside FixpointPropagation's
        // "between propagators" check (reached via inference.applyWithReason) -- searchValues must
        // catch this and convert it to Stream.empty(), never letting it propagate (this class has no
        // distinct getSolution() algorithm of its own to legitimately let it through).
        Inference alwaysCancels = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem c, Variable<?> variable, Assignment assignment) {
                throw new SolverCancelledException(assignment.getStatistics());
            }

            @Override
            public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem c, Variable<?> variable, Assignment assignment) {
                throw new SolverCancelledException(assignment.getStatistics());
            }
        };
        BranchAndBoundSolver cancelling = BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(alwaysCancels)
                .build();

        assertThat(cancelling.getSolutions(CSP).toList()).isEmpty();
    }

    @Test
    void cancellationStopsOptimizationStream_withoutThrowing() {
        var cancellation = new Cancellation();
        cancellation.cancel();
        BranchAndBoundSolver cancelled = BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .cancellation(cancellation)
                .build();

        assertThat(cancelled.getSolutions(CSP).findFirst()).isEmpty();
        assertThat(cancelled.getSolution(CSP)).isEmpty();
    }

    @Test
    void statisticsRemainReadableWhenNodeLimitLeavesNoImprovingSolution() {
        Statistics statistics = new Statistics();
        BranchAndBoundSolver limited = BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .limits(SolverLimits.ofNodes(1))
                .statistics(statistics)
                .build();

        assertThat(limited.getSolutions(CSP).findFirst()).isEmpty();

        // The Statistics field is seeded into the root Assignment, so it's readable via this same
        // live reference even though the node limit meant no complete Assignment (improving or
        // otherwise) was ever returned.
        assertThat(statistics.getNodesExplored()).isGreaterThan(0);
    }

    // ── Nogood learning ──────────────────────────────────────────────────────

    // x=1 is tried first (fixed selector order, ascending values) and fails deterministically --
    // equalsConstraint(x, y) wipes y's {2, 3} domain -- before x=2 succeeds. No domain starts as a
    // singleton, because a variable already down to one value is assigned without a node of its
    // own and so would fail without any inference to learn from. Mirrors
    // DomWdegLubySearchTest#nogoodLearningDisabled_solvesWithoutRecordingNogoods, adapted to
    // BranchAndBoundSolver's own (non dom/wdeg) variable/value ordering.
    private static ConstraintSatisfactionProblem deterministicFailThenSucceedCsp(
            Variable<Integer> x, Variable<Integer> y, Variable<Integer> w1, Variable<Integer> w2) {
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(2, 3))
                .variableDomain(w1, IntRangeDomain.of(5, 6))
                .variableDomain(w2, IntRangeDomain.of(5, 6))
                .equalsConstraint(x, y)
                .notEqualsConstraint(x, w1)
                .notEqualsConstraint(x, w2)
                .build();
    }

    private static AdaptiveVariableSelector fixedOrder(
            Variable<Integer> x, Variable<Integer> y, Variable<Integer> w1, Variable<Integer> w2) {
        return (csp, assignment) -> java.util.stream.Stream.of(x, y, w1, w2)
                .filter(v -> assignment.getValue(v).isEmpty())
                .findFirst()
                .orElseThrow();
    }

    @Test
    void nogoodsLearnedStatisticIncrementsOnFailedBranch() {
        Variable<Integer> x = F.create("bbx");
        Variable<Integer> y = F.create("bby");
        Variable<Integer> w1 = F.create("bbw1");
        Variable<Integer> w2 = F.create("bbw2");
        ConstraintSatisfactionProblem csp = deterministicFailThenSucceedCsp(x, y, w1, w2);

        NogoodStore store = new NogoodStore();
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(a -> 0)
                .selectorFactory(constraints -> fixedOrder(x, y, w1, w2))
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(Solver.Factory.FULL_PROPAGATION_INFERENCE)
                .nogoodStore(store)
                .build();

        Optional<Assignment> solution = solver.getSolution(csp);

        assertThat(solution).isPresent();
        assertThat(solution.get().getValue(x).orElseThrow()).isEqualTo(2);
        assertThat(solution.get().getStatistics().getNogoodsLearned()).isGreaterThan(0);
        assertThat(solution.get().getStatistics().getBacktracks()).isGreaterThan(0);
        assertThat(store.size()).isGreaterThan(0);
    }

    @Test
    void nogoodsDoNotSurviveFromOneSolveIntoTheNext() {
        // A reason derived here comes from domains the incumbent narrowed, so it means "fails while
        // costing less than the incumbent" -- sound for the rest of one search, where the incumbent
        // only tightens, and not for the next, which starts unbounded. Carried over, such a nogood
        // can refuse the prefix of the very optimum it was recorded above, so the next solve either
        // reports a worse optimum or none at all.
        Variable<Integer> x = F.create("resolve_x");
        Variable<Integer> y = F.create("resolve_y");
        Variable<Integer> w1 = F.create("resolve_w1");
        Variable<Integer> w2 = F.create("resolve_w2");
        ConstraintSatisfactionProblem csp = deterministicFailThenSucceedCsp(x, y, w1, w2);
        var inherited = new CopyOnWriteArrayList<Integer>();
        Inference counting = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem,
                                                                  Variable<?> variable, Assignment assignment) {
                return Solver.Factory.FULL_PROPAGATION_INFERENCE.apply(problem, variable, assignment);
            }

            @Override
            public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem problem, Variable<?> variable,
                                                      Assignment assignment, Set<Variable<?>> alsoChanged) {
                inherited.add(problem.getNogoods().size());
                return Solver.Factory.FULL_PROPAGATION_INFERENCE
                        .applyWithReason(problem, variable, assignment, alsoChanged);
            }
        };
        NogoodStore store = new NogoodStore();
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(a -> 0.0)
                .selectorFactory(constraints -> fixedOrder(x, y, w1, w2))
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(counting)
                .nogoodStore(store)
                .build();

        solver.getSolutions(csp).toList();
        assertThat(store.size()).as("the first solve learns something to inherit").isGreaterThan(0);
        int callsInFirstSolve = inherited.size();

        solver.getSolutions(csp).toList();

        assertThat(inherited).hasSizeGreaterThan(callsInFirstSolve);
        assertThat(inherited.get(callsInFirstSolve))
                .as("the second solve's first propagation sees no inherited nogood")
                .isZero();
    }

    @Test
    void nogoodSetIsReMergedForEveryCandidateValueOfANode() {
        // A nogood learned while backtracking one sibling value has to be in the constraint set the
        // next sibling propagates against -- that being the branch most likely to re-derive the same
        // failure. The merged set is a snapshot, so taking it once per node left every nogood learned
        // at a node invisible to the rest of that node's own candidates.
        Variable<Integer> x = F.create("remerge_x");
        var csp = ConstraintSatisfactionProblem.builder().variableDomain(x, IntRangeDomain.of(1, 3)).build();
        var seen = new CopyOnWriteArrayList<Integer>();
        Inference recording = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem,
                                                                  Variable<?> variable, Assignment assignment) {
                return Optional.of(problem);
            }

            @Override
            public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem problem, Variable<?> variable,
                                                      Assignment assignment, Set<Variable<?>> alsoChanged) {
                seen.add(problem.getNogoods().size());
                // Only the first candidate fails, and it fails with a reason, so exactly one nogood
                // is recorded before the remaining candidates are propagated.
                return seen.size() == 1
                        ? ConsistencyResult.infeasible(
                                io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint.of(assignment))
                        : ConsistencyResult.feasible(problem);
            }
        };
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(a -> 0.0)
                .selectorFactory(constraints -> (c, assignment) -> x)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(recording)
                .nogoodStore(new NogoodStore())
                .build();

        solver.getSolutions(csp).toList();

        assertThat(seen).hasSizeGreaterThan(1);
        assertThat(seen.getFirst()).as("nothing learned yet when the first candidate is propagated").isZero();
        assertThat(seen.subList(1, seen.size()))
                .as("every later candidate propagates against the nogood the first one produced")
                .allMatch(count -> count == 1);
    }

    @Test
    void nogoodLearningDisabled_solvesWithoutRecordingNogoods() {
        Variable<Integer> x = F.create("bbnlx");
        Variable<Integer> y = F.create("bbnly");
        Variable<Integer> w1 = F.create("bbnlw1");
        Variable<Integer> w2 = F.create("bbnlw2");
        ConstraintSatisfactionProblem csp = deterministicFailThenSucceedCsp(x, y, w1, w2);

        NogoodStore store = new NogoodStore();
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(a -> 0)
                .selectorFactory(constraints -> fixedOrder(x, y, w1, w2))
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(Inference.withoutReasonTracking(Solver.Factory.FULL_PROPAGATION_INFERENCE))
                .nogoodStore(store)
                .build();

        Optional<Assignment> solution = solver.getSolution(csp);

        assertThat(solution).isPresent();
        assertThat(solution.get().getValue(x).orElseThrow()).isEqualTo(2);
        assertThat(solution.get().getStatistics().getNogoodsLearned()).isZero();
        assertThat(solution.get().getStatistics().getBacktracks()).isGreaterThan(0);
        assertThat(store.apply(csp)).isEqualTo(csp);
    }

    // ── SolverListener ───────────────────────────────────────────────────────

    @Test
    void listenerReceivesOnIncumbentImprovedForEachImprovingSolution() {
        var costs = new CopyOnWriteArrayList<Double>();
        SolverListener recorder = new SolverListener() {
            @Override
            public void onIncumbentImproved(Assignment solution, double cost) {
                costs.add(cost);
            }
        };

        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .listener(recorder)
                .build();

        val improving = solver.getSolutions(CSP).toList();

        assertThat(costs).hasSameSizeAs(improving);
        for (int i = 0; i < improving.size(); i++) {
            assertThat(costs.get(i)).isEqualTo((double) sum(improving.get(i)));
        }
        for (int i = 1; i < costs.size(); i++) {
            assertThat(costs.get(i)).isLessThan(costs.get(i - 1));
        }
    }

    // ── LP relaxation pruning (ADR-0009) ────────────────────────────────────

    // x,y,z in [0,3] (max sum 9), sum(x,y,z) >= 8, minimize x+y+z -> true optimum 8.
    // Branching x=0 or x=1 first (fixed order) leaves y+z<=6, which can't reach the remaining
    // 8 or 7 needed -- the LP relaxation is infeasible there even though the plain
    // objective.applyAsDouble(partial) check (x alone contributes 0 or 1) wouldn't prune it,
    // exercising isPruned's LP-infeasible branch. x=2/x=3 branches are LP-feasible with a bound
    // of exactly 8, so once the first cost-8 solution sets the incumbent, later same-bound
    // branches get pruned by the dominance check (bound >= incumbent) too.
    private static final Variable<Integer> LP_X = F.create("lp_x");
    private static final Variable<Integer> LP_Y = F.create("lp_y");
    private static final Variable<Integer> LP_Z = F.create("lp_z");

    private static final ConstraintSatisfactionProblem LP_CSP = ConstraintSatisfactionProblem.builder()
            .variableDomain(LP_X, IntRangeDomain.of(0, 3))
            .variableDomain(LP_Y, IntRangeDomain.of(0, 3))
            .variableDomain(LP_Z, IntRangeDomain.of(0, 3))
            .sumConstraint(Set.of(LP_X, LP_Y, LP_Z), Operator.GEQ, 8)
            .build();

    private static AdaptiveVariableSelector fixedOrder(
            Variable<Integer> x, Variable<Integer> y, Variable<Integer> z) {
        return (csp, assignment) -> java.util.stream.Stream.of(x, y, z)
                .filter(v -> assignment.getValue(v).isEmpty())
                .findFirst()
                .orElseThrow();
    }

    /**
     * Narrows just-assigned {@code variable} to an {@link io.github.rcrida.jcsp.domains.ObjectSingletonDomain}
     * -- the same construct {@code MAC} uses for search-time domain narrowing -- and nothing else, so
     * {@code csp.getDomain(v)} (what {@code LpModelBuilder} reads its box bounds from) reflects search
     * decisions without conflating in any constraint-propagator pruning of its own.
     */
    @SuppressWarnings("unchecked")
    private static Inference narrowAssignedToSingleton() {
        return (csp, variable, assignment) -> Optional.of(csp.toBuilder()
                .variableDomain((Variable<Object>) variable,
                        new io.github.rcrida.jcsp.domains.ObjectSingletonDomain(assignment.getValueOrNull(variable)))
                .build());
    }

    private static BranchAndBoundSolver lpSolver(ToDoubleFunction<Assignment> objective) {
        return BranchAndBoundSolver.builder()
                .objective(objective)
                .selectorFactory(constraints -> fixedOrder(LP_X, LP_Y, LP_Z))
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(narrowAssignedToSingleton())
                .statistics(new Statistics())
                .build();
    }

    @Test
    void linearObjective_lpThatNeverCuts_gatesOffAndStillFindsTheOptimum() {
        // Drives LpGate past its patience inside a real solve, which is the only way to reach
        // searchCut's gated branch. Ten booleans with a LinearObjective, and the single real
        // constraint a PredicateConstraint -- not linear, so LpModelBuilder gives the model no rows
        // at all and the relaxation is just "minimise the sum over [0,1] boxes", i.e. 0 at every
        // node. 0 never reaches the incumbent, so the LP cuts nothing however long it runs, the miss
        // streak reaches LpGate.PATIENCE, and the rest of the search proceeds on the selector alone.
        // Unpropagated predicates also mean the search is near-exhaustive, so it comfortably exceeds
        // the patience run-up. The optimum must still come out at exactly seven ones.
        List<Variable<Integer>> bits = new java.util.ArrayList<>();
        var builder = ConstraintSatisfactionProblem.builder();
        for (int i = 0; i < 10; i++) {
            Variable<Integer> bit = F.create("gateBit" + i);
            bits.add(bit);
            builder.variableDomain(bit, IntRangeDomain.of(0, 1));
        }
        builder.predicateConstraint(Set.copyOf(bits),
                a -> a.entryStream().mapToInt(e -> (Integer) e.getValue()).sum() == 7);
        var csp = builder.build();

        var objectiveBuilder = LinearObjective.builder();
        bits.forEach(bit -> objectiveBuilder.coefficient(bit, 1.0));
        LinearObjective objective = objectiveBuilder.build();

        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(objective)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(narrowAssignedToSingleton())
                .statistics(new Statistics())
                .build();
        var improving = solver.getSolutions(csp).toList();

        assertThat(improving).isNotEmpty();
        Assignment best = improving.get(improving.size() - 1);
        assertThat(objective.applyAsDouble(best)).isCloseTo(7.0, org.assertj.core.api.Assertions.within(1e-9));
    }

    @Test
    void linearObjective_prunesInfeasibleAndDominatedBranches_findsCorrectOptimum() {
        LinearObjective linearObjective = LinearObjective.builder()
                .coefficient(LP_X, 1.0).coefficient(LP_Y, 1.0).coefficient(LP_Z, 1.0)
                .build();

        // Exhausts the whole stream (not just getSolution()'s first element) so search continues
        // past the first found solution (x=2,y=3,z=3, cost 8) into the x=3 branch, whose own LP
        // bound (8) now equals the incumbent (8) -- exercising the dominance-prune ("bound >=
        // incumbent") branch, not just the earlier LP-infeasible-subtree branch (x=0/x=1).
        BranchAndBoundSolver solver = lpSolver(linearObjective);
        var improving = solver.getSolutions(LP_CSP).toList();

        assertThat(improving).hasSize(1);
        assertThat(linearObjective.applyAsDouble(improving.get(0))).isCloseTo(8.0, org.assertj.core.api.Assertions.within(1e-9));
    }

    @Test
    void linearObjective_explorestFewerNodesThanPlainObjective() {
        LinearObjective linearObjective = LinearObjective.builder()
                .coefficient(LP_X, 1.0).coefficient(LP_Y, 1.0).coefficient(LP_Z, 1.0)
                .build();
        // Same real cost function, but not `instanceof LinearObjective` -- exercises isPruned's
        // plain (non-LP) branch for an apples-to-apples comparison.
        ToDoubleFunction<Assignment> plainObjective = linearObjective::applyAsDouble;

        BranchAndBoundSolver withLp = lpSolver(linearObjective);
        BranchAndBoundSolver withoutLp = lpSolver(plainObjective);

        var lpSolutions = withLp.getSolutions(LP_CSP).toList();
        var plainSolutions = withoutLp.getSolutions(LP_CSP).toList();

        assertThat(lpSolutions).isNotEmpty();
        assertThat(plainSolutions).isNotEmpty();
        assertThat(linearObjective.applyAsDouble(lpSolutions.getLast())).isEqualTo(8.0);
        assertThat(plainObjective.applyAsDouble(plainSolutions.getLast())).isEqualTo(8.0);
        assertThat(withLp.getStatistics().getNodesExplored())
                .isLessThan(withoutLp.getStatistics().getNodesExplored());
    }

    // ── Fractional-variable branching (ADR-0009 Phase 3) ────────────────────

    @Test
    void mostFractionalLpVariable_branchedBeforeConfiguredSelectorsChoice() {
        // minimize x+y s.t. x+2y>=5, x,y in [0,3]: y is twice as "efficient" against the
        // constraint, so the LP optimum is x=0, y=2.5 (cost 2.5) -- y is fractional, x isn't.
        // fixedOrder always tries x first, so seeing y visited first proves fractional selection
        // overrode the configured selector rather than falling back to it.
        Variable<Integer> x = F.create("frac_x");
        Variable<Integer> y = F.create("frac_y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 3))
                .variableDomain(y, IntRangeDomain.of(0, 3))
                .linearConstraint(java.util.Map.of(x, 1, y, 2), Operator.GEQ, 5)
                .build();
        LinearObjective linearObjective = LinearObjective.builder()
                .coefficient(x, 1.0).coefficient(y, 1.0)
                .build();

        var visitOrder = new java.util.ArrayList<Variable<?>>();
        io.github.rcrida.jcsp.solver.backtrackingsearch.order.DomainValuesOrderer recording =
                (c, variable, assignment) -> {
                    visitOrder.add(variable);
                    return DefaultValueOrderer.INSTANCE.order(c, variable, assignment);
                };

        AdaptiveVariableSelector xThenY =
                (c, assignment) -> assignment.getValue(x).isEmpty() ? x : y;

        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(linearObjective)
                .selectorFactory(constraints -> xThenY) // x tried before y when not overridden
                .domainValuesOrderer(recording)
                .inference(narrowAssignedToSingleton())
                .build();

        var solution = solver.getSolution(csp);

        assertThat(solution).isPresent();
        assertThat(visitOrder.get(0)).isEqualTo(y);
    }

    @Test
    void allIntegralLpSolution_fallsBackToConfiguredSelector() {
        // Every vertex of {x,y,z in [0,3], sum>=8} that minimizes x+y+z is already all-integer
        // (e.g. x=2,y=3,z=3), so no LP-covered variable is fractional -- selectFractionalVariable
        // finds no candidate and falls back to unassignedVariableSelector, which fixedOrder pins to
        // x first.
        LinearObjective linearObjective = LinearObjective.builder()
                .coefficient(LP_X, 1.0).coefficient(LP_Y, 1.0).coefficient(LP_Z, 1.0)
                .build();
        var visitOrder = new java.util.ArrayList<Variable<?>>();
        io.github.rcrida.jcsp.solver.backtrackingsearch.order.DomainValuesOrderer recording =
                (c, variable, assignment) -> {
                    visitOrder.add(variable);
                    return DefaultValueOrderer.INSTANCE.order(c, variable, assignment);
                };

        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(linearObjective)
                .selectorFactory(constraints -> fixedOrder(LP_X, LP_Y, LP_Z))
                .domainValuesOrderer(recording)
                .inference(narrowAssignedToSingleton())
                .build();

        var solution = solver.getSolution(LP_CSP);

        assertThat(solution).isPresent();
        assertThat(visitOrder.get(0)).isEqualTo(LP_X);
    }

    // ── Continuous residual resolution (ADR-0009 Phase 4) ───────────────────
    // These go through Solver.Factory (not a hand-built BranchAndBoundSolver) so real propagation
    // narrows domains the way production use does -- resolveContinuousResidual's LP fast path and
    // bisection fallback both depend on that, unlike the LP-pruning/fractional-branching tests above
    // which deliberately isolate BranchAndBoundSolver with a minimal custom Inference.

    @Test
    void purelyContinuousLinearObjective_resolvedViaLpFastPath() {
        // minimize x+y s.t. x+y>=5, x,y in [0,10] -- both covered by the objective and the linear
        // constraint, so the LP fill is complete and consistent: accepted without ever falling back
        // to bisection.
        Variable<Double> x = F.create("residual_x");
        Variable<Double> y = F.create("residual_y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntervalDomain.of(0.0, 10.0))
                .variableDomain(y, IntervalDomain.of(0.0, 10.0))
                .linearConstraint(java.util.Map.of(x, 1.0, y, 1.0), Operator.GEQ, 5.0)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).coefficient(y, 1.0).build();

        var solution = Solver.Factory.INSTANCE.createSolver(csp, objective).getSolution();

        assertThat(solution).isPresent();
        assertThat(objective.applyAsDouble(solution.get())).isCloseTo(5.0, org.assertj.core.api.Assertions.within(1e-6));
    }

    // Both tests below use a single continuous variable and an inequality predicate deliberately:
    // BisectionConditioningSolver's own re-propagation loop only re-runs SumBound/SumVariable/
    // LinearBound/LinearVariable propagators (the same four LpModelBuilder recognises) -- any
    // constraint that makes the LP fill wrong is, by construction, also invisible to bisection's own
    // narrowing, so it only gets checked once every variable is fully singleton. With two jointly
    // constrained variables and no propagation help, that's an exponential blind grid search; worse,
    // an EQ constraint on a genuinely nonlinear relationship (e.g. x*y=12) is essentially impossible
    // to land on exactly via independent-axis bisection to a fixed epsilon at all (confirmed: an
    // earlier two-variable, product-EQ version of this test ran for 554s and returned no solution).
    // A single variable with an inequality predicate avoids both problems: one variable bisects in
    // ~14 steps regardless, and an inequality defines an open region bisection can actually land in.

    @Test
    void lpFillInconsistentWithNonLpVisibleConstraint_fallsBackToBisection() {
        // minimize x (no linear constraint on it at all) s.t. x>=5 via a predicateConstraint
        // (invisible to LpModelBuilder). The LP fill picks x's box minimum (1), which violates the
        // predicate -- complete but inconsistent, rejected, falling back to bisection, which
        // converges to the true constrained optimum x=5.
        Variable<Double> x = F.create("residual_px");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntervalDomain.of(1.0, 10.0))
                .predicateConstraint(x, v -> v >= 5.0)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        var solution = Solver.Factory.INSTANCE.createSolver(csp, objective).getSolution();

        assertThat(solution).isPresent();
        double xVal = (Double) solution.get().getValue(x).orElseThrow();
        assertThat(xVal).isCloseTo(5.0, org.assertj.core.api.Assertions.within(1e-2));
    }

    @Test
    void lpFillIncomplete_variableNotLpCovered_fallsBackToBisection() {
        // x isn't in the objective (a constant 0) or any linear constraint, so LpModelBuilder's
        // relevantVariables is empty and the LP fill leaves x completely unassigned (incomplete,
        // rejected before consistency is even checked) -- falling back to bisection to find any
        // point satisfying x>=5.
        Variable<Double> x = F.create("residual_qx");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntervalDomain.of(1.0, 10.0))
                .predicateConstraint(x, v -> v >= 5.0)
                .build();
        LinearObjective objective = LinearObjective.builder().constant(0.0).build();

        var solution = Solver.Factory.INSTANCE.createSolver(csp, objective).getSolution();

        assertThat(solution).isPresent();
        double xVal = (Double) solution.get().getValue(x).orElseThrow();
        assertThat(xVal).isGreaterThanOrEqualTo(5.0);
    }

    @Test
    void continuousResidualGenuinelyInfeasible_returnsEmpty() {
        // x>=15 is unsatisfiable within [1,10] -- both the LP fill and the bisection fallback fail,
        // so resolveContinuousResidual (and therefore resolveComplete) returns nothing at all.
        Variable<Double> x = F.create("residual_infeasible_x");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntervalDomain.of(1.0, 10.0))
                .predicateConstraint(x, v -> v >= 15.0)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        var solution = Solver.Factory.INSTANCE.createSolver(csp, objective).getSolution();

        assertThat(solution).isEmpty();
    }

    @Test
    void continuousResidualAlreadySingletonFromPropagation_extractedNotLost() {
        // Regression test for a real bug caught in code review: BisectionConditioningSolver.getSolutions
        // has a top-level shortcut (findWidestBounded(csp) == null -> delegate straight to inner)
        // separate from the isFullyDetermined() check deeper in allFeasible -- it fires whenever
        // there's nothing left to bisect at all, which is the common case where propagation already
        // collapsed the continuous residual to a singleton, not just a rare/defensive one. An earlier
        // version of resolveContinuousResidual used a Stream.empty() inner here, silently losing a
        // trivially-available solution whenever this shortcut fired.
        //
        // n in {1,2,3} (discrete, via NumericDiscreteDomain<Double> so it can share a linear
        // constraint with x), x in [0,10] (continuous), n+x=5. n never gets a chance to be the
        // "widest bounded" variable at all -- the moment n is assigned, the SAME inference step that
        // narrows n's own domain to a singleton also propagates x down to a singleton via n+x=5,
        // before x is ever selected through the ordinary branching path. Not a LinearObjective --
        // this forces resolveContinuousResidual straight to the bisection fallback, whose top-level
        // shortcut then fires immediately since x is already singleton.
        Variable<Double> n = F.create("residual_singleton_n");
        Variable<Double> x = F.create("residual_singleton_x");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(n, NumericDiscreteDomain.of(1.0, 2.0, 3.0))
                .variableDomain(x, IntervalDomain.of(0.0, 10.0))
                .linearConstraint(java.util.Map.of(n, 1.0, x, 1.0), Operator.EQ, 5.0)
                .build();
        ToDoubleFunction<Assignment> objective = a -> a.getValue(n).map(v -> (Double) v).orElse(0.0);

        var solution = Solver.Factory.INSTANCE.createSolver(csp, objective).getSolution();

        assertThat(solution).isPresent();
        assertThat(solution.get().getValue(n)).contains(1.0);
        assertThat(solution.get().getValue(x)).contains(4.0);
    }

    @Test
    void mixedDiscreteAndContinuous_discreteDecidedBeforeContinuousResolved() {
        // n in {1,2,3} with n>=2 (discrete), x in [0,10] with x>=3 (continuous). True optimum:
        // n=2, x=3, cost=5 -- only reachable if n is decided (branched) before x is resolved.
        Variable<Integer> n = F.create("residual_n");
        Variable<Double> x = F.create("residual_mixed_x");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(n, IntRangeDomain.of(1, 3))
                .variableDomain(x, IntervalDomain.of(0.0, 10.0))
                .sumConstraint(Set.of(n), Operator.GEQ, 2)
                .linearConstraint(java.util.Map.of(x, 1.0), Operator.GEQ, 3.0)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(n, 1.0).coefficient(x, 1.0).build();

        var solution = Solver.Factory.INSTANCE.createSolver(csp, objective).getSolution();

        assertThat(solution).isPresent();
        assertThat(objective.applyAsDouble(solution.get())).isCloseTo(5.0, org.assertj.core.api.Assertions.within(1e-6));
    }

    @Test
    void selectorChoosingAContinuousVariable_branchesOnADiscreteOneInstead() {
        // A selector that picks the continuous variable while a discrete one is still open is not a
        // misconfiguration: dom/wdeg -- the default since ADR-0038 -- ranks a zero-weight discrete
        // variable at Double.MAX_VALUE, behind any non-singleton IntervalDomain, whose size() caps
        // its ratio at Integer.MAX_VALUE. No DomainValuesOrderer can enumerate an interval, so the
        // branching variable is substituted rather than the whole stream throwing.
        Variable<Integer> wide = F.create("contract_wide");
        Variable<Integer> narrow = F.create("contract_narrow");
        Variable<Double> x = F.create("contract_x");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(wide, IntRangeDomain.of(1, 3))
                .variableDomain(narrow, IntRangeDomain.of(1, 2))
                .variableDomain(x, IntervalDomain.of(0.0, 10.0))
                .build();
        AdaptiveVariableSelector alwaysX = (c, assignment) -> x;
        var branched = new CopyOnWriteArrayList<Variable<?>>();
        Inference pinning = narrowAssignedToSingleton();
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(a -> 0.0)
                .selectorFactory(constraints -> alwaysX)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                // Pins each branched variable, as the chain's own MAC-plus-fixpoint inference does;
                // the continuous residual is then resolved from singleton domains.
                .inference((problem, variable, assignment) -> {
                    branched.add(variable);
                    return pinning.apply(problem, variable, assignment);
                })
                .build();

        var improving = solver.getSolutions(csp).toList();

        assertThat(improving).isNotEmpty();
        assertThat(improving.getFirst().getValue(wide)).isPresent();
        assertThat(improving.getFirst().getValue(narrow)).isPresent();
        assertThat(improving.getFirst().getValue(x)).isPresent();
        assertThat(branched.getFirst())
                .as("the substitute is the discrete variable with the smallest remaining domain")
                .isEqualTo(narrow);
    }

    // --- objective cut: the incumbent applied as a constraint, not only as a branch-cut predicate ---

    private static final Variable<Integer> CUT_X = F.create("cut_x");
    private static final Variable<Integer> CUT_Y = F.create("cut_y");
    private static final Variable<Integer> CUT_A = F.create("cut_a");

    /**
     * {@code cut_a} is pinned to 3, so once {@code cut_x} is decided the cut's own minimum
     * achievable sum can already exceed its bound -- which is what makes the wipeout reachable
     * without relying on any other propagator.
     */
    private static final ConstraintSatisfactionProblem CUT_CSP = ConstraintSatisfactionProblem.builder()
            .variableDomain(CUT_X, IntRangeDomain.of(0, 3))
            .variableDomain(CUT_Y, IntRangeDomain.of(0, 3))
            .variableDomain(CUT_A, IntRangeDomain.of(3, 3))
            .sumConstraint(Set.of(CUT_X, CUT_Y, CUT_A), Operator.GEQ, 3)
            .build();

    private static BranchAndBoundSolver cutSolver(ToDoubleFunction<Assignment> objective) {
        return BranchAndBoundSolver.builder()
                .objective(objective)
                .selectorFactory(constraints -> fixedOrder(CUT_X, CUT_Y, CUT_A))
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(narrowAssignedToSingleton())
                .statistics(new Statistics())
                .build();
    }

    private static LinearObjective cutObjective(double xCoefficient, double constant) {
        return LinearObjective.builder()
                .coefficient(CUT_X, xCoefficient).coefficient(CUT_Y, 1.0).coefficient(CUT_A, 1.0)
                .constant(constant)
                .build();
    }

    @Test
    void integralLinearObjective_cutPrunesASubtreeItsOwnBoundAlreadyRefutes() {
        // x=0,y=0,a=3 costs 3 and is found first. The cut is then x+y+a <= 2, whose minimum over
        // the x=1 node's own domains (x pinned to 1, y >= 0, a = 3) is already 4 -- so that whole
        // subtree goes without any other propagator being consulted.
        var improving = cutSolver(cutObjective(1.0, 0.0)).getSolutions(CUT_CSP).toList();

        assertThat(improving).hasSize(1);
        assertThat(improving.getFirst()).isEqualTo(Assignment.of(Map.of(CUT_X, 0, CUT_Y, 0, CUT_A, 3)));
    }

    @Test
    void fractionalCoefficient_skipsTheCutAndStillFindsTheSameOptimum() {
        // A non-integral coefficient cannot be expressed exactly as an integer LinearBoundConstraint,
        // so no cut is built at all -- the search must still be correct, just less pruned.
        var improving = cutSolver(cutObjective(0.5, 0.0)).getSolutions(CUT_CSP).toList();

        assertThat(improving.getLast()).isEqualTo(Assignment.of(Map.of(CUT_X, 0, CUT_Y, 0, CUT_A, 3)));
    }

    /** As {@link #CUT_CSP}, but {@code cut_x} cannot be zero -- see the test below for why. */
    private static final ConstraintSatisfactionProblem CUT_CSP_NONZERO_X = ConstraintSatisfactionProblem.builder()
            .variableDomain(CUT_X, IntRangeDomain.of(1, 3))
            .variableDomain(CUT_Y, IntRangeDomain.of(0, 3))
            .variableDomain(CUT_A, IntRangeDomain.of(3, 3))
            .sumConstraint(Set.of(CUT_X, CUT_Y, CUT_A), Operator.GEQ, 3)
            .build();

    @Test
    void fractionalIncumbent_skipsTheCutViaTheBoundRatherThanACoefficient() {
        // The bound's own integrality test, which a fractional *constant* can never reach: the
        // constant cancels out of incumbent - constant - 1, leaving sum(c*x) - 1, so with whole
        // coefficients the bound is always whole. It takes a fractional coefficient on a variable
        // that is non-zero in the incumbent -- hence cut_x >= 1 here, where cut_x = 0 in CUT_CSP
        // leaves 0.5 * 0 whole and falls through to the coefficient check instead.
        var improving = cutSolver(cutObjective(0.5, 0.0)).getSolutions(CUT_CSP_NONZERO_X).toList();

        assertThat(improving.getLast()).isEqualTo(Assignment.of(Map.of(CUT_X, 1, CUT_Y, 0, CUT_A, 3)));
    }

    @Test
    void coefficientTooLargeForAnInt_skipsTheCutRatherThanWrappingIt() {
        // 1e18 is a whole number, so the rint test alone would accept it and the cast would wrap to
        // a meaningless bound. The magnitude test is what stops that being a wrong cut.
        var improving = cutSolver(cutObjective(1e18, 0.0)).getSolutions(CUT_CSP).toList();

        assertThat(improving.getLast().getValueOrNull(CUT_A)).isEqualTo(3);
    }

    /**
     * The objective cut branch-and-bound has put into {@code problem}'s constraint set, if any. The
     * fixtures below declare no linear constraint of their own, so any {@link LinearBoundConstraint}
     * present is the solver's cut.
     */
    private static Optional<Number> carriedCut(ConstraintSatisfactionProblem problem) {
        return problem.getConstraints().stream()
                .filter(io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint.class::isInstance)
                .map(c -> (Number) ((io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint<?>) c).getBound())
                .findFirst();
    }

    /** Three variables with a floor of 1, so a bound that bites narrows every one of them. */
    private static final Variable<Integer> SEED_P = F.create("seeded_cut_p");
    private static final Variable<Integer> SEED_Q = F.create("seeded_cut_q");
    private static final Variable<Integer> SEED_R = F.create("seeded_cut_r");

    @Test
    void objectiveBound_isCarriedByTheProblemAndDeclaredToTheInference() {
        // The bound is a constraint in the problem's own constraint set, not a hand-run pass, so it
        // is re-propagated by the ordinary fixpoint. Both levels of that fixpoint are woken by
        // changed variables, so its scope is declared to the inference at the node that takes it on
        // -- without that a constraint new to the problem would go unvisited.
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(SEED_P, IntRangeDomain.of(1, 5))
                .variableDomain(SEED_Q, IntRangeDomain.of(1, 5))
                .variableDomain(SEED_R, IntRangeDomain.of(1, 5))
                .build();
        LinearObjective objective = LinearObjective.builder()
                .coefficient(SEED_P, 1.0).coefficient(SEED_Q, 1.0).coefficient(SEED_R, 1.0).build();
        var carried = new CopyOnWriteArrayList<Integer>();
        var declared = new CopyOnWriteArrayList<Set<Variable<?>>>();
        Inference capturing = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem,
                                                                  Variable<?> variable, Assignment assignment) {
                return narrowAssignedToSingleton().apply(problem, variable, assignment);
            }

            @Override
            public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem problem, Variable<?> variable,
                                                      Assignment assignment, Set<Variable<?>> alsoChanged) {
                carriedCut(problem).ifPresent(cut -> {
                    carried.add(cut.intValue());
                    declared.add(alsoChanged);
                });
                return ConsistencyResult.feasible(apply(problem, variable, assignment).orElseThrow());
            }
        };
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(objective)
                .selectorFactory(constraints -> fixedOrder(SEED_P, SEED_Q, SEED_R))
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(capturing)
                .incumbentSeeder((problem, obj) ->
                        Optional.of(Assignment.of(java.util.Map.of(SEED_P, 2, SEED_Q, 2, SEED_R, 2))))
                .build();

        var improving = solver.getSolutions(csp).toList();

        assertThat(carried).as("the seeded incumbent of 6 becomes a bound of 5").isNotEmpty();
        assertThat(carried).allMatch(bound -> bound <= 5);
        assertThat(objective.applyAsDouble(improving.getLast())).isEqualTo(3.0);
        // Declared on the node that takes a new bound on, and not again while that bound stands:
        // the bound reads only its own variables, so re-propagating it where none of them moved
        // cannot narrow anything, and the dirty-driven mechanism catches the cases where they do.
        assertThat(declared.getFirst())
                .as("the node that newly takes a bound on declares its scope")
                .containsExactlyInAnyOrder(SEED_P, SEED_Q, SEED_R);
        assertThat(declared).anySatisfy(scope ->
                assertThat(scope).as("a node inheriting the bound declares nothing").isEmpty());
    }

    @Test
    void objectiveBound_tightensAsTheIncumbentImproves() {
        // One constraint object per improving solution, replacing the last: the staleness check is
        // reference equality against ObjectiveCut's cache, so an unchanged incumbent rebuilds nothing.
        // p + 2q, with p + q >= 6 as a predicate the LP relaxation cannot see -- so the LP bound
        // stays loose and the search walks a staircase of improving solutions (11, 10, 9, 8, 7)
        // rather than finding the optimum at the first leaf and pruning everything after it.
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(SEED_P, IntRangeDomain.of(1, 5))
                .variableDomain(SEED_Q, IntRangeDomain.of(1, 5))
                .predicateConstraint(Set.of(SEED_P, SEED_Q), a -> {
                    var p = a.getValue(SEED_P);
                    var q = a.getValue(SEED_Q);
                    return p.isEmpty() || q.isEmpty() || p.get() + q.get() >= 6;
                })
                .build();
        LinearObjective objective = LinearObjective.builder()
                .coefficient(SEED_P, 1.0).coefficient(SEED_Q, 2.0).build();
        var bounds = new java.util.LinkedHashSet<Integer>();
        Inference recording = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem,
                                                                  Variable<?> variable, Assignment assignment) {
                carriedCut(problem).ifPresent(cut -> bounds.add(cut.intValue()));
                return narrowAssignedToSingleton().apply(problem, variable, assignment);
            }
        };
        AdaptiveVariableSelector pThenQ = (c, assignment) -> Stream.of(SEED_P, SEED_Q)
                .filter(v -> assignment.getValue(v).isEmpty())
                .findFirst()
                .orElseThrow();
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(objective)
                .selectorFactory(constraints -> pThenQ)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(recording)
                .build();

        var improving = solver.getSolutions(csp).toList();

        assertThat(objective.applyAsDouble(improving.getLast())).isEqualTo(7.0);
        assertThat(new java.util.ArrayList<>(bounds))
                .as("each improving cost becomes a strictly tighter bound")
                .isNotEmpty()
                .isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }

    @Test
    void objectiveCut_declaresWhatItNarrowedToTheInference() {
        // The cut narrows domains outside any propagation pass, so they appear in no diff the next
        // inference call can take against the problem it is handed: MAC seeds its arcs from the
        // branched variable and the fixpoint's dirty seed is a diff of the already-cut problem.
        // Unless the cut says what it narrowed, that narrowing wakes no propagator -- which is the
        // whole reason the bound is a constraint rather than a branch-cut predicate.
        //
        // A seeded incumbent of 6 over domains of 1..5 makes the root's own cut bite: p + q + r <= 5
        // with two terms worth at least 1 each leaves every domain at 1..3.
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(SEED_P, IntRangeDomain.of(1, 5))
                .variableDomain(SEED_Q, IntRangeDomain.of(1, 5))
                .variableDomain(SEED_R, IntRangeDomain.of(1, 5))
                .build();
        LinearObjective objective = LinearObjective.builder()
                .coefficient(SEED_P, 1.0).coefficient(SEED_Q, 1.0).coefficient(SEED_R, 1.0).build();
        var declared = new CopyOnWriteArrayList<Set<Variable<?>>>();
        Inference capturing = new Inference() {
            @Override
            public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem,
                                                                  Variable<?> variable, Assignment assignment) {
                return narrowAssignedToSingleton().apply(problem, variable, assignment);
            }

            @Override
            public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem problem, Variable<?> variable,
                                                      Assignment assignment, Set<Variable<?>> alsoChanged) {
                declared.add(alsoChanged);
                return ConsistencyResult.feasible(apply(problem, variable, assignment).orElseThrow());
            }
        };
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(objective)
                .selectorFactory(constraints -> fixedOrder(SEED_P, SEED_Q, SEED_R))
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference(capturing)
                .incumbentSeeder((problem, obj) ->
                        Optional.of(Assignment.of(java.util.Map.of(SEED_P, 2, SEED_Q, 2, SEED_R, 2))))
                .build();

        var improving = solver.getSolutions(csp).toList();

        assertThat(declared).isNotEmpty();
        assertThat(declared.getFirst())
                .as("the root's cut narrowed all three domains from 1..5 to 1..3")
                .containsExactlyInAnyOrder(SEED_P, SEED_Q, SEED_R);
        assertThat(objective.applyAsDouble(improving.getLast())).isEqualTo(3.0);
    }

    @Test
    void nonLinearObjective_isLeftEntirelyAlone() {
        // No LinearObjective means no coefficients to read, so there is nothing to cut with.
        var improving = cutSolver(a -> a.entryStream()
                .mapToDouble(e -> ((Integer) e.getValue()).doubleValue()).sum()).getSolutions(CUT_CSP).toList();

        assertThat(improving.getLast()).isEqualTo(Assignment.of(Map.of(CUT_X, 0, CUT_Y, 0, CUT_A, 3)));
    }

    // ── Seeded incumbent (ADR-0041) ───────────────────────────────────────────

    /** {@link #solver} plus an injected {@link IncumbentSeeder}. */
    static BranchAndBoundSolver seededSolver(IncumbentSeeder seeder) {
        return seededSolver(seeder, new PhaseMemory());
    }

    /** {@link #seededSolver} sharing a caller-supplied {@link PhaseMemory}, so it can be inspected. */
    static BranchAndBoundSolver seededSolver(IncumbentSeeder seeder, PhaseMemory phaseMemory) {
        return BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .incumbentSeeder(seeder)
                .phaseMemory(phaseMemory)
                .build();
    }

    /** A seeder that always offers {@code solution}. */
    static IncumbentSeeder seeds(Assignment solution) {
        return (csp, objective) -> Optional.of(solution);
    }

    /** A feasible but non-optimal solution of {@link #CSP}: distinct values summing to 12, not 6. */
    static Assignment suboptimal() {
        return Assignment.of(java.util.Map.of(X, 3, Y, 4, Z, 5));
    }

    @Test
    void aSeedersSolutionIsEmittedBeforeItIsAskedForAnother() {
        // The seeder may go on looking for a better solution until the deadline; the one it already
        // has is the solve's answer if it finds nothing more, so it must not wait on that.
        IncumbentSeeder slow = new IncumbentSeeder() {
            @Override
            public Optional<Assignment> seed(ConstraintSatisfactionProblem csp, ToDoubleFunction<Assignment> objective) {
                throw new AssertionError("branch-and-bound takes the seeder's stream");
            }

            @Override
            public Stream<Assignment> seeds(ConstraintSatisfactionProblem csp, ToDoubleFunction<Assignment> objective) {
                return Stream.<Supplier<Assignment>>of(BranchAndBoundSolverTest::suboptimal,
                                () -> { throw new AssertionError("asked for a second seed"); })
                        .map(Supplier::get);
            }
        };

        assertThat(seededSolver(slow).getSolutions(CSP).findFirst()).contains(suboptimal());
    }

    @Test
    void searchSpaceSnapshotsDescribeThisSearch_notTheSeedersOwn() {
        // The snapshots are first-write-wins, which keeps the deepest re-detection as a lazy stream
        // unwinds. The seeder runs first and against the same Statistics, so a probe of its own that
        // stopped early would otherwise claim both slots and branch-and-bound's figures -- what
        // getRemainingSearchSpace documents them to be, and what the XCSP3 runner prints -- would be
        // silently discarded.
        var statistics = new Statistics();
        var cancellation = new Cancellation();
        IncumbentSeeder probing = (csp, objective) -> {
            statistics.updateRemainingSearchSpace(java.math.BigInteger.valueOf(999));
            cancellation.cancel();
            return Optional.of(suboptimal());
        };
        BranchAndBoundSolver solver = BranchAndBoundSolver.builder()
                .objective(BranchAndBoundSolverTest::sum)
                .selectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
                .domainValuesOrderer(DefaultValueOrderer.INSTANCE)
                .inference((problem, variable, assignment) -> Optional.of(problem))
                .incumbentSeeder(probing)
                .statistics(statistics)
                .cancellation(cancellation)
                .build();

        assertThat(solver.getSolutions(CSP).toList()).containsExactly(suboptimal());

        assertThat(statistics.getRemainingSearchSpace())
                .as("this search's remaining estimate, not the seeder's 999")
                .isPresent()
                .get()
                .isNotEqualTo(java.math.BigInteger.valueOf(999));
    }

    @Test
    void seededIncumbent_isNotRecordedInThePhaseMemory() {
        // A seeder ranks by feasibility first, so replaying its path would steer branching toward a
        // region chosen with little regard for cost. Only the first element is pulled, so the seed is
        // the only solution accepted so far and the memory reflects it alone.
        val memory = new PhaseMemory();

        val seed = seededSolver(seeds(suboptimal()), memory).getSolutions(CSP).findFirst();

        assertThat(seed).isPresent();
        assertThat(sum(seed.get())).isEqualTo(12);
        assertThat(memory.prioritise(X, List.<Object>of(1, 2, 3)))
                .as("the seed's x=3 must not have been promoted to the front")
                .containsExactly(1, 2, 3);
    }

    @Test
    void ownSolutions_areStillRecordedInThePhaseMemory() {
        // The other half of the same decision: withholding the seed must not disable phase saving
        // for the solutions this search finds itself.
        val memory = new PhaseMemory();

        val improving = seededSolver(seeds(suboptimal()), memory).getSolutions(CSP).toList();
        Object bestX = improving.getLast().getValue(X).orElseThrow();

        assertThat(memory.prioritise(X, List.<Object>of(5, 4, 3, 2, 1))).startsWith(bestX);
    }

    @Test
    void aSearchThatFindsNoImprovingSolution_stillRecordsTheDeepestPathItReached() {
        // Starting from the optimum, this search can only prove there is no better solution. The
        // satisfaction search replays the deepest path between its restarts; with nothing recorded
        // here, every run starts from the value orderer alone.
        val optimum = seededSolver(seeds(suboptimal())).getSolutions(CSP).toList().getLast();
        val memory = new PhaseMemory();

        val improving = seededSolver(seeds(optimum), memory).getSolutions(CSP).toList();

        assertThat(improving).containsExactly(optimum);
        assertThat(memory.bestDepth()).isEqualTo(CSP.getVariableDomains().size());
    }

    @Test
    void seededIncumbent_leadsTheStreamAndEveryLaterElementImprovesOnIt() {
        val improving = seededSolver(seeds(suboptimal())).getSolutions(CSP).toList();

        assertThat(sum(improving.getFirst())).isEqualTo(12);
        for (int i = 1; i < improving.size(); i++) {
            assertThat(sum(improving.get(i))).isLessThan(sum(improving.get(i - 1)));
        }
        assertThat(sum(improving.getLast())).isEqualTo(6);
    }

    @Test
    void seededIncumbent_isInForceFromTheFirstNode() {
        // Every emitted solution strictly improves on the seed, which is only possible if the
        // incumbent was already 12 when the search below started -- it never gets the chance to
        // emit the costlier solutions an unbounded search walks through first.
        val improving = seededSolver(seeds(suboptimal())).getSolutions(CSP).toList();

        assertThat(improving.stream().skip(1).map(BranchAndBoundSolverTest::sum)).allSatisfy(
                cost -> assertThat(cost).isLessThan(12));
        assertThat(sum(improving.getLast())).isEqualTo(6);
    }

    @Test
    void seederFindingNothing_leavesTheSearchUnbounded() {
        val improving = seededSolver((csp, objective) -> Optional.empty()).getSolutions(CSP).toList();

        assertThat(sum(improving.getLast())).isEqualTo(6);
    }

    @Test
    void seederOfferingAnIncompleteAssignment_isRejected() {
        // Trusting this would set an incumbent from a cost computed over unassigned variables,
        // which sum() reads as 0 -- an incumbent so low it would prune every real solution away.
        val improving = seededSolver(seeds(Assignment.of(java.util.Map.of(X, 1))))
                .getSolutions(CSP).toList();

        assertThat(sum(improving.getLast())).isEqualTo(6);
    }

    @Test
    void seederOfferingAnInconsistentAssignment_isRejected() {
        // Complete, and cheaper than any real solution (1+1+1), but it violates allDiff. Adopting
        // it as the incumbent would prune the whole space and report no solution at all.
        val improving = seededSolver(seeds(Assignment.of(java.util.Map.of(X, 1, Y, 1, Z, 1))))
                .getSolutions(CSP).toList();

        assertThat(sum(improving.getLast())).isEqualTo(6);
    }

    @Test
    void bound_nodesTakingOneCut_shareOneGraph_andANewCutBuildsAnother() {
        Variable<Integer> x = F.create("cutX");
        Variable<Integer> y = F.create("cutY");
        val root = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 5))
                .variableDomain(y, IntRangeDomain.of(0, 5))
                .build();
        var cut = io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint.of(Map.of(x, 1, y, 1), Operator.LT, 6);
        var tighter = io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint.of(Map.of(x, 1, y, 1), Operator.LT, 4);
        var unbounded = BranchAndBoundSolver.Bound.of(root);
        var bound = new BranchAndBoundSolver.Bound(unbounded.structure(), cut);

        val left = bound.applyTo(root.withDomain(x, IntRangeDomain.of(0, 2)));
        val right = new BranchAndBoundSolver.Bound(unbounded.structure(), cut).applyTo(root.withDomain(x, IntRangeDomain.of(3, 5)));
        val next = new BranchAndBoundSolver.Bound(unbounded.structure(), tighter).applyTo(root.withDomain(y, IntRangeDomain.of(1, 1)));

        assertThat(left.getConstraints()).containsExactly(cut);
        assertThat(left.getDomain(x)).isEqualTo(IntRangeDomain.of(0, 2));
        assertThat(right.propagatorStatesOwner()).isSameAs(left.propagatorStatesOwner());
        assertThat(next.getConstraints()).containsExactly(tighter);
        assertThat(next.getDomain(y)).isEqualTo(IntRangeDomain.of(1, 1));
        assertThat(next.propagatorStatesOwner()).isNotSameAs(left.propagatorStatesOwner());
        assertThat(left.getDeclaredDomains().get(x)).isEqualTo(IntRangeDomain.of(0, 5));
    }

    // ── Reduced-cost filtering (ADR-0087) ────────────────────────────────────

    /**
     * Reduced-cost filtering removes values only when no improving solution takes them, so on small
     * random linear problems the full optimisation chain still proves each brute-forced optimum.
     */
    @Test
    void reducedCostFiltering_neverLosesTheOptimum() {
        java.util.Random random = new java.util.Random(8701);
        Operator[] operators = {Operator.LEQ, Operator.GEQ, Operator.EQ};
        for (int trial = 0; trial < 150; trial++) {
            int n = 4;
            List<Variable<Integer>> vars = new java.util.ArrayList<>();
            var builder = ConstraintSatisfactionProblem.builder();
            for (int i = 0; i < n; i++) {
                Variable<Integer> v = F.create("rc" + trial + "_" + i);
                vars.add(v);
                builder.variableDomain(v, IntRangeDomain.of(0, 4));
            }
            List<int[]> rows = new java.util.ArrayList<>();
            List<Operator> rowOperators = new java.util.ArrayList<>();
            List<Integer> rhs = new java.util.ArrayList<>();
            for (int r = 0; r < 2; r++) {
                int[] coefficients = new int[n];
                Map<Variable<Integer>, Integer> terms = new java.util.LinkedHashMap<>();
                for (int i = 0; i < n; i++) {
                    coefficients[i] = random.nextInt(7) - 3;
                    if (coefficients[i] != 0) terms.put(vars.get(i), coefficients[i]);
                }
                if (terms.isEmpty()) continue;
                Operator operator = operators[random.nextInt(operators.length)];
                int bound = random.nextInt(11) - 2;
                builder.linearConstraint(terms, operator, bound);
                rows.add(coefficients);
                rowOperators.add(operator);
                rhs.add(bound);
            }
            var csp = builder.build();
            int[] weights = new int[n];
            var objectiveBuilder = LinearObjective.builder();
            for (int i = 0; i < n; i++) {
                weights[i] = random.nextInt(13) - 6;
                objectiveBuilder.coefficient(vars.get(i), (double) weights[i]);
            }
            LinearObjective objective = objectiveBuilder.build();

            Integer best = null;
            for (int code = 0; code < 625; code++) {
                int[] point = {code % 5, code / 5 % 5, code / 25 % 5, code / 125};
                boolean feasible = true;
                for (int r = 0; r < rows.size() && feasible; r++) {
                    int activity = 0;
                    for (int i = 0; i < n; i++) activity += rows.get(r)[i] * point[i];
                    feasible = rowOperators.get(r).compare(activity, rhs.get(r));
                }
                if (feasible) {
                    int cost = 0;
                    for (int i = 0; i < n; i++) cost += weights[i] * point[i];
                    best = best == null ? cost : Math.min(best, cost);
                }
            }

            var solution = Solver.Factory.INSTANCE.createSolver(csp, objective).getSolution();
            if (best == null) {
                assertThat(solution).as("trial %d", trial).isEmpty();
            } else {
                assertThat(solution).as("trial %d", trial).isPresent();
                assertThat(objective.applyAsDouble(solution.get())).as("trial %d", trial).isEqualTo((double) best);
            }
        }
    }
}

