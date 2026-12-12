package io.github.rcrida.jcsp.solver.tree.sorter;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.binary.Arc;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.DOMAIN;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.NSW;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.NT;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.Q;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.V;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.WA;

public class BFSTopologicalSorterTest {
    ConstraintSatisfactionProblem australiaWithoutSA = ConstraintSatisfactionProblem.builder()
            .variableDomain(WA, DOMAIN)
            .variableDomain(NT, DOMAIN)
            .variableDomain(Q, DOMAIN)
            .variableDomain(NSW, DOMAIN)
            .variableDomain(V, DOMAIN)
            .notEqualsConstraint(WA, NT)
            .notEqualsConstraint(NT, Q)
            .notEqualsConstraint(Q, NSW)
            .notEqualsConstraint(NSW, V)
            .build();

    @Test
    void sort() {
        assertThat(BFSTopologicalSorter.INSTANCE.sort(australiaWithoutSA, WA))
                .isEqualTo(List.of(Arc.of(WA, NT), Arc.of(NT, Q), Arc.of(Q, NSW), Arc.of(NSW, V)));
        assertThat(BFSTopologicalSorter.INSTANCE.sort(australiaWithoutSA, V))
                .isEqualTo(List.of(Arc.of(V, NSW), Arc.of(NSW, Q), Arc.of(Q, NT), Arc.of(NT, WA)));
        // NT's two neighbours are taken in index order, WA before Q, whatever their hash order.
        assertThat(BFSTopologicalSorter.INSTANCE.sort(australiaWithoutSA, NT))
                .isEqualTo(List.of(Arc.of(NT, WA), Arc.of(NT, Q), Arc.of(Q, NSW), Arc.of(NSW, V)));
    }

    @Test
    void sort_assertIsTree() {
        assertThatThrownBy(() -> BFSTopologicalSorter.INSTANCE.sort(ConstraintSatisfactionProblem.builder().build(), WA))
                .isInstanceOf(AssertionError.class);
    }
}
