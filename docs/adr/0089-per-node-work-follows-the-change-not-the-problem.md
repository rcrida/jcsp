# 0089. Per-node work follows the change, not the problem

**Status**: Accepted

## Context

Several things ran at every search node in time proportional to the whole problem, however little
the node had changed. On Takuzu-mini-120 (14,400 variables, 113,624 nodes) they dominated the run:

| Per-node cost | Share of the 6.5.0 run |
|---|---|
| `DomWdegVariableSelector` storing about 8,000 tied variables into a list | about 21% |
| its `sync` walking the whole assignment | about 18% |
| `ForcedAssignment.extend` type-checking every domain for a new singleton | about 15% |
| `NogoodFixpointConsistency` copying the problem and diffing every domain | about 9% |

Once the first three were fixed, the selector's ranking scan, which visited every variable,
assigned or not, became 63% of the run.

## Decision

A search node does work in proportion to what it changed:

- **Forced values come from the changed domains.** A node's domain map shares its parent's array of
  variables (`DomainMap`), and the parent's forced-value step already assigned every singleton the
  parent had. So the only domains that can hold a new singleton are those that are not the parent's
  very objects, found by comparing the two arrays by reference
  (`ConstraintSatisfactionProblem.forEachDomainChangedFrom`).
  - **Invariant:** the parent passed to `ForcedAssignment.extend` must be the problem the parent's
    own extension ran on. In branch-and-bound that is the node's problem *before* the objective cut
    and reduced-cost filtering, since filtering can create singletons the extension never saw.
  - The four-argument `extend` asserts that it finds what a full scan would.
- **The selector is told the change.** `AdaptiveVariableSelector` gains
  `select(csp, assignment, parent, assignedSinceParent)`, whose default ignores the hint.
  - `DomWdegVariableSelector` keeps a trail of the assignments along the search path. It pops back
    to the parent and marks only the change.
  - When the parent is not on its trail, it walks the whole assignment as before: at a restart, after
    a node that branched on an LP hint without asking it, or for any caller that uses the
    two-argument `select`.
  - `advance` asserts that the assignment is exactly the parent plus the change.
- **Ranking visits unassigned variables only.** A bitset by variable index marks the unassigned
  indexed variables. Merged by index with the problem's constraint-free variables, it reaches the
  tie-break in the same order the old scan of every variable did.
- **The nogood pass narrows in place**, as `FixpointConsistency` does, instead of using the
  default copy-and-diff.

All four searches pass the parent: `DomWdegLubySearch`'s restarts and `getSolutions`,
`BranchAndBoundSolver`, and large neighbourhood search's `ReplayDecisions` and `NeighbourhoodRoot`.

None of this changes the search. Node counts are identical on the 83 benchmark instances 6.5.0
finishes and on the tree corpus. Throwaway builds compared the trail's state with a full walk at
every node: 181,871 nodes on three satisfaction instances, and 607,729 on three optimisation
instances and one satisfaction instance.

## Rejected alternatives

- **Threading a changed-variable set out of `Inference`.** It would give extension and selection
  the change directly, but it alters `Inference`, `ConsistencyResult` and every implementation, for
  something the reference comparison of two domain arrays already gives cheaply.
- **A lineage link on `Assignment`, diffing against the assignment last synced.** Extending by the
  forced values builds a fresh flat assignment, so the link would usually be broken exactly where it
  is needed.
- **Skipping assigned variables by slot.** The selector numbers its slots in constraint order, so
  iterating them would reorder ties and change the search. The bitset is by variable index for that
  reason.

## Measurements

Interleaved, medians of 3, seed 20260830, each change against the one before it:

| Change | Takuzu-mini-120 | Fischer-05-06-fair |
|---|---|---|
| Ties as int slots | 16.4s → 15.6s | unchanged |
| Nogood pass in place | 15.7s → 14.2s | unchanged |
| Forced values from the changed domains | 14.2s → 11.4s | 33.0s → 30.5s |
| Selector trail and unassigned bitset | 11.9s → 7.2s | 30.4s → 27.1s |

Across the 83 finished benchmark instances the total went from 371.9s to 332.6s. AztecDiamond-150
went from about 8.7s to 4.1s.

Passing the parent in branch-and-bound, `getSolutions` and large neighbourhood search as well took
Spot5-mini-0054 from 16.8s to 16.1s. DiamondFree-60, AircraftLanding-airland01 and
RotatingRostering-044 were within noise, the last because most of its time is not in these costs
and AircraftLanding's because most of its nodes take the LP's hint.

## Consequences

- A new caller of the four-argument `extend` or `select` must pass the real parent and the exact
  change. The assertions catch a mismatch under the tests, not in production, where it would
  silently skew node counts.
- A node that does not ask the selector, such as one that takes the LP's branching hint, costs its
  children a full walk. That is correct but slower.
