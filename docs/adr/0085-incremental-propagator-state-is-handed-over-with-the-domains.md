# 0085. Incremental propagator state is handed over with the domains

**Status**: Accepted

## Context

`Propagatable.propagate(domains)` is stateless: every call derives what it needs from the domains it is handed. For
a count constraint that is two numbers, how many counted variables are fixed to the value and how many could still
take it, and deriving them reads the whole scope. On `ItemsetMining-k1-anneal_c22` that was 53% of the solve: about
1.6 million calls over scopes averaging 225 variables, of which about 3 had changed since the same constraint's
previous call.

A propagator that keeps state between calls needs that state to describe the domains it is called on, across
narrowing, backtracking and problems solved concurrently, which is why trail-style mutable state was rejected for
tables (`NaryTuplesConstraint`'s Javadoc on STR2).

## Decision

State lives beside the domains it describes. `IncrementalPropagatable<S extends PropagatorState>` is an opt-in
`Propagatable` with `initialState`, `update(state, variable, domains)` and `propagateFrom(domains, state)`;
`propagate` stays complete and every caller other than the fixpoint below uses it.

- `FixpointConsistency.narrow` keeps one state per constraint position in the `PropagatorStates` of the run's
  `DomainOverlay`, filed under a typed `PropagatorStates.Key` that its filter cache makes per constraint list and
  graph (`PropagatorStates.Owner`, from the graph's auxiliary cache).
- A constraint's first call in a run copies the state the problem's domains carry, or reads one from the view if they
  carry none, then updates it with each of its variables that the caller's `changedSinceLastRun` names or this run
  has narrowed since its last call. A run without `changedSinceLastRun` reads every state afresh.
- When `FixpointPropagation` or `FixpointConsistency.apply` builds its result, `DomainMap.withAll` hands the run's
  states over onto the parent's: each constraint the run touched gets the run's state and every other keeps the
  parent's, which still holds because a run brings up to date every constraint any of whose variables it narrowed.
  A handed-over state is never changed again, so siblings after a backtrack start from the same parent states.
- Every other way of deriving domains (`withDomain`, `withDomains(Map)`, building a map afresh) carries no states.

`CountConstraint` and `CountVariableConstraint` are the first implementers, over a shared `ValueCount` that keeps each
counted variable's class.

## Alternatives

- **Domain-map lineage.** Each derived `DomainMap` would remember its parent weakly and the indices it replaced, and
  the state would be cached per constraint in the graph's auxiliary cache with the map it describes, so a later call
  could diff its map against that one. Measured on `ItemsetMining`, the stored map was the current one or one step
  back in 81% of calls and could not be reached in 11%; each miss is a full recount, and walking parents costs on
  every call. Handing the states over with the domains is exact by construction and needs no parent links.
- **State on the constraint.** Constraints are shared by every problem derived from a graph, including ones solved
  concurrently, and would need undo on backtracking.
- **An untyped carrier.** The carrier has to live in `domains`, below `constraints`, so a first draft held `Object`
  keys and states. `PropagatorState`, `Key<S>` and `Owner` type it without crossing the layering.

## Measurements

`ItemsetMining-k1-anneal_c22`, seed 1, alternating builds: 19.1s → 8.7s, 66,291 nodes on both.

Quick and perf tiers, 74 instances under `-XX:hashCode=2`: the same answer, nodes and backtracks on 72; the other two,
`SolitaireBattleship-15-15-7-3_c22` and `DiamondFree-60_mc22`, stop at the 60s limit, where counts vary between runs.

## Consequences

- A search node whose MAC pass narrows something hands the fixpoint a problem built by MAC, which carries no states,
  so its count constraints read their scope afresh. The node after one where MAC revised nothing starts from the
  parent's states.
- Another constraint becomes incremental by implementing `IncrementalPropagatable`; nothing else changes.
- `PropagatorStates` drops a propagator's states filed under an older key once a run files any under a newer one, so
  replacing branch-and-bound's objective cut does not accumulate stale states.
