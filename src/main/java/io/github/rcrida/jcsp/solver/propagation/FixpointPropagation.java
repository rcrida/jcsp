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
import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
 * this feedback. This iterates until none of the propagators makes further progress, or exits
 * immediately with {@link Optional#empty()} as soon as any propagator detects infeasibility.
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
 * Cancellation} token once per propagator within the round -- "between propagators" -- since a
 * single round runs every entry in {@link #propagators} in sequence and this loop is itself the hot
 * path invoked at every search node, every {@link SetBranchingSolver} branch step, and once for
 * whole-CSP preprocessing. See each method's own Javadoc for the exact caller obligation this
 * creates.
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

    public static final List<ConstraintConsistency> PROPAGATORS = List.of(
            // Both chains apply NodeConsistency first, which entails every unary constraint but those over
            // a continuous domain; only those are propagated again here.
            FixpointConsistency.of(UnaryComparatorConstraint.class),
            FixpointConsistency.of(UnaryInSetConstraint.class),
            FixpointConsistency.of(BinaryComparatorConstraint.class),
            FixpointConsistency.of(BinaryOffsetConstraint.class),
            FixpointConsistency.of(BinaryEqualsConstraint.class),
            FixpointConsistency.of(BinaryNotEqualsConstraint.class),
            // Lex orderings sit with the cheap bound propagators, not among the global constraints: they
            // break symmetry, so what they prune is the most that the cardinality, bin-packing and sum
            // propagators below would otherwise spend their passes on. Position changes only the order
            // within a round, never the fixpoint, and on BinPacking it cut identical-node proofs by
            // 21-31% (ADR-0064).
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
            FixpointConsistency.of(ReifiedConstraint.class),
            FixpointConsistency.of(ImplicationConstraint.class),
            FixpointConsistency.of(AndConstraint.class),
            FixpointConsistency.of(NotAndConstraint.class),
            FixpointConsistency.of(SubsetConstraint.class),
            FixpointConsistency.of(DisjointConstraint.class),
            FixpointConsistency.of(IntersectionCardinalityConstraint.class),
            FixpointConsistency.of(PartitionConstraint.class),
            FixpointConsistency.of(SetMembershipConstraint.class),
            // Last, not just "somewhere": AC3's O(|D_i|*|D_j|) support-search is far more expensive
            // per call than every other propagator here, most of which are O(1)/O(domain) bounds or
            // value-set propagation. Running it after everything else lets those cheaper propagators
            // narrow the shared domains first within the same round, so AC3 pays its quadratic cost
            // against the smallest domains available that round rather than the widest. The fixpoint
            // loop repeats until a whole round makes no further progress, so this is a pure ordering
            // choice -- every propagator here is prune-only, so the final result doesn't depend on
            // position -- confirmed empirically on the XCSP3 Taillard job-shop corpus (~1.7-1.9x
            // fewer wall-clock ms for an identical node count under a fixed node budget). See
            // docs/adr/0022-bitset-and-residue-arc-consistency-ac3bitrm.md for AC3BitRm, a benchmarked
            // alternative not wired in here by default (it only wins when a constraint's own
            // isSatisfiedByArcValues is expensive to evaluate, not for typical cheap comparisons).
            AC3.INSTANCE,
            // Also last, for the same "let cheaper/narrowing propagators run first" reasoning as AC3
            // above. Originally sat right after the four cheapest unary/binary bound propagators
            // (position 5 of ~55), on the theory that CDCL nogoods are disproportionately likely to
            // be the reason a nearby node fails, so checking them early would fail fast -- measured
            // and found not to hold: on two structurally different real XCSP3 instances (a fixed
            // RestartRandomization seed + SolverLimits#ofNodes(long) node budget, same methodology as
            // AC3's own measurement above), only a small fraction of backtracks were actually
            // nogood-caused ({@link io.github.rcrida.jcsp.control.Statistics#nogoodRejections}
            // confirmed this directly), so running everything else first -- against the widest
            // domains, but also the propagators most likely to prune them down -- then nogoods last
            // against whatever's left, won on both: StripPacking-C1P1 12-16% fewer wall-clock ms on
            // 3 of 4 seeds (nodesExplored/backtracks byte-identical to the position-5 placement, a
            // clean comparison), BinPacking-sum-n1c1w4a a smaller 1-3% win on 3 of 4 seeds (backtracks
            // diverged slightly from the position-5 placement on some seeds here -- which propagator's
            // own explainInfeasible supplies the learned reason when more than one would find the same
            // wipeout in a round isn't itself order-independent, even though the final fixpoint result
            // is, per AC3's own comment above). A different, narrower reordering question -- whether
            // {@link io.github.rcrida.jcsp.search.Assignment#isConsistentAmong} should check
            // nogoods before structural constraints in its own direct violation scan -- was measured
            // separately on the same two instances and found to regress (worse on both), so declined;
            // that's an unrelated code path from this one and not affected by this reordering.
            NogoodFixpointConsistency.INSTANCE
    );

    /**
     * {@code propagators} with each {@link FixpointConsistency} split into one entry per
     * {@linkplain io.github.rcrida.jcsp.constraints.Propagatable#costClass cost class} its constraints
     * in {@code csp} fall in, ordered by class and then by their place in {@code propagators}. Any
     * other propagator keeps its place after them all: AC3 and the nogood pass are last on purpose.
     */
    static List<ConstraintConsistency> byCostClass(List<ConstraintConsistency> propagators,
                                                   ConstraintSatisfactionProblem csp) {
        record Entry(ConstraintConsistency propagator, int costClass) {}
        List<Entry> entries = new ArrayList<>();
        for (ConstraintConsistency propagator : propagators) {
            if (propagator instanceof FixpointConsistency<?> typed) {
                for (FixpointConsistency<?> entry : typed.byCostClass(csp)) {
                    entries.add(new Entry(entry, entry.costClass(csp)));
                }
            } else {
                entries.add(new Entry(propagator, Integer.MAX_VALUE));
            }
        }
        entries.sort(Comparator.comparingInt(Entry::costClass));   // stable: ties keep their order
        return entries.stream().map(Entry::propagator).toList();
    }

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
                        .propagators(byCostClass(PROPAGATORS.stream()
                                .filter(propagator -> isApplicable(propagator, csp, nogoodLearningEnabled))
                                .toList(), csp))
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
     * Tracks which variables' domains changed during the previous round and passes that set to
     * each propagator via {@link ConstraintConsistency#apply(ConstraintSatisfactionProblem, Set)},
     * so {@link NogoodFixpointConsistency} can skip re-checking nogoods that reference none of
     * them (see its javadoc). {@code initialSeed} is round 1's dirty-variable hint: {@link
     * io.github.rcrida.jcsp.solver.Solver.Factory#propagationInference} passes the diff between the pre- and post-MAC domains (plus any
     * variable of a newly-learned nogood, which must always be checked once) rather than {@code
     * null}, since at a search node this call's input is exactly the parent's already-converged
     * CSP -- nothing else could have changed. {@code null} (a top-level preprocessing call, or any
     * other caller with no such parent to diff against) falls back to a full first-round scan
     * exactly as before. {@code listener} receives {@link SolverListener#onPropagatorProgress}
     * events; every current caller already has a real listener in scope (a field or, at a search
     * node, {@link Assignment#listener()}), so pass
     * {@link SolverListener#NONE} explicitly rather than adding a no-listener overload just to
     * avoid doing so. {@code cancellation} is checked once per propagator (not just once per
     * round), throwing {@link SolverCancelledException} (built from {@code statistics}) the moment
     * it's detected -- every caller except {@link DomWdegLubySearch#searchOne} must catch this and
     * convert it to their own existing "stopped early" behavior, since only that one call path is
     * meant to surface {@link SolverCancelledException} to an external caller (see
     * {@code SolverConfig.getCancellation()}). Checked once up front too, before the round loop, so
     * a cancellation request is still observed even when {@link #propagators} is empty (a filtered
     * instance for a CSP with nothing to propagate) -- otherwise the per-propagator check inside the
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
        log.debug("applyFixpoint");
        checkCancelled(statistics, cancellation);
        var worklist = new Worklist(propagators, coverageFor(csp), initialSeed);
        return applyInPlace(csp, initialUpdates, declared, worklist, observed(log.isDebugEnabled(), listener),
                statistics, cancellation);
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
     * The fixpoint loop, without a problem per propagator: every {@link
     * ConstraintConsistency#narrow} writes into one shared update map, read back through a {@link
     * DomainOverlay}, and the problem is built once at the end. {@code listener}, when not {@code
     * null}, hears of each propagator that narrowed something before the cancellation is checked, so
     * a listener that cancels stops the fixpoint at once.
     */
    private Optional<ConstraintSatisfactionProblem> applyInPlace(
            ConstraintSatisfactionProblem csp, Map<Variable<?>, Domain<?>> initialUpdates,
            @Nullable Set<Variable<?>> declared, Worklist worklist,
            @Nullable SolverListener listener, Statistics statistics, Cancellation cancellation) {
        Map<Variable<?>, Domain<?>> updates = new VariableMap<>(initialUpdates);
        var view = declared == null ? DomainOverlay.of(csp.getVariableDomains(), updates)
                : DomainOverlay.of(csp.getVariableDomains(), updates, declared);
        // applyFixpoint has checked the cancellation already, so checking after each pass, which a
        // cancellation may cut short with an incomplete narrowing, covers the pass that follows too.
        for (int i = worklist.next(); i >= 0; i = worklist.next()) {
            var propagator = propagators.get(i);
            var changed = propagator.narrow(csp, view, updates, worklist.takeDirty(i), cancellation);
            if (changed.isEmpty()) return Optional.empty();
            if (listener != null && !changed.get().isEmpty()) {
                notifyProgress(propagator, changed.get(), updates, listener);
            }
            checkCancelled(statistics, cancellation);
            if (!changed.get().isEmpty()) {
                worklist.wake(i, changed.get());
            }
        }
        return Optional.of(csp.withDomains(updates, view.collectedStates()));
    }

    private static void checkCancelled(Statistics statistics, Cancellation cancellation) {
        if (cancellation.isCancelled()) {
            throw new SolverCancelledException(statistics);
        }
    }

    /**
     * The propagator worklist that replaced this class's original round-robin loop, in which every
     * round ran all of {@link #propagators} in sequence and the loop repeated until a whole round
     * failed to shrink {@link #domainSum}. That shape paid three costs this one does not: it invoked
     * every propagator each round whether or not anything it watches had changed; it walked every
     * variable's domain twice per round to compute {@link #domainSum} purely as a convergence test;
     * and it diffed the whole domain map once per round to produce a single dirty set shared by
     * every propagator, so a propagator running early in a round could not see changes made later in
     * that same round until the next one.
     * <p>
     * Here each propagator instead carries its own accumulated dirty set and is woken only by
     * variables it actually watches ({@link ConstraintConsistency#variablesCovered}). Termination is
     * the worklist emptying rather than a domain-sum comparison. This reaches the identical fixpoint:
     * every propagator is a monotone prune-only function of the domains, so the greatest fixpoint is
     * independent of the order they run in, and waking every propagator that watches a changed
     * variable -- including the one that just ran, whose own other constraints may now be revisable
     * -- is what guarantees none is left with work outstanding when the list empties.
     * <p>
     * {@link #next} returns the <em>lowest-indexed</em> queued propagator rather than the
     * least-recently-queued one, which preserves {@link #PROPAGATORS}' documented ordering: the
     * expensive arc-consistency and nogood passes sit last precisely so the cheap bounds propagators
     * narrow domains first, and a plain FIFO worklist would have discarded that (see the ordering
     * comments on those two entries, both of which record measured regressions when moved earlier).
     * It also means an expensive pass woken repeatedly while cheaper ones are still draining is
     * reached just once, with the union of everything that woke it.
     */
    private static final class Worklist {
        private final IncidenceIndex byVariable;
        private final int[] alwaysWoken;
        private final boolean[] queued;
        private final boolean[] convergesInternally;
        /** Per-propagator dirty variables; {@code null} for a queued propagator means "full scan". */
        private final Set<Variable<?>>[] dirty;
        /**
         * Whether {@link #dirty}{@code [i]} is this worklist's own mutable set rather than a shared
         * reference to a caller's. {@link #wakeOne} hands out the incoming set itself and only
         * copies when a second wake actually needs to union into it -- see its own Javadoc.
         */
        private final boolean[] ownsDirty;

        /**
         * The set last unioned into an {@link #ownsDirty} slot. {@link #wake} offers one set to a
         * watcher once per variable of it the watcher watches, and once the slot is its own copy
         * the identity check against {@link #dirty} no longer recognises the repeats.
         */
        private final Set<Variable<?>>[] lastUnioned;

        @SuppressWarnings("unchecked")
        Worklist(List<ConstraintConsistency> propagators, Coverage coverage,
                  @Nullable Set<Variable<?>> initialSeed) {
            this.byVariable = coverage.byVariable();
            this.alwaysWoken = coverage.alwaysWoken();
            this.queued = new boolean[propagators.size()];
            this.convergesInternally = new boolean[propagators.size()];
            for (int i = 0; i < propagators.size(); i++) {
                convergesInternally[i] = propagators.get(i).convergesInternally();
            }
            this.dirty = new Set[propagators.size()];
            this.ownsDirty = new boolean[propagators.size()];
            this.lastUnioned = new Set[propagators.size()];
            Arrays.fill(queued, true);
            if (initialSeed != null) {
                // One frozen copy shared by every slot, rather than a copy per propagator. Copied
                // rather than wrapped because this one set is the caller's: an unmodifiable view
                // would still show a later mutation of it through every slot sharing the view.
                Arrays.fill(dirty, Collections.unmodifiableSet(new HashSet<>(initialSeed)));
            }
        }

        /** The lowest-indexed queued propagator, or {@code -1} when none remain. */
        int next() {
            for (int i = 0; i < queued.length; i++) {
                if (queued[i]) {
                    queued[i] = false;
                    return i;
                }
            }
            return -1;
        }

        /**
         * Hands propagator {@code i} its accumulated dirty set and clears the slot.
         * <p>
         * The set handed out is always unmodifiable, which is what makes {@link #wakeOne}'s sharing
         * safe by construction rather than by convention: a propagator cannot mutate a set that is
         * still another propagator's pending dirty set, and cannot mutate the caller's {@code
         * initialSeed} either. A slot still holding a shared reference is already unmodifiable, so
         * only an {@link #ownsDirty} slot -- this worklist's own union buffer, mutable precisely so
         * that repeated wakes can add to it in place -- needs wrapping here. Clearing the slot is
         * what makes that final: nothing can union into the taken set afterwards, since the next
         * {@link #wakeOne} for {@code i} starts a fresh slot.
         */
        @Nullable Set<Variable<?>> takeDirty(int i) {
            Set<Variable<?>> taken = dirty[i];
            boolean owned = ownsDirty[i];
            dirty[i] = null;
            ownsDirty[i] = false;
            lastUnioned[i] = null;
            return owned ? Collections.unmodifiableSet(taken) : taken;
        }

        /**
         * Queues every propagator watching any of {@code changed}, unioning it into its dirty set --
         * except {@code source} itself when it already converged internally ({@link
         * ConstraintConsistency#convergesInternally}), since nothing it narrowed can give it more to
         * do and re-entering it would re-propagate every constraint touching {@code changed} to
         * discover exactly that.
         */
        void wake(int source, Set<Variable<?>> changed) {
            int skip = convergesInternally[source] ? source : -1;
            for (Variable<?> variable : changed) {
                for (int watcher : byVariable.positionsOf(variable)) {
                    if (watcher != skip) wakeOne(watcher, changed);
                }
            }
            // Not filtered by `skip`: a propagator in alwaysWoken reports no covered variables, and
            // one that also converged internally would only be woken to find nothing to do -- correct,
            // just wasteful, and no propagator today is both.
            for (int watcher : alwaysWoken) wakeOne(watcher, changed);
        }

        /**
         * Shares {@code changed} rather than copying it, and copies only if a second wake has to
         * union into the same slot. {@link #wake} fans one {@code changed} set out to every watcher
         * of every variable in it, so copying per watcher charged a fresh {@link HashSet} -- and a
         * rehash of every element -- once per watcher, which was 7.4% of a {@code
         * GolombRuler-09-a4} solve. Most slots are then taken by {@link #takeDirty} and read without
         * any union ever happening.
         * <p>
         * Sound because {@code changed} is freshly built per {@link #wake} call by {@link
         * #changedVariables} (or is the caller's {@code initialSeed}) and is only ever read
         * afterwards: every {@link ConstraintConsistency} that takes a dirty set iterates it and
         * none mutates it. {@link #ownsDirty} is what keeps that true here -- a slot still pointing
         * at someone else's set is copied before the first {@code addAll}, so a union into one
         * watcher's slot can never be seen by another sharing the same set.
         */
        private void wakeOne(int i, Set<Variable<?>> changed) {
            if (!queued[i]) {
                queued[i] = true;
                dirty[i] = changed;
                ownsDirty[i] = false;
                return;
            }
            // Already pending: null means a full scan is pending, which subsumes anything added, and
            // the identity check catches the same set arriving twice via two of its own variables.
            if (dirty[i] == null || dirty[i] == changed || lastUnioned[i] == changed) return;
            if (!ownsDirty[i]) {
                dirty[i] = new HashSet<>(dirty[i]);
                ownsDirty[i] = true;
            }
            dirty[i].addAll(changed);
            lastUnioned[i] = changed;
        }
    }

    /** {@link Worklist}'s wake index: which propagators each variable's narrowing must re-run. */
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
     * compute {@code applyFixpoint}'s round-1 seed from the pre-/post-MAC domains.
     * <p>
     * Unmodifiable, and effectively immutable rather than merely a read-only view: the backing
     * {@link HashSet} is built here and no other reference to it escapes. {@code Worklist.wakeOne}
     * shares one of these sets across every propagator woken by it instead of copying it per
     * propagator, which is only sound while nothing downstream can mutate it.
     */
    public static Set<Variable<?>> changedVariables(Map<Variable<?>, Domain<?>> before,
                                                      Map<Variable<?>, Domain<?>> after) {
        return ConstraintConsistency.changedVariables(before, after);
    }

    /**
     * Single-pass combination of {@link #applyFixpoint} and the old separate {@code explainConflict}
     * traversal: identical loop and seeding as {@link #applyFixpoint} — each propagator's {@link
     * ConstraintConsistency#applyWithReason} costs the same as {@link ConstraintConsistency#apply}
     * on the feasible path (see each propagator's own {@code applyWithReason} override) — and only
     * the propagator that actually signals infeasibility contributes a reason, computed as part of
     * this same pass rather than a second, from-scratch, unseeded replay. {@code cancellation} is
     * checked the same way -- and with the same caller obligations, including the up-front check
     * before the round loop -- as in {@link #applyFixpoint}. When the infeasible {@code propagator}
     * is specifically {@link NogoodFixpointConsistency#INSTANCE}, bumps {@link
     * Statistics#incrementNogoodRejections} -- purely observational, doesn't change which {@link
     * ConsistencyResult} is returned or how the caller treats it.
     */
    public ConsistencyResult applyFixpointWithReason(
            @NonNull ConstraintSatisfactionProblem csp, @Nullable Set<Variable<?>> initialSeed,
            @NonNull SolverListener listener, @NonNull Statistics statistics, @NonNull Cancellation cancellation) {
        log.debug("applyFixpointWithReason");
        checkCancelled(statistics, cancellation);
        var watching = observed(log.isDebugEnabled(), listener);
        var current = csp;
        var worklist = new Worklist(propagators, coverageFor(csp), initialSeed);
        for (int i = worklist.next(); i >= 0; i = worklist.next()) {
            checkCancelled(statistics, cancellation);
            var propagator = propagators.get(i);
            var beforePropagator = current;
            ConsistencyResult after = propagator.applyWithReason(current, worklist.takeDirty(i));
            if (after.isInfeasible()) {
                if (propagator == NogoodFixpointConsistency.INSTANCE) statistics.incrementNogoodRejections();
                return after;
            }
            current = after.problem();
            // A new problem with the same domains changed nothing, and waking on it would re-run a
            // propagator that always answers with a new problem for ever, as applyInPlace's
            // changed-set test already rules out.
            var changed = current == beforePropagator ? Set.<Variable<?>>of()
                    : changedVariables(beforePropagator.getVariableDomains(), current.getVariableDomains());
            if (!changed.isEmpty()) {
                worklist.wake(i, changed);
                if (watching != null) {
                    notifyProgress(propagator, changed, current.getVariableDomains(), watching);
                }
            }
        }
        return ConsistencyResult.feasible(current);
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
