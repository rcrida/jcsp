package io.github.rcrida.jcsp.domains;

import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A {@link DiscreteDomain} backed by a {@link Set}. Provides default implementations of all
 * {@link DiscreteDomain} methods in terms of {@link #values()}, so implementors only need to
 * supply that single method.
 */
public interface DiscreteSetDomain<T> extends DiscreteDomain<T> {

    Set<T> values();

    @Override
    default boolean contains(@Nullable Object value) {
        return value != null && values().contains(value);
    }

    @Override
    default boolean isEmpty() {
        return values().isEmpty();
    }

    @Override
    default int size() {
        return values().size();
    }

    @Override
    default Stream<T> stream() {
        return values().stream();
    }

    @Override
    default List<T> toList() {
        return List.copyOf(values());
    }

    /** Zero-copy override: {@link #values()} already is a {@link Collection}, so no copy is needed. */
    @Override
    default Collection<T> asCollection() {
        return values();
    }

    @Override
    default Builder<T> toBuilder() {
        return DiscreteDomain.DiscreteDomainBuilder.narrowing(values());
    }

    /**
     * Overrides {@link DiscreteDomain}'s {@code stream().findFirst()} default: {@link #values()}
     * gives direct access to the one element a singleton domain holds, so this is a plain iterator
     * grab rather than building a whole Stream pipeline -- found via JFR profiling to be, across its
     * many call sites (any code checking whether a variable is already decided), one of the largest
     * single allocation sources in a search-heavy set-CP solve.
     */
    @Override
    default Optional<T> singleValue() {
        return isSingleton() ? Optional.of(values().iterator().next()) : Optional.empty();
    }

    /**
     * Checked against any {@link DiscreteDomain}, not just another {@link DiscreteSetDomain} -- {@link
     * ObjectSingletonDomain} implements {@link DiscreteDomain} directly (not this interface, to avoid
     * materialising a throwaway {@code Set} on every hot-path check) but must still compare equal to
     * a {@link DiscreteSetDomain} holding the same single value, and vice versa; narrowing this check to
     * {@code DiscreteSetDomain} would make that comparison asymmetric depending on which side calls {@code
     * equals}, violating {@link Object#equals}'s contract. The common case -- comparing two {@link
     * DiscreteSetDomain}s -- stays on the direct {@link Set#equals} path; the {@code stream}/{@code allMatch}
     * fallback (needed since a non-{@link DiscreteSetDomain} {@link DiscreteDomain} has no {@link #values()}
     * to compare against directly) is only reached for the implementors that aren't a {@link
     * DiscreteSetDomain}: {@link ObjectSingletonDomain}, {@link ObjectEmptyDomain}, {@link
     * NumericSingletonDomain}, {@link NumericEmptyDomain}.
     */
    static boolean domainEquals(DiscreteSetDomain<?> self, Object o) {
        if (self == o) return true;
        if (o instanceof DiscreteSetDomain<?> setOther) {
            return self.values().equals(setOther.values());
        }
        return o instanceof DiscreteDomain<?> other
                && self.size() == other.size() && self.values().stream().allMatch(other::contains);
    }

    static int domainHashCode(DiscreteSetDomain<?> self) {
        return self.values().hashCode();
    }

    /** Shared {@code toString()} formatting for every {@link DiscreteSetDomain} record -- Object methods can't be interface defaults, so each implementor still overrides {@code toString()} itself and delegates here. */
    static String domainToString(DiscreteSetDomain<?> self) {
        if (self.values() instanceof OrderedValueSet<?> ordered && ordered.isRange()) return ordered.toString();
        return self.values().stream().map(Object::toString).collect(Collectors.joining(", ", "{", "}"));
    }
}
