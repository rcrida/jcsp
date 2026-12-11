package io.github.rcrida.jcsp.solver.optimization.lp;

import io.github.rcrida.jcsp.variables.Variable;

import java.util.Map;

/**
 * The result of solving an {@link LpModelBuilder}-built relaxation: {@link #lowerBound} is a valid
 * lower bound (see ADR-0009) on the true objective for any completion consistent with the relaxed
 * problem's current variable bounds; {@link #solution} is the LP-optimal value found for each
 * variable the model covered, on the same scale {@code lowerBound} was computed on regardless of
 * whether the underlying jcsp variable is continuous or (relaxed) discrete. {@link #certificate}
 * re-derives a bound from the solve's row multipliers for reduced-cost filtering, {@link
 * DualCertificate#NONE} when there is none.
 */
public record LpBound(double lowerBound, Map<Variable<?>, Double> solution, DualCertificate certificate) {
    /** A relaxation the solver did not decide: no bound beyond negative infinity, and no solution. */
    public static final LpBound UNKNOWN = new LpBound(Double.NEGATIVE_INFINITY, Map.of());

    /** A bound and solution with no {@link DualCertificate}. */
    public LpBound(double lowerBound, Map<Variable<?>, Double> solution) {
        this(lowerBound, solution, DualCertificate.NONE);
    }
}
