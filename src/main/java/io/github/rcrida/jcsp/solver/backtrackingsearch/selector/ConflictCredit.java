package io.github.rcrida.jcsp.solver.backtrackingsearch.selector;

import io.github.rcrida.jcsp.constraints.Constraint;
import org.jspecify.annotations.NonNull;

/**
 * Which constraints' weights an inference failure raises in {@link DomWdegVariableSelector}: the
 * rule dom/wdeg learns by. Like a selector, a rule changes only the order variables are branched
 * on, never which assignments a complete search visits.
 * <p>
 * {@link #DECISION}, the default, credits the constraints around the variable just assigned;
 * {@link #CULPRIT} credits the constraint that failed, as dom/wdeg was defined (Boussemart, Hemery,
 * Lecoutre &amp; Sais, ECAI 2004) and as Choco does. See <a
 * href="../../../../../../../../docs/adr/0078-credit-the-constraint-that-failed.md">ADR-0078</a> for
 * how they compared.
 */
@FunctionalInterface
public interface ConflictCredit {

    /** Raises {@code weights} for {@code conflict}. */
    void credit(@NonNull Conflict conflict, @NonNull ConstraintWeights weights);

    /** Every constraint on the decision variable that still has another variable unassigned. */
    ConflictCredit DECISION = (conflict, weights) -> weights.incrementActiveOn(conflict.decision(), conflict.next());

    /**
     * The constraint that failed, or {@link #DECISION} when the failure names none the weights hold:
     * no culprit was known, or it is one dom/wdeg doesn't weigh, such as a nogood or an objective cut.
     */
    ConflictCredit CULPRIT = (conflict, weights) -> {
        Constraint culprit = conflict.culprit();
        if (culprit == null || !weights.increment(culprit)) DECISION.credit(conflict, weights);
    };

    /**
     * Both {@link #DECISION} and the constraint that failed, so a culprit on the decision variable
     * is raised twice.
     */
    ConflictCredit DECISION_AND_CULPRIT = (conflict, weights) -> {
        DECISION.credit(conflict, weights);
        Constraint culprit = conflict.culprit();
        if (culprit != null) weights.increment(culprit);
    };
}
