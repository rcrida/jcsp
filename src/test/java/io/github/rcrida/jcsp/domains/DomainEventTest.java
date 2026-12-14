package io.github.rcrida.jcsp.domains;

import org.junit.jupiter.api.Test;

import static io.github.rcrida.jcsp.domains.DomainEvent.ANY;
import static io.github.rcrida.jcsp.domains.DomainEvent.INSTANTIATE;
import static io.github.rcrida.jcsp.domains.DomainEvent.MAX;
import static io.github.rcrida.jcsp.domains.DomainEvent.MIN;
import static io.github.rcrida.jcsp.domains.DomainEvent.REMOVE;
import static org.assertj.core.api.Assertions.assertThat;

class DomainEventTest {

    @Test
    void sameDomain_raisesNothing() {
        Domain<Integer> domain = IntRangeDomain.of(1, 5);
        assertThat(DomainEvent.between(domain, domain)).isZero();
    }

    @Test
    void emptied_raisesEverything() {
        assertThat(DomainEvent.between(IntRangeDomain.of(1, 5), NumericEmptyDomain.instance())).isEqualTo(ANY);
    }

    @Test
    void interiorValueRemoved_raisesOnlyRemove() {
        assertThat(DomainEvent.between(IntRangeDomain.of(1, 5), NumericDiscreteDomain.of(1, 2, 4, 5)))
                .isEqualTo(REMOVE);
    }

    @Test
    void boundsMoved_raiseTheirSide() {
        assertThat(DomainEvent.between(IntRangeDomain.of(1, 5), IntRangeDomain.of(2, 5))).isEqualTo(REMOVE | MIN);
        assertThat(DomainEvent.between(IntRangeDomain.of(1, 5), IntRangeDomain.of(1, 4))).isEqualTo(REMOVE | MAX);
        assertThat(DomainEvent.between(IntervalDomain.of(0, 1), IntervalDomain.of(0.5, 0.75)))
                .isEqualTo(REMOVE | MIN | MAX);
    }

    @Test
    void becomingASingleValue_raisesInstantiate() {
        assertThat(DomainEvent.between(IntRangeDomain.of(1, 5), IntRangeDomain.of(3, 3)))
                .isEqualTo(REMOVE | MIN | MAX | INSTANTIATE);
    }

    @Test
    void aDomainWithoutNumericBounds_mayHaveMovedEitherBound() {
        assertThat(DomainEvent.between(DiscreteDomain.of("a", "b", "c"), DiscreteDomain.of("a", "c")))
                .isEqualTo(REMOVE | MIN | MAX);
        assertThat(DomainEvent.between(DiscreteDomain.of("a", "b"), DiscreteDomain.of("a")))
                .isEqualTo(ANY);
    }

    @Test
    void anEqualButDifferentObject_overReportsAsRemove() {
        assertThat(DomainEvent.between(IntRangeDomain.of(3, 3), NumericDiscreteDomain.of(3))).isEqualTo(REMOVE);
    }
}
