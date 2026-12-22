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

- A search node hands the fixpoint its parent problem, with MAC's narrowings as updates over it rather than as the
  problem MAC built, which carries no states; so every node starts from the parent's states. Until 2026-12-13 a node
  whose MAC pass narrowed something read every state afresh (`CountConstraint.initialState` was 12% of
  RotatingRostering).
- Another constraint becomes incremental by implementing `IncrementalPropagatable`; nothing else changes.
- `GlobalCardinalityConstraint` and `GlobalCardinalityVariableConstraint` keep their flow network's candidate rows
  and last flow ([ADR-0016](0016-flow-based-gac-for-global-cardinality-constraint.md)).
- `AllDiffConstraint` keeps its variable/value graph and last matching, and `InverseConstraint` keeps the state of
  the `AllDiffConstraint` over its permutation. A changed variable's row is only dropped, and rebuilt when a matching
  needs it, since about half of all calls end at the check that no Hall set can exist. Before, the last matching was
  a hint on the constraint itself. On the 97 instances of the quick and perf tiers and the gap tier's timed ones,
  with rows still rebuilt eagerly, the 81 finished node-identical, 329.7s → 324.1s (Dominoes −24%, Pentominoes −10%),
  and the 16 bound by the limit found the same objectives; Pyramid-07-500 was 37% slower, which dropping rows instead
  removed. `TilingRythmicCanons1-table-21-mini_c25` is 8% slower: about a quarter of its
  constraints' first uses in a run find no state carried, as the search root carries none for a constraint its first
  nodes don't wake, and start from no matching where the hint had one. Reading every such state when a run starts
  didn't recover it.
- `PropagatorStates` drops a propagator's states filed under an older key once a run files any under a newer one, so
  replacing branch-and-bound's objective cut does not accumulate stale states.

## Later: tables

`NaryTuplesConstraint` and `NaryStarredTuplesConstraint` keep the tuples still live (`LiveTuples`) and narrow them by
each changed variable's current supports, as Compact-Table does. That is exact only because a state is never brought up
to date with domains wider than those it describes. Keeping it for every table made `PegSolitaire-english-1-4-0-mini`
(three-variable tables) 7% and `Spot5-mini-0054` (mostly binary) 6% slower: most of a small scope changes between
calls, and the pending lists and states cost more than they saved. `IncrementalPropagatable.keepsState()` lets an
instance decline, tables do below four variables, and a type none of whose instances keep a state gets no key, so it
runs exactly as before. Alternating builds, two runs each: `WarOrPeace-or-09` 4.8s → 3.5s, `CrosswordDesign-04-4-rom`
3.5s → 2.6s, `Spot5-mini-0054` +3%, the rest within 2%; node counts unchanged on 73 of the 74 quick and perf instances
and the other, `DiamondFree-60_mc22`, stops at the time limit.

## Later: integer sums and linears

`SumBoundConstraint` and `LinearBoundConstraint` with an integral bound under `EQ`, `LEQ` or `GEQ` keep each term's
least and greatest contribution, their totals, and an upper bound on the largest span (`LinearBoundState`).
Infeasibility then reads only the totals, and while no span can exceed the slack between the bound and a total, no term
is read at all. Wide sums change few terms between calls: Takuzu 2.4 of 120, BlockModeling 28 of 650, Spot5 17 of 67,
WarOrPeace 7 of 36.

A sum keeps a state only from eight terms (`LinearBoundPropagation.MIN_STATEFUL_TERMS`). Alternating builds over
main, three runs each, identical nodes throughout: `Takuzu-mini-120` 7.09s → 6.44s, `BlockModeling-transatlantic-02`
7.42s → 6.61s, `Spot5-mini-0054` 14.82s → 13.99s, `WarOrPeace-or-09` 3.66s → 3.50s, `DiamondFree-60_mc22` unchanged
and `MagicHexagon-05-0006` 9.64s → 10.00s (+1.6% without one slow run).

The threshold is provisional. Keeping a state for every sum made `DiamondFree-60_mc22`, whose ~490,000 six-term sums
never prune, 11.0s → 21.3s; nothing between seven and 36 terms was measured. Scope size is a proxy: a constraint's
state is copied on its first call at each node, 1.1-3 calls per copy on these instances, so it pays where a scope is
wide and few of its terms change. `MagicHexagon` is the case it misses: its sums of about eight terms run the
subset-sum coverage pass, which reads every term anyway, on 95% of their calls. A gate on whether coverage can run would
have to come from the domains, and its domains (`6..66`, unit coefficients) only open the gaps coverage needs during
search, so the root domains would not tell. Placing the threshold properly would need call-weighted scope sizes and
calls per node across the corpora, and a sweep of it on instances whose time is in sums of 8-35 terms.
