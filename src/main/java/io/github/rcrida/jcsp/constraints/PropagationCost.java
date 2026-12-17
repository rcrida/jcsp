package io.github.rcrida.jcsp.constraints;

/**
 * How expensive a propagator is to run, named after the complexity of its algorithm, as Gecode
 * names its cost levels: {@link Propagatable#propagationCost}. The fixpoint runs the cheapest level
 * with anything queued first, and queued constraints of one level first in, first out. Declaration
 * order is queue order. See ADR-0091, part 4.
 */
public enum PropagationCost {
    /** One variable. */
    UNARY,
    /** Two variables. */
    BINARY,
    /** Three variables. */
    TERNARY,
    /** Linear in the number of variables. */
    LINEAR,
    /** Quadratic: matchings, tables scanned tuple by tuple. */
    QUADRATIC,
    /** Cubic: flows, layered graphs. */
    CUBIC,
    /** Not bounded by a polynomial in the scope, such as pseudo-polynomial in its values: runs last. */
    CRAZY;

    /** Linear work over {@code n} variables: cheaper levels when {@code n} is small. */
    public static PropagationCost linear(int n) {
        return n <= 1 ? UNARY : n == 2 ? BINARY : n == 3 ? TERNARY : LINEAR;
    }

    /** Quadratic work over {@code n} variables: no dearer than linear while {@code n} is small. */
    public static PropagationCost quadratic(int n) {
        return n <= 3 ? linear(n) : QUADRATIC;
    }

}
