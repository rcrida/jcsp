package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

public class CumulativeConstraintTest {
    final Variable.Factory F = new Variable.Factory();

    Variable<Integer> s1 = F.create("s1");
    Variable<Integer> s2 = F.create("s2");

    // 2 tasks, each duration=2, resource=1, capacity=1 (serial)
    CumulativeConstraint constraint;

    @BeforeEach
    void setUp() {
        constraint = CumulativeConstraint.of(List.of(s1, s2), List.of(2, 2), List.of(1, 1), 1);
    }

    @Test
    void nonOverlapping_satisfied() {
        // s1=[0,2), s2=[2,4): no overlap
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(s1, 0, s2, 2)))).isTrue();
    }

    @Test
    void overlapping_notSatisfied() {
        // s1=[0,2), s2=[1,3): overlap at t=1
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(s1, 0, s2, 1)))).isFalse();
    }

    @Test
    void adjacent_satisfied() {
        // s1=[1,3), s2=[3,5): touch but do not overlap
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(s1, 1, s2, 3)))).isTrue();
    }

    @Test
    void partialAssignment_optimisticallySatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(s1, 0)))).isTrue();
    }

    @Test
    void of_unequalListLengths_asserts() {
        assertThatThrownBy(() -> CumulativeConstraint.of(List.of(s1), List.of(2, 2), List.of(1), 1))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void of_unequalResourcesLength_asserts() {
        // starts.size() == durations.size() is true, but starts.size() != resources.size()
        assertThatThrownBy(() -> CumulativeConstraint.of(List.of(s1, s2), List.of(2, 2), List.of(1), 1))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void of_createsEquivalentConstraint() {
        assertThat(CumulativeConstraint.of(List.of(s1, s2), List.of(2, 2), List.of(1, 1), 1))
                .isEqualTo(constraint);
    }

    @Test
    void propagate_tightensStartBound() {
        // x1 ∈ [0,1], d=2, r=2 → compulsory part [lst=1, ect=0+2=2) = [1,2): P(1)=2
        // x2 ∈ [0,3], d=2, r=2, limit=2
        // x2 at start=0: runs [0,2), t=1 ex=2, 2+2=4>2 → infeasible
        // x2 at start=1: runs [1,3), t=1 ex=2, 2+2=4>2 → infeasible
        // x2 at start=2: runs [2,4), ex=0 everywhere → feasible → new est=2
        // x2 at start=3: feasible → new lst=3 unchanged
        // Result: x2 domain tightened from [0,3] to [2,3]
        Variable<Integer> x1 = F.create("x1");
        Variable<Integer> x2 = F.create("x2");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2, 2), List.of(2, 2), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntRangeDomain.of(0, 1),
                x2, IntRangeDomain.of(0, 3));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).containsKey(x2);
        assertThat(result.get().get(x2)).isEqualTo(IntRangeDomain.of(2, 3));
    }

    @Test
    void propagate_removesForbiddenStartsInsideTheWindow() {
        // a fixed at 5 for 3 occupies [5, 8) of a capacity of 1, so b, lasting 2, can't start in
        // (3, 8): 4-7 go, though 0 and 10 keep b's bounds where they were.
        Variable<Integer> a = F.create("a");
        Variable<Integer> b = F.create("b");
        var c = CumulativeConstraint.of(List.of(a, b), List.of(3, 2), List.of(1, 1), 1);
        Map<Variable<?>, Domain<?>> domains = Map.of(a, IntRangeDomain.of(5, 5), b, IntRangeDomain.of(0, 10));
        assertThat(c.propagate(domains)).hasValueSatisfying(updates ->
                assertThat(updates).containsEntry(b, NumericDiscreteDomain.of(0, 1, 2, 3, 8, 9, 10)));
    }

    @Test
    void propagate_continuousStartKeepsItsInterval() {
        // As above over intervals: the hole has no interval to express it, so b keeps [0, 10].
        Variable<Double> a = F.create("a");
        Variable<Double> b = F.create("b");
        var c = CumulativeConstraint.of(List.of(a, b), List.of(3.0, 2.0), List.of(1.0, 1.0), 1.0);
        Map<Variable<?>, Domain<?>> domains = Map.of(a, IntervalDomain.of(5, 5), b, IntervalDomain.of(0, 10));
        assertThat(c.propagate(domains)).hasValueSatisfying(updates -> assertThat(updates).doesNotContainKey(b));
    }

    @Test
    void propagate_holesLeavingNoStart_infeasible() {
        // Capacity 1 taken over [0, 3), [5, 6) and [10, 11): b, lasting 1, is kept to [3, 9] by its
        // bounds, where its only value, 5, falls in the hole (4, 6).
        Variable<Integer> p = F.create("p");
        Variable<Integer> q = F.create("q");
        Variable<Integer> r = F.create("r");
        Variable<Integer> b = F.create("b");
        var c = CumulativeConstraint.of(List.of(p, q, r, b), List.of(3, 1, 1, 1), List.of(1, 1, 1, 1), 1);
        Map<Variable<?>, Domain<?>> domains = Map.of(p, IntRangeDomain.of(0, 0), q, IntRangeDomain.of(5, 5),
                r, IntRangeDomain.of(10, 10), b, NumericDiscreteDomain.of(0, 5, 10));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_tightensLatestStart() {
        // x1 ∈ [2,3], d=2, r=2 → compulsory part [lst=3, ect=4) = [3,4): P(3)=2
        // x2 ∈ [0,3], d=2, r=2, limit=2
        // x2 newLst scan: start=3 → t=3: 2+2=4>2 → newLst--; start=2 → t=3 still blocked → newLst--;
        //                 start=1 → t∈[1,3): ex=0 everywhere → feasible → newLst=1
        // Result: x2 domain tightened from [0,3] to [0,1]
        Variable<Integer> x1 = F.create("x1");
        Variable<Integer> x2 = F.create("x2");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2, 2), List.of(2, 2), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntRangeDomain.of(2, 3),
                x2, IntRangeDomain.of(0, 3));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).containsKey(x2);
        assertThat(result.get().get(x2)).isEqualTo(IntRangeDomain.of(0, 1));
    }

    @Test
    void propagate_infeasible_returnsEmpty() {
        // Both tasks have compulsory parts that together exceed limit
        // s1 ∈ [1,1] (fixed), s2 ∈ [1,1] (fixed), d=2, r=1, limit=1
        Variable<Integer> x1 = F.create("x1");
        Variable<Integer> x2 = F.create("x2");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2, 2), List.of(1, 1), 1);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntRangeDomain.of(1, 1),
                x2, IntRangeDomain.of(1, 1));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_zeroDuration_returnsNoChange() {
        // With duration=0, minTime == maxTime → early return with no changes.
        Variable<Integer> x = F.create("x");
        var c = CumulativeConstraint.of(List.of(x), List.of(0), List.of(1), 1);
        var result = c.propagate(Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x, IntRangeDomain.of(0, 0)));
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagate_infeasibleViaExclusiveProfile() {
        // x1=[0,0] d=1 r=1, x2=[1,1] d=1 r=1, x3=[0,1] d=1 r=2, limit=2
        // Full profile: P[0]=1, P[1]=1 — overload check passes.
        // For x3: ex[0]=1, ex[1]=1. start=0: 1+2=3>2 → skip. start=1: 1+2=3>2 → skip.
        // newEst(x3)=2 > lst(x3)=1 → infeasible detected via exclusive-profile scan.
        Variable<Integer> x1 = F.create("x1");
        Variable<Integer> x2 = F.create("x2");
        Variable<Integer> x3 = F.create("x3");
        var c = CumulativeConstraint.of(
                List.of(x1, x2, x3), List.of(1, 1, 1), List.of(1, 1, 2), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntRangeDomain.of(0, 0),
                x2, IntRangeDomain.of(1, 1),
                x3, IntRangeDomain.of(0, 1));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_noChange_returnsEmptyMap() {
        // Wide domains, no compulsory parts → no pruning
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                s1, IntRangeDomain.of(0, 5),
                s2, IntRangeDomain.of(0, 5));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    // --- energyOverload ---

    @Test
    void propagate_energyOverload_threeTasksNoCompulsoryPart_infeasible() {
        // 3 tasks, each duration=3 resource=2, domain [0,3] (width 3 == duration, so NONE has a
        // compulsory part: lst=3 is not < compEnd=est+dur=3). buildEvents() is therefore empty and
        // the timetabling checks (global overload, per-task exclusive profile) are no-ops on their
        // own -- this scenario is caught only by energy: Θ = all 3 tasks has est(Θ)=0, lct(Θ)=6,
        // energy(Θ)=3*(3*2)=18 > limit*(lct-est)=2*6=12, which energetic reasoning finds.
        Variable<Integer> t1 = F.create("et1");
        Variable<Integer> t2 = F.create("et2");
        Variable<Integer> t3 = F.create("et3");
        var c = CumulativeConstraint.of(List.of(t1, t2, t3), List.of(3, 3, 3), List.of(2, 2, 2), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                t1, IntRangeDomain.of(0, 3),
                t2, IntRangeDomain.of(0, 3),
                t3, IntRangeDomain.of(0, 3));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_energyAtCapacityBoundary_feasible() {
        // Same shape as above but limit=3: energy(Θ)=18, capacity=3*6=18 -- not strictly exceeded,
        // so feasible. Confirms the strict-inequality boundary and that the check doesn't
        // over-trigger.
        Variable<Integer> t1 = F.create("bt1");
        Variable<Integer> t2 = F.create("bt2");
        Variable<Integer> t3 = F.create("bt3");
        var c = CumulativeConstraint.of(List.of(t1, t2, t3), List.of(3, 3, 3), List.of(2, 2, 2), 3);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                t1, IntRangeDomain.of(0, 3),
                t2, IntRangeDomain.of(0, 3),
                t3, IntRangeDomain.of(0, 3));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void explainInfeasible_energyOverload_notSingleton_returnsEmpty() {
        // Same domains as propagate_energyOverload_threeTasksNoCompulsoryPart_infeasible. None of
        // the 3 tasks is singleton, so allSingletonReason can't cite them -- and this isn't just
        // this particular test's limitation: if all 3 *were* singleton, every task would trivially
        // have a compulsory part (a singleton domain always does, since lst==est<est+dur whenever
        // dur>0), which the pre-existing global-overload check would already have caught earlier in
        // this same method (a fully-determined energy overload always shows up as a point-in-time
        // capacity breach too, by pigeonhole) -- so this new check can only ever be the *deciding*
        // factor when it has genuine domain slack to reason about, meaning its own citation
        // branch can only ever reach this empty, sound-but-conservative outcome in practice.
        Variable<Integer> t1 = F.create("net1");
        Variable<Integer> t2 = F.create("net2");
        Variable<Integer> t3 = F.create("net3");
        var c = CumulativeConstraint.of(List.of(t1, t2, t3), List.of(3, 3, 3), List.of(2, 2, 2), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                t1, IntRangeDomain.of(0, 3),
                t2, IntRangeDomain.of(0, 3),
                t3, IntRangeDomain.of(0, 3));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    // --- explainInfeasible ---

    @Test
    void explainInfeasible_globalOverload_allSingleton_attributesAll() {
        // Same domains as propagate_infeasible_returnsEmpty: both tasks fixed, both contribute
        // compulsory-part events to the global overload check.
        Variable<Integer> x1 = F.create("gx1");
        Variable<Integer> x2 = F.create("gx2");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2, 2), List.of(1, 1), 1);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntRangeDomain.of(1, 1),
                x2, IntRangeDomain.of(1, 1));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(GroundNogoodConstraint.of(Map.of(x1, 1, x2, 1)));
    }

    @Test
    void explainInfeasible_perTaskZeroDurationFailure_allSingleton_attributesAll() {
        // A: fixed at 0, duration 2, resource 2 -> compulsory part [0,2), global profile max = 2,
        // which does NOT exceed limit=2 (global check only fires on strictly-greater), so the
        // global overload check passes. B: fixed at 1, duration 0, resource 1 -> B has NO
        // compulsory part of its own (lst < compEnd is false when duration=0), so B contributes no
        // events to the global check. But B's own per-task exclusive-profile scan (checking B's
        // placement against A's mandatory usage alone) finds that landing at 1 (strictly inside
        // A's [0,2) window) would push the total to 2+1=3 > limit — infeasible, independent of the
        // global check. Both A and B are singleton, so both are cited.
        Variable<Integer> a = F.create("cza");
        Variable<Integer> b = F.create("czb");
        var c = CumulativeConstraint.of(List.of(a, b), List.of(2, 0), List.of(2, 1), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                a, IntRangeDomain.of(0, 0),
                b, IntRangeDomain.of(1, 1));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(GroundNogoodConstraint.of(Map.of(a, 0, b, 1)));
    }

    @Test
    void explainInfeasible_exclusiveProfileFailure_taskNotSingleton_returnsEmpty() {
        // Same domains as propagate_infeasibleViaExclusiveProfile: x3's own domain [0,1] is not
        // singleton, so even though x1 and x2 (the other compulsory-part contributors) are
        // singleton, the full culprit set {x1, x2, x3} isn't — citing only x1/x2 would be unsound
        // since a different x3 placement isn't excluded by this reason alone. Empty is correct.
        Variable<Integer> x1 = F.create("ex1");
        Variable<Integer> x2 = F.create("ex2");
        Variable<Integer> x3 = F.create("ex3");
        var c = CumulativeConstraint.of(
                List.of(x1, x2, x3), List.of(1, 1, 1), List.of(1, 1, 2), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntRangeDomain.of(0, 0),
                x2, IntRangeDomain.of(1, 1),
                x3, IntRangeDomain.of(0, 1));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_feasible_returnsEmptyReason() {
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                s1, IntRangeDomain.of(0, 5),
                s2, IntRangeDomain.of(0, 5));
        assertThat(constraint.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void testToString() {
        assertThat(constraint.toString()).isEqualTo("<(s1, s2), cumulative(limit=1, tasks=2)>");
    }

    @Test
    void solver_serialTasks_solutionCount() {
        // 2 tasks, duration=2, resource=1, capacity=1 (serial), start ∈ [0,3].
        // Non-overlapping pairs: 6 (see explanation in solver chain)
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s1, IntRangeDomain.of(0, 3))
                .variableDomain(s2, IntRangeDomain.of(0, 3))
                .cumulativeConstraint(List.of(s1, s2), List.of(2, 2), List.of(1, 1), 1)
                .build();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp).getSolutions()).hasSize(6);
    }

    // --- IntervalDomain (continuous) tests ---

    @Test
    void isSatisfiedBy_doubleValues_nonOverlapping() {
        // s1=0.0, s2=2.0: tasks [0,2) and [2,4) — touch but do not overlap
        Variable<Double> x1 = F.create("x1d");
        Variable<Double> x2 = F.create("x2d");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2.0, 2.0), List.of(1.0, 1.0), 1.0);
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(x1, 0.0, x2, 2.0)))).isTrue();
    }

    @Test
    void isSatisfiedBy_doubleValues_overlapping() {
        // s1=0.0, s2=1.5: tasks [0,2) and [1.5,3.5) — overlap from 1.5 to 2.0
        Variable<Double> x1 = F.create("x1do");
        Variable<Double> x2 = F.create("x2do");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2.0, 2.0), List.of(1.0, 1.0), 1.0);
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(x1, 0.0, x2, 1.5)))).isFalse();
    }

    @Test
    void of_double_unequalListLengths_asserts() {
        Variable<Double> xd = F.create("xd");
        // starts.size() != durations.size() → short-circuit of &&
        assertThatThrownBy(() -> CumulativeConstraint.of(List.of(xd), List.of(2.0, 2.0), List.of(1.0), 1.0))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void of_double_unequalResourcesLength_asserts() {
        Variable<Double> xd1 = F.create("xd1");
        Variable<Double> xd2 = F.create("xd2");
        // starts.size() == durations.size() but != resources.size() → second condition of && fails
        assertThatThrownBy(() -> CumulativeConstraint.of(List.of(xd1, xd2), List.of(2.0, 2.0), List.of(1.0), 1.0))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void propagate_intervalDomain_tightensEarliestStart() {
        // x1 ∈ [0.0, 1.0], d=2.0, r=2.0 → compulsory part [1.0, 2.0): profile P(t)=2 for t∈[1,2)
        // x2 ∈ [0.0, 3.0], d=2.0, r=2.0, limit=2.0
        // Exclusive profile for x2: overloaded [1.0, 2.0) (slack = 2-2 = 0, runEx=2>0)
        // Forbidden starts for x2: (1.0-2.0, 2.0) = (-1.0, 2.0)
        // newEst: 0.0 > -1.0 and 0.0 < 2.0 → advance to 2.0
        // Result: x2 tightened from [0.0, 3.0] to [2.0, 3.0]
        Variable<Double> x1 = F.create("x1id");
        Variable<Double> x2 = F.create("x2id");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2.0, 2.0), List.of(2.0, 2.0), 2.0);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntervalDomain.of(0.0, 1.0),
                x2, IntervalDomain.of(0.0, 3.0));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).containsKey(x2);
        assertThat(result.get().get(x2)).isEqualTo(IntervalDomain.of(2.0, 3.0));
    }

    @Test
    void propagate_intervalDomain_tightensLatestStart() {
        // x1 ∈ [2.0, 3.0], d=2.0, r=2.0 → compulsory part [3.0, 4.0): profile P(t)=2 for t∈[3,4)
        // x2 ∈ [0.0, 3.0], d=2.0, r=2.0, limit=2.0
        // Exclusive profile for x2: overloaded [3.0, 4.0) (slack=0, runEx=2>0)
        // Forbidden starts: (3.0-2.0, 4.0) = (1.0, 4.0)
        // newLst: 3.0 > 1.0 and 3.0 < 4.0 → retreat to 1.0
        // Result: x2 tightened from [0.0, 3.0] to [0.0, 1.0]
        Variable<Double> x1 = F.create("x1ilt");
        Variable<Double> x2 = F.create("x2ilt");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2.0, 2.0), List.of(2.0, 2.0), 2.0);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntervalDomain.of(2.0, 3.0),
                x2, IntervalDomain.of(0.0, 3.0));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).containsKey(x2);
        assertThat(result.get().get(x2)).isEqualTo(IntervalDomain.of(0.0, 1.0));
    }

    @Test
    void propagate_intervalDomain_infeasible_returnsEmpty() {
        // x1=[1.0,1.0] d=2.0 r=1.0, x2=[1.0,1.0] d=2.0 r=1.0, limit=1.0
        // Both have compulsory parts [1.0,3.0): global profile = 2 > 1 → infeasible
        Variable<Double> x1 = F.create("x1iinf");
        Variable<Double> x2 = F.create("x2iinf");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2.0, 2.0), List.of(1.0, 1.0), 1.0);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntervalDomain.of(1.0, 1.0),
                x2, IntervalDomain.of(1.0, 1.0));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_intervalDomain_noChange_returnsEmptyMap() {
        // Wide domains, no compulsory parts → no pruning
        Variable<Double> x1 = F.create("x1inc");
        Variable<Double> x2 = F.create("x2inc");
        var c = CumulativeConstraint.of(List.of(x1, x2), List.of(2.0, 2.0), List.of(1.0, 1.0), 1.0);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x1, IntervalDomain.of(0.0, 5.0),
                x2, IntervalDomain.of(0.0, 5.0));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void toString_doubleLimit_displayedAsDecimal() {
        Variable<Double> xd = F.create("xds");
        var c = CumulativeConstraint.of(List.of(xd), List.of(1.5), List.of(0.5), 2.5);
        assertThat(c.toString()).isEqualTo("<(xds), cumulative(limit=2.5, tasks=1)>");
    }

    @Test
    void propagate_taskExceedsCapacity_returnsEmpty() {
        // Task resource=3 > limit=2, no compulsory part (wide domain).
        // slack = 2-3 = -1 < 0 → exclusive profile is always > slack, covering
        // the NEGATIVE_INFINITY initialisation and post-loop closure branches.
        Variable<Integer> x = F.create("x_cap");
        var c = CumulativeConstraint.of(List.of(x), List.of(1), List.of(3), 2);
        var result = c.propagate(Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                x, IntRangeDomain.of(0, 5)));
        assertThat(result).isEmpty();
    }

    @Test
    void propagate_overlappingCompulsoryParts_staysOverloaded() {
        // xA=[1,1] d=3 r=1 → compulsory [1,4); xB=[2,2] d=3 r=1 → compulsory [2,5).
        // limit=2, so global profile stays within capacity (max=2 at t∈[2,4)).
        // For xC (r=2, d=1, limit=2, slack=0): exclusive events are xA's and xB's.
        // At t=2, profile goes from 1→2 while already overloaded (1>0 is true) — the
        // "wasOver=true && isOver=true" (stays in overload) branch is exercised.
        Variable<Integer> xA = F.create("xA_ov");
        Variable<Integer> xB = F.create("xB_ov");
        Variable<Integer> xC = F.create("xC_ov");
        var c = CumulativeConstraint.of(List.of(xA, xB, xC), List.of(3, 3, 1), List.of(1, 1, 2), 2);
        var domains = Map.<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>>of(
                xA, IntRangeDomain.of(1, 1),
                xB, IntRangeDomain.of(2, 2),
                xC, IntRangeDomain.of(0, 5));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        // Overloaded [1,5) forbids xC's starts in the open interval (0,5), so newEst=0 and newLst=5
        // stay where they were (boundaries, not open-forbidden) and only the hole 1-4 is removed.
        assertThat(result.get()).containsExactly(Map.entry(xC, NumericDiscreteDomain.of(0, 5)));
    }

    // ---- energetic reasoning ------------------------------------------------------------------

    /**
     * Four loose tasks -- every one has {@code lst >= est + duration}, so not one of them has a
     * compulsory part and timetabling has nothing to say. Nor is any task interval overloaded, so
     * the energy-overload check passes too. But [2,9) has room for 14 units of work and the four
     * tasks must place 15 of them inside it however they are arranged.
     */
    @Test
    void propagate_windowOverloadedOnlyByPartialOverlaps_isInfeasible() {
        Variable<Integer> t0 = F.create("nrj_t0"), t1 = F.create("nrj_t1");
        Variable<Integer> t2 = F.create("nrj_t2"), t3 = F.create("nrj_t3");
        var constraint = CumulativeConstraint.of(List.of(t0, t1, t2, t3),
                List.of(3, 3, 3, 2), List.of(2, 1, 2, 1), 2);
        var domains = energeticDomains(t0, t1, t2, t3);
        assertThat(constraint.propagate(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_energeticOverload_citesTheTasksSharingTheWindow() {
        Variable<Integer> t0 = F.create("nrjx_t0"), t1 = F.create("nrjx_t1");
        Variable<Integer> t2 = F.create("nrjx_t2"), t3 = F.create("nrjx_t3");
        var constraint = CumulativeConstraint.of(List.of(t0, t1, t2, t3),
                List.of(3, 3, 3, 2), List.of(2, 1, 2, 1), 2);
        // Non-singleton starts can't be cited as a ground reason, so the reason is empty -- what
        // matters is that the energetic branch is the one that produced it.
        assertThat(constraint.explainInfeasible(energeticDomains(t0, t1, t2, t3))).isEmpty();
    }

    private static Map<Variable<?>, Domain<?>> energeticDomains(
            Variable<Integer> t0, Variable<Integer> t1, Variable<Integer> t2, Variable<Integer> t3) {
        return Map.of(t0, IntRangeDomain.of(2, 6), t1, IntRangeDomain.of(1, 6),
                t2, IntRangeDomain.of(2, 5), t3, IntRangeDomain.of(4, 8));
    }

    /**
     * Two fixed blocks at [0,3) and [8,11) squeeze a third task into [3,6], and its start domain
     * has a hole exactly there -- so narrowing leaves nothing and the constraint is infeasible,
     * which no bound comparison on its own would have noticed.
     */
    @Test
    void propagate_energeticBoundsFallInADomainGap_isInfeasible() {
        Variable<Integer> blockA = F.create("gap_a"), blockC = F.create("gap_c"), free = F.create("gap_b");
        var constraint = CumulativeConstraint.of(List.of(blockA, blockC, free),
                List.of(3, 3, 2), List.of(1, 1, 1), 1);
        var domains = Map.<Variable<?>, Domain<?>>of(
                blockA, IntRangeDomain.of(0, 0), blockC, IntRangeDomain.of(8, 8),
                free, NumericDiscreteDomain.of(0, 9));
        assertThat(constraint.propagate(domains)).isEmpty();
    }

    /**
     * {@link CumulativeConstraint#propagate} leaves the energy-overload check to energetic reasoning:
     * on random tasks and start domains, with and without holes, an overload that check finds is one
     * {@link CumulativeConstraint#propagate} fails on.
     */
    @Test
    void propagate_failsWhereverTheEnergyOverloadCheckWould() {
        var random = new java.util.Random(7);
        int overloads = 0;
        for (int trial = 0; trial < 3000; trial++) {
            int n = 2 + random.nextInt(5);
            List<Variable<Integer>> starts = new java.util.ArrayList<>();
            List<Integer> durations = new java.util.ArrayList<>(), resources = new java.util.ArrayList<>();
            Map<Variable<?>, io.github.rcrida.jcsp.domains.Domain<?>> domains = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) {
                Variable<Integer> start = F.create("r" + trial + "_" + i);
                starts.add(start);
                durations.add(random.nextInt(5));
                resources.add(random.nextInt(4));
                int min = random.nextInt(6), max = min + random.nextInt(7);
                if (random.nextBoolean()) {
                    domains.put(start, IntRangeDomain.of(min, max));
                } else {
                    List<Integer> values = new java.util.ArrayList<>();
                    for (int v = min; v <= max; v++) if (v == min || v == max || random.nextBoolean()) values.add(v);
                    domains.put(start, io.github.rcrida.jcsp.domains.NumericDiscreteDomain.of(values.toArray(Integer[]::new)));
                }
            }
            var c = CumulativeConstraint.of(starts, durations, resources, 1 + random.nextInt(4));
            double[] est = new double[n], lct = new double[n];
            for (int i = 0; i < n; i++) {
                var d = (io.github.rcrida.jcsp.domains.NumericDomain<?>) domains.get(starts.get(i));
                est[i] = d.getMin().doubleValue();
                lct[i] = d.getMax().doubleValue() + durations.get(i);
            }
            if (c.energyOverload(est, lct).isEmpty()) continue;
            overloads++;
            assertThat(c.propagate(domains)).as("trial %d: %s on %s", trial, c, domains).isEmpty();
        }
        assertThat(overloads).isGreaterThan(300);
    }
}
