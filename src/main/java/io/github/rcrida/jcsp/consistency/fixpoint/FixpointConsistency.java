package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import io.github.rcrida.jcsp.consistency.node.NodeConsistency;
import io.github.rcrida.jcsp.constraints.unary.UnaryConstraint;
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
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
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
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class FixpointConsistency<C extends Constraint & Propagatable> implements ConstraintConsistency {
    @NonNull Class<C> constraintType;
    /** The least {@linkplain Propagatable#costClass cost class} this instance propagates. */
    int costClassFrom;
    /** The greatest cost class this instance propagates. */
    int costClassTo;
    /**
     * What this instance's filter cache and propagator states are filed under:
     * {@link #constraintType} for the whole type, else its {@link CostClassRange}, so that the
     * entries one type is split into keep their own.
     */
    @EqualsAndHashCode.Exclude Object cacheKey;

    /** The constraints of one type in one range of cost classes: a key that differs per range. */
    private record CostClassRange(Class<?> constraintType, int from, int to) {}

    private FixpointConsistency(Class<C> constraintType) {
        this(constraintType, Integer.MIN_VALUE, Integer.MAX_VALUE, constraintType);
    }

    private FixpointConsistency(Class<C> constraintType, int costClassFrom, int costClassTo) {
        this(constraintType, costClassFrom, costClassTo,
                new CostClassRange(constraintType, costClassFrom, costClassTo));
    }

    /**
     * {@code indicesByVariable} indexes into {@code filtered} by position rather than holding
     * {@link Propagatable} references, so {@link ConstraintQueue} can track membership in a {@link
     * BitSet} keyed on those positions -- see its own Javadoc for why that replaced an
     * {@link java.util.IdentityHashMap}-backed {@link Set}.
     * <p>
     * {@code wakeMasks}, per {@link Variable#getIndex()}, holds each position's {@linkplain
     * Propagatable#wakeEvents wake events} for that variable, in {@code indicesByVariable}'s order;
     * {@code null} if every one is {@link DomainEvent#ANY}.
     */
    private record FilterCache<C>(Set<Constraint> source, List<C> filtered, IncidenceIndex indicesByVariable,
                                  PropagatorStates.@Nullable Key<PropagatorState> stateKey,
                                  boolean @Nullable [] keepsState, int @Nullable [][] wakeMasks) {}

    public static <C extends Constraint & Propagatable> FixpointConsistency<C> of(Class<C> constraintType) {
        return new FixpointConsistency<>(constraintType);
    }

    @Override
    public String toString() {
        return "FixpointConsistency(" + constraintType.getSimpleName()
                + (cacheKey == constraintType ? "" : ", cost classes "
                        + (costClassFrom == Integer.MIN_VALUE ? "" : costClassFrom) + ".."
                        + (costClassTo == Integer.MAX_VALUE ? "" : costClassTo)) + ")";
    }

    /**
     * This instance as one entry per {@linkplain Propagatable#costClass cost class} its constraints in
     * {@code csp} fall in, cheapest first; itself alone when they fall in one. The entries' ranges
     * cover every class this instance does, so a constraint whose class none of {@code csp}'s has --
     * one a sub-problem materializes, say -- still has exactly one entry.
     */
    public List<FixpointConsistency<C>> byCostClass(ConstraintSatisfactionProblem csp) {
        int[] classes = filteredConstraints(csp).stream().mapToInt(Propagatable::costClass).distinct().sorted().toArray();
        if (classes.length <= 1) return List.of(this);
        List<FixpointConsistency<C>> entries = new ArrayList<>(classes.length);
        for (int i = 0; i < classes.length; i++) {
            int from = i == 0 ? costClassFrom : classes[i];
            int to = i == classes.length - 1 ? costClassTo : classes[i + 1] - 1;
            entries.add(new FixpointConsistency<>(constraintType, from, to));
        }
        return entries;
    }

    /**
     * The cost class this instance runs at for {@code csp}: the least of its constraints', or
     * {@code 0} when it has none.
     */
    public int costClass(ConstraintSatisfactionProblem csp) {
        return filteredConstraints(csp).stream().mapToInt(Propagatable::costClass).min().orElse(0);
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
     * index used by {@link ConstraintQueue} to skip constraint objects none of whose variables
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
        AtomicReference<FilterCache<C>> holder = csp.computeAuxiliaryCacheIfAbsent(cacheKey, ignored -> new AtomicReference<>());
        Set<Constraint> source = csp.getConstraints();
        FilterCache<C> cached = holder.get();
        if (cached != null && cached.source() == source) {
            return cached;
        }
        List<C> filtered = ConstraintsByClass.of(csp).instancesOf(constraintType);
        if (cacheKey != constraintType) {
            filtered = filtered.stream()
                    .filter(c -> c.costClass() >= costClassFrom && c.costClass() <= costClassTo)
                    .toList();
        }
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
                : new PropagatorStates.Key<>(csp.propagatorStatesOwner(), cacheKey, filtered.size());
        FilterCache<C> fresh = new FilterCache<>(source, filtered, indicesByVariable, stateKey, keepsState,
                wakeMasks(filtered, indicesByVariable));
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
     * Whether {@code csp} contains at least one {@link #constraintType} instance -- i.e. whether
     * this propagator could possibly do anything for it. Reuses {@link #filteredConstraints}'s own
     * per-{@link ConstraintSatisfactionProblem} cache, so a caller deciding whether to include this
     * propagator at all (see {@link FixpointPropagation.Factory}) pays
     * no extra cost beyond what {@link #apply}/{@link #applyWithReason} would compute anyway.
     *
     * <p>Also checks {@link ConstraintSatisfactionProblem#getAllBinaryConstraints()}, not just
     * {@link #filteredConstraints}'s {@code csp.getConstraints()} source, because a sub-CSP built by
     * {@code ConstraintSatisfactionProblem#withVariableSubset} (cutset/tree decomposition) can
     * materialize a straddling {@code BinaryDecomposable}'s decomposition -- e.g. an
     * {@code IncreasingConstraint}'s pairwise {@code BinaryComparatorConstraint}s, or a {@code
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
    /**
     * The variables of this type's own constraints, straight off {@link
     * FilterCache#indicesByVariable} -- the same index {@link ConstraintQueue} already uses, so this
     * costs nothing beyond what {@link #apply} would compute anyway. Exact and stable for a given
     * constraint graph, since a constraint type's instances are fixed at CSP-build time.
     */
    @Override
    public Set<Variable<?>> variablesCovered(ConstraintSatisfactionProblem csp) {
        return filterCache(csp).indicesByVariable().variables();
    }

    public boolean appliesTo(ConstraintSatisfactionProblem csp) {
        return !filteredConstraints(csp).isEmpty()
                || csp.mayHoldBinaryConstraintOf(constraintType);
    }

    @Override
    public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem csp) {
        return apply(csp, null);
    }

    /**
     * Visits only the constraints {@link ConstraintQueue} seeds from {@code changedSinceLastRun}
     * before running to fixpoint -- unlike the default {@link
     * ConstraintConsistency#apply(ConstraintSatisfactionProblem, Set)} inherited by most
     * other {@link ConstraintConsistency} implementors (which silently ignores {@code
     * changedSinceLastRun} and delegates to {@link #apply(ConstraintSatisfactionProblem)}), this is
     * a genuine override: skipping constraint objects none of whose variables changed since they
     * were last checked is pure waste elimination (see {@link ConstraintQueue}'s own Javadoc), not
     * an approximation, so this never loses propagation strength relative to the unfiltered scan.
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
     * narrowing into {@code updates} as it goes so the next constraint sees it.
     * <p>
     * An {@link IncrementalPropagatable} type propagates from states kept in {@code view}'s
     * {@link DomainOverlay#runStates}, when {@code view} lays its updates over {@code csp}'s own
     * domains. A constraint's state starts from the one {@code csp}'s domains carry, or is read from
     * {@code view} if they carry none, and is brought up to date with each of its variables named in
     * {@code changedSinceLastRun} or narrowed by this run since its last call. That names every
     * change: the caller's set covers everything other passes did since this one last ran, and a
     * constraint left alone by earlier passes of this run had no variable changed before them. Without
     * {@code changedSinceLastRun} nothing can be trusted, so every state is read afresh from
     * {@code view}.
     */
    @Override
    public Optional<Set<Variable<?>>> narrow(ConstraintSatisfactionProblem csp,
                                             Map<Variable<?>, Domain<?>> view,
                                             Map<Variable<?>, Domain<?>> updates,
                                             @Nullable Set<Variable<?>> changedSinceLastRun) {
        var name = constraintType.getSimpleName();
        FilterCache<C> cache = filterCache(csp);
        PropagatorStates.Key<PropagatorState> key = cache.stateKey();
        PropagatorStates run = null;
        PropagatorStates inherited = null;
        if (key != null && view instanceof DomainOverlay overlay && overlay.isOver(csp.getVariableDomains())) {
            run = overlay.runStates(key.owner());
            if (changedSinceLastRun == null) {
                run.clear(key);
            } else {
                inherited = csp.getPropagatorStates();
            }
        }
        DomainOverlay tracking = cache.wakeMasks() != null && view instanceof DomainOverlay overlay
                && overlay.isOver(csp.getVariableDomains()) && overlay.tracksEvents() ? overlay : null;
        ConstraintQueue<C> queue = new ConstraintQueue<>(cache, changedSinceLastRun, run != null, tracking);
        Set<Variable<?>> changed = new HashSet<>();
        for (int index = queue.pollIndex(); index >= 0; index = queue.pollIndex()) {
            C constraint = cache.filtered().get(index);
            var result = run == null || !cache.keepsState()[index] ? constraint.propagate(view)
                    : propagateFromState(constraint, key, index, run, inherited, queue.takePending(index), view);
            if (result.isEmpty()) {
                log.debug("{}: infeasible detected", name);
                return Optional.empty();
            }
            var narrowed = result.get();
            if (narrowed.isEmpty()) continue;
            if (tracking == null) {
                updates.putAll(narrowed);
                changed.addAll(narrowed.keySet());
                queue.wake(narrowed.keySet());
            } else {
                for (var entry : narrowed.entrySet()) {
                    Variable<?> variable = entry.getKey();
                    int events = DomainEvent.between(view.get(variable), entry.getValue());
                    updates.put(variable, entry.getValue());
                    changed.add(variable);
                    queue.wake(variable, events);
                }
            }
        }
        // A constraint whose wake-ups were all skipped has changes it was never told of: its state goes
        // on to the next run, so it must hear of them now (ADR-0091, invariant 1).
        if (run != null) {
            for (int index : queue.skippable()) {
                List<Variable<?>> pending = queue.takePending(index);
                if (!pending.isEmpty()) {
                    updatedState(cache.filtered().get(index), key, index, run, inherited, pending, view);
                }
            }
        }
        log.debug("{}: fixpoint reached", name);
        return Optional.of(Collections.unmodifiableSet(changed));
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
     * that don't override it): returns the nogood that explains a domain wipeout, tried in order —
     * (1) the failing constraint's own {@link Propagatable#explainInfeasible} — tightest when it
     * applies, and free to be a ground or a range nogood depending on what the propagator itself
     * can prove (e.g. {@link io.github.rcrida.jcsp.constraints.nary.AllDiffConstraint} tries ground on its Hall-violating subset, then
     * range over that same subset); (2) {@link RangeNogoodConstraint#fromCurrentBounds} over the
     * failing constraint's <em>entire</em> variable set — the generic fallback for propagators that
     * don't provide anything tighter, sound whenever (1) is empty, since {@link Propagatable#propagate}
     * already reported infeasibility given exactly these current domains — or {@link Optional#empty()}
     * if this constraint type caused no conflict (the conflict is in a different {@link FixpointConsistency}).
     */
    @Override
    public Optional<NogoodConstraint> explainConflict(ConstraintSatisfactionProblem csp) {
        ConsistencyResult result = applyWithReason(csp, null);
        return result.isInfeasible() ? Optional.ofNullable(result.reason()) : Optional.empty();
    }

    /**
     * Single-pass combination of {@link #apply} and {@link #explainConflict}: calls each
     * constraint's {@link Propagatable#propagate(Map, Set)} exactly once — identical cost to
     * {@link #apply} on the feasible path, since nothing extra is allocated or computed there —
     * and only on the constraint that actually causes a domain wipeout does it call {@link
     * Propagatable#explainInfeasible} to derive a reason, tried in the same two tiers {@link
     * #explainConflict} used to: (1) the constraint's own explanation, (2) {@link
     * RangeNogoodConstraint#fromCurrentBounds} over its whole variable set as a generic fallback.
     * {@code changedSinceLastRun} does double duty here: {@link ConstraintQueue} uses it to decide
     * which constraint <em>objects</em> to re-invoke at all (the win that matters when {@link
     * #constraintType} has many instances, e.g. thousands of small XCSP3 {@code <group>}-templated
     * table constraints), and each constraint still separately receives it via {@link
     * Propagatable#propagate(Map, Set)} so it can also skip <em>internal</em> sub-computations whose
     * inputs provably didn't change (of no help when a type typically has only one instance, e.g.
     * {@code DiffnConstraint} -- found via JFR profiling a hard XCSP3 packing instance to matter for
     * exactly that constraint, whose own cost is dominated by pairwise checks across all its
     * rectangles, not by how many constraint objects exist).
     */
    @Override
    public ConsistencyResult applyWithReason(ConstraintSatisfactionProblem csp,
                                             @Nullable Set<Variable<?>> changedSinceLastRun) {
        ConstraintQueue<C> queue = new ConstraintQueue<>(filterCache(csp), changedSinceLastRun, false);
        if (queue.isEmpty()) return ConsistencyResult.feasible(csp);
        DomainAccumulator domains = new DomainAccumulator(csp.getVariableDomains());
        for (C constraint = queue.poll(); constraint != null; constraint = queue.poll()) {
            Optional<Map<Variable<?>, Domain<?>>> result = constraint.propagate(domains.view(), changedSinceLastRun);
            if (result.isEmpty()) {
                NogoodConstraint reason = constraint.explainInfeasible(domains.view()).orElse(null);
                if (reason == null) {
                    reason = RangeNogoodConstraint.fromCurrentBounds(constraint.getVariables(), domains.view()).orElse(null);
                }
                return ConsistencyResult.infeasible(reason);
            }
            var updates = result.get();
            if (!updates.isEmpty()) {
                domains.record(updates);
                queue.wake(updates.keySet());
            }
        }
        return ConsistencyResult.feasible(domains.finish(csp));
    }

    /**
     * Per-constraint worklist driving {@link #apply}/{@link #applyWithReason} to fixpoint.
     * <p>
     * Replaces the nested {@code while (changed) for (constraint : constraints)} loop both methods
     * used until 2026-09-19, which re-propagated <em>every</em> relevant constraint on each pass
     * until a whole pass changed nothing. Here a constraint is re-propagated only when one of its own
     * variables has actually been narrowed since it last ran -- the same dirty-tracking argument
     * this class applies when seeding, extended to iterations within the call. On {@code
     * driverlogw-09.xml.lzma} -- 17,447 constraints of this type over 650 variables, so roughly 27
     * constraints share each variable -- the old shape rescanned hundreds of constraints per pass to
     * find the handful that could still prune.
     * <p>
     * Converging internally is also what lets {@link FixpointPropagation}'s
     * own propagator worklist skip re-waking this pass for changes it made itself (see {@link
     * ConstraintConsistency#convergesInternally}): when this returns, no constraint of this type can
     * prune further against the domains it produced.
     */
    private static final class ConstraintQueue<C> {
        private final FilterCache<C> cache;
        /**
         * Ring buffer of {@link FilterCache#filtered} positions. Capacity is exactly the filtered
         * constraint count, which is sufficient because {@link #queued} admits each position at most
         * once at a time, so the buffer can never hold more entries than it has slots -- no growth
         * path, and no bounds reasoning beyond that invariant.
         * <p>
         * Sizing it to the seed instead, with doubling growth, was built and measured: the thought
         * was that a type with many instances is exactly where one narrowed variable wakes a handful
         * of them, so {@code GraphColoring-3-fullins-4}'s 3,524 disequalities zero 14KB per {@code
         * apply} call to use a few slots. It made no measurable difference there and was slightly
         * worse on {@code GolombRuler-09-a4} and {@code driverlogw-09}, so the simpler shape stands.
         */
        private final int[] queue;
        private final BitSet queued;
        /**
         * Per position, the variables that changed in its scope since it was last polled, whether or not
         * they woke it; {@code null} when not tracked.
         */
        private final List<Variable<?>> @Nullable [] pending;
        /**
         * The positions whose {@link #pending} list was begun by a wake that may have skipped them: the
         * only ones a list can be left in once the queue drains, so the flush visits only those.
         */
        private final List<Integer> skippable = new ArrayList<>();
        private int head;
        private int tail;
        private int size;

        /**
         * Seeds the queue with the constraints to visit: every one of them when {@code changed} is
         * {@code null} (unknown -- the safe, always-correct fallback for a fixpoint call's first
         * round, mirroring {@link NogoodFixpointConsistency#relevant}'s identical semantics), and
         * otherwise just those referencing a variable in {@code changed}. The latter folds what used
         * to be a separate {@code relevant()} pass into the seeding: it built a deduped {@link List}
         * only for the constructor to immediately copy it into the queue and again into the queued
         * set, three traversals and two allocations per {@code apply} call where this does one.
         */
        @SuppressWarnings("unchecked")
        ConstraintQueue(FilterCache<C> cache, @Nullable Set<Variable<?>> changed, boolean trackPending) {
            this(cache, changed, trackPending, null);
        }

        /**
         * As {@link #ConstraintQueue(FilterCache, Set, boolean)}, waking each constraint only for the
         * events {@code tracking} gives each variable in {@code changed}, when it isn't {@code null}.
         */
        @SuppressWarnings("unchecked")
        ConstraintQueue(FilterCache<C> cache, @Nullable Set<Variable<?>> changed, boolean trackPending,
                        @Nullable DomainOverlay tracking) {
            this.cache = cache;
            int count = cache.filtered().size();
            this.queue = new int[count];
            this.queued = new BitSet(count);
            this.pending = trackPending ? new List[count] : null;
            if (changed == null) {
                for (int i = 0; i < count; i++) queue[i] = i;
                queued.set(0, count);
                size = count;
            } else {
                for (Variable<?> variable : changed) {
                    wake(variable, tracking == null ? DomainEvent.ANY : tracking.eventsSinceBase(variable));
                }
            }
        }

        boolean isEmpty() {
            return size == 0;
        }

        @Nullable C poll() {
            int index = pollIndex();
            return index < 0 ? null : cache.filtered().get(index);
        }

        /** The next queued position, or -1 when none is. */
        int pollIndex() {
            if (size == 0) return -1;
            int index = queue[head];
            if (++head == queue.length) head = 0;
            size--;
            queued.clear(index);
            return index;
        }

        /** The variables that woke {@code index} since this was last asked, possibly repeated. */
        List<Variable<?>> takePending(int index) {
            List<Variable<?>> taken = pending[index];
            pending[index] = null;
            return taken == null ? List.of() : taken;
        }

        void wake(Set<Variable<?>> narrowed) {
            for (Variable<?> variable : narrowed) wake(variable, DomainEvent.ANY);
        }

        /**
         * Queues each constraint over {@code variable} whose {@linkplain Propagatable#wakeEvents wake
         * events} include one of {@code events}, and records the variable as pending for every one
         * that keeps a state, queued or not.
         */
        void wake(Variable<?> variable, int events) {
            int[] positions = cache.indicesByVariable().positionsOf(variable);
            if (positions.length == 0) return;
            // Events narrower than ANY come only from a run that tracks them, which it does only with masks.
            int[] masks = events == DomainEvent.ANY ? null : cache.wakeMasks()[variable.getIndex()];
            for (int k = 0; k < positions.length; k++) {
                int index = positions[k];
                if (pending != null && cache.keepsState()[index]) {
                    if (pending[index] == null) {
                        pending[index] = new ArrayList<>(4);
                        if (masks != null) skippable.add(index);
                    }
                    pending[index].add(variable);
                }
                if (masks != null && (masks[k] & events) == 0) continue;
                if (!queued.get(index)) {
                    queued.set(index);
                    queue[tail] = index;
                    if (++tail == queue.length) tail = 0;
                    size++;
                }
            }
        }

        /** The positions {@link #skippable} lists, possibly repeated. */
        List<Integer> skippable() {
            return skippable;
        }
    }

    /** This pass runs its own constraints to fixpoint before returning -- see {@link ConstraintQueue}. */
    @Override
    public boolean convergesInternally() {
        return true;
    }
}
