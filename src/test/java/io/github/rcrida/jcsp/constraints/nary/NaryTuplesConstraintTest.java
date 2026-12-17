package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class NaryTuplesConstraintTest {
    final Variable.Factory F = new Variable.Factory();

    Variable<Integer> x = F.create("x");
    Variable<Integer> y = F.create("y");
    Variable<Integer> z = F.create("z");

    // cyclic permutations of (1, 2, 3)
    Assignment t1 = Assignment.of(Map.of(x, 1, y, 2, z, 3));
    Assignment t2 = Assignment.of(Map.of(x, 2, y, 3, z, 1));
    Assignment t3 = Assignment.of(Map.of(x, 3, y, 1, z, 2));

    NaryTuplesConstraint constraint;

    @BeforeEach
    void setUp() {
        constraint = NaryTuplesConstraint.of(Set.of(t1, t2, t3));
    }

    @Test
    void matchingTuple_satisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1, y, 2, z, 3)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 2, y, 3, z, 1)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 3, y, 1, z, 2)))).isTrue();
    }

    @Test
    void nonMatchingTuple_notSatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1, y, 1, z, 1)))).isFalse();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1, y, 3, z, 2)))).isFalse();
    }

    @Test
    void equalTables_hashEquallyAndStably() {
        NaryTuplesConstraint same = NaryTuplesConstraint.of(Set.of(t3, t1, t2));
        NaryTuplesConstraint other = NaryTuplesConstraint.of(Set.of(t1, t2));

        assertThat(same).isEqualTo(constraint).hasSameHashCodeAs(constraint);
        assertThat(constraint.hashCode()).isEqualTo(constraint.hashCode());
        assertThat(other).isNotEqualTo(constraint);
    }

    @Test
    void partialAssignment_optimisticallySatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1, y, 2)))).isTrue();
    }

    @Test
    void of_mismatchedVariableSets_asserts() {
        var other = Assignment.of(Map.of(x, 1, y, 2)); // missing z
        assertThatThrownBy(() -> NaryTuplesConstraint.of(Set.of(t1, other)))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void of_emptyTuples_asserts() {
        assertThatThrownBy(() -> NaryTuplesConstraint.of(Set.of()))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void testToString() {
        assertThat(constraint.toString())
                .isEqualTo("<(x, y, z), {(1, 2, 3), (2, 3, 1), (3, 1, 2)}>");
    }

    @Test
    void of_createsEquivalentConstraint() {
        assertThat(NaryTuplesConstraint.of(Set.of(t1, t2, t3))).isEqualTo(constraint);
    }

    @Test
    void of_keepsTuplesGivenAsAssignmentsWithoutTheirSolveState() {
        assertThat(NaryTuplesConstraint.of(Set.of(t1, t2, t3)).getTuples())
                .containsExactlyInAnyOrder(t1, t2, t3)
                .noneMatch(Assignment.class::isInstance);
    }

    // --- propagate() ---

    @Test
    void propagate_prunesValuesWithNoSupportingTuple() {
        // z restricted to {3} → only t1=(1,2,3) is live → x and y are pruned to {1} and {2}
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(3, 3));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(x)).isEqualTo(IntRangeDomain.of(1, 1));
        assertThat(result.get().get(y)).isEqualTo(IntRangeDomain.of(2, 2));
        assertThat(result.get()).doesNotContainKey(z);
    }

    @Test
    void propagate_noLiveTuples_infeasible() {
        // x=y=z={1}: no cyclic permutation of (1,2,3) has all three variables equal to 1
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        assertThat(constraint.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_allTuplesLive_noChange() {
        // every value of every variable is used by at least one of the three tuples
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(1, 3));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    // --- isNecessarilyViolated() ---

    @Test
    void isNecessarilyViolated_agreesWithPropagateBeingEmpty() {
        var infeasible = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        var feasible = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(3, 3));

        assertThat(constraint.isNecessarilyViolated(infeasible)).isTrue();
        assertThat(constraint.isNecessarilyViolated(feasible)).isFalse();
    }

    @Test
    void isNecessarilyViolated_binaryIntegerTable_agreesWithPropagateBeingEmpty() {
        NaryTuplesConstraint binary = NaryTuplesConstraint.of(Set.of(
                Assignment.of(Map.of(x, 1, y, 2)), Assignment.of(Map.of(x, 2, y, 3))));

        assertThat(binary.isNecessarilyViolated(Map.of(x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(3, 3)))).isTrue();
        assertThat(binary.isNecessarilyViolated(Map.of(x, IntRangeDomain.of(1, 2), y, IntRangeDomain.of(3, 3)))).isFalse();
    }

    /**
     * Over random two- and three-variable tables, some wider than one 64-tuple word, and a run of
     * random domains on each constraint, so that the tuple remembered live by one call is sometimes
     * still live at the next and sometimes not. Domains include values no tuple uses.
     */
    @Test
    void isNecessarilyViolated_overRandomTablesAndDomains_agreesWithPropagateBeingEmpty() {
        var random = new java.util.Random(7);
        int violated = 0;
        for (int trial = 0; trial < 200; trial++) {
            int arity = 2 + trial % 2;
            java.util.List<Variable<Integer>> scope = new java.util.ArrayList<>();
            for (int k = 0; k < arity; k++) scope.add(F.create("r" + trial + "_" + k));
            Set<Assignment> tuples = new java.util.HashSet<>();
            int count = 1 + random.nextInt(150);
            for (int t = 0; t < count; t++) {
                Map<Variable<?>, Object> cells = new java.util.HashMap<>();
                for (Variable<Integer> v : scope) cells.put(v, random.nextInt(8));
                tuples.add(Assignment.of(cells));
            }
            NaryTuplesConstraint table = NaryTuplesConstraint.of(tuples);
            for (int call = 0; call < 12; call++) {
                Map<Variable<?>, Domain<?>> domains = new java.util.HashMap<>();
                for (Variable<Integer> v : scope) domains.put(v, randomDomain(random, 10));
                boolean expected = table.propagate(domains).isEmpty();
                if (expected) violated++;
                assertThat(table.isNecessarilyViolated(domains)).as("trial %d call %d %s", trial, call, domains).isEqualTo(expected);
            }
        }
        assertThat(violated).isPositive();
    }

    /** A non-empty random subset of {@code 0..values-1}. */
    static Domain<?> randomDomain(java.util.Random random, int values) {
        java.util.List<Integer> kept = new java.util.ArrayList<>();
        for (int v = 0; v < values; v++) if (random.nextInt(3) == 0) kept.add(v);
        if (kept.isEmpty()) kept.add(random.nextInt(values));
        return NumericDiscreteDomain.of(kept.toArray(new Integer[0]));
    }

    // --- incremental propagation ---

    @Test
    void propagateFrom_stateUpdatedByNarrowedVariables_prunesAsPropagate() {
        var wide = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(1, 3));
        LiveTuples state = constraint.initialState(wide);
        var narrowed = Map.<Variable<?>, Domain<?>>of(
                x, NumericDiscreteDomain.of(1, 2), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(3, 3));
        constraint.update(state, x, narrowed);
        constraint.update(state, z, narrowed);

        assertThat(constraint.propagateFrom(narrowed, state)).isEqualTo(constraint.propagate(narrowed))
                .contains(Map.of(x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(2, 2)));
    }

    @Test
    void update_variableOutsideTheScopeOrUnchanged_leavesStateAsItWas() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(3, 3));
        LiveTuples state = constraint.initialState(domains);
        long[] before = state.live.clone();
        Variable<Integer> other = F.create("other");

        constraint.update(state, other, Map.of(other, IntRangeDomain.of(0, 0)));
        constraint.update(state, z, domains);

        assertThat(state.live).isEqualTo(before);
    }

    @Test
    void propagateFrom_noLiveTuples_infeasible() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        assertThat(constraint.propagateFrom(domains, constraint.initialState(domains))).isEmpty();
    }

    @Test
    void copy_isIndependentOfTheOriginal() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(1, 3));
        LiveTuples state = constraint.initialState(domains);
        LiveTuples copy = state.copy();
        constraint.update(copy, x, Map.of(x, IntRangeDomain.of(1, 1)));

        assertThat(copy.live).isNotEqualTo(state.live);
        assertThat(copy.seen).isNotEqualTo(state.seen);
    }

    @Test
    void binaryIntegerTable_propagatesWithoutLiveTuples() {
        NaryTuplesConstraint binary = NaryTuplesConstraint.of(Set.of(
                Assignment.of(Map.of(x, 1, y, 2)), Assignment.of(Map.of(x, 2, y, 3))));
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(1, 3));
        LiveTuples state = binary.initialState(domains);
        binary.update(state, x, domains);

        assertThat(state.live).isEmpty();
        assertThat(binary.propagateFrom(domains, state)).isEqualTo(binary.propagate(domains))
                .contains(Map.of(y, IntRangeDomain.of(2, 2)));
    }

    // --- explainInfeasible() ---

    @Test
    void explainInfeasible_allSingleton_returnsFullReason() {
        // x=y=z={1}: no cyclic permutation of (1,2,3) has all three variables equal to 1; each
        // singleton domain is a degenerate range, so RangeNogoodConstraint.fromCurrentBounds
        // cites it directly instead of falling back to a ground reason.
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        assertThat(constraint.explainInfeasible(domains)).contains(RangeNogoodConstraint.of(Map.of(
                x, IntervalDomain.of(1, 1), y, IntervalDomain.of(1, 1), z, IntervalDomain.of(1, 1))));
    }

    @Test
    void explainInfeasible_notAllSingleton_citesCurrentBounds() {
        // z is not singleton, even though no live tuple remains (see propagate_noLiveTuples_infeasible);
        // its domain is still a gapless range, so RangeNogoodConstraint.fromCurrentBounds can cite
        // its whole current domain rather than falling back to the full-assignment default.
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 2));
        assertThat(constraint.explainInfeasible(domains)).contains(RangeNogoodConstraint.of(Map.of(
                x, IntervalDomain.of(1, 1), y, IntervalDomain.of(1, 1), z, IntervalDomain.of(1, 2))));
    }

    @Test
    void explainInfeasible_gappedNonSingletonDomain_fallsThroughToEmpty() {
        // x's domain {4,6} is gapped and non-singleton — RangeNogoodConstraint.fromCurrentBounds
        // can't soundly cite it as a range, and the same gap means it isn't singleton either, so
        // allSingletonReason's ground fallback can't cite it either: the overall result is the
        // full-assignment fallback (empty), same as this class's pre-range-citation behaviour.
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, NumericDiscreteDomain.of(4, 6), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        assertThat(constraint.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void propagate_valueOfAnotherTypeHasNoSupportInAnIntegerTable() {
        Variable<Object> w = F.create("w");
        var table = NaryTuplesConstraint.of(Set.of(
                Assignment.of(Map.of(w, 1, y, 2, z, 3)), Assignment.of(Map.of(w, 2, y, 3, z, 1))));
        Map<Variable<?>, Domain<?>> domains = Map.of(
                w, DiscreteDomain.of((Object) 1, "one"), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(1, 3));

        var updated = table.propagate(domains).orElseThrow();

        assertThat(updated.get(w)).isEqualTo(NumericDiscreteDomain.of(1));
        assertThat(updated.get(y)).isEqualTo(NumericDiscreteDomain.of(2));
        assertThat(updated.get(z)).isEqualTo(NumericDiscreteDomain.of(3));
    }

    @Test
    void propagate_valuesTooFarApartToIndexByOffsetAreFoundByHash() {
        int far = BinaryTableSupport.MAX_SPAN;
        var table = NaryTuplesConstraint.of(Set.of(
                Assignment.of(Map.of(x, 0, y, 2, z, 3)), Assignment.of(Map.of(x, far, y, 3, z, 1))));
        Map<Variable<?>, Domain<?>> domains = Map.of(
                x, NumericDiscreteDomain.of(0, 1, far), y, IntRangeDomain.of(1, 3), z, NumericDiscreteDomain.of(1));

        var updated = table.propagate(domains).orElseThrow();

        assertThat(updated.get(x)).isEqualTo(NumericDiscreteDomain.of(far));
        assertThat(updated.get(y)).isEqualTo(NumericDiscreteDomain.of(3));
        assertThat(updated).doesNotContainKey(z);
    }

    @Test
    void solver_findsExactTupleSolutions() {
        // Domain is 1-3 for all variables; only cyclic permutations of (1,2,3) are allowed.
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .variableDomain(y, IntRangeDomain.of(1, 3))
                .variableDomain(z, IntRangeDomain.of(1, 3))
                .tuplesConstraint(Set.of(t1, t2, t3))
                .build();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp).getSolutions()).hasSize(3);
    }
}
