package io.github.rcrida.jcsp;

import io.github.rcrida.jcsp.constraints.binary.Arc;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import io.github.rcrida.jcsp.solver.local.LocalSolver;
import io.github.rcrida.jcsp.solver.optimization.BisectionConditioningSolver;
import io.github.rcrida.jcsp.solver.propagation.SetBranchingSolver;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Singular;
import lombok.ToString;
import lombok.Value;
import lombok.experimental.NonFinal;
import lombok.val;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.assignments.LightweightSets;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryLogicConstraint;
import io.github.rcrida.jcsp.constraints.LogicOperator;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryElementConstraint;
import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.nary.AbsoluteDifferenceVariableConstraint;
import io.github.rcrida.jcsp.constraints.binary.PowerVariableConstraint;
import io.github.rcrida.jcsp.constraints.binary.SquareVariableConstraint;
import io.github.rcrida.jcsp.constraints.unary.SquareConstraint;
import io.github.rcrida.jcsp.constraints.binary.DivisionConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryPredicateConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.SubsetConstraint;
import io.github.rcrida.jcsp.constraints.binary.DisjointConstraint;
import io.github.rcrida.jcsp.constraints.binary.IntersectionCardinalityConstraint;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.AllDiffConstraint;
import io.github.rcrida.jcsp.constraints.nary.AllEqualConstraint;
import io.github.rcrida.jcsp.constraints.nary.DistinctVectorsConstraint;
import io.github.rcrida.jcsp.constraints.nary.AmongConstraint;
import io.github.rcrida.jcsp.constraints.nary.AndConstraint;
import io.github.rcrida.jcsp.constraints.nary.NotAndConstraint;
import io.github.rcrida.jcsp.constraints.nary.AmongVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.Automaton;
import io.github.rcrida.jcsp.constraints.nary.BinPackingConstraint;
import io.github.rcrida.jcsp.constraints.nary.CircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.SubCircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.DiffnConstraint;
import io.github.rcrida.jcsp.constraints.nary.DiffnVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.RegularConstraint;
import io.github.rcrida.jcsp.constraints.nary.AtLeastNConstraint;
import io.github.rcrida.jcsp.constraints.nary.AtMostNConstraint;
import io.github.rcrida.jcsp.constraints.nary.CumulativeConstraint;
import io.github.rcrida.jcsp.constraints.nary.CumulativeVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.DisjunctiveConstraint;
import io.github.rcrida.jcsp.constraints.nary.CountConstraint;
import io.github.rcrida.jcsp.constraints.nary.CountVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.GlobalCardinalityConstraint;
import io.github.rcrida.jcsp.constraints.nary.GlobalCardinalityVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.LexChainConstraint;
import io.github.rcrida.jcsp.constraints.nary.LexConstraint;
import io.github.rcrida.jcsp.constraints.nary.MaxConstraint;
import io.github.rcrida.jcsp.constraints.nary.MaxVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.MinConstraint;
import io.github.rcrida.jcsp.constraints.nary.MinVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.DecreasingConstraint;
import io.github.rcrida.jcsp.constraints.nary.IncreasingConstraint;
import io.github.rcrida.jcsp.constraints.nary.OrderedConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBooleanBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBooleanVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryElementConstraint;
import io.github.rcrida.jcsp.constraints.nary.NValueConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NotAllEqualConstraint;
import io.github.rcrida.jcsp.constraints.nary.PartitionConstraint;
import io.github.rcrida.jcsp.constraints.nary.RangeNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueSetNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.SetBoundsNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.ProductConstraint;
import io.github.rcrida.jcsp.constraints.nary.ProductVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryConflictTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryStarredTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueConjunctionConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueDisjunctionConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.AtMostOneConstraint;
import io.github.rcrida.jcsp.constraints.nary.ExactlyOneConstraint;
import io.github.rcrida.jcsp.constraints.nary.ImplicationConstraint;
import io.github.rcrida.jcsp.constraints.nary.InverseConstraint;
import io.github.rcrida.jcsp.constraints.BinaryDecomposable;
import io.github.rcrida.jcsp.constraints.nary.NaryConstraint;
import io.github.rcrida.jcsp.constraints.nary.PredicateConstraint;
import io.github.rcrida.jcsp.constraints.nary.ReifiedConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryPredicateConstraint;
import io.github.rcrida.jcsp.constraints.unary.SetMembershipConstraint;
import io.github.rcrida.jcsp.domains.BooleanDomain;
import io.github.rcrida.jcsp.domains.BoundedDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.PropagatorStates;
import io.github.rcrida.jcsp.domains.SetBoundedDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Represents a constraint satisfaction problem (CSP), which consists of a set of variables,
 * each associated with a domain of values, and a set of constraints that must be satisfied.
 * This class provides methods for constructing and analyzing the problem.
 * It supports both binary and n-ary constraints and allows for the generation
 * of equivalent binary constraints from n-ary ones.
 */
@Value
@NonFinal
@AllArgsConstructor(access = AccessLevel.NONE)
public class ConstraintSatisfactionProblem {
    /**
     * Constraint types that support {@link io.github.rcrida.jcsp.domains.BoundedDomain} (e.g.
     * {@link io.github.rcrida.jcsp.domains.IntervalDomain}) variables. Any other constraint type
     * referencing such a variable is rejected at build time.
     * <p>
     * Most entries here propagate via interval-arithmetic bounds narrowing. Several are the
     * exception, relying solely on the final {@code isSatisfiedBy} check every solver path already
     * runs before returning a solution (e.g. {@link io.github.rcrida.jcsp.solver.SolverDecorator#forcedSolution})
     * — the same fallback guarantee every other listed constraint relies on wherever its propagation
     * stops short of deciding it:
     * <ul>
     *   <li>{@link io.github.rcrida.jcsp.constraints.unary.UnaryPredicateConstraint} — {@link io.github.rcrida.jcsp.consistency.node.NodeConsistency}
     *       already gates on {@code instanceof DiscreteDomain} and no-ops otherwise.</li>
     *   <li>{@link io.github.rcrida.jcsp.constraints.binary.BinaryPredicateConstraint},
     *       {@link PredicateConstraint}, {@link ImplicationConstraint} — none of these implement
     *       {@link Propagatable} or {@link BinaryDecomposable}, so
     *       no propagator ever sees them.</li>
     *   <li>{@link ReifiedConstraint} — likewise not {@link Propagatable}; its {@link BinaryDecomposable}
     *       output only exists when the body is a {@link io.github.rcrida.jcsp.constraints.unary.UnaryConstraint}, and AC3 gates that arc on
     *       {@link io.github.rcrida.jcsp.domains.DiscreteDomain} the same way as above.</li>
     *   <li>{@link NaryElementConstraint} — the one exception that's already explicitly defensive:
     *       every propagation pass checks {@code instanceof DiscreteDomain} up front and returns
     *       {@code Optional.of(Map.of())} (a no-op) the moment {@code result} or any {@code vars[i]}
     *       is a {@link BoundedDomain}, so mixing a discrete {@code index} with continuous
     *       {@code result}/{@code vars} was always safe at the propagator level, just previously
     *       blocked by this list. Enabling it also surfaced (and required fixing) two latent bugs
     *       one layer down, in {@link io.github.rcrida.jcsp.solver.tree.decomposition.TreeDecompositionSolver}'s machinery — reachable by any
     *       {@link BoundedDomain} CSP with 3+ mutually connected variables not fully resolved by
     *       propagation, not just this constraint: {@code TreeDecomposerImpl.getMaximalCliqueBags}'s
     *       min-degree elimination used to represent purely-structural "fill-in" edges as a real
     *       {@link io.github.rcrida.jcsp.constraints.binary.BinaryTuplesConstraint} pushed through the fully validated CSP builder (fixed by
     *       maintaining the working adjacency graph as a plain map instead); and
     *       {@code AssignmentDomain.populateCombinations} unconditionally cast every clique
     *       variable's domain to {@link io.github.rcrida.jcsp.domains.DiscreteDomain} to enumerate it (fixed by special-casing an
     *       already-singleton {@link BoundedDomain} via {@link Domain#singleValue()} — the only
     *       shape one can be by the time it reaches a clique, since the satisfaction chain's
     *       {@code PropagationFixpointSolver(snap=true)} always resolves bounded domains to
     *       singletons before tree decomposition ever runs).</li>
     * </ul>
     * <p>
     * Lists {@link GroundNogoodConstraint}, {@link RangeNogoodConstraint}, and {@link
     * ValueSetNogoodConstraint} specifically, not the
     * {@link NogoodConstraint} interface they implement — this check matches on
     * {@link Object#getClass()}, the concrete runtime type, so any future additional
     * {@link NogoodConstraint} implementation needs its own entry here too.
     */
    private static final Set<Class<? extends Constraint>> CONTINUOUS_COMPATIBLE_CONSTRAINTS =
            Set.of(SumBoundConstraint.class, SumVariableConstraint.class, LinearBoundConstraint.class, LinearVariableConstraint.class, UnaryComparatorConstraint.class, BinaryComparatorConstraint.class, BinaryOffsetConstraint.class, AbsoluteDifferenceConstraint.class, AbsoluteDifferenceVariableConstraint.class, SquareConstraint.class, SquareVariableConstraint.class, PowerVariableConstraint.class, DivisionConstraint.class, LexConstraint.class, CumulativeConstraint.class, MaxConstraint.class, MaxVariableConstraint.class, MinConstraint.class, MinVariableConstraint.class, ProductConstraint.class, DiffnConstraint.class, GroundNogoodConstraint.class, RangeNogoodConstraint.class, ValueSetNogoodConstraint.class, IncreasingConstraint.class, DecreasingConstraint.class, UnaryPredicateConstraint.class, BinaryPredicateConstraint.class, PredicateConstraint.class, ReifiedConstraint.class, ImplicationConstraint.class, AndConstraint.class, NotAndConstraint.class, NaryElementConstraint.class);

    /**
     * Constraint types that support {@link io.github.rcrida.jcsp.domains.SetBoundedDomain} (e.g.
     * {@link io.github.rcrida.jcsp.domains.SetIntervalDomain}) variables. Any other constraint
     * type referencing such a variable is rejected at build time — the set-CP analogue of {@link
     * #CONTINUOUS_COMPATIBLE_CONSTRAINTS}, checked via the same generalised {@link
     * #validateDomainKindCompatibility} this class uses for both.
     */
    private static final Set<Class<? extends Constraint>> SET_COMPATIBLE_CONSTRAINTS =
            Set.of(SubsetConstraint.class, DisjointConstraint.class, IntersectionCardinalityConstraint.class,
                    PartitionConstraint.class, GroundNogoodConstraint.class, SetBoundsNogoodConstraint.class,
                    SetMembershipConstraint.class);

    @Getter(AccessLevel.NONE) DomainMap variableDomains;
    // Included in equals/hashCode (via ConstraintGraph's own, which compares constraints/isCyclic/
    // isFullyConnected and excludes only its derived neighbours/allBinaryConstraints caches) so that
    // two CSPs with the same variables but different constraints are correctly distinct.
    @Getter(AccessLevel.NONE) ConstraintGraph constraintGraph;
    // Excluded: nogoods are learned facts accumulated during search, not part of the problem's
    // identity -- two CSPs that differ only in what a search has learned so far are the same problem.
    @EqualsAndHashCode.Exclude Set<NogoodConstraint> nogoods;
    // A live Variable -> nogoods index from the originating NogoodStore (see NogoodStore#byVariable),
    // or null when nogoods weren't populated via one (e.g. direct/test construction via the builder's
    // nogood(...) method). Purely a performance hint for NogoodFixpointConsistency#relevant -- a null
    // value just means "unknown, fall back to a full scan of nogoods" -- so it's excluded from
    // equals/hashCode/toString exactly like the other derived caches here.
    @EqualsAndHashCode.Exclude @ToString.Exclude @Nullable Map<Variable<?>, Set<NogoodConstraint>> nogoodsByVariable;
    // The factory that issued this problem's variables, which toBuilder() forks so a derived problem's
    // new variables extend this index space. Excluded: it says where variables came from, not what the
    // problem is.
    @Getter(AccessLevel.NONE) @EqualsAndHashCode.Exclude @ToString.Exclude Variable.Factory variableFactory;
    // Excluded: purely a derived cache of constraintGraph's constraints + nogoods (see
    // mergedWithNogoods), already covered transitively by constraintGraph and nogoods above.
    @Getter(AccessLevel.NONE) @EqualsAndHashCode.Exclude @ToString.Exclude Set<Constraint> allConstraints;
    // Mutable-state-inside-@Value cache (same pattern as NogoodStore/SolverLimits), threaded forward
    // via toBuilder() exactly like constraintGraph is: remembers the single most recent (nogoods
    // reference, merged result) pair so that repeated calls with the same nogoods Set reference --
    // which NogoodStore guarantees between nogood-learning events, via its own snapshot cache --
    // skip rebuilding allConstraints entirely instead of paying for it on every search node.
    @Getter(AccessLevel.NONE) @EqualsAndHashCode.Exclude @ToString.Exclude AtomicReference<NogoodMergeCache> nogoodMergeCache;

    private record NogoodMergeCache(Set<NogoodConstraint> nogoods, Set<Constraint> merged) {
    }

    /**
     * Constructor ensures constraints reference known variables and determines whether graph is cyclic and/or
     * fully connected. When a {@link #constraintGraph} is supplied whose constraint set matches {@code constraints}
     * (e.g. via {@link #toBuilder()} during domain-only updates) it is reused directly, avoiding redundant
     * recomputation of neighbours and binary constraints. The match check tries reference equality
     * ({@code ==}) before falling back to {@link Set#equals} — a cheap, always-safe fast path (a
     * miss just falls through to the same check as before) that matters because the {@code
     * @Singular} builder rebuilds {@code constraints} into a fresh {@link Set} on every {@code
     * build()} regardless of whether its contents actually changed, making the fallback {@code
     * equals} (a full {@code hashCode}/element comparison — expensive for large constraint sets
     * with non-trivial {@code hashCode} implementations, e.g. {@link ReifiedConstraint}) run on
     * every domain-only update unless something avoids it. {@link #withDomain}/{@link #withDomains}
     * are the intended way to get the reference-equality hit: they call this constructor directly
     * with {@code constraintGraph.getConstraints()} itself as {@code constraints}, bypassing the
     * builder's rebuild entirely — found to be the dominant per-node cost in a set-CP branch search
     * with several reified constraints ({@code Prob044SteinerTripleSystemTest}) via JFR profiling.
     * <p>
     * {@link #nogoods} is layered on top of {@code constraints} without ever influencing
     * {@link #constraintGraph}: a {@link NogoodConstraint} is neither a {@link BinaryConstraint} nor
     * {@link BinaryDecomposable}, so it never contributes to neighbours, binary decomposition, or
     * cycle/connectivity analysis. This is what lets {@link #withNogoods} add learned nogoods without
     * ever triggering graph recomputation.
     *
     * @param variableDomains the variables and their corresponding domains for the problem
     * @param constraints the structural constraints that will apply to the solution
     * @param constraintGraph pre-computed constraint graph to reuse, or {@code null} to compute fresh
     * @param nogoods learned nogoods folded into {@link #getConstraints()} but excluded from the constraint graph
     * @param nogoodMergeCache pre-existing merge cache to reuse (see the field javadoc), or {@code null} for a fresh one
     * @param nogoodsByVariable live index from the originating {@link NogoodStore} (see the field javadoc), or {@code null} if unknown
     * @param variableFactory the factory that issued the variables (see the field javadoc)
     */
    @Builder
    ConstraintSatisfactionProblem(@Singular("variableDomainEntry") Map<Variable<?>, Domain<?>> variableDomains, @Singular Set<Constraint> constraints, @Nullable ConstraintGraph constraintGraph, @Nullable Set<NogoodConstraint> nogoods, @Nullable AtomicReference<NogoodMergeCache> nogoodMergeCache, @Nullable Map<Variable<?>, Set<NogoodConstraint>> nogoodsByVariable, Variable.Factory variableFactory) {
        this.variableFactory = variableFactory;
        this.variableDomains = DomainMap.of(variableDomains);
        if (constraintGraph != null
                && (constraintGraph.getConstraints() == constraints || constraintGraph.getConstraints().equals(constraints))) {
            this.constraintGraph = constraintGraph;
        } else {
            validateConstraints(this.variableDomains, constraints);
            this.constraintGraph = new ConstraintGraph(constraints, this.variableDomains);
        }
        this.nogoods = nogoods == null ? Set.of() : nogoods;
        assert this.nogoods.stream().flatMap(n -> n.getVariables().stream()).allMatch(variableDomains::containsKey)
                : "Nogoods reference unknown variables";
        this.nogoodsByVariable = nogoodsByVariable;
        this.nogoodMergeCache = nogoodMergeCache != null ? nogoodMergeCache : new AtomicReference<>();
        this.allConstraints = this.nogoods.isEmpty() ? this.constraintGraph.getConstraints() : mergedWithNogoods(this.nogoods);
    }

    /**
     * Returns {@code constraintGraph.getConstraints()} unioned with {@link #nogoods}, reusing the
     * last computed merge from {@link #nogoodMergeCache} when {@link #nogoods} is the exact same
     * {@link Set} reference as last time (a cheap identity check) instead of building a fresh {@link
     * LightweightSets#unionView} on every call. Correct regardless of hit rate: a reference match can
     * only ever return a result actually computed for that exact object, so a miss (different
     * nogoods reference) always falls back to a fresh, correct merge. On a miss, this now builds a
     * {@link LightweightSets#unionView} rather than copying both sets into a fresh {@link HashSet} --
     * a miss happens on essentially every node in a search that's actively learning nogoods (see
     * {@link NogoodStore#apply}'s own javadoc for why), so the merge itself needs to be cheap even
     * when the cache can't help; a real copy would call every {@link NogoodConstraint}'s {@code
     * hashCode}/{@code equals} (recursively walking its {@code Set<Variable<?>>}) once per element on
     * every one of those misses, which JFR profiling of a hard XCSP3 BinPacking instance found to
     * dominate search wall-clock time.
     */
    private Set<Constraint> mergedWithNogoods(Set<NogoodConstraint> nogoods) {
        NogoodMergeCache cached = nogoodMergeCache.get();
        if (cached != null && cached.nogoods() == nogoods) {
            return cached.merged();
        }
        Set<Constraint> result = LightweightSets.unionView(constraintGraph.getConstraints(), nogoods);
        nogoodMergeCache.set(new NogoodMergeCache(nogoods, result));
        return result;
    }

    /**
     * Returns a builder pre-populated from this instance, sharing the existing {@link ConstraintGraph}
     * reference, current nogoods, and nogood-merge cache. Domain-only modifications via the builder
     * will reuse the constraint graph without recomputation; modifications to the constraint set
     * will trigger a fresh computation.
     */
    public ConstraintSatisfactionProblemBuilder toBuilder() {
        return builder()
                .variableFactory(variableDomains.continuing(variableFactory).fork())
                .variableDomains(variableDomains)
                .constraints(constraintGraph.getConstraints())
                .constraintGraph(constraintGraph)
                .nogoods(nogoods)
                .nogoodMergeCache(nogoodMergeCache)
                .nogoodsByVariable(nogoodsByVariable);
    }

    /**
     * Returns this problem with its learned nogoods replaced by {@code newNogoods}. Reuses the existing
     * {@link ConstraintGraph} untouched — see the constructor javadoc for why nogoods never need to
     * affect it — so this never recomputes neighbours, binary decomposition, or cycle/connectivity
     * analysis; only the flat set returned by {@link #getConstraints()} changes, and only when it
     * actually needs to: if {@code newNogoods} is the exact same {@link Set} reference already held
     * by this instance (nothing learned since this CSP was built — the common case for most of a
     * search tree, since {@link NogoodStore#apply} only ever produces a new reference when something
     * was actually recorded or evicted), this returns {@code this} directly, skipping the builder,
     * constructor, and merge entirely.
     */
    public ConstraintSatisfactionProblem withNogoods(@NonNull Set<NogoodConstraint> newNogoods) {
        return withNogoods(newNogoods, null);
    }

    /**
     * As {@link #withNogoods(Set)}, additionally attaching {@code index} — the originating {@link
     * NogoodStore}'s live {@code Variable -> nogoods} index (see {@link NogoodStore#byVariable}) —
     * so {@code NogoodFixpointConsistency}'s own {@code relevant} lookup can find affected nogoods
     * directly instead of scanning every one of {@code newNogoods}. {@code index} is stored by
     * reference, not copied: safe because it always arrives freshly re-fetched from its store
     * immediately before use (see {@link NogoodStore#byVariable}'s own javadoc). The fast path only
     * compares {@code newNogoods} (matching {@link #withNogoods(Set)}'s existing semantics), since
     * {@code index} never changes reference independently of the store it came from.
     * <p>
     * Calls the constructor directly with {@code constraintGraph.getConstraints()} passed straight
     * through as {@code constraints} — the same reason {@link #withDomain}/{@link #withDomains} do
     * (see their own Javadoc): {@code toBuilder().build()} would force the {@code @Singular}
     * builder to rebuild {@code constraints} into a fresh {@link Set}, defeating the constructor's
     * reference-equality fast path and falling back to a full {@code equals} (hashing every
     * structural constraint, e.g. a large {@link io.github.rcrida.jcsp.constraints.nary.NaryTuplesConstraint}
     * table) on essentially every node that just learned a nogood. Confirmed via JFR profiling of
     * a real XCSP3 instance ({@code Steiner3-08.xml.lzma}) where this was found to dominate search
     * wall-clock time.
     */
    public ConstraintSatisfactionProblem withNogoods(@NonNull Set<NogoodConstraint> newNogoods,
            @Nullable Map<Variable<?>, Set<NogoodConstraint>> index) {
        if (newNogoods == this.nogoods) return this;
        return new ConstraintSatisfactionProblem(variableDomains, constraintGraph.getConstraints(), constraintGraph, newNogoods, nogoodMergeCache, index, variableFactory);
    }

    /**
     * Returns this problem with {@code variable}'s domain replaced by {@code domain}, leaving
     * constraints/{@link #constraintGraph}/nogoods untouched. Calls the constructor directly with
     * {@code constraintGraph.getConstraints()} passed straight through as {@code constraints} —
     * unlike {@code toBuilder().variableDomainEntry(...).build()}, which forces the {@code
     * @Singular} builder to rebuild {@code constraints} into a fresh {@link Set} — so the
     * constructor's reference-equality fast path (see its own Javadoc) always hits here. Domain
     * narrowing is by far the most frequent operation during search (every propagator's own domain
     * update goes through this or {@link #withDomains}), so this exists specifically to make that
     * path cheap.
     * <p>
     * The domains are a {@link DomainMap}, which keeps declaration order exactly and copies only an
     * array of domains, not a hash map of them. The order matters and is not a detail: {@link
     * Map#copyOf}'s deliberately unspecified order once silently broke {@link SetBranchingSolver#findMostUndeterminedSet}'s
     * (and any other iteration-order-sensitive tie-breaking's) reproducibility, so variable
     * iteration order needs to stay exactly what it was declared as.
     */
    public ConstraintSatisfactionProblem withDomain(@NonNull Variable<?> variable, @NonNull Domain<?> domain) {
        return new ConstraintSatisfactionProblem(variableDomains.with(variable, domain), constraintGraph.getConstraints(), constraintGraph, nogoods, nogoodMergeCache, nogoodsByVariable, variableFactory);
    }

    /**
     * This problem's domains and nogoods over {@code template}'s structural constraints, sharing
     * {@code template}'s {@link ConstraintGraph} and every memo cached against it rather than
     * building a new one. {@code template} must hold the same variables, with domains no narrower
     * than this problem's, so its graph's {@link #getDeclaredDomains()} stay a superset of them.
     */
    public ConstraintSatisfactionProblem withStructureOf(@NonNull ConstraintSatisfactionProblem template) {
        assert template.variableDomains.keySet().equals(variableDomains.keySet()) : "a template over other variables";
        return new ConstraintSatisfactionProblem(variableDomains, template.constraintGraph.getConstraints(),
                template.constraintGraph, nogoods, null, nogoodsByVariable, variableFactory);
    }

    /** As {@link #withDomain}, applying every entry of {@code updates} in one pass; returns {@code this} unchanged if {@code updates} is empty. */
    public ConstraintSatisfactionProblem withDomains(@NonNull Map<Variable<?>, Domain<?>> updates) {
        return withDomains(updates, null);
    }

    /**
     * {@link #withDomains(Map)} for a fixpoint run that collected {@code runStates} while deriving
     * {@code updates} from this problem's domains: the new problem carries them, so the next run over
     * it starts from them. See {@link #getPropagatorStates}.
     */
    public ConstraintSatisfactionProblem withDomains(@NonNull Map<Variable<?>, Domain<?>> updates,
                                                     @Nullable PropagatorStates runStates) {
        if (updates.isEmpty()) return this;
        return new ConstraintSatisfactionProblem(variableDomains.withAll(updates, runStates), constraintGraph.getConstraints(), constraintGraph, nogoods, nogoodMergeCache, nogoodsByVariable, variableFactory);
    }

    /**
     * What incremental propagators derived from exactly this problem's domains, or {@code null} for
     * nothing: only domains a fixpoint run produced through {@link #withDomains(Map, PropagatorStates)}
     * carry any.
     */
    public @Nullable PropagatorStates getPropagatorStates() {
        return variableDomains.states();
    }

    /** The token {@link PropagatorStates} uses for this problem's constraint graph. */
    public PropagatorStates.Owner propagatorStatesOwner() {
        return computeAuxiliaryCacheIfAbsent(PropagatorStates.Owner.class, ignored -> new PropagatorStates.Owner());
    }

    /**
     * Every variable of this problem and its current domain, in the order the variables were
     * declared. Read-only.
     */
    public Map<Variable<?>, Domain<?>> getVariableDomains() {
        return variableDomains;
    }

    /**
     * Calls {@code action} with each variable and domain, in {@link #getVariableDomains()}' order,
     * whose domain may differ from {@code base}'s: those that are not the very domain object {@code
     * base} holds, when this problem's domains were derived from {@code base}'s, and otherwise all of
     * them. A comparison of references, so much cheaper than looking at every domain.
     */
    public void forEachDomainChangedFrom(@NonNull ConstraintSatisfactionProblem base,
                                         @NonNull BiConsumer<? super Variable<?>, ? super Domain<?>> action) {
        variableDomains.forEachChangedFrom(base.variableDomains, action);
    }

    /**
     * Whether {@code other} has exactly this problem's variables, whatever their domains. Immediate
     * when one problem's domains were derived from the other's.
     */
    public boolean hasSameVariablesAs(@NonNull ConstraintSatisfactionProblem other) {
        return variableDomains.hasSameVariablesAs(other.variableDomains);
    }

    private static void validateConstraints(Map<Variable<?>, Domain<?>> variableDomains, Set<Constraint> constraints) {
        val unknownVariables = constraints.stream()
                .flatMap(c -> c.getVariables().stream())
                .filter(Predicate.not(variableDomains::containsKey))
                .collect(Collectors.toSet());
        if (!unknownVariables.isEmpty()) {
            throw new IllegalArgumentException(String.format("Constraints reference unknown variables %s", unknownVariables));
        }

        validateDomainKindCompatibility(variableDomains, constraints, BoundedDomain.class,
                CONTINUOUS_COMPATIBLE_CONSTRAINTS, "BoundedDomain (e.g. IntervalDomain)");
        validateDomainKindCompatibility(variableDomains, constraints, SetBoundedDomain.class,
                SET_COMPATIBLE_CONSTRAINTS, "SetBoundedDomain (e.g. SetIntervalDomain)");
    }

    /**
     * Shared by both {@link #CONTINUOUS_COMPATIBLE_CONSTRAINTS} and {@link
     * #SET_COMPATIBLE_CONSTRAINTS}: any variable whose domain is an instance of {@code domainKind}
     * may only be referenced by a constraint in {@code compatibleConstraints}, or building the CSP
     * fails fast with {@link IllegalArgumentException}.
     */
    private static void validateDomainKindCompatibility(Map<Variable<?>, Domain<?>> variableDomains, Set<Constraint> constraints,
                                                          Class<?> domainKind, Set<Class<? extends Constraint>> compatibleConstraints,
                                                          String domainKindDescription) {
        val restrictedVariables = variableDomains.entrySet().stream()
                .filter(e -> domainKind.isInstance(e.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        if (restrictedVariables.isEmpty()) {
            return;
        }
        for (Constraint constraint : constraints) {
            validateCompatibility(constraint, restrictedVariables, compatibleConstraints, domainKindDescription);
        }
    }

    /**
     * {@link ReifiedConstraint}/{@link ImplicationConstraint} wrap an arbitrary {@code body}
     * constraint, and {@link AndConstraint} wraps a whole set of {@code conjuncts}, none of which are
     * ever registered as a top-level member of {@code constraints} (see {@link ReifiedConstraint#of}/
     * {@link AndConstraint#of}) — only the wrapper itself is. All three wrapper types are themselves
     * whitelisted in {@link #CONTINUOUS_COMPATIBLE_CONSTRAINTS} unconditionally (none of them perform
     * domain-kind-specific propagation of their own; they only orchestrate/delegate to the
     * body/conjuncts), so without this recursion an incompatible body/conjunct constraint (e.g.
     * {@code allDiffConstraint}/{@code circuitConstraint} over a {@link BoundedDomain} variable, both
     * explicitly rejected when used directly) would silently bypass the whitelist check entirely by
     * being wrapped in a reification or conjunction.
     */
    private static void validateCompatibility(Constraint constraint, Set<Variable<?>> restrictedVariables,
                                                Set<Class<? extends Constraint>> compatibleConstraints, String domainKindDescription) {
        if (constraint instanceof ReifiedConstraint reified) {
            validateCompatibility(reified.getBody(), restrictedVariables, compatibleConstraints, domainKindDescription);
            return;
        }
        if (constraint instanceof ImplicationConstraint implication) {
            validateCompatibility(implication.getBody(), restrictedVariables, compatibleConstraints, domainKindDescription);
            return;
        }
        if (constraint instanceof AndConstraint and) {
            for (Constraint conjunct : and.getConjuncts()) {
                validateCompatibility(conjunct, restrictedVariables, compatibleConstraints, domainKindDescription);
            }
            return;
        }
        if (compatibleConstraints.contains(constraint.getClass())) {
            return;
        }
        val incompatible = constraint.getVariables().stream()
                .filter(restrictedVariables::contains)
                .collect(Collectors.toSet());
        if (!incompatible.isEmpty()) {
            throw new IllegalArgumentException(String.format(
                    "Variables %s use a %s but are referenced by unsupported constraint %s; only %s support it",
                    incompatible, domainKindDescription, constraint.getClass().getSimpleName(), compatibleConstraints));
        }
    }

    /**
     * Check if the problem is empty.
     *
     * @return true if the problem does not contain any variables.
     */
    public boolean isEmpty() {
        return variableDomains.isEmpty();
    }

    /** Returns true when every variable's domain is a singleton — the problem is fully determined. */
    public boolean isFullyDetermined() {
        return variableDomains.values().stream().allMatch(Domain::isSingleton);
    }

    /**
     * @return true if the problem graph is a tree
     */
    public boolean isTree() {
        return constraintGraph.isTree();
    }

    /**
     * @return true if the constraint graph contains a cycle
     */
    public boolean isCyclic() {
        return constraintGraph.isCyclic();
    }

    /**
     * @return true if all variables with constraints are reachable from each other
     */
    public boolean isFullyConnected() {
        return constraintGraph.isFullyConnected();
    }

    /**
     * A map containing each variable in the problem that has at least one neighbour, along with its neighbours.
     */
    public Map<Variable<?>, Set<Variable<?>>> getNeighbours() {
        return constraintGraph.getNeighbours();
    }

    /** Returns the neighbours of {@code variable}, or an empty set if it has none. */
    public Set<Variable<?>> getNeighbours(Variable<?> variable) {
        return getNeighbours().getOrDefault(variable, Set.of());
    }

    /** {@link #getConstraintsTouching}'s memoized structural half — see its Javadoc. */
    private record TouchingIndex(Map<Variable<?>, Set<Constraint>> byVariable) {
    }

    /**
     * Every constraint referencing {@code variable} — the structural ones plus whichever learned
     * {@link #nogoods} mention it — for a caller re-checking consistency after assigning exactly
     * that one variable, instead of rescanning all of {@link #getConstraints()} and discarding the
     * overwhelming majority via a per-constraint disjointness test. Sound for that use because an
     * assignment extended by one variable can only newly violate a constraint that variable
     * participates in; see {@link DomWdegLubySearch}'s own call site.
     * <p>
     * The structural half is memoized against this problem's {@link ConstraintGraph} (via {@link
     * #computeAuxiliaryCacheIfAbsent}), which every domain narrowing and every {@link #withNogoods}
     * passes through untouched — so it is built once per solve and never rebuilt, unlike an index
     * over {@link #getConstraints()}, whose reference changes on every nogood learned (the same
     * "expensive to keep rebuilding" trap {@code NogoodFixpointConsistency} documents two reverted
     * attempts at).
     * <p>
     * The nogood half is read from {@link #nogoodsByVariable}, the originating {@link
     * NogoodStore}'s own live index, and combined as a {@link
     * LightweightSets#unionView} rather than a copy, so no per-call allocation is proportional to
     * either side. When that index is absent ({@code null} — direct/test construction via the
     * builder's {@code nogood} method, which has no store behind it), every nogood is returned
     * rather than none: an over-approximation costs only redundant checks, whereas guessing "none"
     * would silently skip a nogood the caller asked about.
     */
    public Set<Constraint> getConstraintsTouching(@NonNull Variable<?> variable) {
        Set<Constraint> structural = getStructuralConstraintsTouching(variable);
        if (nogoods.isEmpty()) return structural;
        Set<NogoodConstraint> relevantNogoods = nogoodsByVariable == null
                ? nogoods
                : nogoodsByVariable.getOrDefault(variable, Set.of());
        return relevantNogoods.isEmpty() ? structural : LightweightSets.unionView(structural, relevantNogoods);
    }

    /**
     * {@link #getConstraintsTouching} without the learned {@link #nogoods}: the memoized structural
     * half alone, for a caller whose propagation already enforces every nogood and that would only
     * repeat that work by checking them here too.
     */
    public Set<Constraint> getStructuralConstraintsTouching(@NonNull Variable<?> variable) {
        return computeAuxiliaryCacheIfAbsent(TouchingIndex.class, ConstraintSatisfactionProblem::buildTouchingIndex)
                .byVariable().getOrDefault(variable, Set.of());
    }

    private static TouchingIndex buildTouchingIndex(ConstraintSatisfactionProblem csp) {
        Map<Variable<?>, Set<Constraint>> byVariable = new HashMap<>();
        for (Constraint constraint : csp.constraintGraph.getConstraints()) {
            for (Variable<?> variable : constraint.getVariables()) {
                byVariable.computeIfAbsent(variable, ignored -> new LinkedHashSet<>()).add(constraint);
            }
        }
        return new TouchingIndex(byVariable);
    }

    /**
     * A set of all binary constraints applicable to this problem. Where possible casts n-ary constrains
     * as additional binary constraints. Ignores n-ary constraints that aren't decomposable. A
     * decomposition that {@linkplain BinaryDecomposable#propagatesItsDecomposition() its constraint
     * propagates itself} is built on the first call, which for a wide one is costly.
     */
    public Set<BinaryConstraint<?, ?>> getAllBinaryConstraints() {
        return constraintGraph.getAllBinaryConstraints();
    }

    /** Whether {@link #getAllBinaryConstraints()} is non-empty, answered without building it. */
    public boolean hasBinaryConstraints() {
        return constraintGraph.hasBinaryConstraints();
    }

    /** Whether {@link #getAllBinaryConstraints()} holds an instance of {@code type}, answered without building it. */
    public boolean mayHoldBinaryConstraintOf(@NonNull Class<?> type) {
        return constraintGraph.mayHoldBinaryConstraintOf(type);
    }

    /**
     * The arcs AC3 revises: those of every binary constraint, and of the decomposition of every
     * {@link BinaryDecomposable} that does not {@linkplain BinaryDecomposable#propagatesItsDecomposition()
     * propagate it itself}.
     */
    public Set<Arc> getAllBinaryArcs() {
        return constraintGraph.getAllBinaryArcs();
    }

    /**
     * A map containing all binary constraints associated with each arc.
     */
    public Map<Arc, List<BinaryConstraint<?, ?>>> getAllBinaryArcConstraints() {
        return constraintGraph.getAllBinaryArcConstraints();
    }

    /**
     * Computes (or returns the previously computed) value cached against this problem's
     * underlying {@link ConstraintGraph}, keyed by {@code key} — for any propagation algorithm
     * (e.g. {@link io.github.rcrida.jcsp.consistency.arc.AC3}'s own arc/constraint index) that wants to memoize a derived value keyed
     * only by this problem's structure. See {@link ConstraintGraph#auxiliaryCache}'s own Javadoc
     * for why this is keyed per-graph rather than on the calling algorithm's own shared instance.
     *
     * @param key a token identifying the cached value's shape (e.g. a {@link Class} literal) —
     *            not the constraint set itself, so this never pays a {@code hashCode}/{@code
     *            equals} cost proportional to constraint count
     * @param compute produces the value on a cache miss, given this problem
     */
    public <T> T computeAuxiliaryCacheIfAbsent(@NonNull Object key, @NonNull Function<ConstraintSatisfactionProblem, T> compute) {
        return constraintGraph.computeAuxiliaryCacheIfAbsent(key, graph -> compute.apply(this));
    }

    /**
     * The variable domains this problem's underlying {@link ConstraintGraph} was originally built
     * with -- see {@link ConstraintGraph#declaredDomains}'s own Javadoc for why this is a safe
     * closed superset of every value any of {@code this} problem's variables will ever hold for the
     * rest of its lineage, unlike {@link #variableDomains} (this problem's own current,
     * possibly-narrowed domains).
     */
    public Map<Variable<?>, Domain<?>> getDeclaredDomains() {
        return constraintGraph.getDeclaredDomains();
    }

    public Set<Constraint> getConstraints() {
        return allConstraints;
    }

    /**
     * @return the number of variables in the problem
     */
    public int getNumVariables() {
        return variableDomains.size();
    }

    /**
     * @param variable whose domain we are interested in
     * @return the domain of the specified variable, or empty, if the problem does not contain the variable
     */
    @SuppressWarnings("unchecked")
    public <T> Optional<Domain<T>> findDomain(@NonNull Variable<T> variable) {
        return Optional.ofNullable((Domain<T>) variableDomains.get(variable));
    }

    /**
     * @param variable whose domain we are interested in
     * @return the domain of the specified variable
     * @throws java.util.NoSuchElementException if the problem does not contain the variable
     */
    @SuppressWarnings("unchecked")
    public <T> Domain<T> getDomain(@NonNull Variable<T> variable) {
        return (Domain<T>) Optional.ofNullable(variableDomains.get(variable)).orElseThrow();
    }

    /**
     * Check whether the specified variable is allowed to take the specified value
     *
     * @param variable the variable of interest
     * @param value is this value allowed for the variable?
     * @return true if the problem contains the variable and the domain of the variable contains the value
     */
    public boolean isAllowedValue(@NonNull Variable<?> variable, @NonNull Object value) {
        return findDomain(variable)
                .map(domain -> domain.contains(value))
                .orElse(false);
    }

    /**
     * Calculates the size of the search space as the product of the sizes of all of the variable domains.
     *
     * @return the size of the search space
     */
    public BigInteger getSearchSpace() {
        return getVariableDomains().values().stream().map(Domain::size).map(BigInteger::valueOf).reduce(BigInteger.ONE, BigInteger::multiply);
    }

    /**
     * When there are N-ary constraints that can't be recreated as binary constraints
     * then we don't want to split up the constraint during cycle cutset conditioning.
     * The unsplittable constraints should belong entirely in the cycle cutset.
     *
     * @return the set of variables which should not be included in a tree during cycle
     * cutset conditioning.
     */
    @NonNull
    public Set<Variable<?>> getUnsplittableVariables() {
        return getConstraints().stream()
                .filter(c -> c instanceof NaryConstraint)
                .filter(c -> !(c instanceof BinaryDecomposable bd) || !bd.hasBinaryDecomposition())
                .map(c -> (NaryConstraint) c)
                .flatMap(c -> c.getVariables().stream())
                .collect(Collectors.toSet());
    }

    /**
     * Decomposes the current problem into independent sub-problems if it has more than one
     * connected component. Returns {@link Optional#empty()} when the problem is fully connected,
     * avoiding the cost of reconstructing a CSP that is equivalent to this one.
     * <p>
     * Equivalent to {@link #decomposeSubproblems(Predicate)} with a predicate accepting every
     * variable, but uses {@link #getNeighbours()}'s cached adjacency directly rather than
     * recomputing it fresh -- this overload is called by
     * {@link io.github.rcrida.jcsp.solver.IndependentSubproblemSolver} for every distinct CSP the
     * satisfaction chain's search encounters, so it keeps the original,
     * already-cached fast path rather than paying {@link #computeRestrictedNeighbours}'s fresh scan
     * cost on a hot path.
     *
     * @return the set of independent sub-problems, or empty if the problem cannot be decomposed
     */
    @NonNull
    public Optional<Set<ConstraintSatisfactionProblem>> decomposeSubproblems() {
        if (constraintGraph.isConnected()) return Optional.empty();
        val neighbours = getNeighbours();
        return decomposeSubproblems(neighbours.keySet(), neighbours);
    }

    /**
     * Generalises {@link #decomposeSubproblems()}: two variables are only connected when
     * {@code countsForConnectivity} accepts both of them <em>and</em> some constraint references
     * both -- a constraint touching one counted variable alongside any number of variables
     * {@code countsForConnectivity} rejects contributes no edge, so a rejected variable (e.g. one
     * already resolved to a singleton) never bridges two otherwise-independent counted variables
     * into a single component the way it would under {@link #getNeighbours()}'s whole-graph
     * adjacency. Added for {@link BisectionConditioningSolver}, whose
     * residual CSP is typically dominated by already-singleton discrete variables threading through
     * every constraint -- decomposing via the unrestricted overload would rarely find more than one
     * component there, even when the still-open continuous variables are themselves only weakly,
     * independently coupled.
     * <p>
     * Every rejected variable actually referenced by a component's own constraints (e.g. an
     * already-singleton variable a {@code sumConstraint} needs alongside a counted one) is still
     * included in that component's sub-CSP -- only <em>connectivity</em> is restricted, not which
     * variables/constraints end up in the resulting sub-CSPs.
     */
    @NonNull
    public Optional<Set<ConstraintSatisfactionProblem>> decomposeSubproblems(@NonNull Predicate<Variable<?>> countsForConnectivity) {
        val connectedVariables = getVariableDomains().keySet().stream()
                .filter(countsForConnectivity)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return decomposeSubproblems(connectedVariables, computeRestrictedNeighbours(connectedVariables));
    }

    @NonNull
    private Optional<Set<ConstraintSatisfactionProblem>> decomposeSubproblems(
            @NonNull Set<Variable<?>> allVariables, @NonNull Map<Variable<?>, Set<Variable<?>>> neighbours) {
        if (allVariables.isEmpty()) return Optional.empty();

        // First pass: cheap BFS to detect whether more than one component exists.
        // Avoids the expensive constraint-filtering reconstruction for single-component problems.
        val visited = new HashSet<Variable<?>>();
        val checkQueue = new ArrayDeque<Variable<?>>();
        val first = allVariables.iterator().next();
        checkQueue.add(first);
        visited.add(first);
        while (!checkQueue.isEmpty()) {
            val v = checkQueue.poll();
            for (val neighbour : neighbours.get(v)) {
                if (visited.add(neighbour)) checkQueue.add(neighbour);
            }
        }
        if (visited.size() == allVariables.size()) return Optional.empty();

        // Second pass: build sub-CSPs for each component. componentConstraints/componentVariables
        // are accumulated in plain collections first (rather than incrementally building a
        // ConstraintSatisfactionProblemBuilder as variables are polled) so that every variable any
        // component constraint actually references -- including one countsForConnectivity rejected,
        // for the predicate overload -- can be folded in with one final pass, after the component's
        // full constraint set is already known.
        val unassignedVariables = new HashSet<>(allVariables);
        val subproblems = new LinkedHashSet<ConstraintSatisfactionProblem>();
        while (!unassignedVariables.isEmpty()) {
            val componentConstraints = new LinkedHashSet<Constraint>();
            val componentVariables = new HashSet<Variable<?>>();
            val queue = new ArrayDeque<Variable<?>>();
            addUnassignedVariable(queue, unassignedVariables.iterator().next(), unassignedVariables);
            while (!queue.isEmpty()) {
                val variable = queue.poll();
                componentVariables.add(variable);
                // The index can over-approximate nogoods, hence the filter.
                getConstraintsTouching(variable).stream()
                        .filter(c -> c.getVariables().contains(variable))
                        .forEach(componentConstraints::add);
                neighbours.get(variable).stream()
                        .filter(unassignedVariables::contains)
                        .forEach(neighbour -> addUnassignedVariable(queue, neighbour, unassignedVariables));
            }
            componentConstraints.forEach(c -> componentVariables.addAll(c.getVariables()));
            val subCsp = ConstraintSatisfactionProblem.builder().variableFactory(variableDomains.continuing(variableFactory).fork());
            componentVariables.forEach(v -> subCsp.variableDomainEntry(v, getDomain(v)));
            subCsp.constraints(componentConstraints);
            subproblems.add(subCsp.build());
        }
        return Optional.of(subproblems);
    }

    /**
     * The {@code countsForConnectivity}-restricted analogue of {@link ConstraintGraph}'s own
     * {@code computeNeighbours}: an edge between two variables in {@code connectedVariables} exists
     * only when some constraint's own variable set contains both of them, ignoring any other
     * variable that constraint also touches. Unlike {@link #getNeighbours()}, not cached -- only
     * called from the predicate overload above, which {@link
     * BisectionConditioningSolver} invokes at most once per
     * discrete-complete branch-and-bound leaf, not once per search node the way the cached,
     * unrestricted adjacency is.
     * <p>
     * Held in full only while the whole thing needs no more than {@link
     * ConstraintGraph#EAGER_NEIGHBOUR_BUDGET} entries; past it, a variable with over {@link
     * ConstraintGraph#LAZY_NEIGHBOUR_THRESHOLD} of them gets a {@link LazyNeighbours} instead, as
     * {@link ConstraintGraph} does, because a constraint over {@code k} counted variables costs
     * {@code k²} entries.
     */
    @NonNull
    private Map<Variable<?>, Set<Variable<?>>> computeRestrictedNeighbours(@NonNull Set<Variable<?>> connectedVariables) {
        return computeRestrictedNeighbours(connectedVariables,
                ConstraintGraph.EAGER_NEIGHBOUR_BUDGET, ConstraintGraph.LAZY_NEIGHBOUR_THRESHOLD);
    }

    @NonNull
    Map<Variable<?>, Set<Variable<?>>> computeRestrictedNeighbours(@NonNull Set<Variable<?>> connectedVariables,
                                                                   long eagerBudget, int lazyThreshold) {
        val scopesByVariable = new HashMap<Variable<?>, List<Set<Variable<?>>>>();
        connectedVariables.forEach(v -> scopesByVariable.put(v, new ArrayList<>()));
        for (Constraint c : getConstraints()) {
            val touching = c.getVariables().stream()
                    .filter(connectedVariables::contains)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            if (touching.size() < 2) continue;
            for (Variable<?> a : touching) {
                scopesByVariable.get(a).add(touching);
            }
        }
        long totalNeighbours = 0;
        for (List<Set<Variable<?>>> scopes : scopesByVariable.values()) {
            totalNeighbours += LazyNeighbours.upperBound(scopes);
        }
        boolean allEager = totalNeighbours <= eagerBudget;
        val result = new HashMap<Variable<?>, Set<Variable<?>>>();
        scopesByVariable.forEach((variable, scopes) -> result.put(variable,
                allEager || LazyNeighbours.upperBound(scopes) <= lazyThreshold
                        ? LazyNeighbours.build(variable, scopes, true)
                        : new LazyNeighbours(variable, scopes, true)));
        return result;
    }

    private void addUnassignedVariable(@NonNull Queue<Variable<?>> queue, @NonNull Variable<?> variable, @NonNull Set<Variable<?>> unassignedVariables) {
        queue.add(variable);
        unassignedVariables.remove(variable);
    }

    /**
     * Extract a subset of the current problem that contains only the variables accepted by the
     * specified predicate. This is used by cycle-cutset conditioning to separate the cycle-cutset
     * from the remaining tree.
     *
     * @param variablePredicate determines which variables to include in the sub-problem
     * @return a sub-problem with a reduced set of variables
     */
    public ConstraintSatisfactionProblem withVariableSubset(@NonNull Predicate<Variable<?>> variablePredicate) {
        val variableDomainSubset = getVariableDomains().entrySet().stream()
                .filter(e -> variablePredicate.test(e.getKey()))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        val allConstraints = new HashSet<>(getConstraints());
        // include inferred binary constraints for when multi-variable constraints are split between subsets to capture the constraints
        // within the subset
        allConstraints.addAll(getAllBinaryConstraints());
        val constraintSubset = allConstraints.stream()
                .filter(constraint -> constraint.getVariables().stream()
                        .allMatch(variableDomainSubset::containsKey))
                .toList();
        return toBuilder()
                .clearVariableDomains()
                .variableDomains(variableDomainSubset)
                .clearConstraints()
                .constraints(constraintSubset)
                .build();
    }

    public static class ConstraintSatisfactionProblemBuilder {
        // Lombok's generated variableFactory(...) setter replaces this, and build() hands it to the problem.
        private Variable.Factory variableFactory = new Variable.Factory();
        private int atLeastNChainCount = 0;

        /**
         * Adds a single nogood, replacing {@code @Singular}'s generated equivalent (removed so that
         * {@link #withNogoods} can hand a {@link NogoodStore}-cached snapshot straight through
         * without the builder silently copying it again — see that method's javadoc). Only used for
         * small-scale/test construction, never the per-node search hot path, so accumulating via a
         * fresh {@link HashSet} on each call is fine.
         */
        public ConstraintSatisfactionProblemBuilder nogood(@NonNull NogoodConstraint nogood) {
            if (this.nogoods == null) {
                this.nogoods = Set.of(nogood);
            } else {
                val combined = new LinkedHashSet<>(this.nogoods);
                combined.add(nogood);
                this.nogoods = Collections.unmodifiableSet(combined);
            }
            return this;
        }

        /**
         * Issues a variable named {@code name} from this builder's own {@link Variable.Factory} and
         * registers {@code domain} for it. A name this builder has already issued is rejected.
         */
        public <T> Variable<T> createVariable(@NonNull String name, @NonNull Domain<T> domain) {
            final var variable = variableFactory.<T>create(name);
            variableDomain(variable, domain);
            return variable;
        }

        @SuppressWarnings("unchecked")
        public <T> Variable<T>[] create1dVariableArray(@NonNull String[] labels, @NonNull String namePrefix, @NonNull Domain<T> domain) {
            final var variables = new Variable[labels.length];
            for (int i = 0; i < labels.length; i++) {
                variables[i] = createVariable(String.format("%s%s", namePrefix, labels[i]), domain);
            }
            return variables;
        }

        @SuppressWarnings("unchecked")
        public <T> Variable<T>[][] create2dVariableArray(@NonNull String[] rows, @NonNull String[] columns, @NonNull String namePrefix, @NonNull Domain<T> domain) {
            final var variables = new Variable[rows.length][columns.length];
            for (int i = 0; i < rows.length; i++) {
                for (int j = 0; j < columns.length; j++) {
                    variables[i][j] = createVariable(String.format("%s%s%s", namePrefix, rows[i], columns[j]), domain);
                }
            }
            return variables;
        }

        /**
         * Register a variable with its domain, enforcing that the domain value type matches the variable type.
         *
         * @param variable the variable to register
         * @param domain the domain of allowed values for the variable
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder variableDomain(@NonNull Variable<T> variable, @NonNull Domain<T> domain) {
            return this.variableDomainEntry(variable, domain);
        }

        /**
         * Create a unary constraint that constrains the specified variable to the specified value.
         *
         * @param variable to be constrained
         * @param value the value the variable must take
         * @return the builder
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder equalsConstraint(@NonNull Variable<T> variable, @NonNull T value) {
            return this.constraint(UnaryComparatorConstraint.of(variable, Operator.EQ, value));
        }

        /**
         * Create a binary constraint that constraints two specified variables to have the same value.
         *
         * @param left first variable of the pair
         * @param right second variable of the pair
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder equalsConstraint(@NonNull Variable<T> left, @NonNull Variable<T> right) {
            return this.constraint(BinaryEqualsConstraint.of(left, right));
        }

        /**
         * Create a unary constraint that constrains the specified variable to not take a specified value.
         *
         * @param variable to be constrained
         * @param value the value the variable must not take
         * @return the builder
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder notEqualsConstraint(@NonNull Variable<T> variable, @NonNull T value) {
            return this.constraint(UnaryComparatorConstraint.of(variable, Operator.NEQ, value));
        }

        /**
         * Create a unary constraint that evaluates a typed predicate against the value of a single variable.
         *
         * @param variable the variable to be constrained
         * @param predicate determines whether the variable's value satisfies the constraint
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder predicateConstraint(@NonNull Variable<T> variable, @NonNull Predicate<T> predicate) {
            return this.constraint(UnaryPredicateConstraint.of(variable, predicate));
        }

        /**
         * Create a unary comparator constraint: {@code variable <op> value}.
         * Works with any {@link Number} type that implements {@link Comparable}.
         *
         * @param variable the number variable to constrain
         * @param operator the comparison operator (e.g. {@link Operator#GEQ}, {@link Operator#LT})
         * @param value    the fixed value to compare against
         * @return the builder
         */
        public <N extends Number & Comparable<N>> ConstraintSatisfactionProblemBuilder comparatorConstraint(
                @NonNull Variable<N> variable, @NonNull Operator operator, @NonNull N value) {
            return this.constraint(UnaryComparatorConstraint.of(variable, operator, value));
        }

        /**
         * Create a binary constraint that compares two variables of the same type: {@code left <op> right}.
         * Works with any {@link Comparable} type.
         * <p>
         * {@link Operator#NEQ} is not accepted -- use {@link #notEqualsConstraint(Variable, Variable)},
         * which builds the dedicated disequality constraint. See
         * {@link BinaryComparatorConstraint#of} for why.
         *
         * @param left     the left variable
         * @param operator the comparison operator (e.g. {@link Operator#LEQ}, {@link Operator#GT})
         * @param right    the right variable
         * @return the builder
         * @throws IllegalArgumentException for {@link Operator#NEQ}
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder comparatorConstraint(
                @NonNull Variable<T> left, @NonNull Operator operator, @NonNull Variable<T> right) {
            return this.constraint(BinaryComparatorConstraint.of(left, operator, right));
        }

        /**
         * Create an AllDiff constraint on the specified set of variables, all sharing the same value type.
         *
         * @param variables to be constrained
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder allDiffConstraint(@NonNull Set<Variable<T>> variables) {
            return this.constraint(AllDiffConstraint.<T>builder().variables(variables).build());
        }

        /**
         * Create an AllEqual constraint on the specified set of variables, all sharing the same value type.
         *
         * @param variables to be constrained
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder allEqualConstraint(@NonNull Set<Variable<T>> variables) {
            return this.constraint(AllEqualConstraint.<T>builder().variables(variables).build());
        }

        /**
         * Requires every pair of equal-length {@code vectors} to differ in at least one position
         * (XCSP3's multi-list {@code allDifferent}, "distinct vectors").
         *
         * @param vectors equal-length lists of variables, all sharing the same value type
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder distinctVectorsConstraint(@NonNull List<List<Variable<T>>> vectors) {
            return this.constraint(DistinctVectorsConstraint.of(vectors));
        }

        /**
         * Constrain a set of boolean variables so that at most one is {@code true}.
         * Implemented as pairwise binary constraints — each pair cannot both be {@code true}.
         * Suitable for use with {@link io.github.rcrida.jcsp.domains.BooleanDomain}.
         *
         * @param variables the boolean variables to constrain
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder atMostOneConstraint(@NonNull Set<Variable<Boolean>> variables) {
            return this.constraint(AtMostOneConstraint.builder().variables(variables).build());
        }

        /**
         * Create a cumulative scheduling constraint: at every point in time, the sum of resources
         * consumed by concurrently executing tasks must not exceed {@code limit}.
         * Task {@code i} executes during {@code [starts[i], starts[i] + durations[i])}.
         * Equivalent to MiniZinc's {@code cumulative(start, duration, resource, limit)}.
         *
         * @param starts    start-time variables (one per task)
         * @param durations fixed task durations
         * @param resources fixed resource requirements per task
         * @param limit     maximum total resource usage at any instant
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder cumulativeConstraint(
                @NonNull List<Variable<Integer>> starts,
                @NonNull List<Integer> durations,
                @NonNull List<Integer> resources,
                int limit) {
            return this.constraint(CumulativeConstraint.of(starts, durations, resources, limit));
        }

        /**
         * Create a cumulative scheduling constraint with continuous ({@link io.github.rcrida.jcsp.domains.IntervalDomain})
         * start-time variables: at every point in time, the sum of resources consumed by concurrently
         * executing tasks must not exceed {@code limit}.
         * Task {@code i} executes during {@code [starts[i], starts[i] + durations[i])}.
         *
         * @param starts    continuous start-time variables (one per task)
         * @param durations fixed task durations
         * @param resources fixed resource requirements per task
         * @param limit     maximum total resource usage at any instant
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder cumulativeConstraint(
                @NonNull List<Variable<Double>> starts,
                @NonNull List<Double> durations,
                @NonNull List<Double> resources,
                double limit) {
            return this.constraint(CumulativeConstraint.of(starts, durations, resources, limit));
        }

        /**
         * Create a cumulative scheduling constraint whose durations and resource requirements are
         * themselves decision variables rather than fixed constants — the variable-size sibling of
         * {@link #cumulativeConstraint(List, List, List, int)} (a same-named overload isn't possible:
         * {@code List<Integer>} and {@code List<Variable<?>>} erase to the same raw {@code List}).
         * {@code limit} stays a fixed constant. See {@link CumulativeVariableConstraint}'s own
         * Javadoc for what this does and doesn't propagate.
         *
         * @param starts    start-time variables (one per task)
         * @param durations task duration variables
         * @param resources resource-requirement variables
         * @param limit     maximum total resource usage at any instant
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder cumulativeVariableConstraint(
                @NonNull List<Variable<?>> starts,
                @NonNull List<Variable<?>> durations,
                @NonNull List<Variable<?>> resources,
                double limit) {
            return this.constraint(CumulativeVariableConstraint.of(starts, durations, resources, limit));
        }

        /**
         * Create a unary-resource ("disjunctive") scheduling constraint: no two tasks may overlap.
         * Task {@code i} executes during {@code [starts[i], starts[i] + durations[i])}. Equivalent
         * to {@code cumulativeConstraint(starts, durations, resources, 1)} with every resource
         * requirement fixed to {@code 1}, but with strictly stronger (edge-finding) propagation —
         * see {@link DisjunctiveConstraint}'s own Javadoc.
         *
         * @param starts    start-time variables (one per task)
         * @param durations fixed task durations
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder disjunctiveConstraint(
                @NonNull List<Variable<Integer>> starts,
                @NonNull List<Integer> durations) {
            return this.constraint(DisjunctiveConstraint.of(starts, durations));
        }

        /**
         * Enforce that the integer successor variables form a single Hamiltonian circuit through
         * all {@code n} nodes. {@code successors.get(i)} represents node {@code i+1}; its value
         * {@code j ∈ {1..n}} means "the successor of node {@code i+1} is node {@code j}".
         * Equivalent to MiniZinc's {@code circuit(successors)}.
         *
         * @param successors ordered list of successor variables (one per node, 1-indexed values)
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder circuitConstraint(
                @NonNull List<Variable<Integer>> successors) {
            return this.constraint(CircuitConstraint.of(successors));
        }

        /**
         * Enforce that {@code successors} forms a single circuit through some of the nodes, with
         * every node left out pointing at itself. Same 1-indexed convention as
         * {@link #circuitConstraint}, but a value {@code i+1} at position {@code i} means node
         * {@code i+1} sits out rather than being forbidden. Equivalent to XCSP3's {@code circuit}
         * and Choco's {@code subCircuit}; prefer {@link #circuitConstraint} when every node must be
         * visited.
         *
         * @param successors ordered list of successor variables (one per node, 1-indexed values)
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder subCircuitConstraint(
                @NonNull List<Variable<Integer>> successors) {
            return this.constraint(SubCircuitConstraint.of(successors));
        }

        /**
         * Enforce that {@code n} axis-aligned rectangles do not overlap. Rectangle {@code i}
         * occupies {@code [xs[i], xs[i]+widths[i]) × [ys[i], ys[i]+heights[i])}. Origin
         * variables may be integer ({@link io.github.rcrida.jcsp.domains.IntRangeDomain}) or
         * continuous ({@link io.github.rcrida.jcsp.domains.IntervalDomain}).
         * Equivalent to MiniZinc's {@code diffn(x, y, dx, dy)}.
         *
         * @param xs      x-origin variables (one per rectangle)
         * @param ys      y-origin variables (one per rectangle)
         * @param widths  fixed rectangle widths
         * @param heights fixed rectangle heights
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder diffnConstraint(
                @NonNull List<Variable<? extends Number>> xs,
                @NonNull List<Variable<? extends Number>> ys,
                @NonNull List<Double> widths,
                @NonNull List<Double> heights) {
            return this.constraint(DiffnConstraint.of(xs, ys, widths, heights));
        }

        /**
         * As {@link #diffnConstraint(List, List, List, List)}, but widths/heights are themselves
         * decision variables rather than fixed constants (e.g. a rotation choice between two fixed
         * orientations) -- see {@link DiffnVariableConstraint} for the propagation this loses
         * relative to the fixed-size form. A same-named {@code diffnConstraint} overload isn't
         * possible here: {@code List<Double>} and {@code List<Variable<? extends Number>>} both
         * erase to raw {@code List}, so the two would collide (JLS 8.4.2) -- the same reason
         * {@code linearBooleanConstraint} needed a distinct name rather than overloading {@code
         * linearConstraint}.
         *
         * @param xs      x-origin variables (one per rectangle)
         * @param ys      y-origin variables (one per rectangle)
         * @param widths  rectangle width variables
         * @param heights rectangle height variables
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder diffnVariableConstraint(
                @NonNull List<Variable<? extends Number>> xs,
                @NonNull List<Variable<? extends Number>> ys,
                @NonNull List<Variable<? extends Number>> widths,
                @NonNull List<Variable<? extends Number>> heights) {
            return this.constraint(DiffnVariableConstraint.of(xs, ys, widths, heights));
        }

        /**
         * Enforce that the sequence of values assigned to {@code sequence} is a word accepted
         * by {@code automaton}. Uses forward-backward DP propagation to prune values not on
         * any accepting path. Equivalent to MiniZinc's {@code regular(sequence, automaton)}.
         *
         * @param sequence  ordered list of variables forming the word
         * @param automaton the finite automaton defining the accepted language
         * @param <T>       the value type shared by the sequence variables and automaton alphabet
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder regularConstraint(
                @NonNull List<Variable<T>> sequence,
                @NonNull Automaton<T> automaton) {
            return this.constraint(RegularConstraint.of(sequence, automaton));
        }

        /**
         * Create a binary boolean connective constraint: {@code left <op> right}, where
         * {@code op} is one of {@link LogicOperator}: AND, OR, XOR, NAND, NOR, XNOR.
         * Suitable for use with {@link io.github.rcrida.jcsp.domains.BooleanDomain}.
         *
         * @param left     the left boolean variable
         * @param operator the boolean connective to apply
         * @param right    the right boolean variable
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder logicConstraint(@NonNull Variable<Boolean> left,
                                                                    @NonNull LogicOperator operator,
                                                                    @NonNull Variable<Boolean> right) {
            return this.constraint(BinaryLogicConstraint.of(left, operator, right));
        }

        /**
         * Constrain a set of boolean variables so that at most {@code n} are {@code true}.
         * For N=1, prefer {@link #atMostOneConstraint(Set)}, which provides an AC3-compatible
         * binary decomposition. Suitable for use with {@link io.github.rcrida.jcsp.domains.BooleanDomain}.
         *
         * @param variables the boolean variables to constrain
         * @param n         the maximum number of variables that may be {@code true}
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder atMostNConstraint(@NonNull Set<Variable<Boolean>> variables, int n) {
            return this.constraint(AtMostNConstraint.builder().variables(variables).n(n).build());
        }

        /**
         * Constrain a set of boolean variables so that at least {@code n} are {@code true}.
         * For partial assignments the constraint is satisfied as long as reaching {@code n} true
         * values is still possible; it only fails when all variables are assigned and fewer than
         * {@code n} are {@code true}. Suitable for use with {@link io.github.rcrida.jcsp.domains.BooleanDomain}.
         *
         * <p><b>Solver recommendation:</b> preferred for local search via {@link LocalSolver}, where
         * it participates directly in conflict detection and value weighting without the overhead of
         * auxiliary variables. For backtracking search via {@link io.github.rcrida.jcsp.solver.Solver.Factory},
         * consider {@link #atLeastNConstraintWithCounting(Set, int)} to enable AC3 and node consistency
         * propagation through a carry-chain.
         *
         * @param variables the boolean variables to constrain
         * @param n         the minimum number of variables that must be {@code true}
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder atLeastNConstraint(@NonNull Set<Variable<Boolean>> variables, int n) {
            return this.constraint(AtLeastNConstraint.builder().variables(variables).n(n).build());
        }

        /**
         * Constrain a set of boolean variables so that exactly one is {@code true}.
         * Implemented as pairwise binary constraints — each pair cannot both be {@code true},
         * and an overall constraint when all variables are assigned that exactly one is {@code true}.
         * Suitable for use with {@link io.github.rcrida.jcsp.domains.BooleanDomain}.
         *
         * @param variables the boolean variables to constrain
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder exactlyOneConstraint(@NonNull Set<Variable<Boolean>> variables) {
            if (variables.size() == 1) {
                return this.constraint(UnaryComparatorConstraint.of(variables.iterator().next(), Operator.EQ, true));
            }
            return this.constraint(ExactlyOneConstraint.builder().variables(variables).build());
        }

        /**
         * Create a binary constraint that a pair of variables cannot take the same value.
         *
         * @param left first variable of the pair
         * @param right second variable of the pair
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder notEqualsConstraint(@NonNull Variable<T> left, @NonNull Variable<T> right) {
            return this.constraint(BinaryNotEqualsConstraint.of(left, right));
        }

        /**
         * Create a binary constraint over set variables: {@code left ⊆ right}.
         *
         * @param left the variable required to be a subset of {@code right}
         * @param right the variable required to be a superset of {@code left}
         * @return the builder
         */
        public <E> ConstraintSatisfactionProblemBuilder subsetConstraint(@NonNull Variable<Set<E>> left, @NonNull Variable<Set<E>> right) {
            return this.constraint(SubsetConstraint.of(left, right));
        }

        /**
         * Create a binary constraint over set variables: {@code left ∩ right = ∅}.
         *
         * @param left first set variable of the pair
         * @param right second set variable of the pair
         * @return the builder
         */
        public <E> ConstraintSatisfactionProblemBuilder disjointConstraint(@NonNull Variable<Set<E>> left, @NonNull Variable<Set<E>> right) {
            return this.constraint(DisjointConstraint.of(left, right));
        }

        /**
         * Create a binary constraint over set variables: {@code |left ∩ right| op bound}. E.g. CSPLib's
         * Social Golfers "no two groups share more than one player across weeks" is {@code
         * intersectionCardinalityConstraint(groupA, groupB, Operator.LEQ, 1)} between every pair of
         * groups drawn from different weeks.
         *
         * @param left first set variable of the pair
         * @param right second set variable of the pair
         * @param operator comparison applied to the intersection's size
         * @param bound the value the intersection's size is compared against
         * @return the builder
         */
        public <E> ConstraintSatisfactionProblemBuilder intersectionCardinalityConstraint(
                @NonNull Variable<Set<E>> left, @NonNull Variable<Set<E>> right, @NonNull Operator operator, int bound) {
            return this.constraint(IntersectionCardinalityConstraint.of(left, right, operator, bound));
        }

        /**
         * Create an n-ary constraint over set variables requiring {@code parts} to partition
         * {@code universe}: every element of {@code universe} belongs to exactly one of
         * {@code parts}. {@code universe} is fixed data, not a variable. Equivalent to MiniZinc's
         * {@code partition_set(parts, universe)} constraint.
         *
         * @param parts the set variables that must jointly partition {@code universe}
         * @param universe the fixed set every part's elements are drawn from and must cover
         * @return the builder
         */
        public <E> ConstraintSatisfactionProblemBuilder partitionConstraint(
                @NonNull Set<Variable<Set<E>>> parts, @NonNull Set<E> universe) {
            return this.constraint(PartitionConstraint.of(parts, universe));
        }

        /**
         * Create a unary constraint over a set variable: {@code element ∈ variable}. Primarily
         * useful reified ({@code reifyConstraint(indicator, setMembershipConstraint(...))}) to
         * obtain a genuine boolean membership indicator for a set variable — something {@link
         * #subsetConstraint}/{@link #disjointConstraint} alone can't provide, since they only ever
         * force hard, unconditional membership/exclusion.
         *
         * @param variable the set variable to test
         * @param element the element whose membership is being constrained
         * @return the builder
         */
        public <E> ConstraintSatisfactionProblemBuilder setMembershipConstraint(
                @NonNull Variable<Set<E>> variable, @NonNull E element) {
            return this.constraint(SetMembershipConstraint.of(variable, element));
        }

        /**
         * Constrain a sequence of variables to be non-decreasing: {@code vars[0] <= vars[1] <= ... <= vars[n-1]}.
         * Equivalent to MiniZinc's {@code increasing(vars)}.
         *
         * @param variables ordered list of variables to constrain
         * @return the builder
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder increasingConstraint(@NonNull List<Variable<T>> variables) {
            return this.constraint(IncreasingConstraint.of(variables));
        }

        /**
         * Constrain a sequence of variables to be non-increasing: {@code vars[0] >= vars[1] >= ... >= vars[n-1]}.
         * Equivalent to MiniZinc's {@code decreasing(vars)}.
         *
         * @param variables ordered list of variables to constrain
         * @return the builder
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder decreasingConstraint(@NonNull List<Variable<T>> variables) {
            return this.constraint(DecreasingConstraint.of(variables));
        }

        /**
         * Constrain a sequence of variables by a single ordering operator applied between every
         * consecutive pair: {@code vars[0] <op> vars[1] <op> ... <op> vars[n-1]}. Prefer {@link
         * #increasingConstraint}/{@link #decreasingConstraint} directly for the common {@code
         * LEQ}/{@code GEQ} cases; this overload is for an operator chosen at runtime, or a strict
         * ({@link Operator#LT}/{@link Operator#GT}) chain.
         *
         * @param variables ordered list of variables to constrain
         * @param operator  one of {@link Operator#LT}, {@link Operator#LEQ}, {@link Operator#GEQ}, {@link Operator#GT}
         * @return the builder
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder orderedConstraint(@NonNull List<Variable<T>> variables, @NonNull Operator operator) {
            return this.constraint(OrderedConstraint.of(variables, operator));
        }

        /**
         * Constrain two equal-length sequences of variables to be lexicographically ordered:
         * {@code left <op> right}. Use {@link Operator#LT} for strict lex-less,
         * {@link Operator#LEQ} for lex-less-or-equal. Equivalent to MiniZinc's
         * {@code lex_less(left, right)} and {@code lex_lesseq(left, right)}.
         *
         * @param left     the left sequence
         * @param operator the comparison operator (typically {@link Operator#LT} or {@link Operator#LEQ})
         * @param right    the right sequence; must be the same length as left
         * @return the builder
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder lexConstraint(
                @NonNull List<Variable<T>> left, @NonNull Operator operator, @NonNull List<Variable<T>> right) {
            return this.constraint(LexConstraint.of(left, operator, right));
        }

        /**
         * Create a lexicographic order over a whole chain of rows at once: {@code rows[0] <op> rows[1]
         * <op> ... <op> rows[m-1]}, propagated together rather than as {@code m - 1} independent
         * pairs. Satisfied exactly when every consecutive pair is.
         *
         * @param rows     the rows, all the same length, at least two
         * @param operator one of {@link Operator#LT}, {@link Operator#LEQ}, {@link Operator#GT} or
         *                 {@link Operator#GEQ}
         * @return the builder
         */
        public <T extends Comparable<T>> ConstraintSatisfactionProblemBuilder lexChainConstraint(
                @NonNull List<List<Variable<T>>> rows, @NonNull Operator operator) {
            return this.constraint(LexChainConstraint.of(rows, operator));
        }

        /**
         * Create a sequence of binary not-equals constraints to ensure that each variable in the specified list
         * cannot take the same value as its neighbours in the list.
         *
         * @param variables a list of variables, neighbours in the list cannot have the same value
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder notEqualsChainConstraint(@NonNull List<Variable<T>> variables) {
            assert variables.size() > 1;
            val firstIter = variables.iterator();
            val secondIter = variables.iterator();
            secondIter.next();
            while (secondIter.hasNext()) {
                this.constraint(BinaryNotEqualsConstraint.of(firstIter.next(), secondIter.next()));
            }
            return this;
        }

        /**
         * Create a binary constraint on numerical variables. A specified offset is applied to the first variable and the result
         * is compared using the specified operator to the value of the second variable.
         *
         * @param left the first variable
         * @param offset numerical offset, same type as variable domain, can be positive or negative, will be added
         * @param operator the type of comparison to perform, eg ==, !=, &lt;, &lt;=, &gt;=, &gt;
         * @param right the second variable
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder offsetConstraint(@NonNull Variable<N> left, @NonNull N offset, @NonNull Operator operator, @NonNull Variable<N> right) {
            return this.constraint(BinaryOffsetConstraint.of(left, offset, operator, right));
        }

        /**
         * Create a binary constraint on numerical variables enforcing {@code |left - right| op bound}.
         * <p>
         * Supports {@link io.github.rcrida.jcsp.domains.IntervalDomain} variables via interval-arithmetic
         * bounds propagation. {@link Operator#LEQ}/{@link Operator#LT} clips both domains symmetrically;
         * {@link Operator#EQ} adds infeasibility detection; {@link Operator#GEQ}/{@link Operator#GT}
         * detects infeasibility only.
         *
         * @param left     the first variable
         * @param right    the second variable
         * @param operator the comparison operator applied to the absolute difference
         * @param bound    the right-hand side of the comparison, same numeric type as the variables
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder absoluteDifferenceConstraint(@NonNull Variable<N> left, @NonNull Variable<N> right, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(AbsoluteDifferenceConstraint.of(left, right, operator, bound));
        }

        /**
         * Create a binary constraint on numerical variables enforcing {@code |left - right| op target},
         * where the right-hand side is itself a variable rather than a fixed bound.
         *
         * @param left     the first variable
         * @param right    the second variable
         * @param operator the comparison operator applied to the absolute difference
         * @param target   the variable to compare the absolute difference against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder absoluteDifferenceConstraint(@NonNull Variable<N> left, @NonNull Variable<N> right, @NonNull Operator operator, @NonNull Variable<N> target) {
            return this.constraint(AbsoluteDifferenceVariableConstraint.of(left, right, operator, target));
        }

        /**
         * Create a binary array-element constraint: {@code result = array[index]}.
         * The index variable is 1-based. Out-of-bounds indices violate the constraint.
         * Equivalent to MiniZinc's {@code element(index, array, result)} constraint.
         *
         * @param index  variable holding the 1-based array index
         * @param result variable constrained to equal {@code array[index]}
         * @param array  fixed array of values
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder elementConstraint(@NonNull Variable<Integer> index, @NonNull Variable<T> result, @NonNull List<T> array) {
            return this.constraint(BinaryElementConstraint.of(index, result, array));
        }

        /**
         * Create an element constraint over a list of variables: {@code result = vars[index]}.
         * The index variable is 1-based. Out-of-bounds indices violate the constraint.
         * Equivalent to MiniZinc's {@code element(index, vars, result)} constraint when {@code vars}
         * is an array of decision variables rather than fixed values.
         *
         * @param index  variable holding the 1-based array index
         * @param result variable constrained to equal {@code vars[index-1]}
         * @param vars   list of variables to select from
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder elementVariableConstraint(@NonNull Variable<Integer> index, @NonNull Variable<T> result, @NonNull List<Variable<T>> vars) {
            return this.constraint(NaryElementConstraint.of(index, result, vars));
        }

        /**
         * Create a constraint that compares the sum of a set of numeric variables to a fixed bound:
         * {@code v1 + v2 + ... + vn <op> bound}.
         *
         * @param variables the numeric variables to sum
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param bound     the value to compare the sum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder sumConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(SumBoundConstraint.of(variables, operator, bound));
        }

        /**
         * Create a constraint that compares the sum of a set of numeric variables to a variable
         * target, rather than a fixed bound: {@code v1 + v2 + ... + vn <op> target}.
         *
         * @param variables the numeric variables to sum
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param target    the variable to compare the sum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder sumConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull Variable<N> target) {
            return this.constraint(SumVariableConstraint.of(variables, operator, target));
        }

        /**
         * Create a constraint that compares the maximum of a set of numeric variables to a fixed bound:
         * {@code max(v1, v2, ..., vn) op bound}.
         *
         * @param variables the numeric variables to take the maximum over
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param bound     the value to compare the maximum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder maxConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(MaxConstraint.of(variables, operator, bound));
        }

        /**
         * Create a constraint that compares the maximum of a set of numeric variables to a variable
         * target, rather than a fixed bound: {@code max(v1, v2, ..., vn) op target}.
         *
         * @param variables the numeric variables to take the maximum over
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param target    the variable to compare the maximum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder maxConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull Variable<N> target) {
            return this.constraint(MaxVariableConstraint.of(variables, operator, target));
        }

        /**
         * Create a constraint that compares the minimum of a set of numeric variables to a fixed bound:
         * {@code min(v1, v2, ..., vn) op bound}.
         *
         * @param variables the numeric variables to take the minimum over
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#GEQ})
         * @param bound     the value to compare the minimum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder minConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(MinConstraint.of(variables, operator, bound));
        }

        /**
         * Create a constraint that compares the minimum of a set of numeric variables to a variable
         * target, rather than a fixed bound: {@code min(v1, v2, ..., vn) op target}.
         *
         * @param variables the numeric variables to take the minimum over
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#GEQ})
         * @param target    the variable to compare the minimum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder minConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull Variable<N> target) {
            return this.constraint(MinVariableConstraint.of(variables, operator, target));
        }

        /**
         * Create a constraint that compares the product of a set of numeric variables to a fixed bound:
         * {@code v1 * v2 * ... * vn op bound}.
         * <p>
         * Propagation narrows domains for EQ, LEQ, and GEQ operators when all domains have strictly
         * positive minimums. Non-positive domains (including zero) receive no narrowing.
         *
         * @param variables the numeric variables to multiply
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param bound     the value to compare the product against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder productConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(ProductConstraint.of(variables, operator, bound));
        }

        /**
         * As {@link #productConstraint(Set, Operator, Number)}, but the bound is itself a variable
         * rather than a fixed value: {@code v1 * v2 * ... * vn op target}. Same overload shape as
         * {@link #maxConstraint(Set, Operator, Number)}/{@link #maxConstraint(Set, Operator, Variable)}
         * -- {@code N} and {@code Variable<N>} erase to different raw types ({@code Number} vs.
         * {@code Variable}), so no distinct name is needed the way {@code Map}-valued overloads
         * elsewhere in this class require.
         *
         * @param variables the numeric variables to multiply
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param target    the variable to compare the product against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder productConstraint(@NonNull Set<Variable<N>> variables, @NonNull Operator operator, @NonNull Variable<N> target) {
            return this.constraint(ProductVariableConstraint.of(variables, operator, target));
        }

        /**
         * Create a binary constraint enforcing {@code dividend / divisor op bound} (real-valued division).
         * <p>
         * Propagation narrows domains for EQ, LEQ, and GEQ operators when both domains have strictly
         * positive minimums. Non-positive domains (including zero) receive no narrowing.
         *
         * @param dividend the variable in the numerator
         * @param divisor  the variable in the denominator (must not include zero)
         * @param operator the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param bound    the value to compare the quotient against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder divisionConstraint(@NonNull Variable<N> dividend, @NonNull Variable<N> divisor, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(DivisionConstraint.of(dividend, divisor, operator, bound));
        }

        /**
         * Create a weighted-sum (linear) constraint: {@code a1*v1 + a2*v2 + ... <op> bound}.
         * Coefficients and variables are supplied as a map. Equivalent to MiniZinc's
         * {@code linear(coefficients, variables, bound)} constraint.
         *
         * @param coefficients map from variable to its numeric coefficient
         * @param operator     the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param bound        the value to compare the weighted sum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder linearConstraint(@NonNull Map<Variable<N>, N> coefficients, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(LinearBoundConstraint.of(coefficients, operator, bound));
        }

        /**
         * Create a weighted-sum (linear) constraint compared to a variable target, rather than a
         * fixed bound: {@code a1*v1 + a2*v2 + ... <op> target}.
         *
         * @param coefficients map from variable to its numeric coefficient
         * @param operator     the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param target       the variable to compare the weighted sum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder linearConstraint(@NonNull Map<Variable<N>, N> coefficients, @NonNull Operator operator, @NonNull Variable<N> target) {
            return this.constraint(LinearVariableConstraint.of(coefficients, operator, target));
        }

        /**
         * Create a weighted-sum (linear) constraint over boolean indicator variables, compared to a
         * fixed bound: {@code a1*b1 + a2*b2 + ... <op> bound}, where each {@code true} contributes
         * its coefficient and each {@code false} contributes zero. The boolean-indicator sibling of
         * {@link #linearConstraint(Map, Operator, Number)} — needed because that method's {@code
         * Map<Variable<N>, N>} requires the variable and the coefficient to share one {@link Number}
         * type, so a {@code Variable<Boolean>} (e.g. a {@link #reifyConstraint} indicator) can never
         * be a key there; a same-named overload isn't possible either, since {@code Map<Variable<N>,
         * N>} and {@code Map<Variable<Boolean>, N>} erase to the same raw {@code Map} (JLS 8.4.2).
         *
         * @param coefficients map from boolean variable to its numeric coefficient
         * @param operator     the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param bound        the value to compare the weighted sum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder linearBooleanConstraint(@NonNull Map<Variable<Boolean>, N> coefficients, @NonNull Operator operator, @NonNull N bound) {
            return this.constraint(LinearBooleanBoundConstraint.of(coefficients, operator, bound));
        }

        /**
         * Create a weighted-sum (linear) constraint over boolean indicator variables, compared to a
         * variable target rather than a fixed bound: {@code a1*b1 + a2*b2 + ... <op> target}. See
         * {@link #linearBooleanConstraint(Map, Operator, Number)} for why this needs its own name.
         *
         * @param coefficients map from boolean variable to its numeric coefficient
         * @param operator     the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param target       the variable to compare the weighted sum against
         * @return the builder
         */
        public <N extends Number> ConstraintSatisfactionProblemBuilder linearBooleanConstraint(@NonNull Map<Variable<Boolean>, N> coefficients, @NonNull Operator operator, @NonNull Variable<N> target) {
            return this.constraint(LinearBooleanVariableConstraint.of(coefficients, operator, target));
        }

        /**
         * Create a constraint that counts how many variables in a set take a specific value,
         * and compares that count to a bound: {@code count(vars, value) <op> n}.
         *
         * @param variables the variables to count over
         * @param value     the value whose occurrences are counted
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param n         the bound to compare the count against
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder countConstraint(@NonNull Set<Variable<T>> variables, @NonNull T value, @NonNull Operator operator, int n) {
            return this.constraint(CountConstraint.of(variables, value, operator, n));
        }

        /**
         * Create a constraint that compares the number of variables in a set taking a specific
         * value to a variable target, rather than a fixed bound: {@code count(variables, value)
         * <op> target}. The variable-target sibling of {@link #countConstraint(Set, Object,
         * Operator, int)} — carries the same {@link Operator} field that method does, mirroring
         * {@link #sumConstraint(Set, Operator, Variable)}/{@link #maxConstraint(Set, Operator,
         * Variable)}'s own shape.
         *
         * @param variables the variables to count over
         * @param value     the value whose occurrences are counted
         * @param operator  the comparison operator (e.g. {@link Operator#EQ}, {@link Operator#LEQ})
         * @param target    the variable to compare the count against
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder countConstraint(@NonNull Set<Variable<T>> variables, @NonNull T value, @NonNull Operator operator, @NonNull Variable<Integer> target) {
            return this.constraint(CountVariableConstraint.of(variables, value, operator, target));
        }

        /**
         * Create an among constraint: count how many variables take a value from the set {@code S},
         * and compare that count to a bound: {@code among(vars, S) <op> n}.
         * Equivalent to MiniZinc's {@code among(n, vars, S)}.
         *
         * @param variables the variables to count over
         * @param values    the set of target values
         * @param operator  the comparison operator
         * @param n         the bound to compare the count against
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder amongConstraint(@NonNull Set<Variable<T>> variables, @NonNull Set<T> values, @NonNull Operator operator, int n) {
            return this.constraint(AmongConstraint.of(variables, values, operator, n));
        }

        /**
         * Create a constraint that compares the number of variables in a set taking a value from
         * {@code values} to a variable target, rather than a fixed bound: {@code
         * among(variables, values) <op> target}. The variable-target sibling of {@link
         * #amongConstraint(Set, Set, Operator, int)} — see {@link #countConstraint(Set, Object,
         * Operator, Variable)}'s own Javadoc for why this carries a real {@link Operator} field.
         *
         * @param variables the variables to count over
         * @param values    the set of target values
         * @param operator  the comparison operator
         * @param target    the variable to compare the count against
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder amongConstraint(@NonNull Set<Variable<T>> variables, @NonNull Set<T> values, @NonNull Operator operator, @NonNull Variable<Integer> target) {
            return this.constraint(AmongVariableConstraint.of(variables, values, operator, target));
        }

        /**
         * Create an inverse constraint: {@code f[i] == j ↔ invf[j-1] == i+1} for all {@code i}.
         * Both arrays must have the same length and use 1-based integer values.
         * Equivalent to MiniZinc's {@code inverse(f, invf)}.
         *
         * @param f    the forward permutation variables
         * @param invf the inverse permutation variables
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder inverseConstraint(@NonNull List<Variable<Integer>> f, @NonNull List<Variable<Integer>> invf) {
            return this.constraint(InverseConstraint.of(f, invf));
        }

        /**
         * Create a global cardinality constraint: each value in the map must appear exactly
         * the specified number of times across the variables. Values not in the map are
         * unconstrained (open GCC). Equivalent to MiniZinc's
         * {@code global_cardinality(vars, values, counts)} constraint.
         *
         * @param variables   the variables to constrain
         * @param cardinality map from value to required occurrence count
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder globalCardinalityConstraint(@NonNull Set<Variable<T>> variables, @NonNull Map<T, Integer> cardinality) {
            return this.constraint(GlobalCardinalityConstraint.of(variables, cardinality));
        }

        /**
         * As {@link #globalCardinalityConstraint(Set, Map)}, but each value's occurrence count is a
         * {@code [min, max]} range rather than a fixed count. A same-named {@code
         * globalCardinalityConstraint} overload isn't possible here: {@code Map<T, Integer>} and
         * {@code Map<T, GlobalCardinalityConstraint.OccurrenceRange>} both erase to raw {@code Map},
         * so the two would collide (JLS 8.4.2) -- the same reason {@code linearBooleanConstraint}
         * needed a distinct name rather than overloading {@code linearConstraint}.
         *
         * @param variables the variables to constrain
         * @param ranges    map from value to permitted occurrence range
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder globalCardinalityRangeConstraint(
                @NonNull Set<Variable<T>> variables, @NonNull Map<T, GlobalCardinalityConstraint.OccurrenceRange> ranges) {
            return this.constraint(GlobalCardinalityConstraint.ofRange(variables, ranges));
        }

        /**
         * As {@link #globalCardinalityConstraint(Set, Map)}, but each value's occurrence count is
         * itself a variable rather than a fixed number -- {@code count(variables, value) ==
         * targets.get(value)} for every tracked value, jointly (see {@link
         * GlobalCardinalityVariableConstraint}'s own Javadoc for why this is a dedicated propagator
         * rather than one {@code countVariableConstraint} per tracked value). {@code targets} may
         * reuse {@code variables} themselves as targets (e.g. a "magic sequence": {@code
         * variables.get(i) == count of i in variables}).
         *
         * @param variables the variables to constrain
         * @param targets   map from value to the variable tracking its occurrence count
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder globalCardinalityVariableConstraint(
                @NonNull Set<Variable<T>> variables, @NonNull Map<T, Variable<Integer>> targets) {
            return this.constraint(GlobalCardinalityVariableConstraint.of(variables, targets));
        }

        /**
         * Create an nvalue constraint: {@code count} equals the number of distinct values taken
         * by {@code variables}. Unlike other counting constraints, {@code count} is a genuine
         * decision variable rather than a fixed constant, so it can be handed directly to an
         * optimization objective to minimise the number of distinct values used. Equivalent to
         * MiniZinc's {@code nvalue(count, variables)} constraint.
         *
         * @param variables the variables to constrain
         * @param count     the variable bound to the number of distinct values taken by {@code variables}
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder nValueConstraint(@NonNull Set<Variable<T>> variables, @NonNull Variable<Integer> count) {
            return this.constraint(NValueConstraint.of(variables, count));
        }

        /**
         * Create a NotAllEqual constraint: {@code variables} must not all take the same value.
         * The specialised, fully arc-consistent case of {@link #nValueConstraint} fixed to "more
         * than one distinct value" — prefer this over {@code nValueConstraint} plus a {@code
         * count > 1} comparator whenever the count itself isn't otherwise needed.
         *
         * @param variables to be constrained (at least 2)
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder notAllEqualConstraint(@NonNull Set<Variable<T>> variables) {
            return this.constraint(NotAllEqualConstraint.of(variables));
        }

        /**
         * Create a bin-packing constraint: each item is assigned to a bin ({@code bin[i]})
         * without any bin's total item weight exceeding its capacity. {@code weights} and
         * {@code capacities} are fixed data, not variables. Equivalent to MiniZinc's
         * {@code bin_packing_capa(capacities, bin, weights)} constraint. Pair with {@link
         * #nValueConstraint} over the same {@code bin} variables to additionally minimise the
         * number of bins used.
         *
         * @param bin        the bin-assignment variable for each item (0-indexed bin number)
         * @param weights    the fixed weight of each item
         * @param capacities the fixed capacity of each bin
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder binPackingConstraint(@NonNull List<Variable<Integer>> bin,
                                                                          @NonNull List<Integer> weights,
                                                                          @NonNull List<Integer> capacities) {
            return this.constraint(BinPackingConstraint.of(bin, weights, capacities));
        }

        /**
         * Create a constraint defined by a set of permitted assignments: the combined values
         * of the constrained variables must match one of the allowed tuples.
         * All tuples must contain exactly the same variable set.
         * Equivalent to MiniZinc's {@code table(x, t)} constraint.
         *
         * @param tuples the allowed tuples, such as {@link Valuation#of} or {@link Assignment#of};
         *     all must share the same variable set
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder tuplesConstraint(@NonNull Set<? extends Valuation> tuples) {
            return this.constraint(NaryTuplesConstraint.of(tuples));
        }

        /**
         * The starred-tuple sibling of {@link #tuplesConstraint}: each tuple is a {@code
         * Map<Variable<?>, Object>} whose values may be {@link NaryStarredTuplesConstraint#STAR}
         * ("don't care") instead of a concrete value, for tables with wildcard positions too large
         * to expand into {@link #tuplesConstraint}'s plain {@link Valuation} tuples.
         *
         * @param tuples the allowed tuples, each possibly containing {@link
         *     NaryStarredTuplesConstraint#STAR} entries; all must share the same variable set
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder starredTuplesConstraint(@NonNull Set<Map<Variable<?>, Object>> tuples) {
            return this.constraint(NaryStarredTuplesConstraint.of(tuples));
        }

        /**
         * The negative-tuple sibling of {@link #tuplesConstraint}: {@code conflicts} lists
         * forbidden combinations rather than permitted ones, with everything else implicitly
         * allowed.
         *
         * @param conflicts the forbidden tuples; all must share the same variable set
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder conflictTuplesConstraint(@NonNull Set<? extends Valuation> conflicts) {
            return this.constraint(NaryConflictTuplesConstraint.of(conflicts));
        }

        /**
         * {@code OR(v1 == target1, ..., vn == targetn)}: satisfied once at least one variable
         * equals its own designated target value. Generalizes {@link #atLeastNConstraint}'s
         * {@code n=1} case from a uniform "is true" check over {@code Variable<Boolean>} to a
         * per-variable target value over any {@code T}.
         *
         * @param literals each variable's own required target value; at least one must hold
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder valueDisjunctionConstraint(@NonNull Map<Variable<T>, T> literals) {
            return this.constraint(ValueDisjunctionConstraint.of(literals));
        }

        /**
         * {@code AND(v1 <op> target1, ..., vn <op> targetn)}, the positive dual of {@link
         * #nogood}'s {@code OR(x_i != v_i)}: satisfied only when every literal holds, so unlike
         * {@link #valueDisjunctionConstraint}'s OR-shape, a single violated literal disproves the
         * whole conjunction immediately without waiting for full assignment. Only {@link
         * Operator#EQ}/{@link Operator#NEQ} propagate incrementally; the four ordering operators
         * are checked only once every cited variable is assigned.
         *
         * @param literals each variable's own required relation to its target value
         * @param operator the relation every literal must satisfy ({@code EQ}/{@code NEQ} propagate)
         * @return the builder
         */
        public <T> ConstraintSatisfactionProblemBuilder valueConjunctionConstraint(@NonNull Map<Variable<T>, T> literals, @NonNull Operator operator) {
            return this.constraint(ValueConjunctionConstraint.of(literals, operator));
        }

        /**
         * Create an arbitrary binary constraint using a {@link BiPredicate}.
         *
         * @param left the first variable
         * @param right the second variable
         * @param biPredicate determines whether the specified values of the first and second variables are consistent
         * @return the builder
         */
        public <L, R> ConstraintSatisfactionProblemBuilder biPredicateConstraint(@NonNull Variable<L> left, @NonNull Variable<R> right, @NonNull BiPredicate<L, R> biPredicate) {
            return this.constraint(BinaryPredicateConstraint.of(left, right, biPredicate));
        }

        /**
         * Create an arbitrary constraint using a {@link Predicate<Valuation>}. The predicate will need to dereference
         * the values of the variables it requires for the calculation of the predicate value.
         *
         * @param variables the variables that the predicate will reference
         * @param predicate determines whether the specified values are consistent
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder predicateConstraint(@NonNull Set<? extends Variable<?>> variables, @NonNull Predicate<Valuation> predicate) {
            return this.constraint(PredicateConstraint.builder().variables(variables).predicate(predicate).build());
        }

        /**
         * Create a fully reified constraint: {@code indicator <-> body}.
         * The indicator is {@code true} exactly when the body constraint is satisfied.
         *
         * @param indicator boolean variable that captures the body's satisfaction state
         * @param body      the constraint being reified
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder reifyConstraint(@NonNull Variable<Boolean> indicator, @NonNull Constraint body) {
            return this.constraint(ReifiedConstraint.of(indicator, body));
        }

        /**
         * Create a half-reified (implication) constraint: {@code indicator -> body}.
         * When the indicator is {@code true} the body must be satisfied; {@code false} is unconstrained.
         *
         * @param indicator boolean variable that activates the body constraint
         * @param body      the constraint activated by the indicator
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder impliesConstraint(@NonNull Variable<Boolean> indicator, @NonNull Constraint body) {
            return this.constraint(ImplicationConstraint.of(indicator, body));
        }

        /**
         * Encodes {@code atLeastN(vars, n)} as a carry-chain over auxiliary integer counting
         * variables, enabling richer propagation than the plain {@link AtLeastNConstraint}.
         *
         * <p>Introduces {@code k+1} integer variables {@code c[0]..c[k]} with domain {@code {0..k}}
         * and {@code k} boolean negation indicators. Constraints:
         * <ul>
         *   <li>{@code c[0] = 0}</li>
         *   <li>for each {@code v_i}: {@code v_i -> c[i] = c[i-1] + 1} and {@code !v_i -> c[i] = c[i-1]}</li>
         *   <li>{@code c[k] >= n}</li>
         * </ul>
         *
         * <p><b>Solver recommendation:</b> use with {@link io.github.rcrida.jcsp.solver.Solver.Factory}
         * (backtracking search), where node consistency and AC3 propagate through the chain and prune
         * the search space. For local search via {@link LocalSolver}, prefer the plain
         * {@link #atLeastNConstraint(Set, int)} — the extra chain variables increase repair cost
         * without providing propagation benefit.
         *
         * @param vars the boolean variables to count
         * @param n    minimum number that must be {@code true}
         * @return the builder
         */
        public ConstraintSatisfactionProblemBuilder atLeastNConstraintWithCounting(@NonNull Set<Variable<Boolean>> vars, int n) {
            val varList = List.copyOf(vars);
            int k = varList.size();
            int id = atLeastNChainCount++;

            val counterLabels = IntStream.rangeClosed(0, k).mapToObj(i -> "[" + i + "]").toArray(String[]::new);
            val counters = create1dVariableArray(counterLabels, "$c_" + id + "_", IntRangeDomain.of(0, k));
            equalsConstraint(counters[0], 0);

            val negLabels = IntStream.range(0, k).mapToObj(i -> "[" + i + "]").toArray(String[]::new);
            val negations = create1dVariableArray(negLabels, "$neg_" + id + "_", BooleanDomain.INSTANCE);

            for (int i = 0; i < k; i++) {
                val v    = varList.get(i);
                val prev = counters[i];
                val curr = counters[i + 1];
                val neg  = negations[i];

                reifyConstraint(neg, UnaryComparatorConstraint.of(v, Operator.NEQ, true));

                impliesConstraint(v, BinaryOffsetConstraint.of(prev, 1, Operator.EQ, curr));
                impliesConstraint(neg, BinaryEqualsConstraint.of(curr, prev));
            }

            return comparatorConstraint(counters[k], Operator.GEQ, n);
        }
    }
}
