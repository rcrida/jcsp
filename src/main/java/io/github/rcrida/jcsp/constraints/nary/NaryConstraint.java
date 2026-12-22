package io.github.rcrida.jcsp.constraints.nary;

import lombok.Value;
import lombok.experimental.NonFinal;
import lombok.experimental.SuperBuilder;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.variables.Scope;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.SequencedSet;

/**
 * Represents an abstract n-ary constraint in a constraint satisfaction problem (CSP).
 * An n-ary constraint applies to a set of variables and defines a condition or restriction
 * on the values that these variables can simultaneously take.
 * <p>
 * Its scope iterates in ascending {@link Variable#getIndex()} order, whatever order it was given in,
 * so that propagation and search do not depend on how the caller's collection happens to iterate.
 */
@Value
@NonFinal
@SuperBuilder
public abstract class NaryConstraint implements Constraint {
    SequencedSet<Variable<?>> variables;

    protected NaryConstraint(NaryConstraintBuilder<?, ?> b) {
        this.variables = b.variables == null
                ? Collections.unmodifiableSequencedSet(new LinkedHashSet<>())
                : Scope.byIndex(b.variables);
    }

    /** The size of {@link #getVariables}. */
    public int getNumVariables() {
        return variables.size();
    }

    @Override
    public String toString() {
        return "<(" + String.join(", ", variables.stream().map(Object::toString).sorted().toList()) + "), " + getRelation() + ">";
    }

    /**
     * Collects the scope in any order; the constraint sorts it. Written out because Lombok's
     * {@code @Singular} does not support a {@link SequencedSet} field.
     */
    public abstract static class NaryConstraintBuilder<C extends NaryConstraint, B extends NaryConstraintBuilder<C, B>> {
        @NonFinal private ArrayList<Variable<?>> variables;

        public B variable(@NonNull Variable<?> variable) {
            scope().add(variable);
            return self();
        }

        public B variables(@NonNull Collection<? extends Variable<?>> variables) {
            scope().addAll(variables);
            return self();
        }

        public B clearVariables() {
            if (variables != null) {
                variables.clear();
            }
            return self();
        }

        private ArrayList<Variable<?>> scope() {
            if (variables == null) {
                variables = new ArrayList<>();
            }
            return variables;
        }
    }
}
