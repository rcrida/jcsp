package io.github.rcrida.jcsp.solver.backtrackingsearch.selector;

import io.github.rcrida.jcsp.consistency.Culprit;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

/**
 * Which constraints' weights an inference failure raises in {@link DomWdegVariableSelector}: the
 * rule dom/wdeg learns by. Like a selector, a rule changes only the order variables are branched
 * on, never which assignments a complete search visits.
 * <p>
 * {@link #DECISION} credits the constraints around the variable just assigned; {@link #CULPRIT}
 * credits the constraint that failed, as dom/wdeg was defined (Boussemart, Hemery, Lecoutre &amp;
 * Sais, ECAI 2004) and as Choco does; {@link #CA_CD} spreads that constraint's credit over its
 * variables, as ACE does; {@link #DECISION_AND_CULPRIT}, the {@link #DEFAULT}, does the first two.
 * See <a href="../../../../../../../../docs/adr/0094-credit-both-the-decision-and-the-constraint-that-failed.md">ADR-0094</a>
 * for how they compared.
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
        Culprit culprit = conflict.culprit();
        if (culprit == null || !weights.increment(culprit.constraint())) DECISION.credit(conflict, weights);
    };

    /**
     * Both {@link #DECISION} and the constraint that failed, so a culprit on the decision variable
     * is raised twice.
     */
    ConflictCredit DECISION_AND_CULPRIT = (conflict, weights) -> {
        DECISION.credit(conflict, weights);
        Culprit culprit = conflict.culprit();
        if (culprit != null) weights.increment(culprit.constraint());
    };

    /** The rule a selector credits by unless given another: {@link #DECISION_AND_CULPRIT}. */
    ConflictCredit DEFAULT = DECISION_AND_CULPRIT;

    /**
     * dom/wdeg^ca.cd (Wattez, Lecoutre, Paparrizou &amp; Tabary, ICTAI 2019): the constraint that
     * failed, spread over its variables still unassigned in {@link Conflict#next()}, each getting
     * {@code 1 / (unassigned * |dom|)} of its own share, {@code |dom|} as the failing step found it
     * (see {@link Culprit#domains()}). A wide constraint so gives each variable little, and a
     * variable with few values left more. {@link #DECISION} when the failure names no culprit the
     * weights hold, or one with every variable assigned.
     */
    ConflictCredit CA_CD = (conflict, weights) -> {
        Culprit culprit = conflict.culprit();
        if (culprit != null) {
            Assignment next = conflict.next();
            int unassigned = 0;
            for (Variable<?> variable : culprit.constraint().getVariables()) {
                if (!next.isAssigned(variable)) unassigned++;
            }
            int share = unassigned;
            if (share > 0 && weights.increment(culprit.constraint(), variable -> next.isAssigned(variable) ? 0
                    : 1.0 / (share * Math.max(culprit.domains().get(variable).size(), 0.5)))) {
                return;
            }
        }
        DECISION.credit(conflict, weights);
    };
}
