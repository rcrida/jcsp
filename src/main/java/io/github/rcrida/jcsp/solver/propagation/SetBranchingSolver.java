package io.github.rcrida.jcsp.solver.propagation;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.control.SolverLimits;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.domains.SetBoundedDomain;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.solver.BoundSolver;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.solver.SolverCancelledException;
import io.github.rcrida.jcsp.solver.SolverDecorator;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import io.github.rcrida.jcsp.solver.optimization.BisectionConditioningSolver;
import io.github.rcrida.jcsp.solver.optimization.BranchAndBoundSolver;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

/**
 * Handles {@link SetBoundedDomain} variables that do not collapse to singletons during propagation
 * by recursively branching: picks the most-undetermined set variable, picks one of its undetermined
 * elements, and explores both "force it in" and "exclude it" as separate branches, re-propagating
 * and backtracking on infeasibility. {@code inner} handles any remaining discrete (and, in the
 * optimization chain, continuous) variables once every set variable is fully resolved.
 * <p>
 * Unlike {@link BisectionConditioningSolver}'s numeric midpoint-snapping (safe for the satisfaction
 * chain because propagation-narrowed continuous bounds are typically box-consistent — almost any
 * point in the box also satisfies each individual constraint's own bound requirement), an arbitrary
 * choice among a set variable's undetermined elements is far more likely to violate some other
 * constraint the search hasn't considered yet (set constraints are inherently combinatorial, not
 * smooth). So this class does real backtracking search in <em>both</em> chains, not just
 * optimization — {@link Solver.Factory} wires it in unconditionally whenever any variable's domain
 * is a {@link SetBoundedDomain}, in both {@code createSolver} overloads.
 * <p>
 * {@link #objective} is {@code null} in the satisfaction chain (no incumbent to track — {@link
 * #getSolutions} returns every branch's solutions unfiltered) and non-null in the optimization
 * chain. It exists for the same reason {@link BisectionConditioningSolver} carries one: each branch
 * below independently calls {@code inner.getSolutions(...)}, and {@link BranchAndBoundSolver}'s own
 * "each solution strictly better than the previous" guarantee only holds <em>within</em> one such
 * call — concatenating multiple branches' streams without a shared incumbent would let a later
 * branch yield a worse solution than an earlier one already found, silently breaking that contract
 * for whatever reads the combined stream (in particular, {@link BoundSolver#getSolution}'s {@code
 * reduce((a, b) -> b)}, which assumes the last element is the global optimum).
 */
@Slf4j
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class SetBranchingSolver extends SolverDecorator {

    @Nullable ToDoubleFunction<Assignment> objective;
    @Builder.Default @NonNull SolverListener listener = SolverListener.NONE;
    @Builder.Default @NonNull SolverLimits limits = SolverLimits.unlimited();
    @Builder.Default @NonNull Cancellation cancellation = Cancellation.NEVER;
    @Builder.Default @NonNull Statistics statistics = new Statistics();
    @Builder.Default @NonNull FixpointPropagation fixpointPropagation = FixpointPropagation.FULL;

    @Override
    public Stream<Assignment> getSolutions(@NonNull ConstraintSatisfactionProblem csp) {
        long deadline = limits.deadlineNanos();
        if (objective == null) {
            return allFeasible(csp, deadline);
        }
        double[] incumbent = {Double.MAX_VALUE};
        return allFeasible(csp, deadline).filter(candidate -> {
            double cost = objective.applyAsDouble(candidate);
            if (cost < incumbent[0]) {
                incumbent[0] = cost;
                return true;
            }
            return false;
        });
    }

    /**
     * Explicitly pinned to {@code getSolutions(csp).findFirst()} rather than inheriting {@link
     * SolverDecorator}'s default, for the same reason {@link BisectionConditioningSolver} is: this
     * class's logic lives in {@link #getSolutions}, not in a {@code preprocess}-then-delegate shape
     * the base default assumes.
     */
    @Override
    public Optional<Assignment> getSolution(@NonNull ConstraintSatisfactionProblem csp) {
        return getSolutions(csp).findFirst();
    }

    private Stream<Assignment> allFeasible(@NonNull ConstraintSatisfactionProblem csp, long deadline) {
        val target = findMostUndeterminedSet(csp);
        if (target == null) {
            return csp.isFullyDetermined() ? forcedSolution(csp).stream() : getInner().getSolutions(csp);
        }
        val domain = (SetBoundedDomain<?>) csp.getDomain(target);
        val element = pickElement(domain);
        log.debug("Branching on {}: force {} in, or exclude it", target, element);
        return Stream.concat(
                branch(csp, target, domain, element, true, deadline),
                branch(csp, target, domain, element, false, deadline)
        );
    }

    /**
     * One "force {@code element} in" or "exclude {@code element}" branch step -- the set-CP
     * analogue of a node in {@link DomWdegLubySearch}/{@link BranchAndBoundSolver}'s tree.
     * Increments the same shared {@link #statistics} those terminal solvers already increment via
     * {@link Assignment#withValue} (this class never builds an {@link Assignment} itself, so it
     * can't reuse that side effect), so {@link Statistics#getNodesExplored} reflects the whole
     * solve's search effort, not just the terminal solver's part. Checked against {@link #limits}/
     * {@link #cancellation} the same way {@link DomWdegLubySearch}/{@link BranchAndBoundSolver}
     * check every candidate value: on either, this branch silently contributes nothing (matching
     * how neither ever throws from here, since {@link #getSolution} has no algorithm of its own
     * distinct from consuming {@link #getSolutions}'s stream).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Stream<Assignment> branch(ConstraintSatisfactionProblem csp, Variable target, SetBoundedDomain domain,
                                       Object element, boolean forceIn, long deadline) {
        statistics.incrementNodesExplored();
        if (limits.checkStop(cancellation, statistics.getNodesExplored(), deadline) != SolverLimits.StopReason.NONE) {
            return Stream.empty();
        }
        BranchOutcome outcome = forceIn
                ? forceIn(csp, target, domain, element)
                : excludeFrom(csp, target, domain, element);
        listener.onSetBranchExplored(target, element, forceIn, outcome.narrowedDomain(), outcome.repropagated().isPresent());
        return outcome.repropagated().stream().flatMap(c -> allFeasible(c, deadline));
    }

    /**
     * {@code narrowedDomain} is the direct, pre-repropagation result of forcing/excluding {@code
     * element} -- exactly what {@link #forceIn}/{@link #excludeFrom} compute before handing off to
     * {@link #repropagate} -- carried alongside the post-repropagation {@link
     * ConstraintSatisfactionProblem} purely so {@link #branch} can report both to {@link
     * SolverListener#onSetBranchExplored} without recomputing
     * the narrowed domain a second time.
     */
    private record BranchOutcome(SetBoundedDomain<?> narrowedDomain, Optional<ConstraintSatisfactionProblem> repropagated) {}

    @Nullable
    static Variable<?> findMostUndeterminedSet(ConstraintSatisfactionProblem csp) {
        Variable<?> best = null;
        int bestCount = -1;
        for (Map.Entry<Variable<?>, ?> entry : csp.getVariableDomains().entrySet()) {
            if (entry.getValue() instanceof SetBoundedDomain<?> sd && !sd.isSingleton()) {
                int count = undeterminedCount(sd);
                if (count > bestCount) {
                    bestCount = count;
                    best = entry.getKey();
                }
            }
        }
        return best;
    }

    /**
     * Picks the least undetermined element by {@link SetBoundedDomain#getComparator()} — every
     * domain carries one unconditionally (see that method's Javadoc), so branch order (and
     * therefore which solution is found first) is reproducible across runs without this method
     * needing to derive its own ordering.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object pickElement(SetBoundedDomain domain) {
        Set undetermined = new HashSet<>(domain.getUpperBound());
        undetermined.removeAll(domain.getLowerBound());
        return Collections.min(undetermined, domain.getComparator());
    }

    /**
     * Never itself produces an empty domain, so unlike {@code repropagate}'s own check below this
     * has no {@code narrowed.isEmpty()} guard: {@code domain} only ever reaches here selected by
     * {@link #findMostUndeterminedSet} (non-singleton, hence non-empty, hence {@code |lowerBound| <
     * maxCardinality} strictly — otherwise {@link
     * io.github.rcrida.jcsp.domains.SetIntervalDomain}'s own tightening would already have
     * collapsed it to a singleton) with {@code element} freshly drawn from {@code upperBound \
     * lowerBound} by {@link #pickElement}. Adding one more forced-in element therefore always keeps
     * {@code lowerBound.size() <= maxCardinality} and leaves containment/{@code upperBound}'s own
     * cardinality untouched, so none of {@link SetBoundedDomain#isEmpty()}'s four conditions can
     * become true here. This is specific to how <em>this class</em> calls {@code withLowerBound} —
     * unlike {@link io.github.rcrida.jcsp.constraints.binary.DisjointConstraint}/{@link io.github.rcrida.jcsp.constraints.binary.SubsetConstraint}, which narrow arbitrary domain
     * states and do need their own checks.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private BranchOutcome forceIn(ConstraintSatisfactionProblem csp, Variable target,
                                   SetBoundedDomain domain, Object element) {
        SetBoundedDomain narrowed = domain.withLowerBound(Set.of(element));
        return new BranchOutcome(narrowed, repropagate(csp.withDomain(target, narrowed)));
    }

    /** Never produces an empty domain either, for the symmetric reason {@link #forceIn} doesn't. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private BranchOutcome excludeFrom(ConstraintSatisfactionProblem csp, Variable target,
                                       SetBoundedDomain domain, Object element) {
        Set restricted = new HashSet<>(domain.getUpperBound());
        restricted.remove(element);
        SetBoundedDomain narrowed = domain.withUpperBound(restricted);
        return new BranchOutcome(narrowed, repropagate(csp.withDomain(target, narrowed)));
    }

    /**
     * Delegates to {@link FixpointPropagation#applyFixpoint(ConstraintSatisfactionProblem, Set,
     * SolverListener, Statistics, Cancellation)} so that every constraint referencing a set
     * variable — not just {@link
     * io.github.rcrida.jcsp.constraints.binary.SubsetConstraint}/{@link
     * io.github.rcrida.jcsp.constraints.binary.DisjointConstraint}/{@link
     * io.github.rcrida.jcsp.constraints.binary.IntersectionCardinalityConstraint}/{@link
     * io.github.rcrida.jcsp.constraints.nary.PartitionConstraint} — gets to prune a branch as soon
     * as it's narrowed, including one only reached via {@link
     * io.github.rcrida.jcsp.constraints.nary.ReifiedConstraint} or a {@link
     * io.github.rcrida.jcsp.constraints.nary.LexConstraint} symmetry-breaking constraint. Instance
     * method (not {@code static}, unlike before {@link #listener} existed) so it can read
     * {@code this.listener} rather than needing it threaded through every caller as a parameter.
     * Catches {@link SolverCancelledException} (thrown when {@link #cancellation} is cancelled
     * mid-fixpoint) and converts it to {@link Optional#empty()}, the same "stops silently, same as
     * infeasible" treatment {@link #branch}'s own direct check already gives it.
     */
    private Optional<ConstraintSatisfactionProblem> repropagate(ConstraintSatisfactionProblem csp) {
        try {
            return fixpointPropagation.applyFixpoint(csp, null, listener, statistics, cancellation);
        } catch (SolverCancelledException e) {
            return Optional.empty();
        }
    }

    private static int undeterminedCount(SetBoundedDomain<?> domain) {
        return domain.getUpperBound().size() - domain.getLowerBound().size();
    }
}
