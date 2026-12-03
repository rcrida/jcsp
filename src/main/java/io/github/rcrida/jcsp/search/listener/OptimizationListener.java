package io.github.rcrida.jcsp.search.listener;

import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.solver.optimization.BranchAndBoundSolver;

/** Incumbent-improvement progress, fired only by {@link BranchAndBoundSolver}. */
public interface OptimizationListener {
    /** A strictly better incumbent was found. */
    default void onIncumbentImproved(Assignment solution, double cost) {}
}
