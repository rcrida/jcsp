package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import io.github.rcrida.jcsp.consistency.node.NodeConsistency;
import io.github.rcrida.jcsp.constraints.unary.UnaryConstraint;
import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.domains.PropagatorState;
import io.github.rcrida.jcsp.domains.PropagatorStates;
import io.github.rcrida.jcsp.constraints.IncrementalPropagatable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.RangeNogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import io.github.rcrida.jcsp.variables.Variable;
import io.github.rcrida.jcsp.variables.IncidenceIndex;
import io.github.rcrida.jcsp.variables.VariableMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A {@link ConstraintConsistency} that runs all {@link Propagatable} constraints of a given
 * type to fixpoint: filters, propagates, and repeats until no further domain reductions occur,
 * returning {@link Optional#empty()} as soon as any propagator signals infeasibility.
 *
 * <p>Use the {@link #of} factory to create instances. Adding a new propagator to the solver
 * chains ({@link FixpointPropagation#PROPAGATORS}, {@code
 * LocalSolver.Factory.PREPROCESSORS})
 * requires only a single {@code FixpointConsistency.of(MyConstraint.class)} entry.
 *
 * <p>Assumes {@link NodeConsistency} has been applied to the problem first, as every solver chain
 * does: a {@link UnaryConstraint} it {@linkplain NodeConsistency#entailsUnaryConstraintsOver
 * entailed} can never prune again, so it is left out. A caller that skips {@link NodeConsistency}
 * loses only that pruning, since search still checks every constraint on its assigned variables.
 */
@Slf4j
@Value
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public class FixpointConsistency<C extends Constraint & Propagatable> implements ConstraintConsistency {
    @NonNull Class<C> constraintType;

    /**
     * {@code indicesByVariable} indexes into {@code filtered} by position rather than holding
     * {@link Propagatable} references, so a {@link Run} tracks its queued constraints in an array
     * keyed on those positions.
     * <p>
     * {@code wakeMasks}, per {@link Variable#getIndex()}, holds each position's {@linkplain
     * Propagatable#wakeEvents wake events} for that variable, in {@code indicesByVariable}'s order;
     * {@code null} if every one is {@link DomainEvent#ANY}. {@code levels} and {@code idempotent}
     * hold each position's {@linkplain Propagatable#propagationCost level}, from the problem's
     * domains when the cache was built, and whether it {@linkplain Propagatable#isIdempotent is
     * idempotent}.
     */
    private record FilterCache<C>(Set<Constraint> source, List<C> filtered, IncidenceIndex indicesByVariable,
                                  PropagatorStates.@Nullable Key<PropagatorState> stateKey,
                                  boolean @Nullable [] keepsState, int @Nullable [][] wakeMasks,
                                  PropagationCost[] levels, boolean[] idempotent) {}

    public static <C extends Constraint & Propagatable> FixpointConsistency<C> of(Class<C> constraintType) {
        return new FixpointConsistency<>(constraintType);
    }

    @Override
    public String toString() {
        return "FixpointConsistency(" + constraintType.getSimpleName() + ")";
    }

    /**
     * Filters {@code csp.getConstraints()} to this instance's {@link #constraintType}, reusing the
     * last computed result when the incoming constraint {@link Set} is the exact same reference as
     * last time (a cheap identity check — always correct on a miss, since it just falls back to a
     * fresh filter). The filter itself reads {@link ConstraintsByClass}, shared by every type, so a
     * problem's constraints are scanned once per constraint set rather than once per type. Note {@code csp.getConstraints()}, unlike {@code getAllBinaryConstraints()},
     * changes reference whenever a nogood is learned, not just when the structural constraint set
     * changes. Learned nogoods never change any filtered result here (they are a {@link
     * NogoodConstraint} subtype, handled separately by {@link NogoodFixpointConsistency}, and no
     * {@link FixpointConsistency} in the solver chains targets one), but a caller that rebuilds the
     * constraint set mid-solve does: branch-and-bound replaces its objective cut — an ordinary
     * {@link io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint} — on every improving
     * solution
     * (<a href="../../../../../../../docs/adr/0050-the-objective-cut-is-an-ordinary-constraint.md">ADR-0050</a>),
     * so for that entry the filtered contents genuinely do change mid-solve. The reference-equality
     * check below is what makes this correct in both cases rather than reliant on either observation.
     * <p>
     * This instance's cache holder is keyed per {@link ConstraintSatisfactionProblem} structure (via
     * {@link ConstraintSatisfactionProblem#computeAuxiliaryCacheIfAbsent}, on {@link
     * #constraintType}), not on this instance itself: a single cache slot shared across every {@link
     * ConstraintSatisfactionProblem} solved by the same shared {@code PROPAGATORS}-list instance
     * would let two different problems solved concurrently (e.g. independent subproblems) keep
     * evicting each other's entry.
     * <p>
     * Also builds {@link FilterCache#indicesByVariable}, a {@code Variable -> constraint positions}
     * index a {@link Run} uses to skip constraint objects none of whose variables
     * changed since they were last checked -- built unconditionally, not lazily/optionally the way
     * {@link NogoodFixpointConsistency}'s own {@code NogoodStore#byVariable} index is.
     * <p>
     * That is still worth it, but not because {@code source} is immutable for a solve: it is not. Each
     * nogood learned and each objective-cut replacement produces a fresh {@code source} reference, and
     * every entry consulted after one of those re-filters and rebuilds its index. What keeps the
     * tradeoff one-sided is the <em>rate</em>. Those events are bounded by learned nogoods and
     * improving solutions, never by nodes, and the problem reuses the same {@code source} reference at
     * every node in between -- so the index really is built once per distinct {@code source} and reused
     * across all the nodes that share it, exactly like {@link FilterCache#filtered} itself. The two
     * reverted eager-nogood-index attempts {@link NogoodFixpointConsistency} documents were rebuilds on
     * an unboundedly growing set at essentially every node of a learning search, which is the cost this
     * is not.
     */
    private FilterCache<C> filterCache(ConstraintSatisfactionProblem csp) {
        AtomicReference<FilterCache<C>> holder = csp.computeAuxiliaryCacheIfAbsent(constraintType, ignored -> new AtomicReference<>());
        Set<Constraint> source = csp.getConstraints();
        FilterCache<C> cached = holder.get();
        if (cached != null && cached.source() == source) {
            return cached;
        }
        List<C> filtered = ConstraintsByClass.of(csp).instancesOf(constraintType);
        if (UnaryConstraint.class.isAssignableFrom(constraintType)) {
            Map<Variable<?>, Domain<?>> declared = csp.getDeclaredDomains();
            filtered = filtered.stream()
                    .filter(c -> !NodeConsistency.entailsUnaryConstraintsOver(declared.get(((UnaryConstraint<?>) c).getVariable())))
                    .toList();
        }
        IncidenceIndex indicesByVariable = IncidenceIndex.of(
                filtered.stream().map(Constraint::getVariables).toList());
        // Positions are this list's, so a new list is filed under a new key; none if no constraint keeps a state.
        boolean[] keepsState = keepsState(filtered);
        PropagatorStates.Key<PropagatorState> stateKey = keepsState == null ? null
                : new PropagatorStates.Key<>(csp.propagatorStatesOwner(), constraintType, filtered.size());
        FilterCache<C> fresh = new FilterCache<>(source, filtered, indicesByVariable, stateKey, keepsState,
                wakeMasks(filtered, indicesByVariable),
                filtered.stream().map(c -> c.propagationCost(csp.getVariableDomains())).toArray(PropagationCost[]::new),
                idempotent(filtered));
        holder.set(fresh);
        return fresh;
    }

    /**
     * Per variable index, the wake events of each position {@code index} lists for that variable;
     * {@code null} if every one is {@link DomainEvent#ANY}, so that a type that declares none
     * pays nothing for them.
     */
    private static int @Nullable [][] wakeMasks(List<? extends Propagatable> filtered, IncidenceIndex index) {
        int[][] masks = null;
        for (Variable<?> variable : index.variables()) {
            int[] positions = index.positionsOf(variable);
            int[] events = new int[positions.length];
            boolean narrower = false;
            for (int i = 0; i < positions.length; i++) {
                events[i] = filtered.get(positions[i]).wakeEvents(variable);
                narrower |= events[i] != DomainEvent.ANY;
            }
            if (!narrower) continue;
            if (masks == null) masks = new int[lastIndex(index) + 1][];
            masks[variable.getIndex()] = events;
        }
        return masks;
    }

    private static int lastIndex(IncidenceIndex index) {
        int last = -1;
        for (Variable<?> variable : index.variables()) last = Math.max(last, variable.getIndex());
        return last;
    }

    /**
     * Per position, whether {@code filtered}'s constraint {@linkplain IncrementalPropagatable#keepsState
     * keeps a state}; {@code null} if none does.
     */
    private static boolean @Nullable [] keepsState(List<?> filtered) {
        boolean[] keeps = new boolean[filtered.size()];
        boolean any = false;
        for (int i = 0; i < keeps.length; i++) {
            any |= keeps[i] = filtered.get(i) instanceof IncrementalPropagatable<?> incremental && incremental.keepsState();
        }
        return any ? keeps : null;
    }

    private List<C> filteredConstraints(ConstraintSatisfactionProblem csp) {
        return filterCache(csp).filtered();
    }

    /**
     * The variables of this type's own constraints, straight off {@link
     * FilterCache#indicesByVariable} -- the same index a {@link Run} already uses, so this
     * costs nothing beyond what {@link #apply} would compute anyway. Exact and stable for a given
     * constraint graph, since a constraint type's instances are fixed at CSP-build time.
     */
    @Override
    public Set<Variable<?>> variablesCovered(ConstraintSatisfactionProblem csp) {
        return filterCache(csp).indicesByVariable().variables();
    }

    /**
     * Whether {@code csp} contains at least one {@link #constraintType} instance -- i.e. whether
     * this propagator could possibly do anything for it. Reuses {@link #filteredConstraints}'s own
     * per-{@link ConstraintSatisfactionProblem} cache, so a caller deciding whether to include this
     * propagator at all (see {@link FixpointPropagation.Factory}) pays
     * no extra cost beyond what {@link #apply}/{@link #applyWithReason} would compute anyway.
     *
     * <p>Also asks {@link ConstraintSatisfactionProblem#mayHoldBinaryConstraintOf} whether
     * {@link ConstraintSatisfactionProblem#getAllBinaryConstraints()} holds one, not just
     * {@link #filteredConstraints}'s {@code csp.getConstraints()} source, because a sub-CSP built by
     * {@code ConstraintSatisfactionProblem#withVariableSubset} (cutset/tree decomposition) can
     * materialize a straddling {@code BinaryDecomposable}'s decomposition -- e.g. an
     * {@code OrderedConstraint}'s pairwise {@code BinaryComparatorConstraint}s, or a {@code
     * PartitionConstraint}'s pairwise {@code DisjointConstraint}s -- as real structural constraints,
     * even though the original constraint they came from is dropped once it straddles the cut. A
     * filter computed once from the whole-solve top-level CSP (see {@link
     * FixpointPropagation.Factory#forProblem}) would otherwise never
     * see those concrete types if the top-level CSP has no matching constraint of its own, silently
     * losing propagation on exactly the sub-problems decomposition was meant to make tractable. Safe
     * to check unconditionally for every {@link #constraintType}: {@link
     * ConstraintSatisfactionProblem#getAllBinaryConstraints()} only ever contains {@code
     * BinaryConstraint} instances, so this second check is a no-op for every non-binary {@link
     * #constraintType} (e.g. {@code AllDiffConstraint}, {@code SumBoundConstraint}).
     */
    public boolean appliesTo(ConstraintSatisfactionProblem csp) {
        return !filteredConstraints(csp).isEmpty()
                || csp.mayHoldBinaryConstraintOf(constraintType);
    }

    @Override
    public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem csp) {
        return apply(csp, null);
    }

    /**
     * Visits only the constraints {@code changedSinceLastRun} wakes before running to fixpoint --
     * unlike the default {@link ConstraintConsistency#apply(ConstraintSatisfactionProblem, Set)}
     * inherited by most other {@link ConstraintConsistency} implementors (which silently ignores
     * {@code changedSinceLastRun} and delegates to {@link #apply(ConstraintSatisfactionProblem)}),
     * this is a genuine override: skipping constraint objects none of whose variables changed since
     * they were last checked is pure waste elimination, not an approximation, so this never loses
     * propagation strength relative to the unfiltered scan.
     */
    @Override
    public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem csp,
                                                          @Nullable Set<Variable<?>> changedSinceLastRun) {
        Map<Variable<?>, Domain<?>> updates = new VariableMap<>();
        DomainOverlay view = DomainOverlay.of(csp.getVariableDomains(), updates);
        return narrow(csp, view, updates, changedSinceLastRun)
                .map(changed -> csp.withDomains(updates, view.collectedStates()));
    }

    /**
     * Runs this type's constraints to their own fixpoint against {@code view}, writing each
     * narrowing into {@code updates} as it goes so the next constraint sees it: a {@link Run} of
     * this type alone, drained cheapest level first.
     */
    @Override
    public Optional<Set<Variable<?>>> narrow(ConstraintSatisfactionProblem csp,
                                             Map<Variable<?>, Domain<?>> view,
                                             Map<Variable<?>, Domain<?>> updates,
                                             @Nullable Set<Variable<?>> changedSinceLastRun) {
        PropagationQueue queue = new PropagationQueue();
        Run run = begin(csp, view, changedSinceLastRun, queue, 0);
        Set<Variable<?>> changed = new HashSet<>();
        if (drain(run, queue, view, updates, changed) >= 0) {
            log.debug("{}: infeasible detected", constraintType.getSimpleName());
            return Optional.empty();
        }
        return Optional.of(Collections.unmodifiableSet(changed));
    }

    /**
     * Steps {@code run} until {@code queue} is empty, writing each narrowing into {@code updates},
     * adding its variables to {@code changed} and waking {@code run} with them; then {@linkplain
     * Run#finish finishes} it. The position of the constraint that failed, or {@code -1}.
     */
    private static int drain(Run run, PropagationQueue queue, Map<Variable<?>, Domain<?>> view,
                             Map<Variable<?>, Domain<?>> updates, Set<Variable<?>> changed) {
        boolean tracks = view instanceof DomainOverlay overlay && overlay.tracksEvents();
        for (long entry = queue.pop(); entry >= 0; entry = queue.pop()) {
            int position = PropagationQueue.position(entry);
            var result = run.step(position);
            if (result.isEmpty()) return position;
            for (var narrowing : result.get().entrySet()) {
                Variable<?> variable = narrowing.getKey();
                int events = tracks ? DomainEvent.between(view.get(variable), narrowing.getValue()) : DomainEvent.ANY;
                updates.put(variable, narrowing.getValue());
                changed.add(variable);
                run.wake(variable, events);
            }
            run.stepped();
        }
        run.finish();
        return -1;
    }

    /**
     * {@code constraint}'s propagation from its state in {@code run}: a copy of the one in
     * {@code inherited} on first use, else one read from {@code view}, brought up to date with
     * {@code pending}.
     */
    @SuppressWarnings("unchecked")   // the key exists only for an IncrementalPropagatable type
    private static Optional<Map<Variable<?>, Domain<?>>> propagateFromState(
            Propagatable constraint, PropagatorStates.Key<PropagatorState> key, int index,
            PropagatorStates run, @Nullable PropagatorStates inherited, List<Variable<?>> pending,
            Map<Variable<?>, Domain<?>> view) {
        PropagatorState state = updatedState(constraint, key, index, run, inherited, pending, view);
        return ((IncrementalPropagatable<PropagatorState>) constraint).propagateFrom(view, state);
    }

    /**
     * {@code constraint}'s state in {@code run}, begun as {@link #propagateFromState} describes and
     * brought up to date with {@code pending}.
     */
    @SuppressWarnings("unchecked")   // the key exists only for an IncrementalPropagatable type
    private static PropagatorState updatedState(
            Propagatable constraint, PropagatorStates.Key<PropagatorState> key, int index,
            PropagatorStates run, @Nullable PropagatorStates inherited, List<Variable<?>> pending,
            Map<Variable<?>, Domain<?>> view) {
        var incremental = (IncrementalPropagatable<PropagatorState>) constraint;
        PropagatorState state = run.get(key, index);
        if (state == null) {
            PropagatorState carried = inherited == null ? null : inherited.get(key, index);
            state = carried == null ? incremental.initialState(view) : carried.copy();
            run.put(key, index, state);
        }
        for (Variable<?> variable : pending) incremental.update(state, variable, view);
        return state;
    }

    /**
     * Thin wrapper over {@link #applyWithReason}, kept for direct callers/tests and for {@link
     * ConstraintConsistency}'s own default {@code applyWithReason} fallback (used by implementors
     * that don't override it): the nogood that explains a domain wipeout, as {@link #reasonFor}
     * derives it, or {@link Optional#empty()} if this constraint type caused no conflict (the
     * conflict is in a different {@link FixpointConsistency}).
     */
    @Override
    public Optional<NogoodConstraint> explainConflict(ConstraintSatisfactionProblem csp) {
        ConsistencyResult result = applyWithReason(csp, null);
        return result.isInfeasible() ? Optional.ofNullable(result.reason()) : Optional.empty();
    }

    /**
     * {@link #apply}, and on a domain wipeout the reason {@link #reasonFor} gives for the constraint
     * that caused it: identical cost to {@link #apply} on the feasible path, since the reason is
     * only derived for the constraint that failed.
     */
    @Override
    public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem csp,
                                             @Nullable Set<Variable<?>> changedSinceLastRun) {
        Map<Variable<?>, Domain<?>> updates = new VariableMap<>();
        DomainOverlay view = DomainOverlay.of(csp.getVariableDomains(), updates);
        PropagationQueue queue = new PropagationQueue();
        Run run = begin(csp, view, changedSinceLastRun, queue, 0);
        int failed = drain(run, queue, view, updates, new HashSet<>());
        return failed >= 0 ? ConsistencyResult.infeasible(run.explain(failed))
                : ConsistencyResult.feasible(csp.withDomains(updates, view.collectedStates()));
    }

    /**
     * The nogood explaining why {@code constraint} fails on {@code domains}, tried in order: (1) its
     * own {@link Propagatable#explainInfeasible} -- tightest when it applies, and free to be a ground
     * or a range nogood depending on what the propagator itself can prove (e.g. {@link
     * io.github.rcrida.jcsp.constraints.nary.AllDiffConstraint} tries ground on its Hall-violating
     * subset, then range over that same subset); (2) {@link RangeNogoodConstraint#fromCurrentBounds}
     * over its <em>entire</em> variable set -- the generic fallback, sound whenever (1) is empty, since
     * {@link Propagatable#propagate} already reported infeasibility given exactly these domains.
     * {@code null} if neither gives one.
     */
    private static @Nullable NogoodConstraint reasonFor(Constraint constraint, Map<Variable<?>, Domain<?>> domains) {
        NogoodConstraint reason = ((Propagatable) constraint).explainInfeasible(domains).orElse(null);
        return reason != null ? reason
                : RangeNogoodConstraint.fromCurrentBounds(constraint.getVariables(), domains).orElse(null);
    }

    /**
     * This type's constraints within one fixpoint: the run holds their per-fixpoint state (wake
     * masks, incremental states, pending changes) and pushes each constraint it queues onto a
     * {@link PropagationQueue}, which decides when it propagates. See ADR-0091.
     */
    public interface Run {
        /**
         * Propagates the queued constraint at {@code position}: its narrowing, or empty if it failed.
         * The caller applies the narrowing, {@linkplain #wake wakes} every run with it, then calls
         * {@link #stepped}.
         */
        Optional<Map<Variable<?>, Domain<?>>> step(int position);

        /**
         * Queues each constraint over {@code variable} that {@code events} wake, except the one the
         * last {@link #step} propagated when it {@linkplain Propagatable#isIdempotent is idempotent}.
         */
        void wake(Variable<?> variable, int events);

        /** The last {@link #step}'s narrowing has been applied and woken. */
        void stepped();

        /** Brings every kept state up to date with the changes its constraint was never woken for. */
        void finish();

        /**
         * Why the constraint at {@code position} failed its last {@link #step}, on the domains it
         * failed on: a nogood, or {@code null} if none can be given.
         */
        @Nullable NogoodConstraint explain(int position);

        /** The constraint queued at {@code position}. */
        Constraint constraintAt(int position);
    }

    /**
     * Begins this type's {@link Run} over {@code view}, which lays the run's updates over {@code
     * csp}'s domains, queueing onto {@code queue} as run {@code run}: the constraints {@code
     * changedSinceLastRun} wakes, or all of them when it is {@code null}, each at its {@linkplain
     * Propagatable#propagationCost level}.
     * <p>
     * An {@link IncrementalPropagatable} type propagates from states kept in {@code view}'s
     * {@link DomainOverlay#runStates}, when {@code view} lays its updates over {@code csp}'s own
     * domains. A constraint's state starts from the one {@code csp}'s domains carry, or is read from
     * {@code view} if they carry none, and is brought up to date with each of its variables named in
     * {@code changedSinceLastRun} or woken since its last step. That names every change: the
     * caller's set covers everything before the run, and every narrowing during it is woken. Without
     * {@code changedSinceLastRun} nothing can be trusted, so every state is read afresh from
     * {@code view}.
     */
    public Run begin(ConstraintSatisfactionProblem csp, Map<Variable<?>, Domain<?>> view,
                     @Nullable Set<Variable<?>> changedSinceLastRun, PropagationQueue queue, int run) {
        return new ScheduledRun(csp, view, changedSinceLastRun, queue, run);
    }

    /** Per position of {@code filtered}, whether its constraint {@linkplain Propagatable#isIdempotent is idempotent}. */
    private static boolean[] idempotent(List<? extends Propagatable> filtered) {
        boolean[] idempotent = new boolean[filtered.size()];
        for (int i = 0; i < idempotent.length; i++) idempotent[i] = filtered.get(i).isIdempotent();
        return idempotent;
    }

    private final class ScheduledRun implements Run {
        private final FilterCache<C> cache;
        private final PropagatorStates.@Nullable Key<PropagatorState> key;
        private final @Nullable PropagatorStates states;
        private final @Nullable PropagatorStates inherited;
        private final @Nullable DomainOverlay tracking;
        private final Map<Variable<?>, Domain<?>> view;
        private final PropagationQueue queue;
        private final int run;
        private final boolean[] queued;
        /**
         * Per position, the variables that changed in its scope since it last stepped, whether or not
         * they woke it; {@code null} when no state is kept.
         */
        private final List<Variable<?>> @Nullable [] pending;
        /**
         * The positions whose {@link #pending} list was begun by a wake that may have skipped them: the
         * only ones a list can be left in once the run is over, so {@link #finish} visits only those.
         */
        private final List<Integer> skippable = new ArrayList<>();
        /** The position the last {@link #step} propagated, until {@link #stepped}; else {@code -1}. */
        private int stepping = -1;

        @SuppressWarnings("unchecked")
        ScheduledRun(ConstraintSatisfactionProblem csp, Map<Variable<?>, Domain<?>> view,
                     @Nullable Set<Variable<?>> changed, PropagationQueue queue, int run) {
            this.cache = filterCache(csp);
            this.key = cache.stateKey();
            PropagatorStates states = null;
            PropagatorStates inherited = null;
            boolean overCsp = view instanceof DomainOverlay overlay && overlay.isOver(csp.getVariableDomains());
            if (key != null && overCsp) {
                states = ((DomainOverlay) view).runStates(key.owner());
                if (changed == null) {
                    states.clear(key);
                } else {
                    inherited = csp.getPropagatorStates();
                }
            }
            this.states = states;
            this.inherited = inherited;
            this.tracking = cache.wakeMasks() != null && overCsp && ((DomainOverlay) view).tracksEvents()
                    ? (DomainOverlay) view : null;
            this.view = view;
            this.queue = queue;
            this.run = run;
            int count = cache.filtered().size();
            this.queued = new boolean[count];
            this.pending = states != null ? new List[count] : null;
            if (changed == null) {
                for (int i = 0; i < count; i++) enqueue(i);
            } else {
                for (Variable<?> variable : changed) {
                    wake(variable, tracking == null ? DomainEvent.ANY : tracking.eventsSinceBase(variable));
                }
            }
        }

        @Override
        public Optional<Map<Variable<?>, Domain<?>>> step(int index) {
            stepping = index;
            queued[index] = false;
            C constraint = cache.filtered().get(index);
            return states == null || !cache.keepsState()[index] ? constraint.propagate(view)
                    : propagateFromState(constraint, key, index, states, inherited, takePending(index), view);
        }

        @Override
        public void wake(Variable<?> variable, int events) {
            int[] positions = cache.indicesByVariable().positionsOf(variable);
            if (positions.length == 0) return;
            // Events narrower than ANY are told apart only where the run tracks them, which it does only with masks.
            int[] masks = tracking == null || events == DomainEvent.ANY ? null : cache.wakeMasks()[variable.getIndex()];
            for (int k = 0; k < positions.length; k++) {
                int index = positions[k];
                if (pending != null && cache.keepsState()[index]) {
                    if (pending[index] == null) {
                        pending[index] = new ArrayList<>(4);
                        if (masks != null || cache.idempotent()[index]) skippable.add(index);
                    }
                    pending[index].add(variable);
                }
                if (masks != null && (masks[k] & events) == 0) continue;
                if (index == stepping && cache.idempotent()[index]) continue;
                if (!queued[index]) enqueue(index);
            }
        }

        @Override
        public void stepped() {
            stepping = -1;
        }

        @Override
        public void finish() {
            if (states == null) return;
            for (int index : skippable) {
                List<Variable<?>> taken = takePending(index);
                if (!taken.isEmpty()) {
                    updatedState(cache.filtered().get(index), key, index, states, inherited, taken, view);
                }
            }
        }

        @Override
        public @Nullable NogoodConstraint explain(int position) {
            return reasonFor(cache.filtered().get(position), view);
        }

        @Override
        public Constraint constraintAt(int position) {
            return cache.filtered().get(position);
        }

        private void enqueue(int index) {
            queued[index] = true;
            queue.push(cache.levels()[index], run, index);
        }

        private List<Variable<?>> takePending(int index) {
            List<Variable<?>> taken = pending[index];
            pending[index] = null;
            return taken == null ? List.of() : taken;
        }
    }
}
