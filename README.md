# CSP — Constraint Satisfaction Problem Solver

[![Maven Central](https://img.shields.io/maven-central/v/io.github.rcrida/jcsp)](https://central.sonatype.com/artifact/io.github.rcrida/jcsp)

A Java library implementing classic AI algorithms for solving Constraint Satisfaction Problems (CSPs).

## 🧠 Why `jcsp`?

Traditional Java constraint satisfaction problem (CSP) solvers were designed over two decades ago. While powerful for single-threaded tasks, they rely heavily on **global mutable state**, **in-place arrays**, and **imperative trailing stacks**. This legacy architecture makes multi-threading dangerous, cloud integration clunky, and debugging a nightmare.

`jcsp` is built from scratch for **Modern Java (21+)**, reimagining constraint solving through a pure functional and immutable lens.

### 🚀 Key Architectural Advantages

* **Immutable Core Objects:** Variables, domains, solver assignments, and constraint objects are deeply immutable — safe to share across threads. Each `getSolutions()` stream must be consumed sequentially; for concurrent search, create independent solver instances per thread or use the built-in parallel local search restarts.
* **Parallel Local Search:** All local search restart attempts run concurrently via parallel streams, so increasing `maxAttempts` automatically exploits multiple CPU cores. Independent subproblems are also solved concurrently during both systematic and local search.
* **Lazy Streaming API:** `jcsp` exposes solutions as a native, lazy `Stream<Assignment>` rather than callbacks or blocking calls. Map, filter, limit, and collect solutions incrementally using standard Java Stream pipelines.
* **Isolated State Architecture:** Traditional solvers anchor their search to a single, mutable global state. In `jcsp`, the search engine passes lightweight, isolated state objects down the execution path, making search logic predictable and easy to test.
* **100% Instruction and Branch Coverage:** Every production code path is executed and every branch is covered by the test suite — enforced as a build gate by JaCoCo.

### 🛠️ The Architecture at a Glance

| Feature | Traditional Java Solvers | `jcsp` Solver |
| :--- | :--- | :--- |
| **State Model** | Stateful & Mutable (Trailing) | **Deeply Immutable Value Objects** |
| **Concurrency** | Dangerous / Requires Wrappers | **Immutable Core; Parallel Local Search Restarts** |
| **API Paradigm** | Imperative / Event Observers | **Functional / Lazy Streams** |
| **Java Baseline** | Legacy Compatibility (JDK 8/11) | **Modern Java Baseline (JDK 21+)** |
| **Best For** | Heavy, Monolithic CPU Grinds | **Cloud Microservices, Streaming APIs, Parallel Search** |

## Features

- **Multiple solving strategies**: backtracking search, tree solver, cutset conditioning, tree decomposition, and independent subproblem decomposition
- **Optimization**: branch-and-bound search via `createSolver(csp, objective)` — returns a `BoundSolver` whose `getSolution()` finds the global optimum and `getSolutions()` streams improving assignments. Solution-guided: each improving solution's values are tried first when branching thereafter, steering search back toward the best region found rather than re-deriving it value by value. For an integral `LinearObjective`, each new incumbent is also applied as a propagated *constraint* (`sum(c*v) <= incumbent - 1`), not merely as a pruning test — so every other propagator can compound with it, which is what lets optimality actually be proved rather than just reached. The *starting* incumbent comes from the satisfaction chain's own search, with Luby restarts and the structural decomposers behind it, and is then tightened by bounded "is there a solution costing at most *m*?" probes — worth three instances of the bundled corpus, because a plain branch-and-bound descent cannot abandon a bad one
- **Consistency preprocessing**: AC3 arc consistency, node consistency, AllDiff GAC (Régin 1994), SumBoundConstraint/SumVariableConstraint and LinearBoundConstraint/LinearVariableConstraint bounds propagation — with real value-level GAC for the `EQ` case over discrete domains via a forward-backward subset-sum DP, closing a gap plain bounds consistency can't (e.g. `x1∈{0,3}, x2∈{0,5}, x1+x2==4` looks achievable by range alone but no real combination reaches it) — LinearBooleanBoundConstraint/LinearBooleanVariableConstraint boolean-indicator weighted-sum propagation, CountConstraint and AmongConstraint value-set propagation, InverseConstraint arc consistency, AtLeastN/AtMostN/AtMostOne/ExactlyOne boolean forcing, NotAllEqualConstraint exact GAC, CumulativeConstraint/CumulativeVariableConstraint timetabling, energy-overload detection, and energetic reasoning — which, unlike timetabling, needs no task to have a compulsory part, so it still deduces on a resource whose tasks are all free to move, DisjunctiveConstraint edge-finding (Carlier & Pinson 1989; Vilim 2007) — a strictly stronger unary-resource propagator than timetabling alone, GlobalCardinalityConstraint/GlobalCardinalityVariableConstraint GAC (Régin 1996, flow-based), NValueConstraint bounds-consistency propagation, BinPackingConstraint per-bin load propagation, LexConstraint bounds propagation, MaxConstraint/MaxVariableConstraint and MinConstraint/MinVariableConstraint bounds propagation — with full value-level GAC for the variable-target `EQ` case — ProductConstraint/ProductVariableConstraint signed interval propagation — correct whatever the factor signs, with real value-level GAC for the `EQ` case over enumerable domains, which reaches what no interval rule can when a factor's domain excludes zero but its hull does not (`x * y == t` over `{-1, 1}`) — DivisionConstraint bounds propagation, NaryElementConstraint domain filtering, NaryTuplesConstraint/NaryStarredTuplesConstraint/NaryConflictTuplesConstraint table GAC (positive, wildcard, and negative tables — none needs an exponential complement or expansion, and positive tables use a bitset-indexed inverted support index for large instances), CircuitConstraint Hamiltonian propagation, DiffnConstraint/DiffnVariableConstraint compulsory-part propagation, RegularConstraint forward-backward DP propagation, IncreasingConstraint/DecreasingConstraint bounds consistency, ReifiedConstraint/ImplicationConstraint delegated propagation, and ParitySystemConstraint — Gaussian elimination over GF(2) on the tables that state parity equations, found automatically so an inconsistent parity system is refuted without search ([ADR-0055](docs/adr/0055-parity-tables-are-reasoned-about-jointly-as-a-gf2-system.md)), PigeonholeConstraint — a matching over the holes that clauses and at-most-one constraints leave their pigeons, found automatically so more pigeons than holes is refuted without search ([ADR-0056](docs/adr/0056-pigeonholes-are-counted-as-an-all-different-over-hole-choices.md)), and systems of two or more equalities over 0/1 variables — solved once by LLL lattice reduction and enumeration and posted as a table of their solutions or a refutation, found automatically so a market-split instance is decided without search ([ADR-0059](docs/adr/0059-binary-equality-systems-are-solved-jointly-by-lattice-reduction.md)) — all run in a combined fixpoint loop so each propagator benefits from the others' reductions
- **Flexible constraint types**: unary, binary (equals, not-equals, offset, comparator, logic, element over fixed array, absolute-difference, division, predicate, tuples, subset, disjoint, intersection-cardinality), and n-ary (AllDiff, AllEqual, NotAllEqual, AtMostOne, AtLeastN, AtMostN, ExactlyOne, Sum, Product, Linear, Count, Among, Inverse, GlobalCardinality, NValue, Cumulative (fixed and variable durations/resources), Disjunctive, BinPacking, Max, Min, Element over variables, Tuples (positive, wildcard/starred, and negative/conflict), ValueDisjunction (`OR(v_i == target_i)`), ValueConjunction (`AND(v_i <op> target_i)`), Increasing, Decreasing, Lex, predicate, Circuit, Diffn, Regular)
- **Boolean domain**: `BooleanDomain` for modelling binary assignment problems (e.g. timetabling as a 0-1 matrix)
- **Functional style**: immutable value objects, composable solver decorators, and a lazy `Stream<Assignment>` API throughout
- **Solver configuration**: `createSolver(csp, config)` takes an optional `SolverConfig` builder bundling search limits, cancellation, nogood-learning behavior, and restart randomization. `SolverLimits` caps work by node count and/or wall-clock time. From `getSolution()`, **`Optional.empty()` means a proof that no solution exists** and every early stop throws an `InconclusiveSearchException` instead — `LimitExceededException`, `SolverCancelledException` or `RestartsExhaustedException`, each carrying `Statistics` — so a caller can never mistake "ran out of budget" for "refuted". `getSolutions()` truncates the stream silently instead. A `Cancellation` token lets a caller stop a solve from outside — e.g. from a `SolverListener` callback — mirroring the same silent-except-one-throw-site behavior. `nogoodLearningEnabled` is a tri-state `Boolean` — unset (the default) means CDCL is **off**, measured as a net cost on the bundled corpus; pass `true` to opt in or `false` to pin it off explicitly
- **Heuristics**: dom/wdeg variable ordering with Luby restarts (Boussemart et al. 2004) for *both* terminal solvers, deciding a small cycle cutset first where the constraint graph has one — replaceable wholesale via `SolverConfig.variableSelectorFactory` where domain size is a poor guide to what to decide first; LCV value ordering, which earliest-first was measured against and did not displace; and Minimum Degree variable elimination for tree decomposition
- **Restarts that actually diversify**: solution-guided phase saving replays the deepest path reached so each restart resumes rather than rediscovers — but the deepest path is not necessarily a *completable* one, so after 32 restarts without new progress both the accumulated constraint weights and the remembered path are discarded, making the restarts independent draws again. Worth two otherwise-unsolvable instances of the bundled corpus
- **Fail-driven restarts for optimization**: `BranchAndBoundSolver` abandons a run after a growing number of failed candidates (50 × 1.3^(k-1)) and starts again from the root, carrying the incumbent, constraint weights and remembered path. This moves the search around the neighbourhood of the incumbent instead of exhausting one frozen prefix — `TravellingSalesman-20-30-00` reaches its optimum of 104 (from 112) and `QuadraticAssignment-bur26a` improves by up to ~20% on most seeds. The cutoff grows without bound, so a drained `getSolutions()` stream is still a proof of optimality; the price is that some proofs take 2-3× longer. Variables that propagation has already forced to a single value are assigned together in one step rather than a search node each, which is what let `bur26a` improve by about 17-21% on all three seeds measured. See [ADR-0051](docs/adr/0051-fail-driven-restarts-for-branch-and-bound.md) and [ADR-0052](docs/adr/0052-assign-propagation-forced-variables-in-one-step.md)
- **Restart nogoods**: when `DomWdegLubySearch` abandons a run at its restart budget it remembers the branches it had already refuted as short nogoods, so later runs do not refute them again — which is what lets it prove an unsatisfiable instance that spends its restarts re-refuting one space. They are dropped again if they stop doing work (`SolverConfig.restartNogoods`, adaptive by default; see [ADR-0057](docs/adr/0057-restart-nogoods-adaptively-kept-by-the-hits-they-score.md))
- **Restart randomization**: `DomWdegLubySearch` reseeds its variable-selector tie-breaking once per Luby restart from a `RestartRandomization`, giving restart diversification a controlled, seedable source instead of an accidental one. `SolverConfig` defaults to a fresh random seed per config (so search behavior isn't reproducible run-to-run unless you pin one); pass `RestartRandomization.seeded(fixedSeed)` for reproducible randomized search or `RestartRandomization.NONE` for fully deterministic tie-breaking
- **Nogood learning**: both terminal solvers — `DomWdegLubySearch` (satisfaction) and `BranchAndBoundSolver` (optimization) — record a learned nogood (a partial assignment guaranteed to fail) on every domain wipeout, explained as a byproduct of the same propagation pass that detects the wipeout (no separate re-derivation pass); future search nodes whose assignment subsumes a learned nogood are pruned immediately, and nogoods persist across Luby restarts (satisfaction) or across the whole search (optimization). Nogood bookkeeping is cached across search nodes, so a growing nogood set pays for itself in pruning power without a matching rise in per-node overhead
- **Local search**: `LocalSolver.Factory.INSTANCE` wires the full pipeline (NC + AC3 + bounds/value propagation → independent subproblem decomposition → terminal solver) and supports both satisfaction and optimization. Terminal solver is auto-selected: WalkSAT for all-boolean satisfaction CSPs without counting constraints, LargeNeighborhoodSearch for optimization with `ExactlyOneConstraint`s, and otherwise `RaceLocalSolver` runs MinConflicts and TabuSearch concurrently and returns whichever finds a solution first. All `maxAttempts` restarts run in parallel; independent subproblems are also solved concurrently. Seeded by `RandomAssignmentFactory`, `GreedyAssignmentFactory`, or `FallbackAssignmentFactory` for hybrid restart strategies
- **Tabu search**: `TabuSearchSolver` extends min-conflicts move selection with a short-term memory that forbids reverting a variable to the value it just held for `tabuTenure` steps, unless doing so strictly improves on the best total conflict weight seen so far this attempt (the aspiration criterion) — breaks the two-step cycles plain min-conflicts can get stuck repeating
- **Reification**: `ReifiedConstraint` (`b <-> body`) and `ImplicationConstraint` (`b -> body`) introduce boolean indicator variables that capture constraint satisfaction — enables soft constraints, counting satisfaction, and conditional constraints via `csp.reifyConstraint(b, constraint)` and `csp.impliesConstraint(b, constraint)`. Both propagate: once the indicator is forced `true`, a `Propagatable` body's own propagation is delegated to directly (so `b <-> AllDiff(...)` or `b -> Sum(...) == k` narrow domains, not just check the final assignment), and the indicator itself is narrowed when that's sound
- **Real-valued variables**: `IntervalDomain` represents a continuous `[min, max]` range of `double`s. `SumBoundConstraint`, `SumVariableConstraint`, `LinearBoundConstraint`, `LinearVariableConstraint`, `UnaryComparatorConstraint`, `BinaryComparatorConstraint`, `BinaryOffsetConstraint`, `AbsoluteDifferenceConstraint`, `DivisionConstraint`, `ProductConstraint`, `LexConstraint`, `MaxConstraint`, `MinConstraint`, `CumulativeConstraint`, `DiffnConstraint` (origin variables), and `IncreasingConstraint`/`DecreasingConstraint` all propagate over interval bounds, so many continuous problems are solved entirely by propagation. `ReifiedConstraint`/`ImplicationConstraint` get the same interval narrowing indirectly, by delegating to a `Propagatable` body once their indicator is resolved. `UnaryPredicateConstraint`, `BinaryPredicateConstraint`, `PredicateConstraint`, and `NaryElementConstraint` also accept `IntervalDomain` variables (no dedicated interval propagation, but resolved correctly via search plus the final satisfaction check)
- **Continuous optimization**: `createSolver(csp, objective)` auto-detects `IntervalDomain` variables and explores their feasible region via `BisectionConditioningSolver` — recursively bisecting intervals to within `DEFAULT_BISECTION_EPSILON (1e-3)`, repropagating bounds at each step, then filtering the resulting feasible points by the objective; `getSolution()` returns the global optimum and `getSolutions()` streams improving assignments
- **Set variables**: `SetIntervalDomain` models a set-CP variable — a `[lowerBound, upperBound]` "set interval" under subset ordering plus an independent cardinality range, rather than enumerating every candidate subset. `SubsetConstraint`, `DisjointConstraint`, and `IntersectionCardinalityConstraint` propagate over it; `createSolver` auto-detects set variables and runs real backtracking search (`SetBranchingSolver`) in both the satisfaction and optimization chains for whatever a propagation-only pass can't fully resolve
- **XCSP3 instance parsing**: `Xcsp3Parser.parse(Path)` reads an [XCSP3](https://xcsp.org) instance file directly into a `ConstraintSatisfactionProblem` (plus an optional objective for COP instances), covering integer and symbolic (string-valued) variable domains, `intension` (a chain of shape recognizers maps common patterns — comparisons, `and`/`or`, `add`/`mul`/`dist`/`neg`/`sub`/`div`/`mod`, `in`/`notin`, `iff`/`xor`, n-ary `eq` — onto dedicated propagating constraints rather than an opaque predicate; anything else small enough is compiled into an extensional table with real GAC, and only what exceeds that is left to a general-expression evaluator, over one or two variables; a wider unrecognized expression fails parsing), `extension`, `allDifferent` (including the multi-list "distinct vectors" form), `allEqual`, `sum`, `count`/`among`, `minimum`/`maximum`, `element`, `ordered`, `lex`, `cumulative` (fixed and variable durations/resources), `noOverlap` (1D via real edge-finding; 2D via compulsory-part propagation plus two redundant per-axis cumulative projections, whose capacity and per-rectangle energy are read off the instance's own strip-width and rotation constraints rather than guessed from domain bounds), `circuit`, `binPacking`, `regular`, `mdd`, `channel`, `instantiation`, `clause` (SAT), and single-variable/sum-type/maximum-type objectives. Verified against a bundled 85-instance corpus from the real XCSP3 competition archive, cross-checked with `org.xcsp.parser.callbacks.SolutionChecker` for independent solution verification

## Usage

```java
ConstraintSatisfactionProblemBuilder builder = ConstraintSatisfactionProblem.builder();
Variable<Integer> v1 = builder.createVariable("v1", IntRangeDomain.of(1, 3));
Variable<Integer> v2 = builder.createVariable("v2", IntRangeDomain.of(1, 3));
Variable<Integer> v3 = builder.createVariable("v3", IntRangeDomain.of(1, 3));

ConstraintSatisfactionProblem csp = builder
    .allDiffConstraint(Set.of(v1, v2, v3))
    .build();

Solver.Factory.INSTANCE.createSolver(csp).getSolutions().forEach(System.out::println);
```

### Optimization

Pass a `ToDoubleFunction<Assignment>` as the objective to minimise. `createSolver(csp, objective)` returns a `BoundSolver`: call `getSolution()` for the global optimum or `getSolutions()` for the full improving stream. The objective is called on partial assignments during branch-and-bound pruning, so unassigned variables must be handled gracefully (e.g. with `orElse`):

```java
// Returns the assignment with the minimum cost
Optional<Assignment> best = Solver.Factory.INSTANCE.createSolver(csp, assignment ->
    assignment.getValue(x).orElse(0) + assignment.getValue(y).orElse(0)).getSolution();

// Returns a stream of improving assignments; the last element is the global optimum
Solver.Factory.INSTANCE.createSolver(csp, objective).getSolutions().forEach(System.out::println);
```

### Real-valued variables

`IntervalDomain` models a continuous `[min, max]` range of `double`s. The following constraint types support `IntervalDomain` variables and propagate over interval bounds using interval arithmetic:

- `SumBoundConstraint` / `LinearBoundConstraint` (with a `Double` bound), `SumVariableConstraint` / `LinearVariableConstraint` (target-based) — linear arithmetic propagation
- `UnaryComparatorConstraint` — clips a single interval variable's bounds (e.g. `x >= 3.0`)
- `BinaryComparatorConstraint` — clips both variables' bounds relative to each other (e.g. `x <= y`)
- `BinaryOffsetConstraint` — clips bounds accounting for the offset (e.g. `x + 3.0 == y`)
- `AbsoluteDifferenceConstraint` — clips bounds symmetrically for `LEQ`/`LT` (`x ∈ [y.min−d, y.max+d]`); detects infeasibility for `EQ` and `GEQ`/`GT` (e.g. `|x - y| <= 2.0`)
- `LexConstraint` — clips the first non-forced-equal position's lesser upper bound and greater lower bound
- `CumulativeConstraint` — event-based timetabling propagator; start variables may be `Variable<Double>` with `IntervalDomain` (continuous scheduling) or `Variable<Integer>` with `IntRangeDomain` (integer scheduling); durations, resources, and limit are `double` in both cases
- `IncreasingConstraint` / `DecreasingConstraint` — bounds consistency over a whole chain in one pass each direction (e.g. `x <= y <= z`); generic over any `Comparable<T>`, not just numeric types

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

### Continuous optimization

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

### Set variables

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

### XCSP3 parsing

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
what it means. See [ADR-0034](docs/adr/0034-tabulating-small-scope-intension-constraints.md).

An intension that no recognizer matches and that is too large to tabulate falls back by the number
of variables it names: one becomes a `UnaryPredicateConstraint`, which node consistency filters
completely, and two a `BinaryPredicateConstraint`, which arc consistency revises. Three or more
fail parsing with `UnsupportedXcsp3ConstraintException`, since a predicate over them could be
checked only once every variable is assigned. See
[ADR-0067](docs/adr/0067-unrecognized-wide-intensions-fail-parsing.md).

### Solver configuration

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

**Nogood learning (CDCL)** — both terminal solvers (`DomWdegLubySearch` for satisfaction, `BranchAndBoundSolver` for optimization) can learn a nogood on every domain wipeout, which pays off when learned nogoods get reused later in the search. **It is off by default**, because measurement says they mostly are not reused: across the bundled 85-instance XCSP3 corpus, enabling learning solved exactly the same instances as disabling it (72 of 85 when that was measured; the corpus baseline has since risen independently of this setting) while costing wall-clock on those that do solve (18 faster without it, 14 unaffected, none reliably slower), and `ChessboardColoration-07-07` only reaches `OPTIMUM FOUND` without it. See [ADR-0030](docs/adr/0030-nogood-learning-is-not-cdcl.md) for why the clauses essentially never fire. Pass `nogoodLearningEnabled(true)` to opt in, or `false` to pin it off explicitly — dom/wdeg variable-ordering weight updates (satisfaction chain) and incumbent-bound pruning (optimization chain) are both unaffected, since they're separate mechanisms:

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

**Restart nogoods** — a run cut off at its budget records the branches it had already refuted, so the next run does not refute them again. The default, `RestartNogoods.ADAPTIVE`, records nogoods of up to 8 decisions and, after 10,000 backtracks, keeps them only if they have pruned or refuted at least once per 100 backtracks. That is what lets an unsatisfiable instance whose restarts re-refute the same space finish, while a satisfiable one that merely needs a lucky restart mostly escapes the cost. Choose differently with:

```java
SolverConfig.builder().restartNogoods(RestartNogoods.NONE).build();            // off
SolverConfig.builder().restartNogoods(RestartNogoods.always(8)).build();       // never dropped
SolverConfig.builder().restartNogoods(RestartNogoods.adaptive(8, 10_000, 0.01)).build();
```

They are independent of `nogoodLearningEnabled`, which concerns nogoods learned from each conflict, and like it they never change which assignments the search may visit.

**Variable ordering** — both terminal solvers order the variables they branch on with dom/wdeg plus last-conflict reasoning. When the constraint graph has a small cycle cutset — at most 10% of its variables, whose removal leaves a forest — those variables are decided first, still ranked by dom/wdeg, since once they are fixed arc consistency finishes the rest without backtracking. Elsewhere this is plain dom/wdeg; `AdaptiveVariableSelector.Factory.DOM_WDEG` asks for plain dom/wdeg everywhere. Variables with equal dom/wdeg ratios are told apart by a `TieBreak`: by default the one in the most constraints during the first run, and a random one after that. To choose another, pass a `TieBreak.Factory` to `AdaptiveVariableSelector.Factory.cutsetFirst` or `domWdeg`. For example, `cutsetFirst(TieBreak.Factory.RANDOM)` breaks every tie at random, as 5.0.0 did. `TieBreak.Factory` also offers `FIRST`, `maxDegree`, `mostConnected` and `firstRun`, which compose, or implement `TieBreak` yourself. `variableSelectorFactory` replaces the ordering wholesale, for a problem where domain size is a poor guide to what is worth deciding first:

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

`LEAST_CONSTRAINING` (the default), `DOMAIN_ORDER`, `REVERSED_DOMAIN_ORDER` and `ALTERNATING` are provided; `reversed(...)` and `cycle(...)` combine any factories, including your own. A factory because an order may keep per-search state, and its `DomainValuesOrderer` is told of each restart through `onRestart`. No order has been shown to win everywhere, which is why the default has not changed: a reversed order proves capacity-packing instances several times faster, but a corpus-wide run with a restart-alternating order was slower overall and the cause was not pinned down ([ADR-0063](docs/adr/0063-value-order-is-a-setting-not-a-default.md)). Like variable ordering, it changes only the order assignments are visited in, never which are reachable.

**Large neighbourhood search** — off by default. For a large optimization problem where the incumbent is the bottleneck, `largeNeighbourhoodSearch` interleaves small searches around the incumbent (fix most variables, free a few, search under the objective cut) with the complete search, which still decides optimality:

```java
SolverConfig.builder().largeNeighbourhoodSearch(LargeNeighbourhoodSearch.DEFAULT).build();
```

Scheduling is counted in nodes, so a fixed `restartRandomization` seed reproduces a run. The generators (`NeighbourhoodGenerator.Factory.RANDOM`, `COST_WEIGHTED`) are pluggable. On the bundled corpus it cut `Vrp-A-n32-k5`'s cost by 30% and kept every proved optimum, at about 3% more total time ([ADR-0065](docs/adr/0065-large-neighbourhood-search-is-an-opt-in-wrapper-around-branch-and-bound.md)).

### Constraint builder methods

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
builder.elementConstraint(index, result, array)             // result = array[index]  (1-based; array is a fixed List<T>)
builder.elementVariableConstraint(index, result, vars)      // result = vars[index]   (1-based; vars is a List<Variable<T>>; use for permutation composition, channeling, etc.)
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
builder.inverseConstraint(List.of(f1, f2, f3), List.of(g1, g2, g3))                   // f[i]==j ↔ g[j-1]==i+1  (MiniZinc inverse; 1-based values)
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
builder.circuitConstraint(List.of(s0, s1, s2))                      // Hamiltonian circuit: successors[i] is the 1-indexed next node after node i+1 (MiniZinc circuit)
builder.subCircuitConstraint(List.of(s0, s1, s2))                   // circuit through some nodes only: successors[i] == i+1 means node i+1 sits out (XCSP3 circuit / Choco subCircuit)
builder.diffnConstraint(xs, ys, widths, heights)                     // pairwise non-overlapping 2D rectangles; origin variables accept IntRangeDomain or IntervalDomain (MiniZinc diffn)
builder.diffnVariableConstraint(xs, ys, widths, heights)             // diffn with variable rectangle widths/heights (e.g. a rotation choice), not just fixed sizes
builder.regularConstraint(sequence, automaton)                       // sequence values must be accepted by the given DFA (MiniZinc regular); build the automaton with Automaton.of(numStates, initialState, acceptingStates, transitions)
```

**Reification**
```java
builder.reifyConstraint(b, constraint)                      // b <-> constraint  (b is true iff constraint is satisfied)
builder.impliesConstraint(b, constraint)                    // b -> constraint   (when b is true, constraint must hold)
```

## Solver Chain

`Solver.Factory.INSTANCE` builds two distinct chains, each returning a `BoundSolver`:

**Satisfaction** (`createSolver(csp)`):
```
NodeConsistency → PropagationFixpoint(AC3 ↔ AllDiff GAC ↔ SumBounds ↔ LinearBounds ↔ CountValue ↔ InverseArc ↔ AmongValue ↔ AtLeastN/AtMostN ↔ CumulativeTimetable ↔ GlobalCardinalityValue ↔ LexBounds ↔ MaxBounds ↔ MinBounds ↔ ElementDomains ↔ TuplesGAC ↔ ProductBounds ↔ DivisionBounds ↔ CircuitPropagation ↔ DiffnCompulsoryParts ↔ RegularDP ↔ ReifiedPropagation ↔ ImplicationPropagation ↔ SetBounds)
    → SetBranching (set variables only) → IndependentSubproblems → TreeDecomposition → CutsetConditioning
    → TreeSolver / DomWdegLubySearch(dom/wdeg + Luby restarts + MAC + nogood learning)
```
For problems with `IntervalDomain` variables the fixpoint snaps non-singleton intervals to their midpoints, giving one concrete solution. `IntervalDomain` and `SetIntervalDomain` (set) variables are handled independently — a CSP can freely mix both kinds.

**Optimization** (`createSolver(csp, objective)`):
```
NodeConsistency → PropagationFixpoint → SetBranching (set variables only)
    → BranchAndBound(MAC + full propagator fixpoint + nogood learning)
         └─ first solution: the satisfaction chain's own search, bounded
```
`BranchAndBound` does not find its own starting incumbent. It asks an `IncumbentSeeder`, and the chain supplies one built over the satisfaction chain's search — so the first solution comes with Luby restarts, phase saving and the structural decomposers, none of which branch-and-bound has. Its own search then takes over from that incumbent, so every later solution is still branch-and-bound's and a drained stream is still a proof of optimality. The seeder then tightens the incumbent with bounded probes ("is there a solution costing at most *m*?", descending by eighths of the gap) and stops at the first probe that is neither satisfied nor refuted — which is why the three-way `InconclusiveSearchException` distinction above is load-bearing rather than cosmetic. Withheld entirely when the problem has an `IntervalDomain` variable.

`SetBranchingSolver` handles set variables via real branch-and-backtrack search rather than snapping — an arbitrary choice among a set variable's undetermined elements isn't safe to treat as "close enough", unlike a numeric midpoint. `BranchAndBound` is the terminal solver unconditionally, including when the problem has `IntervalDomain` variables — like `DomWdegLubySearch` below, it folds a `NogoodStore` into its own search, so a domain wipeout's explanation (when one can be derived) is recorded and reused for the rest of the search; this is orthogonal to its own incumbent-bound pruning (`objective(partial) >= incumbent`), since a nogood records a genuine constraint violation while the bound cut records cost dominance relative to the current incumbent. Discrete variables are always decided before any continuous one: `BranchAndBoundSolver` recognises when every discrete variable is pinned but `IntervalDomain` ones remain open, then resolves them itself — via an exact fast path (reusing an LP relaxation, see below) when possible, falling back to `BisectionConditioningSolver` (bisecting the widest interval to within `DEFAULT_BISECTION_EPSILON`, repropagating bounds at each step) as an internal subroutine otherwise.

Passing a `LinearObjective` (an explicit `constant + Σ(coefficient·variable)` objective, in place of a plain lambda) unlocks a real LP relaxation, built and solved with [ojAlgo](https://www.ojalgo.org/) from the CSP's linear constraints and variable bounds: a strictly tighter per-node pruning bound, most-fractional-variable branching, and the exact fast path mentioned above for continuous variables once every discrete one is decided. See the Solver-Chain-adjacent Javadoc on `BranchAndBoundSolver` for the full mechanism.

`PropagationFixpoint` runs a combined fixpoint loop over the propagators relevant to the given problem (AllDiff GAC, GCC, cumulative timetabling, table GAC, element domain filtering, bounds propagators, AC3, nogood checking, and more) — each can expose new reductions the others exploit. Only propagators whose constraint type is actually present are run: AC3 only when the problem has binary or binary-decomposable constraints, nogood checking only when nogood learning is enabled, and so on for every other propagator, so a problem with only a handful of constraint types never pays for the rest. Many highly-constrained problems (e.g. Zebra, Sudoku, MagicSquare) are solved entirely by propagation without any backtracking. During search, this same filtered propagator set is run to global fixpoint at every search node — not just during preprocessing.

`DomWdegLubySearch` — the terminal solver for general CSPs — combines **dom/wdeg variable ordering** (Boussemart et al. 2004) with **Luby restarts**. Each constraint starts with weight 1; domain wipeouts during MAC inference increment the weights of active constraints on the failing variable. The selector then picks `argmin(domainSize / weightedDegree)`, steering search away from costly regions. On every domain wipeout the failing assignment is also explained — as a byproduct of the same propagation pass that detected the wipeout, not a separate re-derivation pass — and the resulting nogood is recorded in a shared `NogoodStore`; later candidate assignments that subsume a learned nogood are pruned before consistency checking. `getSolutions()` returns a lazy stream of all solutions with accumulated weight learning; `getSolution()` applies Luby restarts — the failure budget follows 1, 1, 2, 1, 1, 2, 4, … (×`DEFAULT_LUBY_UNIT = 100`) and both weights and learned nogoods are preserved across restarts, while the variable selector's tie-breaking is reseeded fresh from `RestartRandomization` each restart (see **Restart randomization** above). `BranchAndBoundSolver` (see the optimization chain above) mirrors this same `NogoodStore` wiring in its own recursive search.

Tree decomposition uses a domain-aware clique size limit (`d^targetTreewidth`, capped at 10,000) and is skipped when: the estimated tree complexity exceeds the search space, the constraint graph minimum degree ≥ targetTreewidth (guaranteeing the decomposer would fail), or when preprocessing fully determines the solution. When preprocessing produces all-singleton domains the solver short-circuits and returns the forced assignment directly without invoking any downstream stages. The cap is checked as each elimination bag is built, so a decomposition too wide to use is declined before anything else is paid for, and both elimination and the clique enumeration check the `Cancellation` — a cap alone is not a time bound, since a capped clique count is unbounded and each combination costs a full consistency pass. Once a problem has been decomposed, the tree solver's answer is final: an empty result proves the problem unsatisfiable rather than falling back to the general search. Cutset conditioning applies a practical three-tier complexity guard before conditioning; `getSolution()` fans each cutset assignment's tree solve out to a virtual thread and returns the first successful result, exploiting the independence of conditioned subproblems.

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

## Installation

```xml
<dependency>
    <groupId>io.github.rcrida</groupId>
    <artifactId>jcsp</artifactId>
    <version>6.0.0</version>
</dependency>
```

jcsp pulls in [ojAlgo](https://www.ojalgo.org/) (MIT-licensed) as a transitive compile-scope dependency, used for the LP relaxation behind `LinearObjective`-driven optimization (see above), and [xcsp3-tools](https://github.com/xcsp3team/XCSP3-Java-Tools) (MIT-licensed) as a transitive compile-scope dependency, used for `Xcsp3Parser` (see above).

### Upgrading from 5.1

6.0.0 reorganises packages so that each depends only on those below it, with no cycles, and splits `solver` into subpackages. Behaviour is unchanged; most code only needs its imports updated:

| Type | Was in `io.github.rcrida.jcsp.` | Now in `io.github.rcrida.jcsp.` |
|---|---|---|
| `Cancellation` | `solver` | `control` |
| `SolverLimits`, `Statistics` | `assignments` | `control` |
| `Assignment`, `NogoodStore` | `assignments` | `search` |
| `SolverListener`, `SearchTreeListener`, `PropagationListener`, `OptimizationListener`, `LocalSolverListener` | `solver.listener` | `search.listener` |
| `Propagatable`, `PropagationResult` | `consistency` | `constraints` |
| `Arc` | `consistency.arc` | `constraints.binary` |
| `DomainOverlay` | `consistency` | `domains` |
| `Inference` | `consistency` | `solver` |
| `AssignmentDomain` | `domains` | `solver.tree.decomposition` |
| `LocalSolver`, `LocalSolverConfig`, `MinConflictsSolver`, `TabuSearchSolver`, `WalkSATSolver`, `RaceLocalSolver`, `IndependentSubproblemLocalSolver`, `LargeNeighborhoodSolver`, `SetDomainMoves` | `solver` | `solver.local` |
| `InitialAssignmentFactory`, `RandomAssignmentFactory`, `GreedyAssignmentFactory`, `FallbackAssignmentFactory` | `solver.assignmentfactory` | `solver.local.assignmentfactory` |
| `BranchAndBoundSolver`, `NeighbourhoodSearchSolver`, `BoundedFirstSolution`, `IncumbentSeeder`, `ObjectiveCut`, `BisectionConditioningSolver` | `solver` | `solver.optimization` |
| `LpBound`, `LpModelBuilder` | `solver.lp` | `solver.optimization.lp` |
| `LargeNeighbourhoodSearch`, `NeighbourhoodSchedule`, `NeighbourhoodGenerator`, `NeighbourhoodRoot`, `DecisionSource` | `solver.neighbourhood` | `solver.optimization.neighbourhood` |
| `DomWdegLubySearch`, `RestartSchedule`, `RestartNogoods` | `solver` | `solver.backtrackingsearch` |
| `FixpointPropagation`, `PropagationFixpointSolver`, `NodeConsistentSolver`, `SetBranchingSolver` | `solver` | `solver.propagation` |

`Solver`, `BoundSolver`, `SolverConfig`, `LinearObjective`, `RestartRandomization` and the exceptions stay in `solver`; `Valuation` stays in `assignments`.

Signature changes:
- **`PropagationResult.feasible(domains)`** takes no reason: a feasible result never carried one.
- **`MAC`** takes a `Valuation` and no longer implements `Inference`; `MAC.INSTANCE` is typed `MAC`.
- **Removed:** `Arc.toAssignment`.

### Upgrading from 5.0

Nothing is removed and no signature changes. One behaviour change is visible to code that reads a starred table: `NaryStarredTuplesConstraint.getTuples()` now returns each tuple with only its non-starred cells, a scope variable it leaves out being starred there, where it used to map every scope variable and use `STAR` for the starred ones. `NaryStarredTuplesConstraint.of(tuples)` and `starredTuplesConstraint` still accept `STAR` entries; `of(scope, tuples)` takes the sparse form directly. On a wide table that stars most of each row this is far smaller: one competition instance went from exhausting an 8GB heap to parsing.

### Upgrading from 4.x

Values a solve stores, and values a constraint is judged on, are now a `Valuation`: a variable→value mapping and nothing else. An `Assignment` is a `Valuation` plus the solve's statistics, listener and cancellation, so code passing assignments in still compiles; code that names the type it gets back, or implements a constraint, may not.

- **`Constraint.isSatisfiedBy` takes a `Valuation`.** A custom `Constraint` must override `isSatisfiedBy(Valuation)`. Calling it with an `Assignment` is unchanged.
- **`predicateConstraint` takes a `Predicate<Valuation>`.** A lambda passed inline compiles unchanged; a predicate held in a `Predicate<Assignment>` variable no longer fits.
- **Table tuples are valuations.** `tuplesConstraint` and `conflictTuplesConstraint` accept `Set<? extends Valuation>`, so `Assignment.of(...)` tuples still compile, but `Valuation.of(...)` holds no statistics and halves a large table's memory. `NaryTuplesConstraint.getTuples()` and `NaryConflictTuplesConstraint.getConflicts()` return `Set<Valuation>`.
- **`AssignmentDomain` is a `DiscreteSetDomain<Valuation>`**, for code that reads tree decomposition's clique values.
- **Removed:** `Assignment.ofTrusted` (use `Assignment.builder()`, which no longer copies, or `toBuilder()` to carry an assignment's statistics, listener and cancellation over) and `Assignment.extractPartialAssignment` (use `partialValuation`, which holds the same entries and compares equal).
- **Deprecated:** `TreeSolver`'s four-argument constructor; pass the solve's `Statistics`.

Statistics now count tree-structured search, which they used to miss, and no longer double once per independent component when component solutions merge, so node counts may differ from 4.x.

### Upgrading from 4.2

One source-incompatible change, reachable only by naming the domain type rather than calling its factory, which is why this is a minor release rather than a major one:

- **`IntRangeDomain` is now just the factory.** `IntRangeDomain.of(min, max)` returns a `NumericSetDomain<Integer>` whose values are the range: it iterates as an array, tests membership by its bounds, narrows by slicing without copying, and prints as `[min..max]`. Passing it straight to `createVariable`, or holding it as a `Domain<Integer>`, `NumericDomain<Integer>` or `DiscreteDomain<Integer>`, compiles unchanged. Declaring a variable or field as `IntRangeDomain`, calling `new IntRangeDomain(...)`, or testing `instanceof IntRangeDomain` no longer compiles: use `NumericSetDomain<Integer>` or one of its interfaces. Code compiled against 4.2 must be recompiled, since the factory's return type changed.

One behaviour change worth noting even though it compiles: an XCSP3 `<intension>` over three or more variables that no recognizer matches and that is too large to tabulate now fails parsing with `UnsupportedXcsp3ConstraintException`, naming the constraint and its expression. It used to become a `PredicateConstraint` checked only once every variable was assigned, which prunes nothing, so such an instance parsed but rarely solved. See [ADR-0067](docs/adr/0067-unrecognized-wide-intensions-fail-parsing.md).

### Upgrading from 3.x

Variables are now issued by the problem they belong to, and the deprecated search-space statistic is gone.

- **Create variables through the builder.** `ConstraintSatisfactionProblem.builder().createVariable(name, domain)` issues the variable and registers its domain in one call, from a `Variable.Factory` the builder owns; the built problem keeps that factory, and `toBuilder()` continues its index space. `Variable.Factory` is now a class, and `Variable.Factory.INSTANCE` is removed — code that made variables with `Variable.Factory.INSTANCE.create(name)` should use `createVariable`, or `new Variable.Factory()` where there is no builder to own one. See [ADR-0060](docs/adr/0060-problem-scoped-indexed-variables.md).
- **Variables are equal only to themselves.** A factory rejects a name it has already issued, so two variables of one problem never share a name, and `equals` is identity rather than name. A problem refuses a variable that no factory issued, or whose factory is not on the same lineage as the rest (a leaf factory and its ancestors); a variable from an unrelated factory with the same name is a different variable, not a duplicate.
- **`Statistics.getCurrentSearchSpace()` and `updateCurrentSearchSpace(BigInteger)` are removed**, as announced in 3.1.0. Read `getRootSearchSpace()` for the figure that is stable across runs, or `getRemainingSearchSpace()` for unexplored work. `Xcsp3ProblemRunner` no longer prints a `c search-space-after:` line.

### Upgrading from 3.2

One source-incompatible change, on a path only reachable by constructing a solver internal directly — which is why this is a minor release. Everything reached through `Solver.Factory`, `CSP.Builder` or the constraint factories still compiles unchanged.

- **`TreeDecomposerImpl` takes a `Cancellation` as its second constructor argument.** Clique-domain enumeration is the one long uninterruptible stretch on the satisfaction chain, and it is where `QuadraticAssignment-bur26a` spent 74 seconds before returning nothing. Pass `Cancellation.NEVER` for the old behaviour.

Three behaviour changes that compile silently, each worth checking a caller against:

- **A cancelled or budget-exhausted `getSolution()` now throws where it used to return `Optional.empty()`.** `Optional.empty()` from `getSolution()` means *proven unsatisfiable* and nothing else; a `Cancellation` landing during preprocessing used to be swallowed into an empty result indistinguishable from a refutation, and `Xcsp3ProblemRunner` printed `s UNSATISFIABLE` on the strength of it. `LimitExceededException` and `SolverCancelledException` are unchanged in name and still carry `Statistics`, but now share a new supertype, `InconclusiveSearchException`, alongside the new `RestartsExhaustedException` — catch the supertype if all you need is "it didn't finish". `getSolutions()` is unaffected: it still truncates silently, now in one place rather than several. See [ADR-0043](docs/adr/0043-inconclusive-is-not-unsatisfiable.md).
- **`Statistics#restarts` is no longer always `0` on the optimization chain.** Branch-and-bound still runs no restarts of its own — that is what keeps a drained `getSolutions()` a proof of optimality — but its starting incumbent now comes from the satisfaction chain's restarting search, whose restarts are counted. `nodesExplored` likewise now includes that search's nodes.
- **Tree decomposition's clique size cap drops from 1,000,000 to 10,000 joint values.** A decomposition that was previously attempted on a large clique is now declined, falling through to `CutsetConditioning`/`DomWdegLubySearch`. The cap was never a time bound: 1,000,000 combinations each costing a full consistency pass took 74 seconds on one bundled instance and then found nothing. See [ADR-0042](docs/adr/0042-tree-decomposition-cost-control.md).

### Upgrading from 3.1

Two source-incompatible changes, both on paths only reachable by constructing solver internals or deconstructing a domain record directly — which is why this is a minor release rather than a major one. Everything reached through `Solver.Factory`, `CSP.Builder` or the constraint factories is unaffected.

- **`BranchAndBoundSolver.builder()` takes `selectorFactory` in place of `unassignedVariableSelector`.** The field is now an `AdaptiveVariableSelector.Factory`, matching `DomWdegLubySearch`, because an adaptive selector accumulates per-solve state and so has to be built per solve rather than shared. A ready-made selector becomes `constraints -> selector`; `MinimumRemainingValuesSelector` implements `AdaptiveVariableSelector` so it still fits.
- **`NumericSetDomain` is a three-component record**, `(values, min, max)`, caching its bounds exactly as `IntRangeDomain` does so `getMin`/`getMax` are a field read rather than a scan. The one-argument `NumericSetDomain(Set)` constructor is unchanged and computes the bounds itself; only a record deconstruction pattern or a direct call to the canonical constructor needs updating.

One behaviour change worth noting even though it compiles: the optimization chain's default variable ordering is now dom/wdeg rather than minimum-remaining-values — see **Variable ordering** above for how to ask for the old one back.

### Upgrading from 3.0

One rename, and one deprecation; everything else is source- and behaviour-compatible.

- **`DomWdegVariableSelector`'s four search hooks are renamed**, having moved onto the new `AdaptiveVariableSelector` interface (see **Variable ordering** above), where they are named for the event rather than for dom/wdeg's response to it: `incrementWeights` → `onConflict`, `recordConflict` → `onValueRejected`, `reseedTieBreak` → `onRestart`, `resetWeights` → `onStagnation`. Signatures are unchanged. Only code that drove a selector directly is affected; callers going through `Solver.Factory` are not.
- **`Statistics.getCurrentSearchSpace()` is deprecated** (removed in 4.0.0) — see **How far did it get?** above for the two figures that replace it.

### Upgrading from 2.x

Three changes need attention; everything else is source- and behaviour-compatible.

- **Nogood learning (CDCL) is now off by default.** `SolverConfig.nogoodLearningEnabled` became a tri-state `Boolean` where unset means off — measured as a net cost across the bundled corpus (same 72 instances solved either way, 18 faster without it, none reliably slower). Pass `nogoodLearningEnabled(true)` to keep 2.x behaviour. See [ADR-0030](docs/adr/0030-nogood-learning-is-not-cdcl.md).
- **`SolverConfig.isNogoodLearningEnabled()` is gone.** Lombok generates `getNogoodLearningEnabled()` for the `Boolean`, which reports what was *configured*; call `learningEnabled()` for what the solver will actually *do*.
- **`BinaryComparatorConstraint.of(x, Operator.NEQ, y)` now throws `IllegalArgumentException`.** It previously built a constraint that advertised propagation it never performed — disequality has no bounds narrowing to offer. Use `notEqualsConstraint(x, y)` (`BinaryNotEqualsConstraint`), which propagates properly and is generic over any `T`, not just `Comparable`.

## Building

Requires JDK 21+ and Maven 3.x.

```bash
mvn test          # run all tests
mvn verify        # run tests + generate coverage report (target/site/jacoco/index.html)
```

100% instruction and branch coverage is enforced.

End-to-end integration tests (classic CSP problems and real-world scheduling examples) live in `io.github.rcrida.jcsp.solver.examples`.

Each release's results on a 73-instance benchmark set from the 2022–2025 XCSP3 competitions, split into tiers and into a measured and a held-out half, are recorded in [docs/benchmarks.md](docs/benchmarks.md), with how to rerun them.
