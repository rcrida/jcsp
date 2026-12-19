# 0094. Credit both the decision and the constraint that failed

**Status**: Accepted

## Context

dom/wdeg raised, on each failure, every active constraint on the decision variable. This rule,
`ConflictCredit.DECISION`, beat crediting the constraint that failed when
[ADR-0078](0078-credit-the-constraint-that-failed.md) measured it. Those measurements were taken
while the parser posted every 0-based element constraint on a shifted copy of its index variable.
Once [ADR-0093](0093-indices-count-from-zero.md) posted them on the instance's own variables,
`TSPTW-n020w080-1` lost its proof under `DECISION`.

Inference now reports a failure's culprit: the constraint whose propagation or arc revision emptied
a domain, with the domains it ran on. Credit rules are interchangeable `ConflictCredit`s, which
made it cheap to measure four of them and a mixture:

- `DECISION`: the old rule.
- `CULPRIT`: the failing constraint, as dom/wdeg was defined and as Choco does.
- `DECISION_AND_CULPRIT`: both.
- `CA_CD`: dom/wdeg^ca.cd (Wattez, Lecoutre, Paparrizou & Tabary, ICTAI 2019), which spreads the
  failing constraint's credit over its unassigned variables by domain size.

## Decision

`ConflictCredit.DEFAULT` is `DECISION_AND_CULPRIT`. `DECISION` keeps the decision variable's own
weighted degree rising on every failure, which is what made it strong. Adding the culprit puts
weight where the failure happened even when the decision variable doesn't reach it, as with
`TSPTW`'s element constraints.

## Measurements

`Xcsp3CompetitionRunner`, whole benchmark (97 instances), 60s, seeds 1-3, three arms run side by
side. There were three sweeps; `DECISION` and `DECISION_AND_CULPRIT` ran in all of them, and their
totals matched from sweep to sweep within a few seconds. Each cell gives seeds 1 / 2 / 3:

| Rule | Answered | Optima proved | Total time (s) |
|---|---|---|---|
| `DECISION` | 91 / 92 / 93 | 24 / 24 / 24 | 1278 / 1272 / 1230 |
| `DECISION_AND_CULPRIT` | 91 / 92 / 94 | 24 / 25 / 25 | 1342 / 1288 / 1110 |
| `CULPRIT` | 87 / 88 / 90 | 25 / 25 / 25 | 1543 / 1431 / 1330 |
| `CA_CD` | 89 / 89 / 89 | 25 / 25 / 24 | 1399 / 1450 / 1462 |
| UCB1 bandit over `DECISION`, `DECISION_AND_CULPRIT`, `CA_CD` | 94 / 91 / 90 | 25 / 25 / 24 | 1147 / 1246 / 1280 |

`TSPTW-n020w080-1` was proved on these seeds:

| Rule | Seeds proved | Time |
|---|---|---|
| `DECISION` | none | — |
| `DECISION_AND_CULPRIT` | 2 and 3 | 35s, 34s |
| `CULPRIT` | all three | 21s, 20s, 41s |
| `CA_CD` | 1 and 2 | 24s, 22s |
| bandit | 1 and 2 | 39s, 21s |

Compared with `DECISION`, `DECISION_AND_CULPRIT`:

- answers `PegSolitaireTable-english-1-4-0-mini` on all three seeds rather than two;
- answers `TilingRythmicCanons1-table-24-mini` on two seeds rather than three;
- finishes the instances both answer about 4% faster (geometric mean).

Only `RotatingRostering-044-2-3` reported a mismatch, under every rule: `SolutionChecker` reads an
n-ary `ne` as all-different.

## Rejected alternatives

- **`CULPRIT`.** It proves `TSPTW` on every seed, but it loses `Rostering-25-22-25` and
  `Pb-fpga40-38` on every seed, and several others on some. Those are the losses ADR-0078 traced to
  weight piling onto one constraint family.
- **`CA_CD`.** It is fastest on several instances: `BlockedQueens` falls from 22.7s to 1.4s and
  `SolitaireBattleship` from 12.8s to 1.2s. But it keeps `CULPRIT`'s two losses on every seed and
  loses others on some. It remains available as `ConflictCredit.CA_CD`.
- **A restart-level bandit.** A prototype kept one `CutsetFirstSelector` per rule, credited every
  failure into all of them, and chose each branch-and-bound run's selector by UCB1. The reward was
  the log of the fraction of the tree the run refuted, after Wattez et al. (ECAI 2020), whose exact
  formula was not consulted. The bandit had too few runs to learn from: `TSPTW`'s 30 runs split
  10 / 9 / 11, close to round-robin. It answers `NonTransitiveDice-15-15-4` on every seed, and no
  single rule does, but it loses `RamseyPartition` and `TestScheduling` on two seeds each. Overall it
  is level with `DECISION` and varies more from seed to seed. It was not merged.
- **Running the rules in parallel.** The best result any of the rules got on each instance and seed
  bounds what a parallel portfolio could reach without sharing what each rule learns.
  `DECISION` + `CA_CD` + `DECISION_AND_CULPRIT` gives 280 answers and 75 optima, against 277 and 74
  for `DECISION_AND_CULPRIT` alone, for three times the CPU. Sharing incumbents between the threads
  is the gain a portfolio would be built for, and jcsp is single-threaded by default.
- **`DECISION_AND_CULPRIT` with `CA_CD` added, not measured.** ca.cd's increments sum to less than
  one per failure, so they would only break near-ties under the whole-unit rules unless scaled, and
  a scale factor would be tuned to this benchmark.

## Consequences

Search order changes and solutions don't. `ConflictCredit.DECISION` restores 7.0.0's ordering.

`TSPTW-n020w080-1` proves again on two seeds of three, more slowly than 7.x proved it on the shifted
copies (16-22s). The gap between `DECISION_AND_CULPRIT` and `DECISION` is one answer and two optima
in 291 runs. On this benchmark it decides nothing beyond `DECISION_AND_CULPRIT` never coming out
worse in total. A rule proposed later should be measured on more seeds or instances, not the same
three.

A failure's `Culprit` now carries the failing constraint and the domains it ran on. A new rule that
needs only those is a new `ConflictCredit`, and the selector and searches don't change.
