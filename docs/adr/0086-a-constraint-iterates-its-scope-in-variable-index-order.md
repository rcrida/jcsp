# 0086. A constraint iterates its scope in variable-index order

**Status**: Accepted

## Context

Propagation and search depend on iteration order even where results do not. A propagation
fixpoint ends at the same domains whatever order a constraint walks its scope in, but the path
there differs: which narrowed variable is reported first, so which propagator wakes next, which
constraint meets a wipeout, and so which constraint dom/wdeg weights. One different blame and two
runs explore different trees.

Two sources made that order vary with nothing in the code changing:

- **The JDK's per-launch salt.** `Set.of`, `Map.of`, `Set.copyOf`, `Map.copyOf` and
  `Collectors.toUnmodifiable*` iterate in an order salted from `System.nanoTime()` once per JVM
  launch, with no flag to pin it. Scopes, coefficient maps and variable-target operands were all
  `copyOf`'d; `BinaryConstraint.getVariables()` returned `Set.of(left, right)`; `BooleanDomain` held
  `Set.of(true, false)`, so which boolean value was tried first varied too. ADR-0015 found one of
  these (the arc index) and fixed it locally.
- **Identity hashes.** A `HashSet` of constraints orders by their hash codes, and a constraint's
  Lombok hash includes its enum fields' identity hashes (`Operator`, for one). Those are stable for
  one build and shift when almost anything changes, so node counts moved between builds that should
  not have differed.

A `HashSet` or `HashMap` keyed by `Variable` is deterministic: `Variable.Impl#hashCode` is derived
from the variable's index.

Measured on `main` (59c9785c), one instance folder at seed 2, one JVM launch per run, nothing
changed between runs: Hamming-30-15-07-12 took 83,967 or 52,106 nodes, Slant-03 617,040 or 73,485.
A single run could not tell a code change from the launch.

## Decision

**An n-ary constraint iterates its scope in ascending `Variable#getIndex()` order**, whatever order
its caller's collection has. `NaryConstraint`'s constructor sorts the scope, so every path that
builds a constraint, factory or builder, gets the same order. A constraint whose meaning depends on
position (lex, circuit, element, regular, the scheduling constraints) keeps that position in its own
`List` fields, which are not reordered; its scope is a set like any other. The few constraints that
index arrays by scope position (all-different, at-most-one, tables, conflict tables, parity systems)
derive those positions from the scope itself.

- **Fields iterated alongside the scope follow it**: linear and Boolean-linear coefficients,
  value-conjunction and value-disjunction literals, nogoods' forbidden values and the operands of
  the variable-target constraints (`summedVariables`, `countedVariables`, …) are stored in index order
  by their builder setters (`Scope.byIndex`).
- **A binary constraint's scope is left then right** (`Scope.of`), since the two sides differ in
  meaning.
- **Hash collections of constraints become insertion-ordered**: the problem's per-variable
  constraint index, its connected components, binary decompositions, `ConstraintGraph`'s binary
  constraint set, tree decomposition's clique values, `AndConstraint`'s conjuncts.
- **`BooleanDomain` iterates `false` then `true`**, ascending as numeric domains do.

Scopes are still taken as `Set` and coefficient maps as `Map`. `Constraint.getVariables()` still
returns a `Set`, documented as fixed-order; `NaryConstraint`, `BinaryConstraint` and
`UnaryConstraint` narrow it to a `SequencedSet`, so the type states the order wherever a caller
holds one of them, while code compiled against the interface keeps its signature. Narrowing the
interface itself would also say so through `Constraint`, at the price of a binary-incompatible
release and of every direct implementor's `getVariables()`.

Measured on the same six instances: five launches gave identical node counts on every instance
(Hamming-30 83,967, Slant-03 617,040 each time), and so did launches with every identity hash
made equal (`-XX:hashCode=2`), so nothing on those search paths reads identity-hash order either.
Over the benchmark corpus (97 instances, 60s each) at seeds 1, 2 and 3, measured on a build that
sorted the same scopes in the factory methods instead of the constructor, against `main`: the same
answer on every instance, the same solved counts (92, 91, 91) and proven optima (24, 25, 24), and
total solve time within 0.3% on each seed. Node counts change on about a quarter of the instances,
in both directions.

## Rejected alternatives

- **Order as part of the type** (`SequencedCollection`/`SequencedMap` parameters,
  `getVariables()` returning a `SequencedSet`, caller's order kept). Built and measured: as
  reproducible as this decision, and no better. A caller-chosen order cannot strengthen
  propagation, only change its path, and no caller can predict which path is quicker; index order
  is also usually the order a model was written in, since variables are numbered as they are
  created. Over the benchmark corpus the two orders explored identical trees on 82 and 81 of 97
  instances at seeds 1 and 2, with the same answers and total solve times within 0.3%. It would
  have broken every caller's `Set.of`/`Map.of`.
- **An ArchUnit ban on the salted factories.** Catches the factories but not a `HashSet` of
  constraints, and a caller's own `Set.of` passes through it.
- **Pinning the salt.** `ImmutableCollections.SALT32L` is a `static final` drawn before `main`
  runs; changing it afterwards would break the probing of every immutable collection already built.

## Consequences

- Every instance's default search order changes once, to the path index order selects. Solved
  counts and times are compared across seeds, not per instance.
- A caller's scope order is ignored for n-ary constraints. Order that carries meaning goes in a
  constraint's `List` fields.
- Order the sort cannot reach is kept as given: `AndConstraint`'s conjuncts (constraints have no
  index), global-cardinality targets (keyed by value) and `LinearObjective`'s coefficients. A
  salted `Set.of` or `Map.of` passed there stays salted; the parser builds them from lists.
- Two sources of run-to-run variation remain: `IndependentSubproblemSolver` solves components
  concurrently and they draw restart seeds from one shared driver in thread order; and a run that
  ends on the time limit measures how far the clock let it get.
