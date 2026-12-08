package io.github.rcrida.jcsp.domains;

/**
 * What an incremental propagator derived from one set of domains, kept in {@link PropagatorStates}
 * so a later fixpoint can bring it up to date rather than derive it again. Once handed over with the
 * domains it describes it is never changed: a fixpoint that needs to change it works on a
 * {@link #copy}.
 */
public interface PropagatorState {

    /** An independent copy that may be changed without affecting this state. */
    PropagatorState copy();
}
