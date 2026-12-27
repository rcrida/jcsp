# Using jcsp

How to model and solve with jcsp, beyond the quick start in the [README](../README.md). For what
happens inside a solve, see [How jcsp works](how-it-works.md).

- [Optimization](#optimization)
- [Real-valued variables](#real-valued-variables)
- [Continuous optimization](#continuous-optimization)
- [Set variables](#set-variables)
- [XCSP3 parsing](#xcsp3-parsing)
- [Solver configuration](#solver-configuration)
- [Local Search](#local-search)
- [Constraint builder methods](#constraint-builder-methods)

## Optimization

Pass a `ToDoubleFunction<Assignment>` as the objective to minimise. `createSolver(csp, objective)` returns a `BoundSolver`: call `getSolution()` for the global optimum or `getSolutions()` for the full improving stream. The objective is called on partial assignments during branch-and-bound pruning, so unassigned variables must be handled gracefully (e.g. with `orElse`):

```java
// Returns the assignment with the minimum cost
Optional<Assignment> best = Solver.Factory.INSTANCE.createSolver(csp, assignment ->
    assignment.getValue(x).orElse(0) + assignment.getValue(y).orElse(0)).getSolution();

// Returns a stream of improving assignments; the last element is the global optimum
Solver.Factory.INSTANCE.createSolver(csp, objective).getSolutions().forEach(System.out::println);
```

## Real-valued variables

`IntervalDomain` models a continuous `[min, max]` range of `double`s. The following constraint types support `IntervalDomain` variables and propagate over interval bounds using interval arithmetic:

- `SumBoundConstraint` / `LinearBoundConstraint` (with a `Double` bound), `SumVariableConstraint` / `LinearVariableConstraint` (target-based) — linear arithmetic propagation
- `UnaryComparatorConstraint` — clips a single interval variable's bounds (e.g. `x >= 3.0`)
- `BinaryComparatorConstraint` — clips both variables' bounds relative to each other (e.g. `x <= y`)
- `BinaryOffsetConstraint` — clips bounds accounting for the offset (e.g. `x + 3.0 == y`)
- `AbsoluteDifferenceConstraint` — clips bounds symmetrically for `LEQ`/`LT` (`x ∈ [y.min−d, y.max+d]`); detects infeasibility for `EQ` and `GEQ`/`GT` (e.g. `|x - y| <= 2.0`)
- `LexConstraint` — clips the first non-forced-equal position's lesser upper bound and greater lower bound
- `CumulativeConstraint` — event-based timetabling propagator; start variables may be `Variable<Double>` with `IntervalDomain` (continuous scheduling) or `Variable<Integer>` with `IntRangeDomain` (integer scheduling); durations, resources, and limit are `double` in both cases
- `OrderedConstraint` (`increasingConstraint`, `decreasingConstraint`, `orderedConstraint`) — generalised arc consistency over a whole chain in one pass each direction (e.g. `x <= y <= z`, or strict `x < y < z`), bounds consistency on continuous domains; generic over any `Comparable<T>`, not just numeric types

`BinaryComparatorConstraint`, `BinaryOffsetConstraint`, and `AbsoluteDifferenceConstraint` narrow via a shared bounds helper that works across any combination of discrete and interval domains, so a plain discrete/discrete pair gets real value-deletion narrowing too — not just mixed discrete/interval pairs, and not left entirely to AC3.

`ReifiedConstraint` and `ImplicationConstraint` also accept `IntervalDomain` variables, indirectly: they have no interval arithmetic of their own, but once their indicator is forced `true` they delegate straight to a `Propagatable` body's own propagation — so `b <-> (x >= 3.0)` still narrows `x`'s bounds through the reification, not just at the final satisfaction check.

A further group of constraint types also accepts `IntervalDomain` variables, but without dedicated interval propagation — correctness instead rests on the same final satisfaction check every solver path already runs before returning a solution, so they're resolved by search rather than bounds narrowing:

- `UnaryPredicateConstraint` / `BinaryPredicateConstraint` / `PredicateConstraint` — arbitrary user predicates over one, two, or a set of variables
- `NaryElementConstraint` — `result = vars[index]` with continuous `result`/`vars` and a discrete `index`

Any other constraint type referencing an `IntervalDomain` variable is rejected with `IllegalArgumentException` at build time.

```java
Variable<Double> rent = F.create("rent");
Variable<Double> food = F.create("food");
Variable<Double> transport = F.create("transport");

ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
    .variableDomain(rent, IntervalDomain.of(60.0, 60.0))
    .variableDomain(food, IntervalDomain.of(0.0, 100.0))
    .variableDomain(transport, IntervalDomain.of(0.0, 100.0))
    .sumConstraint(Set.of(rent, food), Operator.EQ, 100.0)            // rent + food == 100
    .linearConstraint(Map.of(rent, 1.0, transport, 5.0), Operator.EQ, 120.0)  // rent + 5*transport == 120
    .build();

// Resolved to a single solution by bounds propagation alone: food=40.0, transport=12.0
Solver.Factory.INSTANCE.createSolver(csp).getSolutions().forEach(System.out::println);
```

## Continuous optimization

`createSolver(csp, objective)` auto-detects `IntervalDomain` variables. `BisectionConditioningSolver` recursively bisects each non-singleton interval to within `DEFAULT_BISECTION_EPSILON` (`1e-3`), repropagating bounds at each step to prune infeasible halves, and returns the feasible point with the lowest objective value. Unlike branch-and-bound, the objective is always called on **complete** assignments, so `orElseThrow()` is safe:

```java
Variable<Double> x = F.create("x");
Variable<Double> y = F.create("y");

ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
    .variableDomain(x, IntervalDomain.of(0.0, 10.0))
    .variableDomain(y, IntervalDomain.of(0.0, 10.0))
    .sumConstraint(Set.of(x, y), Operator.EQ, 7.0)   // x + y = 7
    .build();

// Minimise (x−2)² subject to x+y=7, x,y∈[0,10]  →  x≈2, y≈5
Optional<Assignment> best = Solver.Factory.INSTANCE
    .createSolver(csp, a -> Math.pow((Double) a.getValue(x).orElseThrow() - 2.0, 2))
    .getSolution();
```

`getSolutions()` on the returned `BoundSolver` gives a lazy stream of improving assignments (each strictly better than the previous); the last element is the global optimum found within the bisection resolution.

## Set variables

`SetIntervalDomain` models a set-CP variable: the set of every possible `Set<E>` value `S` such that `lowerBound ⊆ S ⊆ upperBound` and `minCardinality <= |S| <= maxCardinality`, rather than enumerating every candidate subset. Construction always supplies an ordering — either `E extends Comparable<E>` (natural order) or an explicit `Comparator<E>` — so bounds stay deterministically sorted through every narrowing step, no matter how the domain reaches its final state:

```java
Variable<Set<String>> groupA = F.create("groupA");
Variable<Set<String>> groupB = F.create("groupB");
Set<String> golfers = Set.of("Alice", "Bob", "Carol", "Dave");

ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
    .variableDomain(groupA, SetIntervalDomain.of(Set.of(), golfers, 2, 2))  // exactly 2 golfers
    .variableDomain(groupB, SetIntervalDomain.of(Set.of(), golfers, 2, 2))
    .disjointConstraint(groupA, groupB)                                     // no golfer in both groups
    .build();

Solver.Factory.INSTANCE.createSolver(csp).getSolutions().forEach(System.out::println);
```

`SubsetConstraint` (`left ⊆ right`), `DisjointConstraint` (`left ∩ right = ∅`), `IntersectionCardinalityConstraint` (`|left ∩ right| op bound` — e.g. "these two groups share at most one member across the whole schedule", `IntersectionCardinalityConstraint`'s only propagating operators are `LEQ`/`LT`), `PartitionConstraint` (`parts` jointly partition a fixed `universe` — every element in exactly one part), and `SetMembershipConstraint` (`element ∈ variable`, primarily useful reified — `reifyConstraint(indicator, setMembershipConstraint(...))` — to obtain a genuine boolean membership indicator for a set variable, e.g. to build an ordering constraint that breaks symmetry between otherwise-interchangeable set variables) are the supported constraint types; any other constraint referencing a `SetIntervalDomain` variable is rejected with `IllegalArgumentException` at build time. `createSolver` auto-detects set variables and runs real backtracking search (`SetBranchingSolver`) — unlike `IntervalDomain`, an arbitrary choice among a set variable's undetermined elements isn't safe to snap to a single value, since set constraints are inherently combinatorial rather than smooth — in both the satisfaction and optimization chains for whatever propagation alone can't fully resolve. See `Prob010SocialGolfersTest` for a complete worked example (CSPLib's Social Golfers problem, using `partitionConstraint` for each round's groups) and `Prob044SteinerTripleSystemTest` for a reified-`SetMembershipConstraint` example (CSPLib's Steiner Triple Systems problem, using a reified membership indicator plus `lexConstraint` to break slot symmetry between otherwise-interchangeable set variables).

## XCSP3 parsing

`Xcsp3Parser.parse(Path)` reads an [XCSP3](https://xcsp.org) instance file into an `Xcsp3Instance` — the parsed `ConstraintSatisfactionProblem` plus an optional `objective` (`null` for a plain CSP instance; already minimize-oriented, even for an XCSP3 `<maximize>`, so it can be handed straight to `createSolver`):

```java
Xcsp3Instance instance = Xcsp3Parser.parse(Path.of("instance.xml"));
BoundSolver solver = instance.objective() == null
    ? Solver.Factory.INSTANCE.createSolver(instance.csp())
    : Solver.Factory.INSTANCE.createSolver(instance.csp(), instance.objective());
solver.getSolution().ifPresent(System.out::println);
```

`Xcsp3Parser.parse(Path, Cancellation)` abandons a parse once the `Cancellation` is cancelled, throwing `Xcsp3ParseCancelledException`. It checks once per constraint, table tuple and automaton transition, so a parse stops promptly except inside `xcsp3-tools`' own XML processing. `Xcsp3ProblemRunner` counts the parse against its time limit this way.

Coverage is a narrow MVP, not the full XCSP3-core specification: integer and symbolic (string-valued) variable domains, `intension` (including the `dist` operator, `in`/`notin` against a literal `set(...)` of constants — the `set(...)` members can themselves be variables or expressions, not just constants — and `iff`/`xor`; a two-operand `iff` where both sides independently recognize as a relation gets real reified propagation via a pair of hard-reified indicators rather than falling back to an opaque predicate), `extension` (n-ary tables: positive/support, wildcard/starred `*` entries, and negative/conflict — all with real GAC, none needing an exponential complement or expansion; the unary single-variable form supports positive and negative directly as a domain predicate), `allDifferent` (plain list, `matrix` decomposing into one `allDiffConstraint` per row plus one per column, and multi-list "distinct vectors" via `DistinctVectorsConstraint`), `allEqual`, `sum` (constant, variable, or per-term variable coefficients, over variables or over expressions: a relation counts as 0/1, and arithmetic folds into a linear sum, a repeated factor becoming a `PowerVariableConstraint`), `count`/`among` (constant or variable-target condition; `count` also over expressions), `minimum`/`maximum` (constant or variable-target condition), `nValues`, `cardinality` (fixed-value form, fixed-occurrence, min/max-occurrence-range, and variable-occurrence-count), `element` (including an equals-to-constant condition), `ordered`, `lex` (any number of lists — beyond two, decomposes into `lists.length - 1` consecutive pairwise `LexConstraint`s), `cumulative`, `noOverlap` (1D via `disjunctiveConstraint`'s real edge-finding propagation, not just timetabling; 2D via `DiffnConstraint`/`DiffnVariableConstraint` depending on fixed vs. variable rectangle sizes; other dimensionalities throw), `circuit`, `binPacking` (one capacity or one per bin), `regular` (via `Automaton`/`RegularConstraint`, mapping xcsp3-tools' symbolic state names onto contiguous integer indices), `mdd` (mapped onto the same `RegularConstraint`, since its forward-backward DP already handles a layered acyclic DAG correctly with no changes — only the fixed `root`/`nodeT` start/final states differ from `regular`'s arbitrary ones), `channel` (single-array self-inverse and two-array forms via `InverseConstraint`; the single-value "hot index" form throws), `instantiation` (a fixed/partial assignment, e.g. a puzzle's "givens" — unreified decomposes into one `equalsConstraint` per pinned variable; reified routes through a single `ValueConjunctionConstraint` with real incremental propagation), `clause` (a SAT clause over literals, each citing its own variable directly via `ValueDisjunctionConstraint` rather than bridging through a boolean indicator), and single-variable, sum-type, or unweighted maximum-type `minimize`/`maximize` objectives, over variables or over expressions (the last via a fresh `MaxVariableConstraint`-linked auxiliary variable; a `coeffs`-weighted maximum-type objective throws). A `group` or `slide` wrapping any of these is covered too — `xcsp3-tools` expands both back into repeated ordinary constraints (a `group` against each `args` line, a `slide` against each precomputed window) before either ever reaches jcsp's callbacks. Every constraint type above except the variable-target form of `sum` supports reification: `reifiedBy` (full, `indicator <-> body`) and `hreifiedFrom` (half, `indicator -> body`); `hreifiedTo` (`body -> indicator`) always throws, since it has no jcsp builder counterpart. `ordered` reifies via a dedicated `OrderedConstraint` (one object for the whole chain, needed since reification can't be expressed as `N-1` separate pairwise constraints); `nValues` reifies its condition comparison only, not the underlying count-to-distinct-values definition; `allDifferentMatrix`/many-list `lex` reify via a generic `AndConstraint` conjunction wrapper — each builds its underlying per-row/column or per-consecutive-pair constraints as standalone objects and wraps the set in one `AndConstraint` (a plain two-list `lex` is unaffected either way, since one `LexConstraint` already covers it). A construct outside this set — an `intension` over three or more variables that neither a recognizer nor tabulation covers, the variable-valued forms of `cardinality`'s *values* (as opposed to its occurrence counts, which are supported), other `allDifferent` variants (`Except`, symbolic), `noOverlap` with dimensionality other than 1 or 2, `channel`'s single-value form, a `minimum`/`product`/`nValues`/`lex`-type objective — fails parsing immediately with either `UnsupportedXcsp3ConstraintException` (recognized but unmappable) or the underlying `xcsp3-tools` library's own `RuntimeException` (not recognized at all), rather than silently returning an under-constrained model.

**Intension constraints are tabulated when they fit.** An `<intension>` whose variables span a small
enough space is compiled into an extensional table with real GAC, instead of being decomposed into
reified indicators and arithmetic auxiliaries. This matters most for the shapes that decompose
worst — XCSP3's knight's-move idiom is one binary predicate over two `0..35` variables, so it
tabulates to at most 1,296 tuples, where the decomposition produced two reified conjunctions plus
`div`/`mod` auxiliaries per occurrence:

| bundled instance | decomposed | tabulated |
|---|---|---|
| `KnightTour-06-int` | 180 variables, no solution in 60s | **36 variables, solved in 0.26s (303 nodes)** |
| `QueenAttacking-06` | 269 variables, no solution in 30s | **48 variables, proven optimal in 0.78s** |

Tabulation is bounded two ways, because a per-constraint limit cannot bound an instance: a 1 MiB
ceiling on any single table's support index, and a 500,000-tuple budget across the whole instance.
Past either, the decomposition is used as before — declining is always safe, so a model that does
not fit simply parses the way it always did. Candidate tuples are tested with the same expression
evaluator the general fallback uses, so tabulation changes how a constraint propagates and never
what it means. See [ADR-0034](adr/0034-tabulating-small-scope-intension-constraints.md).

An intension that no recognizer matches and that is too large to tabulate falls back by the number
of variables it names: one becomes a `UnaryPredicateConstraint`, which node consistency filters
completely, and two a `BinaryPredicateConstraint`, which arc consistency revises. Three or more
fail parsing with `UnsupportedXcsp3ConstraintException`, since a predicate over them could be
checked only once every variable is assigned. See
[ADR-0067](adr/0067-unrecognized-wide-intensions-fail-parsing.md).

## Solver configuration

`createSolver` takes an optional `SolverConfig` — a builder with defaults, so new knobs don't mean new overloads. `SolverConfig.builder().build()` reproduces the library's unconfigured defaults: unlimited search, standard nogood learning, and randomized restart tie-breaking seeded fresh per config (see **Restart randomization** below — this is the one knob here that doesn't default to "off"):

```java
BoundSolver solver = Solver.Factory.INSTANCE.createSolver(csp,
    SolverConfig.builder()
        .limits(SolverLimits.ofNodes(10_000))
        .build());
```

**Search limits** — `SolverLimits` caps work by node count and/or wall-clock time:

```java
SolverLimits.ofNodes(10_000)                          // stop after at most 10,000 node assignments
SolverLimits.ofTime(Duration.ofSeconds(5))             // stop after at most 5 seconds of wall-clock time
SolverLimits.of(10_000, Duration.ofSeconds(5))         // both together
```

`getSolution()` draws a hard line between the two things an absent solution can mean: **`Optional.empty()` means the search completed and proved there is no solution**, and every way of stopping early throws an `InconclusiveSearchException` instead. Catch the supertype when all you need is "it didn't finish", or a subtype when you care which budget ran out — `LimitExceededException` (a `SolverLimits` node/time cap), `SolverCancelledException` (an external `Cancellation`) or `RestartsExhaustedException` (a restart cap). All three carry `Statistics`:

```java
try {
    Optional<Assignment> solution = solver.getSolution();
    // Optional.empty() here is a proof: there is no solution
} catch (InconclusiveSearchException e) {
    // stopped early, so nothing was proved either way
    System.out.println("Explored " + e.getStatistics().getNodesExplored() + " nodes");
}
```

`getSolutions()` truncates the stream silently when a limit is hit — useful for anytime search where partial results are acceptable.

**How far did it get?** When a solve stops early, `Statistics` reports two figures. `getRootSearchSpace()` is the problem's search space once preprocessing propagation has converged, before any search node — stable across runs, so it answers "how much did propagation shrink this problem". `getRemainingSearchSpace()` scales that by the unexplored fraction of the depth-first descent in progress when the solve stopped, so their ratio is real progress:

```java
stats.getRootSearchSpace().ifPresent(root ->
    stats.getRemainingSearchSpace().ifPresent(left ->
        System.out.printf("%s%% of the tree still unexplored%n",
            new BigDecimal(left).multiply(BigDecimal.valueOf(100))
                    .divide(new BigDecimal(root), 6, RoundingMode.HALF_UP))));
```

On the bundled `Steiner3-08` instance that prints `99.999995%` after twelve seconds and 1.6 million nodes — the search had barely started, which the node count alone does not convey. On the satisfaction chain the estimate covers the restart in progress, since restarts re-descend from the root and keep no record of what earlier ones refuted.

`Statistics.getCurrentSearchSpace()` sampled whichever single node the search happened to occupy when the clock stopped, which is not a measure of remaining work — three runs of one build on that same instance reported 216, 746,496 and 10,077,696. It was deprecated in 3.1.0 and removed in 4.0.0, along with the `c search-space-after:` line `Xcsp3ProblemRunner` printed.

**Cancellation** — a `Cancellation` token lets a caller stop a solve from *outside*, e.g. from a `SolverListener` callback that observes something worth stopping for:

```java
Cancellation cancellation = new Cancellation();
SolverListener listener = new SolverListener() {
    @Override
    public void onIncumbentImproved(Assignment solution, double cost) {
        if (cost <= targetCost) cancellation.cancel();  // good enough, stop searching
    }
};

BoundSolver solver = Solver.Factory.INSTANCE.createSolver(csp, objective,
    SolverConfig.builder()
        .listener(listener)
        .cancellation(cancellation)
        .build());
```

Behaves exactly like a `SolverLimits` hit: `getSolutions()` truncates the stream silently in both chains, and `getSolution()` throws `SolverCancelledException` in the satisfaction chain — including when the cancellation lands during preprocessing, which used to be swallowed into an `Optional.empty()` indistinguishable from a genuine refutation. The optimization chain's `getSolution()` returns the best incumbent found so far instead. For the silent paths, a caller that needs to know *whether* a solve stopped early rather than finishing should check `cancellation.isCancelled()` itself.

**Hints: the next deduction** — to guide someone solving a puzzle by hand, show them one thing they can deduce, not the answer. Propagation is the right source: it narrows a domain only when the constraints force it, whereas search guesses, and a guess is no hint. `onPropagatorProgress` reports each propagation step that narrowed something (one constraint's, for a constraint type's propagator), with the propagator and the variables it narrowed mapped to their new domains. Cancel on the first report and you have exactly one deduction:

```java
record Hint(ConstraintConsistency propagator, Variable<?> variable, Domain<?> domain) {}

Cancellation cancellation = new Cancellation();
AtomicReference<Hint> hint = new AtomicReference<>();
SolverListener listener = new SolverListener() {
    @Override
    public void onPropagatorProgress(ConstraintConsistency propagator, Map<Variable<?>, Domain<?>> narrowed) {
        // One run can narrow several variables; offer the most constrained.
        var tightest = narrowed.entrySet().stream()
                .min(Comparator.comparingInt(e -> e.getValue().size())).orElseThrow();
        hint.compareAndSet(null, new Hint(propagator, tightest.getKey(), tightest.getValue()));
        cancellation.cancel();
    }
};

try {
    ConsistencyResult result = FixpointPropagation.FULL.applyFixpointWithReason(
            puzzle, null, listener, new Statistics(), cancellation);
    if (result.isInfeasible()) {
        // The position is already contradictory; result.reason() may say which values clash.
    } else {
        // Nothing left to deduce: propagation alone is stuck, and only a guess would go further.
    }
} catch (SolverCancelledException deduced) {
    // hint.get() is the next deduction.
}
```

Run `FixpointPropagation` directly rather than `createSolver`, whose search would carry on and guess once propagation stalls. The three outcomes are worth telling apart: a hint, a stuck position, and a contradiction. A contradiction means an earlier entry was wrong, and guessing will never fix it. `ConsistencyResult.reason()`, when the propagator that failed could explain itself, is a `NogoodConstraint` naming the values that can't hold together, such as two equal cells in one row. To hint again, apply the deduced domain with `puzzle.toBuilder().variableDomain(variable, domain).build()` and repeat. Which deduction comes first follows the propagator catalog's order, not how easy it is for a person, and the reported propagator (all-different, a sum, …) says which rule it came from. `Prob057KillerSudokuTest` checks ten successive hints against the puzzle's solution, and the contradiction case.

**Nogood learning (CDCL)** — both terminal solvers (`DomWdegLubySearch` for satisfaction, `BranchAndBoundSolver` for optimization) can learn a nogood on every domain wipeout, which pays off when learned nogoods get reused later in the search. **It is off by default**, because measurement says they mostly are not reused: across the bundled 85-instance XCSP3 corpus, enabling learning solved exactly the same instances as disabling it (72 of 85 when that was measured; the corpus baseline has since risen independently of this setting) while costing wall-clock on those that do solve (18 faster without it, 14 unaffected, none reliably slower), and `ChessboardColoration-07-07` only reaches `OPTIMUM FOUND` without it. See [ADR-0030](adr/0030-nogood-learning-is-not-cdcl.md) for why the clauses essentially never fire. Pass `nogoodLearningEnabled(true)` to opt in, or `false` to pin it off explicitly — dom/wdeg variable-ordering weight updates (satisfaction chain) and incumbent-bound pruning (optimization chain) are both unaffected, since they're separate mechanisms:

```java
BoundSolver solver = Solver.Factory.INSTANCE.createSolver(csp,
    SolverConfig.builder()
        .nogoodLearningEnabled(true)   // opt in; unset means off
        .build());
```

(`nogoodLearningEnabled` affects both chains uniformly.)

**Restart randomization** — `DomWdegLubySearch.getSolution()` reseeds its variable selector's tie-breaking once per Luby restart from a `RestartRandomization`, so restarts genuinely diversify (ties in the dom/wdeg ratio are broken by a fresh random draw each restart) rather than always breaking the same way. Unlike every other `SolverConfig` knob, this one is *on* by default — each `SolverConfig` gets its own fresh random base seed, so `getSolution()`'s exact output (node count, and potentially which solution comes back for a problem with multiple solutions) isn't reproducible run-to-run unless you pin a seed:

```java
BoundSolver solver = Solver.Factory.INSTANCE.createSolver(csp,
    SolverConfig.builder()
        .restartRandomization(RestartRandomization.seeded(42L))  // reproducible randomized search
        .build());
```

Pass `RestartRandomization.NONE` instead to disable this entirely and restore fully deterministic tie-breaking (ties always go to the first-encountered candidate).

**Restart schedule** — how many failed candidates each restart may spend before it is abandoned. The default, `RestartSchedule.LUBY`, restarts often, which suits satisfiable problems whose solve time is heavy-tailed. A hard *unsatisfiable* problem can need one run longer than that schedule reaches for a long time; `INTERLEAVED` alternates by work between the Luby schedule and a geometric one so such a run eventually comes round, at the price of up to twice the time to a solution on a hard satisfiable problem:

```java
BoundSolver solver = Solver.Factory.INSTANCE.createSolver(csp,
    SolverConfig.builder()
        .restartSchedule(RestartSchedule.INTERLEAVED)  // for unsatisfiable-heavy workloads
        .build());
```

It affects only how the search is cut up, never which assignments it may visit, so results stay sound and complete either way. `SolverConfig.lubyUnit` (default 100) scales every Luby budget: a larger unit restarts less often.

**Restart nogoods** — a run cut off at its budget records the branches it had already refuted, so the next run does not refute them again. This applies to both the satisfaction search and branch-and-bound. The default, `RestartNogoods.ADAPTIVE`, records nogoods of up to 8 decisions and, after 10,000 backtracks, keeps them only if they have pruned or refuted at least once per 100 backtracks. That is what lets an unsatisfiable instance whose restarts re-refute the same space finish, while a satisfiable one that merely needs a lucky restart mostly escapes the cost. Choose differently with:

```java
SolverConfig.builder().restartNogoods(RestartNogoods.NONE).build();            // off
SolverConfig.builder().restartNogoods(RestartNogoods.always(8)).build();       // never dropped
SolverConfig.builder().restartNogoods(RestartNogoods.adaptive(8, 10_000, 0.01)).build();
```

They are independent of `nogoodLearningEnabled`, which concerns nogoods learned from each conflict, and like it they never change which assignments the search may visit.

**Variable ordering** — both terminal solvers order the variables they branch on with dom/wdeg plus last-conflict reasoning. When the constraint graph has a small cycle cutset — at most 10% of its variables, whose removal leaves a forest — those variables are decided first, still ranked by dom/wdeg, since once they are fixed arc consistency finishes the rest without backtracking. Elsewhere this is plain dom/wdeg; `AdaptiveVariableSelector.Factory.DOM_WDEG` asks for plain dom/wdeg everywhere. Variables with equal dom/wdeg ratios are told apart by a `TieBreak`: by default the one in the most constraints during the first run, and a random one after that. To choose another, pass a `TieBreak.Factory` to `AdaptiveVariableSelector.Factory.cutsetFirst` or `domWdeg`. For example, `cutsetFirst(TieBreak.Factory.RANDOM)` breaks every tie at random, as 5.0.0 did. `TieBreak.Factory` also offers `FIRST`, `maxDegree`, `mostConnected` and `firstRun`, which compose, or implement `TieBreak` yourself. When inference fails, a `ConflictCredit` decides which constraints' weights rise: `ConflictCredit.DECISION` raises those on the variable just branched on; `CULPRIT` raises only the constraint that failed, as dom/wdeg was first defined; `DECISION_AND_CULPRIT`, the default (`ConflictCredit.DEFAULT`), raises both; `CA_CD` (dom/wdeg^ca.cd) spreads the failing constraint's credit over its unassigned variables, less to each the wider the constraint, more to a variable with few values left. Pass one as the second argument, as in `cutsetFirst(TieBreak.Factory.DEFAULT, ConflictCredit.CULPRIT)`, or implement `ConflictCredit` yourself. `variableSelectorFactory` replaces the ordering wholesale, for a problem where domain size is a poor guide to what is worth deciding first:

```java
BoundSolver solver = Solver.Factory.INSTANCE.createSolver(csp,
    SolverConfig.builder()
        .variableSelectorFactory(constraints -> (problem, assignment) ->
                problem.getVariableDomains().keySet().stream()
                        .filter(v -> !assignment.isAssigned(v))
                        .findFirst().orElseThrow())
        .build());
```

It is a *factory* because a selector accumulates state about the search it is watching, so each solve builds its own. Implement `AdaptiveVariableSelector` rather than a lambda to also receive the search's events — `onConflict`, `onValueRejected`, `onRestart` and `onStagnation` — each of which defaults to doing nothing, so a selector that only ranks variables can ignore them. Ordering affects only which assignments are visited when, never which are reachable: a complete search still finds a solution if one exists, and still proves unsatisfiability if none does.

Since 3.2.0 this reaches the optimization chain too. It previously configured only `DomWdegLubySearch`, so setting it and then calling `createSolver(csp, objective)` had no effect; `BranchAndBoundSolver` used minimum-remaining-values and raised none of the four events. Its default is now dom/wdeg as well, which is worth four instances of the bundled XCSP3 corpus. To ask for the old behaviour explicitly:

```java
SolverConfig.builder()
    .variableSelectorFactory(constraints -> MinimumRemainingValuesSelector.INSTANCE)
    .build();
```

That is worth knowing about for a dense constraint graph. dom/wdeg ranks by `domainSize / weightedDegree`, summing weights across each candidate variable's constraints, where minimum-remaining-values only reads domain sizes — so on a problem with thousands of constraints the ranking can cost more than it saves.

**Value ordering** — both chains try a variable's values fewest-conflicts-first by default. `valueOrder` is a `DomainValuesOrderer.Factory`, and the alternatives are constants on it:

```java
SolverConfig.builder().valueOrder(DomainValuesOrderer.Factory.REVERSED_DOMAIN_ORDER).build();
SolverConfig.builder().valueOrder(DomainValuesOrderer.Factory.ALTERNATING).build();   // domain order, then reversed, per restart
SolverConfig.builder().valueOrder(DomainValuesOrderer.Factory.cycle(
        DomainValuesOrderer.Factory.LEAST_CONSTRAINING,
        DomainValuesOrderer.Factory.reversed(DomainValuesOrderer.Factory.LEAST_CONSTRAINING),
        myRandomOrder)).build();
```

`LEAST_CONSTRAINING` (the default), `DOMAIN_ORDER`, `REVERSED_DOMAIN_ORDER` and `ALTERNATING` are provided; `reversed(...)` and `cycle(...)` combine any factories, including your own. A factory because an order may keep per-search state, and its `DomainValuesOrderer` is told of each restart through `onRestart`. No order has been shown to win everywhere, which is why the default has not changed: a reversed order proves capacity-packing instances several times faster, but a corpus-wide run with a restart-alternating order was slower overall and the cause was not pinned down ([ADR-0063](adr/0063-value-order-is-a-setting-not-a-default.md)). Like variable ordering, it changes only the order assignments are visited in, never which are reachable.

**Large neighbourhood search** — on by default for optimization. Once the complete search has run 50,000 nodes, `largeNeighbourhoodSearch` interleaves small searches around the incumbent (fix most variables, free a few, search under the objective cut) with it; the complete search still decides optimality. To run the complete search alone:

```java
SolverConfig.builder().largeNeighbourhoodSearch(LargeNeighbourhoodSearch.OFF).build();
```

Scheduling is counted in nodes, so a fixed `restartRandomization` seed reproduces a run. The generators (`NeighbourhoodGenerator.Factory.RANDOM`, `COST_WEIGHTED`) are pluggable. Across 48 optimization instances and three seeds it kept every proved optimum at 1.8% more total time, and cut the cost of large instances that end without a proof, such as `Vrp-A-n32-k5` by up to 28%; some proofs past the grace period take a few seconds longer ([ADR-0065](adr/0065-large-neighbourhood-search-is-an-opt-in-wrapper-around-branch-and-bound.md), [ADR-0082](adr/0082-large-neighbourhood-search-is-on-by-default.md)).

## Local Search

`LocalSolver.Factory.INSTANCE` wires the local search pipeline:

```
NodeConsistency → AC3 → SumBounds → LinearBounds → CountValue → InverseArc → AmongValue → AtLeastN/AtMostN → CumulativeTimetable → GlobalCardinalityValue → LexBounds → MaxBounds → MinBounds → ElementDomains → TuplesGAC → ProductBounds → DivisionBounds → CircuitPropagation → DiffnCompulsoryParts → RegularDP → ReifiedPropagation → ImplicationPropagation → IndependentSubproblems → WalkSAT / LNS / (MinConflicts race TabuSearch)
```

The terminal solver is chosen automatically after preprocessing:
- **WalkSAT** — satisfaction only; used when all variable domains are boolean and the CSP has no `ExactlyOneConstraint` or `AtLeastNConstraint`
- **LargeNeighborhoodSearch** — optimization only; used when the CSP contains any `ExactlyOneConstraint`; enumerates destroy-repair moves over exactly-one slots
- **MinConflicts vs TabuSearch** — used otherwise for both satisfaction and optimization; `RaceLocalSolver` runs both concurrently and returns whichever finds a result first (a shared cancellation token stops the loser at its next search step) rather than picking one via a heuristic — a routing heuristic for this exact pair was tried and falsified before for a different pair of solvers (`BacktrackingSearch` vs `DomWdegLubySearch`)

Create a local solver and call `getLocalSolution` for satisfaction, or pass an objective for optimization:

```java
LocalSolver solver = LocalSolver.Factory.INSTANCE.createLocalSolver(
    10,                                  // maxAttempts: restarts from a fresh initial assignment
    1000,                                // maxSteps: min-conflicts steps per attempt
    RandomAssignmentFactory.INSTANCE     // or GreedyAssignmentFactory.INSTANCE
);

// Satisfaction
Optional<Assignment> solution = solver.getLocalSolution(csp);

// Optimization — returns the best assignment found across all attempts
Optional<Assignment> best = solver.getLocalSolution(csp, assignment ->
    assignment.getValue(cost).orElse(0.0));
```

**Initial assignment factories:**
- `RandomAssignmentFactory.INSTANCE` — assigns random values; good for diverse restarts
- `GreedyAssignmentFactory.INSTANCE` — minimises constraint violations greedily; good for a warm first attempt
- `FallbackAssignmentFactory` — uses a primary factory for the first N calls, then falls back to a secondary (e.g. greedy first attempt, random restarts thereafter)

```java
InitialAssignmentFactory factory = FallbackAssignmentFactory.builder()
    .primary(GreedyAssignmentFactory.INSTANCE)
    .primaryCount(1)
    .fallback(RandomAssignmentFactory.INSTANCE)
    .build();
```

## Constraint builder methods

An n-ary constraint works through its variables in the order they were created (variable index), whatever order its `Set` or `Map` iterates in, so a model searches the same way on every run at a fixed seed. A constraint whose meaning depends on position, such as `lexConstraint` or `circuitConstraint`, takes a `List` and keeps it as given ([ADR-0086](adr/0086-a-constraint-iterates-its-scope-in-variable-index-order.md)).

**Unary**
```java
builder.equalsConstraint(v, value)                          // v == value  (value must be Comparable<T>)
builder.notEqualsConstraint(v, value)                       // v != value  (value must be Comparable<T>)
builder.predicateConstraint(v, predicate)                   // predicate.test(v)
builder.comparatorConstraint(v, Operator.GEQ, value)        // v >= value  (Number types; also LT, GT, LEQ, EQ, NEQ)
builder.setMembershipConstraint(s, element)                 // element ∈ s  (set variable — Variable<Set<E>>; reify for a boolean membership indicator)
```

**Binary**
```java
builder.equalsConstraint(v1, v2)                            // v1 == v2
builder.notEqualsConstraint(v1, v2)                         // v1 != v2
builder.notEqualsChainConstraint(List.of(v1, v2, v3))       // v1 != v2, v2 != v3 (consecutive pairs)
builder.offsetConstraint(v1, offset, Operator.EQ, v2)       // v1 + offset == v2  (also LT, GT, LEQ, GEQ, NEQ)
builder.absoluteDifferenceConstraint(v1, v2, Operator.LEQ, bound)  // |v1 - v2| <= bound  (also EQ, GEQ, GT, LT, NEQ)
builder.elementConstraint(index, result, array)             // result = array[index]  (0-based; array is a fixed List<T>)
builder.elementVariableConstraint(index, result, vars)      // result = vars[index]   (0-based; vars is a List<Variable<T>>; use for permutation composition, channeling, etc.)
builder.comparatorConstraint(v1, Operator.LEQ, v2)          // v1 <= v2  (any Comparable type; also EQ, LT, GT, GEQ -- NEQ is rejected, use notEqualsConstraint)
builder.logicConstraint(b1, LogicOperator.OR,  b2)          // b1 || b2  (Boolean vars; AND, OR, XOR, NAND, NOR, XNOR)
builder.biPredicateConstraint(v1, v2, biPredicate)          // biPredicate.test(v1, v2)
builder.subsetConstraint(left, right)                       // left ⊆ right  (set variables — Variable<Set<E>>)
builder.disjointConstraint(left, right)                     // left ∩ right = ∅  (set variables)
builder.intersectionCardinalityConstraint(left, right, Operator.LEQ, 1)  // |left ∩ right| <= 1  (set variables; only LEQ/LT propagate)
builder.partitionConstraint(parts, universe)                 // parts jointly partition universe  (set variables; universe is fixed data)
```

**N-ary**
```java
builder.sumConstraint(Set.of(v1, v2, v3), Operator.EQ, 10)          // v1 + v2 + v3 == 10  (also LEQ, GEQ, etc.)
builder.sumConstraint(Set.of(v1, v2, v3), Operator.EQ, target)      // v1 + v2 + v3 == target  (target is a variable, not a constant)
builder.maxConstraint(Set.of(v1, v2, v3), Operator.LEQ, 10)         // max(v1, v2, v3) <= 10  (also EQ, GEQ, LT, GT)
builder.maxConstraint(Set.of(v1, v2, v3), Operator.EQ, target)      // max(v1, v2, v3) == target  (target is a variable, not a constant)
builder.minConstraint(Set.of(v1, v2, v3), Operator.GEQ, 0)          // min(v1, v2, v3) >= 0  (also EQ, LEQ, LT, GT)
builder.minConstraint(Set.of(v1, v2, v3), Operator.EQ, target)      // min(v1, v2, v3) == target  (target is a variable, not a constant)
builder.productConstraint(Set.of(v1, v2, v3), Operator.EQ, 24)      // v1*v2*v3 == 24  (EQ propagates for any signs; LEQ, GEQ require strictly positive domain mins)
builder.divisionConstraint(dividend, divisor, Operator.EQ, 3)        // dividend/divisor == 3  (also LEQ, GEQ; requires strictly positive domain mins for both)
builder.linearConstraint(Map.of(v1, 2, v2, 3), Operator.LEQ, 10)    // 2*v1 + 3*v2 <= 10  (weighted sum / linear)
builder.linearConstraint(Map.of(v1, 2, v2, 3), Operator.LEQ, target) // 2*v1 + 3*v2 <= target  (target is a variable, not a constant)
builder.linearBooleanConstraint(Map.of(b1, 2, b2, 3), Operator.LEQ, 10)     // weighted sum over Variable<Boolean> (true=coefficient, false=0)
builder.linearBooleanConstraint(Map.of(b1, 2, b2, 3), Operator.LEQ, target) // variable-target sibling
builder.countConstraint(Set.of(v1, v2, v3), value, Operator.EQ, 2)                    // number of variables equal to value == 2  (also LEQ, GEQ, etc.)
builder.countConstraint(Set.of(v1, v2, v3), value, Operator.EQ, target)               // number of variables equal to value == target  (target is a variable, not a constant)
builder.amongConstraint(Set.of(v1, v2, v3), Set.of(a, b), Operator.EQ, 2)             // number of variables with value in {a,b} == 2  (MiniZinc among)
builder.amongConstraint(Set.of(v1, v2, v3), Set.of(a, b), Operator.EQ, target)        // number of variables with value in {a,b} == target  (target is a variable, not a constant)
builder.inverseConstraint(List.of(f1, f2, f3), List.of(g1, g2, g3))                   // f[i]==j ↔ g[j]==i  (0-based values)
builder.globalCardinalityConstraint(Set.of(v1, v2, v3), Map.of(a, 2, b, 1))           // count(v, a)==2 AND count(v, b)==1  (open GCC)
builder.globalCardinalityRangeConstraint(Set.of(v1, v2, v3), Map.of(a, new GlobalCardinalityConstraint.OccurrenceRange(1, 2)))  // 1 <= count(v, a) <= 2  (GCC with occurrence ranges)
builder.nValueConstraint(Set.of(v1, v2, v3), count)                 // count == number of distinct values taken by v1,v2,v3 (count is a variable, so it can be minimized; MiniZinc nvalue)
builder.tuplesConstraint(Set.of(Valuation.of(...), ...))            // variable values must match one of the allowed tuples (order-independent)
builder.starredTuplesConstraint(Set.of(Map.of(v1, 1, v2, NaryStarredTuplesConstraint.STAR), ...))  // tuplesConstraint sibling with wildcard ("don't care") positions
builder.conflictTuplesConstraint(Set.of(Valuation.of(...), ...))    // tuplesConstraint's negative sibling: forbidden combinations, everything else implicitly allowed
builder.valueDisjunctionConstraint(Map.of(v1, 1, v2, 2))            // v1 == 1 OR v2 == 2  (at least one variable equals its own target value)
builder.valueConjunctionConstraint(Map.of(v1, 1, v2, 2), Operator.EQ)  // v1 == 1 AND v2 == 2  (also NEQ; every variable must meet its own target)
builder.increasingConstraint(List.of(v1, v2, v3))                   // v1 <= v2 <= v3  (MiniZinc increasing)
builder.decreasingConstraint(List.of(v1, v2, v3))                   // v1 >= v2 >= v3  (MiniZinc decreasing)
builder.orderedConstraint(List.of(v1, v2, v3), Operator.LT)         // v1 < v2 < v3  (any of LT/LEQ/GEQ/GT, chosen at runtime)
builder.lexConstraint(List.of(a1,a2), Operator.LEQ, List.of(b1,b2)) // [a1,a2] lex<= [b1,b2]  (MiniZinc lex_lesseq)
builder.lexChainConstraint(rows, Operator.LEQ)                      // rows (List<List<Variable>>) ordered lexicographically as ONE constraint (MiniZinc lex2 / XCSP3 <lex> matrix); opt-in, see ADR-0062
builder.allDiffConstraint(Set.of(v1, v2, v3))                       // all different
builder.allEqualConstraint(Set.of(v1, v2, v3))                      // all equal  (MiniZinc all_equal)
builder.notAllEqualConstraint(Set.of(v1, v2, v3))                   // not every variable equal (at least 2 distinct values); exact GAC, not just count > 1
builder.distinctVectorsConstraint(List.of(List.of(a1, a2), List.of(b1, b2)))  // every pair of equal-length vectors differs in at least one position
builder.cumulativeConstraint(starts, durations, resources, limit)    // resource-bounded scheduling (MiniZinc cumulative)
builder.cumulativeVariableConstraint(starts, durations, resources, limit)  // cumulative with variable durations/resource requirements (limit stays a fixed constant)
builder.disjunctiveConstraint(starts, durations)                     // unary-resource scheduling (no two tasks overlap); overload checking, edge-finding and detectable precedences, stronger than cumulativeConstraint(limit=1)
builder.binPackingConstraint(bin, weights, capacities)               // sum(weights[i] : bin[i]==b) <= capacities[b] for every bin b (pair with nValueConstraint over `bin` to minimize bins used; MiniZinc bin_packing_capa)
builder.atMostOneConstraint(Set.of(b1, b2, b3))                     // at most one boolean is true  (AC3 decomposition)
builder.atMostNConstraint(Set.of(b1, b2, b3), n)                    // at most n booleans are true
builder.atLeastNConstraint(Set.of(b1, b2, b3), n)                   // at least n booleans are true  (prefer for local search)
builder.atLeastNConstraintWithCounting(Set.of(b1, b2, b3), n)       // at least n booleans are true via carry-chain  (prefer for backtracking)
builder.exactlyOneConstraint(Set.of(b1, b2, b3))                    // exactly one boolean is true
builder.predicateConstraint(Set.of(v1, v2, v3), predicate)          // predicate.test(valuation) over a set of variables (a Predicate<Valuation>)
builder.circuitConstraint(List.of(s0, s1, s2))                      // Hamiltonian circuit: successors[i] is the node after node i, numbered from 0 (MiniZinc circuit)
builder.subCircuitConstraint(List.of(s0, s1, s2))                   // circuit through some nodes only: successors[i] == i means node i sits out (XCSP3 circuit / Choco subCircuit)
builder.diffnConstraint(xs, ys, widths, heights)                     // pairwise non-overlapping 2D rectangles; origin variables accept IntRangeDomain or IntervalDomain (MiniZinc diffn)
builder.diffnVariableConstraint(xs, ys, widths, heights)             // diffn with variable rectangle widths/heights (e.g. a rotation choice), not just fixed sizes
builder.regularConstraint(sequence, automaton)                       // sequence values must be accepted by the given DFA (MiniZinc regular); build the automaton with Automaton.of(numStates, initialState, acceptingStates, transitions)
```

**Reification**
```java
builder.reifyConstraint(b, constraint)                      // b <-> constraint  (b is true iff constraint is satisfied)
builder.impliesConstraint(b, constraint)                    // b -> constraint   (when b is true, constraint must hold)
```

