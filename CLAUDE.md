# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

**Documentation policy** — three places, three different kinds of content, no duplication between them:
- **Class/method Javadoc**: mechanical per-class/per-method behavior (what a `propagate()` or `explainInfeasible()` implementation does, why a particular subset of variables is cited, which helpers are shared between methods). Stays colocated with the code it describes.
- **This file**: cross-cutting architecture that spans multiple classes — the current shape of the system, not why it got that way. A quick-reference map, not a decision log. No measurements, instance names, or "added because…" narratives.
- **`docs/adr/`**: historical "why" for decisions that are architecturally significant, hard to reverse, or involved a real rejected alternative (design decisions, dead ends tried and reverted, measurements that justified a choice). See `docs/adr/README.md` for the format and criteria.

Before adding a paragraph here, check whether it's actually Javadoc-shaped (put it there) or ADR-shaped (put it there, and link to it from here). If it's neither — just a current structural fact — it belongs here, kept to a line or two.

## Maven Coordinates

```xml
<dependency>
    <groupId>io.github.rcrida</groupId>
    <artifactId>jcsp</artifactId>
    <version>6.2.0</version>
</dependency>
```

## Publishing

```bash
mvn deploy    # Sign, package, and publish to Maven Central
```

Requires GPG key and Maven Central token in `~/.m2/settings.xml` under server id `central`.

When creating a new release: bump the version in `pom.xml`, update `README.md`'s installation version, add an "Upgrading from" section to `docs/upgrading.md` for any API or behaviour change, document new features in `docs/guide.md` (usage) or `docs/how-it-works.md` (internals), commit, tag, push, and create a GitHub release.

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
- **`DiscreteDomain<T>`** — enumerable (`stream()`, `toList()`, `toBuilder()`). Code that enumerates values should be typed to this, not `Domain`. `of(T...)`/`builder()` go through the hand-written `DiscreteDomain.DiscreteDomainBuilder`, collapsing to `ObjectEmptyDomain`/`ObjectSingletonDomain`/`ObjectSetDomain`.
- **`DiscreteSetDomain<T>`** — set-backed discrete domains; derives everything from `values()`. Implementors: `ObjectSetDomain`, `EnumDomain`, `BooleanDomain`, `NumericSetDomain`, and tree decomposition's own `AssignmentDomain` (`solver.tree.decomposition`). The builders and `IntRangeDomain.of` hold those values in an `OrderedValueSet` — an array for traversal plus the membership set traversal never touches — see [ADR-0040](docs/adr/0040-array-backed-domain-value-sets.md). Narrowing a numeric domain filters that array and leaves the membership index to the first `contains`, or a scan for a handful of values ([ADR-0058](docs/adr/0058-narrow-numeric-domains-without-rehashing.md)). A domain whose values ascend (a range always does) is narrowed by `withBounds` into a `NumericSetDomain` over a slice of the same array, so narrowing it copies nothing; an unordered domain and builder deletions still filter ([ADR-0070](docs/adr/0070-an-ascending-domain-narrowed-by-its-bounds-shares-its-parents-array.md)).
- **`NumericDomain<N>`** — `getMin()`/`getMax()`/`withBounds(double, double)`, shared by continuous and numeric discrete domains. `NumericBounds` helpers dispatch on it.
- **`NumericDiscreteDomain<N>`** — combinator of numeric + discrete (`NumericSetDomain`, `NumericSingletonDomain`); `of(N...)` is the main numeric-discrete constructor and `IntRangeDomain.of(min, max)` the factory for an integer range (a `NumericSetDomain` over a range, not a type of its own; [ADR-0069](docs/adr/0069-intrangedomain-is-only-a-factory.md)), returning the same instance for a range while anything still holds it, from a weakly referenced global cache ([ADR-0071](docs/adr/0071-intrangedomain-of-shares-a-range-through-a-weak-global-cache.md)), with its own `NumericDiscreteDomainBuilder` so narrowing stays numeric.
- **`BoundedDomain<T>`** — continuous; `IntervalDomain(double min, double max)` is the sole implementation (`size()` is `Integer.MAX_VALUE` unless singleton). Which constraints accept it is a whitelist in `ConstraintSatisfactionProblem` — see [ADR-0006](docs/adr/0006-whitelist-based-domain-constraint-compatibility.md). Not every `instanceof BoundedDomain` check can be broadened to `NumericDomain` — see [ADR-0007](docs/adr/0007-record-based-domain-object-model.md).
- **`SetBoundedDomain<E>`** — set-CP variables as a set interval plus cardinality range; `SetIntervalDomain` is the sole implementation (requires a `Comparator<E>`). See [ADR-0004](docs/adr/0004-set-cp-as-a-parallel-stack.md).

Every domain is a record except `ObjectEmptyDomain`/`NumericEmptyDomain` (final classes with a single shared instance). See [ADR-0007](docs/adr/0007-record-based-domain-object-model.md).

### Core Abstractions

- **`Variable`** — immutable identifier with a dense `getIndex()`, issued by a `Variable.Factory` that rejects a repeated name. A problem builder owns its factory (`createVariable(name, domain)`), the built problem keeps it, and `toBuilder()` forks it so a derived problem's new variables continue the parent's index space. A variable remembers the factory that issued it (`getFactory()`), and `DomainMap` accepts only variables whose factories lie on one lineage (a *leaf* factory and its ancestors), rejecting one issued by no factory, one from a different branch or an unrelated factory, and two sharing an index. It holds domains in an array by that index and finds a variable only if it is exactly the map's own, so a variable is looked up by identity, not by recreating its name. `Variable.Impl` equals only itself and hashes from its index multiplied by an odd constant: the multiplier is load-bearing, because `Valuations.hash` sums variable and value hashes and bare small indices collapse that sum. See [ADR-0060](docs/adr/0060-problem-scoped-indexed-variables.md).
- **`Valuation`** — an immutable variable→value mapping and nothing else (`Valuation.of`, `copyOf`): what a table tuple, a nogood or a tree-decomposition clique value holds. Valuations with the same entries are equal whatever their implementation.
- **`Assignment`** — a `Valuation` plus the solve's `Statistics`, listener and cancellation: the search's state. A stored value is kept as a `Valuation` so it carries none of that.
- **`Constraint`** / `UnaryConstraint` / `BinaryConstraint` / `NaryConstraint` — each checks `isSatisfiedBy(Valuation)`, since satisfaction depends on values alone.
- **`ConstraintSatisfactionProblem`** — variables, domains, constraints and the `ConstraintGraph` (tree/cyclic, components, cutsets). Holds learned `nogoods` separately from structural constraints; `withNogoods(...)` reuses the graph untouched and nogoods are excluded from `equals`/`hashCode`, because a nogood is *entailed* by the problem — it leaves the solution set identical and only prunes sooner. A constraint that genuinely changes the solution set (branch-and-bound's objective cut) goes in the structural set instead, where identity and the graph account for it ([ADR-0050](docs/adr/0050-the-objective-cut-is-an-ordinary-constraint.md)). `getConstraints()` is a cached union of both; `getConstraintsTouching(variable)` is the per-variable equivalent. `getDeclaredDomains()` are the graph's original domains. See [ADR-0002](docs/adr/0002-nogood-learning-as-first-class-constraints.md) and [ADR-0049](docs/adr/0049-layer-the-objective-bound-into-the-fixpoint.md).
- **`SolverConfig`** — `@Value @Builder` of `createSolver`'s knobs: `limits` (`SolverLimits`), `nogoodLearningEnabled`, `statistics`, `listener` (`SolverListener`), `cancellation` (`Cancellation`), `restartRandomization` (`RestartRandomization`), `restartSchedule` (`RestartSchedule`), `lubyUnit`, `restartNogoods` (`RestartNogoods`), `variableSelectorFactory` (`AdaptiveVariableSelector.Factory`), `valueOrder` (`DomainValuesOrderer.Factory`: `LEAST_CONSTRAINING` by default, per-search state, told of restarts via `onRestart`; [ADR-0063](docs/adr/0063-value-order-is-a-setting-not-a-default.md)), `largeNeighbourhoodSearch` (`LargeNeighbourhoodSearch`, `DEFAULT` by default; [ADR-0082](docs/adr/0082-large-neighbourhood-search-is-on-by-default.md)). Everything else defaults to an inert value except two:
  - Nogood learning is **off** unless asked for; read it via `learningEnabled()`, never the raw getter ([ADR-0030](docs/adr/0030-nogood-learning-is-not-cdcl.md)).
  - `limits`' time budget belongs to the *solve*, not to each search within it: `SolverLimits.deadlineNanos()` captures the deadline on first ask and returns the same one afterwards, and `resetLimitReached()` — called by both chains' `BoundSolver` entry points — starts the next solve's. Without that, each search an optimization solve runs (the seeder's own, then one per probe) re-granted itself the whole budget.
  - `restartRandomization` defaults to a fresh random seed. Use `RestartRandomization.seeded(fixedSeed)` for reproducible benchmarks. `NONE` is only for isolating the mechanism's absence. `AC3`'s arc order is salted per JVM either way ([ADR-0015](docs/adr/0015-seeded-restart-tie-breaking-random-by-default.md)). A solve that runs several searches — every optimization solve, one per bounded probe — gives each its own stream via `forSearch(searchIndex)`, so a search draws the same way wherever it falls in the sequence; search 0 keeps the configured instance, so a single-search solve is unaffected.

  See also [ADR-0005](docs/adr/0005-config-object-for-solver-configuration.md), [ADR-0010](docs/adr/0010-push-listener-for-solve-progress.md), [ADR-0011](docs/adr/0011-cancellation-token-for-main-chain-search.md) and [ADR-0038](docs/adr/0038-injectable-variable-selector-factory.md).
- **`InconclusiveSearchException`** — the supertype of `LimitExceededException`, `SolverCancelledException` and `RestartsExhaustedException`. `getSolution()`'s `Optional.empty()` means **proven unsatisfiable**; every path that stops early throws instead, so the two can be told apart ([ADR-0043](docs/adr/0043-inconclusive-is-not-unsatisfiable.md)). Thrown from the single-solution searches (`DomWdegLubySearch.getSolution()`, `CutsetConditioningSolver.getSolution()`) and from preprocessing. Every `getSolutions()` stream truncates silently instead — `SolverDecorator.getSolutions` is the single place that applies that, catching the supertype around `preprocess`. See also [ADR-0011](docs/adr/0011-cancellation-token-for-main-chain-search.md).
- **`Statistics`** — shared counters. `getRootSearchSpace()`/`getRemainingSearchSpace()` (via `SearchProgress`) replace the removed `getCurrentSearchSpace()` ([ADR-0033](docs/adr/0033-search-space-metrics-that-mean-something.md)). The two snapshots are first-write-wins (deepest-first as a cancelled stream unwinds), so a phase whose snapshots describe a different search than the figures claim clears them: `clearSearchSpaceSnapshots()`, which `BranchAndBoundSolver` calls once its incumbent seeder is done.
- **`BoundSolver`** — the public API `createSolver` returns, with the CSP already bound.
- **`PropagationResult`** — `propagateWithReasons`'s result: updated domains plus an optional `NogoodConstraint` reason (`null` means the caller falls back to the full assignment).
- **`NogoodStore`** — accumulates learned `NogoodConstraint`s (capped, evicting largest arity first). It is shared across Luby restarts and across one whole B&B search, but no further: `clear()` empties it, and `BranchAndBoundSolver` calls that per solve because a nogood derived under an incumbent bound is not an unconditional fact ([ADR-0048](docs/adr/0048-a-bound-conditional-nogood-lives-for-one-search.md)).

### Solver Chain (Decorator Pattern)

`Solver.Factory.INSTANCE` builds two chains ([ADR-0001](docs/adr/0001-two-chain-decorator-solver-architecture.md)):

**Satisfaction** (`createSolver(csp)`): `NodeConsistency → PropagationFixpoint(snap=true) → SetBranching (set variables only) → IndependentSubproblems → TreeDecomposition → CutsetConditioning → TreeSolver / DomWdegLubySearch`

**Optimization** (`createSolver(csp, objective)`): `NodeConsistency → PropagationFixpoint(snap=false) → SetBranching (set variables only) → BranchAndBound`, whose first solution comes from the satisfaction chain's own search ([ADR-0041](docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md))

`SolverDecorator.getSolutions()` short-circuits when preprocessing reduces every domain to a singleton.

- **`PropagationFixpointSolver`** — one-time preprocessing via `FixpointPropagation`. `snap=true` snaps leftover intervals to their midpoint; `snap=false` leaves them open for B&B.
- **`FixpointPropagation`** — runs a list of `ConstraintConsistency` propagators to a combined fixpoint using a **propagator worklist** ([ADR-0024](docs/adr/0024-propagator-worklist.md)). `PROPAGATORS` is the full catalog; add a propagator with one `FixpointConsistency.of(MyConstraint.class)` entry. `FULL` uses the whole catalog. `Factory.INSTANCE.forProblem(csp, learning)` filters it per CSP once per solve ([ADR-0012](docs/adr/0012-per-csp-propagator-filtering.md)), and that instance is threaded into preprocessing, per-node inference, `SetBranchingSolver` and B&B's continuous bisection. It checks `Cancellation` between propagators.
- **`SetBranchingSolver`** — branches element-in / element-out on undetermined set variables in both chains, repropagating after each branch ([ADR-0004](docs/adr/0004-set-cp-as-a-parallel-stack.md)).
- **`IndependentSubproblemSolver`** / **`TreeDecompositionSolver`** / **`CutsetConditioningSolver`** — structural decomposition. Wired into the satisfaction chain, and reached from the optimization chain only through `BranchAndBoundSolver`'s first-solution search ([ADR-0041](docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md)). `TreeDecompositionSolver` declines a decomposition at the first elimination bag over `MAX_DOMAIN_SIZE_CAP` joint values, before enumerating any clique, and elimination and enumeration are both `Cancellation`-aware ([ADR-0042](docs/adr/0042-tree-decomposition-cost-control.md)). Once it has decomposed, an empty tree result is a final refutation, not a cue to try `inner` ([ADR-0053](docs/adr/0053-a-decomposed-refutation-is-final.md)); the tree CSP joins adjacent cliques with one constraint per edge carrying the whole separator, which is what lets arc consistency make it backtrack-free.
- **`Solver.Factory.componentSolver`** — the solver for one connected, preprocessed component, which `IndependentSubproblemSolver`'s `innerFactory` calls: `TreeDecomposition → CutsetConditioning → DomWdegLubySearch`. It is the one place to pick a different solver for a component of a particular shape; it never decomposes again, so `createSolver` itself cannot stand in for it.
- **`TreeSolver`** / **`DomWdegLubySearch`** — terminal solvers for tree-structured and general CSPs. Both terminal searches and `BranchAndBoundSolver` call `ForcedAssignment.extend` at the top of each node, assigning every variable propagation has left with one discrete value in a single step ([ADR-0052](docs/adr/0052-assign-propagation-forced-variables-in-one-step.md)); it checks no limit or cancellation between those variables.
- **`BranchAndBoundSolver`** — the optimization terminal. It runs its own search rather than delegating to `BacktrackingSearch`.
- **`DepthFirst`** — walks a search whose levels are streams on a heap stack: a level yields `Step`s (a value, or a level to descend into) instead of `flatMap`ping its children, so depth isn't bounded by the thread stack. B&B and `DomWdegLubySearch.getSolutions` use it; `getSolution` keeps its own frame stack ([ADR-0083](docs/adr/0083-search-depth-lives-on-the-heap.md)).
- **`NeighbourhoodSearchSolver`** — wrapper around `BranchAndBoundSolver`, chosen by `Solver.Factory` when `largeNeighbourhoodSearch` is enabled (the default, [ADR-0082](docs/adr/0082-large-neighbourhood-search-is-on-by-default.md)). It interleaves node-budgeted searches around the incumbent with the complete search by driving B&B's package-private `Search`; generators, schedule, decision source and fixer live in `solver.optimization.neighbourhood` ([ADR-0065](docs/adr/0065-large-neighbourhood-search-is-an-opt-in-wrapper-around-branch-and-bound.md)).
- **`BisectionConditioningSolver`** — not a chain decorator. B&B builds one per discrete-complete leaf to resolve continuous residuals. `getSolution()` returns the *first* improving point, not the best.
- `BacktrackingSearch` is a standalone, tested generic implementation not wired into any chain.

**`DomWdegLubySearch`** — dom/wdeg variable ordering plus Luby restarts (`DEFAULT_LUBY_UNIT = 100`). Constraint weights, the `NogoodStore` and a `PhaseMemory` survive across restarts. Each restart reseeds tie-breaking via `restartRandomization`.
- The default selector, `CutsetFirstSelector` (`AdaptiveVariableSelector.Factory.INSTANCE`, both chains), branches on a greedy cycle cutset (`FeedbackVertexSet`) first when it holds at most 10% of the constraint graph's variables, ranked by dom/wdeg, and is plain dom/wdeg otherwise; `Factory.DOM_WDEG` is dom/wdeg alone ([ADR-0066](docs/adr/0066-branch-on-a-small-cycle-cutset-first.md)).
- Both selectors hand equal ratios to a `TieBreak`, built per solve by a `TieBreak.Factory` (`Factory.cutsetFirst(tieBreaks)`, `Factory.domWdeg(tieBreaks)`). The default, `TieBreak.Factory.DEFAULT`, takes the most constrained tied variable in the first run and a random one, from the restart's `restartRandomization` source, after that ([ADR-0073](docs/adr/0073-break-the-first-runs-ties-by-degree.md)).
- A run cut off at its budget records the branches it had already refuted as short nogoods (`restartNogoods`, `RestartNogoods.ADAPTIVE` by default), and drops them again if they stop paying — counted as hits per backtrack by `GroundNogoodConstraint.Hits`. With them on, the per-candidate consistency check skips nogoods, since inference propagates them ([ADR-0057](docs/adr/0057-restart-nogoods-adaptively-kept-by-the-hits-they-score.md)).
- Each restart's failure budget comes from `restartSchedule`: `LUBY` (the default) or `INTERLEAVED`, which alternates by work between Luby and a geometric track so a refutation that needs one long run can finish. The default is the one satisfiable heavy-tailed instances need ([ADR-0054](docs/adr/0054-restart-schedule-is-a-choice-between-diversifying-and-refuting.md)).
- `PhaseMemory` puts the remembered value first. It is written only from the strictly deepest assignment seen ([ADR-0026](docs/adr/0026-solution-guided-phase-saving.md)).
- After `STAGNANT_RESTART_LIMIT` restarts with no new deepest assignment, the weights and the phase memory are both reset ([ADR-0032](docs/adr/0032-adaptive-weight-reset-on-stagnant-restarts.md), [ADR-0039](docs/adr/0039-discard-the-phase-memory-on-stagnation.md)).
- `getSolutions()` has no restarts and doesn't consult the phase memory.
- When `InterchangeableValues.hold` finds the values interchangeable (one domain, only constraints no renaming of values changes), `getSolution` branches on the values already held plus one unheld value; `getSolutions` doesn't, since it must return every renaming ([ADR-0072](docs/adr/0072-one-unheld-value-per-node-when-values-are-interchangeable.md)).

**`BranchAndBoundSolver`**:
- Incumbent pruning, composed with the same `NogoodStore` wiring ([ADR-0002](docs/adr/0002-nogood-learning-as-first-class-constraints.md)).
- A `PhaseMemory` recorded on each strictly improving solution ([ADR-0026](docs/adr/0026-solution-guided-phase-saving.md)), holding the deepest path reached until the first one ([ADR-0061](docs/adr/0061-branch-and-bound-remembers-its-deepest-path.md)) — written in `resolveComplete`, not `accept`, so `firstSolutionSolver`'s solution sets the incumbent without steering the branching ([ADR-0041](docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md)).
- Its own search is a lazy sequence of runs, each a complete DFS from the root abandoned after `DEFAULT_RESTART_FAIL_BASE · DEFAULT_RESTART_GROWTH^(k-1)` failed candidates (every dead end, not only wipeouts); the incumbent, selector weights, phase memory, nogood store and LP gate carry across ([ADR-0051](docs/adr/0051-fail-driven-restarts-for-branch-and-bound.md)). The cutoff grows without bound, so the final run ends un-aborted and a drained stream is still a proof of optimality — the proof rests on that run alone. Restart-on-solution is a different mechanism and stays rejected ([ADR-0028](docs/adr/0028-restart-on-solution-rejected-for-branch-and-bound.md)).
- `incumbentSeeder` (`IncumbentSeeder`) supplies the solutions to start from, and how it finds them is its own business — only incumbents cross back, validated, and every later solution still comes from this class's own search. B&B takes them as the lazy stream `seeds`, adopting and emitting each as it arrives, so a solution found early is reported before the seeder's remaining probes run. The chain passes a `BoundedFirstSolution` over `Solver.Factory.satisfactionSearch`, which finds a feasible solution with Luby restarts and phase saving (so `Statistics#restarts` is no longer always `0` here) and then tightens it with bounded probes — "is there a solution costing at most *m*?" — descending by `stepDivisor`ths of the gap and stopping on the first probe that is neither satisfied nor refuted. Withheld when the problem has any `BoundedDomain` variable. See [ADR-0041](docs/adr/0041-reuse-the-satisfaction-search-for-the-first-solution.md) and [ADR-0044](docs/adr/0044-bounded-probes-for-the-starting-incumbent.md).
- Variable ordering from `SolverConfig`'s `variableSelectorFactory`, so dom/wdeg (cutset-first where a small cutset exists) by default and injectable — same as the satisfaction chain, and it drives the adaptive hooks ([ADR-0038](docs/adr/0038-injectable-variable-selector-factory.md)). Whatever it picks, `branchVariable` substitutes the smallest open *discrete* variable when the choice is a non-singleton `BoundedDomain` one, which no `DomainValuesOrderer` can enumerate; dom/wdeg does pick those, so this is not a selector contract.
- Each new incumbent is also applied as a propagated `LinearBoundConstraint` objective cut, built by `ObjectiveCut` and shared with `BoundedFirstSolution`. Both put it in the problem's own constraint set: B&B's private `Bound` record holds the solve's cut-free structural set plus the applied cut and replaces it per improving solution (reference equality against `ObjectiveCut`'s cache is the staleness check), while a probe `enforce`s its bound once per search. The cut lives in the *search*, not on the problem, so the problem model carries no solver concept — and a caller's own `LinearBoundConstraint` is simply their constraint. `ObjectiveCut.isExpressible` answers, once per solve, whether a cut exists at all: integral coefficients over integral discrete domains. A bound spread across many objective variables narrows nothing on a single pass, which is why it must be a constraint rather than a one-off narrowing ([ADR-0029](docs/adr/0029-objective-cut-as-a-propagated-constraint.md), [ADR-0044](docs/adr/0044-bounded-probes-for-the-starting-incumbent.md), [ADR-0050](docs/adr/0050-the-objective-cut-is-an-ordinary-constraint.md)).
- Both fixpoint levels are woken by changed *variables*, so a constraint new to a problem is invisible to them: B&B declares the cut's scope to the node's `Inference` via its `alsoChanged` overloads, at exactly the nodes that take a new cut on. Declaring per node instead costs an O(scope) propagation that can derive nothing, and measured one optimality proof worse ([ADR-0047](docs/adr/0047-declare-caller-narrowed-domains-to-the-inference.md), [ADR-0050](docs/adr/0050-the-objective-cut-is-an-ordinary-constraint.md)).
- When the objective is a `LinearObjective` (`constant + Σ coefficient·variable`, detected via `instanceof`), an LP relaxation from `solver.optimization.lp`'s `LpModelBuilder`/`LpBound` (ojAlgo) serves three purposes: a per-node bound, most-fractional branching, and an exact fill of continuous variables once every discrete variable is pinned ([ADR-0009](docs/adr/0009-joint-continuous-discrete-optimization.md)). The LP includes an assignment relaxation for GCC-linked tables ([ADR-0020](docs/adr/0020-assignment-relaxation-for-gcc-linked-tables.md)) and reuses a copied model template across nodes ([ADR-0025](docs/adr/0025-lp-model-reuse-across-search-nodes.md)). `LpGate` stops solving the per-node bound once `PATIENCE` consecutive solves have failed to cut, retrying one node in `PATIENCE` and resetting on any cut, so a problem whose relaxation never prunes stops paying for it — except when the objective has no expressible cut to keep the incumbent enforced, where `LpGate.alwaysSolving()` keeps the only bound the node has ([ADR-0046](docs/adr/0046-adaptive-lp-gate-keyed-on-cut-rate.md)).

### Nogoods

`NogoodConstraint` (`constraints.nary`) models a learned nogood as a real `Propagatable` constraint in the fixpoint, registered once via `NogoodFixpointConsistency.INSTANCE`. Implementations: `GroundNogoodConstraint` (ground values), `ValueSetNogoodConstraint` (value sets), `RangeNogoodConstraint` (numeric ranges; only for gapless domains), `SetBoundsNogoodConstraint` (set-CP). Each is whitelisted by concrete class. `Statistics#nogoodRejections` counts nogood-caused rejections but doesn't change their handling. See [ADR-0002](docs/adr/0002-nogood-learning-as-first-class-constraints.md) and [ADR-0030](docs/adr/0030-nogood-learning-is-not-cdcl.md).

### Arc Consistency

`AC3` (`consistency.arc`) is the arc-consistency propagator used everywhere. That covers `PROPAGATORS`' entry, `MAC` (run per search node before the fixpoint), `TreeSolver` and local-search preprocessing. `AC3BitRm` is a tested alternative that is deliberately **not wired in** ([ADR-0022](docs/adr/0022-bitset-and-residue-arc-consistency-ac3bitrm.md)).

`revise` asks `BinaryConstraint#mayPruneAlongArc` before scanning the domain product, so a constraint whose support condition is decidable from the to-side domain alone can decline the scan. `BinaryNotEqualsConstraint` is the only override (`size() <= 1`). The contract is one-sided — `false` asserts every from-value has support, so a wrong `false` loses propagation silently; an empty to-side must return `true`. No type is ever excluded from AC3 ([ADR-0045](docs/adr/0045-cheap-arc-prechecks-over-excluding-types-from-ac3.md)). AC3's arcs do leave out a `BinaryDecomposable`'s pairs when the constraint `propagatesItsDecomposition()` (AllDiff, Circuit, SubCircuit over three or more variables); `getAllBinaryConstraints()` still builds them on request for cutset splitting and local search ([ADR-0074](docs/adr/0074-a-constraint-that-propagates-its-own-decomposition-gives-ac3-no-arcs.md)).

### Local Search Chain

`LocalSolver.Factory.INSTANCE.createLocalSolver(maxAttempts, maxSteps, factory, LocalSolverConfig)` builds:

```
NodeConsistency → UnaryComparatorBounds → BinaryComparatorBounds → OffsetBounds → AC3 → AllDiff/Circuit/SubCircuit → SumBounds → LinearBounds → CountValue → InverseArc → AmongValue → AtLeastN/AtMostN → CumulativeTimetable → GlobalCardinalityValue → LexBounds → TuplesGAC → IndependentSubproblems → MinConflicts
```

- Seeded by `RandomAssignmentFactory`, `GreedyAssignmentFactory` or `FallbackAssignmentFactory`.
- `LocalSolverConfig` carries a `LocalSolverListener`. The 3-arg overload is deprecated.
- Routing: all-boolean with no `ExactlyOne`/`AtLeastN` → `WalkSATSolver`. Objective with `ExactlyOneConstraint` → `LargeNeighborhoodSolver`. Otherwise `RaceLocalSolver` races `MinConflictsSolver` against `TabuSearchSolver`, wrapped in `IndependentSubproblemLocalSolver` ([ADR-0003](docs/adr/0003-race-competing-strategies-over-predictive-routing.md)).
- Leaf solvers run `maxAttempts` restarts in parallel.
- `LocalSearchSupport.conflictConstraints` keeps the original constraint alongside an incomplete binary decomposition ([ADR-0008](docs/adr/0008-decomposition-completeness-flag.md)).

### Constraint Construction

`CSP.Builder` provides fluent helper methods; every constraint class also has a static `of()` factory.

**Unary**
```java
csp.equalsConstraint(v, value)                     // v == value (value must be Comparable<T>)
csp.notEqualsConstraint(v, value)                  // v != value (value must be Comparable<T>)
csp.predicateConstraint(v, predicate)
csp.comparatorConstraint(v, Operator.GEQ, value)   // v >= value (any Comparable<T>)
csp.setMembershipConstraint(s, element)            // element in s (set variable)
```

**Binary**
```java
csp.equalsConstraint(v1, v2)
csp.notEqualsConstraint(v1, v2)
csp.notEqualsChainConstraint(List.of(v1, v2, v3))  // consecutive pairs differ
csp.offsetConstraint(v1, offset, Operator.EQ, v2)  // v1 + offset == v2
csp.comparatorConstraint(v1, Operator.LEQ, v2)     // any Comparable; NEQ is rejected -- use notEqualsConstraint
csp.logicConstraint(b1, LogicOperator.OR, b2)       // AND/OR/XOR/NAND/NOR/XNOR
csp.elementConstraint(index, result, array)          // result = array[index] (1-based, fixed List<T>)
csp.elementVariableConstraint(index, result, vars)   // result = vars[index] (1-based, List<Variable<T>>)
csp.biPredicateConstraint(v1, v2, predicate)
csp.subsetConstraint(left, right)                    // left ⊆ right (set variables)
csp.disjointConstraint(left, right)                  // left ∩ right = ∅ (set variables)
csp.intersectionCardinalityConstraint(left, right, Operator.LEQ, 1)  // |left ∩ right| <= 1 (only LEQ/LT propagate)
csp.partitionConstraint(parts, universe)             // parts partition a fixed universe (set variables)
```

**N-ary**
```java
csp.allDiffConstraint(Set.of(v1, v2, v3))
csp.atMostOneConstraint(Set.of(b1, b2, b3))
csp.atMostNConstraint(Set.of(b1, b2, b3), n)
csp.atLeastNConstraint(Set.of(b1, b2, b3), n)      // prefer for local search
csp.atLeastNConstraintWithCounting(Set.of(b1, b2, b3), n)  // prefer for backtracking
csp.exactlyOneConstraint(Set.of(b1, b2, b3))
csp.sumConstraint(Set.of(v1, v2, v3), Operator.EQ, 10)      // constant or variable target
csp.maxConstraint(Set.of(v1, v2, v3), Operator.LEQ, 10)     // constant or variable target
csp.minConstraint(Set.of(v1, v2, v3), Operator.GEQ, 0)      // constant or variable target
csp.productConstraint(Set.of(v1, v2, v3), Operator.EQ, 24)
csp.divisionConstraint(dividend, divisor, Operator.EQ, 3)
csp.absoluteDifferenceConstraint(v1, v2, Operator.LEQ, 3)   // constant or variable target
csp.linearConstraint(Map.of(v1, 2, v2, 3), Operator.LEQ, 10)  // constant or variable target
csp.linearBooleanConstraint(Map.of(b1, 2, b2, 3), Operator.LEQ, 10)  // over Variable<Boolean>; distinct name because of erasure
csp.countConstraint(Set.of(v1, v2, v3), value, Operator.EQ, 2)        // constant or variable target
csp.amongConstraint(Set.of(v1, v2, v3), Set.of(a, b), Operator.EQ, 2) // constant or variable target
csp.inverseConstraint(List.of(f1, f2, f3), List.of(g1, g2, g3))        // f[i]==j ↔ g[j-1]==i+1
csp.globalCardinalityConstraint(Set.of(v1, v2, v3), Map.of(a, 2, b, 1))   // globalCardinalityRangeConstraint for ranges
csp.nValueConstraint(Set.of(v1, v2, v3), count)     // count is a variable, so it can be minimized
csp.binPackingConstraint(bin, weights, capacities)
csp.cumulativeConstraint(starts, durations, resources, limit)
csp.disjunctiveConstraint(starts, durations)        // unary resource; edge-finding + detectable precedences
csp.tuplesConstraint(Set.of(Valuation.of(...), ...))           // extensional (table)
csp.starredTuplesConstraint(Set.of(Map.of(v1, 1, v2, NaryStarredTuplesConstraint.STAR), ...))
csp.conflictTuplesConstraint(Set.of(Assignment.of(...), ...))  // forbidden combinations
csp.valueDisjunctionConstraint(Map.of(v1, 1, v2, 2))           // v1==1 OR v2==2
csp.valueConjunctionConstraint(Map.of(v1, 1, v2, 2), Operator.EQ)  // v1==1 AND v2==2 (also NEQ)
csp.increasingConstraint(List.of(v1, v2, v3))
csp.decreasingConstraint(List.of(v1, v2, v3))
csp.orderedConstraint(List.of(v1, v2, v3), Operator.LT)  // LT/LEQ/GEQ/GT
csp.lexConstraint(List.of(a1, a2), Operator.LEQ, List.of(b1, b2))
csp.lexChainConstraint(rows, Operator.LEQ)           // rows ordered as one constraint; opt-in, the parser emits pairwise lex (ADR-0062)
csp.predicateConstraint(Set.of(v1, v2, v3), predicate)
csp.circuitConstraint(List.of(s0, s1, s2))           // Hamiltonian circuit, 1-indexed successors
csp.subCircuitConstraint(List.of(s0, s1, s2))        // circuit through some nodes; self-loop = sits out
csp.diffnConstraint(xs, ys, widths, heights)          // diffnVariableConstraint for variable sizes
csp.regularConstraint(sequence, automaton)            // DFA-constrained sequence
```

**Reification**
```java
csp.reifyConstraint(b, constraint)    // b <-> constraint
csp.impliesConstraint(b, constraint)  // b -> constraint
```

`AndConstraint` wraps a set of constraints as a single one (chiefly as a reification body). A body that is `Negatable` (the comparisons, equality, disequality, offset, absolute difference, and `AndConstraint`, whose negation `NotAndConstraint` propagates as a clause) has its `negation()` propagated while its indicator is false; any other body is only checked once fully assigned. A reified body, its negation and a conjunct are never AC3 arcs, so a binary propagator that is bounds-only calls `BinaryConstraint#forwardCheckInto` once a side is a single value ([ADR-0080](docs/adr/0080-constraints-ac3-never-sees-do-their-own-forward-checking.md)). A `Variable`-target sibling (`SumVariableConstraint`, `MaxVariableConstraint`, `CountVariableConstraint`, …) extends `NaryConstraint` directly because `UniformNaryConstraint#isSatisfiedBy` is `final` — but that reason only applies from three variables up. Count the total first: a two-variable sibling (`SquareVariableConstraint`, operand plus target) extends `BinaryConstraint`, whose `isSatisfiedBy(L, R)` is abstract, and so gets AC3 arc participation that `NaryConstraint` would forgo. Notable propagators with their own ADRs:
- GCC: [ADR-0016](docs/adr/0016-flow-based-gac-for-global-cardinality-constraint.md), [ADR-0017](docs/adr/0017-range-based-gac-for-global-cardinality-constraint.md)
- disjunctive: [ADR-0018](docs/adr/0018-disjunctive-edge-finding-propagator.md)
- tables: [ADR-0021](docs/adr/0021-bitset-indexed-gac-for-table-constraints.md)
- linear EQ: [ADR-0023](docs/adr/0023-subset-sum-gac-for-linear-equality-constraints.md)
- parity tables: [ADR-0055](docs/adr/0055-parity-tables-are-reasoned-about-jointly-as-a-gf2-system.md)
- pigeonholes: [ADR-0056](docs/adr/0056-pigeonholes-are-counted-as-an-all-different-over-hole-choices.md)
- systems of 0/1 linear equalities (`LatticeSystems`, in `solver.redundant` beside parity and pigeonholes): [ADR-0059](docs/adr/0059-binary-equality-systems-are-solved-jointly-by-lattice-reduction.md)
- circuit vs sub-circuit: [ADR-0027](docs/adr/0027-xcsp3-circuit-is-a-sub-circuit.md)
- product: [ADR-0035](docs/adr/0035-signed-interval-and-coverage-product-propagation.md)
- cumulative: [ADR-0037](docs/adr/0037-energetic-reasoning-for-cumulative-constraints.md)

Everything else is in each class's own Javadoc.

### Key Conventions

- **Immutability**: `Assignment`, `Variable` and constraints use Lombok `@Value`; `CSP` uses `@Builder`/`@Singular`. Constraint subclasses use `@SuperBuilder` + `@EqualsAndHashCode(callSuper = true)`.
- **Lombok**: `@Value`, `@Builder`, `@SuperBuilder`, `@Singular`, `@Slf4j` are used extensively. Don't hand-write what Lombok provides.
- **Static factories**: use a constraint's `of()` rather than `.builder()...build()` in production code.
- **Null safety**: JSpecify `@NonNull`/`@Nullable` throughout; `Optional` for nullable returns.
- **Logging**: solvers and consistency algorithms use `@Slf4j`.
- **Assertions**: preconditions (e.g. equal list sizes) use Java `assert`.
- **Javadoc cross-references**: use `{@link}`/`{@linkplain}`, not `{@code}`, for any real program element — class, method or field (check the class's own fields/record components before assuming a name is unlinkable). `{@link}` breakage fails the build; `{@code}` silently rots. Only use `{@code}` for things that aren't linkable (local names, concepts, classes that can't be imported).
- **Erasure-colliding overloads get distinct names** (`linearBooleanConstraint`, `diffnVariableConstraint`, `globalCardinalityRangeConstraint`).
- **`Operator`** (EQ, NEQ, LT, GT, LEQ, GEQ) and **`LogicOperator`** (AND, OR, XOR, NAND, NOR, XNOR) live in the `constraints` package.
- **`ConstraintConsistency`** (`consistency`) — `apply(csp) → Optional<csp>`, plus `applyWithReason(csp, changedSinceLastRun)` for explanation. `FixpointConsistency.of(Type.class)` runs one constraint type to fixpoint with per-object dirty tracking ([ADR-0019](docs/adr/0019-fixpointconsistency-per-object-dirty-tracking.md)). `NogoodFixpointConsistency` is its nogood-specific sibling.
- **`Propagatable`** — `propagate(domains)`, `propagateWithReasons`, `explainInfeasible` and `isNecessarilySatisfied`. Implementations only ever `domains.get(v)` and never iterate the map, which is what lets `DomainOverlay` stand in for a full copy ([ADR-0031](docs/adr/0031-domain-overlays-instead-of-whole-map-copies.md)).
- **`IncrementalPropagatable`** — opt-in: `FixpointConsistency` keeps its state per constraint in the run's `PropagatorStates`, updated from changed variables, and the result's domains carry it to the next fixpoint (count constraints, and tables of four or more variables, which keep their live tuples; `keepsState()` lets an instance decline; [ADR-0085](docs/adr/0085-incremental-propagator-state-is-handed-over-with-the-domains.md)).
- **`BinaryDecomposable`** — n-ary constraints expressible as binary constraints; `isDecompositionComplete()` per [ADR-0008](docs/adr/0008-decomposition-completeness-flag.md).

### XCSP3 Instance Parsing

`parser.xcsp3` reads an XCSP3 instance via `org.xcsp:xcsp3-tools` ([ADR-0014](docs/adr/0014-xcsp3-parser-via-callback-library.md)).
- **Entry point**: `Xcsp3Parser.parse(Path) → Xcsp3Instance`, i.e. `csp`, an optional minimize-oriented `objective` and a `maximize` flag. A sum objective is always a real `LinearObjective`.
- **`Xcsp3CallbackHandler`** implements `XCallbacks2`, mapping each construct onto the builder API. Unsupported variants throw `UnsupportedXcsp3ConstraintException` rather than under-constraining the model. `<group>`/`<slide>` are expanded by the library.
- **Intension**: `<intension>` trees go through `recognizeConstraint`, which tries each registered `ConstraintRecognizer` in order. An unrecognized shape over one or two variables falls back to a `UnaryPredicateConstraint`/`BinaryPredicateConstraint` via `IntensionExpressionEvaluator`; over three or more it throws `UnsupportedXcsp3ConstraintException` rather than build an n-ary `PredicateConstraint` that prunes nothing ([ADR-0067](docs/adr/0067-unrecognized-wide-intensions-fail-parsing.md)). The registration order is load-bearing — see `Xcsp3CallbackHandler#recognizers`. `TabulationRecognizer`'s position splits auxiliary-free recognizers from reifying ones ([ADR-0034](docs/adr/0034-tabulating-small-scope-intension-constraints.md)). `resolveVariable` is the value-producing half of the grammar, materializing memoized auxiliaries for `neg`/`add`/`sub`/`div`/`mod`.
- **Reification**: `loadCtr` stashes the current `XCtr#reification`, and `addOrReify` wraps constraints accordingly. `HALF_TO` is unsupported.
- **Deferred work**: 2D `noOverlap` (with redundant cumulative projections) and single-value counts sharing a list (consolidated into a GCC) are flushed in `toInstance()` ([ADR-0036](docs/adr/0036-joint-bounds-for-redundant-cumulative-capacity.md)).
- **`Xcsp3ProblemRunner`** (main sources) — a competition-style single-instance CLI (`s`/`o`/`v`/`c` lines). The `v` line is checkable by `xcsp3-tools`' `SolutionChecker`. Its time budget covers the parse too: `Xcsp3Parser.parse(path, cancellation)` checks the token per constraint, table tuple and automaton transition, but not inside `xcsp3-tools`' own XML processing. Anything that ignores the cancellation is cut off by a watchdog, which answers `s UNKNOWN` and exits a few seconds past the limit unless the answer has begun.

### Tests and Benchmarks

- **End-to-end examples** live in `io.github.rcrida.jcsp.solver.examples` (classic puzzles, scheduling, and CSPLib `ProbNNN*Test` instances), plus `Xcsp3InstanceTest` for parsed XCSP3 files.
- **Benchmark harnesses** live in `src/test/java`. None is run by surefire. All pin a fixed restart seed.
  - `NogoodPropagationBenchmark` — nogood-store overhead.
  - `CsplibBenchmarks` — JMH ([ADR-0013](docs/adr/0013-in-tree-jmh-benchmarks.md)).
  - `Xcsp3CompetitionRunner` — runs the bundled corpus at `src/test/resources/xcsp3/competition/`, or every instance in and below a given folder, one process per instance, cross-checking every solution with `SolutionChecker`. Use it for regression checks after parser or solver changes.
  - `src/test/resources/xcsp3/sat/` — SAT-shaped instances from the XCSP3 `Sat` and `Dubois` series, kept out of the competition corpus so its sweep time is unaffected. Pass it to `Xcsp3CompetitionRunner` as the instance directory.
  - `src/test/resources/xcsp3/tree/` — instances that reach `TreeSolver` with real trees (Hanoi, Renault, Rlfap-graph, StillLife, Primes series): single trees of up to 125 arcs, hundreds of small component trees, and one instance refuted through its trees. Run it the same way after touching tree-structured solving.
  - `src/test/resources/xcsp3/series/<Series>/` — instances from official XCSP3 series, each answered conclusively by jcsp within the runner's 60s: quick ones guard against regressions, slower ones (tens of seconds) are targets for performance work. One folder per series; pass `series/` to run them all.
  - `src/test/resources/xcsp3/benchmark/<split>/<tier>/` — a family-capped set from the 2022–2025 competitions, for performance work: tiers `quick` (under 5s), `perf` (5–60s) and `gap` (not solved on every seed), split by family into `measured` (tune against) and `heldout` (confirm on). `manifest.tsv` holds each instance's tier and the jcsp/Choco reference results it was chosen from. Each release's per-folder results, which the runner prints as a table when run over `benchmark/`, are added to `docs/benchmarks.md`.
Run any of them with:

```bash
mvn test-compile
java -cp target/classes:target/test-classes:$(mvn -q dependency:build-classpath -Dmdep.outputFile=/dev/stdout) <main-class> [args]
# <main-class>: io.github.rcrida.jcsp.benchmark.NogoodPropagationBenchmark
#               org.openjdk.jmh.Main CsplibBenchmarks        (optional regex to filter)
#               io.github.rcrida.jcsp.parser.xcsp3.Xcsp3CompetitionRunner [instanceDir] [timeLimitSeconds]   (default: bundled corpus, 60s;
#                 add -Dxcsp3.runner.modelInfo=false before the class for unfamiliar instances: its in-process model-size parse has no time limit)
```
