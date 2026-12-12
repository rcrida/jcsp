package io.github.rcrida.jcsp.solver.tree.decomposition;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.rcrida.jcsp.assignments.Valuation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class AssignmentDomainTest {
    final Variable.Factory VARIABLE_FACTORY = new Variable.Factory();
    Variable<Integer> variable1 = VARIABLE_FACTORY.create("V1");
    Variable<String> variable2 = VARIABLE_FACTORY.create("V2");
    Variable<Boolean> variable3 = VARIABLE_FACTORY.create("V3");
    Domain<Integer> domain1 = NumericDiscreteDomain.of(1, 2);
    Domain<String> domain2 = DiscreteDomain.of("a", "b");
    Domain<Boolean> domain3 = DiscreteDomain.of(true, false);
    ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
            .variableDomain(variable1, domain1)
            .variableDomain(variable2, domain2)
            .variableDomain(variable3, domain3)
            .biPredicateConstraint(variable1, variable2, (Integer v1, String v2) -> !(v1 == 1 && v2.equals("b")))
            .biPredicateConstraint(variable2, variable3, (String v2, Boolean v3) -> !(v2.equals("a") && v3))
            .build();
    AssignmentDomain assignmentDomain;

    @BeforeEach
    void setUp() {
        assignmentDomain = new AssignmentDomain(
                Map.<Variable<?>, Domain<?>>of(variable1, domain1, variable2, domain2, variable3, domain3), csp);
    }

    @Test
    void valuesComeInTheGivenOrder_theFirstVariableVaryingSlowest() {
        var unconstrained = ConstraintSatisfactionProblem.builder()
                .variableDomain(variable1, domain1)
                .variableDomain(variable2, domain2)
                .build();
        var domains = new LinkedHashMap<Variable<?>, Domain<?>>();
        domains.put(variable2, domain2);
        domains.put(variable1, domain1);

        assertThat(new AssignmentDomain(domains, unconstrained).toList()).containsExactly(
                Valuation.of(Map.of(variable2, "a", variable1, 1)),
                Valuation.of(Map.of(variable2, "a", variable1, 2)),
                Valuation.of(Map.of(variable2, "b", variable1, 1)),
                Valuation.of(Map.of(variable2, "b", variable1, 2)));
    }

    @Test
    void of_notCancelled_enumeratesExactlyAsTheConstructorDoes() {
        var domains = Map.<Variable<?>, Domain<?>>of(variable1, domain1, variable2, domain2, variable3, domain3);

        assertThat(AssignmentDomain.of(domains, csp, Cancellation.NEVER))
                .contains(assignmentDomain);
    }

    @Test
    void of_cancelled_abandonsTheEnumeration() {
        // The enumeration is bounded but can run far longer than any caller's time limit -- a
        // clique's combination count is capped at a million, each combination costing a full
        // consistency pass -- so it has to be interruptible rather than merely finite.
        var domains = Map.<Variable<?>, Domain<?>>of(variable1, domain1, variable2, domain2, variable3, domain3);
        var cancellation = new Cancellation();
        cancellation.cancel();

        assertThat(AssignmentDomain.of(domains, csp, cancellation)).isEmpty();
    }

    @Test
    void stream() {
        assertThat(assignmentDomain.stream()).containsOnly(
                Assignment.of(Map.<Variable<?>, Object>of(variable1, 1, variable2, "a", variable3, false)),
                Assignment.of(Map.<Variable<?>, Object>of(variable1, 2, variable2, "a", variable3, false)),
                Assignment.of(Map.<Variable<?>, Object>of(variable1, 2, variable2, "b", variable3, true)),
                Assignment.of(Map.<Variable<?>, Object>of(variable1, 2, variable2, "b", variable3, false))
        );
    }

    @Test
    void testToString() {
        // values() is backed by a HashSet, and each Assignment's own field order comes from an
        // unspecified-order Map internally, so neither element order nor per-element field order is
        // guaranteed -- check the "{elem, elem, ...}" structure and content instead of one literal
        // string.
        List<String> expectedElements = assignmentDomain.values().stream().map(Object::toString).toList();

        String actual = assignmentDomain.toString();
        assertThat(actual).startsWith("{").endsWith("}");
        String inner = actual.substring(1, actual.length() - 1);
        List<String> actualElements = List.of(inner.split("(?<=}), (?=\\{)"));
        assertThat(actualElements).containsExactlyInAnyOrderElementsOf(expectedElements);
    }
}
