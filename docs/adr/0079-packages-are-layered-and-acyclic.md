# 0079. Packages are layered and acyclic

**Status**: Accepted

## Context

Measured with ArchUnit over the compiled classes (not imports, which overcount: many exist only for
Javadoc links), the 5.1 top-level packages formed 27 dependency cycles. The knots:

- `Assignment`, in `assignments`, carried the solve's `Cancellation` (in `solver`), `SolverListener`
  (in `solver.listener`) and `Statistics`, and checked consistency against a whole
  `ConstraintSatisfactionProblem`, while nearly every package above used it. ADR-0010 accepted the
  `assignments -> solver.listener` edge as the cheapest way to thread the listener.
- Constraints implemented `consistency.Propagatable` and `BinaryConstraint` took a
  `consistency.arc.Arc`, while `consistency`'s propagators are written against constraint types.
- `AssignmentDomain`, in `domains`, enumerated cliques against the whole problem under a
  `Cancellation`, for tree decomposition only.
- `consistency` took `solver.Cancellation` and `Assignment`.

`solver` itself held 40 classes, with the local-search, optimization, propagation and dom/wdeg
families side by side.

## Decision

Packages are layered, each depending only on those below and none in a cycle:
`variables`; `assignments` (values only) and `control` (`Cancellation`, `SolverLimits`,
`Statistics`); `domains`; `constraints`; the root package; `consistency`; `search`
(`Assignment`, `NogoodStore`, `search.listener`); `solver`; `parser`. `ArchitectureTest` enforces
the layering, cycle freedom between top-level packages and between `solver`'s subpackages, and
that ojAlgo stays in `solver.optimization.lp`.

What moved, and why where:

- **`control` is new and sits low**, because `consistency`'s propagators check `Cancellation` and
  none of the three types depends on anything in jcsp.
- **`search` is new and sits above `consistency`**, because the listeners `Assignment` carries take
  consistency types (`PropagationListener` receives a `ConstraintConsistency`). `assignments` keeps
  `Valuation`, the value-only mapping constraints and tables need.
- **`Inference` moved to `solver`**: its main implementation hands the assignment's listener,
  statistics and cancellation to the fixpoint, so it needs search state, and only solvers call it.
  `MAC` only reads values, so it stays in `consistency.arc` taking a `Valuation` and no longer
  implements `Inference`.
- **The propagation contract moved down**: `Propagatable` and `PropagationResult` into
  `constraints`, which implements them; `Arc` into `constraints.binary`, as `BinaryConstraint` is
  oriented by it and the root package's constraint graph is keyed by it; `DomainOverlay`, a view
  over a domain map, into `domains`.
- **`AssignmentDomain` moved to `solver.tree.decomposition`**, its only user.
- **`solver` gained `local`, `optimization` (over `lp` and `neighbourhood`), `propagation`, and
  `backtrackingsearch` absorbed `DomWdegLubySearch` and its restart settings.** The top-level
  package keeps the API and `Solver.Factory`.

This revises ADR-0010's package placement for the listeners and removes the edge it accepted; its
decision to push progress through listeners stands.

## Rejected alternatives

**`Inference` taking a `Valuation` and staying in `consistency`.** Planned, then found unsound
before any change: `Solver.Factory`'s propagation inference reads the listener, statistics and
cancellation from the assignment it is given.

**Keeping `solver`'s top level cycle-free too, by moving `Solver.Factory` out of `Solver`.**
`Solver.Factory.INSTANCE` is the library's entry point, and the factory has to construct every
solver, so the top level is exempt as the composition root instead.

**Freezing the violations and leaving the code where it was.** That stops the graph getting worse
but keeps 27 cycles in the way of reading or splitting any package.

## Consequences

- 6.0.0 is source-incompatible: callers update imports ([docs/upgrading.md](../upgrading.md) has the table). Behaviour is
  unchanged.
- A dependency pointing up, or a new cycle, now fails the build; a type's package says how low in
  the stack it can be used.
- Helpers shared across what used to be one package became public: `Valuations`, `SearchProgress`,
  `LazyList`, `FixpointPropagation.notifyIfDomainSumReduced`, `SolverDecorator.forcedSolution`,
  `PropagationFixpointSolver.findWidestBounded`.
- Imports kept only for Javadoc links may still point upward; ArchUnit does not see them.
