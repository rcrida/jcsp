package io.github.rcrida.jcsp.solver.backtrackingsearch;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Assigns, in one step, every unassigned variable that propagation has already left with a single
 * value, so that the search spends no node, consistency check or inference per forced value.
 * <p>
 * Sound because assigning a variable whose domain is already {@code {v}} cannot narrow anything:
 * every {@link Propagatable} reads domains only, and the domain
 * already holds {@code {v}}. The intermediate per-variable checks could only have rejected earlier,
 * so {@link #extend} runs one batch check over the union of constraints touching all the newly
 * assigned variables instead. No solver limit or cancellation is checked between those variables:
 * the whole batch is one step.
 * <p>
 * The union of touching constraints is held by identity: a table constraint's {@code hashCode} is
 * linear in its tuples, and hashing it per node dominated the search.
 * <p>
 * Only {@link DiscreteDomain}s are extended: a singleton continuous or set-interval domain is
 * resolved by the callers' own machinery.
 */
public final class ForcedAssignment {
    private ForcedAssignment() {
    }

    /**
     * {@code assignment} extended with the single value of every unassigned singleton discrete
     * variable of {@code csp}, or {@code assignment} itself (reference-identical) when there is none.
     * {@link Optional#empty()} when the extension violates a constraint touching a newly assigned
     * variable, after counting that as a backtrack.
     */
    public static @NonNull Optional<Assignment> extend(@NonNull ConstraintSatisfactionProblem csp,
                                                       @NonNull Assignment assignment) {
        Forcing forcing = new Forcing(csp, assignment);
        csp.getVariableDomains().forEach(forcing);
        return forcing.finish();
    }

    /**
     * {@link #extend(ConstraintSatisfactionProblem, Assignment)} for a node entered from {@code
     * parent}, whose every singleton {@code assignment} already holds: only a domain {@code csp}
     * changed since {@code parent} can be a new one, so only those are looked at (see <a
     * href="../../../../../../../docs/adr/0089-per-node-work-follows-the-change-not-the-problem.md">ADR-0089</a>).
     * Adds the variables it assigns to {@code forced}, whether or not the extension is consistent.
     */
    public static @NonNull Optional<Assignment> extend(@NonNull ConstraintSatisfactionProblem csp,
                                                       @NonNull Assignment assignment,
                                                       @NonNull ConstraintSatisfactionProblem parent,
                                                       @NonNull Collection<Variable<?>> forced) {
        Forcing forcing = new Forcing(csp, assignment);
        csp.forEachDomainChangedFrom(parent, forcing);
        assert forcing.sameAs(fullScan(csp, assignment)) : "a singleton of the parent was not assigned";
        if (forcing.forced != null) forced.addAll(forcing.forced.keySet());
        return forcing.finish();
    }

    /** What {@link #extend(ConstraintSatisfactionProblem, Assignment)} would force, for checking. */
    private static Forcing fullScan(ConstraintSatisfactionProblem csp, Assignment assignment) {
        Forcing forcing = new Forcing(csp, assignment);
        csp.getVariableDomains().forEach(forcing);
        return forcing;
    }

    /** Collects the unassigned singleton discrete variables it is shown, in the order shown. */
    private static final class Forcing implements BiConsumer<Variable<?>, Domain<?>> {
        private final ConstraintSatisfactionProblem csp;
        private final Assignment assignment;
        private @Nullable Map<Variable<?>, Object> forced;
        private @Nullable Set<Constraint> touched;
        private @Nullable Variable<?> last;

        Forcing(ConstraintSatisfactionProblem csp, Assignment assignment) {
            this.csp = csp;
            this.assignment = assignment;
        }

        @Override
        public void accept(Variable<?> variable, Domain<?> value) {
            if (!(value instanceof DiscreteDomain<?> domain) || !domain.isSingleton()
                    || assignment.isAssigned(variable)) {
                return;
            }
            if (touched == null) {
                forced = new LinkedHashMap<>();
                touched = Collections.newSetFromMap(new IdentityHashMap<>());
            }
            forced.put(variable, domain.singleValue().orElseThrow());
            touched.addAll(csp.getConstraintsTouching(variable));
            last = variable;
        }

        /** Whether {@code other} found the same variables to force. */
        boolean sameAs(Forcing other) {
            return Objects.equals(forced == null ? null : forced.keySet(),
                    other.forced == null ? null : other.forced.keySet());
        }

        Optional<Assignment> finish() {
            if (touched == null) {
                return Optional.of(assignment);
            }
            Assignment extended = assignment.withValues(forced);
            if (extended.isConsistentAmong(touched)) {
                return Optional.of(extended);
            }
            extended.getStatistics().incrementBacktracks();
            extended.listener().onBacktrack(last, extended);
            return Optional.empty();
        }
    }
}
