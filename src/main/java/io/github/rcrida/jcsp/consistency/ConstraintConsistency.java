package io.github.rcrida.jcsp.consistency;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * A single consistency/propagation pass over a {@link ConstraintSatisfactionProblem}.
 * Returns the reduced problem, or {@link Optional#empty()} if infeasibility is detected.
 */
@FunctionalInterface
public interface ConstraintConsistency {
    Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem csp);

    /**
     * Variant of {@link #apply(ConstraintSatisfactionProblem)} that accepts a hint of which
     * variables' domains changed since this consistency pass last ran in the current fixpoint
     * loop (see {@link FixpointPropagation#applyFixpoint}), or {@code null} meaning "unknown
     * — assume everything may have changed". A pass with nothing to skip inherits this default,
     * which simply ignores the hint and delegates to {@link #apply}. Three implementors override
     * it. {@link io.github.rcrida.jcsp.consistency.arc.AC3} (and {@link
     * io.github.rcrida.jcsp.consistency.arc.AC3BitRm}) seeds its revise queue from the hint instead
     * of re-enqueuing every arc in the problem — its cost scales with <em>arc</em> count, not
     * constraint count, so an unseeded queue re-revises the whole graph at every search node. Both
     * {@link io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency} and {@link
     * io.github.rcrida.jcsp.consistency.fixpoint.NogoodFixpointConsistency} override it: each can
     * back a constraint count that grows past "fixed and small" (a learned nogood set grows
     * unboundedly over a search, per {@link NogoodStore}; an
     * XCSP3 {@code <group>}-templated constraint type can have thousands of instances from a single
     * parsed instance file), so skipping constraint objects that don't reference any changed
     * variable is where this hint pays for itself.
     */
    default Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem csp,
                                                           @Nullable Set<Variable<?>> changedSinceLastRun) {
        return apply(csp);
    }

    /**
     * Variant of {@link #apply(ConstraintSatisfactionProblem, Set)} that narrows in place instead of
     * returning a new problem, so a caller running several passes to a shared fixpoint copies the
     * domain map once at the end rather than once per pass. {@code updates} holds every narrowing
     * made so far, and {@code view} is the problem's own domains with {@code updates} layered over
     * them (see {@link DomainOverlay}) -- it reads {@code updates} live, so a pass that writes to
     * {@code updates} sees its own narrowings. Writes this pass's narrowings into {@code updates}
     * and returns the variables whose domain actually changed, unmodifiable and never touched
     * again: callers share one such set across every pass it wakes. {@link Optional#empty()}
     * means infeasible, after which {@code updates} is meaningless.
     * <p>
     * The default is correct for any implementor, at the old cost: it applies the pass to a copy of
     * {@code csp} carrying {@code updates} and diffs the result.
     */
    default Optional<Set<Variable<?>>> narrow(ConstraintSatisfactionProblem csp,
                                              Map<Variable<?>, Domain<?>> view,
                                              Map<Variable<?>, Domain<?>> updates,
                                              @Nullable Set<Variable<?>> changedSinceLastRun) {
        return narrowByApplying(csp, updates, before -> apply(before, changedSinceLastRun));
    }

    /**
     * Narrows in place by running {@code pass} on a copy of {@code csp} carrying {@code updates} and
     * writing back whatever it changed, as {@link #narrow(ConstraintSatisfactionProblem, Map, Map, Set)}'s
     * default does.
     */
    static Optional<Set<Variable<?>>> narrowByApplying(
            ConstraintSatisfactionProblem csp, Map<Variable<?>, Domain<?>> updates,
            Function<ConstraintSatisfactionProblem, Optional<ConstraintSatisfactionProblem>> pass) {
        ConstraintSatisfactionProblem before = csp.withDomains(updates);
        return pass.apply(before).map(after -> writeBack(before, after, updates));
    }

    /**
     * Writes into {@code updates} each domain {@code after} narrowed from {@code before}, and returns
     * the variables it narrowed, as {@link #changedVariables} does.
     */
    static Set<Variable<?>> writeBack(ConstraintSatisfactionProblem before, ConstraintSatisfactionProblem after,
                                      Map<Variable<?>, Domain<?>> updates) {
        Set<Variable<?>> changed = changedVariables(before.getVariableDomains(), after.getVariableDomains());
        for (Variable<?> variable : changed) {
            updates.put(variable, after.getVariableDomains().get(variable));
        }
        return changed;
    }

    /**
     * {@link #narrow(ConstraintSatisfactionProblem, Map, Map, Set)}, for a pass long enough to
     * consult {@code cancellation} as it goes, and reporting on failure the constraint that failed
     * when the pass knows it. Such a pass may stop early once it is cancelled, returning the sound
     * but incomplete narrowing it has made, so a caller must check {@code cancellation} afterwards
     * rather than treat the result as a fixpoint. The default ignores {@code cancellation} and names
     * no culprit.
     */
    default Narrowing narrow(ConstraintSatisfactionProblem csp,
                             Map<Variable<?>, Domain<?>> view,
                             Map<Variable<?>, Domain<?>> updates,
                             @Nullable Set<Variable<?>> changedSinceLastRun,
                             Cancellation cancellation) {
        return Narrowing.of(narrow(csp, view, updates, changedSinceLastRun));
    }

    /**
     * Every variable whose domain in {@code after} differs from its domain in {@code before}
     * (added/removed variables cannot occur -- every pass narrows an existing domain, never changes
     * the variable set). Unmodifiable, and effectively immutable rather than merely a read-only
     * view: the backing {@link HashSet} is built here and no other reference to it escapes.
     */
    static Set<Variable<?>> changedVariables(Map<Variable<?>, Domain<?>> before,
                                             Map<Variable<?>, Domain<?>> after) {
        Set<Variable<?>> result = new HashSet<>();
        for (var entry : after.entrySet()) {
            if (!Objects.equals(entry.getValue(), before.get(entry.getKey()))) {
                result.add(entry.getKey());
            }
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Every variable whose narrowing could let this pass prune something, or {@code null} for "any
     * variable might -- always re-run me". Used by {@link
     * FixpointPropagation}'s schedule to decide which
     * propagators a given domain change needs to wake, instead of re-running every one of them.
     * <p>
     * The {@code null} default is the safe answer, not a degenerate one: over-waking a pass only
     * costs a call that narrows nothing, whereas under-waking one would silently weaken the
     * fixpoint. An implementor should override this only when it can name its variables cheaply and
     * exactly -- and, critically, when that set cannot change between calls for a given {@link
     * ConstraintSatisfactionProblem} structure, since the schedule memoizes the resulting index
     * against the constraint graph. That rules out {@link
     * io.github.rcrida.jcsp.consistency.fixpoint.NogoodFixpointConsistency}, whose nogood set grows
     * as search learns; it keeps this default and is cheap to over-wake anyway, since it sits last
     * in the propagator ordering and so is reached only once per drain cycle regardless of how many
     * times it was woken.
     */
    default @Nullable Set<Variable<?>> variablesCovered(ConstraintSatisfactionProblem csp) {
        return null;
    }

    /**
     * Whether this pass leaves its own constraints at a fixpoint before returning, so that nothing it
     * narrowed itself can give it more to do. {@link
     * FixpointPropagation}'s fixpoint uses this to skip re-waking a pass other than a {@link
     * io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency}, whose constraints it schedules
     * one at a time, for its own changes.
     * <p>
     * {@code false} is the safe default: a pass that iterates a <em>fixed</em> set of constraints to
     * fixpoint (as {@link io.github.rcrida.jcsp.consistency.fixpoint.NogoodFixpointConsistency} does)
     * has not necessarily finished, since narrowing a variable can make a constraint outside that set
     * revisable, and it needs the outer fixpoint to bring it back.
     */
    default boolean convergesInternally() {
        return false;
    }

    /**
     * Re-runs this consistency pass with reason tracking and returns the nogood that explains
     * the conflict, or {@link Optional#empty()} if this pass did not detect a conflict.
     * The default returns empty; subclasses that support explanation override this.
     */
    default Optional<NogoodConstraint> explainConflict(ConstraintSatisfactionProblem csp) {
        return Optional.empty();
    }

    /**
     * Variant of {@link #apply(ConstraintSatisfactionProblem, Set)} that also explains a failure as
     * part of the same pass, rather than requiring a caller to separately re-derive one afterward via
     * {@link #explainConflict}. The default preserves that two-step fallback (apply, then on failure
     * explainConflict) for any implementor that doesn't override it; {@link
     * io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency}, {@link
     * io.github.rcrida.jcsp.consistency.arc.AC3}, and {@link
     * io.github.rcrida.jcsp.consistency.fixpoint.NogoodFixpointConsistency} override it with a
     * genuine single traversal instead: each calls its underlying {@code propagate}/{@code revise}
     * exactly once per constraint/arc — identical cost to {@link #apply} on the feasible path — and
     * only computes a reason at the exact point a wipeout is found, never as a separate replay.
     */
    default ConsistencyResult applyWithReason(ConstraintSatisfactionProblem csp,
                                              @Nullable Set<Variable<?>> changedSinceLastRun) {
        return apply(csp, changedSinceLastRun)
                .map(ConsistencyResult::feasible)
                .orElseGet(() -> ConsistencyResult.infeasible(explainConflict(csp).orElse(null)));
    }
}
