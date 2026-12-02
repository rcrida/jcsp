# 0076. A scheduling search policy, measured against Choco

**Status**: Proposed

## Context

TestScheduling (2024 competition) minimises the makespan of tests assigned to machines. Each pair of
tests that could clash has an `or(m[i] != m[j], s[i] + d_i <= s[j], s[j] + d_j <= s[i])`, which the
parser reifies into three indicators under a clause ([ADR-0075](0075-an-or-without-indicators.md)).
Start times range over 12,771 to 41,666 values. Makespan after 60s, seed 1:

| | t030 | t050 | t100 |
|---|---|---|---|
| jcsp | 3195 | no solution | no solution |
| Choco 6.0.2, one core | 3195 | 6273 | 12437 |

## What Choco does

**The same model.** Choco's XCSP3 parser builds 12,861 half-reified Booleans (`b -> relation`) and one
clause per `or` for t100, the same count as jcsp's indicators, plus cumulatives for the instance's
resource constraints. It has no per-machine disjunctive. So the gap is not propagation.

**Its search.** Without `-f`, Choco's single-core XCSP3 search (`parsers` `XCSP.parse`, v6.0.2) is a
round-robin over the variables in declaration order. It branches `x = min` / `x != min`, and after a
refutation it moves on to the next variable. It restarts after 50 failures, a cutoff growing by 1%
per restart with an inner/outer reset, and records nogoods at each restart. It does not restart on a
new solution. On t100 it branched only on the declared machines and start times, never on a Boolean
or an auxiliary. Its first solution puts every test on machine 0 in sequence (makespan 37786,
0 failures). Every improvement after that comes from a restart rebuilding the schedule under the
tighter bound.

Each ingredient was switched off in turn, 60s. The first four rows use a driver that builds this
configuration through Choco's API; the last two use Choco's `-f` free search, which keeps `MIN`
values and geometric restarts:

| Choco variant | t030 | t050 | t100 |
|---|---|---|---|
| as above | 3195 | 6273 | 12464 |
| no restart nogoods | 3195 | 6273 | 12456 |
| Luby restarts, unit 500 | 3195 | 6273 (38s, not 1.6s) | 12597 |
| no restarts | 10988 | 15930 | 37786 |
| static input order (re-picks the refuted variable) | | | no solution |
| dom/wdeg over all variables | | | 37368 |

Restarts and moving on after a refutation are essential. Restart nogoods are not.

## What jcsp lacks

- **Branching:** both searches enumerate a variable's values within one node. There is no `x != v`
  child that lets the next decision fall on another variable. On t030 without indicators, 78% of
  start-time decisions retried the variable that had just failed.
- **Variable order:** dom/wdeg prefers the two-valued indicators, so the start times are seldom
  decided. Adding a variable that joins the indicators can switch the cutset-first tier
  ([ADR-0066](0066-branch-on-a-small-cycle-cutset-first.md)) on or off (ADR-0075).
- **Restarts:** B&B's cutoff grows ×1.3 per run ([ADR-0051](0051-fail-driven-restarts-for-branch-and-bound.md)),
  so within a minute it effectively stops restarting. The seeder's first bounded probe can also take
  most of the budget ([ADR-0044](0044-bounded-probes-for-the-starting-incumbent.md)).

## The prototype

Built in both searches and measured with probes (not committed):

- binary branching on integer domains of more than two values: `{v}` then the rest, where `v` is the
  minimum (an `Inference.applyNarrowing` entry point propagates a child that narrows rather than
  assigns);
- a round-robin selector over the declared variables, machines first;
- B&B restart growth ×1.01;
- no bounded probes.

| 60s, two runs | t030 | t050 | t100 |
|---|---|---|---|
| prototype | 3195 at 7s | 6371 at 20s | 27187-28371 |

On t030 and t050 the search behaves as Choco's does, with 17,000-29,000 failures and 150-190 restarts.
On t100 it makes about 5,500 decisions a minute against Choco's 10,000 a second: per-decision cost,
not strategy. In a profile (whose probe also paid 21% for a progress listener the runner does not
attach), 26% is the makespan's `max == $max` taking the exact coverage path over
100 auxiliaries of about 41,000 values each with gaps, and 19% is the cumulative's energetic
reasoning.

Variants that did not help: halving integer domains instead of binary branching (t030 9866 → 8478),
binary branching with the default selector, half-reifying the indicators, and skipping energetic
reasoning.

The prototype exposed an existing bug, fixed separately: five propagators returned an empty domain
as a narrowing when a domain with gaps held no value inside the new bounds (`NumericBounds.narrowInto`).

## Proposal

None of the ingredients has been measured beyond TestScheduling. Each changes search everywhere, and
some reverse earlier decisions:

1. **Binary branching** in both searches. B&B's search is recursive, and binary branching overflowed
   the default thread stack on t100, so B&B would first need an explicit stack, as `DomWdegLubySearch`
   has. Ground nogoods cite only assigned values and are unsound below an `x != v` child, so learning
   and restart nogoods must stop at the first such decision.
2. **Branching on declared variables first.** Restricting branching to declared variables was built
   and reverted in September 2026: forcing wide variables first took away cheap decisions dom/wdeg
   prefers. TestScheduling is a case where the opposite holds. A rule would have to say when.
3. **A round-robin order**, at least for scheduling-shaped problems.
4. **Shorter B&B restarts**, and a cap on how long a bounded probe may run.

Independently of these, the per-decision costs found on t100 are general: the makespan's exact
coverage should fall back to bounds when its domains are too large to enumerate cheaply, and B&B
rebuilds the problem's constraint graph whenever it applies a new cut below a split.

## Measured as a default

All four together, run through the competition runner over the whole benchmark: the round-robin
over declared variables, smallest initial domain first; binary earliest-value branching; restart
growth ×1.01; and no probes. Seed 1 was stopped after 41 of 73 instances. They lost 19 answers the
default search gives (among them Takuzu, BinaryPuzzle, Fischer-05-06, Rlfap, Hamming, AlmostMagic
and RotatingRostering) and gained none. TestScheduling reached 3269, 6301 and 23156. The policy
suits disjunctive scheduling and is not a candidate default; at most it could be an opt-in mode.

A cap of 50,000 values on the max/min `EQ` coverage path, falling back to bounds above it, was
neutral on the default search. It changes only nine bundled instances (five Fischer, three
TestScheduling, GraphColoring-3-fullins-4), and they explored the same nodes with and without it
over three seeds. It pays only under binary branching.

## Consequences

- Any of the four needs a benchmark A/B over several seeds before adoption, and an ADR of its own.
- Results on these instances vary between identical runs (t100: 25,582 to 34,468), so single runs
  are not evidence.
