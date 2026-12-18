# 0092. Branch-and-bound records restart nogoods, and propagates them

**Status**: Accepted

## Context

[ADR-0051](0051-fail-driven-restarts-for-branch-and-bound.md) gave `BranchAndBoundSolver` fail-driven
restarts on a geometric schedule. [ADR-0057](0057-restart-nogoods-adaptively-kept-by-the-hits-they-score.md)
gave `DomWdegLubySearch` restart nogoods, and stated that branch-and-bound records none. So every
restart of a branch-and-bound search refuted again what the runs before it had refuted, and a proof
rested on the final run covering the whole tree alone.

`TSPTW-n020w080-1` (benchmark heldout/gap) exposed the cost. jcsp found the optimum, 329, in about
3s and did not prove it in 60s: 1.58M nodes. Choco 6.0.1 proves it in 103k nodes and 5s, at a
similar rate per node. Ablating Choco located the gap:

| Choco 6.0.1, seed 1, 60s | Proof | Nodes |
|---|---|---|
| default (round-robin portfolio, restarts every ~50 fails, nogoods on restart) | 4.9s | 103k |
| dom/wdeg, Luby restarts, nogoods on restart | 4.9s | 142k |
| dom/wdeg, Luby restarts, **no** nogoods on restart | none | 1.84M |
| dom/wdeg, no restarts | 10.8s | 354k |

The heuristic hardly matters; restarting without restart nogoods is what loses, and that is jcsp's
configuration. Turning jcsp's branch-and-bound restarts off proved TSPTW in 41.7s and 799k nodes.

## Decision

`BranchAndBoundSolver` records restart nogoods under `SolverConfig.restartNogoods`, the setting the
satisfaction chain already uses, with the same default, `RestartNogoods.ADAPTIVE`. The failure that
abandons an *unrestricted* run records one ground nogood per candidate its path had refuted: the
decisions above it plus the candidate, up to `maxArity` decisions. The recording and the adaptive
keep-or-drop judgement are `RestartNogoodRecorder`'s, shared with `DomWdegLubySearch`.

- **Sound for the rest of the solve.** A candidate searched to exhaustion under one incumbent holds
  no solution better than it, and the incumbent only tightens. These nogoods are therefore exactly as
  bound-conditional as the conflict nogoods the store already held, and the store is cleared per
  solve for the same reason ([ADR-0048](0048-a-bound-conditional-nogood-lives-for-one-search.md)).
- **Neighbourhood runs never record.** What a restricted run refutes is refuted only within its
  neighbourhood ([ADR-0065](0065-large-neighbourhood-search-is-an-opt-in-wrapper-around-branch-and-bound.md));
  only unrestricted runs carry the recorder.
- **Propagated, not only checked.** Whenever restart nogoods are on, branch-and-bound's fixpoint
  includes the nogood propagator (`SolverConfig.propagatesNogoods`, now shared by both chains), so a
  nogood prunes as soon as all but one of its literals hold, however they came to hold. Checking a
  nogood only when the branching decision completes it is cheaper per node, but weaker.
- **A proof no longer rests on the final run alone**, as ADR-0051 stated: the final run covers only
  what the recorded nogoods do not exclude. A drained stream is still a proof, since every nogood is
  a refutation the search actually completed.
- **`NogoodStore.recordAll`.** One abandoned run can refute hundreds of thousands of candidates. Once
  the store is over its cap, `record` sorted the whole store to evict each one, which turned a large
  batch quadratic: `GeneralizedMKP-0-OR05x250` overran its time limit until the watchdog killed it.
  `recordAll` inserts the batch and evicts once. The survivors are the same, since eviction always
  drops the worst nogood under one fixed order.

## Measurements

The 37 optimisation instances of `xcsp3/benchmark`, 60s, three arms run in parallel on the same
build (so absolute times are inflated against a solo run; compare arms within a row):

| Seed | Without | Recorded, checked only | Recorded and propagated |
|---|---|---|---|
| 20260830 | 24 proved, 734.5s | 25 proved, 697.0s | 25 proved, 680.7s |
| 1 | 24 proved, 752.3s | 25 proved, 696.7s | 25 proved, 692.5s |
| 2 | 25 proved, 731.4s | 25 proved, 696.9s | 25 proved, 672.6s |

Every proved optimum is the same in every arm, and every answer passes `SolutionChecker`. With
propagation, TSPTW proves in 16.7-23.5s (without: no proof, or 50.6s on seed 2), `Spot5-mini-0054`
2.1-2.7x faster, `BlockModeling-transatlantic-02` 1.6x, and the small proofs (`Break`, `DC-skinny`,
`SREFLP`, `ItemsetMining`, `WarOrPeace`) 20-46% faster. `TankAllocation1-1200` reaches 300 on every
seed (without: 298, 0, 300). `Wordpress-04-06-500` takes about 2s or about 9s in every arm, so its
changes are not this decision's. One `Pyramid-07-500` run of 9.2s was the harness timing to process
exit: the same 45,498-node search measured 2.3s and 8.0s on two repeats.

The ten instances neither arm proves in 60s were re-run for 300s, checked against propagated, seeds
1 and 2, the two arms in parallel. Neither proves any of them. Seven of the ten end with the same
objective in both arms on both seeds; the rest split both ways (`KMedian-aux-pmed04` 3349/3311 checked
against 3327/3387 propagated, `LinearArrangement-MinLA06` 1359 against 1368 on seed 1,
`CyclicBandwidth-caterpillar19` 28 against 29 on seed 2). The weaker incumbents propagation had at
60s do not persist given time.

Through the shared recorder with `ADAPTIVE`, TSPTW seed 1 is node-identical to the always-on
prototype (467,958 nodes): the nogoods score 0.02-0.05 hits per backtrack, well above the 0.01 bar.

## Rejected alternatives

- **Checking recorded nogoods only when a decision completes one.** All of the proved-instance gain
  but less of it (TSPTW 25.9-32.8s against 16.7-23.5s), and slower on most small proofs. On the
  instances that end at the time limit it gave better incumbents than propagation (`KMedian-aux-pmed04`
  3505/3471/3529 against 3579/3764/3734; without either, 3518/3518/3610), but an objective at 60s
  measures how fast good regions are reached, not how fast the optimum is reached and proved; at
  300s the two were level (see Measurements). Propagation is also the consistent choice: the satisfaction chain's restart nogoods are propagated too.
  The cost of propagating them is the thing to reduce, not a reason to stop.
- **Turning branch-and-bound's restarts off.** Halves TSPTW's tree (799k nodes) but gives up what
  ADR-0051 restarts were for, and Choco's measurements show restarts *with* nogoods beat no restarts
  (142k against 354k nodes).
- **A longer `maxArity`.** 16 instead of 8 on TSPTW: 22.6s and 472k nodes against 20.5s and 468k.
