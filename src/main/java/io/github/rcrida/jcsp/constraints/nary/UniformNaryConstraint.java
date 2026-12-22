package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.SuperBuilder;
import io.github.rcrida.jcsp.assignments.Valuation;
import org.jspecify.annotations.NonNull;

import java.util.Collection;

/**
 * Abstract base for n-ary constraints where all variables share the same value type {@code T}.
 * Provides a typed {@link #isSatisfiedByValues(Collection)} hook, confining unchecked casts to a
 * single bridge method and freeing subclass implementations from working with raw {@link Object}.
 * <p>
 * Contrast with {@link NaryConstraint}, which is for heterogeneous constraints such as
 * {@link PredicateConstraint} whose variables may carry different value types.
 */
@SuperBuilder
public abstract class UniformNaryConstraint<T> extends NaryConstraint {

    @Override
    @SuppressWarnings("unchecked")
    public final boolean isSatisfiedBy(@NonNull Valuation assignment) {
        Collection<T> values = (Collection<T>) assignment.partialValues(getVariables()).values();
        return isSatisfiedByValues(values);
    }

    /**
     * Checks whether the constraint is satisfied given the typed values of all assigned variables.
     * Variables not yet present in the assignment are omitted from the collection.
     */
    protected abstract boolean isSatisfiedByValues(@NonNull Collection<T> values);

    /** Declared so that subclasses' builders can name it before Lombok fills it in. */
    public abstract static class UniformNaryConstraintBuilder<T, C extends UniformNaryConstraint<T>,
            B extends UniformNaryConstraintBuilder<T, C, B>> extends NaryConstraint.NaryConstraintBuilder<C, B> {
    }
}
