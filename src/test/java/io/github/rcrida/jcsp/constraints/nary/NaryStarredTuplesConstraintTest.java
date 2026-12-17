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
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.rcrida.jcsp.constraints.nary.NaryStarredTuplesConstraint.STAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class NaryStarredTuplesConstraintTest {
    final Variable.Factory F = new Variable.Factory();

    Variable<Integer> x = F.create("x_starred");
    Variable<Integer> y = F.create("y_starred");
    Variable<Integer> z = F.create("z_starred");

    static Map<Variable<?>, Object> tuple(Variable<?> vx, Object xv, Variable<?> vy, Object yv, Variable<?> vz, Object zv) {
        Map<Variable<?>, Object> t = new HashMap<>();
        t.put(vx, xv);
        t.put(vy, yv);
        t.put(vz, zv);
        return t;
    }

    // t1: x=1, y and z unconstrained. t2: x=2, y and z unconstrained.
    Map<Variable<?>, Object> t1 = tuple(x, 1, y, STAR, z, STAR);
    Map<Variable<?>, Object> t2 = tuple(x, 2, y, STAR, z, STAR);

    NaryStarredTuplesConstraint constraint = NaryStarredTuplesConstraint.of(Set.of(t1, t2));

    // --- isSatisfiedBy ---

    @Test void starMatchesAnyValue_satisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1, y, 999, z, -5)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 2, y, 0, z, 0)))).isTrue();
    }

    @Test void nonStarPositionMismatch_notSatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 3, y, 1, z, 1)))).isFalse();
    }

    @Test void partialAssignment_optimisticallySatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(x, 1)))).isTrue();
    }

    // --- of() validation ---

    @Test void of_sparseTuples_equalsTheSameTableWithExplicitStars() {
        Map<Variable<?>, Object> sparse1 = Map.of(x, 1);
        Map<Variable<?>, Object> sparse2 = Map.of(x, 2);

        NaryStarredTuplesConstraint sparse = NaryStarredTuplesConstraint.of(List.of(x, y, z), Set.of(sparse1, sparse2));

        assertThat(sparse).isEqualTo(constraint);
        assertThat(sparse.getVariables()).containsExactlyInAnyOrder(x, y, z);
        assertThat(sparse.getTuples()).containsExactlyInAnyOrder(sparse1, sparse2);
    }

    @Test void of_sparseTuples_assertsTheyNameOnlyScopeVariablesAndNoStars() {
        assertThatThrownBy(() -> NaryStarredTuplesConstraint.of(List.of(x, y, z), Set.of()))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> NaryStarredTuplesConstraint.of(List.of(x, y), Set.of(Map.of(z, 1))))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> NaryStarredTuplesConstraint.of(List.of(x, y, z), Set.of(Map.of(x, STAR))))
                .isInstanceOf(AssertionError.class);
    }

    @Test void of_mismatchedVariableSets_asserts() {
        Map<Variable<?>, Object> other = Map.of(x, 1, y, 1); // missing z
        assertThatThrownBy(() -> NaryStarredTuplesConstraint.of(Set.of(t1, other)))
                .isInstanceOf(AssertionError.class);
    }

    @Test void of_emptyTuples_asserts() {
        assertThatThrownBy(() -> NaryStarredTuplesConstraint.of(Set.of()))
                .isInstanceOf(AssertionError.class);
    }

    // --- toString / getRelation ---

    @Test void testToString_rendersStarLiterally() {
        assertThat(constraint.toString()).contains("*").contains("(1, *, *)").contains("(2, *, *)");
    }

    // --- propagate(): concrete position pruned, starred positions left untouched ---

    @Test void propagate_prunesConcretePosition_leavesStarredPositionsUntouched() {
        // x is constrained to {1,2} by the two live tuples; y and z are starred in both, so every
        // live tuple supports every value currently in their domains -- no pruning, not even
        // narrowed to a materialised union of "used" values.
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(1, 3));
        var result = constraint.propagate(domains).orElseThrow();
        assertThat(result.get(x)).isEqualTo(IntRangeDomain.of(1, 2));
        assertThat(result).doesNotContainKey(y);
        assertThat(result).doesNotContainKey(z);
    }

    @Test void propagate_noLiveTuples_infeasible() {
        // x restricted to {3}: neither t1 (x=1) nor t2 (x=2) is live.
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(3, 3), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(1, 3));
        assertThat(constraint.propagate(domains)).isEmpty();
    }

    @Test void propagateFrom_stateUpdatedByNarrowedVariables_prunesAsPropagate() {
        var c = NaryStarredTuplesConstraint.of(Set.of(tuple(x, 1, y, 1, z, STAR), tuple(x, 2, y, STAR, z, 3)));
        var wide = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 2), y, IntRangeDomain.of(1, 3), z, IntRangeDomain.of(1, 3));
        LiveTuples state = c.initialState(wide);
        var narrowed = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 2), y, IntRangeDomain.of(2, 3), z, IntRangeDomain.of(1, 3));
        c.update(state, y, narrowed);

        assertThat(c.propagateFrom(narrowed, state)).isEqualTo(c.propagate(narrowed))
                .contains(Map.of(x, IntRangeDomain.of(2, 2), z, IntRangeDomain.of(3, 3)));
    }

    @Test void isNecessarilyViolated_agreesWithPropagateBeingEmpty() {
        var c = NaryStarredTuplesConstraint.of(Set.of(tuple(x, 2, y, 2, z, STAR)));
        var dead = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(2, 2), z, IntRangeDomain.of(1, 3));
        var live = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 2), y, IntRangeDomain.of(2, 2), z, IntRangeDomain.of(1, 3));

        assertThat(c.isNecessarilyViolated(dead)).isTrue();
        assertThat(c.isNecessarilyViolated(live)).isFalse();
    }

    /**
     * As {@link NaryTuplesConstraintTest}'s random cross-check, over starred tables: the tuple
     * remembered live may be starred at a variable, which matches any value there.
     */
    @Test void isNecessarilyViolated_overRandomStarredTablesAndDomains_agreesWithPropagateBeingEmpty() {
        var random = new java.util.Random(11);
        int violated = 0;
        for (int trial = 0; trial < 100; trial++) {
            Variable<Integer> a = F.create("sa" + trial), b = F.create("sb" + trial), c = F.create("sc" + trial);
            Set<Map<Variable<?>, Object>> tuples = new java.util.HashSet<>();
            int count = 1 + random.nextInt(120);
            for (int t = 0; t < count; t++) {
                tuples.add(tuple(a, cell(random), b, cell(random), c, cell(random)));
            }
            var table = NaryStarredTuplesConstraint.of(tuples);
            for (int call = 0; call < 12; call++) {
                Map<Variable<?>, Domain<?>> domains = Map.of(a, NaryTuplesConstraintTest.randomDomain(random, 10),
                        b, NaryTuplesConstraintTest.randomDomain(random, 10), c, NaryTuplesConstraintTest.randomDomain(random, 10));
                boolean expected = table.propagate(domains).isEmpty();
                if (expected) violated++;
                assertThat(table.isNecessarilyViolated(domains)).as("trial %d call %d", trial, call).isEqualTo(expected);
            }
        }
        assertThat(violated).isPositive();
    }

    /** A random value, starred one time in five. */
    private static Object cell(java.util.Random random) {
        return random.nextInt(5) == 0 ? STAR : random.nextInt(8);
    }

    @Test void propagate_starredTupleStillRequiresItsOwnConcretePositionsToBeLive() {
        // t3 = (2, 2, *): starred at z, but still requires x=2 AND y=2 to be live -- a wildcard
        // elsewhere in the tuple doesn't exempt its own concrete positions from the liveness check.
        var c = NaryStarredTuplesConstraint.of(Set.of(tuple(x, 2, y, 2, z, STAR)));
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(1, 1), y, IntRangeDomain.of(2, 2), z, IntRangeDomain.of(1, 3));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test void propagate_allTuplesLive_xNotFullyUsed_prunesToUsedValues() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(0, 2), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        // x's domain {0,1,2}: only 1 and 2 are supported (0 is not a tuple value at all)
        var result = constraint.propagate(domains).orElseThrow();
        assertThat(result.get(x)).isEqualTo(IntRangeDomain.of(1, 2));
    }

    // --- explainInfeasible() ---

    @Test void explainInfeasible_allSingleton_returnsFullReason() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, IntRangeDomain.of(3, 3), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        assertThat(constraint.explainInfeasible(domains)).contains(RangeNogoodConstraint.of(Map.of(
                x, IntervalDomain.of(3, 3), y, IntervalDomain.of(1, 1), z, IntervalDomain.of(1, 1))));
    }

    @Test void explainInfeasible_gappedNonSingletonDomain_fallsThroughToEmpty() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                x, NumericDiscreteDomain.of(3, 5), y, IntRangeDomain.of(1, 1), z, IntRangeDomain.of(1, 1));
        assertThat(constraint.explainInfeasible(domains)).isEmpty();
    }

    // --- ConstraintSatisfactionProblem builder wiring ---

    @Test void solver_findsExactTupleSolutions() {
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .variableDomain(y, IntRangeDomain.of(1, 3))
                .variableDomain(z, IntRangeDomain.of(1, 3))
                .starredTuplesConstraint(Set.of(t1, t2))
                .build();
        var solutions = Solver.Factory.INSTANCE.createSolver(csp).getSolutions().toList();
        assertThat(solutions).hasSize(18); // x in {1,2} (2 options) * y in {1,2,3} * z in {1,2,3}
        for (var s : solutions) {
            assertThat(s.getValue(x).orElseThrow()).isIn(1, 2);
        }
    }

    /**
     * Propagation must be generalised arc consistency: a tuple is live when each non-starred cell is
     * in its variable's domain, and each variable keeps exactly the values some live tuple names, or
     * its whole domain when a live tuple is starred there.
     */
    @Test
    @SuppressWarnings("unchecked")
    void propagate_isGeneralisedArcConsistency() {
        var random = new java.util.Random(41);
        Variable<String> w = F.create("w_starred");
        Variable<Integer> alwaysStarred = F.create("always_starred");
        List<Variable<?>> scope = List.of(x, y, z, w, alwaysStarred);
        for (int trial = 0; trial < 300; trial++) {
            int count = 1 + random.nextInt(trial % 3 == 0 ? 150 : 12);
            Set<Map<Variable<?>, Object>> tuples = new java.util.LinkedHashSet<>();
            for (int t = 0; t < count; t++) {
                Map<Variable<?>, Object> tuple = new HashMap<>();
                for (Variable<?> v : List.of(x, y, z, w)) {
                    if (random.nextInt(3) == 0) continue;   // starred
                    tuple.put(v, v == w ? "s" + random.nextInt(4) : (Object) (random.nextInt(6) - 1));
                }
                tuples.add(tuple);
            }
            var table = NaryStarredTuplesConstraint.of(scope, tuples);
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (Variable<?> v : scope) {
                List<Object> values = new java.util.ArrayList<>();
                for (int value = -1; value < 5; value++) {
                    if (random.nextInt(3) > 0) values.add(v == w ? "s" + (value + 1) : (Object) value);
                }
                if (values.isEmpty()) values.add(v == w ? "s0" : (Object) 0);
                domains.put(v, v == w ? DiscreteDomain.of(values.toArray()) : NumericDiscreteDomain.of(values.toArray(Integer[]::new)));
            }

            List<Map<Variable<?>, Object>> live = tuples.stream()
                    .filter(t -> t.entrySet().stream().allMatch(e -> domains.get(e.getKey()).contains(e.getValue())))
                    .toList();
            var result = table.propagate(domains);
            if (live.isEmpty()) {
                assertThat(result).as("trial %d", trial).isEmpty();
                continue;
            }
            for (Variable<?> v : scope) {
                DiscreteDomain<Object> before = (DiscreteDomain<Object>) domains.get(v);
                List<Object> expected = live.stream().anyMatch(t -> !t.containsKey(v)) ? before.toList()
                        : before.toList().stream().filter(value -> live.stream().anyMatch(t -> value.equals(t.get(v)))).toList();
                Domain<?> after = result.orElseThrow().getOrDefault(v, before);
                assertThat(((DiscreteDomain<Object>) after).toList()).as("trial %d, %s", trial, v)
                        .containsExactlyInAnyOrderElementsOf(expected);
            }
        }
    }
}
