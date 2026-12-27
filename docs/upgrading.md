# Upgrading jcsp

What changes for a caller in each release that changed anything visible. Newest first.

## Upgrading from 8.0.0

- **Removed: `IncreasingConstraint` and `DecreasingConstraint`.** Use `OrderedConstraint.of(variables, Operator.LEQ)` and `OrderedConstraint.of(variables, Operator.GEQ)`; `OrderedConstraint` takes `LT` and `GT` too. The builder's `increasingConstraint` and `decreasingConstraint` are unchanged and now build an `OrderedConstraint`, whose `toString` reads `ordered(<=)` / `ordered(>=)` instead of `increasing` / `decreasing`. Propagation is the same: GAC on discrete domains, bounds consistency on continuous ones.
- **`OrderedConstraint` is now propagated by its own chain pass.** It was missing from the fixpoint's catalog, so an XCSP3 `<ordered>` chain was propagated pairwise by AC3 only. Solutions are unchanged; search order can differ.

## Upgrading from 7.0.0

**Indices and successor values now count from 0** in five constraints, hence the major version ([ADR-0093](adr/0093-indices-count-from-zero.md)). A model written for 7.x still compiles but means something different, so every use needs checking:

- **`elementConstraint(index, result, array)`** (`BinaryElementConstraint`) and **`elementVariableConstraint(index, result, vars)`** (`NaryElementConstraint`): `index == 0` selects the first entry, as `List.get` does. Shift an index domain of `1..n` down to `0..n-1`.
- **`inverseConstraint(f, invf)`** (`InverseConstraint`): `f[i] == j ↔ invf[j] == i`, with values in `0..n-1`.
- **`circuitConstraint(successors)`** (`CircuitConstraint`) and **`subCircuitConstraint(successors)`** (`SubCircuitConstraint`): node `i` is `successors.get(i)` and its value is the next node's position, in `0..n-1`. In a sub-circuit, `successors.get(i) == i` means node `i` sits out.

A 7.x model that keeps its 1-based domains finds no solution where index `n` was needed, and may find solutions that read one entry to the right of the intended one. Parsed XCSP3 instances need no change: the parser now posts these constraints directly on a 0-based instance's variables instead of on a shifted copy of each, so their search can differ.

- **A two-list XCSP3 `channel` whose lists have different `startIndex` values** is now read as the XCSP3 checker reads it: a value of one list is a position in the other. It was read one position off, and could fail with an exception.
- **`inverseConstraint` removes a value outside `0..n-1`** instead of throwing, as `elementConstraint` does.

**dom/wdeg's conflict credit is pluggable.** A `ConflictCredit` (new, in `solver.backtrackingsearch.selector`) decides which constraint weights an inference failure raises; `AdaptiveVariableSelector.Factory.cutsetFirst` and `domWdeg` take one as a second argument. The default is now `ConflictCredit.DECISION_AND_CULPRIT`, which also raises the constraint that failed ([ADR-0094](adr/0094-credit-both-the-decision-and-the-constraint-that-failed.md)): solutions and optima are unchanged, search order changes, and `ConflictCredit.DECISION` restores the 7.0.0 ordering. To report the constraint that failed, three signatures change:

- **`AdaptiveVariableSelector.onConflict(Conflict)`** replaces `onConflict(Variable, Assignment)`. A `Conflict` (new) carries the decision variable, the assignment and the culprit, if known.
- **`ConsistencyResult` has a third component, `culprit`**: a `Culprit` (new) naming the constraint whose propagation emptied a domain and the domains it ran on, or `null`. Code that constructs the record directly, or deconstructs it in a pattern, needs the extra component; the `feasible` and `infeasible` factories are unchanged.
- **`ConstraintConsistency.narrow(csp, view, updates, changed, cancellation)` returns a `Narrowing`** (new) instead of `Optional<Set<Variable<?>>>`, so a failing pass can name its culprit. Only a pass that overrides this overload, as `AC3` does, is affected.

**Branch-and-bound records restart nogoods**, under the same `SolverConfig.restartNogoods` the satisfaction chain uses, and its fixpoint then propagates nogoods ([ADR-0092](adr/0092-branch-and-bound-records-restart-nogoods.md)). Solutions and optima are unchanged; search order changes. `RestartNogoods.NONE` restores the 7.0.0 behaviour.

## Upgrading from 6.6.0

No solution set changes: on the benchmark set every result and objective is the same as 6.6.0's. One method is removed, hence the major version:

- **Removed: `Propagatable.propagate(domains, changedSinceLastRun)`**, the overload that took a hint of which variables had changed. Only the nogood-learning path still passed the hint, and only `DiffnConstraint` and `DiffnVariableConstraint` used it. Override `propagate(domains)` instead; a constraint that wants to work from what changed implements `IncrementalPropagatable`.
- **New `Propagatable` defaults** tell the fixpoint when and in what order to run a constraint ([ADR-0091](adr/0091-propagators-run-only-when-they-can-prune-cheapest-first.md)). A custom constraint needs no change; each default is the safe answer:
  - `wakeEvents(variable)`: the `DomainEvent`s (new, in `domains`) on that variable after which the constraint can prune; default every event. Never declare fewer than the propagation reads, or it silently prunes less.
  - `propagationCost(domains)`: the constraint's `PropagationCost` level (new); default linear in the scope.
  - `isIdempotent()`: whether one call always reaches the constraint's own fixpoint, so its own narrowing doesn't queue it again; default `false`.
- **The fixpoint schedules single constraints, cheapest level first**, instead of running whole constraint types in catalog order. Node counts are unchanged on the benchmark set, but `SolverListener.onPropagatorProgress` now reports each constraint's step, so one fixpoint can report the same `FixpointConsistency` many times.
- **`FixpointConsistency` leaves out unary constraints `NodeConsistency` has already applied**, which is every unary constraint except those over a continuous domain ([ADR-0090](adr/0090-unary-constraints-are-applied-once-before-search.md)). Every solver chain runs `NodeConsistency` first; code that runs `FixpointConsistency` or `FixpointPropagation` on its own without it gets no pruning from those constraints, though search still checks them.
- **A parsed binary constraint over one variable twice** (such as `x = x²`) becomes the unary constraint it amounts to, which node consistency applies in full before search. No bundled instance has one.

## Upgrading from 6.5.0

Nothing is removed or changed incompatibly, and no solution set changes. Search order changes on some instances:

- **`Variable.hashCode()` is spread across the whole 32-bit range.** It was linear in the variable's index, so a set's hash code, which sums its elements', collided for any two scopes with the same index sum. Hash sets and maps of variables or of constraints now iterate in a different order.
- **Search no longer depends on hash order.** Ties in the tree decomposition's elimination order, its clique order, nogood eviction, the cutset and tree searches' breadth-first orders, and which nogood is cited for a wipeout are now broken by variable index or by order found. Node counts, and which solution comes first, can therefore differ from 6.5.0 on some instances.
- **`AdaptiveVariableSelector.select(csp, assignment, parent, assignedSinceParent)`** is new: the search tells the selector each node's parent assignment and what the node assigned beyond it. Its default ignores the hint, so a custom selector needs no change; one that keeps state per assignment can update it by the change instead of the whole assignment ([ADR-0089](adr/0089-per-node-work-follows-the-change-not-the-problem.md)).
- **`ForcedAssignment.extend(csp, assignment, parent, forced)`** looks only at the domains `csp` changed since `parent`, whose singletons `assignment` must already hold, and reports what it forces.
- **`ConstraintSatisfactionProblem.forEachDomainChangedFrom(base, action)`** and **`hasSameVariablesAs(other)`** are new; both are immediate when one problem's domains were derived from the other's.

## Upgrading from 6.4.0

Nothing is removed or changed incompatibly, and no solution set changes. Branch and bound with a `LinearObjective` searches differently:

- **The LP relaxation now narrows domains by reduced cost** when it does not prune a node, from a bound jcsp re-derives from the solve's duals rather than trusting the solver's ([ADR-0087](adr/0087-reduced-cost-filtering-with-a-self-certified-dual-bound.md)).
- **The LP is solved at fewer nodes**, paced by the search's failures. A node in between is bounded and filtered by re-taking the last certificate solved above it, without solving ([ADR-0088](adr/0088-a-sparse-lp-schedule-backed-by-stale-dual-certificates.md)).
- **`LpBound` has a third component, `certificate`**, a `DualCertificate` (new, in `solver.optimization.lp`). The two-argument constructor remains and gives `DualCertificate.NONE`; code that deconstructs the record in a pattern needs the extra component.

## Upgrading from 6.3.0

Nothing is removed or changed incompatibly. One fix changes answers:

- **`circuitConstraint` no longer reports a satisfiable circuit unsatisfiable.** When propagation completed a chain through every node in one call, the edge closing that chain into the circuit was deleted as if it closed a sub-tour. A satisfaction search could then answer unsatisfiable, and a branch-and-bound search could drain without the optimum. It depended on propagation order, so it showed up rarely. XCSP3's `circuit` maps to `subCircuitConstraint`, which was not affected.

Domains of numbers are now numeric wherever jcsp builds them:

- **`NumericSingletonDomain.of(N)`** is new. A search assignment of a number, SubCircuit's forced self-loops, the pigeonhole constraint's holes, and `toBuilder()` on `NumericEmptyDomain` and `NumericSingletonDomain` all build numeric domains. An `ObjectSingletonDomain` holding a number had silently switched off numeric fast paths such as the all-different's array index. Domains still compare equal across types, so `NumericSingletonDomain.of(2)` equals `new ObjectSingletonDomain<>(2)`.
- **With assertions enabled, `DiscreteDomain.of` and `DiscreteDomain.builder()` reject numbers alone**; use `NumericDiscreteDomain.of`. Narrowing a mixed domain such as `{1, "one"}` down to `{1}` through `toBuilder()` is still allowed.

The other addition:

- **`ConstraintSatisfactionProblem.withStructureOf(template)`** gives a problem's domains and nogoods over `template`'s constraint graph, which must cover the same variables with domains at least as wide. Branch and bound uses it to build each objective cut's graph once rather than at every node that takes the cut on.

On the benchmark instances checked, node counts are unchanged.

## Upgrading from 6.2.0

Nothing is removed or changed incompatibly, and no solution set changes. Search order does change once ([ADR-0086](adr/0086-a-constraint-iterates-its-scope-in-variable-index-order.md)):

- **An n-ary constraint iterates its scope in variable-index order**, whatever order it was given in, and its coefficients, literals and operands follow. `Set.of` and `Map.of` iterate in an order the JVM salts on each launch, so the same model at the same seed could search differently from one run to the next; now it searches the same way every run. A constraint whose meaning depends on position (lex, circuit, element, …) keeps its own lists as given.
- **A binary constraint's `getVariables()` is left then right.**
- **`NaryConstraint`, `BinaryConstraint` and `UnaryConstraint` return `getVariables()` as a `SequencedSet`**, so `getFirst()` and `reversed()` are available; `Constraint.getVariables()` is still a `Set`. `NaryConstraint`'s builder keeps its `variable`, `variables` and `clearVariables` methods.
- **`BooleanDomain` tries `false` before `true`.**
- **`Scope`** (`variables`) builds ordered, unmodifiable scopes: `Scope.of(...)` in the order given, `Scope.byIndex(...)` for a collection or a variable-keyed map in index order.

Node counts, and which solution comes first, can therefore differ from 6.2.0. The other additions:

- **`IncrementalPropagatable.keepsState()`** lets an instance decline to keep state, for when updating it would cost more than recomputing; by default it keeps it.
- **`NaryTuplesConstraint` and `NaryStarredTuplesConstraint` implement `IncrementalPropagatable<LiveTuples>`**: tables of four or more variables keep their live tuples between calls, in **`LiveTuples`**, and narrow them by the variables that changed. Smaller tables decline.
- **An all-different's explanation of infeasibility no longer depends on what it propagated before**: it can cite a different, equally valid, Hall set than 6.2.0 did for the same domains.

## Upgrading from 6.1.1

Nothing is removed or changed incompatibly, and no solution set changes; on the benchmark instances checked, node counts are unchanged too. The additions:

- **`IncrementalPropagatable`** is an opt-in `Propagatable` for a constraint that can keep what it derives from the domains and bring it up to date from the variables that changed (`initialState`, `update`, `propagateFrom`). The fixpoint keeps that state, a `PropagatorState`, with the domains it describes, in `PropagatorStates`, and the next fixpoint over them starts from it ([ADR-0085](adr/0085-incremental-propagator-state-is-handed-over-with-the-domains.md)). `CountConstraint` and `CountVariableConstraint` implement it, with `ValueCount.State`; every other caller still uses `propagate`. `ConstraintSatisfactionProblem.withDomains(Map, PropagatorStates)`, `getPropagatorStates` and `propagatorStatesOwner`, and `DomainOverlay`'s `isOver`, `runStates` and `collectedStates`, carry it.
- **`BinaryConstraint.hasSupportAlongArc`** answers arc consistency's per-value support question; by default it tries the other side's values in turn, as `AC3` did. `BinaryElementConstraint` overrides it with an index of where each array value sits. A subclass that can find a support directly may override it, with the same answer.
- **`Propagatable.isNecessarilyViolated`** says whether a constraint cannot hold over the given domains; by default, whether `propagate` finds them infeasible. Reification asks it of its body, and `BinaryOffsetConstraint` answers its comparisons from the bounds.
- **A global cardinality constraint's violating subset can differ.** Its flow now places more of the flow before searching, so an infeasible network can cite a different, equally valid, subset in its explanation.

## Upgrading from 6.1

- **An LP relaxation the solver didn't decide no longer prunes or bounds.** `LpModelBuilder.solve` used to return `Optional.empty()`, meaning infeasible, for any LP that ojAlgo reported as not feasible, `FAILED` and `INVALID` included, and took a merely `FEASIBLE`, `APPROXIMATE` or `UNBOUNDED` result's value as a lower bound. Either could cut search nodes that held better solutions. It now returns empty only for `INFEASIBLE`, a bound only for an optimal solve, and the new `LpBound.UNKNOWN` (a lower bound of negative infinity with no solution) for anything else. A caller of `LpModelBuilder.solve` that treated every present result as finite should check for `UNKNOWN`.
- **ojAlgo is 57.7.0.** It fixes LP solves that reported feasible problems infeasible, which branch and bound read as a reason to prune. jcsp still runs on Java 21; ojAlgo 58 needs Java 22 and is not used.

## Upgrading from 6.0

- **Offset and absolute-difference constraints prune more.** Once one side of a `BinaryOffsetConstraint` or `AbsoluteDifferenceConstraint` holds a single value, every value of the other side it rules out is removed, not only those outside the bounds. `NEQ` used to prune nothing, so in 6.0.0 a false reification indicator over either constraint narrowed nothing despite the note below.
- **A strict unary comparison removes its bound.** `UnaryComparatorConstraint` with `LT` or `GT` clipped a discrete domain as if it were `LEQ`/`GEQ`, so `x < 1` kept `1`; it now removes it.
- **`AndConstraint` is `Negatable`.** Its negation is the new `NotAndConstraint`, so a false indicator over a conjunction now propagates as a clause: once every conjunct but one holds, the last is forced to fail.

- **Large neighbourhood search is on by default.** `SolverConfig.largeNeighbourhoodSearch` now defaults to `LargeNeighbourhoodSearch.DEFAULT`, so an optimization solve that runs past 50,000 nodes interleaves neighbourhood searches around its incumbent ([ADR-0082](adr/0082-large-neighbourhood-search-is-on-by-default.md)). Optimality is still proved by the complete search, but the order solutions are found in, node counts and solve times change; large instances that end without a proof usually finish with a better cost. Set `LargeNeighbourhoodSearch.OFF` for the previous behaviour. `Xcsp3ProblemRunner` follows the default and takes `nolns` (or `lns`) as its fourth argument to force it.
- **Searches no longer overflow the thread stack.** `BranchAndBoundSolver` and `DomWdegLubySearch.getSolutions()` recursed a few stack frames per decision and threw `StackOverflowError` some thousands of decisions deep on a default stack; their depth now lives on the heap ([ADR-0083](adr/0083-search-depth-lives-on-the-heap.md)).
- **An optimization solve reports its first solution as soon as it has it.** The starting incumbent's bounded probes used to finish before branch-and-bound emitted anything, so a probe running to the deadline held back a solution found long before, as late as the time limit. `IncumbentSeeder` gains a default method, `seeds`, the lazy stream of improving solutions that `BranchAndBoundSolver` now consumes; a seeder implementing only `seed` behaves as before.
- **`onPropagatorProgress` reports only what changed, and a listener no longer slows a solve.** Its parameters are now the propagator and a map of the variables it narrowed to their new domains, in place of the whole domain maps before and after and their domain sums. Registering any `SolverListener` used to switch propagation to a path that copied and compared every domain per propagator; that path is gone ([ADR-0084](adr/0084-propagation-progress-reports-only-what-changed.md)). `FixpointPropagation.notifyIfDomainSumReduced` and `SumComparison` are replaced by `notifyProgress`.

None of these changes a solution set; node counts and solve times can change.

- **XCSP3: an `eq`/`ne`/`iff` between an arithmetic expression and a variable kept its meaning.** Over domains too wide to tabulate, `eq(mul(x,30),y)` was parsed as "`x` is non-zero exactly when `y` is", and a variable declared wider than `{0,1}` in such a channel was read as `v == 1`. Instances using these shapes could get solutions that violate them. A lone `mul(var,const)` side is now a linear constraint, a wide variable in a channel is true when non-zero (and confined to 0 or 1 under `eq`), and a channel that `ne`s a wide variable over three or more variables now fails to parse rather than being mis-modelled.
- **`Xcsp3ProblemRunner` declares the objective.** Once parsed, before solving, it prints `c objective: minimize`, `maximize` or `none`, a comment line the competition format allows. `Xcsp3CompetitionRunner` takes from it whether an instance optimizes, which it used to assume of every instance when run with `-Dxcsp3.runner.modelInfo=false`.

## Upgrading from 5.1

6.0.0 reorganises packages so that each depends only on those below it, with no cycles, and splits `solver` into subpackages. The reorganisation changes no behaviour; most code only needs its imports updated:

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
- **`FixpointConsistency` is generic**, `FixpointConsistency<C extends Constraint & Propagatable>`, and `of(Class<C>)` accepts only a type that is both. Every constraint jcsp ships is; a custom `Propagatable` that is not a `Constraint` no longer compiles there.

Two behaviour changes made alongside it, outside the reorganisation:

- **A false reification indicator now propagates.** While a `ReifiedConstraint`'s indicator is false, a `Negatable` body (equality, disequality, offset, comparators, absolute difference) has its negation propagated, where it used to be checked only once every body variable was assigned. The solution set is unchanged, but the search can differ: node counts change, and an instance may now be answered within a time limit it used to exceed.
- **A narrowing that leaves no value is a wipeout.** Five propagators (`DisjunctiveConstraint`'s start windows, and the variable-target `Among`, `Count`, `Max` and `Min`) stored an empty domain when bounds fell between the values of a domain with gaps. That could fail with "empty domain has no minimum" during search; it now reports infeasibility.

## Upgrading from 5.0

Nothing is removed and no signature changes. One behaviour change is visible to code that reads a starred table: `NaryStarredTuplesConstraint.getTuples()` now returns each tuple with only its non-starred cells, a scope variable it leaves out being starred there, where it used to map every scope variable and use `STAR` for the starred ones. `NaryStarredTuplesConstraint.of(tuples)` and `starredTuplesConstraint` still accept `STAR` entries; `of(scope, tuples)` takes the sparse form directly. On a wide table that stars most of each row this is far smaller: one competition instance went from exhausting an 8GB heap to parsing.

## Upgrading from 4.x

Values a solve stores, and values a constraint is judged on, are now a `Valuation`: a variable→value mapping and nothing else. An `Assignment` is a `Valuation` plus the solve's statistics, listener and cancellation, so code passing assignments in still compiles; code that names the type it gets back, or implements a constraint, may not.

- **`Constraint.isSatisfiedBy` takes a `Valuation`.** A custom `Constraint` must override `isSatisfiedBy(Valuation)`. Calling it with an `Assignment` is unchanged.
- **`predicateConstraint` takes a `Predicate<Valuation>`.** A lambda passed inline compiles unchanged; a predicate held in a `Predicate<Assignment>` variable no longer fits.
- **Table tuples are valuations.** `tuplesConstraint` and `conflictTuplesConstraint` accept `Set<? extends Valuation>`, so `Assignment.of(...)` tuples still compile, but `Valuation.of(...)` holds no statistics and halves a large table's memory. `NaryTuplesConstraint.getTuples()` and `NaryConflictTuplesConstraint.getConflicts()` return `Set<Valuation>`.
- **`AssignmentDomain` is a `DiscreteSetDomain<Valuation>`**, for code that reads tree decomposition's clique values.
- **Removed:** `Assignment.ofTrusted` (use `Assignment.builder()`, which no longer copies, or `toBuilder()` to carry an assignment's statistics, listener and cancellation over) and `Assignment.extractPartialAssignment` (use `partialValuation`, which holds the same entries and compares equal).
- **Deprecated:** `TreeSolver`'s four-argument constructor; pass the solve's `Statistics`.

Statistics now count tree-structured search, which they used to miss, and no longer double once per independent component when component solutions merge, so node counts may differ from 4.x.

## Upgrading from 4.2

One source-incompatible change, reachable only by naming the domain type rather than calling its factory, which is why this is a minor release rather than a major one:

- **`IntRangeDomain` is now just the factory.** `IntRangeDomain.of(min, max)` returns a `NumericSetDomain<Integer>` whose values are the range: it iterates as an array, tests membership by its bounds, narrows by slicing without copying, and prints as `[min..max]`. Passing it straight to `createVariable`, or holding it as a `Domain<Integer>`, `NumericDomain<Integer>` or `DiscreteDomain<Integer>`, compiles unchanged. Declaring a variable or field as `IntRangeDomain`, calling `new IntRangeDomain(...)`, or testing `instanceof IntRangeDomain` no longer compiles: use `NumericSetDomain<Integer>` or one of its interfaces. Code compiled against 4.2 must be recompiled, since the factory's return type changed.

One behaviour change worth noting even though it compiles: an XCSP3 `<intension>` over three or more variables that no recognizer matches and that is too large to tabulate now fails parsing with `UnsupportedXcsp3ConstraintException`, naming the constraint and its expression. It used to become a `PredicateConstraint` checked only once every variable was assigned, which prunes nothing, so such an instance parsed but rarely solved. See [ADR-0067](adr/0067-unrecognized-wide-intensions-fail-parsing.md).

## Upgrading from 3.x

Variables are now issued by the problem they belong to, and the deprecated search-space statistic is gone.

- **Create variables through the builder.** `ConstraintSatisfactionProblem.builder().createVariable(name, domain)` issues the variable and registers its domain in one call, from a `Variable.Factory` the builder owns; the built problem keeps that factory, and `toBuilder()` continues its index space. `Variable.Factory` is now a class, and `Variable.Factory.INSTANCE` is removed — code that made variables with `Variable.Factory.INSTANCE.create(name)` should use `createVariable`, or `new Variable.Factory()` where there is no builder to own one. See [ADR-0060](adr/0060-problem-scoped-indexed-variables.md).
- **Variables are equal only to themselves.** A factory rejects a name it has already issued, so two variables of one problem never share a name, and `equals` is identity rather than name. A problem refuses a variable that no factory issued, or whose factory is not on the same lineage as the rest (a leaf factory and its ancestors); a variable from an unrelated factory with the same name is a different variable, not a duplicate.
- **`Statistics.getCurrentSearchSpace()` and `updateCurrentSearchSpace(BigInteger)` are removed**, as announced in 3.1.0. Read `getRootSearchSpace()` for the figure that is stable across runs, or `getRemainingSearchSpace()` for unexplored work. `Xcsp3ProblemRunner` no longer prints a `c search-space-after:` line.

## Upgrading from 3.2

One source-incompatible change, on a path only reachable by constructing a solver internal directly — which is why this is a minor release. Everything reached through `Solver.Factory`, `CSP.Builder` or the constraint factories still compiles unchanged.

- **`TreeDecomposerImpl` takes a `Cancellation` as its second constructor argument.** Clique-domain enumeration is the one long uninterruptible stretch on the satisfaction chain, and it is where `QuadraticAssignment-bur26a` spent 74 seconds before returning nothing. Pass `Cancellation.NEVER` for the old behaviour.

Three behaviour changes that compile silently, each worth checking a caller against:

- **A cancelled or budget-exhausted `getSolution()` now throws where it used to return `Optional.empty()`.** `Optional.empty()` from `getSolution()` means *proven unsatisfiable* and nothing else; a `Cancellation` landing during preprocessing used to be swallowed into an empty result indistinguishable from a refutation, and `Xcsp3ProblemRunner` printed `s UNSATISFIABLE` on the strength of it. `LimitExceededException` and `SolverCancelledException` are unchanged in name and still carry `Statistics`, but now share a new supertype, `InconclusiveSearchException`, alongside the new `RestartsExhaustedException` — catch the supertype if all you need is "it didn't finish". `getSolutions()` is unaffected: it still truncates silently, now in one place rather than several. See [ADR-0043](adr/0043-inconclusive-is-not-unsatisfiable.md).
- **`Statistics#restarts` is no longer always `0` on the optimization chain.** Branch-and-bound still runs no restarts of its own — that is what keeps a drained `getSolutions()` a proof of optimality — but its starting incumbent now comes from the satisfaction chain's restarting search, whose restarts are counted. `nodesExplored` likewise now includes that search's nodes.
- **Tree decomposition's clique size cap drops from 1,000,000 to 10,000 joint values.** A decomposition that was previously attempted on a large clique is now declined, falling through to `CutsetConditioning`/`DomWdegLubySearch`. The cap was never a time bound: 1,000,000 combinations each costing a full consistency pass took 74 seconds on one bundled instance and then found nothing. See [ADR-0042](adr/0042-tree-decomposition-cost-control.md).

## Upgrading from 3.1

Two source-incompatible changes, both on paths only reachable by constructing solver internals or deconstructing a domain record directly — which is why this is a minor release rather than a major one. Everything reached through `Solver.Factory`, `CSP.Builder` or the constraint factories is unaffected.

- **`BranchAndBoundSolver.builder()` takes `selectorFactory` in place of `unassignedVariableSelector`.** The field is now an `AdaptiveVariableSelector.Factory`, matching `DomWdegLubySearch`, because an adaptive selector accumulates per-solve state and so has to be built per solve rather than shared. A ready-made selector becomes `constraints -> selector`; `MinimumRemainingValuesSelector` implements `AdaptiveVariableSelector` so it still fits.
- **`NumericSetDomain` is a three-component record**, `(values, min, max)`, caching its bounds exactly as `IntRangeDomain` does so `getMin`/`getMax` are a field read rather than a scan. The one-argument `NumericSetDomain(Set)` constructor is unchanged and computes the bounds itself; only a record deconstruction pattern or a direct call to the canonical constructor needs updating.

One behaviour change worth noting even though it compiles: the optimization chain's default variable ordering is now dom/wdeg rather than minimum-remaining-values — see **Variable ordering** in the [guide](guide.md#solver-configuration) for how to ask for the old one back.

## Upgrading from 3.0

One rename, and one deprecation; everything else is source- and behaviour-compatible.

- **`DomWdegVariableSelector`'s four search hooks are renamed**, having moved onto the new `AdaptiveVariableSelector` interface (see **Variable ordering** in the [guide](guide.md#solver-configuration)), where they are named for the event rather than for dom/wdeg's response to it: `incrementWeights` → `onConflict`, `recordConflict` → `onValueRejected`, `reseedTieBreak` → `onRestart`, `resetWeights` → `onStagnation`. Signatures are unchanged. Only code that drove a selector directly is affected; callers going through `Solver.Factory` are not.
- **`Statistics.getCurrentSearchSpace()` is deprecated** (removed in 4.0.0) — see **How far did it get?** in the [guide](guide.md#solver-configuration) for the two figures that replace it.

## Upgrading from 2.x

Three changes need attention; everything else is source- and behaviour-compatible.

- **Nogood learning (CDCL) is now off by default.** `SolverConfig.nogoodLearningEnabled` became a tri-state `Boolean` where unset means off — measured as a net cost across the bundled corpus (same 72 instances solved either way, 18 faster without it, none reliably slower). Pass `nogoodLearningEnabled(true)` to keep 2.x behaviour. See [ADR-0030](adr/0030-nogood-learning-is-not-cdcl.md).
- **`SolverConfig.isNogoodLearningEnabled()` is gone.** Lombok generates `getNogoodLearningEnabled()` for the `Boolean`, which reports what was *configured*; call `learningEnabled()` for what the solver will actually *do*.
- **`BinaryComparatorConstraint.of(x, Operator.NEQ, y)` now throws `IllegalArgumentException`.** It previously built a constraint that advertised propagation it never performed — disequality has no bounds narrowing to offer. Use `notEqualsConstraint(x, y)` (`BinaryNotEqualsConstraint`), which propagates properly and is generic over any `T`, not just `Comparable`.

