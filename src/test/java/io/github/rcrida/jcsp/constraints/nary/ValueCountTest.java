package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ValueCountTest {
    private final Variable.Factory factory = new Variable.Factory();

    @Test
    void update_everyChangeOfClass_agreesWithAFreshRead() {
        Variable<Integer> x = factory.create("x"), y = factory.create("y"), other = factory.create("other");
        var scope = new ValueCount.Scope(List.of(x, y));
        Domain<?> definite = IntRangeDomain.of(1, 1), possible = IntRangeDomain.of(0, 1), impossible = IntRangeDomain.of(2, 3);
        List<Domain<?>> classes = List.of(definite, possible, impossible);
        Map<Variable<?>, Domain<?>> domains = new HashMap<>(Map.of(x, possible, y, definite, other, impossible));
        for (Domain<?> from : classes) {
            for (Domain<?> to : classes) {
                domains.put(x, from);
                ValueCount.State state = ValueCount.initialState(scope, 1, domains);
                domains.put(x, to);
                ValueCount.update(state, scope, 1, x, domains);
                ValueCount.update(state, scope, 1, other, domains);
                ValueCount.State fresh = ValueCount.initialState(scope, 1, domains);
                assertThat(state.definite()).isEqualTo(fresh.definite());
                assertThat(state.reachable()).isEqualTo(fresh.reachable());
                assertThat(ValueCount.<Integer>possible(state, scope)).isEqualTo(ValueCount.<Integer>possible(fresh, scope));
            }
        }
    }

    @Test
    void copy_isIndependentOfTheOriginal() {
        Variable<Integer> x = factory.create("x");
        var scope = new ValueCount.Scope(List.of(x));
        Map<Variable<?>, Domain<?>> domains = new HashMap<>(Map.of(x, IntRangeDomain.of(0, 1)));
        ValueCount.State original = ValueCount.initialState(scope, 1, domains);
        ValueCount.State copy = original.copy();
        domains.put(x, IntRangeDomain.of(1, 1));
        ValueCount.update(copy, scope, 1, x, domains);
        assertThat(copy.definite()).isEqualTo(1);
        assertThat(original.definite()).isZero();
        assertThat(original.reachable()).isEqualTo(1);
    }
}
