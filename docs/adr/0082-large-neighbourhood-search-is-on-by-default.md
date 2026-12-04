# 0082. Large neighbourhood search is on by default

**Status**: Accepted

## Context

[ADR-0065](0065-large-neighbourhood-search-is-an-opt-in-wrapper-around-branch-and-bound.md) added large
neighbourhood search as `SolverConfig.largeNeighbourhoodSearch`, off by default, because it spends part of the
budget away from the complete search. Its own sweep found the same proofs and +2.8% total time, but one seed and
the competition corpus only.

A wider A/B, 48 optimization instances from `competition/`, `series/` and `benchmark/` at 60s on three seeds, showed
proofs of moderate length slowing by far more than the nodes LNS took from them: `GraphColoring-games120` gave
5% more nodes and 61% more time. A profile placed 16% of the solve's samples in `ReplayDecisions.decisionsOf`,
which every neighbourhood run called to recover the incumbent's decisions by replaying it from the root, one full
propagation per decision. The neighbourhood searches themselves took under 1%. The replay depends only on the
problem and the incumbent, so every run from the same incumbent repeated it.

## Decision

`NeighbourhoodSearchSolver` replays an incumbent once and reuses its decisions for every run from it. Each run is
still charged two nodes per decision, so the schedule is the one ADR-0065 tuned.

With that, `SolverConfig.largeNeighbourhoodSearch` defaults to `LargeNeighbourhoodSearch.DEFAULT`.
`LargeNeighbourhoodSearch.OFF` gives the complete search alone. `Xcsp3ProblemRunner` and
`Xcsp3CompetitionRunner` follow the library's default and take `lns` or `nolns` to force it.

## Measurements

The same 48 instances, 60s, seeds 20260830, 1 and 2, after the replay fix:

| | default (LNS off) | LNS |
|---|---|---|
| optima proved, each seed | 37 | 37 |
| total solve time, three seeds | 2174.6s | 2214.3s (+1.8%) |

Two default sweeps on different seeds differ by about 1% in total time.

Objectives of instances that time out without a proof, LNS better on:

| Instance | Seeds | Gain |
|---|---|---|
| `QuadraticAssignment-bur26a` | 3 of 3 | 3–8% |
| `Vrp-A-n32-k5` | 2 of 3 | 23–28% (equal on the third) |
| `Taillard-js-015-15-0` | 1 of 3 | 3.5% |
| `TravellingSalesman-20-30-00` | 1 of 3 | 122 → 104, the known optimum |

One loss: `TestScheduling-t050m20r05-1`, 7533 → 8547 on one seed. That instance finishes without a solution on
another seed with LNS off.

The time it costs falls on proofs that run past the 50,000-node grace period, seconds per seed:

| Instance | LNS off | LNS |
|---|---|---|
| `GraphColoring-3-fullins-4` | 23.6 / 24.1 / 17.3 | 21.9 / 27.9 / 28.3 |
| `GraphColoring-games120` | 10.6 / 10.4 / 12.2 | 15.1 / 10.6 / 16.2 |
| `GolombRuler-09-a4` | 24.6 / 29.7 / 18.8 | 26.8 / 31.2 / 20.8 |

The replay fix alone, LNS on before and after, seed 20260830: 766.8s → 728.0s total, the same results. Medians of
three runs: games120 17.4s → 12.7s, fullins-4 41.2s → 31.8s, Golomb-09-a4 28.3s → 26.1s.

## Consequences

- A caller who sets nothing gets better objectives on large instances that end without a proof, and pays a few
  seconds on some proofs. A caller who wants the complete search alone sets `LargeNeighbourhoodSearch.OFF`.
- Search order on optimization problems changes, so node counts and solve times of existing optimization
  workloads change; solutions found and optima proved do not become wrong, since a drained stream is still decided
  by the unrestricted runs.
- `benchmark/heldout/` has one optimization instance, so this was measured on instances that also informed
  ADR-0065's tuning. More held-out optimization instances would make the next change to the schedule a stronger
  test.
- If the cost to moderate proofs matters, the grace period is the knob: a longer one protects them and delays the
  improvements on large instances.
