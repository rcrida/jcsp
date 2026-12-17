package io.github.rcrida.jcsp.solver.propagation;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import io.github.rcrida.jcsp.consistency.arc.AC3;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.solver.SolverCancelledException;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class FixpointPropagationTest {
    final Variable.Factory F = new Variable.Factory();
    /** What the spy propagator tries to add to the dirty set it is handed. */
    final Variable<Integer> intruder = F.create("intruder");

    @Test
    void changedVariables_isUnmodifiable() {
        Variable<Integer> x = F.create("cvx");
        var before = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(1, 3));
        var after = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(1, 1));
        var changed = FixpointPropagation.changedVariables(before, after);
        assertThat(changed).containsExactly(x);
        assertThatThrownBy(() -> changed.add(F.create("other"))).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void applyFixpoint_everyDirtySetHandedToAPropagatorIsUnmodifiable() {
        // A propagator other than a FixpointConsistency is handed the variables changed since it last
        // ran. No propagator may change what it was handed, so the set must be unmodifiable. This spy
        // tries to mutate every non-null set it receives and records what happened, run after a
        // cascade has logged changes for it.
        var seen = new java.util.ArrayList<String>();
        ConstraintConsistency spy = new ConstraintConsistency() {
            @Override
            public java.util.Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem csp) {
                return java.util.Optional.of(csp);
            }

            @Override
            public java.util.Optional<ConstraintSatisfactionProblem> apply(
                    ConstraintSatisfactionProblem csp, Set<Variable<?>> changedSinceLastRun) {
                if (changedSinceLastRun == null) {
                    seen.add("fullScan");
                } else {
                    try {
                        changedSinceLastRun.add(intruder);
                        seen.add("MUTABLE");
                    } catch (UnsupportedOperationException expected) {
                        seen.add("unmodifiable");
                    }
                }
                return java.util.Optional.of(csp);
            }
        };
        Variable<Integer> a = F.create("ua"), b = F.create("ub"), c = F.create("uc");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 5))
                .variableDomain(b, IntRangeDomain.of(0, 5))
                .variableDomain(c, IntRangeDomain.of(0, 5))
                .offsetConstraint(a, 1, io.github.rcrida.jcsp.constraints.Operator.LEQ, b)
                .offsetConstraint(b, 1, io.github.rcrida.jcsp.constraints.Operator.LEQ, c)
                .build();
        // The spy sits on both sides of the narrowing propagator, so two dirty logs are handed out.
        var propagation = FixpointPropagation.builder()
                .propagators(java.util.List.of(
                        spy,
                        io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency.of(
                                io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint.class),
                        spy))
                .build();
        // A seed, so the spy's first call gets a set rather than null (a full scan).
        assertThat(propagation.applyFixpoint(csp, Set.of(a), SolverListener.NONE, new Statistics(), Cancellation.NEVER))
                .isPresent();
        assertThat(seen).containsExactly("unmodifiable", "unmodifiable");
    }

    @Test
    void applyFixpointWithSeed_skipsNogoodOutsideSeed_fullScanCatchesIt() {
        // A nogood (x=1, y=2) already falsified by the given domains. Seeding round 1 with a set
        // that excludes both x and y means applyFixpoint(csp, seed, listener) must skip checking it
        // entirely -- proving the seed actually reaches NogoodFixpointConsistency and narrows what
        // round 1 checks, not just that nothing broke. A null seed (full round-1 scan, as used
        // everywhere outside a search node) still catches the same nogood.
        Variable<Integer> x = F.create("seedx"), y = F.create("seedy"), z = F.create("seedz");
        var nogood = GroundNogoodConstraint.of(Map.of(x, 1, y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 1))
                .variableDomain(y, IntRangeDomain.of(2, 2))
                .variableDomain(z, IntRangeDomain.of(1, 3))
                .nogood(nogood)
                .build();
        assertThat(FixpointPropagation.FULL.applyFixpoint(csp, Set.of(z), SolverListener.NONE, new Statistics(), Cancellation.NEVER)).hasValue(csp);
        assertThat(FixpointPropagation.FULL.applyFixpoint(csp, null, SolverListener.NONE, new Statistics(), Cancellation.NEVER)).isEmpty();
    }

    @Test
    void applyFixpointWithReason_nogoodCausesWipeout_incrementsNogoodRejections() {
        Variable<Integer> x = F.create("statx"), y = F.create("staty");
        var nogood = GroundNogoodConstraint.of(Map.of(x, 1, y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 1))
                .variableDomain(y, IntRangeDomain.of(2, 2))
                .nogood(nogood)
                .build();
        var statistics = new Statistics();
        var result = FixpointPropagation.FULL.applyFixpointWithReason(csp, null, SolverListener.NONE, statistics, Cancellation.NEVER);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(statistics.getNogoodRejections()).isEqualTo(1);
    }

    @Test
    void applyFixpointWithReason_ordinaryConstraintCausesWipeout_doesNotIncrementNogoodRejections() {
        Variable<Integer> x = F.create("statx2"), y = F.create("staty2");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 1))
                .variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y)
                .build();
        var statistics = new Statistics();
        var result = FixpointPropagation.FULL.applyFixpointWithReason(csp, null, SolverListener.NONE, statistics, Cancellation.NEVER);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(statistics.getNogoodRejections()).isZero();
    }

    @Test
    void applyFixpointWithReason_arcConsistencyCausesWipeout_givesItsReasonWithoutCountingANogoodRejection() {
        // Only AC3 propagates a predicate, so the failure is AC3's, found when no constraint is queued.
        Variable<Integer> x = F.create("acx"), y = F.create("acy");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .constraint(io.github.rcrida.jcsp.constraints.binary.BinaryPredicateConstraint.of(x, y, (a, b) -> a + b == 10))
                .build();
        var statistics = new Statistics();
        var result = FixpointPropagation.FULL.applyFixpointWithReason(csp, null, SolverListener.NONE, statistics, Cancellation.NEVER);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(AC3.INSTANCE.applyWithReason(csp, null).reason());
        assertThat(statistics.getNogoodRejections()).isZero();
    }

    @Test
    void applyFixpoint_cancelledDuringTheLastPropagator_throwsRatherThanReturnAnIncompleteFixpoint() {
        // The only propagator is cancelled mid-pass and leaves the worklist empty, so nothing
        // after it would otherwise notice.
        var cancellation = new Cancellation();
        var cancelling = new io.github.rcrida.jcsp.consistency.ConstraintConsistency() {
            @Override
            public java.util.Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem csp) {
                cancellation.cancel();
                return java.util.Optional.of(csp);
            }
        };
        Variable<Integer> x = F.create("midcancelx");
        var csp = ConstraintSatisfactionProblem.builder().variableDomain(x, IntRangeDomain.of(1, 5)).build();
        var propagation = FixpointPropagation.builder().propagators(java.util.List.of(cancelling)).build();

        assertThatThrownBy(() -> propagation.applyFixpoint(csp, null, SolverListener.NONE, new Statistics(), cancellation))
                .isInstanceOf(SolverCancelledException.class);
    }

    @Test
    void applyFixpoint_cancelledBeforeFirstPropagator_throwsSolverCancelledException() {
        Variable<Integer> x = F.create("cancelledx");
        var csp = ConstraintSatisfactionProblem.builder().variableDomain(x, IntRangeDomain.of(1, 5)).build();
        var cancellation = new Cancellation();
        cancellation.cancel();
        var statistics = new Statistics();

        assertThatThrownBy(() -> FixpointPropagation.FULL.applyFixpoint(csp, null, SolverListener.NONE, statistics, cancellation))
                .isInstanceOf(SolverCancelledException.class)
                .extracting(e -> ((SolverCancelledException) e).getStatistics())
                .isSameAs(statistics);

        assertThatThrownBy(() -> FixpointPropagation.FULL.applyFixpointWithReason(csp, null, SolverListener.NONE, statistics, cancellation))
                .isInstanceOf(SolverCancelledException.class);
    }

    @Test
    void observed_isTheListenerWhenDebugLoggingOrAListenerIsWatching() {
        SolverListener listener = new SolverListener() {};

        assertThat(FixpointPropagation.observed(false, SolverListener.NONE)).isNull();
        assertThat(FixpointPropagation.observed(true, SolverListener.NONE)).isSameAs(SolverListener.NONE);
        assertThat(FixpointPropagation.observed(false, listener)).isSameAs(listener);
    }

    /** One {@link SolverListener#onPropagatorProgress} event. */
    record Progress(ConstraintConsistency propagator, Map<Variable<?>, Domain<?>> narrowed) {}

    /** A listener recording every progress event, checking each map is unmodifiable as it arrives. */
    static SolverListener recording(java.util.List<Progress> events) {
        return new SolverListener() {
            @Override
            public void onPropagatorProgress(ConstraintConsistency propagator, Map<Variable<?>, Domain<?>> narrowed) {
                assertThatThrownBy(() -> narrowed.clear()).isInstanceOf(UnsupportedOperationException.class);
                events.add(new Progress(propagator, narrowed));
            }
        };
    }

    /**
     * Two propagators: one narrows {@code x} to 1..2 every time it runs (a new problem each time,
     * the second with the same domains), the other never narrows anything. {@code y} is never
     * touched, so a progress event that carried it would be reporting the whole problem.
     */
    static FixpointPropagation narrowingX(Variable<Integer> x) {
        ConstraintConsistency narrowing = csp -> java.util.Optional.of(
                csp.withDomains(Map.of(x, IntRangeDomain.of(1, 2))));
        ConstraintConsistency idle = java.util.Optional::of;
        return FixpointPropagation.builder().propagators(java.util.List.of(narrowing, idle)).build();
    }

    @Test
    void applyFixpoint_reportsOnlyTheVariablesAPropagatorNarrowed_withTheirNewDomains() {
        Variable<Integer> x = F.create("progressx");
        Variable<Integer> y = F.create("progressy");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 5)).variableDomain(y, IntRangeDomain.of(1, 5)).build();
        var propagation = narrowingX(x);
        var events = new java.util.ArrayList<Progress>();

        propagation.applyFixpoint(csp, null, recording(events), new Statistics(), new Cancellation());

        assertThat(events).containsExactly(
                new Progress(propagation.getPropagators().get(0), Map.of(x, IntRangeDomain.of(1, 2))));
    }

    @Test
    void applyFixpointWithReason_reportsOnlyTheVariablesAPropagatorNarrowed_withTheirNewDomains() {
        Variable<Integer> x = F.create("reasonprogressx");
        Variable<Integer> y = F.create("reasonprogressy");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 5)).variableDomain(y, IntRangeDomain.of(1, 5)).build();
        var propagation = narrowingX(x);
        var events = new java.util.ArrayList<Progress>();

        propagation.applyFixpointWithReason(csp, null, recording(events), new Statistics(), new Cancellation());

        assertThat(events).containsExactly(
                new Progress(propagation.getPropagators().get(0), Map.of(x, IntRangeDomain.of(1, 2))));
    }

    @Test
    void applyFixpoint_cancelledBetweenPropagators_throwsWithoutBuildingTheFinalProblem() {
        // Cancelled by the first propagator's own narrowing, so the loop is already running when
        // it notices -- the in-place path, which has no current problem to hand checkCancelled
        // and has to build one from the updates so far.
        Variable<Integer> x = F.create("midcancelx");
        var csp = ConstraintSatisfactionProblem.builder().variableDomain(x, IntRangeDomain.of(1, 5)).build();
        var cancellation = new Cancellation();
        var statistics = new Statistics();
        ConstraintConsistency cancelsWhileNarrowing = problem -> {
            cancellation.cancel();
            return java.util.Optional.of(problem.withDomain(x, IntRangeDomain.of(1, 2)));
        };
        var propagation = FixpointPropagation.builder()
                .propagators(java.util.List.of(cancelsWhileNarrowing))
                .build();

        assertThatThrownBy(() -> propagation.applyFixpoint(csp, null, SolverListener.NONE, statistics, cancellation))
                .isInstanceOf(SolverCancelledException.class)
                .extracting(e -> ((SolverCancelledException) e).getStatistics())
                .isSameAs(statistics);
    }

    @Test
    void applyFixpoint_reachesTheSameDomainsWhetherOrNotAnythingIsObserving() {
        // A listener switches to the per-propagator loop; the in-place loop must agree with it.
        Variable<Integer> a = F.create("eqa"), b = F.create("eqb"), c = F.create("eqc");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 5))
                .variableDomain(b, IntRangeDomain.of(0, 5))
                .variableDomain(c, IntRangeDomain.of(0, 5))
                .offsetConstraint(a, 1, io.github.rcrida.jcsp.constraints.Operator.LEQ, b)
                .offsetConstraint(b, 1, io.github.rcrida.jcsp.constraints.Operator.LEQ, c)
                .build();

        var inPlace = FixpointPropagation.FULL.applyFixpoint(csp, null, SolverListener.NONE, new Statistics(), Cancellation.NEVER);
        var observed = FixpointPropagation.FULL.applyFixpoint(csp, null, new SolverListener() {}, new Statistics(), Cancellation.NEVER);

        assertThat(inPlace).isPresent();
        assertThat(inPlace.get().getDomain(a)).isEqualTo(IntRangeDomain.of(0, 3));
        assertThat(inPlace.get().getDomain(c)).isEqualTo(IntRangeDomain.of(2, 5));
        assertThat(inPlace.get().getVariableDomains()).isEqualTo(observed.orElseThrow().getVariableDomains());
    }

    @Test
    void applyFixpoint_startsFromTheInitialUpdatesWithoutBuildingAProblemForThem() {
        // a + 1 <= b with the caller having just narrowed a to {3}: b must follow to {4, 5}. Both
        // loops start from the updates, the in-place one folding them into its own map.
        Variable<Integer> a = F.create("initua"), b = F.create("initub");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 5))
                .variableDomain(b, IntRangeDomain.of(0, 5))
                .offsetConstraint(a, 1, io.github.rcrida.jcsp.constraints.Operator.LEQ, b)
                .build();
        Map<Variable<?>, Domain<?>> updates = Map.of(a, IntRangeDomain.of(3, 3));

        var inPlace = FixpointPropagation.FULL.applyFixpoint(csp, updates, Set.of(a),
                SolverListener.NONE, new Statistics(), Cancellation.NEVER);
        var observed = FixpointPropagation.FULL.applyFixpoint(csp, updates, Set.of(a),
                new SolverListener() {}, new Statistics(), Cancellation.NEVER);

        for (var result : java.util.List.of(inPlace, observed)) {
            assertThat(result).isPresent();
            assertThat(result.get().getDomain(a).singleValue()).contains(3);
            assertThat(result.get().getDomain(b)).isEqualTo(IntRangeDomain.of(4, 5));
        }
        assertThat(csp.getDomain(a)).isEqualTo(IntRangeDomain.of(0, 5));
    }

    @Test
    void propagatorThatDoesNotConvergeInternally_isRewokenByItsOwnNarrowing() {
        // FixpointPropagation's wake skips re-queueing the propagator that caused a change only when that
        // propagator converges internally; one that does not must be woken by its own narrowing.
        // NogoodFixpointConsistency is the only such propagator, so this branch is reachable only
        // when nogoods are in play -- which stopped being the default when nogood learning did.
        Variable<Integer> x = F.create("wlx");
        Variable<Integer> y = F.create("wly");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(x, y)
                // Unit nogood: forbids x=1 outright, so the nogood propagator itself narrows x to
                // {2}, which must then wake the arc consistency that pins y to 1.
                .nogood(GroundNogoodConstraint.of(Map.of(x, 1)))
                .build();

        var result = FixpointPropagation.FULL.applyFixpoint(csp, null,
                SolverListener.NONE, new Statistics(), Cancellation.NEVER);

        assertThat(result).isPresent();
        assertThat(result.get().getDomain(x).singleValue()).contains(2);
        assertThat(result.get().getDomain(y).singleValue()).contains(1);
    }
}
