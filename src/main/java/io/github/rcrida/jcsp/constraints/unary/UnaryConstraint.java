package io.github.rcrida.jcsp.constraints.unary;

import lombok.Value;
import lombok.experimental.NonFinal;
import lombok.experimental.SuperBuilder;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.variables.Scope;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.SequencedSet;
import java.util.Set;

/**
 * Abstract base class for unary constraints in a constraint satisfaction problem (CSP).
 * A unary constraint applies to a single variable and defines a condition that must be met
 * for an assignment to satisfy the constraint.
 */
@Value
@NonFinal
@SuperBuilder
public abstract class UnaryConstraint<T> implements Constraint {
    @NonNull
    Variable<T> variable;

    @Override
    public final boolean isSatisfiedBy(@NonNull Valuation assignment) {
        return assignment.getValue(variable)
                .map(this::checkValue)
                .orElse(true);
    }

    /**
     * Checks this constraint against a raw domain value without requiring an intermediate
     * {@link Assignment}. The unchecked cast from {@link Object} to {@code T} is confined here.
     */
    @SuppressWarnings("unchecked")
    public final boolean isSatisfiedByValue(@Nullable Object value) {
        if (value == null) return true;
        return checkValue((T) value);
    }

    protected abstract boolean checkValue(@NonNull T value);

    @Override
    public SequencedSet<Variable<?>> getVariables() {
        return Scope.of(variable);
    }

    /** One: {@link #variable}. */
    public int getNumVariables() {
        return 1;
    }

    @Override
    public String toString() {
        return "<(" + variable + "), " + getRelation() + ">";
    }
}
