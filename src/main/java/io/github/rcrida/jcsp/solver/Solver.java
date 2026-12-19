package io.github.rcrida.jcsp.solver;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.control.SolverLimits;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.consistency.arc.MAC;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.domains.BoundedDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.SetBoundedDomain;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import io.github.rcrida.jcsp.solver.optimization.BisectionConditioningSolver;
import io.github.rcrida.jcsp.solver.optimization.BoundedFirstSolution;
import io.github.rcrida.jcsp.solver.optimization.BranchAndBoundSolver;
import io.github.rcrida.jcsp.solver.optimization.IncumbentSeeder;
import io.github.rcrida.jcsp.solver.optimization.NeighbourhoodSearchSolver;
import io.github.rcrida.jcsp.solver.optimization.ObjectiveCut;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import io.github.rcrida.jcsp.solver.propagation.NodeConsistentSolver;
import io.github.rcrida.jcsp.solver.propagation.PropagationFixpointSolver;
import io.github.rcrida.jcsp.solver.propagation.SetBranchingSolver;
import io.github.rcrida.jcsp.variables.Variable;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.DefaultValueOrderer;
import io.github.rcrida.jcsp.solver.redundant.RedundantConstraints;
import io.github.rcrida.jcsp.solver.tree.TreeSolver;
import io.github.rcrida.jcsp.solver.tree.cutsetconditioning.CutsetConditioningSolver;
import io.github.rcrida.jcsp.solver.tree.decomposition.TreeDecompositionSolver;
import io.github.rcrida.jcsp.solver.tree.decomposition.decomposer.TreeDecomposerImpl;
import io.github.rcrida.jcsp.solver.tree.decomposition.decomposer.variableselector.MinimumDegreeVariableSelector;
import io.github.rcrida.jcsp.solver.tree.selector.TreeUnassignedVariableSelector;
import io.github.rcrida.jcsp.solver.tree.sorter.BFSTopologicalSorter;
import lombok.val;
import org.jspecify.annotations.NonNull;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

/**
 * Represents a generic interface responsible for solving constraint satisfaction problems (CSPs).
 * A CSP consists of a set of variables, their potential values (domains), and constraints
 * that specify relationships between these variables.
 * <p>
 * Implementations of the Solver interface provide methods to derive solutions for a given CSP,
 * either as a single solution or as a stream of solutions.
 */
public interface Solver {
    Stream<Assignment> getSolutions(@NonNull ConstraintSatisfactionProblem csp);

    default Optional<Assignment> getSolution(@NonNull ConstraintSatisfactionProblem csp) {
        return getSolutions(csp).findFirst();
    }

    interface Factory {
        /**
         * MAC followed by {@code fixpointPropagation}'s propagator fixpoint.
         * <p>
         * Seeds {@code applyFixpoint}'s round-1 dirty-variable hint from this call's own inputs,
         * rather than passing {@code null} (full first-round scan) as before: {@code problem} is
         * ordinarily the parent search node's already-converged CSP, so the diff between it and the
         * post-MAC result (via {@link FixpointPropagation#changedVariables}) is exactly what changed
         * by branching on {@code variable} plus whatever MAC narrowed as a result. A caller that
         * narrowed {@code problem} itself after its parent's inference converged declares what it
         * narrowed through {@link Inference#apply(ConstraintSatisfactionProblem, Variable, Assignment,
         * Set)}, since no diff this method can take would show it -- see {@link #seed}.
         * <p>
         * Doesn't need to separately account for newly-learned nogoods (e.g. one recorded while
         * backtracking an earlier sibling value at this same node): {@code problem} here is always
         * {@code cspWithNogoods} from {@link DomWdegLubySearch}, i.e. already {@code
         * nogoodStore.apply(csp)} -- freshly re-merged with the current nogood set immediately
         * before this call, for every candidate value, not just the first. Neither {@link
         * MAC#apply} nor {@link FixpointPropagation#applyFixpoint} ever changes a CSP's
         * nogood set (both only ever replace domain entries via {@code toBuilder()}), so {@code
         * problem.getNogoods()} and the post-MAC result's are always identical -- there is no
         * "newly learned since problem" case to seed for here.
         * <p>
         * Builds a named {@link Inference} (not a lambda) so it can additionally override {@link
         * Inference#applyWithReason}: a genuine single pass combining propagation and, on failure,
         * explanation, computed inline at the exact point of the wipeout instead of a separate,
         * from-scratch re-derivation. Falls back to the current assignment (matching {@link
         * Inference#applyWithReason}'s own default) whenever neither MAC nor the fixpoint could
         * derive anything tighter -- e.g. a wipeout on a non-singleton neighbour, or a Hall-set
         * violation over ungapped-but-non-singleton domains that even {@link io.github.rcrida.jcsp.constraints.nary.RangeNogoodConstraint}'s
         * gaplessness gate declines to cite. Parameterized by {@code fixpointPropagation} (which may
         * be {@link FixpointPropagation#FULL} or a per-CSP-filtered instance -- hence this method's
         * own name doesn't say "full") so {@link #FULL_PROPAGATION_INFERENCE} and the per-solve
         * instance built in {@link #createSolver} below share this same body rather than duplicating
         * it.
         */
        static Inference propagationInference(@NonNull FixpointPropagation fixpointPropagation) {
            return new Inference() {
                @Override
                public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem,
                                                                      Variable<?> variable, Assignment assignment) {
                    return apply(problem, variable, assignment, Set.of());
                }

                @Override
                public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem,
                                                                      Variable<?> variable, Assignment assignment,
                                                                      Set<Variable<?>> alsoChanged) {
                    return Optional.ofNullable(applyWithCulprit(problem, variable, assignment, alsoChanged).problem());
                }

                @Override
                public ConsistencyResult applyWithCulprit(ConstraintSatisfactionProblem problem,
                                                          Variable<?> variable, Assignment assignment,
                                                          Set<Variable<?>> alsoChanged) {
                    if (MAC.revisesNothing(problem, variable, assignment)) {
                        // MAC would only narrow `variable`, so give that narrowing to the fixpoint
                        // rather than building a whole problem to carry it.
                        Domain<?> assigned = MAC.assignedDomain(variable, assignment);
                        Set<Variable<?>> narrowed = assigned.equals(problem.getVariableDomains().get(variable))
                                ? Set.of() : Set.of(variable);
                        return fixpointPropagation.applyFixpointWithCulprit(problem, Map.of(variable, assigned),
                                seed(narrowed, alsoChanged), alsoChanged,
                                assignment.listener(), assignment.getStatistics(), assignment.cancellation());
                    }
                    // MAC's narrowings go to the fixpoint as updates over `problem`, not as the problem
                    // MAC built: that one carries none of `problem`'s propagator states.
                    ConsistencyResult macResult = MAC.INSTANCE.applyWithCulprit(problem, variable, assignment);
                    if (macResult.isInfeasible()) return macResult;
                    ConstraintSatisfactionProblem afterMac = macResult.problem();
                    Set<Variable<?>> narrowed = FixpointPropagation.changedVariables(
                            problem.getVariableDomains(), afterMac.getVariableDomains());
                    Map<Variable<?>, Domain<?>> macUpdates = new LinkedHashMap<>();
                    for (Variable<?> changed : narrowed) {
                        macUpdates.put(changed, afterMac.getVariableDomains().get(changed));
                    }
                    return fixpointPropagation.applyFixpointWithCulprit(problem, macUpdates, seed(narrowed, alsoChanged),
                            alsoChanged,
                            assignment.listener(), assignment.getStatistics(), assignment.cancellation());
                }

                @Override
                public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem problem,
                                                          Variable<?> variable, Assignment assignment) {
                    return applyWithReason(problem, variable, assignment, Set.of());
                }

                @Override
                public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem problem,
                                                          Variable<?> variable, Assignment assignment,
                                                          Set<Variable<?>> alsoChanged) {
                    ConsistencyResult macResult = MAC.INSTANCE.applyWithReason(problem, variable, assignment);
                    if (macResult.isInfeasible()) {
                        return macResult.reason() != null ? macResult
                                : ConsistencyResult.infeasible(GroundNogoodConstraint.of(assignment), macResult.culprit());
                    }
                    ConstraintSatisfactionProblem afterMac = macResult.problem();
                    ConsistencyResult fixpointResult = fixpointPropagation.applyFixpointWithReason(afterMac,
                            seed(problem, afterMac, alsoChanged),
                            assignment.listener(), assignment.getStatistics(), assignment.cancellation());
                    if (fixpointResult.isInfeasible() && fixpointResult.reason() == null) {
                        return ConsistencyResult.infeasible(GroundNogoodConstraint.of(assignment), fixpointResult.culprit());
                    }
                    return fixpointResult;
                }
            };
        }

        /**
         * {@code csp} carrying a representative objective bound when branch-and-bound will layer one
         * on it, or {@code csp} unchanged otherwise -- for the single purpose of filtering the
         * propagator list, which reads only the constraint <em>types</em> a problem carries.
         * <p>
         * The bound value is deliberately meaningless: {@code constant + 1} is chosen because it
         * makes the derived bound exactly {@code 0}, so {@link ObjectiveCut#constraintFor} always
         * finds it expressible when the objective itself is, and the real first incumbent will
         * replace it. Returns {@code csp} when the objective is not linear or has no expressible cut
         * ({@link ObjectiveCut#isExpressible}), which are exactly the cases where no bound is ever
         * layered.
         */
        private static ConstraintSatisfactionProblem objectiveBoundShape(
                ConstraintSatisfactionProblem csp, ToDoubleFunction<Assignment> objective) {
            if (!(objective instanceof LinearObjective linear) || !ObjectiveCut.isExpressible(linear, csp)) {
                return csp;
            }
            return csp.toBuilder()
                    .constraint(new ObjectiveCut().constraintFor(linear, linear.getConstant() + 1, csp))
                    .build();
        }

        /**
         * {@link FixpointPropagation#applyFixpoint}'s round-1 dirty hint for one search node: what
         * MAC narrowed, plus whatever the caller narrowed itself before handing the problem over.
         * <p>
         * The diff alone covers the ordinary case, where {@code problem} is the parent node's
         * already-converged CSP (see {@link #propagationInference}). A caller that narrowed it after
         * that -- {@link BranchAndBoundSolver}'s objective cut is the one that does -- changed domains
         * that appear in no diff taken against the problem it passes, so without {@code alsoChanged}
         * its narrowing would wake nothing and the propagators that should compound it (a bounded
         * makespan tightening every latest start through a precedence chain, say) would never run at
         * the node that produced it.
         */
        private static Set<Variable<?>> seed(ConstraintSatisfactionProblem problem,
                                              ConstraintSatisfactionProblem afterMac,
                                              Set<Variable<?>> alsoChanged) {
            return seed(FixpointPropagation.changedVariables(
                    problem.getVariableDomains(), afterMac.getVariableDomains()), alsoChanged);
        }

        /** {@code narrowed}, plus {@code alsoChanged} if there is any. */
        private static Set<Variable<?>> seed(Set<Variable<?>> narrowed, Set<Variable<?>> alsoChanged) {
            if (alsoChanged.isEmpty()) {
                return narrowed;
            }
            Set<Variable<?>> union = new HashSet<>(narrowed);
            union.addAll(alsoChanged);
            return union;
        }

        /**
         * The unfiltered, always-everything {@link Inference}, backed by {@link
         * FixpointPropagation#FULL} -- the direct/manual-use fallback referenced by tests that build
         * a terminal solver ({@link DomWdegLubySearch}, {@link BranchAndBoundSolver}) themselves,
         * bypassing {@link #createSolver}. {@link #createSolver} itself never uses this singleton: it
         * builds its own per-solve {@link Inference} from the CSP-filtered {@link FixpointPropagation}
         * computed via {@link FixpointPropagation.Factory#forProblem}.
         */
        Inference FULL_PROPAGATION_INFERENCE = propagationInference(FixpointPropagation.FULL);

        /** Bisection precision for {@link BisectionConditioningSolver} in the optimization chain. */
        double DEFAULT_BISECTION_EPSILON = 1e-3;

        /**
         * Picks between the real reason-deriving {@link #propagationInference} result and a wrapper
         * that never derives one, per {@code SolverConfig.learningEnabled()}. Shared by both
         * chains' wiring below so the choice lives in exactly one place: the terminal solvers
         * ({@link DomWdegLubySearch}, {@link BranchAndBoundSolver}) stay free of any "should I
         * explain" branch of their own -- they just call {@link Inference#applyWithReason} and react
         * to whatever reason comes back.
         */
        static Inference nogoodLearningInference(@NonNull SolverConfig config,
                                                  @NonNull FixpointPropagation fixpointPropagation) {
            Inference base = propagationInference(fixpointPropagation);
            return config.learningEnabled() ? base : Inference.withoutReasonTracking(base);
        }

        /**
         * The satisfaction chain's <em>search</em>, everything below its one-time preprocessing:
         * IndependentSubproblems → TreeDecomposition → CutsetConditioning → TreeSolver /
         * {@link DomWdegLubySearch}. Shared by both chains rather than duplicated, because the
         * optimization chain hands one to {@link BranchAndBoundSolver} to reach its first solution
         * with -- see
         * <a href="../../../../../../../docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md">ADR-0041</a>.
         * <p>
         * Preprocessing is deliberately <em>not</em> included. Each chain has already run its own by
         * the time its terminal solver holds a problem, and the satisfaction chain's fixpoint snaps
         * leftover intervals to midpoints ({@code snap=hasContinuous}), which is the opposite of what
         * the optimization chain wants.
         * <p>
         * {@code maxRestarts} is {@link Integer#MAX_VALUE} for the satisfaction chain itself, where
         * {@link SolverLimits} is meant to be the only bound on a search; a caller embedding this as
         * one phase of a larger search passes a real cap instead, so that giving up on restarts hands
         * control back rather than consuming the whole budget.
         */
        static Solver satisfactionSearch(@NonNull SolverConfig config, int searchIndex,
                                          @NonNull FixpointPropagation fixpointPropagation,
                                          int maxRestarts) {
            val treeSolver = new TreeSolver(BFSTopologicalSorter.INSTANCE, DefaultValueOrderer.INSTANCE,
                    TreeUnassignedVariableSelector.Factory.INSTANCE, config.getCancellation(), config.getStatistics());
            val inference = nogoodLearningInference(config, fixpointPropagation);
            // treeSolver is stateless (no accumulated learning) and safe to share across sub-problems.
            return IndependentSubproblemSolver.builder()
                    .innerFactory(sub -> componentSolver(sub, config, searchIndex, inference, treeSolver, maxRestarts))
                    .build();
        }

        /**
         * The solver for one connected component of {@link #satisfactionSearch}:
         * TreeDecomposition → CutsetConditioning → {@link DomWdegLubySearch}. It never decomposes into
         * independent sub-problems itself -- {@link IndependentSubproblemSolver}, which calls it, does that.
         * <p>
         * Built fresh per sub-problem so each gets its own {@link NogoodStore}, sized and scoped to just
         * its own variables -- see {@link IndependentSubproblemSolver}'s javadoc for why sharing one
         * across sub-problems is unsound.
         */
        private static Solver componentSolver(@NonNull ConstraintSatisfactionProblem sub,
                                              @NonNull SolverConfig config, int searchIndex,
                                              @NonNull Inference inference, @NonNull TreeSolver treeSolver,
                                              int maxRestarts) {
            val cancellation = config.getCancellation();
            val domWdegLubySearch = DomWdegLubySearch.builder()
                    .domainValuesOrderer(config.getValueOrder().create())
                    .inference(inference)
                    .limits(config.getLimits())
                    .nogoodStore(NogoodStore.forProblem(sub))
                    .statistics(config.getStatistics())
                    .listener(config.getListener())
                    .cancellation(cancellation)
                    .restartRandomization(config.getRestartRandomization().forSearch(searchIndex))
                    .restartSchedule(config.getRestartSchedule())
                    .lubyUnit(config.getLubyUnit())
                    .restartNogoods(config.getRestartNogoods())
                    .selectorFactory(config.getVariableSelectorFactory())
                    .maxRestarts(maxRestarts)
                    .build();
            val cutsetConditioningSolver = CutsetConditioningSolver.builder()
                    .inner(domWdegLubySearch)
                    .treeSolver(treeSolver)
                    .cancellation(cancellation)
                    .statistics(config.getStatistics())
                    .build();
            return TreeDecompositionSolver.builder()
                    .inner(cutsetConditioningSolver)
                    .treeDecomposer(new TreeDecomposerImpl(MinimumDegreeVariableSelector.Factory.INSTANCE, cancellation))
                    .treeSolver(treeSolver)
                    .targetTreewidth(7)
                    .cancellation(cancellation)
                    .statistics(config.getStatistics())
                    .build();
        }

        /**
         * Builds a solver chain tailored for satisfaction with the given {@link SolverConfig}.
         */
        BoundSolver createSolver(@NonNull ConstraintSatisfactionProblem csp, @NonNull SolverConfig config);

        /**
         * Builds a solver chain tailored for optimization with the given {@link SolverConfig}.
         */
        BoundSolver createSolver(@NonNull ConstraintSatisfactionProblem csp,
                                 @NonNull ToDoubleFunction<Assignment> objective,
                                 @NonNull SolverConfig config);

        /**
         * Builds a solver chain tailored for satisfaction. The chain is:
         * NodeConsistency → PropagationFixpoint → IndependentSubproblems → TreeDecomposition
         * → CutsetConditioning → TreeSolver / DomWdegLubySearch.
         * <p>
         * For problems with {@link BoundedDomain} variables, the fixpoint snaps non-singleton
         * intervals to their midpoints, giving one concrete solution for underdetermined continuous systems.
         */
        default BoundSolver createSolver(@NonNull ConstraintSatisfactionProblem csp) {
            return createSolver(csp, SolverConfig.builder().build());
        }

        /**
         * Builds a solver chain tailored for optimization.
         * <p>
         * <b>Discrete CSPs</b> (no {@link BoundedDomain} variables):
         * NodeConsistency → PropagationFixpoint → BranchAndBound. The objective is called on
         * <em>partial</em> assignments for pruning, so it must return a lower bound on the cost
         * of any completion. The lower-bound property {@code objective(partial) ≤ objective(completion)}
         * must hold for all completions.
         * <p>
         * <b>Continuous CSPs</b> (with {@link BoundedDomain} variables):
         * NodeConsistency → PropagationFixpoint → BisectionConditioning → BranchAndBound.
         * {@link BisectionConditioningSolver} applies the objective only to <em>complete</em>
         * assignments; no lower-bound property is required and {@code getValue(v).orElseThrow()} is safe.
         */
        default BoundSolver createSolver(@NonNull ConstraintSatisfactionProblem csp,
                                         @NonNull ToDoubleFunction<Assignment> objective) {
            return createSolver(csp, objective, SolverConfig.builder().build());
        }

        Factory INSTANCE = new Factory() {
            /**
             * Both chains work on {@code csp} plus the redundant constraints its tables and clauses
             * imply, which {@link RedundantConstraints} adds; the caller's problem is not changed.
             */
            @Override
            public BoundSolver createSolver(@NonNull ConstraintSatisfactionProblem csp,
                                            @NonNull SolverConfig config) {
                return satisfactionSolver(RedundantConstraints.withRedundantConstraints(csp, config.getCancellation()), config);
            }

            @Override
            public BoundSolver createSolver(@NonNull ConstraintSatisfactionProblem csp,
                                            @NonNull ToDoubleFunction<Assignment> objective,
                                            @NonNull SolverConfig config) {
                return optimizationSolver(RedundantConstraints.withRedundantConstraints(csp, config.getCancellation()), objective, config);
            }

            private BoundSolver satisfactionSolver(ConstraintSatisfactionProblem csp, SolverConfig config) {
                val limits = config.getLimits();
                val cancellation = config.getCancellation();
                boolean hasContinuous = csp.getVariableDomains().values().stream()
                        .anyMatch(BoundedDomain.class::isInstance);
                boolean hasSets = csp.getVariableDomains().values().stream()
                        .anyMatch(SetBoundedDomain.class::isInstance);
                val fixpointPropagation = FixpointPropagation.Factory.INSTANCE.forProblem(csp, config.propagatesNogoods());
                // Integer.MAX_VALUE, not DEFAULT_MAX_RESTARTS: getSolution() reaches Luby-restart
                // search directly (see BoundSolver#getSolution below), so a restart cap would silently
                // turn SolverLimits.unlimited() into a bounded search. SolverLimits (node/time) remains
                // the only intended way to bound a search; restarts should never be it.
                // Search 0: the satisfaction chain runs one search, so forSearch leaves its
                // randomization exactly as configured.
                val independentSubproblemSolver = satisfactionSearch(config, 0, fixpointPropagation, Integer.MAX_VALUE);
                Solver afterPropagation = hasSets
                        ? SetBranchingSolver.builder().inner(independentSubproblemSolver).listener(config.getListener())
                                .limits(limits).cancellation(cancellation).statistics(config.getStatistics())
                                .fixpointPropagation(fixpointPropagation).build()
                        : independentSubproblemSolver;
                val propagationFixpointSolver = PropagationFixpointSolver.builder()
                        .inner(afterPropagation)
                        .snap(hasContinuous)
                        .listener(config.getListener())
                        .statistics(config.getStatistics())
                        .cancellation(cancellation)
                        .fixpointPropagation(fixpointPropagation)
                        .build();
                Solver chain = NodeConsistentSolver.builder().inner(propagationFixpointSolver).build();
                return new BoundSolver() {
                    @Override
                    public Stream<Assignment> getSolutions() {
                        limits.resetLimitReached();
                        return chain.getSolutions(csp);
                    }

                    @Override
                    public Optional<Assignment> getSolution() {
                        // Delegates to chain.getSolution(csp) (not getSolutions().findFirst()) so this
                        // actually reaches DomWdegLubySearch.getSolution()'s Luby-restart search rather than
                        // a plain first-element-of-stream traversal; DomWdegLubySearch throws
                        // LimitExceededException itself when limits are hit, so no manual check is needed here.
                        limits.resetLimitReached();
                        return chain.getSolution(csp);
                    }
                };
            }

            private BoundSolver optimizationSolver(ConstraintSatisfactionProblem csp,
                                                   ToDoubleFunction<Assignment> objective, SolverConfig config) {
                val limits = config.getLimits();
                val cancellation = config.getCancellation();
                boolean hasContinuous = csp.getVariableDomains().values().stream()
                        .anyMatch(BoundedDomain.class::isInstance);
                boolean hasSets = csp.getVariableDomains().values().stream()
                        .anyMatch(SetBoundedDomain.class::isInstance);
                // Filtered for a problem shaped like the ones this search will actually see, not for
                // csp as given: branch-and-bound layers its incumbent on as a LinearBoundConstraint
                // (ADR-0049), and forProblem filters on the constraint types present, so a csp with
                // no linear constraint of its own would yield a propagator list that cannot propagate
                // the very bound the search depends on. Layering a representative cut onto the probe
                // problem states that shape rather than asserting it: its bound value is irrelevant,
                // only its type is read here.
                val boundShapedCsp = objectiveBoundShape(csp, objective);
                val fixpointPropagation =
                        FixpointPropagation.Factory.INSTANCE.forProblem(boundShapedCsp, config.propagatesNogoods());
                // Withheld for a problem with BoundedDomain variables: this search is the satisfaction
                // chain's without that chain's interval-snapping fixpoint in front of it (see
                // satisfactionSearch), so a non-singleton IntervalDomain would reach a DomainValuesOrderer
                // that cannot enumerate one. Those problems keep branch-and-bound's own first descent.
                // Wrapped in a fixpoint, unlike the satisfaction chain's use of satisfactionSearch:
                // a bounded probe hands the search a problem carrying an objective cut, and without
                // propagating that first the search starts from root domains that do not reflect the
                // bound at all. On a job shop that is the difference between a question answered in
                // seconds and one that cannot be answered -- see ADR-0044. snap is irrelevant here,
                // since a problem with any BoundedDomain gets no seeder at all.
                //
                // Each search's propagator list is filtered for the problem that search is actually
                // given, never for csp: a probe's problem carries a LinearBoundConstraint cut that csp
                // itself need not have, and forProblem filters on the types present, so reusing csp's
                // list would hand the probe a search that cannot propagate its own bound. Recomputed
                // per search rather than reused for the unbounded first solution, because that search
                // is not handed csp either -- seeds is reached below this chain's own
                // preprocessing, so it passes whatever that narrowed csp to. At most one call per
                // probe, against a search measured in seconds.
                IncumbentSeeder incumbentSeeder = hasContinuous
                        ? null
                        : BoundedFirstSolution.builder()
                                .search((searchCsp, restartBudget, searchIndex) -> {
                                    val searchPropagation = FixpointPropagation.Factory.INSTANCE
                                            .forProblem(searchCsp, config.propagatesNogoods());
                                    return PropagationFixpointSolver.builder()
                                            .inner(satisfactionSearch(config, searchIndex, searchPropagation, restartBudget))
                                            .snap(false)
                                            .listener(config.getListener())
                                            .statistics(config.getStatistics())
                                            .cancellation(cancellation)
                                            .fixpointPropagation(searchPropagation)
                                            .build();
                                })
                                .build();
                // Handles any BoundedDomain variables itself -- see this class's own Javadoc and
                // ADR-0009 -- rather than being nested inside a BisectionConditioningSolver that runs
                // first, so it's the chain's terminal solver unconditionally.
                BranchAndBoundSolver complete = BranchAndBoundSolver.builder()
                        .objective(objective)
                        .selectorFactory(config.getVariableSelectorFactory())
                        .domainValuesOrderer(config.getValueOrder().create())
                        .inference(nogoodLearningInference(config, fixpointPropagation))
                        .fixpointPropagation(fixpointPropagation)
                        .limits(limits)
                        .nogoodStore(NogoodStore.forProblem(csp))
                        .restartNogoods(config.getRestartNogoods())
                        .statistics(config.getStatistics())
                        .listener(config.getListener())
                        .cancellation(cancellation)
                        // The seeder's searches take indices 0 upwards; this one takes the last, so
                        // its tie-breaking is never a replay of any of theirs.
                        .restartRandomization(config.getRestartRandomization().forSearch(Integer.MAX_VALUE))
                        .incumbentSeeder(incumbentSeeder)
                        .build();
                Solver terminal = config.getLargeNeighbourhoodSearch().isEnabled()
                        ? new NeighbourhoodSearchSolver(complete, config.getLargeNeighbourhoodSearch())
                        : complete;
                Solver afterPropagation = hasSets
                        ? SetBranchingSolver.builder().inner(terminal).objective(objective).listener(config.getListener())
                                .limits(limits).cancellation(cancellation).statistics(config.getStatistics())
                                .fixpointPropagation(fixpointPropagation).build()
                        : terminal;
                val propagationFixpointSolver = PropagationFixpointSolver.builder()
                        .inner(afterPropagation)
                        .snap(false)
                        .listener(config.getListener())
                        .statistics(config.getStatistics())
                        .cancellation(cancellation)
                        .fixpointPropagation(fixpointPropagation)
                        .build();
                Solver chain = NodeConsistentSolver.builder().inner(propagationFixpointSolver).build();
                return new BoundSolver() {
                    @Override
                    public Stream<Assignment> getSolutions() {
                        // Same reset as the satisfaction chain's two entry points above: the flag
                        // answers "did this solve run out of budget", so a solve must not inherit the
                        // verdict of the previous one on a shared SolverLimits. An incumbent seeder
                        // makes that easy to hit -- a probe that exceeds the limit sets the flag for
                        // reasons that have nothing to do with branch-and-bound's own search.
                        limits.resetLimitReached();
                        return chain.getSolutions(csp);
                    }

                    @Override
                    public Optional<Assignment> getSolution() {
                        limits.resetLimitReached();
                        return chain.getSolutions(csp).reduce((a, b) -> b);
                    }
                };
            }
        };
    }
}
