package io.github.rcrida.jcsp.consistency.arc;

import lombok.val;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericSingletonDomain;
import io.github.rcrida.jcsp.domains.ObjectSingletonDomain;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.ArrayDeque;
import java.util.Optional;
import java.util.Queue;

/**
 * Represents the Maintaining Arc Consistency (MAC) inference algorithm which is used in constraint satisfaction problems (CSPs).
 * This class ensures arc consistency for a given assignment of a variable by enforcing constraints on binary relations.
 */
public class MAC {
    public static final MAC INSTANCE = new MAC();

    private MAC() {}

    /**
     * Applies the Maintaining Arc Consistency (MAC) inference algorithm to enforce arc consistency
     * for a constraint satisfaction problem (CSP) after assigning a value to a variable.
     *
     * @param problem The constraint satisfaction problem to which inference will be applied.
     * @param variable The variable that has been assigned a new value in the CSP.
     * @param assignment The current assignment of values to variables in the CSP.
     * @return An {@link Optional} containing the updated constraint satisfaction problem if inference
     *         is successful and maintains consistency; otherwise, an empty {@link Optional}.
     */
    public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem, Variable<?> variable, Valuation assignment) {
        return Optional.ofNullable(applyWithCulprit(problem, variable, assignment).problem());
    }

    /**
     * {@link #apply}, naming on failure the binary constraint whose revision emptied a domain; no
     * reason is derived, so it costs what {@link #apply} does.
     */
    public ConsistencyResult applyWithCulprit(ConstraintSatisfactionProblem problem, Variable<?> variable,
                                              Valuation assignment) {
        return AC3.INSTANCE.run(
                problem.withDomain(variable, assignedDomain(variable, assignment)),
                seedQueue(problem, variable, assignment));
    }

    /**
     * The singleton domain {@link #apply} narrows {@code variable} to: the value {@code assignment}
     * gave it, as a {@link NumericSingletonDomain} when it is a {@link Number}.
     */
    public static Domain<?> assignedDomain(Variable<?> variable, Valuation assignment) {
        Object value = assignment.getValue(variable).orElseThrow();
        return value instanceof Number number ? NumericSingletonDomain.of(number) : new ObjectSingletonDomain<>(value);
    }

    /**
     * Whether {@link #apply} has no arc to revise after {@code variable} was assigned, so that it
     * does nothing beyond narrowing {@code variable} to {@link #assignedDomain}. A caller that can
     * apply that narrowing itself then needn't build a problem for it.
     */
    public static boolean revisesNothing(ConstraintSatisfactionProblem problem, Variable<?> variable,
                                          Valuation assignment) {
        for (AC3.ArcEntry entry : AC3.INSTANCE.arcsInto(problem, variable)) {
            if (!assignment.isAssigned(entry.arc().getFrom())) return false;
        }
        return true;
    }

    /**
     * Single-pass combination of {@link #apply} and re-deriving a reason for a wipeout: delegates
     * to {@link AC3#applyQueueWithReason}, which computes a reason inline at the exact arc a
     * wipeout is found rather than a second, from-scratch traversal — identical arc-revision cost
     * to {@link #apply} on the feasible path.
     */
    public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem problem, Variable<?> variable, Valuation assignment) {
        return AC3.INSTANCE.runWithReason(
                problem.withDomain(variable, assignedDomain(variable, assignment)),
                seedQueue(problem, variable, assignment));
    }

    /**
     * The arcs {@code (X_j, variable)} worth revising after {@code variable} was just assigned: every
     * arc pointing <em>at</em> it, minus those whose own {@code from} side is already assigned (a
     * singleton domain that revision could only confirm or wipe out, and a wipeout there is already
     * caught by the direct consistency check that precedes inference).
     * <p>
     * Reads {@link AC3#arcsInto} rather than filtering {@link
     * ConstraintSatisfactionProblem#getAllBinaryArcs()}, which is what both callers did until
     * 2026-09-18: that scanned every arc in the whole problem and collected a fresh {@link
     * java.util.HashSet} on every search node -- {@code O(|arcs|)} for a result the memoized
     * by-target index already holds, which on a large instance means tens of thousands of arc
     * comparisons per node to find the handful incident on one variable.
     */
    private static Queue<AC3.ArcEntry> seedQueue(ConstraintSatisfactionProblem problem, Variable<?> variable,
                                                  Valuation assignment) {
        val queue = new ArrayDeque<AC3.ArcEntry>();
        for (AC3.ArcEntry entry : AC3.INSTANCE.arcsInto(problem, variable)) {
            if (!assignment.isAssigned(entry.arc().getFrom())) queue.add(entry);
        }
        return queue;
    }
}
