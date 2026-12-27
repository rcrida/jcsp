package io.github.rcrida.jcsp.solver.propagation;

import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.solver.Inference;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.solver.SolverCancelledException;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.consistency.ConsistencyResult;
import io.github.rcrida.jcsp.consistency.Culprit;
import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency;
import io.github.rcrida.jcsp.consistency.fixpoint.PropagationQueue;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.consistency.fixpoint.NogoodFixpointConsistency;
import io.github.rcrida.jcsp.consistency.arc.AC3;
import io.github.rcrida.jcsp.search.listener.PropagationListener;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.nary.AbsoluteDifferenceVariableConstraint;
import io.github.rcrida.jcsp.constraints.binary.PowerVariableConstraint;
import io.github.rcrida.jcsp.constraints.binary.SquareVariableConstraint;
import io.github.rcrida.jcsp.constraints.unary.SquareConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.binary.DivisionConstraint;
import io.github.rcrida.jcsp.constraints.binary.SubsetConstraint;
import io.github.rcrida.jcsp.constraints.binary.DisjointConstraint;
import io.github.rcrida.jcsp.constraints.binary.IntersectionCardinalityConstraint;
import io.github.rcrida.jcsp.constraints.nary.AllDiffConstraint;
import io.github.rcrida.jcsp.constraints.nary.AllEqualConstraint;
import io.github.rcrida.jcsp.constraints.nary.AmongConstraint;
import io.github.rcrida.jcsp.constraints.nary.AmongVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.AtLeastNConstraint;
import io.github.rcrida.jcsp.constraints.nary.AtMostNConstraint;
import io.github.rcrida.jcsp.constraints.nary.AtMostOneConstraint;
import io.github.rcrida.jcsp.constraints.nary.BinPackingConstraint;
import io.github.rcrida.jcsp.constraints.nary.CountConstraint;
import io.github.rcrida.jcsp.constraints.nary.CountVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.CircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.SubCircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.CumulativeConstraint;
import io.github.rcrida.jcsp.constraints.nary.CumulativeVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.DecreasingConstraint;
import io.github.rcrida.jcsp.constraints.nary.OrderedConstraint;
import io.github.rcrida.jcsp.constraints.nary.DiffnConstraint;
import io.github.rcrida.jcsp.constraints.nary.DiffnVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.DisjunctiveConstraint;
import io.github.rcrida.jcsp.constraints.nary.DistinctVectorsConstraint;
import io.github.rcrida.jcsp.constraints.nary.GlobalCardinalityConstraint;
import io.github.rcrida.jcsp.constraints.nary.GlobalCardinalityVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.AndConstraint;
import io.github.rcrida.jcsp.constraints.nary.NotAndConstraint;
import io.github.rcrida.jcsp.constraints.nary.ImplicationConstraint;
import io.github.rcrida.jcsp.constraints.nary.IncreasingConstraint;
import io.github.rcrida.jcsp.constraints.nary.InverseConstraint;
import io.github.rcrida.jcsp.constraints.nary.LexChainConstraint;
import io.github.rcrida.jcsp.constraints.nary.LexConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBooleanBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBooleanVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.MaxConstraint;
import io.github.rcrida.jcsp.constraints.nary.MaxVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.MinConstraint;
import io.github.rcrida.jcsp.constraints.nary.MinVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryElementConstraint;
import io.github.rcrida.jcsp.constraints.nary.NotAllEqualConstraint;
import io.github.rcrida.jcsp.constraints.nary.NValueConstraint;
import io.github.rcrida.jcsp.constraints.nary.ParitySystemConstraint;
import io.github.rcrida.jcsp.constraints.nary.PartitionConstraint;
import io.github.rcrida.jcsp.constraints.nary.PigeonholeConstraint;
import io.github.rcrida.jcsp.constraints.nary.ProductConstraint;
import io.github.rcrida.jcsp.constraints.nary.ProductVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryConflictTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryStarredTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.RegularConstraint;
import io.github.rcrida.jcsp.constraints.nary.ReifiedConstraint;
import io.github.rcrida.jcsp.constraints.nary.RelationLogicConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueConjunctionConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueDisjunctionConstraint;
import io.github.rcrida.jcsp.constraints.unary.SetMembershipConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryInSetConstraint;
import io.github.rcrida.jcsp.domains.BoundedDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.SetBoundedDomain;
import io.github.rcrida.jcsp.variables.Variable;
import io.github.rcrida.jcsp.variables.IncidenceIndex;
import io.github.rcrida.jcsp.variables.VariableMap;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs a list of propagators -- AC3, AllDiff GAC, SumBoundConstraint bounds propagation,
 * LinearBoundConstraint bounds propagation, CountConstraint value propagation, InverseConstraint
 * arc consistency, AmongConstraint value-set propagation, and so on -- in a combined fixpoint loop.
 *
 * <p>The propagators are not independent: AllDiff GAC can expose naked pairs that AC3 then
 * propagates to neighbouring constraints; sum, linear, count, inverse, and among propagation
 * tightens domains that AC3 and AllDiff GAC can then exploit further. Running each once misses
 * this feedback. This propagates until no constraint or propagator can prune further, or exits
 * immediately with {@link Optional#empty()} as soon as one detects infeasibility. It schedules
 * single constraints, cheapest {@link PropagationCost} level first, and wakes each only for a change
 * it can prune after (ADR-0091).
 *
 * <p>An instance carries a fixed {@link #propagators} list, since which propagators can possibly
 * do anything depends on which constraint types a given {@link ConstraintSatisfactionProblem}
 * actually has -- {@link Factory#forProblem} computes that filtered list once per solve, called
 * from {@link Solver.Factory}. {@link #FULL} is the always-everything instance, backed by the
 * complete {@link #PROPAGATORS} catalog, used as the unfiltered fallback for direct/manual use and
 * by {@link Solver.Factory#FULL_PROPAGATION_INFERENCE}.
 *
 * <p>To add a new propagator for a {@link Propagatable} constraint
 * type, append {@code FixpointConsistency.of(MyConstraint.class)} to {@link #PROPAGATORS}: it is
 * automatically picked up both by {@link #FULL} and by {@link Factory#forProblem}'s filtering, with
 * no second place to update.
 *
 * <p>Not a free-standing static utility, despite being called from three structurally different
 * places -- {@link PropagationFixpointSolver}'s own one-time preprocessing pass (before search
 * starts), the per-solve {@link Inference} built in {@link
 * Solver.Factory} (applied at every search node), and {@link SetBranchingSolver}'s branch
 * re-propagation for set-domain variables (a different class entirely) -- because each of those
 * three needs the same solve's filtered {@link #propagators} list, not the full catalog; each holds
 * (or is handed) a {@link FixpointPropagation} instance to call.
 *
 * <p>Both {@link #applyFixpoint}/{@link #applyFixpointWithReason} check a caller-supplied {@link
 * Cancellation} token after every step, since this loop is the hot path invoked at every search
 * node, every {@link SetBranchingSolver} branch step, and once for whole-CSP preprocessing. See each
 * method's own Javadoc for the exact caller obligation this creates.
 */
@Slf4j
@Value
@Builder
public class FixpointPropagation {

    /**
     * Defaults to {@link #PROPAGATORS} (the full catalog) rather than an empty list, so an
     * accidental {@code FixpointPropagation.builder().build()} with no explicit {@code propagators}
     * still runs every propagator instead of silently becoming a total no-op that looks like
     * successful propagation. {@link #FULL} and {@link Factory#forProblem} both always set this
     * explicitly, so the default only matters for a caller that builds one directly without either.
     */
    @Builder.Default @NonNull List<ConstraintConsistency> propagators = PROPAGATORS;

    /**
     * Identity token this instance's {@link Coverage} is memoized under, per {@link
     * ConstraintSatisfactionProblem}. A field with a direct initializer and no {@code
     * @Builder.Default} is invisible to the {@code @Builder}-generated builder (Lombok's own
     * convention), which is exactly right: every instance gets its own fresh token. Excluded from
     * {@code equals}/{@code hashCode}/{@code toString} so it can't affect this value class's
     * identity, which is its {@link #propagators} list.
     */
    @EqualsAndHashCode.Exclude @ToString.Exclude @Getter(AccessLevel.NONE)
    Object coverageCacheKey = new Object();

    /**
     * Every propagator, a {@link FixpointConsistency} per constraint type, then AC3 and the nogood
     * pass. A type's place in the list orders only the constraints first queued at one {@link
     * PropagationCost} level.
     */
    public static final List<ConstraintConsistency> PROPAGATORS = List.of(
            // Both chains apply NodeConsistency first, which entails every unary constraint but those over
            // a continuous domain; only those are propagated again here.
            FixpointConsistency.of(UnaryComparatorConstraint.class),
            FixpointConsistency.of(UnaryInSetConstraint.class),
            FixpointConsistency.of(BinaryComparatorConstraint.class),
            FixpointConsistency.of(BinaryOffsetConstraint.class),
            FixpointConsistency.of(BinaryEqualsConstraint.class),
            FixpointConsistency.of(BinaryNotEqualsConstraint.class),
            FixpointConsistency.of(LexConstraint.class),
            FixpointConsistency.of(LexChainConstraint.class),
            FixpointConsistency.of(AbsoluteDifferenceConstraint.class),
            FixpointConsistency.of(AbsoluteDifferenceVariableConstraint.class),
            FixpointConsistency.of(SquareConstraint.class),
            FixpointConsistency.of(SquareVariableConstraint.class),
            FixpointConsistency.of(PowerVariableConstraint.class),
            FixpointConsistency.of(AllDiffConstraint.class),
            FixpointConsistency.of(AllEqualConstraint.class),
            FixpointConsistency.of(DistinctVectorsConstraint.class),
            FixpointConsistency.of(SumBoundConstraint.class),
            FixpointConsistency.of(SumVariableConstraint.class),
            FixpointConsistency.of(LinearBoundConstraint.class),
            FixpointConsistency.of(LinearVariableConstraint.class),
            FixpointConsistency.of(LinearBooleanBoundConstraint.class),
            FixpointConsistency.of(LinearBooleanVariableConstraint.class),
            FixpointConsistency.of(CountConstraint.class),
            FixpointConsistency.of(CountVariableConstraint.class),
            FixpointConsistency.of(InverseConstraint.class),
            FixpointConsistency.of(AmongConstraint.class),
            FixpointConsistency.of(AmongVariableConstraint.class),
            FixpointConsistency.of(AtLeastNConstraint.class),
            FixpointConsistency.of(ValueDisjunctionConstraint.class),
            FixpointConsistency.of(ValueConjunctionConstraint.class),
            FixpointConsistency.of(RelationLogicConstraint.class),
            FixpointConsistency.of(AtMostNConstraint.class),
            FixpointConsistency.of(AtMostOneConstraint.class),
            FixpointConsistency.of(BinPackingConstraint.class),
            FixpointConsistency.of(CumulativeConstraint.class),
            FixpointConsistency.of(CumulativeVariableConstraint.class),
            FixpointConsistency.of(DisjunctiveConstraint.class),
            FixpointConsistency.of(GlobalCardinalityConstraint.class),
            FixpointConsistency.of(GlobalCardinalityVariableConstraint.class),
            FixpointConsistency.of(NValueConstraint.class),
            FixpointConsistency.of(NotAllEqualConstraint.class),
            FixpointConsistency.of(ParitySystemConstraint.class),
            FixpointConsistency.of(PigeonholeConstraint.class),
            FixpointConsistency.of(MaxConstraint.class),
            FixpointConsistency.of(MaxVariableConstraint.class),
            FixpointConsistency.of(MinConstraint.class),
            FixpointConsistency.of(MinVariableConstraint.class),
            FixpointConsistency.of(NaryElementConstraint.class),
            FixpointConsistency.of(NaryTuplesConstraint.class),
            FixpointConsistency.of(NaryStarredTuplesConstraint.class),
            FixpointConsistency.of(NaryConflictTuplesConstraint.class),
            FixpointConsistency.of(ProductConstraint.class),
            FixpointConsistency.of(ProductVariableConstraint.class),
            FixpointConsistency.of(DivisionConstraint.class),
            FixpointConsistency.of(CircuitConstraint.class),
            FixpointConsistency.of(SubCircuitConstraint.class),
            FixpointConsistency.of(DiffnConstraint.class),
            FixpointConsistency.of(DiffnVariableConstraint.class),
            FixpointConsistency.of(RegularConstraint.class),
            FixpointConsistency.of(IncreasingConstraint.class),
            FixpointConsistency.of(DecreasingConstraint.class),
            FixpointConsistency.of(OrderedConstraint.class),
            FixpointConsistency.of(ReifiedConstraint.class),
            FixpointConsistency.of(ImplicationConstraint.class),
            FixpointConsistency.of(AndConstraint.class),
            FixpointConsistency.of(NotAndConstraint.class),
            FixpointConsistency.of(SubsetConstraint.class),
            FixpointConsistency.of(DisjointConstraint.class),
            FixpointConsistency.of(IntersectionCardinalityConstraint.class),
            FixpointConsistency.of(PartitionConstraint.class),
            FixpointConsistency.of(SetMembershipConstraint.class),
            // AC3 and the nogood pass run, in this order, only once no constraint above is queued: AC3's
            // support search costs O(|D_i|*|D_j|) a call, and only a small fraction of backtracks are
            // nogood-caused, so both are cheapest against the domains everything else has pruned. AC3BitRm
            // is a measured alternative not wired in (ADR-0022).
            AC3.INSTANCE,
            NogoodFixpointConsistency.INSTANCE
    );

    /** The always-everything instance, backed by the complete {@link #PROPAGATORS} catalog. */
    public static final FixpointPropagation FULL = FixpointPropagation.builder().propagators(PROPAGATORS).build();

    /**
     * Builds a {@link FixpointPropagation} containing only the {@link #PROPAGATORS} entries that
     * can possibly do anything for a given {@link ConstraintSatisfactionProblem} -- so the fixpoint
     * loop never even calls into a propagator whose constraint type isn't present, rather than
     * relying on that propagator's own internal empty-check to discover it has nothing to do.
     * {@link Solver.Factory} calls {@link #forProblem} once per solve, since which propagators
     * apply is a structural property of the CSP's constraint types that holds for the whole solve
     * (constraints are never added or removed during search, only domains and nogoods).
     */
    public interface Factory {
        Factory INSTANCE = new Factory() {
            @Override
            public FixpointPropagation forProblem(@NonNull ConstraintSatisfactionProblem csp,
                                                   boolean nogoodLearningEnabled) {
                return FixpointPropagation.builder()
                        .propagators(PROPAGATORS.stream()
                                .filter(propagator -> isApplicable(propagator, csp, nogoodLearningEnabled))
                                .toList())
                        .build();
            }
        };

        /**
         * @param nogoodLearningEnabled whether {@link NogoodFixpointConsistency#INSTANCE} should be
         *                              included when {@code csp} itself has no nogoods yet -- a
         *                              config-level decision ({@code
         *                              SolverConfig#learningEnabled()}), not re-derived from
         *                              current emptiness, since nogoods <em>learned</em> during the
         *                              solve accumulate over the course of a solve under this same
         *                              filtered list. This is independent of nogoods already present
         *                              on {@code csp} when this is called (via {@code
         *                              ConstraintSatisfactionProblem.Builder#nogood} or {@code
         *                              #withNogoods}): those are propagated regardless of this flag,
         *                              matching {@code nogoodLearningEnabled}'s documented meaning
         *                              ("disables CDCL", not "ignore nogoods already on the
         *                              problem") -- see {@link FixpointPropagation#isApplicable}.
         */
        FixpointPropagation forProblem(@NonNull ConstraintSatisfactionProblem csp, boolean nogoodLearningEnabled);
    }

    /**
     * {@link NogoodFixpointConsistency#INSTANCE} and {@link AC3#INSTANCE} are singletons checked by
     * identity; every other {@link #PROPAGATORS} entry is a {@link FixpointConsistency}
     * targeting one constraint type. {@code nogoodLearningEnabled} alone would incorrectly drop
     * nogoods a caller pre-seeded on {@code csp} before ever starting a solve with learning
     * disabled, so {@link NogoodFixpointConsistency}'s own applicability additionally checks {@code
     * csp.getNogoods()} directly -- included whenever learning is on <em>or</em> the problem already
     * carries nogoods to propagate. The final branch falls back to {@code true} ("assume
     * applicable") for anything that isn't one of the two singletons or a {@link
     * FixpointConsistency}, rather than casting unconditionally: {@link #PROPAGATORS} is a public
     * list documented as safe to append to, so a future non-{@link FixpointConsistency} entry must
     * fail open (included, harmless if actually irrelevant) instead of throwing. That fallback
     * branch is unreachable through {@link #PROPAGATORS} as it exists today -- every current entry
     * is provably one of the three kinds above -- so it's covered directly (with a fabricated
     * {@link ConstraintConsistency}) rather than chased through an integration scenario; package-private,
     * not {@code private}, so a same-package test can call it directly. Not on {@link Factory}
     * itself since interface members can only be {@code public} or {@code private}, neither of which
     * a same-package test could reach without either widening this to public API or losing direct
     * testability.
     */
    static boolean isApplicable(ConstraintConsistency propagator, ConstraintSatisfactionProblem csp,
                                 boolean nogoodLearningEnabled) {
        if (propagator == NogoodFixpointConsistency.INSTANCE) {
            return nogoodLearningEnabled || !csp.getNogoods().isEmpty();
        }
        if (propagator == AC3.INSTANCE) return csp.hasBinaryConstraints();
        return !(propagator instanceof FixpointConsistency<?> fc) || fc.appliesTo(csp);
    }

    /**
     * Runs {@link #propagators} to a combined fixpoint without snapping bounded domains. Called by
     * the per-solve {@link Inference} {@link
     * io.github.rcrida.jcsp.solver.Solver.Factory#propagationInference} builds to apply {@link
     * #propagators} during backtracking search, not just as a preprocessing pass.
     * <p>
     * Wakes each constraint and propagator only for the variables changed since it last ran, so
     * {@link NogoodFixpointConsistency} can skip re-checking nogoods that reference none of them
     * (see its javadoc). {@code initialSeed} is the variables changed before the call: {@link
     * io.github.rcrida.jcsp.solver.Solver.Factory#propagationInference} passes the diff between the pre- and post-MAC domains (plus any
     * variable of a newly-learned nogood, which must always be checked once) rather than {@code
     * null}, since at a search node this call's input is exactly the parent's already-converged
     * CSP -- nothing else could have changed. {@code null} (a top-level preprocessing call, or any
     * other caller with no such parent to diff against) wakes every constraint. {@code listener} receives {@link SolverListener#onPropagatorProgress}
     * events; every current caller already has a real listener in scope (a field or, at a search
     * node, {@link Assignment#listener()}), so pass
     * {@link SolverListener#NONE} explicitly rather than adding a no-listener overload just to
     * avoid doing so. {@code cancellation} is checked after every step, throwing {@link SolverCancelledException} (built from {@code statistics}) the moment
     * it's detected -- every caller except {@link DomWdegLubySearch#searchOne} must catch this and
     * convert it to their own existing "stopped early" behavior, since only that one call path is
     * meant to surface {@link SolverCancelledException} to an external caller (see
     * {@code SolverConfig.getCancellation()}). Checked once up front too, before the loop, so
     * a cancellation request is still observed even when {@link #propagators} is empty (a filtered
     * instance for a CSP with nothing to propagate) -- otherwise the check inside the
     * loop would never run at all and an already-cancelled caller would silently get a full result.
     */
    public Optional<ConstraintSatisfactionProblem> applyFixpoint(
            @NonNull ConstraintSatisfactionProblem csp, @Nullable Set<Variable<?>> initialSeed,
            @NonNull SolverListener listener, @NonNull Statistics statistics, @NonNull Cancellation cancellation) {
        return applyFixpoint(csp, Map.of(), initialSeed, listener, statistics, cancellation);
    }

    /**
     * As {@link #applyFixpoint(ConstraintSatisfactionProblem, Set, SolverListener, Statistics,
     * Cancellation)}, but starting from {@code csp} with {@code initialUpdates} already applied to
     * its domains, without first building a problem that carries them. A caller that narrows one
     * domain just before propagating -- a search node assigning its variable -- hands that narrowing
     * here, and the result is built once rather than twice. {@code initialSeed} must already name
     * every variable {@code initialUpdates} changed.
     */
    public Optional<ConstraintSatisfactionProblem> applyFixpoint(
            @NonNull ConstraintSatisfactionProblem csp, @NonNull Map<Variable<?>, Domain<?>> initialUpdates,
            @Nullable Set<Variable<?>> initialSeed, @NonNull SolverListener listener,
            @NonNull Statistics statistics, @NonNull Cancellation cancellation) {
        // Without a seed every propagator runs, so the run can track events with nothing declared.
        // With one, nothing says the propagators are at their fixpoint on csp, so it can't.
        return applyFixpoint(csp, initialUpdates, initialSeed, initialSeed == null ? Set.of() : null,
                listener, statistics, cancellation);
    }

    /**
     * As {@link #applyFixpoint(ConstraintSatisfactionProblem, Map, Set, SolverListener, Statistics,
     * Cancellation)}, for a caller that knows every propagator is at its fixpoint on {@code csp}'s
     * domains, except over {@code declared}. The run then wakes a constraint only for a change that
     * raises one of its {@linkplain io.github.rcrida.jcsp.constraints.Propagatable#wakeEvents wake
     * events} (ADR-0091). {@code declared} must name every seed variable whose change a diff of
     * {@code csp}'s domains doesn't show: one the caller narrowed in {@code csp} itself, or one in
     * the scope of a constraint new to {@code csp}. Each wakes everything that watches it.
     */
    public Optional<ConstraintSatisfactionProblem> applyFixpoint(
            @NonNull ConstraintSatisfactionProblem csp, @NonNull Map<Variable<?>, Domain<?>> initialUpdates,
            @Nullable Set<Variable<?>> initialSeed, @Nullable Set<Variable<?>> declared,
            @NonNull SolverListener listener, @NonNull Statistics statistics, @NonNull Cancellation cancellation) {
        return Optional.ofNullable(applyFixpointWithCulprit(csp, initialUpdates, initialSeed, declared,
                listener, statistics, cancellation).problem());
    }

    /**
     * {@link #applyFixpoint(ConstraintSatisfactionProblem, Map, Set, Set, SolverListener, Statistics,
     * Cancellation)}, naming on failure the {@linkplain ConsistencyResult#culprit() culprit} when the
     * failing pass knows it: the constraint that failed, or the binary constraint whose arc revision
     * emptied a domain. Derives no reason, so it costs what that method does.
     */
    public ConsistencyResult applyFixpointWithCulprit(
            @NonNull ConstraintSatisfactionProblem csp, @NonNull Map<Variable<?>, Domain<?>> initialUpdates,
            @Nullable Set<Variable<?>> initialSeed, @Nullable Set<Variable<?>> declared,
            @NonNull SolverListener listener, @NonNull Statistics statistics, @NonNull Cancellation cancellation) {
        log.debug("applyFixpoint");
        checkCancelled(statistics, cancellation);
        return schedule(csp, initialUpdates, initialSeed, declared,
                observed(log.isDebugEnabled(), listener), statistics, cancellation, false);
    }

    /**
     * {@code listener} when anything is watching each propagator's progress -- debug logging, or a
     * listener other than {@link SolverListener#NONE} (reference equality, not {@code instanceof})
     * -- otherwise {@code null}, so that an unwatched fixpoint builds no progress event at all.
     * Package-private so a same-package test can exercise every combination, since the debug level
     * is fixed at first use.
     */
    static @Nullable SolverListener observed(boolean debugEnabled, SolverListener listener) {
        return debugEnabled || listener != SolverListener.NONE ? listener : null;
    }

    /**
     * The fixpoint loop, scheduled per constraint (ADR-0091). Each {@link FixpointConsistency} among
     * {@link #propagators} begins a {@link FixpointConsistency.Run} that queues its woken constraints
     * on one {@link PropagationQueue}; each step propagates the oldest queued constraint of the
     * cheapest {@link PropagationCost} level and wakes, in every run, the constraints its narrowing
     * reaches. The other propagators -- AC3 and the nogood pass -- run, in their order, only once no
     * constraint is queued. Every narrowing is written into one shared update map, read back through
     * a {@link DomainOverlay}, and the problem is built once at the end.
     * <p>
     * {@code listener}, when not {@code null}, hears of each narrowing before the cancellation is
     * checked, so a listener that cancels stops the fixpoint at once. With {@code explain}, a
     * failure carries the reason its constraint or propagator gives, and a failure in the nogood
     * pass is counted by {@link Statistics#incrementNogoodRejections}. Either way a failure names its
     * {@linkplain ConsistencyResult#culprit() culprit} when the failing pass knows it.
     */
    private ConsistencyResult schedule(
            ConstraintSatisfactionProblem csp, Map<Variable<?>, Domain<?>> initialUpdates,
            @Nullable Set<Variable<?>> seed, @Nullable Set<Variable<?>> declared,
            @Nullable SolverListener listener, Statistics statistics, Cancellation cancellation, boolean explain) {
        Map<Variable<?>, Domain<?>> updates = new VariableMap<>(initialUpdates);
        var view = declared == null ? DomainOverlay.of(csp.getVariableDomains(), updates)
                : DomainOverlay.of(csp.getVariableDomains(), updates, declared);
        boolean tracks = view.tracksEvents();
        Coverage coverage = coverageFor(csp);
        int n = propagators.size();
        FixpointConsistency.Run[] runs = new FixpointConsistency.Run[n];
        boolean[] otherQueued = new boolean[n];
        DirtyLog[] otherDirty = new DirtyLog[n];
        PropagationQueue queue = new PropagationQueue();
        for (int i = 0; i < n; i++) {
            if (propagators.get(i) instanceof FixpointConsistency<?> typed) {
                runs[i] = typed.begin(csp, view, seed, queue, i);
            } else {
                otherQueued[i] = true;
                otherDirty[i] = new DirtyLog(seed);
            }
        }
        while (true) {
            long entry = queue.pop();
            if (entry >= 0) {
                int run = PropagationQueue.run(entry);
                int position = PropagationQueue.position(entry);
                var result = runs[run].step(position);
                if (result.isEmpty()) {
                    return ConsistencyResult.infeasible(explain ? runs[run].explain(position) : null,
                            new Culprit(runs[run].constraintAt(position), view));
                }
                var narrowed = result.get();
                for (var narrowing : narrowed.entrySet()) {
                    Variable<?> variable = narrowing.getKey();
                    int events = tracks ? DomainEvent.between(view.get(variable), narrowing.getValue()) : DomainEvent.ANY;
                    updates.put(variable, narrowing.getValue());
                    wake(coverage, runs, otherQueued, otherDirty, variable, events, -1);
                }
                runs[run].stepped();
                if (listener != null && !narrowed.isEmpty()) {
                    notifyProgress(propagators.get(run), narrowed.keySet(), updates, listener);
                }
            } else {
                int i = 0;
                while (i < n && !otherQueued[i]) i++;
                if (i == n) break;
                otherQueued[i] = false;
                var propagator = propagators.get(i);
                var dirty = otherDirty[i].take();
                var narrowing = propagator.narrow(csp, view, updates, dirty, cancellation);
                if (narrowing.isInfeasible()) {
                    return explain ? explainFailure(propagator, csp.withDomains(updates), dirty, statistics)
                            : ConsistencyResult.infeasible(null, narrowing.culprit());
                }
                Set<Variable<?>> changed = narrowing.changed();
                int self = propagator.convergesInternally() ? i : -1;
                for (Variable<?> variable : changed) {
                    wake(coverage, runs, otherQueued, otherDirty, variable, DomainEvent.ANY, self);
                }
                if (listener != null && !changed.isEmpty()) {
                    notifyProgress(propagator, changed, updates, listener);
                }
            }
            checkCancelled(statistics, cancellation);
        }
        for (FixpointConsistency.Run run : runs) {
            if (run != null) run.finish();
        }
        return ConsistencyResult.feasible(csp.withDomains(updates, view.collectedStates()));
    }

    /**
     * The failure of {@code propagator}, a propagator other than a {@link FixpointConsistency}, on
     * {@code current}, with the reason and culprit its own {@link ConstraintConsistency#applyWithReason} gives
     * there; counted when it is the nogood pass. Asked again with the same {@code dirty} set its
     * failing pass was given, so it repeats that pass rather than every arc or nogood, and only on
     * the failing path: its narrowing gives no reason. AC3 leaves {@code current} as it found it
     * on failure, and a nogood the pass found violated stays violated on its partial narrowing.
     */
    private static ConsistencyResult explainFailure(ConstraintConsistency propagator, ConstraintSatisfactionProblem current,
                                                    @Nullable Set<Variable<?>> dirty, Statistics statistics) {
        if (propagator == NogoodFixpointConsistency.INSTANCE) statistics.incrementNogoodRejections();
        ConsistencyResult replayed = propagator.applyWithReason(current, dirty);
        return ConsistencyResult.infeasible(replayed.reason(), replayed.culprit());
    }

    /**
     * Wakes, for a change to {@code variable} raising {@code events}, the constraints it reaches in
     * each of {@code runs} and every other propagator watching it, except the one at {@code self}.
     */
    private static void wake(Coverage coverage, FixpointConsistency.Run[] runs, boolean[] otherQueued,
                             DirtyLog[] otherDirty, Variable<?> variable, int events, int self) {
        for (int i : coverage.byVariable().positionsOf(variable)) {
            if (i == self) continue;
            if (runs[i] != null) {
                runs[i].wake(variable, events);
            } else {
                otherQueued[i] = true;
                otherDirty[i].add(variable);
            }
        }
        // Not filtered by self: a propagator here covers no variables, and one that also converged
        // internally would only be woken to find nothing to do. No propagator today is both.
        for (int i : coverage.alwaysWoken()) {
            otherQueued[i] = true;
            otherDirty[i].add(variable);
        }
    }

    /**
     * The variables changed since a propagator other than a {@link FixpointConsistency} last ran:
     * each kept once, by its index, and made a set only when the propagator runs.
     */
    private static final class DirtyLog {
        private final BitSet seen = new BitSet();
        private final List<Variable<?>> variables = new ArrayList<>();
        /** Every variable, until the propagator first runs: what a {@code null} seed means. */
        private boolean full;

        DirtyLog(@Nullable Set<Variable<?>> seed) {
            full = seed == null;
            if (seed != null) seed.forEach(this::add);
        }

        void add(Variable<?> variable) {
            if (full || seen.get(variable.getIndex())) return;
            seen.set(variable.getIndex());
            variables.add(variable);
        }

        /**
         * The variables logged since the last take, or {@code null} for every one; then empties. The
         * set handed out is a fresh, unmodifiable one, so no propagator can change what another sees.
         */
        @Nullable Set<Variable<?>> take() {
            if (full) {
                full = false;
                return null;
            }
            Set<Variable<?>> taken = Collections.unmodifiableSet(new LinkedHashSet<>(variables));
            variables.clear();
            seen.clear();
            return taken;
        }
    }

    private static void checkCancelled(Statistics statistics, Cancellation cancellation) {
        if (cancellation.isCancelled()) {
            throw new SolverCancelledException(statistics);
        }
    }

    /** The fixpoint's wake index: which propagators each variable's narrowing must re-run. */
    private record Coverage(IncidenceIndex byVariable, int[] alwaysWoken) {
    }

    /**
     * Builds {@link Coverage} once per constraint graph, memoized via {@link
     * ConstraintSatisfactionProblem#computeAuxiliaryCacheIfAbsent} against {@link #coverageCacheKey}
     * -- an identity token rather than {@code this}, since {@link FixpointPropagation} is a {@link
     * Value} whose {@code equals} would compare the whole propagator list on every lookup. Safe to
     * memoize because every {@link ConstraintConsistency#variablesCovered} that returns a set at all
     * promises it is stable for a given graph; the ones that are not (nogoods) return {@code null}
     * and land in {@link Coverage#alwaysWoken}.
     */
    private Coverage coverageFor(ConstraintSatisfactionProblem csp) {
        // The holder is what goes through computeAuxiliaryCacheIfAbsent, not the Coverage itself:
        // building one calls ConstraintConsistency#variablesCovered, and FixpointConsistency answers
        // that from its own entry in this same cache -- a nested computeIfAbsent on one
        // ConcurrentHashMap, which throws "Recursive update". Same holder pattern, same reason, as
        // FixpointConsistency#filterCache.
        AtomicReference<Coverage> holder =
                csp.computeAuxiliaryCacheIfAbsent(coverageCacheKey, ignored -> new AtomicReference<>());
        Coverage cached = holder.get();
        if (cached != null) return cached;
        Coverage fresh = buildCoverage(csp);
        holder.set(fresh);
        return fresh;
    }

    private Coverage buildCoverage(ConstraintSatisfactionProblem csp) {
        List<Set<Variable<?>>> covered = new ArrayList<>(propagators.size());
        List<Integer> always = new ArrayList<>();
        for (int i = 0; i < propagators.size(); i++) {
            Set<Variable<?>> variables = propagators.get(i).variablesCovered(csp);
            if (variables == null) {
                always.add(i);
                covered.add(Set.of());
            } else {
                covered.add(variables);
            }
        }
        return new Coverage(IncidenceIndex.of(covered), toIntArray(always));
    }

    private static int[] toIntArray(List<Integer> values) {
        int[] result = new int[values.size()];
        for (int i = 0; i < result.length; i++) result[i] = values.get(i);
        return result;
    }

    /**
     * Returns every variable whose domain in {@code after} differs from its domain in {@code
     * before} (added/removed variables cannot occur -- every propagator narrows an existing
     * domain, never changes the variable set). Public so {@link
     * io.github.rcrida.jcsp.solver.Solver.Factory#propagationInference} can reuse it to
     * compute {@code applyFixpoint}'s seed from the pre-/post-MAC domains. Unmodifiable.
     */
    public static Set<Variable<?>> changedVariables(Map<Variable<?>, Domain<?>> before,
                                                      Map<Variable<?>, Domain<?>> after) {
        return ConstraintConsistency.changedVariables(before, after);
    }

    /**
     * {@link #applyFixpoint(ConstraintSatisfactionProblem, Set, SolverListener, Statistics, Cancellation)},
     * and on a failure the nogood that explains it, derived only for the constraint or propagator that
     * failed -- the failing constraint's own reason ({@link FixpointConsistency.Run#explain}), or the
     * failing propagator's {@link ConstraintConsistency#applyWithReason} -- so the feasible path costs
     * what {@link #applyFixpoint} does. {@code cancellation} is checked the same way, with the same
     * caller obligations. When the nogood pass ({@link NogoodFixpointConsistency#INSTANCE}) fails,
     * bumps {@link Statistics#incrementNogoodRejections} -- purely observational.
     */
    public ConsistencyResult applyFixpointWithReason(
            @NonNull ConstraintSatisfactionProblem csp, @Nullable Set<Variable<?>> initialSeed,
            @NonNull SolverListener listener, @NonNull Statistics statistics, @NonNull Cancellation cancellation) {
        log.debug("applyFixpointWithReason");
        checkCancelled(statistics, cancellation);
        return schedule(csp, Map.of(), initialSeed, initialSeed == null ? Set.of() : null,
                observed(log.isDebugEnabled(), listener), statistics, cancellation, true);
    }

    /**
     * Logs at debug level that {@code propagator} narrowed {@code changed}, and tells {@code
     * listener}, with each changed variable's new domain read from {@code domains}. Costs what the
     * narrowing did, not the size of the problem. Callers gate it: it is only reached when debug
     * logging or a listener is watching. Public, and taking the {@link PropagationListener} that
     * {@link SolverListener} and {@code LocalSolverListener} share, so that local search's
     * preprocessing reports progress the same way.
     */
    public static void notifyProgress(@NonNull ConstraintConsistency propagator, @NonNull Set<Variable<?>> changed,
                                      @NonNull Map<Variable<?>, Domain<?>> domains,
                                      @NonNull PropagationListener listener) {
        Map<Variable<?>, Domain<?>> narrowed = new HashMap<>();
        for (Variable<?> variable : changed) {
            narrowed.put(variable, domains.get(variable));
        }
        log.debug("{} narrowed {} variables", propagator, narrowed.size());
        listener.onPropagatorProgress(propagator, Collections.unmodifiableMap(narrowed));
    }

    /**
     * Sums each domain's "size" as a progress metric for fixpoint convergence: discrete domains
     * contribute their element count, {@link BoundedDomain} (e.g. {@link IntervalDomain})
     * contributes its width, and {@link SetBoundedDomain} contributes {@code |upperBound| -
     * |lowerBound|} (its own remaining-slack metric, mirroring {@link SetBranchingSolver}'s
     * {@code undeterminedCount}) — not {@link Domain#size()}, which for a {@link SetBoundedDomain}
     * is only ever {@code 1} (singleton) or {@code Integer.MAX_VALUE} (anything else), and so can't
     * distinguish a domain one bound-narrowing step away from resolved from one untouched by
     * propagation. That insensitivity went unnoticed while only {@link PropagationFixpointSolver}'s
     * own {@code runFixpoint} called {@link #applyFixpoint} (whose few propagation rounds before
     * handing off to {@link SetBranchingSolver} rarely narrow a set domain part-way without
     * resolving it outright), but became a real bottleneck once {@link SetBranchingSolver} started
     * calling {@link #applyFixpoint} directly at every branch step: a round that only narrowed set
     * bounds without reaching singleton looked identical to one that changed nothing, so the loop
     * exited a full fixpoint early, leaving weaker propagation per branch and a larger search tree.
     * <p>
     * Deliberately a sum, not the product that would actually measure the combined search space's
     * size ({@code domain1.size() * domain2.size() * ...}): every caller only ever compares two
     * successive rounds' totals ({@code changed = domainSum(after) < domainSum(before)}), so any
     * monotonic-in-each-domain progress signal works equally well, and a product over dozens to
     * hundreds of variables overflows {@code double} far sooner than a sum does — at that point
     * every comparison degrades to {@code Infinity < Infinity} ({@code false}), permanently hiding
     * real progress from the very check this method exists to drive. Package-private (not {@code
     * private}) so {@link PropagationFixpointSolver}'s own convergence loop can reuse the same
     * metric rather than duplicating it.
     */
    static double domainSum(@NonNull ConstraintSatisfactionProblem csp) {
        return csp.getVariableDomains().values().stream()
                .mapToDouble(d -> {
                    if (d instanceof BoundedDomain<?> bd) return bd.getMax().doubleValue() - bd.getMin().doubleValue();
                    if (d instanceof SetBoundedDomain<?> sd) return sd.getUpperBound().size() - sd.getLowerBound().size();
                    return d.size();
                })
                .sum();
    }
}
