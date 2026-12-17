package io.github.rcrida.jcsp.search.listener;

import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import io.github.rcrida.jcsp.solver.local.LocalSolver;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.Map;

/**
 * Propagator-level fixpoint progress -- shared between {@link SolverListener} (the main chain's
 * one-time preprocessing pass, per-node propagation, and set-branching re-propagation, all via
 * {@link FixpointPropagation}) and {@link LocalSolverListener} ({@link LocalSolver.Factory#PREPROCESSORS}'s
 * single, non-fixpoint preprocessing pass, which also narrows domains before repair search starts).
 */
public interface PropagationListener {
    /**
     * A step of {@code propagator} narrowed the domains of exactly the variables in {@code narrowed},
     * each mapped to its new domain. A step is one constraint's call for a {@link
     * io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency}, so one fixpoint can report it
     * many times, and one whole pass for any other propagator. Only those variables, not the whole
     * problem, so that observing propagation costs what the propagation itself did. Unmodifiable.
     */
    default void onPropagatorProgress(ConstraintConsistency propagator, Map<Variable<?>, Domain<?>> narrowed) {}
}
