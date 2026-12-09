package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.PropagatorState;
import io.github.rcrida.jcsp.domains.PropagatorStates;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.Map;
import java.util.Optional;

/**
 * A {@link Propagatable} that can propagate from a state it keeps up to date one variable at a time,
 * rather than reading its whole scope on every call. A fixpoint that can tell which variables changed
 * keeps that state in {@link PropagatorStates} between calls and across search nodes; any other
 * caller uses {@link #propagate(Map)}, which must give the same result.
 *
 * @param <S> the state
 */
public interface IncrementalPropagatable<S extends PropagatorState> extends Propagatable {

    /** The state for {@code domains}, read from the whole scope. */
    S initialState(Map<Variable<?>, Domain<?>> domains);

    /**
     * Brings {@code state} up to date with {@code variable}'s domain in {@code domains}, which may
     * be any variable of this constraint's scope. Repeating it, or naming a variable whose domain
     * has not changed, leaves the state as it was.
     */
    void update(S state, Variable<?> variable, Map<Variable<?>, Domain<?>> domains);

    /** {@link #propagate(Map)}, from a {@code state} that describes {@code domains}. */
    Optional<Map<Variable<?>, Domain<?>>> propagateFrom(Map<Variable<?>, Domain<?>> domains, S state);

    /**
     * Whether keeping a state pays for this constraint; when not, a fixpoint calls
     * {@link #propagate(Map)} and keeps none.
     */
    default boolean keepsState() {
        return true;
    }
}
