package io.github.rcrida.jcsp.solver.backtrackingsearch.order;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class DefaultValueOrdererTest {
    static Variable.Factory FACTORY = new Variable.Factory();
    static Domain DOMAIN = NumericDiscreteDomain.of(1, 2, 3);
    static Variable A = FACTORY.create("A");
    static Variable B = FACTORY.create("B");
    static ConstraintSatisfactionProblem CSP = ConstraintSatisfactionProblem.builder()
            .variableDomain(A, DOMAIN)
            .build();

    @Test
    void order() {
        assertThat(DefaultValueOrderer.INSTANCE.order(CSP, A, Assignment.empty()).toList()).isEqualTo(List.of(1, 2, 3));
    }

    @Test
    void order_unknownVariable() {
        assertThat(DefaultValueOrderer.INSTANCE.order(CSP, B, Assignment.empty())).isEmpty();
    }

    @Test
    void order_intervalDomain_singleton() {
        // Exercises the non-DiscreteDomain branch: singleValue().stream()
        Variable<Double> x = FACTORY.create("x_dvo");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntervalDomain.of(3.0, 3.0))
                .build();
        assertThat(DefaultValueOrderer.INSTANCE.order(csp, x, Assignment.empty()).toList()).isEqualTo(List.of(3.0));
    }
}
