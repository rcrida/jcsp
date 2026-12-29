package io.github.rcrida.jcsp.constraints;

import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.Map;

/**
 * A {@link Propagatable} constraint that can tell from its variables' domains, in one reading,
 * whether they already decide it. {@link io.github.rcrida.jcsp.constraints.nary.ReifiedConstraint}
 * asks it first, since with its indicator open it otherwise asks {@link #isNecessarilySatisfied},
 * {@link #isNecessarilyViolated} and its body's negation in turn, each reading the domains again.
 * Both of those are answered from {@link #entailment} here, so a constraint states its reasoning
 * once. See ADR-0098.
 */
public interface Entailable extends Propagatable {

    /** What a constraint's variables' domains establish about it. */
    enum Entailment {
        /** Every assignment from the domains satisfies the constraint. */
        SATISFIED,
        /** {@link #propagate} would report the domains infeasible. */
        VIOLATED,
        /** Some assignment from the domains satisfies the constraint and another violates it. */
        OPEN,
        /** None of the above is established; ask {@link #isNecessarilyViolated} the usual way. */
        UNDECIDED
    }

    /**
     * What {@code domains} establish about this constraint. {@link Entailment#OPEN} only when both
     * outcomes are proven possible, since a caller may then skip every other check.
     */
    Entailment entailment(Map<Variable<?>, Domain<?>> domains);

    @Override
    default boolean isNecessarilySatisfied(Map<Variable<?>, Domain<?>> domains) {
        return entailment(domains) == Entailment.SATISFIED;
    }

    /** {@inheritDoc} Runs {@link #propagate} only when {@link #entailment} is {@link Entailment#UNDECIDED}. */
    @Override
    default boolean isNecessarilyViolated(Map<Variable<?>, Domain<?>> domains) {
        Entailment entailment = entailment(domains);
        return entailment == Entailment.UNDECIDED
                ? Propagatable.super.isNecessarilyViolated(domains)
                : entailment == Entailment.VIOLATED;
    }
}
