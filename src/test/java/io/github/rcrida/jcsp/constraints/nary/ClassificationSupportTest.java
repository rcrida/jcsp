package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class ClassificationSupportTest {
    private final Variable.Factory factory = new Variable.Factory();

    @Test
    void classifyValue_agreesWithClassifyingByEquality() {
        Random random = new Random(43);
        List<Variable<?>> variables = new ArrayList<>();
        for (int i = 0; i < 6; i++) variables.add(factory.create("v" + i));
        for (int trial = 0; trial < 300; trial++) {
            Map<Variable<?>, Domain<?>> domains = new HashMap<>();
            for (Variable<?> variable : variables) domains.put(variable, randomDomain(random));
            Object value = random.nextInt(8) == 0 ? (Object) 2L : (Object) random.nextInt(5);

            var byValue = ClassificationSupport.classifyValue(variables, value, domains);
            var byEquality = ClassificationSupport.classify(variables, value::equals, domains);
            assertThat(byValue).as("trial %d, value %s, domains %s", trial, value, domains).isEqualTo(byEquality);
        }
    }

    @Test
    void classify_sortsEachVariableByHowManyOfItsValuesMatch() {
        Variable<Integer> all = factory.create("all"), some = factory.create("some"), none = factory.create("none");
        Map<Variable<?>, Domain<?>> domains = Map.of(all, NumericDiscreteDomain.of(2, 4),
                some, NumericDiscreteDomain.of(1, 2), none, NumericDiscreteDomain.of(1, 3));

        var c = ClassificationSupport.<Integer>classify(List.of(all, some, none), v -> v % 2 == 0, domains);

        assertThat(c.definite()).containsExactly(all);
        assertThat(c.possible()).containsExactly(some);
        assertThat(c.impossible()).containsExactly(none);
    }

    private static Domain<?> randomDomain(Random random) {
        return switch (random.nextInt(4)) {
            case 0 -> {
                int min = random.nextInt(4);
                yield IntRangeDomain.of(min, min + random.nextInt(3));
            }
            case 1 -> NumericDiscreteDomain.of(random.nextInt(5));
            case 2 -> NumericDiscreteDomain.of(random.nextInt(5), random.nextInt(5));
            default -> {
                List<Integer> values = new ArrayList<>();
                for (int v = 0; v < 5; v++) if (random.nextBoolean()) values.add(v);
                yield NumericDiscreteDomain.of(values.toArray(Integer[]::new));
            }
        };
    }
}
