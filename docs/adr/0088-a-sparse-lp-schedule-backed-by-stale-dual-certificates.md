# 0088. A sparse LP schedule, backed by stale dual certificates

**Status**: Accepted

## Context

[ADR-0046](0046-adaptive-lp-gate-keyed-on-cut-rate.md)'s `LpGate` backs the per-node LP off only after
128 consecutive solves that do not prune. That protects searches whose LP never prunes. It does not
help one whose LP prunes often but cheaply:

| Instance | Share of nodes the LP prunes | LP share of a 60s run |
|---|---|---|
| GeneralizedMKP | 95% | 52s |
| LinearArrangement-MinLA06 | about 50% | 54s |

Those prunes are of shallow subtrees that propagating the objective cut would fail almost as
cheaply.

Earlier the same day, five schedules were measured without
[ADR-0087](0087-reduced-cost-filtering-with-a-self-certified-dual-bound.md)'s reduced-cost filtering:

- a share of elapsed time;
- a stall trigger;
- once per K failures;
- once per K failures, reset on restart;
- two K rates by depth.

None of them both kept CoinsGrid's proofs, which need about 9,500 LP solves, and won GeneralizedMKP
and MinLA06 at the time limit. The best compromise took CoinsGrid-16-08 from 4.7s to 26s.

## Decision

**A failure-paced schedule in `LpGate`.**
- Shallow nodes hold at least 2^-10 of the search space; the rest are deep. Each band counts the
  failed candidates since its last solve.
- A node solves once its band's count reaches `K`, and only if ADR-0046's back-off also lets it.
- `K` starts at 1, so the first node of each band solves at once. It grows by 1.01 per shallow solve
  and 1.1 per deep solve, and only on a node that actually solves: a pick the back-off declines
  leaves its band due, or `K` would run away once the back-off engages and starve its retry probe.
- Both bands start over at every restart of the complete search, and at the start of every
  neighbourhood-search run, which shares one gate and starts without a certificate.
- A search with no expressible objective cut keeps solving at every node, as before.
- The constants come from a single session's tuning: d = 10 and 40 bits were compared, and growth
  was not swept.

**A skipped node is bounded and filtered by a stale certificate.**
- The certificate a node solves (ADR-0087) is passed down the search. At a node the schedule skips,
  the last certificate solved above it is re-taken over that node's domains with the same
  multipliers, in one pass over its columns, without solving (`DualCertificate.within`).
- That is valid only below the node it was solved at:
  - every row it priced still holds there;
  - a row from an older, looser objective cut still holds too, since the cut only tightens.
- So the certificate goes to children only, and every run root starts with none.
- If the re-taken bound reaches the incumbent, the node is pruned. Otherwise its domains are filtered
  exactly as after a fresh solve.
- The most-fractional branching hint is given only at a node that solved.

**An emptied domain prunes.**
- ADR-0087 observed that a fresh solve that does not prune cannot empty a domain.
- A re-taken certificate can: its bound can lie past the improvement limit (`incumbent − 1` under
  an integral cut) yet short of the incumbent.
- The node is then pruned. Handing the empty domain on, as `filterByReducedCost` previously would
  have done, throws in propagation. The prototype hit this on CoinsGrid-12-06.

Neither a stale prune nor an LP prune counts towards the restart budget
([ADR-0051](0051-fail-driven-restarts-for-branch-and-bound.md)).

## Rejected alternatives

- **The schedule without stale certificates.** With reduced-cost filtering on, two-rate K kept every
  proof, but CoinsGrid-16-08 needed 7.5 times the nodes (8.3s against 3.3s). The stale certificate
  closes that: about 2,000 prunes and 3,700 narrowings per CoinsGrid-16 run, without a solve.
- **A share of elapsed time (25%).** It was competitive in screening: MinLA06 1,649 against the
  gate's 2,050. But it makes the search tree depend on the machine and its load.
- **d = 40 bits.** Similar to d = 10, but slower on Drinking (1.9s against 1.5s on seed 3).
- **Withholding the branching hint at deep nodes**, to recover Pyramid-07-500. On seeds 1–3 it took
  Pyramid from 60k/61k/64k nodes to 33k/18k/51k (main: 30k/31k/34k), but Wordpress-04-06-500 from
  13k/17k/11k to 21k/100k/16k, and moved Break both ways. Branching order, not the bound, decides
  these; the hint stays wherever a node solves.
- **A smaller ADR-0046 patience (64 rather than 128).** The back-off never engages where the LP
  prunes often, so its threshold cannot reach these instances. ADR-0046's sweep had also found 64
  no better on its own instances.

## Measurements

All runs 60s.

**Screening**, on 11 instances (the LP-relevant ones of the 37 used below):
- Seed 1 compared four schedules with reduced-cost filtering on: the gate, a 25% time budget, and
  two-rate K at d = 40 and d = 10. Three stale-certificate variants followed.
- Seeds 2 and 3 confirmed the gate against d = 40 and d = 10 with stale certificates.

Over all three seeds, d = 10 with stale certificates:
- was faster than the gate on every proof except Drinking, which was about even;
- proved TSPTW on all three seeds, against two for the gate.

**Sweep**, 37 optimisation instances × seeds 1–3, alternating with main (gate plus ADR-0087):

| | Main | This decision |
|---|---|---|
| Optimality proofs | 74 | 74, the same runs |
| Proven optima | | all equal, no answer lost |
| Time on the 74 runs both proved | 330.4s | 350.5s |
| The same, without Spot5 and Wordpress | 257.5s | 259.1s |

Spot5-mini-0054 and Wordpress-04-06-500 are bimodal on either build, so they swing the total by
seed rather than by schedule.

Per instance, seeds 1/2/3:

| Instance | Main | This decision |
|---|---|---|
| CoinsGrid-16-08 | 3.3 / 2.8 / 3.1s | 2.0 / 2.2 / 1.9s |
| Break-04-04 | 1.7 / 1.7 / 1.7s | 1.3 / 1.3 / 1.3s |
| GeneralizedMKP (best at the limit) | 47.8k / 47.7k / 47.1k | 54.2k / 53.3k / 54.5k |
| MinLA06 (best at the limit) | 2,050 / 2,055 / 2,259 | 1,819 / 2,029 / 1,627 |
| Pyramid-07-500 | 1.8 / 1.8 / 2.1s | 2.4 / 2.5 / 2.7s |
| Spot5-mini-0054 | 20.5 / 20.3 / 20.2s | 41.1 / 16.5 / 19.8s |
| Wordpress-04-06-500 | 1.7 / 8.6 / 1.7s | 8.6 / 3.4 / 2.0s |

For reference, Choco reaches 56,363 on GeneralizedMKP and 1,137 on MinLA06. LP time on both falls
from 50–54s to about 5s.

**Bundled competition corpus**, one pass each on a quiet machine: 84 of 85 answered by both, the
same answers, 523.0s against main's 524.1s.

## Consequences

- **Pyramid-07-500 is consistently about 1.3× slower.** The LP barely prunes there, so ADR-0046's
  back-off governs it under the old gate too. The schedule moves which nodes receive the
  most-fractional branching hint, and that order costs twice the nodes. It is the same with or
  without stale certificates, and withholding the hint at deep nodes trades it for Wordpress.
- **Branch and bound passes a `DualCertificate` down its search** alongside the bound. Any new path
  that starts a search has to start it with `DualCertificate.NONE`, never a certificate from another
  subtree.
- **`LpGate` needs to see the search's failures and restarts** (`failed`, `restarted`).
