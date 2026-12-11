# 0087. Reduced-cost filtering with a self-certified dual bound

**Status**: Accepted

## Context

`BranchAndBoundSolver` solves an LP relaxation at a node when its objective is a `LinearObjective`
([ADR-0009](0009-joint-continuous-discrete-optimization.md), gated by
[ADR-0046](0046-adaptive-lp-gate-keyed-on-cut-rate.md)). It used the solve twice:
as a bound, pruning the node when it reached the incumbent, and as a most-fractional branching hint.
A solve that did not prune contributed nothing else, although the LP had also priced every column.
On LinearArrangement-MinLA06 and GeneralizedMKP the LP is 86–89% of the solve time, so a solve that
does not prune is expensive and wasted.

Reduced-cost filtering (Focacci, Lodi and Milano, CP 1999; the CP form of MIP reduced-cost fixing)
uses those prices. With multipliers `y` on the rows, each column's reduced cost `d = c − Aᵀy` says
how much the bound rises per unit the column moves off its cheaper bound. A value that would lift the
bound past the most an improvement on the incumbent can cost is not in any improving solution, so it
can leave its domain.

## Decision

- **The bound is recomputed, never taken from ojAlgo.** `LpModelBuilder.solve` snapshots the model's
  columns and rows before `minimise()`, because ojAlgo's presolve rewrites bounds and rows in place.
  The resulting `DualCertificate` clamps each reported multiplier to the sign its row side allows:
  `≥ 0` on a lower side, `≤ 0` on an upper side, free on an equality. A row ojAlgo gives no multiplier
  for counts as unpriced. From these it computes `L = constant + Σ y·rhs + Σ min(d·l, d·u)`. By weak
  duality this is a lower bound for *any* sign-correct `y`, so a wrong or stale multiplier can only
  weaken it.
- **`searchCut` narrows the domains after a solve that did not prune.** Value `v` of column `j` is
  bounded below by `L − least_j + d_j·v`. Each discrete numeric domain is cut down by `withBounds` to
  the values whose bound may be at most the improvement limit. The limit is `incumbent − 1` when an
  objective cut applies, since a cut exists only for an all-integer objective
  ([ADR-0050](0050-the-objective-cut-is-an-ordinary-constraint.md)), and `incumbent` otherwise. A
  relative margin keeps any value that rounding could not rule out. The narrowed variables join the
  children's `alsoChanged` ([ADR-0047](0047-declare-caller-narrowed-domains-to-the-inference.md)).
  Continuous domains are left alone.
- **No domain is ever emptied.** The objective cut is itself an LP row, so an LP that is feasible and
  does not prune is already within the improvement limit, and so is `L ≤` LP. There is no
  empty-domain prune: one was written, and coverage found it unreachable.

## Rejected alternatives

- **Use ojAlgo's duals or reduced gradient directly.** On an unpropagated domain, ojAlgo 57.3.1's
  presolve tightens a column bound from a row itself and then reports that row's multiplier for the
  presolved problem: 2 instead of 3 for `min 2x + 3y, x + y ≥ 4, x ≤ 1`. That gives a bound of 8
  against a true 11. With `ExpressionsBasedModel.clearPresolvers()` the dual is correct, but that
  setting is static and global. With the recomputed bound such a multiplier only weakens the
  certificate. On the benchmark instances, whose domains reach the LP already propagated, the
  certificate never fell below the LP bound: 0 of about 110,000 solves.
- **Count an LP prune as a restart failure** (see Consequences). Measured on Break, Drinking and both
  CoinsGrids over three seeds, it made Break slower with filtering on or off (14 restarts against 7
  or 10) and was mixed elsewhere.
- **Propagate the narrowed domains once at the node, before branching,** so that a refutation lands
  there and is not counted. On Break it propagated 373 times and pruned once, for 26,352 nodes
  against 26,354. A child fails only through its own branching value combined with the fixed
  variables. The LP's bound sees that in advance, but bounds propagation cannot.

## Measurements

37 optimisation instances from `benchmark/`, seeds 1–3, 60s, 6.4.0 against this change, the two
builds alternating run by run:

| | 6.4.0 | Filtering |
|---|---|---|
| Optimality proofs | 74 | 74 |
| Time on the 74 proved by both | 373.3s | 332.8s (−10.8%) |

All proven optima are equal, and no answer changes. Per instance, over seeds 1/2/3:

- Drinking: 4.3/2.0/2.6s → 1.6/1.3/1.1s, half the nodes.
- CoinsGrid-16-08: 4.8/10.5/8.9s → 3.7/3.0/3.7s.
- CoinsGrid-12-06: 2.3/2.6/2.1s → 1.9/2.0/1.2s.
- Best objective at the limit:
  - LinearArrangement-MinLA06 (minimise): 2648/2271/2380 → 2050/2055/2259.
  - GeneralizedMKP (maximise): better on two seeds of three, mean +2.5%.
- Break-04-04: 1.2/1.2/1.5s → 1.8/1.8/2.3s (see Consequences).
- 17 instances give identical results on every seed. The certificate narrows nothing there, and the
  cost of computing it does not show.

## Consequences

- **A restart budget sees refutations that were invisible to it.** Fail-driven restarts
  ([ADR-0051](0051-fail-driven-restarts-for-branch-and-bound.md)) count propagation failures, but not
  LP prunes. Filtering fixes variables that the child's LP would otherwise have pruned on, so that
  child now fails in propagation and the failure counts.
  - With LP prunes counted too, Break explores the same search with or without filtering (33,467
    against 33,619 nodes).
  - Without them, Break's optimality proof no longer fits the first run's 50-failure cutoff. Four
    runs are abandoned, for about 8,400 extra nodes on every seed.
  - This is accepted: elsewhere the gain is larger.
- A cheaper schedule of LP solves ([ADR-0046](0046-adaptive-lp-gate-keyed-on-cut-rate.md)'s
  gate) is worth trying again now that each solve narrows domains as well as bounding the node.
- `LpBound` carries a certificate. One built by its two-argument constructor certifies nothing
  (`DualCertificate.NONE`).
