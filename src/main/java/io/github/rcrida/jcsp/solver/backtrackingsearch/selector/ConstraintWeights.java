package io.github.rcrida.jcsp.solver.backtrackingsearch.selector;

import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

/**
 * dom/wdeg's constraint weights, as a {@link ConflictCredit} raises them. Each variable of a
 * constraint counts the constraint's weight, plus its own share of it, towards its weighted degree.
 */
public interface ConstraintWeights {

    /**
     * Raises by one the weight of every constraint on {@code variable} that still has another
     * variable unassigned in {@code assignment}; nothing if {@code variable} is in no weighted
     * constraint.
     */
    void incrementActiveOn(@NonNull Variable<?> variable, @NonNull Assignment assignment);

    /**
     * Raises by one the weight of {@code constraint}, the very instance the weights were built from:
     * whether it is one, and so was raised.
     */
    boolean increment(@NonNull Constraint constraint);

    /**
     * Raises each variable's own share of {@code constraint}, the very instance the weights were
     * built from, by what {@code share} gives it: whether it is one, and so was raised.
     */
    boolean increment(@NonNull Constraint constraint, @NonNull Share share);

    /** How much one variable's share of a constraint's weight rises. */
    @FunctionalInterface
    interface Share {
        double of(@NonNull Variable<?> variable);
    }
}
