package io.github.rcrida.jcsp.domains;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Represents a domain containing the two boolean values {@code true} and {@code false}.
 */
public record BooleanDomain() implements DiscreteSetDomain<Boolean> {
    public static final BooleanDomain INSTANCE = new BooleanDomain();

    /** Ascending, as numeric domains are: {@code false} is tried first. */
    private static final Set<Boolean> BOOLEAN_VALUES =
            Collections.unmodifiableSequencedSet(new LinkedHashSet<>(List.of(false, true)));

    /** The narrowed domain containing only {@code true} -- an {@link ObjectSingletonDomain}, not a {@link BooleanDomain}. */
    public static final DiscreteDomain<Boolean> TRUE_ONLY = INSTANCE.toBuilder().delete(false).build();
    /** The narrowed domain containing only {@code false} -- an {@link ObjectSingletonDomain}, not a {@link BooleanDomain}. */
    public static final DiscreteDomain<Boolean> FALSE_ONLY = INSTANCE.toBuilder().delete(true).build();

    @Override
    public Set<Boolean> values() {
        return BOOLEAN_VALUES;
    }

    @Override
    public boolean equals(Object o) { return DiscreteSetDomain.domainEquals(this, o); }

    @Override
    public int hashCode() { return DiscreteSetDomain.domainHashCode(this); }

    @Override
    public String toString() {
        return "{true, false}";
    }
}
