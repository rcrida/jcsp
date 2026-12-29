# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

**Documentation policy** — this file is loaded every session, so it holds only the workflow and what any task may need: the system's shape, conventions, and invariants that cross classes. One class's behaviour goes in its Javadoc; the "why" of a decision, with its measurements and rejected alternatives, goes in an ADR (`docs/adr/`, indexed and specified in its `README.md`); usage goes in `docs/guide.md`. No duplication between them.

## Publishing

```bash
mvn deploy    # Sign, package, and publish to Maven Central
```

Requires GPG key and Maven Central token in `~/.m2/settings.xml` under server id `central`.

When creating a new release: bump the version in `pom.xml`, update `README.md`'s installation version, add an "Upgrading from" section to `docs/upgrading.md` for any API or behaviour change, document new features in `docs/guide.md` (usage) or `docs/how-it-works.md` (internals), add the `benchmark/` per-folder results table `Xcsp3CompetitionRunner` prints to `docs/benchmarks.md`, commit, tag, push, and create a GitHub release.

`README.md` is a short landing page: keep its feature list to one line per area and put detail in `docs/`.

## Build & Test Commands

```bash
mvn compile                                                                        # Compile sources
mvn test -Dorg.slf4j.simpleLogger.log.io.github.rcrida.jcsp=error                  # Run all tests
mvn test -Dtest=ClassName -Dorg.slf4j.simpleLogger.log.io.github.rcrida.jcsp=error # Run a single test class
mvn clean verify -Dorg.slf4j.simpleLogger.log.io.github.rcrida.jcsp=error          # Build with JaCoCo coverage report
```

**100% instruction and branch coverage is enforced** — the build fails if any code is not covered. To find a missed branch, use `target/site/jacoco/jacoco.csv` (`INSTRUCTION_MISSED`/`BRANCH_MISSED` per class) to find the class, then its `target/site/jacoco/<package>/<Class>.java.html` (`pc`/`nc` span classes) for the line. Don't parse `jacoco.xml`.

`mvn verify` also runs Javadoc with `failOnWarnings=true` — a broken `{@link}` fails the build.

## Architecture Overview

A Constraint Satisfaction Problem solver library. Define a `ConstraintSatisfactionProblem` (variables + domains + constraints), then call `Solver.Factory.INSTANCE.createSolver(csp).getSolutions()` for a lazy `Stream` of `Assignment` solutions, or `createSolver(csp, objective)` for optimization.

### Packages

Layered bottom to top, each depending only on those below and none in a cycle, enforced by `ArchitectureTest` ([ADR-0079](docs/adr/0079-packages-are-layered-and-acyclic.md)):

| Package | Holds |
|---|---|
| `variables` | `Variable` and its indexed maps |
| `assignments`, `control` | `Valuation`; `Cancellation`, `SolverLimits`, `Statistics` |
| `domains` | domains, `DomainOverlay` |
| `constraints` | constraints, `Propagatable`, `PropagationResult`, `Arc` (`constraints.binary`) |
| root | `ConstraintSatisfactionProblem`, `ConstraintGraph`, `DomainMap` |
| `consistency` | propagators over a whole problem (`AC3`, `MAC`, `FixpointConsistency`, …) |
| `search` | `Assignment` (the search state), `NogoodStore`, `DepthFirst`, `search.listener` |
| `solver` | the API and `Solver.Factory`, over `propagation`, `backtrackingsearch`, `optimization` (with `lp`, `neighbourhood`), `local`, `tree`, `redundant` |
| `parser` | XCSP3 |

`solver`'s subpackages are also acyclic among themselves; the top-level `solver` package is exempt, since `Solver.Factory` builds every solver.

### Domains

- **`Domain`** — base interface: `contains()`, `isEmpty()`, `size()`, `isSingleton()`, `singleValue()`.
- **`DiscreteDomain<T>`** — enumerable (`stream()`, `toList()`, `toBuilder()`). Code that enumerates values should be typed to this, not `Domain`.
- **`DiscreteSetDomain<T>`** — set-backed discrete domains; derives everything from `values()`. Implementors: `ObjectSetDomain`, `EnumDomain`, `BooleanDomain`, `NumericSetDomain`, and tree decomposition's own `AssignmentDomain` (`solver.tree.decomposition`). Values live in an `OrderedValueSet` ([ADR-0040](docs/adr/0040-array-backed-domain-value-sets.md), [ADR-0058](docs/adr/0058-narrow-numeric-domains-without-rehashing.md), [ADR-0070](docs/adr/0070-an-ascending-domain-narrowed-by-its-bounds-shares-its-parents-array.md)).
- **`NumericDomain<N>`** — `getMin()`/`getMax()`/`withBounds(double, double)`, shared by continuous and numeric discrete domains. `NumericBounds` helpers dispatch on it.
- **`NumericDiscreteDomain<N>`** — combinator of numeric + discrete (`NumericSetDomain`, `NumericSingletonDomain`); `of(N...)` is the main numeric-discrete constructor and `IntRangeDomain.of(min, max)` the factory for an integer range — not a type of its own ([ADR-0069](docs/adr/0069-intrangedomain-is-only-a-factory.md), [ADR-0071](docs/adr/0071-intrangedomain-of-shares-a-range-through-a-weak-global-cache.md)).
- **`BoundedDomain<T>`** — continuous; `IntervalDomain(double min, double max)` is the sole implementation. Which constraints accept it is a whitelist in `ConstraintSatisfactionProblem` — see [ADR-0006](docs/adr/0006-whitelist-based-domain-constraint-compatibility.md). Not every `instanceof BoundedDomain` check can be broadened to `NumericDomain` — see [ADR-0007](docs/adr/0007-record-based-domain-object-model.md).
- **`SetBoundedDomain<E>`** — set-CP variables as a set interval plus cardinality range; `SetIntervalDomain` is the sole implementation (requires a `Comparator<E>`). See [ADR-0004](docs/adr/0004-set-cp-as-a-parallel-stack.md).

Every domain is a record except `ObjectEmptyDomain`/`NumericEmptyDomain` (final classes with a single shared instance). See [ADR-0007](docs/adr/0007-record-based-domain-object-model.md).

### Core Abstractions

- **`Variable`** — immutable identifier with a dense `getIndex()`, issued by the problem builder's `Variable.Factory` (`createVariable(name, domain)`); `toBuilder()` forks the factory so a derived problem continues the index space. A variable is looked up by identity, never by recreating its name. See [ADR-0060](docs/adr/0060-problem-scoped-indexed-variables.md).
- **`Valuation`** — an immutable variable→value mapping and nothing else (`Valuation.of`, `copyOf`): what a table tuple, a nogood or a tree-decomposition clique value holds. Valuations with the same entries are equal whatever their implementation.
- **`Assignment`** — a `Valuation` plus the solve's `Statistics`, listener and cancellation: the search's state. A stored value is kept as a `Valuation` so it carries none of that.
- **`Constraint`** / `UnaryConstraint` / `BinaryConstraint` / `NaryConstraint` — each checks `isSatisfiedBy(Valuation)`, since satisfaction depends on values alone.
- **`ConstraintSatisfactionProblem`** — variables, domains, constraints and the `ConstraintGraph` (tree/cyclic, components, cutsets). Holds learned `nogoods` separately from structural constraints; `withNogoods(...)` reuses the graph untouched and nogoods are excluded from `equals`/`hashCode`. A constraint that changes the solution set goes in the structural set instead. `getConstraints()` is the union of both ([ADR-0002](docs/adr/0002-nogood-learning-as-first-class-constraints.md)).
- **`SolverConfig`** — `@Value @Builder` of `createSolver`'s knobs, threaded through every solver of a solve (fields and defaults: the class and `docs/guide.md`). Cross-cutting rules:
  - Nogood learning is **off** unless asked for; read it via `learningEnabled()`, never the raw getter ([ADR-0030](docs/adr/0030-nogood-learning-is-not-cdcl.md)).
  - `limits`' time budget belongs to the *solve*, not to each search within it; both chains' `BoundSolver` entry points call `resetLimitReached()` to start a solve's budget.
  - `restartRandomization` defaults to a fresh random seed; use `RestartRandomization.seeded(fixedSeed)` for reproducible runs: a seeded search repeats exactly across JVM launches, unless a time limit cuts it off ([ADR-0015](docs/adr/0015-seeded-restart-tie-breaking-random-by-default.md)).
- **`InconclusiveSearchException`** — `getSolution()`'s `Optional.empty()` means **proven unsatisfiable**; every path that stops early (limit, cancellation, restarts exhausted) throws a subtype of this instead. `getSolutions()` streams truncate silently, applied in one place, `SolverDecorator.getSolutions` ([ADR-0043](docs/adr/0043-inconclusive-is-not-unsatisfiable.md)).
- **`Statistics`** — counters shared by every solver of a solve, including the `getRootSearchSpace()`/`getRemainingSearchSpace()` snapshots (via `SearchProgress`; [ADR-0033](docs/adr/0033-search-space-metrics-that-mean-something.md)).
- **`NogoodStore`** — accumulates learned `NogoodConstraint`s. It is shared across Luby restarts and across one whole B&B search, but no further: `BranchAndBoundSolver` `clear()`s it per solve ([ADR-0048](docs/adr/0048-a-bound-conditional-nogood-lives-for-one-search.md)).

### Solver Chain (Decorator Pattern)

`Solver.Factory.INSTANCE` builds two chains ([ADR-0001](docs/adr/0001-two-chain-decorator-solver-architecture.md)):

**Satisfaction** (`createSolver(csp)`): `NodeConsistency → PropagationFixpoint(snap=true) → SetBranching (set variables only) → IndependentSubproblems → TreeDecomposition → CutsetConditioning → TreeSolver / DomWdegLubySearch`

**Optimization** (`createSolver(csp, objective)`): `NodeConsistency → PropagationFixpoint(snap=false) → SetBranching (set variables only) → BranchAndBound`, whose first solution comes from the satisfaction chain's own search ([ADR-0041](docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md))

`SolverDecorator.getSolutions()` short-circuits when preprocessing reduces every domain to a singleton.

- **`NodeConsistency`** — applies every top-level unary constraint once, before search. `FixpointConsistency` assumes it ran and leaves out every unary constraint it entailed, which is all of them except those over a continuous domain ([ADR-0090](docs/adr/0090-unary-constraints-are-applied-once-before-search.md)).
- **`PropagationFixpointSolver`** — one-time preprocessing via `FixpointPropagation`. `snap=true` snaps leftover intervals to their midpoint; `snap=false` leaves them open for B&B.
- **`FixpointPropagation`** — runs a list of `ConstraintConsistency` propagators to a combined fixpoint. `PROPAGATORS` is the full catalog; add a propagator with one `FixpointConsistency.of(MyConstraint.class)` entry. `Factory.INSTANCE.forProblem(csp, learning)` filters it once per solve, and that one instance is threaded through every phase of the solve ([ADR-0012](docs/adr/0012-per-csp-propagator-filtering.md)). It schedules single constraints, not types: each `FixpointConsistency` begins a `Run` that queues its woken constraints on one `PropagationQueue`, which pops the oldest of the cheapest `Propagatable#propagationCost` level; AC3 and nogoods run only once nothing is queued ([ADR-0024](docs/adr/0024-propagator-worklist.md), [ADR-0091](docs/adr/0091-propagators-run-only-when-they-can-prune-cheapest-first.md)).
- **`SetBranchingSolver`** — branches element-in / element-out on undetermined set variables in both chains, repropagating after each branch ([ADR-0004](docs/adr/0004-set-cp-as-a-parallel-stack.md)).
- **`IndependentSubproblemSolver`** / **`TreeDecompositionSolver`** / **`CutsetConditioningSolver`** — structural decomposition. Wired into the satisfaction chain, and reached from the optimization chain only through `BranchAndBoundSolver`'s first-solution search ([ADR-0041](docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md)). `TreeDecompositionSolver` declines a decomposition too costly to enumerate ([ADR-0042](docs/adr/0042-tree-decomposition-cost-control.md)); once it has decomposed, an empty tree result is a final refutation, not a cue to try `inner` ([ADR-0053](docs/adr/0053-a-decomposed-refutation-is-final.md)).
- **`Solver.Factory.componentSolver`** — the solver for one connected, preprocessed component, which `IndependentSubproblemSolver`'s `innerFactory` calls: `TreeDecomposition → CutsetConditioning → DomWdegLubySearch`. It is the one place to pick a different solver for a component of a particular shape; it never decomposes again, so `createSolver` itself cannot stand in for it.
- **`TreeSolver`** / **`DomWdegLubySearch`** / **`BranchAndBoundSolver`** — the terminal searches (tree-structured, general, optimization). Each starts a node with `ForcedAssignment.extend` ([ADR-0052](docs/adr/0052-assign-propagation-forced-variables-in-one-step.md)). Below the root a node passes its parent, so extension and the selector look only at the change: the parent must be the problem the parent's own extension ran on, and the change exact ([ADR-0089](docs/adr/0089-per-node-work-follows-the-change-not-the-problem.md)).
- **`DepthFirst`** — search depth lives on a heap stack, not the thread stack: B&B and `DomWdegLubySearch.getSolutions` walk their levels through it ([ADR-0083](docs/adr/0083-search-depth-lives-on-the-heap.md)).
- **`NeighbourhoodSearchSolver`** — on by default, wraps `BranchAndBoundSolver` and interleaves node-budgeted searches around the incumbent with the complete search; parts in `solver.optimization.neighbourhood` ([ADR-0065](docs/adr/0065-large-neighbourhood-search-is-an-opt-in-wrapper-around-branch-and-bound.md), [ADR-0082](docs/adr/0082-large-neighbourhood-search-is-on-by-default.md)).
- **`BisectionConditioningSolver`** — not a chain decorator. B&B builds one per discrete-complete leaf to resolve continuous residuals. `getSolution()` returns the *first* improving point, not the best.
- `BacktrackingSearch` is a standalone, tested generic implementation not wired into any chain.

**`DomWdegLubySearch`** — dom/wdeg ordering with Luby restarts; constraint weights, the `NogoodStore` and a `PhaseMemory` survive restarts, and `getSolutions()` has no restarts. Both chains' default selector is `CutsetFirstSelector` (`AdaptiveVariableSelector.Factory.INSTANCE`; [ADR-0066](docs/adr/0066-branch-on-a-small-cycle-cutset-first.md)). A failure raises weights by a `ConflictCredit`, by default both the decision variable's constraints and the one that failed, which inference reports as the result's `Culprit` ([ADR-0094](docs/adr/0094-credit-both-the-decision-and-the-constraint-that-failed.md)).

**`BranchAndBoundSolver`**:
- A sequence of fail-limited restarts whose cutoff grows without bound, so the final run is never aborted: a drained stream is a proof of optimality ([ADR-0051](docs/adr/0051-fail-driven-restarts-for-branch-and-bound.md)). An abandoned unrestricted run records what it refuted as restart nogoods, under `SolverConfig.restartNogoods` and through the `RestartNogoodRecorder` `DomWdegLubySearch` uses, and the fixpoint then propagates nogoods; neighbourhood runs never record ([ADR-0092](docs/adr/0092-branch-and-bound-records-restart-nogoods.md)).
- Starting incumbents come from an `IncumbentSeeder` — in the chain, `BoundedFirstSolution`: the satisfaction search, then bounded probes. Every later solution comes from B&B's own search ([ADR-0041](docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md), [ADR-0044](docs/adr/0044-bounded-probes-for-the-starting-incumbent.md)).
- Each incumbent becomes a `LinearBoundConstraint` objective cut (`ObjectiveCut`) in the *search's* structural constraint set, never on the caller's problem ([ADR-0050](docs/adr/0050-the-objective-cut-is-an-ordinary-constraint.md)). Fixpoints are woken by changed variables, so a constraint new to a problem is invisible until its scope is declared through `Inference`'s `alsoChanged` ([ADR-0047](docs/adr/0047-declare-caller-narrowed-domains-to-the-inference.md)).
- A `LinearObjective` adds an LP relaxation (`solver.optimization.lp`, ojAlgo) for bounding, branching, reduced-cost filtering and filling continuous variables ([ADR-0009](docs/adr/0009-joint-continuous-discrete-optimization.md), [ADR-0087](docs/adr/0087-reduced-cost-filtering-with-a-self-certified-dual-bound.md)); solves are failure-paced, and a skipped node re-takes the certificate solved above it ([ADR-0088](docs/adr/0088-a-sparse-lp-schedule-backed-by-stale-dual-certificates.md)).

### Nogoods

`NogoodConstraint` (`constraints.nary`) models a learned nogood as a real `Propagatable` constraint in the fixpoint, registered once via `NogoodFixpointConsistency.INSTANCE`. Implementations: `GroundNogoodConstraint` (ground values), `ValueSetNogoodConstraint` (value sets), `RangeNogoodConstraint` (numeric ranges; only for gapless domains), `SetBoundsNogoodConstraint` (set-CP). Each is whitelisted by concrete class. `Statistics#nogoodRejections` counts nogood-caused rejections but doesn't change their handling. See [ADR-0002](docs/adr/0002-nogood-learning-as-first-class-constraints.md) and [ADR-0030](docs/adr/0030-nogood-learning-is-not-cdcl.md).

### Arc Consistency

`AC3` (`consistency.arc`) is the arc-consistency propagator used everywhere. That covers `PROPAGATORS`' entry, `MAC` (run per search node before the fixpoint), `TreeSolver` and local-search preprocessing. `AC3BitRm` is a tested alternative that is deliberately **not wired in** ([ADR-0022](docs/adr/0022-bitset-and-residue-arc-consistency-ac3bitrm.md)).

`revise` asks `BinaryConstraint#mayPruneAlongArc` before scanning the domain product, so a constraint whose support condition is decidable from the to-side domain alone can decline the scan. No type is ever excluded from AC3 ([ADR-0045](docs/adr/0045-cheap-arc-prechecks-over-excluding-types-from-ac3.md)). AC3's arcs do leave out a `BinaryDecomposable`'s pairs when the constraint `propagatesItsDecomposition()` (AllDiff, Circuit, SubCircuit, AtMostOne/ExactlyOne, AllEqual and Ordered over three or more variables); `getAllBinaryConstraints()` still builds them on request for cutset splitting and local search ([ADR-0074](docs/adr/0074-a-constraint-that-propagates-its-own-decomposition-gives-ac3-no-arcs.md)).

### Local Search Chain

`LocalSolver.Factory.INSTANCE.createLocalSolver(maxAttempts, maxSteps, factory, LocalSolverConfig)` builds a separate chain: propagator preprocessing, then `IndependentSubproblems`, then a local-search solver.

- Routing: all-boolean with no `ExactlyOne`/`AtLeastN` → `WalkSATSolver`. Objective with `ExactlyOneConstraint` → `LargeNeighborhoodSolver`. Otherwise `RaceLocalSolver` races `MinConflictsSolver` against `TabuSearchSolver`, wrapped in `IndependentSubproblemLocalSolver` ([ADR-0003](docs/adr/0003-race-competing-strategies-over-predictive-routing.md)).
- Leaf solvers run `maxAttempts` restarts in parallel.
- `LocalSearchSupport.conflictConstraints` keeps the original constraint alongside an incomplete binary decomposition ([ADR-0008](docs/adr/0008-decomposition-completeness-flag.md)).

### Constraint Construction

`ConstraintSatisfactionProblem.builder()` has a fluent method per constraint (catalog: `docs/guide.md`, "Constraint builder methods"); every constraint class also has a static `of()` factory.

A reified body, its negation and an `AndConstraint` conjunct are never AC3 arcs, so a bounds-only binary propagator must call `BinaryConstraint#forwardCheckInto` once a side is a single value ([ADR-0080](docs/adr/0080-constraints-ac3-never-sees-do-their-own-forward-checking.md)).

### Key Conventions

- **Immutability**: `Variable` and constraints use Lombok `@Value`; `CSP` uses `@Builder`/`@Singular`. Constraint subclasses use `@SuperBuilder` + `@EqualsAndHashCode(callSuper = true)`. A constraint holds nothing it changes after construction, since problems share it across concurrent solves: what a propagation learns goes in an `IncrementalPropagatable` state. `constraints/lombok.config` makes every field there `private final` unless marked `@NonFinal`/`@PackagePrivate`, and `ArchitectureTest#constraintsHoldNoMutableState` rejects volatile, atomic and concurrent-map fields on any `Constraint`. A field derived from the constraint's own fields is set by its `BuilderImpl.build()` ([ADR-0096](docs/adr/0096-a-constraint-derives-what-it-needs-when-it-is-built.md)).
- **Lombok**: `@Value`, `@Builder`, `@SuperBuilder`, `@Singular`, `@Slf4j` are used extensively. Don't hand-write what Lombok provides.
- **Static factories**: use a constraint's `of()` rather than `.builder()...build()` in production code.
- **Null safety**: JSpecify `@NonNull`/`@Nullable` throughout; `Optional` for nullable returns.
- **Logging**: solvers and consistency algorithms use `@Slf4j`.
- **Assertions**: preconditions (e.g. equal list sizes) use Java `assert`.
- **Iteration order**: `NaryConstraint` sorts its scope by variable index, and fields iterated alongside it (coefficients, operands) sort the same way in their builder setters (`Scope.byIndex`). Anything else iterated in propagation or search is a `List` or `LinkedHash*`, never `Set.of`/`Map.of`/`copyOf`/`toUnmodifiable*` (salted per JVM launch) nor a `HashSet` of constraints (identity hashes) ([ADR-0086](docs/adr/0086-a-constraint-iterates-its-scope-in-variable-index-order.md)).
- **Javadoc cross-references**: use `{@link}`/`{@linkplain}`, not `{@code}`, for any real program element — class, method or field (check the class's own fields/record components before assuming a name is unlinkable). `{@link}` breakage fails the build; `{@code}` silently rots. Only use `{@code}` for things that aren't linkable (local names, concepts, classes that can't be imported).
- **Erasure-colliding overloads get distinct names** (`linearBooleanConstraint`, `diffnVariableConstraint`, `globalCardinalityRangeConstraint`).
- **Choosing a constraint's base class**: count the variables, target included. A `terms <op> target` constraint with a `Variable` target (`SumVariableConstraint`, `MaxVariableConstraint`, …) extends `VariableTargetConstraint`, whose builder's `terms(...)` its typed field's setter calls ([ADR-0097](docs/adr/0097-variable-target-constraints-share-a-base.md)); a two-variable one (`SquareVariableConstraint`) extends `BinaryConstraint` instead, which gives it AC3 arcs.
- **`Operator`** (EQ, NEQ, LT, GT, LEQ, GEQ) and **`LogicOperator`** (AND, OR, XOR, NAND, NOR, XNOR) live in the `constraints` package.
- **`ConstraintConsistency`** (`consistency`) — `apply(csp) → Optional<csp>`, plus `applyWithReason(csp, changedSinceLastRun)` for explanation. `FixpointConsistency.of(Type.class)` runs one constraint type to fixpoint, waking only the constraints over a changed variable ([ADR-0019](docs/adr/0019-fixpointconsistency-per-object-dirty-tracking.md)). `NogoodFixpointConsistency` is its nogood-specific sibling.
- **`Propagatable`** — `propagate(domains)`, `propagateWithReasons`, `explainInfeasible` and `isNecessarilySatisfied`. Implementations only ever `domains.get(v)` and never iterate the map, which is what lets `DomainOverlay` stand in for a full copy ([ADR-0031](docs/adr/0031-domain-overlays-instead-of-whole-map-copies.md)).
- **`wakeEvents`** — a `Propagatable`'s `DomainEvent` mask per variable; a search node's fixpoint wakes it only for a change raising one. It must never be narrower than the pruning: `WakeEventsTest` checks every override ([ADR-0091](docs/adr/0091-propagators-run-only-when-they-can-prune-cheapest-first.md)).
- **`propagationCost`** / **`isIdempotent`** — a `Propagatable`'s scheduling level, from its algorithm's complexity in its scope, and whether one call always reaches its own fixpoint, so its own narrowing doesn't queue it again. Declare `isIdempotent` only where the algorithm proves it (exact GAC, or a construction that leaves nothing to do); the default `false` costs only a re-run ([ADR-0091](docs/adr/0091-propagators-run-only-when-they-can-prune-cheapest-first.md)).
- **`IncrementalPropagatable`** — opt-in per-constraint state, kept by `FixpointConsistency` in `PropagatorStates` and carried to the next fixpoint with the result's domains ([ADR-0085](docs/adr/0085-incremental-propagator-state-is-handed-over-with-the-domains.md)).
- **`Entailable`** — opt-in `entailment(domains)`: `SATISFIED`, `VIOLATED`, `OPEN` (both outcomes proven possible) or `UNDECIDED`. `ReifiedConstraint` asks an entailable body first; `isNecessarilySatisfied`/`isNecessarilyViolated` derive from it. Add every implementation to `EntailableTest` ([ADR-0098](docs/adr/0098-an-entailable-body-answers-reified-in-one-reading.md)).
- **`BinaryDecomposable`** — n-ary constraints expressible as binary constraints; `isDecompositionComplete()` per [ADR-0008](docs/adr/0008-decomposition-completeness-flag.md).

### XCSP3 Instance Parsing

`parser.xcsp3` reads an XCSP3 instance via `org.xcsp:xcsp3-tools` ([ADR-0014](docs/adr/0014-xcsp3-parser-via-callback-library.md)).
- **Entry point**: `Xcsp3Parser.parse(Path) → Xcsp3Instance`, i.e. `csp`, an optional minimize-oriented `objective` and a `maximize` flag. A sum objective is always a real `LinearObjective`.
- **`Xcsp3CallbackHandler`** implements `XCallbacks2`, mapping each construct onto the builder API. Unsupported variants throw `UnsupportedXcsp3ConstraintException` rather than under-constraining the model. `<group>`/`<slide>` are expanded by the library.
- **Intension**: `<intension>` trees go through `recognizeConstraint`, which tries each registered `ConstraintRecognizer` in order. An unrecognized shape over one or two variables falls back to a `UnaryPredicateConstraint`/`BinaryPredicateConstraint` via `IntensionExpressionEvaluator`; over three or more it throws `UnsupportedXcsp3ConstraintException` rather than build an n-ary `PredicateConstraint` that prunes nothing ([ADR-0067](docs/adr/0067-unrecognized-wide-intensions-fail-parsing.md)). The registration order is load-bearing — see `Xcsp3CallbackHandler#recognizers`.
- **`Xcsp3ProblemRunner`** (main sources) — a competition-style single-instance CLI (`s`/`o`/`v`/`c` lines). The `v` line is checkable by `xcsp3-tools`' `SolutionChecker`. Its time budget covers the parse too, backed by a watchdog for anything that ignores the cancellation.

### Tests and Benchmarks

- **End-to-end examples** live in `io.github.rcrida.jcsp.solver.examples` (classic puzzles, scheduling, and CSPLib `ProbNNN*Test` instances), plus `Xcsp3InstanceTest` for parsed XCSP3 files.
- **Benchmark harnesses** live in `src/test/java`. None is run by surefire. All pin a fixed restart seed.
  - `NogoodPropagationBenchmark` — nogood-store overhead.
  - `CsplibBenchmarks` — JMH ([ADR-0013](docs/adr/0013-in-tree-jmh-benchmarks.md)).
  - `Xcsp3CompetitionRunner` — runs the bundled corpus at `src/test/resources/xcsp3/competition/`, or every instance in and below a given folder, one process per instance, timing each to its `s` line and cross-checking every solution with `SolutionChecker`. Use it for regression checks after parser or solver changes.
  - `src/test/resources/xcsp3/sat/` — SAT-shaped instances from the XCSP3 `Sat` and `Dubois` series, kept out of the competition corpus so its sweep time is unaffected. Pass it to `Xcsp3CompetitionRunner` as the instance directory.
  - `src/test/resources/xcsp3/tree/` — instances that reach `TreeSolver` with real trees: large single trees, many small component trees, and a refutation through trees. Run it the same way after touching tree-structured solving.
  - `src/test/resources/xcsp3/series/<Series>/` — instances from official XCSP3 series, each answered conclusively by jcsp within the runner's 60s: quick ones guard against regressions, slower ones (tens of seconds) are targets for performance work. One folder per series; pass `series/` to run them all.
  - `src/test/resources/xcsp3/benchmark/<split>/<tier>/` — a family-capped set from the 2022–2025 competitions, for performance work: tiers `quick` (under 5s), `perf` (5–60s) and `gap` (not solved on every seed), split by family into `measured` (tune against) and `heldout` (confirm on). `manifest.tsv` holds each instance's tier and the jcsp/Choco reference results it was chosen from.

Run any of them with:

```bash
mvn test-compile
java -cp target/classes:target/test-classes:$(mvn -q dependency:build-classpath -Dmdep.outputFile=/dev/stdout) <main-class> [args]
# <main-class>: io.github.rcrida.jcsp.benchmark.NogoodPropagationBenchmark
#               org.openjdk.jmh.Main CsplibBenchmarks        (optional regex to filter)
#               io.github.rcrida.jcsp.parser.xcsp3.Xcsp3CompetitionRunner [instanceDir] [timeLimitSeconds]   (default: bundled corpus, 60s;
#                 add -Dxcsp3.runner.modelInfo=false before the class for unfamiliar instances: its in-process model-size parse has no time limit)
```
