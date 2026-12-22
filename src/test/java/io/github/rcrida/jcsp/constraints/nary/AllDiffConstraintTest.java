package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
public class AllDiffConstraintTest {
    @Mock
    Variable<Object> variable1;
    @Mock
    Variable<Object> variable2;
    @Mock
    Variable<Object> variable3;
    @Mock
    Object value1;
    @Mock
    Object value2;
    @Mock
    Object value3;
    @Mock
    Domain domain;
    AllDiffConstraint allDiffConstraint;

    @BeforeEach
    void setUp() {
        allDiffConstraint = AllDiffConstraint.builder().variables(Set.of(variable1, variable2, variable3)).build();
    }

    @Test
    void propagate_anAugmentingPathThroughEveryVariable_forcesTheWholeChain() {
        // x_i in {i, i+1}, matched first to i; y in {0} then needs every x_i shifted to i+1, one
        // augmenting path through all of them. A recursive search overflowed the thread's stack
        // well before this length.
        int n = 20_000;
        var factory = new Variable.Factory();
        Map<Variable<?>, Domain<?>> domains = new java.util.HashMap<>();
        java.util.List<Variable<Integer>> xs = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            Variable<Integer> x = factory.create("x" + i);
            xs.add(x);
            domains.put(x, io.github.rcrida.jcsp.domains.NumericDiscreteDomain.of(i, i + 1));
        }
        Variable<Integer> y = factory.create("y");
        domains.put(y, io.github.rcrida.jcsp.domains.NumericDiscreteDomain.of(0));
        var variables = new java.util.LinkedHashSet<Variable<Integer>>(xs);
        variables.add(y);

        var narrowed = AllDiffConstraint.<Integer>builder().variables(variables).build().propagate(domains);

        assertThat(narrowed).hasValueSatisfying(updates -> {
            assertThat(updates).hasSize(n);
            assertThat(updates.get(xs.get(0))).isEqualTo(io.github.rcrida.jcsp.domains.NumericDiscreteDomain.of(1));
            assertThat(updates.get(xs.get(n - 1))).isEqualTo(io.github.rcrida.jcsp.domains.NumericDiscreteDomain.of(n));
        });
    }

    @Test
    void decomposition_overThreeVariables_isPropagatedByTheConstraintItself() {
        var pair = AllDiffConstraint.builder().variables(Set.of(variable1, variable2)).build();
        var single = AllDiffConstraint.builder().variables(Set.of(variable1)).build();

        assertThat(allDiffConstraint.propagatesItsDecomposition()).isTrue();
        assertThat(pair.propagatesItsDecomposition()).isFalse();
        assertThat(pair.hasBinaryDecomposition()).isTrue();
        assertThat(single.hasBinaryDecomposition()).isFalse();
        assertThat(allDiffConstraint.mayDecomposeInto(io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint.class)).isTrue();
        assertThat(allDiffConstraint.mayDecomposeInto(io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint.class)).isFalse();
        assertThat(single.mayDecomposeInto(io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint.class)).isFalse();
    }

    @Test
    void isSatisfiedByEmpty() {
        assertThat(allDiffConstraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
    }

    @Test
    void isSatisfiedBySingle() {
        assertThat(allDiffConstraint.isSatisfiedBy(Assignment.of(Map.of(variable1, value1)))).isTrue();
    }

    @Test
    void isSatisfiedByDoubleDifferent() {
        assertThat(allDiffConstraint.isSatisfiedBy(Assignment.of(Map.of(variable1, value1, variable2, value2)))).isTrue();
    }

    @Test
    void isSatisfiedByDoubleSame() {
        assertThat(allDiffConstraint.isSatisfiedBy(Assignment.of(Map.of(variable1, value1, variable2, value1)))).isFalse();
    }

    @Test
    void isSatisfiedByTripleDifferent() {
        assertThat(allDiffConstraint.isSatisfiedBy(Assignment.of(Map.of(variable1, value1, variable2, value2, variable3, value3)))).isTrue();
    }

    @Test
    void isSatisfiedByTripleSame() {
        assertThat(allDiffConstraint.isSatisfiedBy(Assignment.of(Map.of(variable1, value1, variable2, value2, variable3, value2)))).isFalse();
    }

    @Test
    void testToString() {
        assertThat(allDiffConstraint.toString()).isEqualTo("<(variable1, variable2, variable3), AllDiff>");
    }

    // --- propagate() (Régin's GAC) ---

    final Variable.Factory F = new Variable.Factory();

    @Test
    void propagate_noAllDiffConstraints_returnsUnchanged() {
        var csp = ConstraintSatisfactionProblem.builder().build();
        var x = F.create("x");
        var constraint = AllDiffConstraint.<Integer>builder()
                .variable(x).build();
        var domains = Map.<Variable<?>, Domain<?>>of(x, IntRangeDomain.of(1, 3));
        assertThat(constraint.propagate(domains)).isPresent();
    }

    @Test
    void propagate_nakedPair_prunesOtherDomains() {
        // x1∈{1,2}, x2∈{1,2}, x3∈{1,2,3} — naked pair on {1,2}: x3 must be {3}
        Variable<Integer> x1 = F.create("x1"), x2 = F.create("x2"), x3 = F.create("x3");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 2),
                x2, IntRangeDomain.of(1, 2),
                x3, IntRangeDomain.of(1, 3));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(x3)).isEqualTo(IntRangeDomain.of(3, 3));
    }

    @Test
    void propagate_nakedTriple_prunesRemainingVariable() {
        // x1–x3 ∈ {1,2,3}, x4 ∈ {1,2,3,4} — naked triple: x4 must be {4}
        Variable<Integer> x1 = F.create("x1"), x2 = F.create("x2"),
                          x3 = F.create("x3"), x4 = F.create("x4");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3, x4)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 3),
                x2, IntRangeDomain.of(1, 3),
                x3, IntRangeDomain.of(1, 3),
                x4, IntRangeDomain.of(1, 4));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(x4)).isEqualTo(IntRangeDomain.of(4, 4));
    }

    @Test
    void propagate_singleton_prunesValueFromOthers() {
        // x1={1}, x2∈{1,2,3} — x2 cannot be 1
        Variable<Integer> x1 = F.create("x1"), x2 = F.create("x2");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 1),
                x2, IntRangeDomain.of(1, 3));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(x2)).isEqualTo(IntRangeDomain.of(2, 3));
    }

    @Test
    void propagate_infeasible_returnsEmpty() {
        // x1∈{1,2}, x2∈{1,2}, x3∈{1,2} — 3 variables, only 2 values → infeasible
        Variable<Integer> x1 = F.create("x1"), x2 = F.create("x2"), x3 = F.create("x3");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 2),
                x2, IntRangeDomain.of(1, 2),
                x3, IntRangeDomain.of(1, 2));
        assertThat(c.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_wideDomains_noChange() {
        Variable<Integer> x1 = F.create("x1"), x2 = F.create("x2");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 5),
                x2, IntRangeDomain.of(1, 5));
        var result = c.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagateWithReasons_infeasible_nonSingletonHallSet_returnsRangeReason() {
        // None of x1,x2,x3 is singleton, so explainInfeasible's allSingletonReason gate can't
        // produce a ground reason here (by pigeonhole, a non-empty ground reason always reduces to
        // a pairwise singleton collision). It falls back to a RangeNogoodConstraint over the same
        // Hall-violating subset's current bounds instead — see
        // explainInfeasible_nonSingletonHallSet_returnsRangeReason below.
        Variable<Integer> x1 = F.create("wr_x1"), x2 = F.create("wr_x2"), x3 = F.create("wr_x3");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 2),
                x2, IntRangeDomain.of(1, 2),
                x3, IntRangeDomain.of(1, 2));
        var result = c.propagateWithReasons(domains);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(RangeNogoodConstraint.of(Map.of(
                x1, IntervalDomain.of(1, 2), x2, IntervalDomain.of(1, 2), x3, IntervalDomain.of(1, 2))));
    }

    @Test
    void propagateWithReasons_feasible_returnsEmptyReason() {
        Variable<Integer> x1 = F.create("wr_f1"), x2 = F.create("wr_f2");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 5),
                x2, IntRangeDomain.of(1, 5));
        var result = c.propagateWithReasons(domains);
        assertThat(result.isInfeasible()).isFalse();
        assertThat(result.reason()).isNull();
    }

    // --- explainInfeasible() ---

    @Test
    void explainInfeasible_pairwiseSingletonCollision_returnsReason() {
        // x1={5}, x2={5}: the simplest Hall violation (k=2), and both variables are singleton.
        Variable<Integer> x1 = F.create("ei_x1"), x2 = F.create("ei_x2");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(5, 5),
                x2, IntRangeDomain.of(5, 5));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(GroundNogoodConstraint.of(Map.of(x1, 5, x2, 5)));
    }

    @Test
    void explainInfeasible_pairwiseSingletonCollision_ignoresUnrelatedVariable() {
        // x1={5}, x2={5} collide; x3∈{1,2,3} is part of the same constraint but unrelated to the
        // violation — the Hall-set extraction must exclude it from the reason.
        Variable<Integer> x1 = F.create("ei_u1"), x2 = F.create("ei_u2"), x3 = F.create("ei_u3");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(5, 5),
                x2, IntRangeDomain.of(5, 5),
                x3, IntRangeDomain.of(1, 3));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(GroundNogoodConstraint.of(Map.of(x1, 5, x2, 5)));
    }

    @Test
    void explainInfeasible_nonSingletonHallSet_returnsRangeReasonExcludingUnrelatedVariable() {
        // Same setup as propagate_infeasible_returnsEmpty: none of x1,x2,x3 is singleton, so no
        // ground reason is sound (by pigeonhole, a non-empty ground reason here would require at
        // least two of them to already share the same singleton value). Falls back to a
        // RangeNogoodConstraint over the same Hall-violating subset's current bounds instead.
        Variable<Integer> x1 = F.create("ei_n1"), x2 = F.create("ei_n2"), x3 = F.create("ei_n3");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 2),
                x2, IntRangeDomain.of(1, 2),
                x3, IntRangeDomain.of(1, 2));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(RangeNogoodConstraint.of(Map.of(
                x1, IntervalDomain.of(1, 2), x2, IntervalDomain.of(1, 2), x3, IntervalDomain.of(1, 2))));
    }

    @Test
    void explainInfeasible_doesNotDependOnEarlierMatchings() {
        // Two Hall violations, {a,b,c} over {1,2} and {d,e,f} over {3,4}, interleaved so that which
        // one is cited depends on which variable a matching leaves exposed first. A fresh matching
        // leaves c exposed; one started from the primed singletons below matches a, b, e and f, and
        // leaves d exposed first.
        Variable<Integer> a = F.create("eh_a"), d = F.create("eh_d"), b = F.create("eh_b"),
                e = F.create("eh_e"), c = F.create("eh_c"), f = F.create("eh_f");
        Set<Variable<Integer>> order = new LinkedHashSet<>(List.of(a, d, b, e, c, f));
        var fresh = AllDiffConstraint.<Integer>builder().variables(order).build();
        var primed = AllDiffConstraint.<Integer>builder().variables(order).build();
        Map<Variable<?>, Domain<?>> wide = new HashMap<>();
        order.forEach(v -> wide.put(v, IntRangeDomain.of(1, 6)));
        var state = primed.initialState(wide);
        Map<Variable<?>, Domain<?>> singletons = Map.of(
                a, IntRangeDomain.of(1, 1), d, IntRangeDomain.of(5, 5), b, IntRangeDomain.of(2, 2),
                e, IntRangeDomain.of(3, 3), c, IntRangeDomain.of(6, 6), f, IntRangeDomain.of(4, 4));
        order.forEach(v -> primed.update(state, v, singletons));
        assertThat(primed.propagateFrom(singletons, state)).isPresent();
        Map<Variable<?>, Domain<?>> infeasible = Map.of(
                a, IntRangeDomain.of(1, 2), b, IntRangeDomain.of(1, 2), c, IntRangeDomain.of(1, 2),
                d, IntRangeDomain.of(3, 4), e, IntRangeDomain.of(3, 4), f, IntRangeDomain.of(3, 4));
        order.forEach(v -> primed.update(state, v, infeasible));
        assertThat(fresh.propagate(infeasible)).isEmpty();
        assertThat(primed.propagateFrom(infeasible, state)).isEmpty();

        var expected = RangeNogoodConstraint.of(Map.of(
                a, IntervalDomain.of(1, 2), b, IntervalDomain.of(1, 2), c, IntervalDomain.of(1, 2)));
        assertThat(fresh.explainInfeasible(infeasible)).contains(expected);
        assertThat(primed.explainInfeasible(infeasible)).contains(expected);
    }

    @Test
    void explainInfeasible_feasible_returnsEmpty() {
        // Same setup as propagate_wideDomains_noChange: no infeasibility to explain.
        Variable<Integer> x1 = F.create("ei_f1"), x2 = F.create("ei_f2");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2)).build();
        var domains = Map.<Variable<?>, Domain<?>>of(
                x1, IntRangeDomain.of(1, 5),
                x2, IntRangeDomain.of(1, 5));
        assertThat(c.propagate(domains)).isPresent();
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    /**
     * Each propagation starts from the matching in its state, and Régin's pruning keeps exactly the
     * values in some maximum matching, so a state carrying a stale matching from earlier calls, and
     * brought up to date variable by variable, must prune exactly as a fresh one does -- feasible
     * or not.
     */
    @Test
    void propagate_givesTheSameResultWhicheverMatchingItStartsFrom() {
        Random random = new Random(20261207L);
        Variable.Factory factory = new Variable.Factory();
        List<Variable<Integer>> vars = new ArrayList<>();
        for (int i = 0; i < 5; i++) vars.add(factory.create("a" + i));
        AllDiffConstraint<Integer> warm = AllDiffConstraint.<Integer>builder().variables(Set.copyOf(vars)).build();
        Map<Variable<?>, Domain<?>> full = new HashMap<>();
        vars.forEach(v -> full.put(v, IntRangeDomain.of(1, 7)));
        var state = warm.initialState(full);
        int infeasible = 0;
        for (int trial = 0; trial < 400; trial++) {
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (Variable<Integer> v : vars) {
                List<Integer> values = new ArrayList<>();
                for (int value = 1; value <= 7; value++) {
                    if (random.nextInt(3) == 0) values.add(value);
                }
                if (values.isEmpty()) values.add(1 + random.nextInt(7));
                domains.put(v, NumericDiscreteDomain.of(values.toArray(Integer[]::new)));
            }
            AllDiffConstraint<Integer> cold = AllDiffConstraint.<Integer>builder().variables(Set.copyOf(vars)).build();
            var expected = cold.propagate(domains);
            if (expected.isEmpty()) infeasible++;
            vars.forEach(v -> warm.update(state, v, domains));
            assertThat(warm.propagateFrom(domains, state)).as("trial %d %s", trial, domains).isEqualTo(expected);
        }
        assertThat(infeasible).isPositive();
    }

    @Test
    void propagate_valuesNumberedByHash_pruneAsValuesNumberedByOffsetDo() {
        Variable.Factory factory = new Variable.Factory();
        Variable<Long> l1 = factory.create("l1"), l2 = factory.create("l2"), l3 = factory.create("l3");
        Variable<Integer> i1 = factory.create("i1"), i2 = factory.create("i2"), i3 = factory.create("i3");
        // Longs are not numbered by offset, and neither are integers spread far wider than their count.
        var longs = AllDiffConstraint.<Long>builder().variables(Set.of(l1, l2, l3)).build();
        var spread = AllDiffConstraint.<Integer>builder().variables(Set.of(i1, i2, i3)).build();

        Map<Variable<?>, Domain<?>> longDomains = Map.of(l1, NumericDiscreteDomain.of(1L, 2L),
                l2, NumericDiscreteDomain.of(1L, 2L), l3, NumericDiscreteDomain.of(1L, 2L, 3L));
        assertThat(longs.propagate(longDomains).orElseThrow()).isEqualTo(Map.of(l3, NumericDiscreteDomain.of(3L)));
        // A state read from wider domains finds its values by hash when brought up to date.
        var state = longs.initialState(Map.of(l1, NumericDiscreteDomain.of(1L, 2L, 3L),
                l2, NumericDiscreteDomain.of(1L, 2L, 3L), l3, NumericDiscreteDomain.of(1L, 2L, 3L)));
        longs.update(state, l1, longDomains);
        longs.update(state, l2, longDomains);
        assertThat(longs.propagateFrom(longDomains, state)).isEqualTo(longs.propagate(longDomains));
        assertThat(spread.propagate(Map.of(i1, NumericDiscreteDomain.of(0, 1000), i2, NumericDiscreteDomain.of(0, 1000),
                i3, NumericDiscreteDomain.of(0, 1000, 5000))).orElseThrow())
                .isEqualTo(Map.of(i3, NumericDiscreteDomain.of(5000)));
    }

    @Test
    void propagate_noValueLeftAnywhere_isInfeasible() {
        Variable.Factory factory = new Variable.Factory();
        Variable<Integer> a = factory.create("a"), b = factory.create("b");
        var constraint = AllDiffConstraint.<Integer>builder().variables(Set.of(a, b)).build();

        assertThat(constraint.propagate(Map.of(a, DiscreteDomain.<Integer>of(), b, DiscreteDomain.<Integer>of()))).isEmpty();
    }

    // --- no Hall set: propagation is skipped ---

    @Test
    void propagate_anAssignedValueNoOtherDomainHolds_andDomainsTooWideForAHallSet_changesNothing() {
        Variable<Integer> x1 = F.create("nh_x1"), x2 = F.create("nh_x2"), x3 = F.create("nh_x3");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3)).build();
        var result = c.propagate(Map.of(x1, NumericDiscreteDomain.of(7), x2, IntRangeDomain.of(1, 3), x3, IntRangeDomain.of(1, 3)));
        assertThat(result).contains(Map.of());
    }

    @Test
    void propagate_twoVariablesAssignedOneValue_isInfeasible() {
        Variable<Integer> x1 = F.create("nh_d1"), x2 = F.create("nh_d2"), x3 = F.create("nh_d3");
        var c = AllDiffConstraint.<Integer>builder().variables(Set.of(x1, x2, x3)).build();
        var result = c.propagate(Map.of(x1, NumericDiscreteDomain.of(7), x2, NumericDiscreteDomain.of(7), x3, IntRangeDomain.of(1, 3)));
        assertThat(result).isEmpty();
    }

    @Test
    void propagate_keepsExactlyTheValuesSomeAllDifferentAssignmentUses() {
        var random = new Random(86);
        List<Variable<Integer>> all = new ArrayList<>();
        for (int i = 0; i < 6; i++) all.add(F.create("gac" + i));
        for (int trial = 0; trial < 4000; trial++) {
            int n = 3 + random.nextInt(4);
            List<Variable<Integer>> scope = all.subList(0, n);
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (var v : scope) {
                List<Integer> values = new ArrayList<>();
                int width = random.nextInt(3) == 0 ? 1 : n + 1;
                for (int value = 1; value <= n + 1; value++) if (random.nextInt(width + 1) > 0) values.add(value);
                if (values.size() > 1 && random.nextInt(4) == 0) values = values.subList(0, 1 + random.nextInt(values.size() - 1));
                domains.put(v, NumericDiscreteDomain.of(values.toArray(Integer[]::new)));
            }
            Map<Variable<?>, Set<Integer>> supported = new HashMap<>();
            scope.forEach(v -> supported.put(v, new LinkedHashSet<>()));
            boolean feasible = enumerate(scope, 0, domains, new ArrayList<>(), supported);

            var result = AllDiffConstraint.<Integer>builder().variables(new LinkedHashSet<>(scope)).build().propagate(domains);

            assertThat(result.isPresent()).as("trial %d: %s", trial, domains).isEqualTo(feasible);
            if (feasible) {
                for (var v : scope) {
                    @SuppressWarnings("unchecked")
                    var kept = (DiscreteDomain<Integer>) result.get().getOrDefault(v, domains.get(v));
                    assertThat(kept.toList()).as("trial %d: %s", trial, domains)
                            .containsExactlyInAnyOrderElementsOf(supported.get(v));
                }
            }
        }
    }

    /** Whether some all-different assignment extends {@code chosen}, recording every value one uses. */
    @SuppressWarnings("unchecked")
    private static boolean enumerate(List<Variable<Integer>> scope, int index, Map<Variable<?>, Domain<?>> domains,
                                     List<Integer> chosen, Map<Variable<?>, Set<Integer>> supported) {
        if (index == scope.size()) {
            for (int i = 0; i < scope.size(); i++) supported.get(scope.get(i)).add(chosen.get(i));
            return true;
        }
        boolean any = false;
        for (Integer value : ((DiscreteDomain<Integer>) domains.get(scope.get(index))).toList()) {
            if (chosen.contains(value)) continue;
            chosen.add(value);
            any |= enumerate(scope, index + 1, domains, chosen, supported);
            chosen.removeLast();
        }
        return any;
    }
}
