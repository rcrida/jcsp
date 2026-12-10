package io.github.rcrida.jcsp.domains;

import java.util.ArrayList;
import java.util.List;

/**
 * Object domains holding numbers, which {@link DiscreteDomain#of} refuses: the only way one arises is
 * narrowing a mixed domain, so that is how these are made. For tests of the fallbacks numeric
 * propagators keep for a discrete domain that is not a {@link NumericDomain}.
 */
public final class ObjectDomains {
    private static final Object OTHER = new Object();

    private ObjectDomains() {}

    @SafeVarargs
    @SuppressWarnings("unchecked")
    public static <T> DiscreteDomain<T> holding(T... values) {
        List<Object> mixed = new ArrayList<>(List.of(values));
        mixed.add(OTHER);
        DiscreteDomain.Builder<Object> builder = DiscreteDomain.of(mixed.toArray()).toBuilder();
        builder.delete(OTHER);
        return (DiscreteDomain<T>) builder.build();
    }
}
