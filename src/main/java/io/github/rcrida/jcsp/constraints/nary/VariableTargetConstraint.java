package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.Collection;
import java.util.List;

/**
 * A constraint of the shape {@code f(terms) <op> target}, whose right-hand side is a decision
 * variable rather than a constant: the base of {@link SumVariableConstraint}, {@link
 * LinearVariableConstraint}, {@link MaxVariableConstraint} and its other {@code Variable}-target
 * siblings. It extends {@link NaryConstraint} rather than {@link UniformNaryConstraint}, whose
 * {@code final} {@code isSatisfiedBy} can't tell the target from a term.
 * <p>
 * Its scope is built from the terms and the target, and {@linkplain #terms the terms} are kept as
 * a list of their own: the target sits in the scope at its own index position, and may be a term
 * too, so the terms are not the scope less the target. A subclass's builder passes its terms to
 * {@link VariableTargetConstraintBuilder#terms} from the setter of the typed field it keeps them in.
 *
 * @param <T> the terms' value type
 * @param <N> the target's value type
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public abstract class VariableTargetConstraint<T, N extends Number> extends NaryConstraint implements Propagatable {
    @Getter @NonNull private final Variable<N> target;
    @Getter @NonNull private final Operator operator;
    /** The terms in the order the subclass's builder names them, read once when this constraint is built. */
    @Getter @EqualsAndHashCode.Exclude private final List<Variable<T>> terms;

    public abstract static class VariableTargetConstraintBuilder<T, N extends Number,
            C extends VariableTargetConstraint<T, N>, B extends VariableTargetConstraintBuilder<T, N, C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /** Also adds {@code target} to the scope. */
        public B target(@NonNull Variable<N> target) {
            this.target = target;
            variable(target);
            return self();
        }

        /**
         * Sets the terms, in their order, and adds them to the scope: called once by the subclass's
         * setter for the typed field it keeps them in, so a builder is used for one constraint.
         * Declared here, Lombok generates no public setter for {@link #terms}.
         */
        protected B terms(@NonNull Collection<? extends Variable<T>> terms) {
            this.terms = List.copyOf(terms);
            variables(terms);
            return self();
        }
    }
}
