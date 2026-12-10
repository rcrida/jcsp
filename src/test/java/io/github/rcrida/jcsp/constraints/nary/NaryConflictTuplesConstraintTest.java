package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class NaryConflictTuplesConstraintTest {
    final Variable.Factory F = new Variable.Factory();

    Variable<Integer> x = F.create("x_conflict");
    Variable<Integer> y = F.create("y_conflict");

    // x,y in {0,1,2}: forbid the diagonal (0,0), (1,1), (2,2) -- an all-different-like restriction.
    Assignment c1 = Assignment.of(Map.of(x, 0, y, 0));
    Assignment c2 = Assignment.of(Map.of(x, 1, y, 1));
    Assignment c3 = Assignment.of(Map.of(x, 2, y, 2));

    NaryConflictTuplesConstraint constraint;

    @BeforeEach
    void setUp() {
        constraint = NaryConflictTuplesConstraint.of(Set.of(c1, c2, c3));
    }

    // --- isSatisfiedBy ---

    @Test void listedConflict_notSatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 0, y, 0)))).isFalse();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1, y, 1)))).isFalse();
    }

    @Test void unlistedCombination_satisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 0, y, 1)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 2, y, 0)))).isTrue();
    }

    @Test void partialAssignment_optimisticallySatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 0)))).isTrue();
    }

    // --- of() validation ---

    @Test void of_keepsConflictsGivenAsAssignmentsWithoutTheirSolveState() {
        assertThat(constraint.getConflicts())
                .containsExactlyInAnyOrder(c1, c2, c3)
                .noneMatch(Assignment.class::isInstance);
    }

    @Test void of_mismatchedVariableSets_asserts() {
        var other = Assignment.of(Map.of(x, 1)); // missing y
        assertThatThrownBy(() -> NaryConflictTuplesConstraint.of(Set.of(c1, other)))
                .isInstanceOf(AssertionError.class);
    }

    @Test void of_emptyConflicts_asserts() {
        assertThatThrownBy(() -> NaryConflictTuplesConstraint.of(Set.of()))
                .isInstanceOf(AssertionError.class);
    }

    // --- toString / getRelation ---

    @Test void testToString_rendersNotIn() {
        assertThat(constraint.toString()).contains("NOT IN").contains("(0, 0)").contains("(1, 1)").contains("(2, 2)");
    }

    // --- propagate(): the pigeonhole counting argument ---

    @Test void propagate_valueFullyCoveredByConflicts_pruned() {
        // y restricted to {0}: x=0 is the only value whose sole remaining completion (y=0) is
        // listed as a conflict -- the live-conflict count for x=0 (1) equals the other-domain
        // product (|{0}| = 1), so x=0 is pruned. x=1,2 still have y=0 as a valid (non-conflicting)
        // completion, so they survive.
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 2), y, IntRangeDomain.of(0, 0));
        var result = constraint.propagate(domains).orElseThrow();
        assertThat(result.get(x)).isEqualTo(IntRangeDomain.of(1, 2));
    }

    @Test void propagate_noLiveConflicts_noChange() {
        // x restricted to {1,2}: none of the three listed conflicts (0,0),(1,1),(2,2) has an
        // x-value still present in x's domain and a y-value still present in y's domain
        // simultaneously for every listed conflict -- specifically (0,0) is dead outright (x=0 no
        // longer in domain), (1,1) and (2,2) are each dead too once y is pinned away from their
        // own value, leaving zero live conflicts and nothing to prune.
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(1, 2), y, IntRangeDomain.of(0, 0));
        var result = constraint.propagate(domains).orElseThrow();
        assertThat(result).isEmpty();
    }

    @Test void propagate_noValueFullyCovered_noChange() {
        // Every value of x still has at least one non-conflicting completion in y in {0,1,2}.
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 2), y, IntRangeDomain.of(0, 2));
        var result = constraint.propagate(domains).orElseThrow();
        assertThat(result).isEmpty();
    }

    @Test void propagate_everyValuePruned_infeasible() {
        // x,y both pinned to {0}: the only possible combination is the listed conflict (0,0), so
        // x=0's live-conflict count (1) equals the other-domain product (1) -- x is pruned to
        // empty, which propagate reports as infeasible.
        var c = NaryConflictTuplesConstraint.of(Set.of(c1)); // just (0,0)
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 0), y, IntRangeDomain.of(0, 0));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test void propagate_wideDomainFarExceedsConflictCount_earlyExitSkipsVariable() {
        // A single conflict can never fully cover a wide domain -- the early-exit short-circuit
        // (otherDomainProduct capped against conflicts.size()) means this variable is skipped
        // entirely without finishing the (otherwise huge) product computation.
        var c = NaryConflictTuplesConstraint.of(Set.of(c1));
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 999), y, IntRangeDomain.of(0, 999));
        var result = c.propagate(domains).orElseThrow();
        assertThat(result).isEmpty();
    }

    @Test void propagate_valueInNoConflictAtAll_survivesWithoutCounting() {
        // x in {0,1,2}, y in {0,1}, conflicts (0,0) and (0,1): only x=0 appears in the table at all.
        // x's product gate passes (|D(y)| = 2, not greater than the 2 live conflicts), so every x
        // value is examined -- x=0 is fully covered and pruned, while x=1 and x=2 appear in no
        // conflict and are kept without any counting at all.
        var c = NaryConflictTuplesConstraint.of(Set.of(
                Assignment.of(Map.of(x, 0, y, 0)),
                Assignment.of(Map.of(x, 0, y, 1))));
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 2), y, IntRangeDomain.of(0, 1));
        var result = c.propagate(domains).orElseThrow();
        assertThat(result.get(x)).isEqualTo(IntRangeDomain.of(1, 2));
        assertThat(result).doesNotContainKey(y); // y's own gate fails: |D(x)| = 3 > 2 live conflicts
    }

    @Test void propagate_repeatedCalls_reuseTheSameIndex() {
        // The inverted index is built once per constraint instance and reused thereafter; a second
        // call against different domains must read the cached index and still propagate correctly.
        var pinned = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 2), y, IntRangeDomain.of(0, 0));
        assertThat(constraint.propagate(pinned).orElseThrow().get(x)).isEqualTo(IntRangeDomain.of(1, 2));
        var open = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 2), y, IntRangeDomain.of(0, 2));
        assertThat(constraint.propagate(open).orElseThrow()).isEmpty();
        assertThat(constraint.propagate(pinned).orElseThrow().get(x)).isEqualTo(IntRangeDomain.of(1, 2));
    }

    // --- explainInfeasible() ---

    @Test void explainInfeasible_allSingleton_returnsFullReason() {
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(0, 0), y, IntRangeDomain.of(0, 0));
        assertThat(constraint.explainInfeasible(domains)).contains(RangeNogoodConstraint.of(Map.of(
                x, IntervalDomain.of(0, 0), y, IntervalDomain.of(0, 0))));
    }

    @Test void explainInfeasible_gappedNonSingletonDomain_fallsThroughToEmpty() {
        var c = NaryConflictTuplesConstraint.of(Set.of(c1));
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, NumericDiscreteDomain.of(0, 5), y, IntRangeDomain.of(0, 0));
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    // --- ConstraintSatisfactionProblem builder wiring ---

    @Test void solver_excludesOnlyListedConflicts() {
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 2))
                .variableDomain(y, IntRangeDomain.of(0, 2))
                .conflictTuplesConstraint(Set.of(c1, c2, c3))
                .build();
        var solutions = Solver.Factory.INSTANCE.createSolver(csp).getSolutions().toList();
        assertThat(solutions).hasSize(6); // 9 combinations minus the 3-element diagonal
        for (var s : solutions) {
            assertThat(s.getValue(x)).isNotEqualTo(s.getValue(y));
        }
    }

    @Test
    void propagate_randomTablesOverSeveralWords_keepExactlyTheValuesWithAnAllowedCompletion() {
        // 125 combinations over three variables in 0..4, of which 70-100 are forbidden: two words.
        Random random = new Random(11);
        Variable<Integer> x = F.create("rx"), y = F.create("ry"), z = F.create("rz");
        List<Variable<Integer>> vars = List.of(x, y, z);
        for (int trial = 0; trial < 300; trial++) {
            Set<Valuation> conflicts = new HashSet<>();
            int wanted = 70 + random.nextInt(31);
            while (conflicts.size() < wanted) {
                conflicts.add(Assignment.of(Map.of(x, random.nextInt(5), y, random.nextInt(5), z, random.nextInt(5))));
            }
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (var v : vars) {
                List<Integer> values = new ArrayList<>();
                for (int value = 0; value < 5; value++) if (random.nextInt(4) > 0) values.add(value);
                if (values.isEmpty()) values.add(random.nextInt(5));
                domains.put(v, NumericDiscreteDomain.of(values.toArray(Integer[]::new)));
            }

            List<Set<Integer>> supported = List.of(new HashSet<>(), new HashSet<>(), new HashSet<>());
            for (Object a : ((DiscreteDomain<?>) domains.get(x)).toList()) {
                for (Object b : ((DiscreteDomain<?>) domains.get(y)).toList()) {
                    for (Object c : ((DiscreteDomain<?>) domains.get(z)).toList()) {
                        if (conflicts.contains(Assignment.of(Map.of(x, (Integer) a, y, (Integer) b, z, (Integer) c)))) continue;
                        supported.get(0).add((Integer) a);
                        supported.get(1).add((Integer) b);
                        supported.get(2).add((Integer) c);
                    }
                }
            }
            var result = NaryConflictTuplesConstraint.of(conflicts).propagate(domains);

            if (supported.get(0).isEmpty()) {
                assertThat(result).as("trial %d", trial).isEmpty();
                continue;
            }
            assertThat(result).as("trial %d", trial).isPresent();
            for (int i = 0; i < vars.size(); i++) {
                var narrowed = (DiscreteDomain<?>) result.get().getOrDefault(vars.get(i), domains.get(vars.get(i)));
                assertThat(Set.copyOf(narrowed.toList())).as("trial %d variable %d", trial, i).isEqualTo(supported.get(i));
            }
        }
    }
}
