# 0084. Propagation progress reports only what changed

**Status**: Accepted

## Context

[ADR-0010](0010-push-listener-for-solve-progress.md) gave `PropagationListener.onPropagatorProgress` the whole domain
map before and after each propagator, plus their domain sums, on the grounds that the maps were immutable and free
to hand out. They were free while the fixpoint built a problem per propagator. Since the fixpoint narrows in place
over one update map ([ADR-0031](0031-domain-overlays-instead-of-whole-map-copies.md)), no "before" map exists between
two propagators, so `FixpointPropagation` kept a second loop, taken whenever debug logging was on or the listener was
anything but `SolverListener.NONE`, that built a problem per propagator, diffed every domain and summed them twice.

`SolverListener` gathers several listener interfaces, so a listener wanting only `onIncumbentImproved` took that loop
too. On `PSP1-302_c23` a listener overriding only `onSolutionFound` and `onIncumbentImproved` found no solution in
60s, against 23.8s for its first without one.

## Decision

`onPropagatorProgress(propagator, narrowed)` carries only the variables that run of the propagator narrowed, each
with its new domain. The in-place loop already knows exactly that: each `ConstraintConsistency.narrow` returns the
variables it changed, and their domains are in the update map. Building the event costs what the narrowing did, so
there is one fixpoint loop, and an observed fixpoint differs from an unobserved one only by the events.

`FixpointPropagation.notifyProgress` builds the event for the fixpoint and for local search's preprocessing, which
still diffs its passes' before and after problems. `applyFixpointWithReason`, which builds a problem per propagator
anyway, now wakes the worklist only when some domain changed, as the in-place loop does, rather than whenever a
propagator returned a different problem object.

## Alternatives

- **Opt in.** A separate `SolverConfig` field for propagation listeners, or a flag on `SolverListener`. Either keeps
  the second loop and its cost for whoever wants the event, and a flag a listener forgets silently disables it.
- **Remove the event.** Nothing in the library listens to it. Its one use, the hint example in
  `Prob057KillerSudokuTest` (the first deduction propagation makes), needs only the changed variables and their new
  domains.

## Measurements

- `noop-narrow` probe: across the 111 instances of `competition/` and `series/`, 10s each, no `Propagatable.propagate`
  reported a domain equal to the one it replaced, so the changed sets the event is built from are exact.
- `PSP1-302_c23`, 60s, the same listener as above: first solution (73,382) at 23.5s, against none in 60s before.
- The 37 bundled optimization instances proved within 60s, seed 20260830, no listener: the same nodes, backtracks and
  restarts on every one.

## Consequences

- A listener's cost no longer depends on which of its methods it overrides.
- The event has no "before" domains. A listener wanting them must remember the last domain it saw per variable.
- A `narrow` or `propagate` that reports a variable it did not change now puts it in the event. The worklist was
  already indifferent to that; a listener is not.
