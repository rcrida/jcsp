package io.github.rcrida.jcsp.solver;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import io.github.rcrida.jcsp.solver.backtrackingsearch.RestartNogoods;
import io.github.rcrida.jcsp.solver.backtrackingsearch.RestartSchedule;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.DomainValuesOrderer;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.solver.optimization.neighbourhood.LargeNeighbourhoodSearch;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SolverConfigTest {

    private final Variable.Factory VF = new Variable.Factory();

    @Test
    void nogoodLearningDisabled_solvesWithoutRecordingNogoods() {
        // x=1 fails (y's domain wiped), x=2 succeeds -- covers Solver.Factory's
        // learningEnabled() == false branch (wrapping FULL_PROPAGATION_INFERENCE via
        // Inference#withoutReasonTracking) through the full public createSolver(csp, config) path.
        Variable<Integer> x = VF.create("scx");
        Variable<Integer> y = VF.create("scy");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y)
                .build();

        BoundSolver solver = Solver.Factory.INSTANCE.createSolver(csp,
                SolverConfig.builder().nogoodLearningEnabled(false).build());

        var solution = solver.getSolution();

        assertThat(solution).isPresent();
        assertThat(solution.get().getValue(x).orElseThrow()).isEqualTo(2);
        assertThat(solution.get().getStatistics().getNogoodsLearned()).isZero();
    }

    @Test
    void nogoodLearningEnabled_recordsNogoodsThroughTheFactoryChain() {
        // The counterpart to the disabled test above, and load-bearing for coverage since learning
        // stopped being the default: Solver.Factory's reason-tracking Inference is now reached only
        // when a caller opts in. Pigeonhole (3 variables, 2 values, all-different) is unsatisfiable
        // and forces repeated domain wipeouts, so explanations are actually derived.
        Variable<Integer> p = VF.create("scp1");
        Variable<Integer> q = VF.create("scp2");
        Variable<Integer> r = VF.create("scp3");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(p, IntRangeDomain.of(1, 2))
                .variableDomain(q, IntRangeDomain.of(1, 2))
                .variableDomain(r, IntRangeDomain.of(1, 2))
                .allDiffConstraint(java.util.Set.of(p, q, r))
                .build();
        SolverConfig config = SolverConfig.builder().nogoodLearningEnabled(true).build();

        assertThat(Solver.Factory.INSTANCE.createSolver(csp, config).getSolution()).isEmpty();
    }

    /**
     * Builds a CSP whose {@code GlobalCardinalityConstraint} is infeasible (no variable can supply
     * the tracked value) while every counted variable stays non-singleton, which is exactly when
     * that constraint declines to explain itself: {@code allSingletonReason} needs singletons, and
     * {@code RangeNogoodConstraint#fromCurrentBounds} needs gapless domains. {@code counted}
     * chooses between the two, deciding which fallback tier the chain lands on.
     */
    private static ConstraintSatisfactionProblem unexplainableCsp(Variable<Integer> a, Variable<Integer> b,
                                                                  boolean gapless) {
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(a, gapless ? IntRangeDomain.of(1, 3) : NumericDiscreteDomain.of(1, 3))
                .variableDomain(b, gapless ? IntRangeDomain.of(1, 3) : NumericDiscreteDomain.of(1, 3))
                .globalCardinalityConstraint(java.util.Set.of(a, b), java.util.Map.of(5, 1))
                .build();
    }

    /**
     * Gapless domains: the propagator declines, so {@code FixpointConsistency} falls back to citing
     * the failing constraint's whole scope as a range. Driven through the factory's own reason
     * -deriving {@link Inference} directly rather than a solve, since this CSP is infeasible at
     * preprocessing and search would never run.
     */
    @Test
    void unexplainedWipeout_gaplessDomains_fallsBackToARangeCitation() {
        Variable<Integer> a = VF.create("gcgap_a");
        Variable<Integer> b = VF.create("gcgap_b");
        ConstraintSatisfactionProblem csp = unexplainableCsp(a, b, true);

        var result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(
                csp, a, Assignment.of(java.util.Map.of(a, 1)));

        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isNotNull();
    }

    /**
     * Gapped domains: the range citation declines too, so the chain reaches its last resort and
     * forbids the whole current assignment.
     */
    @Test
    void unexplainedWipeout_gappedDomains_fallsBackToTheWholeAssignment() {
        Variable<Integer> a = VF.create("gcgapped_a");
        Variable<Integer> b = VF.create("gcgapped_b");
        ConstraintSatisfactionProblem csp = unexplainableCsp(a, b, false);

        var result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(
                csp, a, Assignment.of(java.util.Map.of(a, 1)));

        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isNotNull();
        assertThat(result.reason().getVariables()).containsExactly(a);
    }

    @Test
    void nogoodLearning_defaultsToUnsetAndResolvesOff() {
        // Unset is distinct from an explicit false: the raw accessor reports what the caller asked
        // for (nothing), while learningEnabled() reports what the library will actually do.
        SolverConfig unset = SolverConfig.builder().build();
        assertThat(unset.getNogoodLearningEnabled()).isNull();
        assertThat(unset.learningEnabled()).isFalse();
    }

    @Test
    void explicitNogoodLearningChoiceOverridesTheLibraryDefault() {
        assertThat(SolverConfig.builder().nogoodLearningEnabled(true).build().learningEnabled()).isTrue();
        assertThat(SolverConfig.builder().nogoodLearningEnabled(false).build().learningEnabled()).isFalse();
    }

    @Test
    void listener_defaultsToNone() {
        assertThat(SolverConfig.builder().build().getListener()).isSameAs(SolverListener.NONE);
    }

    @Test
    void restartRandomization_defaultsToRandomAndVariesPerConfig() {
        RestartRandomization first = SolverConfig.builder().build().getRestartRandomization();
        RestartRandomization second = SolverConfig.builder().build().getRestartRandomization();

        assertThat(first).isNotSameAs(RestartRandomization.NONE);
        assertThat(first.randomFor(1)).isNotNull();
        // Two separately-built default configs get independent base seeds, so their restart-1
        // draws are (with overwhelming probability) different -- confirms this isn't a shared sentinel.
        assertThat(first.randomFor(1).nextLong()).isNotEqualTo(second.randomFor(1).nextLong());
    }

    @Test
    void restartRandomization_canBeOverriddenToNone() {
        assertThat(SolverConfig.builder().restartRandomization(RestartRandomization.NONE).build().getRestartRandomization())
                .isSameAs(RestartRandomization.NONE);
    }

    @Test
    void restartSchedule_defaultsToLuby() {
        assertThat(SolverConfig.builder().build().getRestartSchedule()).isSameAs(RestartSchedule.LUBY);
    }

    @Test
    void restartSchedule_canBeOverridden() {
        assertThat(SolverConfig.builder().restartSchedule(RestartSchedule.INTERLEAVED).build().getRestartSchedule())
                .isSameAs(RestartSchedule.INTERLEAVED);
    }

    @Test
    void restartNogoods_defaultToAdaptive() {
        assertThat(SolverConfig.builder().build().getRestartNogoods()).isSameAs(RestartNogoods.ADAPTIVE);
    }

    @Test
    void restartNogoods_canBeTurnedOff() {
        assertThat(SolverConfig.builder().restartNogoods(RestartNogoods.NONE).build().getRestartNogoods())
                .isSameAs(RestartNogoods.NONE);
    }

    @Test
    void satisfactionPropagatesNogoods_whenLearnedFromConflictsOrRecordedAtRestarts() {
        assertThat(SolverConfig.builder().build().satisfactionPropagatesNogoods())
                .as("restart nogoods are on by default").isTrue();
        assertThat(SolverConfig.builder().restartNogoods(RestartNogoods.NONE).build().satisfactionPropagatesNogoods())
                .as("neither mechanism on").isFalse();
        assertThat(SolverConfig.builder().restartNogoods(RestartNogoods.NONE).nogoodLearningEnabled(true).build()
                .satisfactionPropagatesNogoods()).as("conflict learning alone").isTrue();
    }

    @Test
    void lubyUnit_defaultsToTheSearchsOwnDefault() {
        assertThat(SolverConfig.builder().build().getLubyUnit()).isEqualTo(DomWdegLubySearch.DEFAULT_LUBY_UNIT);
    }

    @Test
    void lubyUnit_canBeOverridden() {
        assertThat(SolverConfig.builder().lubyUnit(7).build().getLubyUnit()).isEqualTo(7);
    }

    @Test
    void lubyUnit_reachesTheSearchThroughTheFactory() {
        // Nine variables pairwise different over two values: unsatisfiable, refuted by two failed
        // first descents, and with a treewidth of 8 beyond what tree decomposition takes (7), so it
        // reaches the restarting search. A unit of 1 spends its first budget on one failure and
        // restarts before the proof where a huge unit proves it in the first run.
        List<Variable<Integer>> vars = new ArrayList<>();
        var builder = ConstraintSatisfactionProblem.builder();
        for (int i = 0; i < 9; i++) {
            Variable<Integer> v = VF.create("lu" + i);
            vars.add(v);
            builder.variableDomain(v, IntRangeDomain.of(1, 2));
        }
        for (int i = 0; i < vars.size(); i++) {
            for (int j = i + 1; j < vars.size(); j++) builder.notEqualsConstraint(vars.get(i), vars.get(j));
        }
        ConstraintSatisfactionProblem csp = builder.build();
        Statistics small = new Statistics();
        Statistics huge = new Statistics();

        assertThat(Solver.Factory.INSTANCE.createSolver(csp, SolverConfig.builder().lubyUnit(1).statistics(small).build())
                .getSolution()).isEmpty();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp, SolverConfig.builder().lubyUnit(10_000_000).statistics(huge).build())
                .getSolution()).isEmpty();

        assertThat(small.getRestarts()).isPositive();
        assertThat(huge.getRestarts()).isZero();
    }

    @Test
    void largeNeighbourhoodSearch_isOnUnlessSwitchedOff() {
        assertThat(SolverConfig.builder().build().getLargeNeighbourhoodSearch())
                .isSameAs(LargeNeighbourhoodSearch.DEFAULT);
    }

    @Test
    void largeNeighbourhoodSearch_carriesWhatItIsGiven() {
        var search = LargeNeighbourhoodSearch.OFF;

        assertThat(SolverConfig.builder().largeNeighbourhoodSearch(search).build().getLargeNeighbourhoodSearch())
                .isSameAs(search);
    }

    @Test
    void valueOrder_defaultsToLeastConstraining() {
        assertThat(SolverConfig.builder().build().getValueOrder())
                .isSameAs(DomainValuesOrderer.Factory.LEAST_CONSTRAINING);
    }

    /** A factory that counts how many searches asked for an orderer, and hands out plain domain order. */
    private static final class CountingOrder implements DomainValuesOrderer.Factory {
        final java.util.concurrent.atomic.AtomicInteger created = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public DomainValuesOrderer create() {
            created.incrementAndGet();
            return (csp, variable, assignment) -> {
                asked.incrementAndGet();
                return DefaultValueOrderer.INSTANCE.order(csp, variable, assignment);
            };
        }
    }

    /** {@code n} variables over {@code 1..n}, all different; {@code vars} is filled with them. */
    private ConstraintSatisfactionProblem pigeons(int n, List<Variable<Integer>> vars) {
        var builder = ConstraintSatisfactionProblem.builder();
        for (int i = 0; i < n; i++) {
            Variable<Integer> v = VF.create("vo" + n + "_" + i);
            vars.add(v);
            builder.variableDomain(v, IntRangeDomain.of(1, n));
        }
        return builder.allDiffConstraint(new java.util.LinkedHashSet<>(vars)).build();
    }

    @Test
    void valueOrder_isUsedByTheSatisfactionChain() {
        CountingOrder order = new CountingOrder();

        var solution = Solver.Factory.INSTANCE
                .createSolver(pigeons(3, new ArrayList<>()), SolverConfig.builder().valueOrder(order).build()).getSolution();

        assertThat(solution).isPresent();
        assertThat(order.created.get()).isPositive();
        assertThat(order.asked.get()).isPositive();
    }

    @Test
    void valueOrder_isUsedByTheOptimizationChain() {
        CountingOrder order = new CountingOrder();
        List<Variable<Integer>> vars = new ArrayList<>();
        var csp = pigeons(3, vars);

        var solution = Solver.Factory.INSTANCE.createSolver(csp,
                a -> vars.stream().mapToInt(v -> a.getValue(v).orElse(0)).sum(),
                SolverConfig.builder().valueOrder(order).build()).getSolution();

        assertThat(solution).isPresent();
        assertThat(order.created.get()).isPositive();
        assertThat(order.asked.get()).isPositive();
    }
}
