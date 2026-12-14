package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.IncrementalPropagatable;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LinearBoundStateTest {
    private static final Operator[] OPERATORS = {Operator.EQ, Operator.LEQ, Operator.GEQ};
    private static final int STATEFUL = LinearBoundPropagation.MIN_STATEFUL_TERMS;

    @Test
    void linear_propagateFromUpdatedState_matchesPropagate() {
        Random random = new Random(20261214);
        for (int trial = 0; trial < 3000; trial++) {
            Variable.Factory factory = new Variable.Factory();
            List<Variable<Integer>> vars = variables(factory, STATEFUL + random.nextInt(4));
            Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
            for (Variable<Integer> v : vars) coefficients.put(v, random.nextInt(7) - 3);
            LinearBoundConstraint<Integer> constraint = LinearBoundConstraint.of(
                    coefficients, OPERATORS[random.nextInt(3)], random.nextInt(31) - 15);
            assertNarrowingSequenceMatches(constraint, vars, random);
        }
    }

    @Test
    void sum_propagateFromUpdatedState_matchesPropagate() {
        Random random = new Random(20261215);
        for (int trial = 0; trial < 3000; trial++) {
            Variable.Factory factory = new Variable.Factory();
            List<Variable<Integer>> vars = variables(factory, STATEFUL + random.nextInt(4));
            SumBoundConstraint<Integer> constraint = SumBoundConstraint.of(
                    new LinkedHashSet<>(vars), OPERATORS[random.nextInt(3)], random.nextInt(41) - 5);
            assertNarrowingSequenceMatches(constraint, vars, random);
        }
    }

    /**
     * From a state read on random domains, narrows some of them a few times over, each time updating
     * the state with what changed and then with what propagation itself narrowed, and compares
     * {@code propagateFrom} with {@code propagate} at every step.
     */
    private static void assertNarrowingSequenceMatches(IncrementalPropagatable<LinearBoundState> constraint,
                                                       List<Variable<Integer>> vars, Random random) {
        Map<Variable<?>, Domain<?>> domains = new HashMap<>();
        for (Variable<Integer> v : vars) domains.put(v, randomDomain(random));
        LinearBoundState state = constraint.initialState(domains);
        for (int step = 0; step < 4; step++) {
            Optional<Map<Variable<?>, Domain<?>>> expected = constraint.propagate(domains);
            assertThat(constraint.propagateFrom(domains, state)).isEqualTo(expected);
            if (expected.isEmpty()) return;
            domains.putAll(expected.get());
            for (Variable<?> v : expected.get().keySet()) constraint.update(state, v, domains);
            // Once more on the propagated domains, whose state's span bound is now stale.
            assertThat(constraint.propagateFrom(domains, state)).isEqualTo(constraint.propagate(domains));

            for (Variable<Integer> v : vars) {
                if (random.nextInt(3) != 0) continue;
                domains.put(v, narrowed((DiscreteDomain<Integer>) domains.get(v), random));
                constraint.update(state, v, domains);
            }
        }
    }

    private static List<Variable<Integer>> variables(Variable.Factory factory, int n) {
        List<Variable<Integer>> vars = new ArrayList<>();
        for (int i = 0; i < n; i++) vars.add(factory.create("x" + i));
        return vars;
    }

    /** An unbroken range or, as often, a set with gaps, within [-4, 6]. */
    private static DiscreteDomain<Integer> randomDomain(Random random) {
        int min = random.nextInt(7) - 4;
        int max = min + random.nextInt(5);
        if (random.nextBoolean()) return IntRangeDomain.of(min, max);
        List<Integer> values = new ArrayList<>();
        for (int v = min; v <= max; v++) if (v == min || random.nextBoolean()) values.add(v);
        return NumericDiscreteDomain.of(values.toArray(Integer[]::new));
    }

    /** {@code domain} with a random, non-empty subset of its values. */
    private static DiscreteDomain<Integer> narrowed(DiscreteDomain<Integer> domain, Random random) {
        List<Integer> values = domain.toList();
        List<Integer> kept = new ArrayList<>();
        for (Integer v : values) if (random.nextBoolean()) kept.add(v);
        if (kept.isEmpty()) kept.add(values.get(random.nextInt(values.size())));
        return NumericDiscreteDomain.of(kept.toArray(Integer[]::new));
    }

    @Test
    void update_termTurningRegular_thenIrregular_tracksCount() {
        Variable.Factory factory = new Variable.Factory();
        Variable<Integer> x = factory.create("x");
        Variable<Integer> y = factory.create("y");
        SumBoundConstraint<Integer> sum = SumBoundConstraint.of(Set.of(x, y), Operator.EQ, 4);
        Map<Variable<?>, Domain<?>> domains = new HashMap<>(Map.of(
                x, NumericDiscreteDomain.of(0, 2, 4), y, IntRangeDomain.of(0, 4)));
        LinearBoundState state = sum.initialState(domains);
        assertThat(state.irregular).isEqualTo(1);

        domains.put(x, IntRangeDomain.of(2, 2));
        sum.update(state, x, domains);
        assertThat(state.irregular).isZero();

        domains.put(y, NumericDiscreteDomain.of(0, 2));
        sum.update(state, y, domains);
        assertThat(state.irregular).isEqualTo(1);
        assertThat(sum.propagateFrom(domains, state)).isEqualTo(sum.propagate(domains));
    }

    @Test
    void copy_isIndependentOfTheOriginal() {
        Variable.Factory factory = new Variable.Factory();
        Variable<Integer> x = factory.create("x");
        Variable<Integer> y = factory.create("y");
        SumBoundConstraint<Integer> sum = SumBoundConstraint.of(Set.of(x, y), Operator.LEQ, 10);
        Map<Variable<?>, Domain<?>> domains = Map.of(x, IntRangeDomain.of(0, 5), y, NumericDiscreteDomain.of(1, 3));
        LinearBoundState state = sum.initialState(domains);
        LinearBoundState copy = state.copy();

        sum.update(copy, x, Map.of(x, IntRangeDomain.of(4, 4), y, NumericDiscreteDomain.of(1, 3)));

        assertThat(state.totalMin).isEqualTo(1);
        assertThat(copy.totalMin).isEqualTo(5);
        assertThat(state.maxContribs[0]).isEqualTo(5);
        assertThat(state.irregularTerms[1]).isTrue();
        assertThat(copy.irregularTerms[0]).isFalse();
    }

    @Test
    void keepsState_onlyForIntegralBoundsUnderBoundsOperatorsOverEnoughTerms() {
        Variable.Factory factory = new Variable.Factory();
        List<Variable<Integer>> wide = variables(factory, STATEFUL);
        Set<Variable<Integer>> enough = new LinkedHashSet<>(wide);
        Set<Variable<Integer>> tooFew = new LinkedHashSet<>(wide.subList(1, STATEFUL));
        Map<Variable<Integer>, Integer> weighted = new LinkedHashMap<>();
        for (Variable<Integer> v : wide) weighted.put(v, 2);
        Variable<Double> a = factory.create("a");
        Variable<Float> b = factory.create("b");

        assertThat(SumBoundConstraint.of(enough, Operator.LEQ, 3).keepsState()).isTrue();
        assertThat(SumBoundConstraint.of(tooFew, Operator.LEQ, 3).keepsState()).isFalse();
        assertThat(SumBoundConstraint.of(enough, Operator.NEQ, 3).keepsState()).isFalse();
        assertThat(SumBoundConstraint.of(Set.of(a), Operator.LEQ, 3.0).keepsState()).isFalse();
        assertThat(SumBoundConstraint.of(Set.of(b), Operator.LEQ, 3f).keepsState()).isFalse();

        assertThat(LinearBoundConstraint.of(weighted, Operator.GEQ, 3).keepsState()).isTrue();
        weighted.remove(wide.getFirst());
        assertThat(LinearBoundConstraint.of(weighted, Operator.GEQ, 3).keepsState()).isFalse();
        weighted.put(wide.getFirst(), 2);
        assertThat(LinearBoundConstraint.of(weighted, Operator.NEQ, 3).keepsState()).isFalse();
        assertThat(LinearBoundConstraint.of(Map.of(a, 2.0), Operator.LEQ, 3.0).keepsState()).isFalse();
        assertThat(LinearBoundConstraint.of(Map.of(b, 2f), Operator.LEQ, 3f).keepsState()).isFalse();
    }

    @Test
    void intTerms_outOfIndexOrder_failsItsAssertion() {
        List<Variable<Integer>> vars = variables(new Variable.Factory(), 3);
        List<Variable<Integer>> reversed = List.of(vars.get(2), vars.get(1), vars.get(0));

        assertThat(new LinearBoundPropagation.IntTerms<>(vars, new int[]{1, 1, 1}).position(vars.get(2))).isEqualTo(2);
        assertThatThrownBy(() -> new LinearBoundPropagation.IntTerms<>(reversed, new int[]{1, 1, 1}))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void intTerms_coefficientCountNotVariableCount_failsItsAssertion() {
        List<Variable<Integer>> vars = variables(new Variable.Factory(), 3);

        assertThatThrownBy(() -> new LinearBoundPropagation.IntTerms<>(vars, new int[]{1, 1}))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void propagateFrom_withoutAKeptState_isPropagate() {
        Variable.Factory factory = new Variable.Factory();
        Variable<Integer> x = factory.create("x");
        Variable<Integer> y = factory.create("y");
        Map<Variable<?>, Domain<?>> domains = Map.of(x, IntRangeDomain.of(2, 2), y, IntRangeDomain.of(0, 3));

        SumBoundConstraint<Integer> sum = SumBoundConstraint.of(Set.of(x, y), Operator.NEQ, 3);
        assertThat(sum.propagateFrom(domains, sum.initialState(domains))).isEqualTo(sum.propagate(domains))
                .hasValue(Map.of(y, NumericDiscreteDomain.of(0, 2, 3)));

        LinearBoundConstraint<Integer> linear = LinearBoundConstraint.of(Map.of(x, 1, y, 2), Operator.NEQ, 4);
        assertThat(linear.propagateFrom(domains, linear.initialState(domains))).isEqualTo(linear.propagate(domains))
                .hasValue(Map.of(y, NumericDiscreteDomain.of(0, 2, 3)));
    }
}
