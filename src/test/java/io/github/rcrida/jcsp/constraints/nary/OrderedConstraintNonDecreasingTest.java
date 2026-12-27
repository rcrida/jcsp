package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.ObjectSetDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
public class OrderedConstraintNonDecreasingTest {
    private final Variable.Factory variableFactory = new Variable.Factory();

    @Mock Variable<Integer> v1;
    @Mock Variable<Integer> v2;
    @Mock Variable<Integer> v3;
    @Mock Variable<Integer> v4;

    OrderedConstraint<Integer> constraint;

    @BeforeEach
    void setUp() {
        constraint = OrderedConstraint.of(List.of(v1, v2, v3, v4), Operator.LEQ);
    }

    @Test
    void nonDecreasing_satisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 1, v2, 2, v3, 2, v4, 5)))).isTrue();
    }

    @Test
    void strictlyIncreasing_satisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 1, v2, 2, v3, 3, v4, 4)))).isTrue();
    }

    @Test
    void allEqual_satisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 3, v2, 3, v3, 3, v4, 3)))).isTrue();
    }

    @Test
    void decreasing_notSatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 4, v2, 3, v3, 2, v4, 1)))).isFalse();
    }

    @Test
    void singleViolation_notSatisfied() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 1, v2, 3, v3, 2, v4, 4)))).isFalse();
    }

    @Test
    void partialAssignment_satisfiedOptimistically() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 5)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 1, v3, 3)))).isTrue();
    }

    @Test
    void partialAssignment_assignedPairViolated_notSatisfied() {
        // v1 and v2 are both assigned and v1 > v2 — caught even though v3 and v4 are unknown
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(v1, 5, v2, 2)))).isFalse();
    }

    @Test
    void testToString() {
        assertThat(constraint.toString()).isEqualTo("<(v1, v2, v3, v4), ordered(<=)>");
    }

    @Test
    void of_createsEquivalentConstraint() {
        assertThat(OrderedConstraint.of(List.of(v1, v2, v3, v4), Operator.LEQ)).isEqualTo(constraint);
    }

    @Test
    void getAsBinaryConstraints_returnsLeqPairs() {
        assertThat(constraint.getAsBinaryConstraints()).hasSize(3); // one per consecutive pair
    }

    @Test
    void solver_nonDecreasingSequences() {
        // Count non-decreasing (v1 <= v2 <= v3) sequences over domain {1, 2, 3}.
        // Equivalent to combinations with repetition: C(3+3-1, 3) = C(5,3) = 10.
        Variable<Integer> x1 = variableFactory.create("x1");
        Variable<Integer> x2 = variableFactory.create("x2");
        Variable<Integer> x3 = variableFactory.create("x3");
        var domain = IntRangeDomain.of(1, 3);
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x1, domain).variableDomain(x2, domain).variableDomain(x3, domain)
                .increasingConstraint(List.of(x1, x2, x3))
                .build();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp).getSolutions()).hasSize(10);
    }

    // propagate()/explainInfeasible() tests

    @Test
    void propagate_noChange_returnsEmptyMap() {
        // Already bounds-consistent: v1=[0,3], v2=[3,6], v3=[6,9], v4=[9,12] — nothing to narrow.
        var result = constraint.propagate(Map.of(
                v1, IntRangeDomain.of(0, 3), v2, IntRangeDomain.of(3, 6),
                v3, IntRangeDomain.of(6, 9), v4, IntRangeDomain.of(9, 12)));
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagate_discrete_narrowsNonAdjacentRunningBounds() {
        // v1=[0,10], v2=[5,10], v3=[0,5], v4=[0,10]: v2's min (5) raises the running floor past
        // v3, and v3's max (5) lowers the running ceiling past v2 — narrowing all four positions.
        var result = constraint.propagate(Map.of(
                v1, IntRangeDomain.of(0, 10), v2, IntRangeDomain.of(5, 10),
                v3, IntRangeDomain.of(0, 5), v4, IntRangeDomain.of(0, 10))).orElseThrow();
        assertThat(((DiscreteDomain<Integer>) result.get(v1)).toList()).containsExactlyInAnyOrder(0, 1, 2, 3, 4, 5);
        assertThat(((DiscreteDomain<Integer>) result.get(v2)).toList()).containsExactly(5);
        assertThat(((DiscreteDomain<Integer>) result.get(v3)).toList()).containsExactly(5);
        assertThat(((DiscreteDomain<Integer>) result.get(v4)).toList()).containsExactlyInAnyOrder(5, 6, 7, 8, 9, 10);
    }

    @Test
    void propagate_discrete_narrowingEmptiesGappedMiddleDomain_infeasible() {
        // v1={4} forces the running floor to 4 by the time it reaches v2; v3={5} forces the
        // running ceiling to 5 back through v2 — v2's gap domain {0,10} has neither value in
        // [4,5], so narrowing empties it even though the coarse newMin<=newMax check alone
        // (4<=5) would not have caught this.
        var v1Domain = NumericDiscreteDomain.of(4);
        var v2Domain = NumericDiscreteDomain.of(0, 10);
        var v3Domain = NumericDiscreteDomain.of(5);
        var result = constraint.propagate(Map.of(v1, v1Domain, v2, v2Domain, v3, v3Domain, v4, IntRangeDomain.of(0, 10)));
        assertThat(result).isEmpty();
    }

    @Test
    void propagate_bounded_narrowsOneSide_andLeavesOtherUnchanged() {
        // L=[0,10], R=[3,8], L<=R: L narrows to [0,8] (real IntervalDomain#withBounds narrowing);
        // R is already within [3,8] so narrow() returns Optional.empty() for it (no update).
        Variable<Double> l = variableFactory.create("l");
        Variable<Double> r = variableFactory.create("r");
        var chain = OrderedConstraint.of(List.of(l, r), Operator.LEQ);
        var result = chain.propagate(Map.of(l, IntervalDomain.of(0.0, 10.0), r, IntervalDomain.of(3.0, 8.0))).orElseThrow();
        assertThat(((IntervalDomain) result.get(l)).getMax()).isEqualTo(8.0);
        assertThat(result.containsKey(r)).isFalse();
    }

    @Test
    void propagate_bounded_narrowsLowerBound() {
        // L=[2,3], R=[0,10], L<=R: R's min is raised to 2 (L's min); R's max (10) is already the
        // widest allowed since nothing later in the chain constrains it further — exercises the
        // branch where a BoundedDomain's *lower* bound (not just upper) is what gets clipped.
        Variable<Double> l = variableFactory.create("l2");
        Variable<Double> r = variableFactory.create("r2");
        var chain = OrderedConstraint.of(List.of(l, r), Operator.LEQ);
        var result = chain.propagate(Map.of(l, IntervalDomain.of(2.0, 3.0), r, IntervalDomain.of(0.0, 10.0))).orElseThrow();
        assertThat(((IntervalDomain) result.get(r)).getMin()).isEqualTo(2.0);
        assertThat(((IntervalDomain) result.get(r)).getMax()).isEqualTo(10.0);
        assertThat(result.containsKey(l)).isFalse();
    }

    @Test
    void propagate_nonNumericComparableChain_stillPropagates() {
        // String chain: propagation is Comparable-based, not Number-restricted, so this narrows
        // just like a numeric chain would — "m" is deleted from v1 since it exceeds v2/v3's max.
        Variable<String> s1 = variableFactory.create("s1");
        Variable<String> s2 = variableFactory.create("s2");
        Variable<String> s3 = variableFactory.create("s3");
        var chain = OrderedConstraint.of(List.of(s1, s2, s3), Operator.LEQ);
        Domain<String> d1 = DiscreteDomain.of("a", "b", "m");
        Domain<String> d2 = DiscreteDomain.of("c", "d");
        Domain<String> d3 = DiscreteDomain.of("e", "z");
        var result = chain.propagate(Map.of(s1, d1, s2, d2, s3, d3)).orElseThrow();
        assertThat(((ObjectSetDomain<String>) result.get(s1)).values()).containsExactlyInAnyOrder("a", "b");
        assertThat(result.containsKey(s2)).isFalse();
        assertThat(result.containsKey(s3)).isFalse();
    }

    @Test
    void propagate_nonNumericComparableChain_prunesBothBelowMinAndAboveMax() {
        // s1={"c"}, s3={"d"} (both singleton) pin s2's narrowed range to ["c","d"]; s2's own domain
        // has values on both sides of that range ("a","b" below "c"; "e","z" above "d") plus the
        // endpoints themselves, so a single narrow() call deletes more than one value and deletes
        // from both directions -- unlike propagate_nonNumericComparableChain_stillPropagates above,
        // which only ever exercises a single above-max deletion.
        Variable<String> s1 = variableFactory.create("s1b");
        Variable<String> s2 = variableFactory.create("s2b");
        Variable<String> s3 = variableFactory.create("s3b");
        var chain = OrderedConstraint.of(List.of(s1, s2, s3), Operator.LEQ);
        Domain<String> d1 = DiscreteDomain.of("c");
        Domain<String> d2 = DiscreteDomain.of("a", "b", "c", "d", "e", "z");
        Domain<String> d3 = DiscreteDomain.of("d");
        var result = chain.propagate(Map.of(s1, d1, s2, d2, s3, d3)).orElseThrow();
        assertThat(((ObjectSetDomain<String>) result.get(s2)).values()).containsExactlyInAnyOrder("c", "d");
        assertThat(result.containsKey(s1)).isFalse();
        assertThat(result.containsKey(s3)).isFalse();
    }

    @Test
    void explainInfeasible_citesNonAdjacentSingletonPair() {
        // v1={10} (singleton), v2/v3 wide open, v4={3} (singleton): the running floor (10, from
        // v1) exceeds the running ceiling (3, from v4) by the time both reach position 0 — the
        // violation is attributed to v1 and v4 directly, skipping v2/v3 entirely.
        var result = constraint.explainInfeasible(Map.of(
                v1, NumericDiscreteDomain.of(10), v2, IntRangeDomain.of(0, 20),
                v3, IntRangeDomain.of(0, 20), v4, NumericDiscreteDomain.of(3)));
        assertThat(result).isEqualTo(Optional.of(GroundNogoodConstraint.of(Map.of(v1, 10, v4, 3))));
    }

    @Test
    void explainInfeasible_notBothSingleton_returnsEmpty() {
        // Same shape as above but v4 is a genuine open range: neither variable-value pair is
        // individually sufficient, so no sound explanation is produced (caller falls back further).
        var result = constraint.explainInfeasible(Map.of(
                v1, NumericDiscreteDomain.of(10), v2, IntRangeDomain.of(0, 20),
                v3, IntRangeDomain.of(0, 20), v4, IntRangeDomain.of(0, 3)));
        assertThat(result).isEmpty();
    }

    @Test
    void explainInfeasible_feasibleChain_returnsEmpty() {
        var result = constraint.explainInfeasible(Map.of(
                v1, IntRangeDomain.of(0, 3), v2, IntRangeDomain.of(3, 6),
                v3, IntRangeDomain.of(6, 9), v4, IntRangeDomain.of(9, 12)));
        assertThat(result).isEmpty();
    }

    // --- generalised arc consistency ---

    /**
     * Over random chains on domains with holes, {@link OrderedConstraint#propagate} keeps exactly
     * the values some solution uses, and a second call narrows nothing; a chain repeating a variable
     * keeps at least those values. A failure's explanation names values no solution extends.
     */
    @Test
    void propagate_overRandomChainsWithHoles_isGacAndIdempotent() {
        var random = new java.util.Random(3);
        int failures = 0;
        int explained = 0;
        for (int trial = 0; trial < 400; trial++) {
            int distinct = 2 + random.nextInt(4);
            List<Variable<Integer>> pool = new java.util.ArrayList<>();
            for (int k = 0; k < distinct; k++) pool.add(variableFactory.create("g" + trial + "_" + k));
            List<Variable<Integer>> chain = new java.util.ArrayList<>(pool);
            boolean repeats = trial % 4 == 0;
            if (repeats) chain.add(random.nextInt(chain.size() + 1), pool.get(random.nextInt(distinct)));
            Map<Variable<?>, Domain<?>> domains = new java.util.HashMap<>();
            for (Variable<Integer> v : pool) domains.put(v, randomDomain(random));
            OrderedConstraint<Integer> increasing = OrderedConstraint.of(chain, Operator.LEQ);

            Map<Variable<?>, java.util.Set<Integer>> supported = supported(pool, chain, domains);
            var result = increasing.propagate(domains);
            if (supported.values().stream().anyMatch(java.util.Set::isEmpty)) {
                if (result.isEmpty()) {
                    failures++;
                    var nogood = increasing.explainInfeasible(domains);
                    if (nogood.isPresent()) {
                        explained++;
                        assertThat(extendsToASolution(pool, chain, nogood.get())).isFalse();
                    }
                } else {
                    assertThat(repeats).as("trial %d: a distinct chain with no solution must fail", trial).isTrue();
                }
                continue;
            }
            assertThat(result).as("trial %d", trial).isPresent();
            Map<Variable<?>, Domain<?>> narrowed = new java.util.HashMap<>(domains);
            narrowed.putAll(result.get());
            for (Variable<Integer> v : pool) {
                List<Object> kept = new java.util.ArrayList<>(((DiscreteDomain<?>) narrowed.get(v)).toList());
                if (repeats) assertThat(kept).containsAll(supported.get(v));
                else assertThat(kept).as("trial %d %s", trial, v).containsExactlyInAnyOrderElementsOf(supported.get(v));
            }
            if (!repeats) assertThat(increasing.propagate(narrowed)).contains(Map.of());
        }
        assertThat(failures).isPositive();
        assertThat(explained).isPositive();
    }

    @Test
    void declarations_followWhetherTheChainRepeatsAVariable() {
        Variable<Integer> a = variableFactory.create("a");
        Variable<Integer> b = variableFactory.create("b");
        Variable<Integer> c = variableFactory.create("c");
        var three = OrderedConstraint.of(List.of(a, b, c), Operator.LEQ);
        var two = OrderedConstraint.of(List.of(a, b), Operator.LEQ);
        var repeating = OrderedConstraint.of(List.of(a, b, a), Operator.LEQ);

        assertThat(List.of(three.wakeEvents(a), three.wakeEvents(b), three.wakeEvents(c)))
                .containsExactly(io.github.rcrida.jcsp.domains.DomainEvent.MIN,
                        io.github.rcrida.jcsp.domains.DomainEvent.MIN | io.github.rcrida.jcsp.domains.DomainEvent.MAX,
                        io.github.rcrida.jcsp.domains.DomainEvent.MAX);
        assertThat(repeating.wakeEvents(b)).isEqualTo(io.github.rcrida.jcsp.domains.DomainEvent.ANY);
        assertThat(List.of(three.propagatesItsDecomposition(), two.propagatesItsDecomposition(),
                repeating.propagatesItsDecomposition(), OrderedConstraint.of(List.of(a, b, c, a), Operator.LEQ).propagatesItsDecomposition()))
                .containsExactly(true, false, false, false);
        assertThat(List.of(three.isIdempotent(), repeating.isIdempotent())).containsExactly(true, false);
    }

    @Test
    void propagate_repeatedVariable_keepsTheTightestBoundsOfItsPositions() {
        Variable<Integer> a = variableFactory.create("a");
        Variable<Integer> b = variableFactory.create("b");
        // a <= b <= a: a and b equal, so each keeps only 2..3.
        var result = OrderedConstraint.of(List.of(a, b, a), Operator.LEQ).propagate(Map.of(
                a, IntRangeDomain.of(0, 3), b, IntRangeDomain.of(2, 5)));

        assertThat(result).contains(Map.of(a, IntRangeDomain.of(2, 3), b, IntRangeDomain.of(2, 3)));
        assertThat(OrderedConstraint.of(List.of(a, b, a), Operator.LEQ).propagate(Map.of(
                a, NumericDiscreteDomain.of(0, 4), b, NumericDiscreteDomain.of(1, 5)))).isEmpty();
    }

    /** A non-empty random subset of 0..6. */
    private static Domain<?> randomDomain(java.util.Random random) {
        List<Integer> kept = new java.util.ArrayList<>();
        for (int v = 0; v <= 6; v++) if (random.nextInt(3) > 0) kept.add(v);
        if (kept.isEmpty()) kept.add(random.nextInt(7));
        return NumericDiscreteDomain.of(kept.toArray(new Integer[0]));
    }

    /** Per variable, the values some solution of {@code chain} over {@code domains} gives it. */
    private static Map<Variable<?>, java.util.Set<Integer>> supported(List<Variable<Integer>> pool, List<Variable<Integer>> chain,
                                                                     Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, java.util.Set<Integer>> supported = new java.util.HashMap<>();
        for (Variable<Integer> v : pool) supported.put(v, new java.util.HashSet<>());
        solutions(pool, chain, v -> ((DiscreteDomain<?>) domains.get(v)).toList(), solution ->
                solution.forEach((v, value) -> supported.get(v).add(value)));
        return supported;
    }

    /** Whether some solution over 0..6 agrees with every value {@code nogood} forbids. */
    private static boolean extendsToASolution(List<Variable<Integer>> pool, List<Variable<Integer>> chain, NogoodConstraint nogood) {
        boolean[] found = {false};
        solutions(pool, chain, v -> List.of(0, 1, 2, 3, 4, 5, 6), solution -> {
            Map<Variable<?>, Object> values = new java.util.HashMap<>(solution);
            if (!nogood.isSatisfiedBy(io.github.rcrida.jcsp.assignments.Valuation.of(values))) found[0] = true;
        });
        return found[0];
    }

    private static void solutions(List<Variable<Integer>> pool, List<Variable<Integer>> chain,
                                  java.util.function.Function<Variable<Integer>, List<?>> valuesOf,
                                  java.util.function.Consumer<Map<Variable<Integer>, Integer>> action) {
        Map<Variable<Integer>, Integer> current = new java.util.HashMap<>();
        enumerate(pool, 0, chain, valuesOf, current, action);
    }

    private static void enumerate(List<Variable<Integer>> pool, int at, List<Variable<Integer>> chain,
                                  java.util.function.Function<Variable<Integer>, List<?>> valuesOf,
                                  Map<Variable<Integer>, Integer> current,
                                  java.util.function.Consumer<Map<Variable<Integer>, Integer>> action) {
        if (at == pool.size()) {
            for (int i = 0; i + 1 < chain.size(); i++) if (current.get(chain.get(i)) > current.get(chain.get(i + 1))) return;
            action.accept(current);
            return;
        }
        for (Object value : valuesOf.apply(pool.get(at))) {
            current.put(pool.get(at), (Integer) value);
            enumerate(pool, at + 1, chain, valuesOf, current, action);
        }
        current.remove(pool.get(at));
    }
}
