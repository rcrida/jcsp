package io.github.rcrida.jcsp.consistency;

import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.Set;

/**
 * What one in-place {@linkplain ConstraintConsistency#narrow(io.github.rcrida.jcsp.ConstraintSatisfactionProblem,
 * java.util.Map, java.util.Map, Set, io.github.rcrida.jcsp.control.Cancellation) narrowing} pass did:
 * the variables whose domains it changed, or {@code null} if it failed, with the constraint that
 * failed when the pass knows it -- see {@link ConsistencyResult#culprit()}.
 */
public record Narrowing(@Nullable Set<Variable<?>> changed, @Nullable Constraint culprit) {

    /** A failure with no culprit named. */
    public static final Narrowing FAILED = new Narrowing(null, null);

    /** {@code changed}, or {@link #FAILED} when it is empty. */
    public static Narrowing of(Optional<Set<Variable<?>>> changed) {
        return changed.map(Narrowing::changedOnly).orElse(FAILED);
    }

    /** A success that changed {@code changed}. */
    public static Narrowing changedOnly(Set<Variable<?>> changed) {
        return new Narrowing(changed, null);
    }

    /** A failure that {@code culprit} detected. */
    public static Narrowing failedBy(@Nullable Constraint culprit) {
        return new Narrowing(null, culprit);
    }

    public boolean isInfeasible() {
        return changed == null;
    }
}
