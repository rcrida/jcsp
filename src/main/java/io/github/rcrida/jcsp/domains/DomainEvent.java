package io.github.rcrida.jcsp.domains;

import org.jspecify.annotations.NonNull;

/**
 * The ways a domain can narrow, as bits of an {@code int} mask: what a change to a variable raises,
 * and what a propagator {@linkplain io.github.rcrida.jcsp.constraints.Propagatable#wakeEvents is woken
 * by}. Every change raises {@link #REMOVE}; the others refine it.
 */
public final class DomainEvent {
    /** Some value was removed. Raised by every change. */
    public static final int REMOVE = 1;
    /** The lower bound rose: exact for a {@link NumericDomain}, assumed on any change to another domain. */
    public static final int MIN = 2;
    /** The upper bound fell: exact for a {@link NumericDomain}, assumed on any change to another domain. */
    public static final int MAX = 4;
    /** The domain became a single value. */
    public static final int INSTANTIATE = 8;
    /** Every event: what any change can raise. */
    public static final int ANY = REMOVE | MIN | MAX | INSTANTIATE;

    private DomainEvent() {}

    /**
     * The events raised by narrowing {@code before} to {@code after}: none when they are the same
     * object. A different but equal object raises {@link #REMOVE}, which over-reports and never
     * under-reports. So does a domain that isn't a {@link NumericDomain}, which raises both
     * {@link #MIN} and {@link #MAX}: its values may still be ordered, by a propagator that scans for
     * them, but finding its bounds here would cost that scan on every change.
     */
    public static int between(@NonNull Domain<?> before, @NonNull Domain<?> after) {
        if (before == after) return 0;
        if (after.isEmpty()) return ANY;
        int events = REMOVE;
        if (after.isSingleton() && !before.isSingleton()) events |= INSTANTIATE;
        if (!(after instanceof NumericDomain<?> narrowed)) return events | MIN | MAX;
        var wider = (NumericDomain<?>) before;   // a narrowing keeps its domain's kind
        if (narrowed.getMin().doubleValue() > wider.getMin().doubleValue()) events |= MIN;
        if (narrowed.getMax().doubleValue() < wider.getMax().doubleValue()) events |= MAX;
        return events;
    }
}
