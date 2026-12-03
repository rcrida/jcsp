package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PropagationResultTest {
    final Variable.Factory F = new Variable.Factory();
    final Variable<Integer> x = F.create("x");

    @Test
    void feasible_isNotInfeasibleAndCarriesItsDomains() {
        var result = PropagationResult.feasible(Map.of(x, IntRangeDomain.of(1, 2)));

        assertThat(result.isInfeasible()).isFalse();
        assertThat(result.updatedDomains()).containsEntry(x, IntRangeDomain.of(1, 2));
        assertThat(result.reason()).isNull();
    }

    @Test
    void feasible_copiesTheDomainsItIsGiven() {
        Map<Variable<?>, Domain<?>> domains = new HashMap<>();
        domains.put(x, IntRangeDomain.of(1, 2));
        var result = PropagationResult.feasible(domains);

        domains.put(x, IntRangeDomain.of(1, 1));

        assertThat(result.updatedDomains()).containsEntry(x, IntRangeDomain.of(1, 2));
    }

    @Test
    void infeasible_hasNoDomainsAndCarriesItsReason() {
        NogoodConstraint nogood = GroundNogoodConstraint.of(Map.of(x, 1));
        var result = PropagationResult.infeasible(nogood);

        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.updatedDomains()).isNull();
        assertThat(result.reason()).isSameAs(nogood);
    }

    @Test
    void infeasible_withoutReason_leavesTheFallbackToTheCaller() {
        var result = PropagationResult.infeasible(null);

        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isNull();
    }
}
