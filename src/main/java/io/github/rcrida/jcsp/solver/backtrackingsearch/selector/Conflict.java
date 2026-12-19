package io.github.rcrida.jcsp.solver.backtrackingsearch.selector;

import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * One inference failure, as the search reports it to an {@link AdaptiveVariableSelector}: inference
 * wiped out a domain after {@code decision} was assigned, giving {@code next}. {@code culprit} is the
 * constraint whose propagation emptied the domain, when the inference knows it (see {@link
 * ConsistencyResult#culprit()}); it may be a constraint the selector never saw, such as a nogood or
 * an objective cut.
 */
public record Conflict(@NonNull Variable<?> decision, @NonNull Assignment next, @Nullable Constraint culprit) {

    /** A failure with no culprit known. */
    public Conflict(@NonNull Variable<?> decision, @NonNull Assignment next) {
        this(decision, next, null);
    }
}
