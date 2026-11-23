package io.github.rcrida.jcsp.constraints;

/**
 * A constraint whose negation is itself a constraint jcsp can propagate: a comparison negates to the
 * opposite comparison, a disequality to an equality. {@link
 * io.github.rcrida.jcsp.constraints.nary.ReifiedConstraint} uses it to narrow the body's variables
 * when its indicator is false, rather than waiting for them all to be assigned.
 */
public interface Negatable {
    /** The constraint over the same variables that holds for exactly the assignments this one rejects. */
    Constraint negation();
}
