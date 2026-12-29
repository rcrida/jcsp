package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.nary.CircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.CumulativeConstraint;
import io.github.rcrida.jcsp.constraints.nary.AbsoluteDifferenceVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.OrderedConstraint;
import io.github.rcrida.jcsp.constraints.nary.NotAllEqualConstraint;
import io.github.rcrida.jcsp.constraints.nary.RelationLogicConstraint;
import io.github.rcrida.jcsp.constraints.nary.SubCircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.RelationLogicConstraint.Literal;
import io.github.rcrida.jcsp.constraints.nary.RelationLogicConstraint.ValueLiteral;
import io.github.rcrida.jcsp.constraints.nary.RelationLogicConstraint.VariableLiteral;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link Propagatable#wakeEvents}' contract, checked on random domains for every constraint that
 * declares events narrower than {@link DomainEvent#ANY}: a change raising none of a constraint's events
 * leaves it narrowing nothing, whether the change came from elsewhere or from the constraint itself.
 */
class WakeEventsTest {
    private static final Operator[] OPERATORS = Operator.values();
    private static final Operator[] ORDERINGS = {Operator.LT, Operator.LEQ, Operator.GT, Operator.GEQ};
    private static final int TRIALS = 4000;
    private static final int CIRCUIT_NODES = 5;

    private Variable.Factory factory = new Variable.Factory();

    @Test
    void binaryNotEquals() {
        check(random -> {
            List<Variable<Integer>> vars = variables(2);
            return BinaryNotEqualsConstraint.of(vars.get(0), vars.get(1));
        });
    }

    @Test
    void absoluteDifference() {
        check(random -> {
            List<Variable<Integer>> vars = variables(2);
            return AbsoluteDifferenceConstraint.of(vars.get(0), vars.get(1), operator(random), random.nextInt(4));
        });
    }

    @Test
    void absoluteDifferenceVariable() {
        check(random -> {
            List<Variable<Integer>> vars = variables(3);
            // Now and then a variable in two roles, as in |x - y| = x.
            Variable<Integer> target = random.nextInt(5) == 0 ? vars.get(random.nextInt(2)) : vars.get(2);
            return AbsoluteDifferenceVariableConstraint.of(vars.get(0), vars.get(1), operator(random), target);
        }, WakeEventsTest::randomDomain, 2 * TRIALS);
    }

    @Test
    void binaryComparator() {
        check(random -> {
            List<Variable<Integer>> vars = variables(2);
            Operator operator;
            do operator = operator(random); while (operator == Operator.NEQ);
            return BinaryComparatorConstraint.of(vars.get(0), operator, vars.get(1));
        });
    }

    @Test
    void binaryComparatorOverIntervals() {
        check(random -> {
            List<Variable<Double>> vars = variables(2);
            Operator operator;
            do operator = operator(random); while (operator == Operator.NEQ);
            return BinaryComparatorConstraint.of(vars.get(0), operator, vars.get(1));
        }, WakeEventsTest::randomInterval);
    }


    @Test
    void binaryOffset() {
        check(random -> {
            List<Variable<Integer>> vars = variables(2);
            // A fractional offset takes the forward check over every value rather than one point.
            // Each branch is cast to Number: a conditional over two numeric operands would promote
            // every offset to a double.
            Number offset = random.nextInt(8) == 0 ? (Number) 0.5 : (Number) (random.nextInt(7) - 3);
            return BinaryOffsetConstraint.<Integer>builder().left(vars.get(0)).right(vars.get(1))
                    .operator(operator(random)).offset(offset).build();
        });
    }

    @Test
    void binaryComparatorWakeEvents_followTheOperatorAndTheSide() {
        List<Variable<Integer>> vars = variables(2);
        Variable<Integer> x = vars.get(0), y = vars.get(1);
        var lt = BinaryComparatorConstraint.of(x, Operator.LT, y);
        var ge = BinaryComparatorConstraint.of(x, Operator.GEQ, y);
        var eq = BinaryComparatorConstraint.of(x, Operator.EQ, y);
        var ne = BinaryComparatorConstraint.<Integer>builder().left(x).operator(Operator.NEQ).right(y).build();
        assertThat(List.of(lt.wakeEvents(x), lt.wakeEvents(y), ge.wakeEvents(x), ge.wakeEvents(y),
                eq.wakeEvents(x), ne.wakeEvents(x)))
                .containsExactly(DomainEvent.MIN, DomainEvent.MAX, DomainEvent.MAX, DomainEvent.MIN,
                        DomainEvent.MIN | DomainEvent.MAX, 0);
        assertThat(BinaryOffsetConstraint.of(x, 1, Operator.NEQ, y).wakeEvents(y)).isEqualTo(DomainEvent.INSTANTIATE);
    }

    @Test
    void relationLogic() {
        // A third of trials end infeasible, and fewer leave an interior value to remove, so run more.
        check(random -> relationLogic(random, () -> random.nextInt(13) - 4), WakeEventsTest::randomDomain,
                3 * TRIALS);
    }


    @Test
    void relationLogicWakeEvents_areTheBoundsForAnOrderingAndAnyChangeOtherwise() {
        List<Variable<Integer>> vars = variables(3);
        Variable<Integer> x = vars.get(0), y = vars.get(1), z = vars.get(2);
        var constraint = RelationLogicConstraint.of(new VariableLiteral(x, Operator.LT, y), LogicOperator.OR,
                new ValueLiteral(y, Operator.NEQ, 3));
        assertThat(List.of(constraint.wakeEvents(x), constraint.wakeEvents(y)))
                .containsExactly(DomainEvent.MIN | DomainEvent.MAX, DomainEvent.ANY);
        var ordering = RelationLogicConstraint.of(new ValueLiteral(x, Operator.GEQ, 1), LogicOperator.AND,
                new VariableLiteral(y, Operator.LEQ, z));
        assertThat(List.of(ordering.wakeEvents(x), ordering.wakeEvents(y), ordering.wakeEvents(z)))
                .containsOnly(DomainEvent.MIN | DomainEvent.MAX);
    }

    /** Two random literals over a pool of three variables, so that they often share one. */
    private RelationLogicConstraint relationLogic(Random random, Supplier<Object> values) {
        List<Variable<Object>> pool = variables(3);
        LogicOperator[] connectives = LogicOperator.values();
        return RelationLogicConstraint.of(literal(random, pool, values),
                connectives[random.nextInt(connectives.length)], literal(random, pool, values));
    }

    /** Mostly an ordering, whose mask is the only one narrower than any change. */
    private static Literal literal(Random random, List<Variable<Object>> pool, Supplier<Object> values) {
        int first = random.nextInt(pool.size());
        Operator operator = random.nextInt(4) == 0 ? (random.nextBoolean() ? Operator.EQ : Operator.NEQ)
                : ORDERINGS[random.nextInt(ORDERINGS.length)];
        if (random.nextBoolean()) return new ValueLiteral(pool.get(first), operator, values.get());
        int second = (first + 1 + random.nextInt(pool.size() - 1)) % pool.size();
        return new VariableLiteral(pool.get(first), operator, pool.get(second));
    }

    @Test
    void circuit() {
        check(random -> CircuitConstraint.of(variables(CIRCUIT_NODES)), WakeEventsTest::successorDomain);
    }

    @Test
    void subCircuit() {
        check(random -> SubCircuitConstraint.of(variables(CIRCUIT_NODES)), WakeEventsTest::successorDomain);
    }

    @Test
    void cumulative() {
        check(random -> {
            int n = 2 + random.nextInt(3);
            List<Integer> durations = new ArrayList<>(), resources = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                durations.add(1 + random.nextInt(3));
                resources.add(1 + random.nextInt(2));
            }
            return CumulativeConstraint.of(this.<Integer>variables(n), durations, resources, 2 + random.nextInt(2));
        }, WakeEventsTest::randomDomain, 2 * TRIALS);
    }

    @Test
    void notAllEqual() {
        check(random -> NotAllEqualConstraint.of(new LinkedHashSet<>(this.<Integer>variables(2 + random.nextInt(3)))),
                WakeEventsTest::smallDomain);
    }

    @Test
    void ordered() {
        Operator[] orderings = {Operator.LT, Operator.LEQ, Operator.GEQ, Operator.GT};
        check(random -> OrderedConstraint.of(this.<Integer>variables(2 + random.nextInt(4)),
                orderings[random.nextInt(orderings.length)]));
    }

    @Test
    void sumBound() {
        check(random -> SumBoundConstraint.of(new LinkedHashSet<>(this.<Integer>variables(2 + random.nextInt(9))),
                operator(random), random.nextInt(40)));
    }

    @Test
    void linearBound() {
        check(random -> {
            Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
            for (Variable<Integer> variable : this.<Integer>variables(2 + random.nextInt(9))) {
                coefficients.put(variable, random.nextInt(7) - 3);
            }
            return LinearBoundConstraint.of(coefficients, operator(random), random.nextInt(41) - 20);
        });
    }

    @Test
    void linearBoundWakeEvents_followTheOperatorAndTheCoefficientSign() {
        List<Variable<Integer>> vars = variables(3);
        Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
        coefficients.put(vars.get(0), 2);
        coefficients.put(vars.get(1), -1);
        coefficients.put(vars.get(2), 0);
        var leq = LinearBoundConstraint.of(coefficients, Operator.LEQ, 5);
        assertThat(List.of(leq.wakeEvents(vars.get(0)), leq.wakeEvents(vars.get(1)), leq.wakeEvents(vars.get(2))))
                .containsExactly(DomainEvent.MIN, DomainEvent.MAX, 0);
        var geq = LinearBoundConstraint.of(coefficients, Operator.GEQ, 5);
        assertThat(List.of(geq.wakeEvents(vars.get(0)), geq.wakeEvents(vars.get(1)), geq.wakeEvents(vars.get(2))))
                .containsExactly(DomainEvent.MAX, DomainEvent.MIN, 0);
        assertThat(LinearBoundConstraint.of(coefficients, Operator.NEQ, 5).wakeEvents(vars.get(0)))
                .isEqualTo(DomainEvent.INSTANTIATE);
        assertThat(LinearBoundConstraint.of(coefficients, Operator.EQ, 5).wakeEvents(vars.get(0)))
                .isEqualTo(DomainEvent.ANY);
    }

    private void check(Function<Random, Propagatable> constraints) {
        check(constraints, WakeEventsTest::randomDomain, TRIALS);
    }

    private void check(Function<Random, Propagatable> constraints, Function<Random, Domain<?>> domainsOf) {
        check(constraints, domainsOf, TRIALS);
    }

    private void check(Function<Random, Propagatable> constraints, Function<Random, Domain<?>> domainsOf,
                       int trials) {
        Random random = new Random(20260830);
        int exercised = 0;
        for (int trial = 0; trial < trials; trial++) {
            factory = new Variable.Factory();
            Propagatable constraint = constraints.apply(random);
            List<Variable<?>> scope = new ArrayList<>(((Constraint) constraint).getVariables());
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (Variable<?> variable : scope) domains.put(variable, domainsOf.apply(random));

            // Its own narrowing: a call whose changes raise none of its events is its last.
            Map<Variable<?>, Domain<?>> current = domains;
            while (true) {
                Optional<Map<Variable<?>, Domain<?>>> narrowed = constraint.propagate(current);
                if (narrowed.isEmpty()) break;
                if (narrowed.get().isEmpty()) break;
                boolean wakes = false;
                for (var entry : narrowed.get().entrySet()) {
                    int events = DomainEvent.between(current.get(entry.getKey()), entry.getValue());
                    wakes |= (constraint.wakeEvents(entry.getKey()) & events) != 0;
                }
                Map<Variable<?>, Domain<?>> next = new HashMap<>(current);
                next.putAll(narrowed.get());
                if (!wakes) {
                    assertThat(constraint.propagate(next)).as("%s re-run on its own narrowing of %s", constraint, current)
                            .contains(Map.of());
                    exercised++;
                }
                current = next;
            }
            if (constraint.propagate(current).filter(Map::isEmpty).isEmpty()) continue;

            // A change from elsewhere, to domains it is at its fixpoint on.
            Map<Variable<?>, Domain<?>> changed = new HashMap<>(current);
            boolean wakes = false;
            for (int k = 1 + random.nextInt(2); k > 0; k--) {
                Variable<?> variable = scope.get(random.nextInt(scope.size()));
                Domain<?> before = changed.get(variable);
                Domain<?> after = narrow(random, before);
                if (after == null) continue;
                changed.put(variable, after);
                wakes |= (constraint.wakeEvents(variable) & DomainEvent.between(current.get(variable), after)) != 0;
            }
            if (!wakes && !changed.equals(current)) {
                assertThat(constraint.propagate(changed)).as("%s after %s -> %s", constraint, current, changed)
                        .contains(Map.of());
                exercised++;
            }
        }
        assertThat(exercised).as("trials that skipped a wake-up: %d", exercised).isGreaterThan(TRIALS / 10);
    }

    private <T> List<Variable<T>> variables(int count) {
        List<Variable<T>> vars = new ArrayList<>();
        for (int i = 0; i < count; i++) vars.add(factory.create("x" + i));
        return vars;
    }

    private static Operator operator(Random random) {
        return OPERATORS[random.nextInt(OPERATORS.length)];
    }

    /** A range, or a set with holes, within [-4, 8]. */
    private static Domain<Integer> randomDomain(Random random) {
        int min = random.nextInt(7) - 4;
        int max = min + random.nextInt(6);
        if (random.nextBoolean()) return IntRangeDomain.of(min, max);
        List<Integer> values = new ArrayList<>();
        for (int v = min; v <= max; v++) if (v == min || v == max || random.nextBoolean()) values.add(v);
        return NumericDiscreteDomain.of(values.toArray(Integer[]::new));
    }

    /** A random non-empty set of a {@link #CIRCUIT_NODES}-node circuit's successors, a node's own index included. */
    private static Domain<Integer> successorDomain(Random random) {
        List<Integer> values = new ArrayList<>();
        for (int v = 0; v < CIRCUIT_NODES; v++) if (random.nextInt(2) == 0) values.add(v);
        if (values.isEmpty()) values.add(random.nextInt(CIRCUIT_NODES));
        return NumericDiscreteDomain.of(values.toArray(Integer[]::new));
    }

    /** One to three values within [0, 2], so variables often share a single value. */
    private static Domain<Integer> smallDomain(Random random) {
        int min = random.nextInt(3);
        return IntRangeDomain.of(min, Math.min(2, min + random.nextInt(3)));
    }

    /** A sub-interval of [-4, 8], or a point. */
    private static Domain<?> randomInterval(Random random) {
        double min = random.nextInt(13) - 4 + (random.nextBoolean() ? 0.5 : 0);
        return random.nextInt(8) == 0 ? IntervalDomain.of(min, min) : IntervalDomain.of(min, min + random.nextInt(6) + 0.25);
    }


    /**
     * A random non-empty strict subset of {@code domain}, or {@code null} if it has none: for an
     * interval, one bound moved in by a random fraction of its width.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Domain<?> narrow(Random random, Domain<?> narrowed) {
        if (narrowed instanceof IntervalDomain interval) {
            if (interval.isSingleton()) return null;
            double cut = (interval.max() - interval.min()) * random.nextDouble();
            return random.nextBoolean() ? IntervalDomain.of(interval.min() + cut, interval.max())
                    : IntervalDomain.of(interval.min(), interval.max() - cut);
        }
        DiscreteDomain<?> domain = (DiscreteDomain<?>) narrowed;
        if (domain.size() < 2) return null;
        List<?> values = domain.toList();
        DiscreteDomain.Builder builder = domain.toBuilder();
        int removed = 0;
        switch (random.nextInt(3)) {
            case 0 -> { builder.delete(values.get(0)); removed++; }                      // the lower bound
            case 1 -> { builder.delete(values.get(values.size() - 1)); removed++; }      // the upper bound
            default -> {                                                                 // interior values
                for (int i = 1; i < values.size() - 1; i++) {
                    if (random.nextBoolean()) { builder.delete(values.get(i)); removed++; }
                }
            }
        }
        return removed == 0 ? null : builder.build();
    }
}
