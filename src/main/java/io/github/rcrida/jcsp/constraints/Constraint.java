package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

import java.util.Set;

/**
 * Represents a constraint in a constraint satisfaction problem (CSP).
 * A constraint defines a condition or restriction on the values that
 * a set of variables can take. Implementations of this interface provide
 * the specific logic for evaluating whether an assignment satisfies the constraint.
 */
public interface Constraint {
    /**
     * Whether {@code assignment}'s values satisfy this constraint. Takes a {@link Valuation} because
     * satisfaction depends on values alone, so an {@link Assignment}
     * and a plain valuation of the same values are judged alike.
     */
    boolean isSatisfiedBy(@NonNull Valuation assignment);
    String getRelation();

    /**
     * The variables this constraint is over, iterated in a fixed order: ascending
     * {@link Variable#getIndex()} for an n-ary constraint, left then right for a binary one. The base
     * classes narrow it to a {@link java.util.SequencedSet}.
     */
    Set<Variable<?>> getVariables();
}
