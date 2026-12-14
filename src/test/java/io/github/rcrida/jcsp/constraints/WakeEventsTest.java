package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link Propagatable#wakeEvents}' contract, checked on random domains for every constraint that
 * declares events narrower than {@link DomainEvent#ANY}: a change raising none of a constraint's events
 * leaves it narrowing nothing, whether the change came from elsewhere or from the constraint itself.
 */
class WakeEventsTest {
    private static final Operator[] OPERATORS = Operator.values();
    private static final int TRIALS = 4000;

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
    void sumBound() {
        check(random -> SumBoundConstraint.of(new LinkedHashSet<>(variables(2 + random.nextInt(9))),
                operator(random), random.nextInt(40)));
    }

    @Test
    void linearBound() {
        check(random -> {
            Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
            for (Variable<Integer> variable : variables(2 + random.nextInt(9))) {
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
        Random random = new Random(20260830);
        int exercised = 0;
        for (int trial = 0; trial < TRIALS; trial++) {
            factory = new Variable.Factory();
            Propagatable constraint = constraints.apply(random);
            List<Variable<?>> scope = new ArrayList<>(((Constraint) constraint).getVariables());
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (Variable<?> variable : scope) domains.put(variable, randomDomain(random));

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
                Domain<?> after = narrow(random, (DiscreteDomain<?>) before);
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
        assertThat(exercised).as("trials that skipped a wake-up").isGreaterThan(TRIALS / 10);
    }

    private List<Variable<Integer>> variables(int count) {
        List<Variable<Integer>> vars = new ArrayList<>();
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

    /** A random non-empty strict subset of {@code domain}, or {@code null} if it has none. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Domain<?> narrow(Random random, DiscreteDomain<?> domain) {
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
