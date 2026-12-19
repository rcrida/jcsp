package io.github.rcrida.jcsp.solver;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.AllDiffConstraint;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.RangeNogoodConstraint;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Direct tests of {@code Solver.Factory.FULL_PROPAGATION_INFERENCE}'s {@code applyWithReason}
 * override -- the single-pass propagate-and-explain combination that replaced the deleted
 * {@code MacAndFixpointConflictExplainer}/{@code ConflictExplainer} pair (2026-07-18): explaining a
 * conflict is now this {@code Inference}'s own job, not a second strategy object's, so the reason
 * is derived inline rather than by a separate, from-scratch re-derivation.
 */
class FullPropagationInferenceTest {

    final Variable.Factory F = new Variable.Factory();

    @Test
    void applyWithReason_macWipesSingletonNeighbour_citesBothValuesDirectly() {
        // y's only possible value is 1, but notEquals(x,y) forbids y=1 once x=1. MAC assigns x=1
        // (singleton via ObjectSingletonDomain): the notEquals arc wipes y's domain entirely -- and since
        // y was already singleton ({1}) before the wipeout, AC3's allSingletonReason cites both
        // values directly. Unlike the old MacAndFixpointConflictExplainer (which never attempted
        // this and always fell back to the raw assignment on a MAC failure), this is a genuine
        // improvement that falls out of routing the MAC failure through AC3#applyQueueWithReason
        // instead of a bare Optional.empty().
        Variable<Integer> x = F.create("x"), y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y)
                .build();
        var assignment = Assignment.of(Map.of(x, 1));
        ConsistencyResult result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(csp, x, assignment);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(GroundNogoodConstraint.of(Map.of(x, 1, y, 1)));
    }

    @Test
    void applyWithReason_macWipesNonSingletonNeighbour_fallsBackToAssignment() {
        // A constraint that's unsatisfiable for every pair empties y's domain (size 3) in one AC3
        // pass without y ever having been singleton -- allSingletonReason can't cite a value for a
        // non-singleton side, so AC3 reports no reason, and applyWithReason falls back to the full
        // assignment (matching Inference#applyWithReason's own default fallback).
        Variable<Integer> x = F.create("x"), y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(10, 12))
                .biPredicateConstraint(x, y, (a, b) -> false)
                .build();
        var assignment = Assignment.of(Map.of(x, 1));
        ConsistencyResult result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(csp, x, assignment);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(GroundNogoodConstraint.of(assignment));
    }

    @Test
    void applyWithReason_macSucceedsButAllDiffHallViolation_producesRangeNogoodOverViolatingVariables() {
        // x=3 causes notEquals(x,a/b/c) to narrow a,b,c from {1,2,3} to {1,2}.
        // With a=b=c={1,2} after MAC, pairwise AC3 finds every value supported (e.g. a=1
        // is supported by b=2) so AC3 does NOT detect the infeasibility. AllDiff GAC detects
        // the Hall violation (3 variables confined to 2 values) via propagate(), and its own
        // explainInfeasible finds the same Hall-violating subset -- but a,b,c are not all
        // singleton here, so allSingletonReason yields no ground reason (tier 1 empty). Tier 2
        // (FixpointConsistency's generic current-bounds fallback) then fires: AllDiffConstraint's
        // propagate() already reported infeasible given exactly a,b,c's current {1,2} domains, so
        // citing those bounds as a RangeNogoodConstraint is sound -- and strictly better than the
        // assignment-wide fallback, since it excludes x (irrelevant to AllDiff) and generalises
        // over the whole {1,2} range rather than one exact value.
        Variable<Integer> x = F.create("x");
        Variable<Integer> a = F.create("a"), b = F.create("b"), c = F.create("c");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(3, 4))
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .variableDomain(c, IntRangeDomain.of(1, 3))
                .notEqualsConstraint(x, a)
                .notEqualsConstraint(x, b)
                .notEqualsConstraint(x, c)
                .allDiffConstraint(Set.of(a, b, c))
                .build();
        var assignment = Assignment.of(Map.of(x, 3));
        ConsistencyResult result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(csp, x, assignment);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(RangeNogoodConstraint.of(Map.of(
                a, IntervalDomain.of(1.0, 2.0), b, IntervalDomain.of(1.0, 2.0), c, IntervalDomain.of(1.0, 2.0))));
    }

    @Test
    void applyWithReason_fixpointFindsReason_returnsReasonInsteadOfAssignment() {
        // x=1 forces s1=5 via the binary offsetConstraint (resolved by MAC itself, since
        // BinaryOffsetConstraint is a binary arc); s1 is therefore a genuine, traceable consequence
        // of x's own assignment -- required since FixpointPropagation#applyFixpoint's documented
        // contract for a search-node call is that its input is "exactly the parent's
        // already-converged CSP", so a constraint whose variables were never touched by MAC (or an
        // earlier fixpoint round) is presumed already-checked-and-feasible and may legitimately be
        // skipped by FixpointConsistency's own per-object dirty tracking -- an *unrelated*,
        // already-infeasible constraint (the shape this test used before) would violate that
        // precondition rather than exercise the fixpoint. sumConstraint(s1+s2<=3) is an n-ary
        // constraint outside MAC's own binary-arc-consistency scope, so only the wider fixpoint (not
        // MAC) detects it: s1=[5,5] is pinned singleton but s2=[0,3] is not, so SumBoundConstraint's
        // own explainInfeasible declines a ground reason and FixpointConsistency's generic fallback,
        // RangeNogoodConstraint#fromCurrentBounds over the whole constraint's variable set, supplies
        // the reason instead of falling back all the way to the full assignment.
        Variable<Integer> x = F.create("x"), s1 = F.create("s1"), s2 = F.create("s2");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(s1, IntRangeDomain.of(1, 10))
                .variableDomain(s2, IntRangeDomain.of(0, 3))
                .offsetConstraint(x, 4, Operator.EQ, s1) // x + 4 = s1
                .sumConstraint(Set.of(s1, s2), Operator.LEQ, 3)
                .build();
        var assignment = Assignment.of(Map.of(x, 1));
        ConsistencyResult result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(csp, x, assignment);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(RangeNogoodConstraint.of(
                Map.of(s1, IntervalDomain.of(5, 5), s2, IntervalDomain.of(0, 3))));
        assertThat(result.reason()).isNotEqualTo(GroundNogoodConstraint.of(assignment));
    }

    @Test
    void applyWithReason_feasible_returnsNarrowedProblem() {
        Variable<Integer> x = F.create("x"), y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(x, y)
                .build();
        var assignment = Assignment.of(Map.of(x, 1));
        ConsistencyResult result = Solver.Factory.FULL_PROPAGATION_INFERENCE.applyWithReason(csp, x, assignment);
        assertThat(result.isInfeasible()).isFalse();
        assertThat(result.problem()).isEqualTo(
                Solver.Factory.FULL_PROPAGATION_INFERENCE.apply(csp, x, assignment).orElseThrow());
    }

    @Test
    void aFailureNamesTheConstraintThatFailed_whereverItIsDetected() {
        // MAC: x != y empties y. Fixpoint, scheduled constraint: AllDiff's Hall violation. Fixpoint,
        // AC3 after another pass: the sum fixes s to 2, then s != t empties t.
        Variable<Integer> x = F.create("x"), y = F.create("y");
        var mac = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2)).variableDomain(y, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(x, y).build();
        assertNamesCulprit(mac, x, Assignment.of(Map.of(x, 1)), mac.getConstraints().iterator().next());

        Variable<Integer> a = F.create("a"), b = F.create("b"), c = F.create("c"), w = F.create("w");
        var hall = ConstraintSatisfactionProblem.builder()
                .variableDomain(w, IntRangeDomain.of(3, 4))
                .variableDomain(a, IntRangeDomain.of(1, 3)).variableDomain(b, IntRangeDomain.of(1, 3))
                .variableDomain(c, IntRangeDomain.of(1, 3))
                .notEqualsConstraint(w, a).notEqualsConstraint(w, b).notEqualsConstraint(w, c)
                .allDiffConstraint(Set.of(a, b, c)).build();
        assertNamesCulprit(hall, w, Assignment.of(Map.of(w, 3)), only(hall, AllDiffConstraint.class));

        Variable<Integer> v = F.create("v"), s = F.create("s"), t = F.create("t");
        var arc = ConstraintSatisfactionProblem.builder()
                .variableDomain(v, IntRangeDomain.of(1, 2)).variableDomain(s, IntRangeDomain.of(0, 3))
                .variableDomain(t, IntRangeDomain.of(2, 2))
                .sumConstraint(Set.of(v, s), Operator.EQ, 3)
                .notEqualsConstraint(s, t).build();
        assertNamesCulprit(arc, v, Assignment.of(Map.of(v, 1)),
                arc.getConstraints().stream().filter(k -> k.getVariables().contains(t)).findFirst().orElseThrow());
    }

    private static void assertNamesCulprit(ConstraintSatisfactionProblem csp, Variable<?> variable, Assignment assignment,
                                           Constraint culprit) {
        var inference = Solver.Factory.FULL_PROPAGATION_INFERENCE;
        ConsistencyResult withCulprit = inference.applyWithCulprit(csp, variable, assignment, Set.of());
        assertThat(withCulprit.isInfeasible()).isTrue();
        assertThat(withCulprit.reason()).isNull();
        assertThat(withCulprit.culprit().constraint()).isSameAs(culprit);
        for (Variable<?> inScope : culprit.getVariables()) {
            assertThat(withCulprit.culprit().domains().get(inScope)).as("the domains it failed on").isNotNull();
        }
        ConsistencyResult withReason = inference.applyWithReason(csp, variable, assignment);
        assertThat(withReason.reason()).isNotNull();
        assertThat(withReason.culprit().constraint()).isSameAs(culprit);
        assertThat(inference.apply(csp, variable, assignment)).isEmpty();
    }

    private static Constraint only(ConstraintSatisfactionProblem csp, Class<?> type) {
        return csp.getConstraints().stream().filter(type::isInstance).findFirst().orElseThrow();
    }
}
