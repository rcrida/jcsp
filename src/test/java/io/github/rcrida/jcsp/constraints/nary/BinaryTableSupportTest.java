package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class BinaryTableSupportTest {
    private final Variable.Factory variableFactory = new Variable.Factory();
    private final Variable<Integer> x = variableFactory.create("x");
    private final Variable<Integer> y = variableFactory.create("y");

    @Test
    void propagate_prunesExactlyWhatTheTupleIndexPrunes() {
        Random random = new Random(20261207);
        int infeasible = 0;
        int pruned = 0;
        for (int table = 0; table < 60; table++) {
            int xBase = random.nextInt(200) - 100;
            int yBase = random.nextInt(200) - 100;
            int xValues = 1 + random.nextInt(150);
            int yValues = 1 + random.nextInt(150);
            double density = 0.01 + random.nextDouble() * 0.2;
            Set<Valuation> tuples = new LinkedHashSet<>();
            for (int a = 0; a < xValues; a++) {
                for (int b = 0; b < yValues; b++) {
                    if (random.nextDouble() < density) tuples.add(Valuation.of(Map.of(x, xBase + 2 * a, y, yBase + b)));
                }
            }
            if (tuples.isEmpty()) tuples.add(Valuation.of(Map.of(x, xBase, y, yBase)));
            NaryTuplesConstraint constraint = NaryTuplesConstraint.of(tuples);
            for (int draw = 0; draw < 25; draw++) {
                Map<Variable<?>, Domain<?>> domains = Map.of(
                        x, randomDomain(random, xBase - 3, xBase + 2 * xValues + 3),
                        y, randomDomain(random, yBase - 3, yBase + yValues + 3));
                Optional<Map<Variable<?>, Domain<?>>> binary = constraint.propagate(domains);
                Optional<Map<Variable<?>, Domain<?>>> byTuples = constraint.propagateByTuples(domains);
                assertThat(binary.map(BinaryTableSupportTest::values)).isEqualTo(byTuples.map(BinaryTableSupportTest::values));
                if (binary.isEmpty()) infeasible++;
                else if (!binary.get().isEmpty()) pruned++;
            }
        }
        assertThat(infeasible).isPositive();
        assertThat(pruned).isPositive();
    }

    @Test
    void propagate_prunesAValueOfATypeTheTableNeverUses() {
        Variable<Object> mixed = variableFactory.create("mixed");
        NaryTuplesConstraint constraint = NaryTuplesConstraint.of(Set.of(
                Valuation.of(Map.of(mixed, 1, y, 2)), Valuation.of(Map.of(mixed, 3, y, 4))));
        Map<Variable<?>, Domain<?>> domains = Map.of(mixed, DiscreteDomain.<Object>of(1, "a"), y, IntRangeDomain.of(1, 4));

        assertThat(constraint.propagate(domains).map(BinaryTableSupportTest::values))
                .contains(Map.of(mixed, Set.of(1), y, Set.of(2)));
    }

    @Test
    void of_declinesAnythingButTwoVariablesOfNarrowlySpreadIntegers() {
        Variable<Object> word = variableFactory.create("word");
        Variable<Integer> z = variableFactory.create("z");

        assertThat(BinaryTableSupport.of(List.of(x, y), List.of(Valuation.of(Map.of(x, 0, y, BinaryTableSupport.MAX_SPAN - 1)))))
                .isPresent();
        assertThat(BinaryTableSupport.of(List.of(x, y), List.of(
                Valuation.of(Map.of(x, 0, y, 0)), Valuation.of(Map.of(x, BinaryTableSupport.MAX_SPAN, y, 0))))).isEmpty();
        assertThat(BinaryTableSupport.of(List.of(word, y), List.of(Valuation.of(Map.of(word, "a", y, 0))))).isEmpty();
        assertThat(BinaryTableSupport.of(List.of(x, word), List.of(Valuation.of(Map.of(x, 0, word, "a"))))).isEmpty();
        assertThat(BinaryTableSupport.of(List.of(x, y, z), List.of(Valuation.of(Map.of(x, 0, y, 0, z, 0))))).isEmpty();
    }

    @Test
    void propagate_aTableOfWordsStillPropagatesByTuples() {
        Variable<Object> word = variableFactory.create("word");
        NaryTuplesConstraint constraint = NaryTuplesConstraint.of(Set.of(
                Valuation.of(Map.of(word, "a", y, 1)), Valuation.of(Map.of(word, "b", y, 2))));
        Map<Variable<?>, Domain<?>> domains = Map.of(word, DiscreteDomain.<Object>of("a", "b"), y, IntRangeDomain.of(1, 1));

        assertThat(constraint.propagate(domains).map(BinaryTableSupportTest::values)).contains(Map.of(word, Set.of("a")));
    }

    private static DiscreteDomain<Integer> randomDomain(Random random, int min, int max) {
        List<Integer> values = new ArrayList<>();
        double keep = random.nextDouble();
        for (int value = min; value <= max; value++) if (random.nextDouble() < keep) values.add(value);
        if (values.isEmpty()) values.add(min + random.nextInt(max - min + 1));
        return NumericDiscreteDomain.of(values.toArray(new Integer[0]));
    }

    private static Map<Variable<?>, Set<Object>> values(Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Set<Object>> values = new HashMap<>();
        domains.forEach((variable, domain) -> values.put(variable, new HashSet<>(((DiscreteDomain<?>) domain).toList())));
        return values;
    }
}
