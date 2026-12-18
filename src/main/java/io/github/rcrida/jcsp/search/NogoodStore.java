package io.github.rcrida.jcsp.search;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.assignments.LightweightSets;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.control.SolverLimits;
import io.github.rcrida.jcsp.solver.Inference;
import io.github.rcrida.jcsp.solver.optimization.BranchAndBoundSolver;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.Value;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Accumulates learned nogoods during backtracking search, as actual {@link NogoodConstraint}s
 * rather than a separate variable-value map matched against the search's explicit assignment.
 * <p>
 * A nogood is a specific combination of variable values known to lead to failure. Modelling it as
 * a constraint lets it join the same propagation fixpoint as every other constraint: it reasons
 * from domain state directly, so a variable forced to its forbidden value by some <em>other</em>
 * constraint's propagation — never explicitly assigned by search — is still caught, which a plain
 * assignment-map comparison could never see.
 * <p>
 * Backed by a {@link Set} (matching {@link ConstraintSatisfactionProblem}'s own constraint
 * storage) rather than a list: {@link NogoodConstraint} has value-based equality on its forbidden
 * map, so re-deriving the same nogood twice (e.g. independently in two branches before either
 * benefits from the other's recorded nogood) collapses into one entry instead of growing
 * unboundedly, keeping {@link #size()} a meaningful distinct-nogood count.
 * <p>
 * Follows the same mutable-runtime-state-inside-@Value pattern as {@link SolverLimits}: the store
 * is immutable as a configuration object but accumulates nogoods during search. The internal set is
 * excluded from {@code equals}/{@code hashCode}/{@code toString}. A single {@link NogoodStore}
 * instance is shared across Luby restarts so learned nogoods survive and benefit every subsequent
 * restart.
 * <p>
 * <b>No graph rebuild, and no redundant merge either.</b> {@link #apply} augments a CSP with the
 * recorded nogoods via {@link ConstraintSatisfactionProblem#withNogoods}, which layers nogoods on
 * top of the CSP's existing constraint graph without ever touching it — a {@link NogoodConstraint}
 * never contributes to neighbours, binary decomposition, or cycle/connectivity analysis, so there
 * is nothing to recompute there regardless of how often {@code apply} is called. The flat union of
 * structural constraints and nogoods that backs {@link ConstraintSatisfactionProblem#getConstraints()}
 * used to be rebuilt from scratch on every {@code withNogoods} call regardless of whether anything
 * had actually changed since the last one — confirmed via {@code NogoodPropagationBenchmark} to be
 * the dominant per-node cost in long searches, since it scales with total nogood count (up to
 * {@code 20 * variableCount}) and ran unconditionally. {@link #snapshot} plus {@link
 * ConstraintSatisfactionProblem}'s own merge cache (keyed on that same stable reference) together
 * mean the whole pipeline collapses to a couple of reference checks between nogood-learning events.
 * <p>
 * <b>Forgetting policy.</b> The set is deduplicated and capped at {@link #maxNogoods}: once
 * {@link #record} pushes the size over the cap, the largest-arity nogoods are evicted first,
 * the oldest first among equal arity. Arity is used as a proxy for reusability rather than a fixed "too
 * big" cutoff, because there is no size threshold that's meaningful across problems of different
 * scale — a nogood's largest source, {@link Inference#applyWithReason}'s
 * full-assignment fallback, is bounded by search depth, not a constant. Evicting is always safe:
 * nogoods are derived facts, never a source of truth, so forgetting one at worst costs re-deriving
 * the same failure later — never correctness. {@link #forProblem} scales the cap itself to the
 * problem's size for the same reason, rather than using one constant for every CSP.
 */
@Value
public class NogoodStore {

    private static final int MIN_MAX_NOGOODS = 50;
    private static final int VARIABLES_PER_NOGOOD_BUDGET = 20;

    int maxNogoods;

    /**
     * Each recorded nogood's place in recording order, which breaks {@link #evictIfOverCap}'s ties: a
     * hashed set's iteration order would otherwise decide which equal-arity nogoods survive.
     */
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @Getter(AccessLevel.NONE)
    Map<NogoodConstraint, Long> recordedAt = new ConcurrentHashMap<>();

    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @Getter(AccessLevel.NONE)
    AtomicLong recordings = new AtomicLong();

    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @Getter(AccessLevel.NONE)
    Set<NogoodConstraint> nogoods = recordedAt.keySet();

    /**
     * A {@code Variable -> nogoods referencing it} index, maintained incrementally: {@link #record}
     * adds the new nogood to each of its own variables' entries (O(arity)); {@link #evictIfOverCap}
     * removes an evicted nogood from each of its variables' entries the same way. Never rebuilt in
     * bulk from {@link #nogoods}, unlike the derived-and-cached index attempted (and reverted) in
     * {@code NogoodFixpointConsistency}'s own history: that attempt rebuilt its whole index from
     * scratch every time the nogood set changed, and paid that O(nogoods.size()) rebuild on
     * essentially every node of a search that's actively learning -- outweighing the O(changed
     * .size()) lookup it was meant to buy. Threaded through to {@link ConstraintSatisfactionProblem}
     * via {@link #apply}/{@link ConstraintSatisfactionProblem#withNogoods(Set, Map)} as a live
     * reference (not copied), safe because every production call site re-fetches {@link #apply}
     * immediately before use and each {@link NogoodStore} instance is single-owner (see {@link
     * io.github.rcrida.jcsp.solver.IndependentSubproblemSolver}'s own Javadoc for why an independent
     * subproblem always gets its own fresh store rather than sharing one).
     */
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @Getter(AccessLevel.NONE)
    Map<Variable<?>, Set<NogoodConstraint>> byVariable = new ConcurrentHashMap<>();

    /**
     * Caches the last {@link Set#copyOf} snapshot of {@link #nogoods}, invalidated (set to {@code
     * null}) only inside {@link #record} and {@link #evictIfOverCap} when the set actually
     * mutates -- not on every {@link #apply} call. Between nogood-learning events (the common case
     * across most of a search tree), {@code apply} reuses this same immutable reference instead of
     * re-copying an unboundedly-growing set on every node; {@link ConstraintSatisfactionProblem}'s
     * own merge cache then keys off this same stable reference to skip its rebuild too.
     */
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    @Getter(AccessLevel.NONE)
    AtomicReference<Set<NogoodConstraint>> snapshot = new AtomicReference<>();

    public NogoodStore() {
        this(MIN_MAX_NOGOODS);
    }

    public NogoodStore(int maxNogoods) {
        if (maxNogoods <= 0) throw new IllegalArgumentException("maxNogoods must be positive, got: " + maxNogoods);
        this.maxNogoods = maxNogoods;
    }

    /**
     * Scales the eviction cap to problem size rather than using one constant for every CSP:
     * currently a budget of {@link #VARIABLES_PER_NOGOOD_BUDGET} nogoods per variable, floored at
     * {@link #MIN_MAX_NOGOODS} so small problems still have comfortable headroom. Takes the whole
     * {@code csp} (not just a variable count) so the formula can draw on other attributes —
     * constraint count, arity distribution, etc. — without changing this method's signature again.
     */
    public static NogoodStore forProblem(ConstraintSatisfactionProblem csp) {
        int variableCount = csp.getVariableDomains().size();
        return new NogoodStore(Math.max(MIN_MAX_NOGOODS, VARIABLES_PER_NOGOOD_BUDGET * variableCount));
    }

    /**
     * Records a nogood constraint, deduplicated via {@link Set#add} (see the class javadoc for
     * why a {@link Set} rather than a {@link java.util.List}). Callers typically get {@code nogood} from
     * {@link Inference#applyWithReason}'s {@link io.github.rcrida.jcsp.consistency.ConsistencyResult}
     * — there is no "empty nogood" case to guard against here, since a {@link NogoodConstraint} is
     * non-empty by construction (see e.g. {@link io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint#of}).
     */
    public void record(NogoodConstraint nogood) {
        if (add(nogood)) {
            evictIfOverCap();
        }
    }

    /**
     * Records every one of {@code batch} as {@link #record} would, but evicts once at the end rather
     * than after each. Eviction always drops the worst nogood under one fixed order, so the survivors
     * are the same either way -- the {@link #maxNogoods} best of all recorded -- while a batch far past
     * the cap costs one sort instead of one per nogood.
     */
    public void recordAll(Collection<? extends NogoodConstraint> batch) {
        boolean added = false;
        for (NogoodConstraint nogood : batch) {
            added |= add(nogood);
        }
        if (added) {
            evictIfOverCap();
        }
    }

    /** Adds {@code nogood} and indexes it by variable; {@code false} if it was already recorded. */
    private boolean add(NogoodConstraint nogood) {
        if (recordedAt.putIfAbsent(nogood, recordings.getAndIncrement()) != null) {
            return false;
        }
        for (Variable<?> v : nogood.getVariables()) {
            byVariable.computeIfAbsent(v, k -> ConcurrentHashMap.newKeySet()).add(nogood);
        }
        snapshot.set(null);
        return true;
    }

    /**
     * Evicts the largest-arity nogoods first once {@link #maxNogoods} is exceeded, the oldest first
     * among equal arity (see the class javadoc for why arity rather than a fixed size threshold).
     * Sorts {@link #recordedAt}'s entries, which carry each nogood's recording order with it, so no
     * comparison hashes a nogood.
     */
    private void evictIfOverCap() {
        int excess = nogoods.size() - maxNogoods;
        if (excess <= 0) return;
        List<NogoodConstraint> toEvict = recordedAt.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<NogoodConstraint, Long> e) -> e.getKey().getVariables().size())
                        .reversed()
                        .thenComparingLong(Map.Entry::getValue))
                .limit(excess)
                .map(Map.Entry::getKey)
                .toList();
        for (NogoodConstraint n : toEvict) {
            nogoods.remove(n);
            // byVariable.get(v) is never null here: every variable of a nogood still in `nogoods`
            // was populated into byVariable by record() when that nogood was added, and entries are
            // only ever removed from a value set, never the key itself.
            for (Variable<?> v : n.getVariables()) {
                byVariable.get(v).remove(n);
            }
        }
        snapshot.set(null);
    }

    /**
     * Returns {@code csp} augmented with every nogood constraint recorded so far, via
     * {@link ConstraintSatisfactionProblem#withNogoods}, or {@code csp} unchanged if none have been
     * recorded yet. {@code withNogoods} never rebuilds {@code csp}'s constraint graph — nogoods are
     * layered on top of it. Reuses the cached {@link #snapshot} instead of re-snapshotting {@link
     * #nogoods} again when nothing has been recorded/evicted since the last call (see {@link
     * #snapshot}'s javadoc) — the common case across most of a search tree, where many nodes are
     * visited between nogood-learning events. In a search that's actively learning, though, a miss
     * here happens on essentially every node (one nogood learned per failing node is typical), so the
     * snapshot itself needs to be cheap to build even on a miss: {@link LightweightSets#snapshot}
     * copies {@link #nogoods}' element references into a plain array rather than {@link
     * Set#copyOf}'s hash-table construction, since {@link #nogoods} (a real {@link Set}) is already
     * known duplicate-free and re-verifying that via every element's {@code hashCode}/{@code equals}
     * on every miss was found, via JFR profiling of a hard XCSP3 BinPacking instance, to dominate
     * search wall-clock time.
     */
    public ConstraintSatisfactionProblem apply(ConstraintSatisfactionProblem csp) {
        if (nogoods.isEmpty()) return csp;
        Set<NogoodConstraint> current = snapshot.get();
        if (current == null) {
            current = LightweightSets.snapshot(nogoods);
            snapshot.set(current);
        }
        return csp.withNogoods(current, byVariable);
    }

    /**
     * Forgets every nogood recorded so far, for an owner starting a fresh search that the recorded
     * ones are not valid facts about.
     * <p>
     * A nogood is ordinarily unconditional -- a combination of values that violates the problem's own
     * constraints, true for as long as the problem is. A search that prunes by a bound of its own
     * breaks that: {@link BranchAndBoundSolver} derives its reasons from
     * domains its incumbent has narrowed, so "this prefix fails" means "fails while costing less than
     * the incumbent". That holds for the rest of one search, where the incumbent only tightens, and
     * not at all for the next one, which starts unbounded -- there, an inherited nogood can refuse the
     * prefix of the very optimum it was recorded above.
     */
    public void clear() {
        nogoods.clear();
        byVariable.clear();
        snapshot.set(null);
    }

    /**
     * Forgets exactly {@code forgotten}, leaving every other recorded nogood in place -- for an
     * owner that recorded some nogoods for its own reasons and has stopped wanting them, without
     * discarding the ones another mechanism learned. A nogood not in the store is ignored, since
     * {@link #evictIfOverCap} may already have removed it.
     */
    public void remove(Collection<? extends NogoodConstraint> forgotten) {
        for (NogoodConstraint nogood : forgotten) {
            if (!nogoods.remove(nogood)) continue;
            for (Variable<?> v : nogood.getVariables()) {
                byVariable.get(v).remove(nogood);
            }
        }
        snapshot.set(null);
    }

    public int size() {
        return nogoods.size();
    }
}
