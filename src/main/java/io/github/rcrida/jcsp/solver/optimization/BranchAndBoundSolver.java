package io.github.rcrida.jcsp.solver.optimization;

import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import io.github.rcrida.jcsp.solver.Inference;
import io.github.rcrida.jcsp.solver.LimitExceededException;
import io.github.rcrida.jcsp.solver.LinearObjective;
import io.github.rcrida.jcsp.solver.RestartRandomization;
import io.github.rcrida.jcsp.solver.SearchProgress;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.solver.SolverCancelledException;
import io.github.rcrida.jcsp.solver.SolverConfig;
import io.github.rcrida.jcsp.solver.SolverDecorator;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.search.DepthFirst;
import io.github.rcrida.jcsp.search.DepthFirst.Step;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.control.SolverLimits;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.domains.BoundedDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.solver.backtrackingsearch.ForcedAssignment;
import io.github.rcrida.jcsp.solver.backtrackingsearch.RestartNogoodRecorder;
import io.github.rcrida.jcsp.solver.backtrackingsearch.RestartNogoods;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.DomainValuesOrderer;
import io.github.rcrida.jcsp.solver.backtrackingsearch.order.PhaseMemory;
import io.github.rcrida.jcsp.solver.backtrackingsearch.selector.AdaptiveVariableSelector;
import io.github.rcrida.jcsp.solver.backtrackingsearch.selector.Conflict;
import io.github.rcrida.jcsp.solver.optimization.lp.DualCertificate;
import io.github.rcrida.jcsp.solver.optimization.lp.LpBound;
import io.github.rcrida.jcsp.solver.optimization.lp.LpModelBuilder;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Spliterator;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * An optimization solver that applies branch-and-bound pruning. Whenever the cost of the current
 * partial assignment meets or exceeds the best complete solution found so far (the
 * <em>incumbent</em>), the branch is cut immediately.
 *
 * <p>Returns a stream of improving complete assignments (each strictly better than the previous);
 * the last element is the global optimum found within the search.
 *
 * <p>The objective is supplied at construction time by {@link Solver.Factory#createSolver(ConstraintSatisfactionProblem, ToDoubleFunction)},
 * so it must return a lower bound on the cost of any completion of a partial assignment.
 *
 * <p>Like {@link DomWdegLubySearch}, folds a shared {@link #nogoodStore} into every node: each
 * candidate value is checked and propagated against {@code nogoodStore.apply(csp)} rather than the
 * bare {@code csp}, and {@link #inference}'s {@link Inference#applyWithReason} is used instead of
 * plain {@link Inference#apply} so a domain wipeout's reason (when one can be derived) is recorded
 * back into the store. This is orthogonal to the incumbent-bound pruning above: a nogood records a
 * genuine constraint violation (permanently true regardless of the incumbent), while the bound cut
 * records a cost dominance relative to the current incumbent -- the two prunings compose freely.
 * <p>
 * {@link #cancellation} is checked at the same site as {@link #limits}, and behaves the same way a
 * limit hit does: the affected candidate is filtered out, so the stream simply yields whatever
 * improving solutions were already found. Unlike {@link DomWdegLubySearch}, this class has no
 * distinct single-solution algorithm of its own -- {@code getSolution()} just consumes this
 * stream -- so it never throws {@link SolverCancelledException}; the caller gets back the best
 * incumbent found so far, exactly like today's {@link LimitExceededException} asymmetry.
 * <p>
 * When {@link #objective} is itself a {@link LinearObjective}, the plain {@code
 * objective.applyAsDouble(partial) >= incumbent} pruning check for non-complete assignments is
 * replaced with a single per-node {@link LpModelBuilder#solve} call
 * (see ADR-0009), reused for two purposes: (1) a strictly tighter (never looser) bound than the
 * plain check under the same non-negative-coefficients/non-negative-domain assumption it already
 * requires, with an immediate prune on LP infeasibility -- a relaxation's infeasibility already
 * proves the unrelaxed subtree is infeasible too; and (2), when not pruned, choosing which variable
 * to branch on next: the currently-unassigned variable whose LP-relaxed value is farthest from an
 * integer (standard MIP "most fractional" branching), falling back to {@link #selectorFactory} when every LP-covered unassigned variable already has an integral
 * value, or none are LP-covered at all. This only changes <em>which</em> variable is decided next,
 * not how its domain is split -- unlike textbook MIP branching's binary {@code x<=floor(v)}/
 * {@code x>=ceil(v)} children, this class still enumerates {@link #domainValuesOrderer}'s full
 * ordering for whichever variable is chosen, so the benefit is search-order quality, not a
 * fundamentally tighter per-child bound. No separate opt-in is needed: {@link Solver.Factory}
 * passing a {@link LinearObjective} as {@code objective} (it implements {@link
 * ToDoubleFunction}{@code <Assignment>}) is what triggers this. Complete assignments are unaffected
 * -- their real cost is exact, so relaxing it would only add solve cost for no benefit.
 * <p>
 * {@link Solver.Factory} wires this class as the optimization chain's terminal solver even when the
 * problem has {@link BoundedDomain} variables, with {@link BisectionConditioningSolver} reached from
 * inside it rather than wrapped around it (see
 * <a href="../../../../../../../docs/adr/0009-joint-continuous-discrete-optimization.md">ADR-0009</a>).
 * Variable selection above only ever considers non-{@link
 * BoundedDomain} ("discrete") variables -- {@link #isDiscreteComplete} recognises the point where
 * every discrete variable is decided but {@link BoundedDomain} variables remain open, and {@link
 * #resolveContinuousResidual} takes over from there: it fills them directly from the same node's LP
 * solution when {@link #objective} is a {@link LinearObjective} and that fill is actually consistent
 * against every constraint (exact, since with every discrete variable already pinned the LP is no
 * longer an approximation for the remaining purely-continuous sub-problem), falling back to
 * {@link BisectionConditioningSolver} -- invoked once per discrete-complete leaf rather than once
 * for the whole search -- when the fast path doesn't apply or isn't sound (e.g. a
 * {@link BoundedDomain} variable also participates in a constraint the LP can't see, like {@link
 * ConstraintSatisfactionProblem.ConstraintSatisfactionProblemBuilder#productConstraint(java.util.Set,
 * io.github.rcrida.jcsp.constraints.Operator, Number)}). Continuous variables whose useful bounds
 * depend on a still-open discrete decision are therefore not bisected before that decision is made.
 * Which variable is branched on does not depend on {@link #selectorFactory} honouring that split:
 * {@link #branchVariable} substitutes a discrete variable whenever the selector picks a non-singleton
 * {@link BoundedDomain} one, since no {@link DomainValuesOrderer} can enumerate one.
 * <p>
 * Reaching the <em>first</em> solution is a pure feasibility search: there is no incumbent yet, so
 * neither the bound check in {@link #searchCut} nor the objective cut itself can prune anything,
 * and on a heavy-tailed problem one descent can commit to a subtree it never escapes. An optional
 * {@link #incumbentSeeder} is given that job instead, and how it goes about it is entirely its own
 * business -- {@link Solver.Factory} supplies a {@link BoundedFirstSolution} over the satisfaction
 * chain's own search. The search that follows restarts on a growing fail cutoff (see {@link
 * #failBudget}); the cutoff is unbounded, so the last run is never aborted, which is what keeps
 * draining this stream a proof of optimality. See
 * <a href="../../../../../../../docs/adr/0051-fail-driven-restarts-for-branch-and-bound.md">ADR-0051</a>,
 * <a href="../../../../../../../docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md">ADR-0041</a>
 * and <a href="../../../../../../../docs/adr/0044-bounded-probes-for-the-starting-incumbent.md">ADR-0044</a>.
 */
@Slf4j
@Value
@Builder
public class BranchAndBoundSolver implements Solver {
    /** Below this, an LP-relaxed value is treated as already integral rather than fractional. */
    private static final double FRACTIONAL_EPSILON = 1e-6;

    /** First cutoff, in failed candidates, of this solver's restart schedule. */
    static final long DEFAULT_RESTART_FAIL_BASE = 50;
    /** Factor by which this solver's cutoff grows from one restart to the next. */
    static final double DEFAULT_RESTART_GROWTH = 1.3;

    /**
     * Identity token under which this solver's reusable LP model is cached, per {@link
     * ConstraintSatisfactionProblem} -- see {@link LpModelBuilder#solve(ConstraintSatisfactionProblem,
     * LinearObjective, Object)} for why reuse is keyed on a per-solver token rather than shared. A
     * field with a direct initializer and no {@code @Builder.Default} is invisible to the generated
     * builder (Lombok's convention), so every instance gets its own; excluded from {@code equals}/
     * {@code hashCode}/{@code toString} so it cannot affect this value class's identity.
     */
    @EqualsAndHashCode.Exclude @ToString.Exclude @Getter(AccessLevel.NONE)
    Object lpModelCacheKey = new Object();

    /**
     * Builds the incumbent's bound as a propagated constraint; see {@link Bound}. Carries its
     * own single-slot cache, since the incumbent changes only when a strictly better solution is
     * found -- rare relative to the per-node rate it is consulted at -- so rebuilding the constraint
     * (which copies a variable set) at every node would be pure waste. Same field conventions and
     * rationale as {@link #lpModelCacheKey}: direct initializer so Lombok's builder never sees it,
     * and excluded from this value class's identity.
     */
    @EqualsAndHashCode.Exclude @ToString.Exclude @Getter(AccessLevel.NONE)
    ObjectiveCut objectiveCut = new ObjectiveCut();

    /**
     * Built once per {@link #getSolutions} call, as {@link DomWdegLubySearch} does and for the same
     * reason: an {@link AdaptiveVariableSelector} accumulates state about the search it is watching,
     * so two solves from one solver must not share one. Defaults to dom/wdeg with a cutset-first tier
     * via {@link AdaptiveVariableSelector.Factory#INSTANCE}, and {@link SolverConfig#getVariableSelectorFactory}
     * reaches here -- until this field existed it reached only the satisfaction chain, so setting it
     * and then calling {@link Solver.Factory#createSolver(ConstraintSatisfactionProblem, ToDoubleFunction)}
     * silently had no effect (ADR-0038).
     */
    @Builder.Default
    AdaptiveVariableSelector.@NonNull Factory selectorFactory = AdaptiveVariableSelector.Factory.INSTANCE;
    @NonNull DomainValuesOrderer domainValuesOrderer;
    @NonNull Inference inference;
    /**
     * The solve's propagation, which {@link #resolveContinuousResidual}'s bisection runs on each box
     * it cuts. {@link #inference} is built from it but can't stand in for it there: an {@link
     * Inference} propagates a search node's assignment, and a bisection narrows a domain no
     * assignment names.
     */
    @Builder.Default
    @NonNull FixpointPropagation fixpointPropagation = FixpointPropagation.FULL;
    @NonNull ToDoubleFunction<Assignment> objective;
    @Builder.Default
    @NonNull SolverLimits limits = SolverLimits.unlimited();
    /**
     * Accumulates the nogoods this search learns, and is emptied at the start of each {@link
     * #getSolutions} call: unlike {@link DomWdegLubySearch}'s, these are not unconditional facts.
     * A reason derived here comes from domains the objective cut has narrowed, so it means
     * "fails while costing less than the incumbent" -- sound for the rest of one search, where the
     * incumbent only tightens, and unsound for the next one, which starts unbounded again and would
     * otherwise inherit nogoods that refuse the prefix of its own optimum.
     */
    @Builder.Default
    @NonNull NogoodStore nogoodStore = new NogoodStore();
    /**
     * Shared token the root {@link Assignment} is seeded with (instead of a fresh {@code
     * Assignment.empty()}), so it's readable via {@link SolverConfig#getStatistics()} after the
     * call regardless of whether an improving solution was ever found.
     */
    @Builder.Default
    @NonNull Statistics statistics = new Statistics();
    @Builder.Default
    @NonNull SolverListener listener = SolverListener.NONE;
    @Builder.Default
    @NonNull Cancellation cancellation = Cancellation.NEVER;

    /**
     * Values from the current incumbent, tried first when branching -- solution-guided search.
     * Until this search finds an improving solution, it holds the deepest path reached instead,
     * which is what {@link DomWdegLubySearch} replays between its restarts: without it every run
     * starts from the value orderer alone, and a refutation that the satisfaction search finishes in
     * seconds is not finished at all. The first improving solution overwrites it ({@link
     * PhaseMemory#recordSolution}), after which depth can no longer displace it.
     * <p>
     * Branch-and-bound keeps descending after an improvement rather than restarting, and rebuilds
     * each subsequent path from {@link #domainValuesOrderer} alone, which knows nothing about the
     * solution just found. Since an improving solution is by construction the best region seen, its
     * values are the best available guess for the next one, and replaying them steers the search
     * back towards it instead of re-deriving the neighbourhood value by value.
     * <p>
     * Reordering candidate values cannot affect soundness or completeness -- every value is still
     * tried, and the incumbent bound alone decides what gets pruned. It only changes the order
     * improving solutions are discovered in, which is not something {@link #getSolutions} promises
     * beyond their being improving.
     */
    @Builder.Default
    @NonNull PhaseMemory phaseMemory = new PhaseMemory();

    /**
     * Supplies a solution to start from, before this class's own search begins -- or {@code null} to
     * descend straight into that search, which is what a directly-constructed solver gets. The
     * optimization chain passes a {@link BoundedFirstSolution} over the satisfaction chain's search.
     * <p>
     * How it finds one is entirely its own business, and nothing about it can affect correctness:
     * only the incumbent crosses the boundary, this class validates what it is handed, and every
     * solution after the first still comes from {@link #search}. See {@link IncumbentSeeder}.
     */
    @Builder.Default
    @Nullable IncumbentSeeder incumbentSeeder = null;

    /** Failed candidates the first run may see before it is abandoned; see {@link #failBudget}. */
    @Builder.Default
    long restartFailBase = DEFAULT_RESTART_FAIL_BASE;
    /** Factor by which each run's cutoff exceeds the last's; must exceed {@code 1}. */
    @Builder.Default
    double restartGrowth = DEFAULT_RESTART_GROWTH;
    /** Reseeds the selector's tie-breaking at the start of each run. */
    @Builder.Default
    @NonNull RestartRandomization restartRandomization = RestartRandomization.NONE;
    /**
     * Whether a run abandoned at its cutoff records the branches it had refuted, so the runs after it
     * do not refute them again -- see {@link RestartNogoods}. Sound for the rest of the solve, as
     * {@link #nogoodStore}'s other nogoods are: a branch refuted under one incumbent holds nothing better
     * than any later one. Only worth having if {@link #inference} propagates nogoods, which {@link
     * Solver.Factory} arranges whenever this is enabled.
     */
    @Builder.Default
    @NonNull RestartNogoods restartNogoods = RestartNogoods.NONE;

    /**
     * The best solution found so far in one solve, and its cost. Every run of the solve reads it and
     * the improving ones write it, so a neighbourhood run can start from the solution itself and not
     * only from its cost.
     */
    static final class Incumbent {
        double cost = Double.MAX_VALUE;
        @Nullable Assignment solution;
    }

    /**
     * One run's failure count against its cutoff. A run is abandoned by setting this, not by
     * throwing: an exception thrown while a lazy stream is being consumed would escape to the
     * caller's terminal operation, where nothing can recover from it.
     * <p>
     * A <em>restricted</em> run is a neighbourhood run. Its ending proves nothing about the whole
     * problem, and it is also cut off by a node budget as well as by failures, because a connected
     * neighbourhood can go deep for a long time without failing.
     * <p>
     * An unrestricted run carries the solve's {@link RestartNogoodRecorder}: the failure that abandons
     * it records what its path had refuted. A restricted run carries none, since what it refutes is
     * refuted only within its neighbourhood.
     */
    static final class RunState {
        private static final long NO_NODE_BUDGET = Long.MAX_VALUE;

        private final long failBudget;
        private final boolean restricted;
        private final long nodeBudget;
        private final Statistics statistics;
        private final @Nullable RestartNogoodRecorder recorder;
        private final long nodesAtStart;
        private long fails;

        private RunState(long failBudget, boolean restricted, long nodeBudget, Statistics statistics,
                         @Nullable RestartNogoodRecorder recorder) {
            this.failBudget = failBudget;
            this.restricted = restricted;
            this.nodeBudget = nodeBudget;
            this.statistics = statistics;
            this.recorder = recorder;
            this.nodesAtStart = statistics.getNodesExplored();
        }

        /** A run of the complete search, cut off by failures alone; the failure that abandons it records into {@code recorder}. */
        static RunState unrestricted(long failBudget, Statistics statistics, RestartNogoodRecorder recorder) {
            return new RunState(failBudget, false, NO_NODE_BUDGET, statistics, recorder);
        }

        /** A neighbourhood run, cut off by failures or by the nodes it has searched since it began. */
        static RunState restricted(long failBudget, long nodeBudget, Statistics statistics) {
            return new RunState(failBudget, true, nodeBudget, statistics, null);
        }

        /**
         * Counts a failed candidate at {@code level}; if that is the failure that abandons an
         * unrestricted run, records what the path down to {@code level} had refuted.
         */
        void fail(Level level) {
            fails++;
            if (recorder != null && fails == failBudget) {
                recorder.record(level.path());
            }
        }

        boolean restricted() {
            return restricted;
        }

        boolean aborted() {
            return fails >= failBudget
                    || (nodeBudget != NO_NODE_BUDGET && statistics.getNodesExplored() - nodesAtStart >= nodeBudget);
        }
    }

    /**
     * The cutoff of run {@code k} (1-based): {@code base * growth^(k-1)}, saturating at {@link
     * Long#MAX_VALUE}. It grows without bound, so some run outlasts the whole tree and ends
     * un-aborted -- which is what makes a drained stream a proof of optimality.
     */
    static long failBudget(long base, double growth, int k) {
        double budget = base * Math.pow(growth, k - 1);
        return budget >= Long.MAX_VALUE ? Long.MAX_VALUE : (long) Math.ceil(budget);
    }

    @Override
    public Stream<Assignment> getSolutions(@NonNull ConstraintSatisfactionProblem csp) {
        Search search = open(csp);
        int[] unrestricted = {0};
        return search.improvements(() -> search.unrestrictedRun(++unrestricted[0]));
    }

    /**
     * Opens the search of one solve: everything that is per-solve state, before any run is made. {@link
     * #getSolutions} makes the runs of the complete search over it; {@link NeighbourhoodSearchSolver} makes
     * those and others.
     */
    Search open(@NonNull ConstraintSatisfactionProblem csp) {
        log.info("Search space before branch-and-bound = {}", csp.getSearchSpace());
        Incumbent incumbent = new Incumbent();
        long deadline = limits.deadlineNanos();
        // Per-solve state, like the selector and the LP gate built below: a nogood here is relative
        // to the incumbent it was derived under, and this search starts unbounded -- see nogoodStore.
        nogoodStore.clear();
        // The cut-free constraint set, captured once: within this search nothing but our own cut
        // changes it, so it is what each node's cut is applied on top of. Any LinearBoundConstraint
        // csp already holds is the caller's own constraint and stays in this baseline -- there is no
        // mechanism by which a cut of ours could arrive on an incoming problem, so the stale-bound
        // hazard ADR-0048 guards against for nogoods cannot arise here at all.
        Bound rootBound = Bound.of(csp);
        // Fallback for a directly-constructed solver; in the full chain PropagationFixpointSolver
        // has already recorded the post-preprocessing figure and first-write-wins keeps it.
        statistics.updateRootSearchSpace(csp.getSearchSpace());
        // Whether any domain is continuous is invariant for a solve -- narrowing an IntervalDomain
        // yields an IntervalDomain -- so it is decided once here rather than rediscovered by
        // isDiscreteComplete scanning every domain at every node of a problem that has none.
        boolean hasContinuous = csp.getVariableDomains().values().stream().anyMatch(BoundedDomain.class::isInstance);
        if (restartFailBase <= 0 || restartGrowth <= 1.0) {
            throw new IllegalArgumentException("restartFailBase must be positive and restartGrowth above 1, got: "
                    + restartFailBase + ", " + restartGrowth);
        }
        return new Search(csp, incumbent, deadline, rootBound, hasContinuous,
                selectorFactory.createSelector(csp.getConstraints()), lpGateFor(csp));
    }

    /** One run of a solve, and the state that says whether the stream of runs goes on after it. */
    record Run(RunState state, Stream<Assignment> found) {}

    /**
     * One solve in progress: its incumbent, its objective bound, the selector and LP gate the complete
     * search's runs share, and the starting solution the seeder supplied. It makes runs; what order to make
     * them in is the caller's, so {@link #getSolutions} makes only unrestricted ones and {@link
     * NeighbourhoodSearchSolver} interleaves others.
     */
    final class Search {
        final ConstraintSatisfactionProblem csp;
        final Incumbent incumbent;
        final Bound rootBound;
        final boolean hasContinuous;
        private final long deadline;
        private final AdaptiveVariableSelector selector;
        private final LpGate lpGate;
        private final RestartNogoodRecorder recorder;
        /** The backtracks counted before the first unrestricted run, so the seeder's are not judged. */
        private long backtracksAtStart;

        Search(ConstraintSatisfactionProblem csp, Incumbent incumbent, long deadline, Bound rootBound,
               boolean hasContinuous, AdaptiveVariableSelector selector, LpGate lpGate) {
            this.csp = csp;
            this.incumbent = incumbent;
            this.deadline = deadline;
            this.rootBound = rootBound;
            this.hasContinuous = hasContinuous;
            this.selector = selector;
            this.lpGate = lpGate;
            this.recorder = new RestartNogoodRecorder(restartNogoods, nogoodStore, statistics, listener);
        }

        /**
         * The seeder's solutions, each as it is adopted, then the improving solutions of the runs {@code next}
         * supplies, one after another. Each unrestricted run is a complete DFS from the root under whatever
         * incumbent exists by then; one that hits its cutoff is abandoned and the next starts, so the stream is
         * a proof of optimality only when an unrestricted run ends un-aborted. A flat iterate/flatMap rather than
         * a nested concat per run: the latter's depth would grow with the number of restarts.
         */
        Stream<Assignment> improvements(Supplier<Run> next) {
            Run[] previous = new Run[1];
            Stream<Assignment> runs = Stream.iterate(1, k -> k + 1)
                    .takeWhile(k -> k == 1 || (carriesOn(previous[0].state()) && !cancellation.isCancelled()))
                    .flatMap(k -> {
                        if (k == 1) {
                            // The search-space snapshots are first-write-wins, so whatever the seeder's
                            // own searches recorded (a probe that was cancelled mid-descent, say) would
                            // otherwise stand in for this search's figures -- which is what
                            // getRemainingSearchSpace documents them to be.
                            statistics.clearSearchSpaceSnapshots();
                        }
                        previous[0] = next.get();
                        return previous[0].found();
                    });
            return Stream.concat(seeds(csp, incumbent), runs);
        }

        /** Unrestricted run {@code u} (1-based): a complete search from the root, cut off after its failure budget. */
        Run unrestrictedRun(int u) {
            if (u == 1) {
                backtracksAtStart = statistics.getBacktracks();
            } else {
                statistics.addRestarts(1);
                listener.onRestart(u - 1);
                recorder.restarted(statistics.getBacktracks() - backtracksAtStart);
            }
            RunState run = RunState.unrestricted(failBudget(restartFailBase, restartGrowth, u), statistics, recorder);
            selector.onRestart(restartRandomization.randomFor(u));
            domainValuesOrderer.onRestart(u);
            lpGate.restarted();
            return new Run(run, DepthFirst.flatten(search(csp, rootAssignment(), incumbent, deadline, 1.0,
                    new SearchProgress(), selector, lpGate, hasContinuous, rootBound, run, DualCertificate.NONE, null)));
        }

        /**
         * A search below {@code start}, with {@code assignment} already made, as a restricted run under
         * {@code state}: its own selector and LP gate keep the complete search's state as it would have been,
         * the gate's schedule starting over as at a restart.
         */
        Run restrictedRun(ConstraintSatisfactionProblem start, Assignment assignment, Bound bound,
                          AdaptiveVariableSelector ownSelector, LpGate ownGate, RunState state) {
            // Each restricted run searches from its own root with no certificate, so its gate starts over.
            ownGate.restarted();
            return new Run(state, DepthFirst.flatten(search(start, assignment, incumbent, deadline, 1.0,
                    new SearchProgress(), ownSelector, ownGate, false, bound, state, DualCertificate.NONE, null)));
        }

        /** The root bound tightened to the incumbent as it now stands. */
        Bound tightened() {
            return rootBound.tightenedTo(objective, objectiveCut, csp, incumbent.cost);
        }

        AdaptiveVariableSelector newSelector() {
            return selectorFactory.createSelector(csp.getConstraints());
        }

        LpGate newLpGate() {
            return lpGateFor(csp);
        }

        /**
         * Whether the stream of runs goes on after {@code previous}: an unrestricted run that was cut off, or
         * a restricted run, which always does unless a limit has been reached.
         */
        private boolean carriesOn(RunState previous) {
            return previous.restricted()
                    ? limits.checkStop(cancellation, statistics.getNodesExplored(), deadline) == SolverLimits.StopReason.NONE
                    : previous.aborted();
        }
    }

    /**
     * The incumbent's cut as this search carries it: the solve's cut-free structural constraint set,
     * plus whichever cut is currently in the problem ({@code null} before the first incumbent).
     * <p>
     * The pair lives in the search rather than on the problem, which is the point of carrying the cut
     * structurally: {@link #cut} is the O(1) answer to "is the problem already carrying the current
     * bound", which a layered slot used to provide and which scanning the constraint set per node
     * would not. The {@link Structure} is invariant for the solve -- nothing between this class and
     * the fixpoint adds a constraint -- so a new cut is applied on top of it rather than by removing
     * the old one from whatever the node happens to hold.
     */
    record Bound(@NonNull Structure structure,
                         @Nullable LinearBoundConstraint<Integer> cut) {

        /** The cut-free bound of a search rooted at {@code root}. */
        static Bound of(ConstraintSatisfactionProblem root) {
            return new Bound(new Structure(root), null);
        }

        /**
         * This bound tightened to {@code incumbent}, or {@code this} when there is nothing to change
         * -- no incumbent yet, no expressible cut, or the cut for this incumbent is the one already
         * applied. Reference equality suffices because {@link ObjectiveCut} caches one constraint
         * object per bound value.
         */
        Bound tightenedTo(ToDoubleFunction<Assignment> objective, ObjectiveCut objectiveCut,
                           ConstraintSatisfactionProblem csp, double incumbent) {
            if (!(objective instanceof LinearObjective linearObjective) || incumbent == Double.MAX_VALUE) {
                return this;
            }
            LinearBoundConstraint<Integer> next = objectiveCut.constraintFor(linearObjective, incumbent, csp);
            return next == null || next == cut ? this : new Bound(structure, next);
        }

        /** {@code csp} with this cut in its constraint set, replacing any earlier one. */
        ConstraintSatisfactionProblem applyTo(ConstraintSatisfactionProblem csp) {
            return csp.withStructureOf(structure.templateFor(cut));
        }
    }

    /**
     * A search's root problem and cut-free constraint set, with the root bounded by the latest cut
     * applied: every node taking that cut shares the template's constraint graph, so the graph is
     * built once per cut rather than once per node that inherits a stale one. One slot suffices, as
     * the bound only tightens.
     */
    static final class Structure {
        private final ConstraintSatisfactionProblem root;
        private final Set<Constraint> structural;
        private final AtomicReference<Template> latest = new AtomicReference<>();

        private record Template(LinearBoundConstraint<Integer> cut, ConstraintSatisfactionProblem problem) {}

        Structure(ConstraintSatisfactionProblem root) {
            this.root = root;
            this.structural = root.getConstraints();
        }

        /** The root with {@code cut} added to the cut-free constraint set. */
        ConstraintSatisfactionProblem templateFor(LinearBoundConstraint<Integer> cut) {
            Template template = latest.get();
            if (template == null || template.cut() != cut) {
                template = new Template(cut, root.toBuilder().clearConstraints().constraints(structural).constraint(cut).build());
                latest.set(template);
            }
            return template.problem();
        }
    }

    /**
     * The LP-bound policy for one solve: the ordinary backing-off {@link LpGate} when the objective
     * cut will carry the incumbent, and {@link LpGate#alwaysSolving} when it cannot.
     * <p>
     * Backing off is sound either way -- a skipped bound forgoes pruning rather than admitting
     * anything -- but it is only affordable while something else enforces the incumbent. An objective
     * with no expressible cut (a fractional coefficient, say) has nothing else: {@link #searchCut}
     * deliberately does not fall back to {@code objective.applyAsDouble} for a {@link LinearObjective},
     * so a gated-off node would carry no bound at all and the search would enumerate.
     */
    private LpGate lpGateFor(ConstraintSatisfactionProblem csp) {
        return objective instanceof LinearObjective linearObjective
                && ObjectiveCut.isExpressible(linearObjective, csp)
                ? new LpGate()
                : LpGate.alwaysSolving();
    }

    /** The root of one search: a fresh {@link Assignment} carrying this solver's shared per-solve state. */
    Assignment rootAssignment() {
        return Assignment.builder().statistics(statistics).listener(listener).cancellation(cancellation).build();
    }

    /**
     * Adopts each of {@link #incumbentSeeder}'s {@link IncumbentSeeder#seeds} as the incumbent as it
     * arrives, so the search below begins with a bound instead of having to find one, and a solution
     * the seeder found early is emitted then rather than when it stops looking. Empty when there is
     * no seeder or it found nothing, in which case the search below simply starts unbounded. Lazy:
     * the seeder is not asked until the stream is.
     * <p>
     * Each is validated before being trusted, the same way {@link #resolveContinuousResidual}
     * validates its LP fill: a solution to {@code csp} is feasible for the optimization problem too
     * (an objective is not a constraint), but that is a property of the seeder rather than of
     * anything checked here, and an incumbent that is not actually feasible would prune away real
     * solutions.
     * <p>
     * Only the incumbent is taken from it. The solution's values are <em>not</em> written to
     * {@link #phaseMemory} (see {@link #resolveComplete}, which records its own): a seeder ranks by
     * feasibility first and cost second at best, so replaying its path steers branching toward a
     * region chosen with little regard for cost -- measurably worse solutions, per
     * <a href="../../../../../../../docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md">ADR-0041</a>.
     */
    private Stream<Assignment> seeds(ConstraintSatisfactionProblem csp, Incumbent incumbent) {
        if (incumbentSeeder == null) {
            return Stream.empty();
        }
        return StreamSupport.stream(() -> incumbentSeeder.seeds(csp, objective).spliterator(),
                        Spliterator.ORDERED | Spliterator.NONNULL, false)
                .filter(solution -> solution.isComplete(csp) && solution.isConsistent(csp))
                .flatMap(solution -> accept(solution, incumbent).stream());
    }

    /**
     * The node a search node was branched from: the problem its forced values were found in, before
     * any cut or filtering, its assignment once extended by them, and the level it branched at.
     * Lets the node below look only at what changed since.
     */
    private record Branched(ConstraintSatisfactionProblem entered, Assignment assignment, Level level) {
    }

    /**
     * One branching level of a run's current path: the variable branched on, its candidates and how
     * many of them the search has entered. Chained to its parent, so the level a run is abandoned at
     * names the whole path for {@link RestartNogoodRecorder#record}.
     */
    @Getter
    static final class Level implements RestartNogoodRecorder.Branch {
        private final @Nullable Level parent;
        private final Variable<?> variable;
        @Setter private List<?> candidates = List.of();
        @Setter private int entered;

        Level(@Nullable Level parent, Variable<?> variable) {
            this.parent = parent;
            this.variable = variable;
        }

        /** The levels from the root down to this one. */
        List<Level> path() {
            List<Level> path = new ArrayList<>();
            for (Level level = this; level != null; level = level.parent) {
                path.add(level);
            }
            Collections.reverse(path);
            return path;
        }
    }

    /** One node of the search; {@code parent} is the node it was branched from, or {@code null} at a root. */
    private Stream<Step<Assignment>> search(ConstraintSatisfactionProblem csp,
                                       Assignment assignment,
                                       Incumbent incumbent,
                                       long deadline,
                                       double weight,
                                       SearchProgress progress,
                                       AdaptiveVariableSelector selector,
                                       LpGate lpGate,
                                       boolean hasContinuous,
                                       Bound inherited,
                                       RunState run,
                                       DualCertificate certificate,
                                       @Nullable Branched parent) {
        List<Variable<?>> assignedSinceParent = new ArrayList<>();
        Optional<Assignment> forced;
        if (parent == null) {
            forced = ForcedAssignment.extend(csp, assignment);
        } else {
            assignedSinceParent.add(parent.level().getVariable());
            forced = ForcedAssignment.extend(csp, assignment, parent.entered(), assignedSinceParent);
        }
        if (forced.isEmpty()) {
            return Stream.empty();
        }
        ConstraintSatisfactionProblem entered = csp;
        assignment = forced.get();
        if (assignment.isComplete(csp) || (hasContinuous && isDiscreteComplete(csp, assignment))) {
            return resolveComplete(csp, assignment, incumbent);
        }
        Bound bound = inherited.tightenedTo(objective, objectiveCut, csp, incumbent.cost);
        // Only when the cut changed. That is once per node inheriting a stale cut -- every open sibling
        // at every level after an improvement -- so the node takes the cut's shared template graph
        // (see Structure) rather than building one: tens of thousands of nodes share a few dozen cuts.
        ConstraintSatisfactionProblem bounded = bound == inherited ? csp : bound.applyTo(csp);
        // Declared exactly when this node took a new cut on. Both levels of the fixpoint are woken by
        // changed *variables*, so a constraint new to the problem is in no diff the inference can
        // take, however it reached the problem, and would otherwise go unvisited.
        //
        // Only on change, not every node, because the cut reads nothing but its own variables: if
        // none of them has moved since it last ran, re-propagating it cannot narrow anything, and the
        // dirty-driven mechanism already visits it whenever one of them does move. Declaring per node
        // measured 22 optima against 23, and slower (ADR-0049).
        Set<Variable<?>> boundVariables = bound == inherited ? Set.of() : bound.cut().getVariables();
        return searchCut(bounded, boundVariables, bound, assignment, incumbent, deadline, weight, progress,
                selector, lpGate, hasContinuous, run, certificate, entered, parent, assignedSinceParent);
    }

    /**
     * {@link #search}'s continuation once the objective cut is in {@code csp}'s constraint set.
     * {@code boundVariables} is that cut's own scope when this node took it on, empty otherwise,
     * carried down to {@link #inferOrExplain} so the child's propagation is seeded with it;
     * {@code appliedBound} is handed to the children so each can tell whether its own cut is already
     * applied -- see {@link Bound} and {@link #search}. {@code entered} is the problem {@link #search}
     * found this node's forced values in, and {@code assignedSinceParent} what this node assigned
     * beyond {@code parent}'s assignment.
     */
    private Stream<Step<Assignment>> searchCut(ConstraintSatisfactionProblem csp,
                                         Set<Variable<?>> boundVariables,
                                         Bound appliedBound,
                                         Assignment assignment,
                                         Incumbent incumbent,
                                         long deadline,
                                         double weight,
                                         SearchProgress progress,
                                         AdaptiveVariableSelector selector,
                                         LpGate lpGate,
                                         boolean hasContinuous,
                                         RunState run,
                                         DualCertificate inherited,
                                         ConstraintSatisfactionProblem entered,
                                         @Nullable Branched parent,
                                         List<Variable<?>> assignedSinceParent) {
        Optional<Variable<?>> hint = Optional.empty();
        DualCertificate certificate = inherited;
        if (objective instanceof LinearObjective linearObjective) {
            if (lpGate.solveThisNode(weight)) {
                Optional<LpBound> bound = LpModelBuilder.solve(csp, linearObjective, lpModelCacheKey);
                boolean cut = bound.isEmpty() || bound.get().lowerBound() >= incumbent.cost;
                lpGate.record(cut);
                if (cut) {
                    return Stream.empty();
                }
                hint = selectFractionalVariable(csp, assignment, bound.get());
                certificate = bound.get().certificate();
            } else {
                // The schedule skipped this node: bound it by the last certificate solved above it.
                certificate = inherited.within(csp);
                if (certificate.bound() >= incumbent.cost) {
                    return Stream.empty();
                }
            }
            Optional<Map<Variable<?>, Domain<?>>> filtered =
                    filterByReducedCost(csp, certificate, improvementLimit(appliedBound, incumbent));
            if (filtered.isEmpty()) {
                return Stream.empty();
            }
            if (!filtered.get().isEmpty()) {
                csp = csp.withDomains(filtered.get());
                Set<Variable<?>> changed = new LinkedHashSet<>(boundVariables);
                changed.addAll(filtered.get().keySet());
                boundVariables = changed;
            }
            // A skipped node gets no most-fractional hint, and no fallback to the
            // objective.applyAsDouble check below either -- that evaluates a LinearObjective over a
            // *partial* assignment, which is not a lower bound once any coefficient is negative. Its
            // bound is the re-taken certificate, if one was solved above it, and the incumbent stays
            // enforced by the cut in the constraint set; a search whose objective has no expressible
            // cut is given a gate that never skips (see getSolutions).
        } else if (objective.applyAsDouble(assignment) >= incumbent.cost) {
            return Stream.empty();
        }
        ConstraintSatisfactionProblem node = csp;
        Assignment current = assignment;
        // A node taking the LP's hint does not ask the selector, so its children's ask falls back to
        // a walk of the assignment: the parent they name is not on the selector's trail.
        Variable<?> variable = branchVariable(node, assignment, hint.orElseGet(() -> parent == null
                ? selector.select(node, current)
                : selector.select(node, current, parent.assignment(), assignedSinceParent)));
        return searchValues(variable, node, boundVariables, appliedBound, assignment, incumbent, deadline, weight,
                progress, selector, lpGate, hasContinuous, run, certificate, new Branched(entered, assignment,
                        new Level(parent == null ? null : parent.level(), variable)));
    }

    /**
     * The most a solution improving on {@code incumbent} can cost: one less where {@code bound} carries
     * an objective cut, since a cut is built only for an objective whose every value is an integer
     * (see {@link ObjectiveCut}), and the incumbent's own cost where it does not.
     */
    private static double improvementLimit(Bound bound, Incumbent incumbent) {
        return bound.cut() != null ? incumbent.cost - 1 : incumbent.cost;
    }

    /**
     * The narrowings {@code certificate} proves at a node: each discrete numeric domain cut down to the
     * values whose certified bound may be at most {@code limit}, the most an improvement on the
     * incumbent can cost, so none is lost (reduced-cost filtering, ADR-0087). A continuous domain is
     * left alone. Empty when a domain empties, since nothing below the node can improve on the
     * incumbent: a fresh solve that did not cut cannot do that, its bound being within the limit,
     * but a certificate re-taken below it can certify past the limit and short of the incumbent.
     */
    private static Optional<Map<Variable<?>, Domain<?>>> filterByReducedCost(ConstraintSatisfactionProblem csp,
                                                                           DualCertificate certificate,
                                                                           double limit) {
        Map<Variable<?>, Domain<?>> narrowed = new LinkedHashMap<>();
        for (var entry : certificate.boundsAtMost(limit).entrySet()) {
            if (csp.getDomain(entry.getKey()) instanceof NumericDiscreteDomain<?> domain) {
                Domain<?> kept = domain.withBounds(entry.getValue()[0], entry.getValue()[1]);
                if (kept.isEmpty()) {
                    return Optional.empty();
                }
                narrowed.put(entry.getKey(), kept);
            }
        }
        return Optional.of(narrowed);
    }

    /**
     * The variable to branch on: {@code selected} as the selector chose it, or a discrete substitute
     * when it chose a <em>non-singleton</em> {@link BoundedDomain} one. Reaching this point already
     * means some discrete variable is still open (the {@link #isDiscreteComplete} check in {@link
     * #search} didn't short-circuit), so there is always a substitute to find, chosen by smallest
     * remaining domain.
     * <p>
     * A continuous variable is never branched on here: {@link #resolveContinuousResidual} resolves
     * them all at once, and {@link #domainValuesOrderer} cannot enumerate a non-singleton {@link
     * BoundedDomain} at all (e.g. {@link
     * io.github.rcrida.jcsp.solver.backtrackingsearch.order.LeastConstrainingValueOrderer} casting to
     * {@link io.github.rcrida.jcsp.domains.DiscreteDomain}). A <em>singleton</em> {@link
     * BoundedDomain} is fine -- e.g. {@code flugpl}'s {@code STM1}, pinned by its own equality
     * constraint before search even starts -- since the orderers special-case it.
     * <p>
     * Substituting rather than requiring the selector to prefer discrete variables, because the
     * default selector does not: dom/wdeg ({@link AdaptiveVariableSelector.Factory#INSTANCE}, what
     * {@link Solver.Factory} wires in per ADR-0038, cutset tier or not) ranks on {@code domainSize / weight}, and a
     * discrete variable whose weight is still zero scores {@link Double#MAX_VALUE} -- worse than any
     * non-singleton {@link BoundedDomain}, whose {@code size()} caps the ratio at {@link
     * Integer#MAX_VALUE}. Late in a descent, where the remaining discrete variables often share no
     * constraint with another unassigned variable, that is an ordinary outcome rather than a
     * misconfiguration, and it used to throw out of the caller's stream.
     */
    private static Variable<?> branchVariable(ConstraintSatisfactionProblem csp, Assignment assignment,
                                               Variable<?> selected) {
        if (!(csp.getDomain(selected) instanceof BoundedDomain<?> bd) || bd.isSingleton()) {
            return selected;
        }
        log.debug("Selector chose continuous {} while a discrete variable was open; substituting", selected);
        // orElseThrow() without a message: unreachable, since isDiscreteComplete short-circuited.
        return csp.getVariableDomains().entrySet().stream()
                .filter(entry -> !(entry.getValue() instanceof BoundedDomain<?>)
                        && assignment.getValue(entry.getKey()).isEmpty())
                .min(Comparator.comparingInt(entry -> entry.getValue().size()))
                .orElseThrow()
                .getKey();
    }

    /**
     * Whether every non-{@link BoundedDomain} ("discrete") variable in {@code csp} has a value in
     * {@code assignment}, regardless of whether any {@link BoundedDomain} variable does. Vacuously
     * true for a purely continuous problem (no discrete variables to wait for), which is what makes
     * {@link #resolveComplete} degenerate correctly to "resolve the whole thing via {@link
     * #resolveContinuousResidual}" for a CSP like {@code ContinuousOptimizationTest}'s.
     * <p>
     * Called only when the problem has a {@link BoundedDomain} variable at all. Otherwise it is the
     * same predicate as {@link Assignment#isComplete}, which {@link #search} has just evaluated, so
     * on the problems that make up most of a corpus this would be a second whole-variable-map scan
     * per internal node that can only ever return false.
     */
    private static boolean isDiscreteComplete(ConstraintSatisfactionProblem csp, Assignment assignment) {
        return csp.getVariableDomains().entrySet().stream()
                .filter(e -> !(e.getValue() instanceof BoundedDomain<?>))
                .allMatch(e -> assignment.getValue(e.getKey()).isPresent());
    }

    /**
     * Resolves whatever remains -- nothing, if {@code assignment} is already fully complete, or the
     * open {@link BoundedDomain} variables via {@link #resolveContinuousResidual} otherwise -- into a
     * single candidate solution, then applies the same cost/incumbent check every complete assignment
     * gets.
     * <p>
     * This is also where {@link #phaseMemory} is written, rather than inside {@link #accept}: these
     * are the solutions <em>this</em> search found, so their values are evidence about where cheap
     * solutions live. {@link #seeds}' solutions are not, and are deliberately not recorded.
     */
    private Stream<Step<Assignment>> resolveComplete(ConstraintSatisfactionProblem csp, Assignment assignment, Incumbent incumbent) {
        Optional<Assignment> complete = assignment.isComplete(csp)
                ? Optional.of(assignment)
                : resolveContinuousResidual(csp, assignment, incumbent.cost);
        Optional<Assignment> accepted = complete.flatMap(solution -> accept(solution, incumbent));
        accepted.ifPresent(solution -> phaseMemory.recordSolution(solution));
        return accepted.stream().map(DepthFirst::found);
    }

    /**
     * Adopts {@code solution} as the new incumbent and returns it, or {@link Optional#empty()} when
     * it does not strictly improve on the current one and so is not something {@link #getSolutions}
     * may emit. Shared by the two places a candidate solution arrives from -- {@link
     * #resolveComplete}'s own leaves and {@link #seeds}'s injected search -- so that the
     * cost test and the {@link #listener} notification cannot drift apart between them.
     * <p>
     * Writing {@link #phaseMemory} is deliberately <em>not</em> part of this, and is left to
     * {@link #resolveComplete}: a solution this class found is evidence about where cheap solutions
     * live, whereas {@link #seeds}'s came from a search that never looked at the objective.
     */
    private Optional<Assignment> accept(Assignment solution, Incumbent incumbent) {
        double cost = objective.applyAsDouble(solution);
        if (cost >= incumbent.cost) {
            return Optional.empty();
        }
        incumbent.cost = cost;
        incumbent.solution = solution;
        log.info("Found improving solution with cost {}: {}", cost, solution);
        listener.onIncumbentImproved(solution, cost);
        return Optional.of(solution);
    }

    /**
     * Fills the {@link BoundedDomain} variables {@code assignment} left open. Tries the exact fast
     * path first -- when {@link #objective} is a {@link LinearObjective}, the same node's LP solution
     * already gives the optimal value for every {@link BoundedDomain} variable the LP model covers;
     * with every discrete variable already pinned, that's no longer an approximation for the
     * remaining purely-continuous sub-problem, just its exact solution -- accepted only if it fills
     * every open variable and satisfies every constraint (a {@link BoundedDomain} variable can
     * participate in a constraint the LP can't see, e.g. {@link
     * ConstraintSatisfactionProblem.ConstraintSatisfactionProblemBuilder#productConstraint(java.util.Set,
     * io.github.rcrida.jcsp.constraints.Operator, Number)}, which this
     * consistency check catches). Falls back to a fresh, single-use {@link BisectionConditioningSolver}
     * over just this residual otherwise, with {@link SolverDecorator#forcedSolution} as its own
     * {@code inner}: {@link BisectionConditioningSolver#getSolutions} delegates straight to {@code
     * inner} without bisecting at all whenever {@code csp} already has no non-singleton {@link
     * BoundedDomain} variable left -- a common case, not just a defensive fallback, since a {@link
     * BoundedDomain} residual variable can collapse to a singleton via propagation triggered by the
     * very inference step that completes the last discrete decision, before {@link #selectorFactory} ever gets a chance to pick it up through the ordinary branching
     * path. {@link SolverDecorator#forcedSolution} is exactly the right tool for that: extract the
     * now-singleton values and validate them, the same way {@link BisectionConditioningSolver}'s own
     * fully-bisected leaves already do internally. {@code incumbent} seeds the fallback's own
     * bisection recursion (see {@link BisectionConditioningSolver#getSolutions(ConstraintSatisfactionProblem,
     * double)}), so a residual that can't possibly beat a bound already found elsewhere in the outer
     * search is pruned immediately rather than fully explored from scratch on every discrete-complete
     * leaf.
     */
    private Optional<Assignment> resolveContinuousResidual(ConstraintSatisfactionProblem csp, Assignment assignment, double incumbent) {
        if (objective instanceof LinearObjective linearObjective) {
            Optional<Assignment> viaLp = LpModelBuilder.solve(csp, linearObjective, lpModelCacheKey)
                    .map(bound -> mergeUnassigned(assignment, bound.solution()))
                    .filter(candidate -> candidate.isComplete(csp) && candidate.isConsistent(csp));
            if (viaLp.isPresent()) {
                return viaLp;
            }
        }
        BisectionConditioningSolver bisection = BisectionConditioningSolver.builder()
                .inner(candidate -> SolverDecorator.forcedSolution(candidate).stream())
                .epsilon(Solver.Factory.DEFAULT_BISECTION_EPSILON)
                .objective(objective)
                .fixpointPropagation(fixpointPropagation)
                .statistics(statistics)
                .cancellation(cancellation)
                .build();
        // Not bisection.getSolution(csp): that's BisectionConditioningSolver's own
        // getSolutions(csp).findFirst() -- the first improving point its left-to-right recursive
        // descent happens to reach, not the best one. Exhausting the full improving stream and
        // taking the last element is what actually converges to this residual's optimum.
        return bisection.getSolutions(csp, incumbent).reduce((a, b) -> b).map(assignment::merge);
    }

    /**
     * Merges {@code values} into {@code assignment} for whichever of its keys {@code assignment}
     * hasn't already decided -- {@code values} may cover more than just the currently-open variables
     * (an LP model's {@link LpBound#solution()} spans every variable it built rows for, including
     * already-singleton ones), so already-decided keys are left untouched rather than overwritten.
     */
    private static Assignment mergeUnassigned(Assignment assignment, Map<Variable<?>, Double> values) {
        Map<Variable<?>, Object> unassigned = new HashMap<>();
        for (var entry : values.entrySet()) {
            if (assignment.getValue(entry.getKey()).isEmpty()) {
                unassigned.put(entry.getKey(), entry.getValue());
            }
        }
        return assignment.merge(Assignment.of(unassigned));
    }

    /**
     * Among {@code bound}'s LP-covered variables that {@code assignment} hasn't decided yet and whose
     * domain isn't a {@link BoundedDomain} (see this class's own Javadoc for why continuous variables
     * are never a branching candidate here), picks the one whose relaxed value is farthest from an
     * integer ({@code min(frac, 1-frac)}, maximal at a half-integer) -- standard MIP "most fractional"
     * branching. {@link Optional#empty()} when no unassigned discrete variable is LP-covered, or
     * every covered one is already within {@link #FRACTIONAL_EPSILON} of an integer, letting the
     * caller fall back to {@link #selectorFactory}.
     */
    private Optional<Variable<?>> selectFractionalVariable(ConstraintSatisfactionProblem csp, Assignment assignment, LpBound bound) {
        Variable<?> best = null;
        double bestFractionality = FRACTIONAL_EPSILON;
        for (var entry : bound.solution().entrySet()) {
            Variable<?> variable = entry.getKey();
            if (assignment.getValue(variable).isPresent() || csp.getDomain(variable) instanceof BoundedDomain<?>) {
                continue;
            }
            double value = entry.getValue();
            double fractionality = Math.min(value - Math.floor(value), Math.ceil(value) - value);
            if (fractionality > bestFractionality) {
                bestFractionality = fractionality;
                best = variable;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Wildcard-capture helper: binds {@code T} so that {@code getDomain(variable)} and
     * {@code withValue(variable, value)} share the same type argument, avoiding an unchecked cast.
     * {@code here} is this node, as its children's parent.
     */
    private <T> Stream<Step<Assignment>> searchValues(Variable<T> variable,
                                                 ConstraintSatisfactionProblem csp,
                                                 Set<Variable<?>> boundVariables,
                                                 Bound appliedBound,
                                                 Assignment assignment,
                                                 Incumbent incumbent,
                                                 long deadline,
                                                 double weight,
                                                 SearchProgress progress,
                                                 AdaptiveVariableSelector selector,
                                                 LpGate lpGate,
                                                 boolean hasContinuous,
                                                 RunState run,
                                                 DualCertificate certificate,
                                                 Branched here) {
        // Merged once for the direct check below, which reads the store's live by-variable index and
        // so sees everything recorded since. The merged constraint *set* a fixpoint propagates is a
        // snapshot, though, so the one handed to the inference is re-taken per candidate, as each
        // is descended into -- as DomWdegLubySearch does, and for the same reason: a nogood learned while
        // backtracking one sibling value must be visible to every later sibling's propagation, that
        // being the branch most likely to re-derive the same failure.
        ConstraintSatisfactionProblem cspWithNogoods = nogoodStore.apply(csp);
        @SuppressWarnings("unchecked")
        List<T> candidates = (List<T>) phaseMemory.prioritise(variable,
                (List<Object>) domainValuesOrderer.order(csp, variable, assignment).toList());
        double childWeight = weight / candidates.size();
        Level level = here.level();
        level.setCandidates(candidates);
        // takeWhile pulls lazily, so a cutoff reached anywhere below stops this frame at its next
        // candidate and every frame above it in turn: the whole run unwinds without an exception.
        return IntStream.range(0, candidates.size()).boxed()
                .takeWhile(i -> !run.aborted())
                .map(i -> {
                    level.setEntered(i + 1);
                    return assignment.withValue(variable, candidates.get(i));
                })
                .filter(next -> {
                    if (limits.checkStop(cancellation, next.getStatistics().getNodesExplored(), deadline)
                            != SolverLimits.StopReason.NONE) {
                        if (cancellation.isCancelled()) {
                            statistics.getRootSearchSpace().ifPresent(
                                    root -> statistics.updateRemainingSearchSpace(progress.remainingOf(root)));
                        }
                        progress.complete(childWeight);
                        return false;
                    }
                    if (!next.isConsistentAmong(cspWithNogoods.getConstraintsTouching(variable))) {
                        next.getStatistics().incrementBacktracks();
                        selector.onValueRejected(variable);
                        listener.onBacktrack(variable, next);
                        progress.complete(childWeight);
                        run.fail(level);
                        lpGate.failed();
                        return false;
                    }
                    return true;
                })
                .map(next -> {
                    Stream<Step<Assignment>> child;
                    try {
                        Optional<ConstraintSatisfactionProblem> propagated =
                                inferOrExplain(nogoodStore.apply(csp), variable, next, boundVariables, selector);
                        if (propagated.isEmpty()) {
                            run.fail(level);
                            lpGate.failed();
                        } else {
                            phaseMemory.recordIfDeepest(next);
                        }
                        child = propagated
                                .map(inferred -> search(inferred, next, incumbent, deadline, childWeight, progress,
                                        selector, lpGate, hasContinuous, appliedBound, run, certificate, here))
                                .orElseGet(Stream::empty);
                    } catch (SolverCancelledException e) {
                        child = Stream.empty();
                    }
                    // DepthFirst closes a level once it is exhausted, so this fires exactly when this
                    // child's subtree is done.
                    return DepthFirst.descend(child.onClose(() -> progress.complete(childWeight)));
                });
    }

    /**
     * Calls {@link #inference}'s {@link Inference#applyWithReason} unconditionally, mirroring
     * {@link DomWdegLubySearch#inferOrExplain}: whatever {@link Inference} is configured is
     * polymorphically responsible for both propagating and, on failure, explaining itself in one
     * pass. A {@code null} {@link ConsistencyResult#reason()} means the configured {@link
     * Inference} doesn't want a nogood recorded for this failure (see
     * {@link Inference#withoutReasonTracking}) -- this method has no fallback of its own for that
     * case, since choosing whether/how to explain is entirely {@link #inference}'s job.
     * <p>
     * {@code boundVariables} is declared to the {@link Inference} as already changed, which is what
     * gets a newly applied objective cut visited: the fixpoint's queues are seeded from changed
     * variables at both levels, so a constraint that was not in the problem a moment ago is in no
     * diff the inference can take for itself, however it got there. Empty at every node that merely
     * inherited the cut, since a constraint reading only its own variables derives nothing when none
     * of them has moved -- see {@link #search}.
     */
    private Optional<ConstraintSatisfactionProblem> inferOrExplain(ConstraintSatisfactionProblem cspWithNogoods,
                                                                     Variable<?> variable,
                                                                     Assignment next,
                                                                     Set<Variable<?>> boundVariables,
                                                                     AdaptiveVariableSelector selector) {
        ConsistencyResult inferred = inference.applyWithReason(cspWithNogoods, variable, next, boundVariables);
        if (inferred.isInfeasible()) {
            selector.onConflict(new Conflict(variable, next, inferred.culprit()));
            selector.onValueRejected(variable);
            if (inferred.reason() != null) {
                nogoodStore.record(inferred.reason());
                next.getStatistics().incrementNogoodsLearned();
                listener.onNogoodLearned(inferred.reason());
            }
            next.getStatistics().incrementBacktracks();
            listener.onBacktrack(variable, next);
            return Optional.empty();
        }
        return Optional.of(inferred.problem());
    }
}
