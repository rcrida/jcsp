# Benchmark results

Results for each release on the XCSP3 benchmark set in
[`src/test/resources/xcsp3/benchmark/`](../src/test/resources/xcsp3/benchmark): 97 instances from
the 2022–2025 XCSP3 competitions, at most three per family. Newest release first.

## The set

The first 73 instances were chosen before 5.1.0. Before 6.1.0, 24 held-out optimization instances
from 23 further families joined them, chosen the same way, because heldout had held only one, so a
change to how jcsp optimizes could not be confirmed on instances it was not tuned on. Tiers were
chosen by how jcsp did on each instance across three seeds:

- **quick**: solved in under 5s on every seed;
- **perf**: solved in 5–60s on every seed;
- **gap**: not solved on every seed, though Choco solves most of them.

Each family sits wholly in one half: tune against **measured**, then confirm on **heldout**, which
a change was not tuned on. [`manifest.tsv`](../src/test/resources/xcsp3/benchmark/manifest.tsv)
records each instance's tier and the jcsp and Choco 6.0.1 results it was chosen from.

## How to refresh

```bash
mvn test-compile
java -cp target/classes:target/test-classes:$(mvn -q dependency:build-classpath -Dmdep.outputFile=/dev/stdout) \
    io.github.rcrida.jcsp.parser.xcsp3.Xcsp3CompetitionRunner src/test/resources/xcsp3/benchmark 60
```

The run ends with the table below, ready to paste under a new release heading. It takes about 30
minutes. Each instance runs in its own JVM with a 60s limit and the runner's fixed restart seed,
so a rerun of the same build on the same machine explores the same search, but times move by a
few percent between runs, and a sub-second time by much more. Compare releases on the same
machine; "Answered" counts a solution, an optimum or a proof of unsatisfiability.

## 8.0.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 14 | 659.0 |
| heldout/perf | 19 | 19 | 116.3 |
| heldout/quick | 26 | 26 | 27.5 |
| measured/gap | 7 | 5 | 273.3 |
| measured/perf | 13 | 13 | 90.6 |
| measured/quick | 16 | 16 | 13.6 |
| **Total** | 97 | 93 | 1180.4 |

24 of the 37 optimization instances were proven optimal, as before. 7.0.0, rerun back to back on the
same machine, answers 92 in 1101.1s. Three changes reorder the search, so no table at one seed is
a fair comparison:

- branch-and-bound records restart nogoods
  ([ADR-0092](adr/0092-branch-and-bound-records-restart-nogoods.md));
- indices count from zero, so element, channel and circuit constraints are posted on the instance's
  own variables ([ADR-0093](adr/0093-indices-count-from-zero.md));
- dom/wdeg also credits the constraint that failed
  ([ADR-0094](adr/0094-credit-both-the-decision-and-the-constraint-that-failed.md)).

At this seed NonTransitiveDice-15-15-4 is now answered and RotatingRostering-044-2-3 is not.
GracefulGraph-K03-P08, FRB-40-19, Hadamard-21 and NumberPartitioning-140 each take 12–20s longer;
Spot5-0054, BlockedQueens-50, PegSolitaireTable, Pentominoes-05-24 and MagicHexagon-05 are faster.

Over seeds 1–3 (291 runs, three builds side by side), the release is ahead of 7.0.0 on every total.
The middle build is 7.0.0 with restart nogoods:

| Build | Answered | Optima proved | Solve time (s) |
|---|---:|---:|---:|
| 7.0.0 | 276 | 73 | 3830 |
| 7.0.0 + restart nogoods | 276 | 75 | 3668 |
| 8.0.0 | 277 | 74 | 3733 |

On the instances both answer, the release is 4.5% faster than 7.0.0 (geometric mean).

TSPTW-n020w080-1 is proved on three of these seeds with restart nogoods, and on two in the release.
The release answers MagicHexagon-05 and PegSolitaireTable on all three seeds, and
TilingRythmicCanons1-24 on two of three.

Where the optimum isn't proved, objectives at 60s improve on:

- LinearArrangement-MinLA06: 1325 / 1751 / 1572 against 1819 / 2029 / 1627;
- TankAllocation1-1200: 300 on every seed;
- Rcpsp-j120-01-08.

**Known loss:** CyclicBandwidth-caterpillar19 ends worse on every seed, 67 / 37 / 23 against
30 / 30 / 19, which is the cost of crediting the failing constraint. TestScheduling-t050 ends far
worse on seed 3.

## 7.0.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 676.1 |
| heldout/perf | 19 | 19 | 98.4 |
| heldout/quick | 26 | 26 | 25.2 |
| measured/gap | 7 | 5 | 207.1 |
| measured/perf | 13 | 13 | 81.8 |
| measured/quick | 16 | 16 | 14.2 |
| **Total** | 97 | 92 | 1102.8 |

Every instance has the same result and checker verdict as 6.6.0, and 24 of the 37 optimization
instances were proven optimal with the same objectives, as before. Two of those stopped at 60s
end with a better solution: TankAllocation1-1200 298 → 300 (maximized) and
LinearArrangement-MinLA06 1546 → 1543 (minimized). Total solve time fell 6.2% against 6.6.0's
1176.1s, mostly in the two perf folders, 230.3s → 180.2s (−22%). Node counts are unchanged except
on gap instances that stop at a time limit, where a count measures speed.

The fixpoint now runs single constraints, cheapest first, only after changes they can prune on,
and doesn't re-run a constraint for its own narrowing when one call reaches its fixpoint
([ADR-0091](adr/0091-propagators-run-only-when-they-can-prune-cheapest-first.md)); unary
constraints are applied once before search
([ADR-0090](adr/0090-unary-constraints-are-applied-once-before-search.md)), and integer sums
propagate from what changed. Pentominoes-05-24 19.2s → 10.9s, Wordpress-04-06-500 8.4s → 2.5s
(an instance with two speeds), BlockedQueens-50 18.6s → 12.8s, RotatingRostering-044 16.8s →
11.1s, MagicHexagon-05 14.0s → 8.4s, Fischer-05-06 26.7s → 21.4s.

The loss: Slant-04 and Slant-07, both unanswered at 60s either way, explore far fewer nodes in
the time. On the same search, Slant-04 is 1.7 times slower per node: its reified distance
constraints, which move a bound one step per call, now run before the reified tables that used
to fail the node early, and the logic constraints between them run after every step. See
ADR-0091, step 6.

## 6.6.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 684.3 |
| heldout/perf | 19 | 19 | 128.5 |
| heldout/quick | 26 | 26 | 27.5 |
| measured/gap | 7 | 5 | 218.3 |
| measured/perf | 13 | 13 | 101.8 |
| measured/quick | 16 | 16 | 15.7 |
| **Total** | 97 | 92 | 1176.1 |

The same 92 instances were answered with the same results and objectives as 6.5.0, and 24 of the
37 optimization instances were proven optimal, as before. Total solve time fell 3.6% against
6.5.0's 1219.8s. Almost all of that is the two perf folders, 266.6s → 230.3s: the gap folders'
instances stop at 60s either way.

Most of the gain is per-node work that now follows a node's change rather than the problem's size
([ADR-0089](adr/0089-per-node-work-follows-the-change-not-the-problem.md)), with the search unchanged:
Takuzu-mini-120 15.9s → 7.3s, Fischer-05-06 33.4s → 26.7s, AztecDiamond-150 8.7s → 3.6s and
DiamondFree-60 14.7s → 11.9s. FRB-40-19-2 (15.4s → 4.7s) and CalvinPuzzle-table-07 (5.0s → 6.1s)
search differently, because ties that followed hash order are now broken by variable index; that
is luck, in either direction, not a gain in kind.

## 6.5.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 684.4 |
| heldout/perf | 19 | 19 | 154.0 |
| heldout/quick | 26 | 26 | 28.8 |
| measured/gap | 7 | 5 | 223.9 |
| measured/perf | 13 | 13 | 112.6 |
| measured/quick | 16 | 16 | 16.2 |
| **Total** | 97 | 92 | 1219.8 |

24 of the 37 optimization instances were proven optimal, as in 6.4.0, and the same 92 instances
were answered: 6.4.0, rerun at the same seed, leaves the same five unanswered. Against 6.4.0's run
below (1236.5s), total solve time fell 1.4%.

This release's changes (reduced-cost filtering and a sparser LP schedule) reach only branch and
bound over a `LinearObjective`, and show mostly as better objectives at the 60s limit:
LinearArrangement-MinLA06 2355 → 1546 and GeneralizedMKP-0-OR05x250-25-1_mini 44682 → 53848 (a
maximization). The time total barely moves because:

- about 900s of it is the two gap folders, whose instances stop at 60s whatever their objective;
- of the 25 optimization instances proven optimal on seeds 1–3, 17 explore exactly the same nodes as
  under 6.4.0, the LP never narrowing anything there;
- the 8 it does reach are small. Summed over seeds 1–3: CoinsGrid-16-08 24.2s → 6.1s, CoinsGrid-12-06
  6.9s → 3.0s, Drinking-000050 8.9s → 4.2s, but Pyramid-07-500 5.7s → 7.5s.

## 6.4.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 685.2 |
| heldout/perf | 19 | 19 | 168.4 |
| heldout/quick | 26 | 26 | 28.8 |
| measured/gap | 7 | 5 | 222.9 |
| measured/perf | 13 | 13 | 114.2 |
| measured/quick | 16 | 16 | 16.9 |
| **Total** | 97 | 92 | 1236.5 |

24 of the 37 optimization instances were proven optimal. Against 6.3.0's run above (1297.0s), total
solve time fell 4.7%, with every answer unchanged. Of the instances that run to the 60s limit, three
ended on a better objective and none on a worse: CyclicBandwidth-caterpillar19 21 → 15,
LinearArrangement-MinLA06 2377 → 2355 and GeneralizedMKP-0-OR05x250-25-1_mini 42347 → 44682 (a
maximization). The largest gains: CoinsGrid-16-08 13.8s → 6.1s, AlmostMagic-03-070 26.4s → 18.5s,
Takuzu-mini-120-None 19.8s → 15.3s, Pentominoes-05-24 22.3s → 18.9s, PegSolitaireTable-english-1-4-0-mini
20.2s → 17.2s and BlockedQueens-50-1642398261 22.0s → 19.4s. The largest losses are on instances
under 3s: NumberPartitioning-140 2.0s → 2.8s and WordDesign1-words-025 1.3s → 1.5s. The
`SolutionChecker` mismatch on `measured/gap/RotatingRostering-044-2-3` is the checker bug described
under 5.1.0.

## 6.3.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 686.0 |
| heldout/perf | 19 | 19 | 191.5 |
| heldout/quick | 26 | 26 | 32.1 |
| measured/gap | 7 | 5 | 234.4 |
| measured/perf | 13 | 13 | 134.3 |
| measured/quick | 16 | 16 | 18.6 |
| **Total** | 97 | 92 | 1297.0 |

24 of the 37 optimization instances were proven optimal. Measured back to back with 6.2.0, which
took 1343.7s in the same session, total solve time fell 3.5%, with every answer unchanged. Search
order changed on some instances (ADR-0086), so of the instances that run to the 60s limit, three
ended on a better objective (CyclicBandwidth-caterpillar19 35 → 21, KMedian-aux-pmed04 3750 → 3518,
TankAllocation1-1200 300 → 298) and one on a worse (LinearArrangement-MinLA06 2152 → 2377). The
largest gains: Rostering-25-22-25 25.0s → 2.4s, RoomMate-sr0700 27.7s → 16.9s, FRB-40-19-2-mgd
26.1s → 16.2s, Fischer-05-06-fair 40.6s → 35.9s, RoomMate-sr0400 7.4s → 5.3s and SREFLP-mini-Cl07
4.3s → 2.6s. The largest losses: PegSolitaireTable-english-1-4-0-mini 17.9s → 20.2s, Spot5-mini-0054
41.0s → 42.7s, Hamming-30-15-07-12 1.2s → 2.6s and ItemsetMining-k1-anneal 7.0s → 8.2s. The
`SolutionChecker` mismatch on `measured/gap/RotatingRostering-044-2-3` is the checker bug described
under 5.1.0.

## 6.2.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 711.0 |
| heldout/perf | 19 | 19 | 202.6 |
| heldout/quick | 26 | 26 | 32.1 |
| measured/gap | 7 | 5 | 230.5 |
| measured/perf | 13 | 13 | 149.0 |
| measured/quick | 16 | 16 | 19.3 |
| **Total** | 97 | 92 | 1344.5 |

24 of the 37 optimization instances were proven optimal. Measured back to back with 6.1.1, which
took 1451.8s in the same session, total solve time fell 7.4%, and heldout/perf's 30% (289.4s →
202.6s), with every answer and objective unchanged. The largest gains: CalvinPuzzle-table-07 33.7s →
6.2s, ItemsetMining-k1-anneal 32.7s → 7.0s, CrosswordDesign-04-4-rom 16.8s → 2.8s,
RotatingRostering-044-2-3 31.8s → 18.0s, SolitaireBattleship-15-15-7-3 8.5s → 2.7s,
Wordpress-04-06-500 7.9s → 2.5s and BlockModeling-transatlantic-02 12.1s → 9.5s; no instance slowed
by more than 0.7s. The `SolutionChecker` mismatch on `measured/gap/RotatingRostering-044-2-3` is the
checker bug described under 5.1.0.

## 6.1.1

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 712.5 |
| heldout/perf | 19 | 19 | 285.2 |
| heldout/quick | 26 | 26 | 33.0 |
| measured/gap | 7 | 5 | 247.3 |
| measured/perf | 13 | 13 | 152.0 |
| measured/quick | 16 | 16 | 20.1 |
| **Total** | 97 | 92 | 1450.2 |

24 of the 37 optimization instances were proven optimal. Total solve time fell 7% from 6.1.0's
1564.7s, with no answer changed except TestScheduling-t050m20r05-1, which 6.1.0 answered at 60.06s
and this run reached the 60s limit on; its answer lands on the limit either way. The largest gains:
NumberPartitioning-140 30.2s → 2.2s, Takuzu-050 12.4s → 2.8s, LotteryDesign-32-6-6-2-0107 7.5s →
1.2s, MagicHexagon-05-0006 25.3s → 14.9s, Spot5-mini-0054 50.4s → 40.3s, PegSolitaireTable 25.2s →
17.7s and AircraftLanding-airland01 13.6s → 8.0s. The `SolutionChecker` mismatch on
`measured/gap/RotatingRostering-044-2-3` is the checker bug described under 5.1.0.

## 6.1.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 16 | 13 | 751.8 |
| heldout/perf | 19 | 19 | 329.8 |
| heldout/quick | 26 | 26 | 35.2 |
| measured/gap | 7 | 6 | 256.3 |
| measured/perf | 13 | 13 | 169.3 |
| measured/quick | 16 | 16 | 22.3 |
| **Total** | 97 | 93 | 1564.7 |

24 of the 37 optimization instances were proven optimal. The heldout folders gained the 24 held-out
optimization instances since 5.1.0, so only the measured rows compare directly: measured/gap went
from 4 answers to 6, and measured/perf and measured/quick took 169.3s and 22.3s against 232.1s and
25.4s. The four instances left unanswered, NonTransitiveDice-15-15-4, Slant-04, Slant-07 and
TestScheduling-t100m20r10-1, are ones Choco answers; see
[ADR-0077](adr/0077-choose-the-variable-heuristic-per-instance-at-restarts.md) and
[ADR-0081](adr/0081-chocos-winning-search-arm-reproduced-in-jcsp.md). The `SolutionChecker` mismatch
on `measured/gap/RotatingRostering-044-2-3` is the checker bug described under 5.1.0.

## 5.1.0

Apple M5 (10 cores, 32 GB), JDK 25.0.2.

| Folder | Instances | Answered | Solve time (s) |
|---|---:|---:|---:|
| heldout/gap | 8 | 5 | 312.0 |
| heldout/perf | 12 | 12 | 248.0 |
| heldout/quick | 17 | 17 | 20.6 |
| measured/gap | 7 | 4 | 266.6 |
| measured/perf | 13 | 13 | 232.1 |
| measured/quick | 16 | 16 | 25.4 |
| **Total** | 73 | 67 | 1104.6 |

8 of the 13 optimization instances were proven optimal. The runner reports one
`SolutionChecker` mismatch, on `measured/gap/RotatingRostering-044-2-3`: a bug in `xcsp3-tools`
2.5's checker, which reads `imp(eq(a,b,c),y)` as though it were
`or(ne(a,b,c),y)` with `ne` meaning all-different
([xcsp3team/XCSP3-Java-Tools#24](https://github.com/xcsp3team/XCSP3-Java-Tools/issues/24)).
Every constraint it flags holds.
