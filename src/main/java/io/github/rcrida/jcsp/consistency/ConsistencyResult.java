package io.github.rcrida.jcsp.consistency;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.PropagationResult;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.solver.Inference;
import org.jspecify.annotations.Nullable;

/**
 * The result of a combined propagate-and-explain pass over a whole {@link ConstraintSatisfactionProblem}:
 * the narrowed problem on success, or the nogood that explains the failure (if one could be derived)
 * on infeasibility. Mirrors {@link PropagationResult} one level up — at CSP granularity rather than
 * a single constraint's domain map — so a domain wipeout can be explained as a side effect of the
 * same traversal that discovers it, instead of a second, from-scratch re-derivation (see {@link
 * ConstraintConsistency#applyWithReason} and {@link Inference#applyWithReason}).
 * <p>
 * A failure also names its {@code culprit} when the pass knows it: the constraint whose propagation
 * or arc revision emptied a domain, which costs nothing to report and is what dom/wdeg's
 * {@linkplain io.github.rcrida.jcsp.solver.backtrackingsearch.selector.ConflictCredit#CULPRIT culprit
 * credit} weighs. {@code null} on success, and on a failure no single constraint is known for.
 */
public record ConsistencyResult(@Nullable ConstraintSatisfactionProblem problem, @Nullable NogoodConstraint reason,
                                @Nullable Constraint culprit) {

    public static ConsistencyResult feasible(ConstraintSatisfactionProblem problem) {
        return new ConsistencyResult(problem, null, null);
    }

    public static ConsistencyResult infeasible(@Nullable NogoodConstraint reason) {
        return new ConsistencyResult(null, reason, null);
    }

    /** A failure explained by {@code reason}, if not {@code null}, that {@code culprit} detected, if known. */
    public static ConsistencyResult infeasible(@Nullable NogoodConstraint reason, @Nullable Constraint culprit) {
        return new ConsistencyResult(null, reason, culprit);
    }

    public boolean isInfeasible() {
        return problem == null;
    }
}
