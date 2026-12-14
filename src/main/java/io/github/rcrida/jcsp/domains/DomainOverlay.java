package io.github.rcrida.jcsp.domains;

import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.AbstractMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Read-only {@link Map} view of a base domain map with a small set of narrowings layered over it:
 * {@link #get} returns an {@code updates} entry when one exists, else the {@code base} entry.
 * Lets a propagator that runs sub-propagators to a shared fixpoint hand each one a complete
 * {@code Map<Variable, Domain>} without copying the whole problem's domains per call — the
 * narrowings alone are carried, and they double as the diff to return.
 * <p>
 * {@code updates} is read live rather than snapshotted, so a caller may keep narrowing through the
 * same overlay instance. {@link #entrySet} materializes a merged map on each call and is not on any
 * propagation path (no {@link Propagatable} implementation iterates the domains map it is handed);
 * it exists so the view stays a correct {@link Map} for any caller that does.
 */
public final class DomainOverlay extends AbstractMap<Variable<?>, Domain<?>> {
    private final Map<Variable<?>, Domain<?>> base;
    private final Map<Variable<?>, Domain<?>> updates;
    private @Nullable PropagatorStates runStates;
    /** The variables whose change a diff against {@link #base} may not show, or {@code null} if unknown. */
    private final @Nullable Set<Variable<?>> declared;

    private DomainOverlay(Map<Variable<?>, Domain<?>> base, Map<Variable<?>, Domain<?>> updates,
                          @Nullable Set<Variable<?>> declared) {
        this.base = base;
        this.updates = updates;
        this.declared = declared;
    }

    /** View of {@code base} with {@code updates} layered over it; neither map is copied. */
    public static DomainOverlay of(@NonNull Map<Variable<?>, Domain<?>> base,
                                   @NonNull Map<Variable<?>, Domain<?>> updates) {
        return new DomainOverlay(base, updates, null);
    }

    /**
     * As {@link #of(Map, Map)}, for a fixpoint run that {@linkplain #tracksEvents tracks events}:
     * every propagator is at its fixpoint on {@code base}, except over {@code declared}, the variables
     * whose change a diff against {@code base} may not show.
     */
    public static DomainOverlay of(@NonNull Map<Variable<?>, Domain<?>> base,
                                   @NonNull Map<Variable<?>, Domain<?>> updates,
                                   @NonNull Set<Variable<?>> declared) {
        return new DomainOverlay(base, updates, declared);
    }

    /** Whether {@link #eventsSinceBase} can be told apart from {@link DomainEvent#ANY}. */
    public boolean tracksEvents() {
        return declared != null;
    }

    /**
     * The events a change to {@code variable} raised since {@code base}: {@link DomainEvent#ANY} when
     * that can't be told, because this view {@linkplain #tracksEvents doesn't track events}, the
     * variable is declared, or no change shows.
     */
    public int eventsSinceBase(@NonNull Variable<?> variable) {
        if (declared == null || declared.contains(variable)) return DomainEvent.ANY;
        int events = DomainEvent.between(base.get(variable), get(variable));
        return events == 0 ? DomainEvent.ANY : events;
    }

    /** Whether this view layers its updates over exactly {@code domains}. */
    public boolean isOver(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return base == domains;
    }

    /**
     * The states a fixpoint run through this view collects for {@code owner}'s graph, begun on first
     * use. A run is over one graph, so a different owner starts afresh.
     */
    public PropagatorStates runStates(PropagatorStates.@NonNull Owner owner) {
        if (runStates == null || runStates.owner() != owner) runStates = PropagatorStates.forRun(owner);
        return runStates;
    }

    /** The states collected through {@link #runStates}, or {@code null} if none were. */
    public @Nullable PropagatorStates collectedStates() {
        return runStates;
    }

    @Override
    public @Nullable Domain<?> get(Object key) {
        Domain<?> updated = updates.get(key);
        return updated != null ? updated : base.get(key);
    }

    @Override
    public @NonNull Set<Entry<Variable<?>, Domain<?>>> entrySet() {
        Map<Variable<?>, Domain<?>> merged = new LinkedHashMap<>(base);
        merged.putAll(updates);
        return merged.entrySet();
    }
}
