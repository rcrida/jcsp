package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Entailable.Entailment;
import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryTuplesConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link Entailable#entailment}'s contract, checked on random domains for every implementation:
 * {@link Entailment#SATISFIED} only when every assignment satisfies, {@link Entailment#VIOLATED}
 * only when {@link Propagatable#propagate} reports the domains infeasible and none satisfies, and
 * {@link Entailment#OPEN} only when both outcomes occur. The two checks it answers agree with
 * enumeration and with {@code propagate} whatever it answers.
 */
class EntailableTest {
    private static final Operator[] OPERATORS = Operator.values();
    private static final int TRIALS = 4000;

    private final Variable.Factory factory = new Variable.Factory();
    private final Variable<Integer> x = factory.create("x");
    private final Variable<Integer> y = factory.create("y");
    private final Variable<Integer> z = factory.create("z");
    private final Variable<Double> u = factory.create("u");
    private final Variable<Double> v = factory.create("v");

    @Test
    void binaryOffset() {
        check(random -> {
            // A fractional offset is undecided, as are EQ and NEQ. Each branch is cast to Number:
            // a conditional over two numeric operands would promote every offset to a double.
            Number offset = random.nextInt(8) == 0 ? (Number) 0.5 : (Number) (random.nextInt(7) - 3);
            return BinaryOffsetConstraint.<Integer>builder().left(x).right(y)
                    .operator(operator(random)).offset(offset).build();
        });
    }

    @Test
    void binaryComparator() {
        check(random -> {
            Operator operator;
            do operator = operator(random); while (operator == Operator.NEQ);
            return BinaryComparatorConstraint.of(x, operator, y);
        });
    }

    @Test
    void binaryComparatorOverIntervals() {
        Random random = new Random(1);
        Map<Entailment, Integer> seen = new EnumMap<>(Entailment.class);
        for (int trial = 0; trial < TRIALS; trial++) {
            Operator operator;
            do operator = operator(random); while (operator == Operator.NEQ);
            BinaryComparatorConstraint<Double> constraint = BinaryComparatorConstraint.of(u, operator, v);
            Map<Variable<?>, Domain<?>> domains = Map.of(u, randomInterval(random), v, randomInterval(random));
            Entailment entailment = constraint.entailment(domains);
            seen.merge(entailment, 1, Integer::sum);
            // Over intervals an ordering's outcomes are those of its four pairs of extremes.
            List<Boolean> outcomes = new ArrayList<>();
            for (double left : extremes(domains.get(u))) {
                for (double right : extremes(domains.get(v))) {
                    outcomes.add(constraint.isSatisfiedBy(left, right));
                }
            }
            String context = constraint + " over " + domains;
            assertAgrees(context, constraint, domains, entailment, outcomes);
        }
        assertThat(seen).as("answers seen").containsKeys(Entailment.SATISFIED, Entailment.VIOLATED, Entailment.OPEN, Entailment.UNDECIDED);
    }

    @Test
    void absoluteDifference() {
        check(random -> {
            // Now and then a bound too far for any pair, whose candidates at that distance overflow an int.
            int bound = random.nextInt(16) == 0 ? Integer.MAX_VALUE : random.nextInt(5);
            return AbsoluteDifferenceConstraint.<Integer>builder().left(x).right(y)
                    .operator(operator(random)).bound(bound).build();
        }, Entailment.OPEN, Entailment.UNDECIDED);
    }

    @Test
    void binaryEquals() {
        check(random -> BinaryEqualsConstraint.of(x, y), Entailment.SATISFIED, Entailment.VIOLATED, Entailment.OPEN);
    }

    @Test
    void binaryNotEquals() {
        check(random -> BinaryNotEqualsConstraint.of(x, y), Entailment.SATISFIED, Entailment.VIOLATED, Entailment.OPEN);
    }

    /**
     * Tables of one to three variables over values 0-3, from sparse to every combination, so the
     * domains' product is sometimes larger than the table and sometimes covered by it.
     */
    @Test
    void naryTuples() {
        Random random = new Random(1);
        Map<Entailment, Integer> seen = new EnumMap<>(Entailment.class);
        List<Variable<Integer>> all = List.of(x, y, z);
        for (int trial = 0; trial < TRIALS; trial++) {
            List<Variable<Integer>> scope = all.subList(0, 1 + random.nextInt(3));
            double density = random.nextDouble();
            Set<Valuation> tuples = new LinkedHashSet<>();
            for (List<Integer> combination : combinations(scope, variable -> List.of(0, 1, 2, 3))) {
                if (random.nextDouble() < density) tuples.add(valuation(scope, combination));
            }
            if (tuples.isEmpty()) tuples.add(valuation(scope, scope.stream().map(variable -> 0).toList()));
            NaryTuplesConstraint constraint = NaryTuplesConstraint.of(tuples);
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (Variable<Integer> variable : scope) domains.put(variable, randomSubset(random));
            Entailment entailment = constraint.entailment(domains);
            seen.merge(entailment, 1, Integer::sum);
            List<Boolean> outcomes = new ArrayList<>();
            for (List<Integer> combination : combinations(scope, variable -> values(domains.get(variable)))) {
                outcomes.add(constraint.isSatisfiedBy(valuation(scope, combination)));
            }
            assertAgrees(constraint + " over " + domains, constraint, domains, entailment, outcomes);
        }
        assertThat(seen.keySet()).as("answers seen")
                .containsExactlyInAnyOrder(Entailment.SATISFIED, Entailment.VIOLATED, Entailment.OPEN);
    }

    /** Every combination of one value per variable of {@code scope}, in its order. */
    private static List<List<Integer>> combinations(List<Variable<Integer>> scope,
                                                    Function<Variable<Integer>, List<Integer>> valuesOf) {
        List<List<Integer>> combinations = List.of(List.of());
        for (Variable<Integer> variable : scope) {
            List<List<Integer>> extended = new ArrayList<>();
            for (List<Integer> prefix : combinations) {
                for (Integer value : valuesOf.apply(variable)) {
                    List<Integer> next = new ArrayList<>(prefix);
                    next.add(value);
                    extended.add(next);
                }
            }
            combinations = extended;
        }
        return combinations;
    }

    private static Valuation valuation(List<Variable<Integer>> scope, List<Integer> values) {
        Map<Variable<?>, Object> entries = new HashMap<>();
        for (int i = 0; i < scope.size(); i++) entries.put(scope.get(i), values.get(i));
        return Valuation.of(entries);
    }

    /** A non-empty subset of 0-3. */
    private static Domain<Integer> randomSubset(Random random) {
        List<Integer> values = new ArrayList<>();
        for (int value = 0; value <= 3; value++) if (random.nextInt(3) > 0) values.add(value);
        if (values.isEmpty()) values.add(random.nextInt(4));
        return NumericDiscreteDomain.of(values.toArray(Integer[]::new));
    }

    private void check(Function<Random, BinaryConstraint<Integer, Integer>> constraints) {
        check(constraints, Entailment.values());
    }

    /** As the class describes, requiring that every one of {@code answers} is given. */
    private void check(Function<Random, BinaryConstraint<Integer, Integer>> constraints, Entailment... answers) {
        Random random = new Random(1);
        Map<Entailment, Integer> seen = new EnumMap<>(Entailment.class);
        for (int trial = 0; trial < TRIALS; trial++) {
            BinaryConstraint<Integer, Integer> constraint = constraints.apply(random);
            Entailable entailable = (Entailable) constraint;
            Map<Variable<?>, Domain<?>> domains = Map.of(x, randomDomain(random), y, randomDomain(random));
            Entailment entailment = entailable.entailment(domains);
            seen.merge(entailment, 1, Integer::sum);
            List<Boolean> outcomes = new ArrayList<>();
            for (Integer left : values(domains.get(x))) {
                for (Integer right : values(domains.get(y))) {
                    outcomes.add(constraint.isSatisfiedBy(Valuation.of(Map.of(x, left, y, right))));
                }
            }
            assertAgrees(constraint + " over " + domains, entailable, domains, entailment, outcomes);
        }
        assertThat(seen.keySet()).as("answers seen").containsExactlyInAnyOrder(answers);
    }

    /** {@code outcomes} are the constraint's verdicts on the assignments that decide it. */
    private static void assertAgrees(String context, Entailable entailable, Map<Variable<?>, Domain<?>> domains,
                                     Entailment entailment, List<Boolean> outcomes) {
        boolean infeasible = entailable.propagate(domains).isEmpty();
        boolean all = outcomes.stream().allMatch(b -> b), none = outcomes.stream().noneMatch(b -> b);
        switch (entailment) {
            case SATISFIED -> assertThat(all).as("%s: SATISFIED, yet an assignment violates", context).isTrue();
            case VIOLATED -> {
                assertThat(none).as("%s: VIOLATED, yet an assignment satisfies", context).isTrue();
                assertThat(infeasible).as("%s: VIOLATED, yet propagate is feasible", context).isTrue();
            }
            case OPEN -> assertThat(!all && !none).as("%s: OPEN, yet the outcomes agree", context).isTrue();
            case UNDECIDED -> { }
        }
        assertThat(entailable.isNecessarilyViolated(domains)).as("%s: isNecessarilyViolated", context).isEqualTo(infeasible);
        if (entailable.isNecessarilySatisfied(domains)) {
            assertThat(all).as("%s: isNecessarilySatisfied, yet an assignment violates", context).isTrue();
        }
    }

    private static Operator operator(Random random) {
        return OPERATORS[random.nextInt(OPERATORS.length)];
    }

    @SuppressWarnings("unchecked")
    private static List<Integer> values(Domain<?> domain) {
        return ((DiscreteDomain<Integer>) domain).toList();
    }

    private static double[] extremes(Domain<?> domain) {
        NumericDomain<?> numeric = (NumericDomain<?>) domain;
        return new double[] {numeric.getMin().doubleValue(), numeric.getMax().doubleValue()};
    }

    /** A range, or a set with holes, within [-4, 8]. */
    private static Domain<Integer> randomDomain(Random random) {
        int min = random.nextInt(7) - 4;
        int max = min + random.nextInt(6);
        if (random.nextBoolean()) return IntRangeDomain.of(min, max);
        List<Integer> values = new ArrayList<>();
        for (int value = min; value <= max; value++) if (value == min || value == max || random.nextBoolean()) values.add(value);
        return NumericDiscreteDomain.of(values.toArray(Integer[]::new));
    }

    /** A sub-interval of [-4, 8], or a point. */
    private static Domain<?> randomInterval(Random random) {
        double min = random.nextInt(13) - 4 + (random.nextBoolean() ? 0.5 : 0);
        return random.nextInt(8) == 0 ? IntervalDomain.of(min, min) : IntervalDomain.of(min, min + random.nextInt(6) + 0.25);
    }
}
