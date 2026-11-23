# 0075. An `or` without indicators

**Status**: Rejected

## Context

`OrRecognizer` turns an `or` that is too large to tabulate, and is not a two-literal
`RelationLogicConstraint`, into one reified indicator per operand (`b_k <-> operand_k`) under
`AtLeastN({b_k}, 1)`. TestScheduling (2024 competition) has one such `or` per pair of tests that
could clash:

```
or( m[i] != m[j],  s[i] + d_i <= s[j],  s[j] + d_j <= s[i] )
```

over start times of 12,771 values. t030 has 391 of them, so 1,173 indicators. With the default
seed jcsp found no solution to t050 or t100 in 60s, and dom/wdeg branched almost only on the
indicators.

## Decision (rejected)

`DisjunctionConstraint` (2e9fc85a, reverted): when every operand is `Propagatable`, enforce the `or`
directly over the operands' own variables, applying unit propagation (fail when no operand is
feasible, propagate the only one left), and create no indicators.

It answered all three TestScheduling instances, but its schedules were far worse. Makespan after
60s, seeds 1-4:

| | indicators + `AtLeastN` | `DisjunctionConstraint` | Choco |
|---|---|---|---|
| t030 | 3195, 3571, 3195, 3195 | 9306-10609 | 3195 |
| t050 | 9432, 6276, 6439, 6386 | 14981 | 6273 |
| t100 | no solution | 37735-37786 | 12437 |

## Why it lost

**Its pruning was no stronger.** An operand whose `propagate` reports infeasible sets its indicator
false. `AtLeastN` sets the last possible indicator true, and the `<->` then propagates that operand.
That is the same unit propagation, reached in several steps rather than one. After root
propagation, t030's search space was 9.977e639 with indicators and 7.777e286 without. The ratio is
exactly 2^1173 (all the indicators left open), so the machine and start-time domains were
identical.

**What changed was the branching.** An indicator is a scheduling decision over two values: which
machine, which test first. Without indicators only machines and start times are left to branch on,
and a start time is tried one value at a time. On t030, 660k of 840k start-time decisions retried
the variable that had just failed. The incumbent seeder's bounded probes ("is there a schedule with
makespan at most m?") had reached 3195 within 5s using ordering decisions. Without them the probes
became inconclusive almost at once, leaving branch-and-bound to work down from about 11000.

**Which tier of the selector runs decides the outcome.** Variants, 60s:

| Encoding | t030 | t050 | t100 |
|---|---|---|---|
| indicators + `DisjunctionConstraint` over the operands | 9071 | 10758 | 26862-27114 |
| indicators + `AtLeastN` + `DisjunctionConstraint` | 3195 | 10904-14526 | no solution |
| indicators + `DisjunctionConstraint` over `b_k = true` | 3195 | 7123-9231 | no solution |

`CutsetFirstSelector` ([ADR-0066](0066-branch-on-a-small-cycle-cutset-first.md)) branches first on a greedy cycle cutset of at most 10% of the
variables. When nothing joins the indicators to each other, each indicator hangs off its own
`<->` like a leaf, and machines, start times and their `s + d` auxiliaries form a small cutset:
78 variables of 1,264 on t030, 267 of 13,162 on t100. A clause over the indicators (`AtLeastN`, or
a disjunction of `b_k = true`) joins each triple into a cycle, no cutset fits the limit, and the
selector is plain dom/wdeg.

- **Cutset tier:** machines and start times are branched first. The first solution comes easily:
  t100 with no backtracks, as a probe that branched on the declared `m` and `s` first also found.
  Optimisation is poor, because a start time is tried value by value.
- **Plain dom/wdeg:** the search branches on the indicators. Optimisation is good, but t100's first
  solution is never found: ordering decisions are refuted slowly.

The hybrid with plain dom/wdeg forced (`AdaptiveVariableSelector.Factory.DOM_WDEG`) behaved like
the original encoding: t030 3448 and no t050 solution in 60s, against 9071 and 10758 with the
cutset tier. Neither the constraint class enforcing the clause nor where dom/wdeg puts its weight
makes the difference.

**Halving domains does not replace orderings.** A prototype that branched on an integer domain of
more than 64 values by halving it (`x <= mid` / `x > mid`), in both `DomWdegLubySearch` and
`BranchAndBoundSolver`, moved t030 from 9866 to 8478 and t050 not at all in 30s. "i before j"
relates two start times, and halving one domain does not decide it. It also made ground nogoods
unsound below a split, so it had to be off whenever learning was on.

## Consequences

- An `or` keeps its indicators. Removing variables the search might branch on is a search decision
  made by the model; the search cannot recreate them. Restricting branching to an instance's
  declared variables, leaving out the parser's auxiliaries, was built and reverted in September
  2026 for the same reason: branching on an auxiliary can be the cheapest useful decision.
- TestScheduling t100 (and t050 on some seeds) finds no first solution with the indicators. That is
  a search problem, open as a gap. The levers stay available: branching on machines and start
  times until a first solution and on the indicators afterwards, nogoods over Boolean ordering
  decisions (which are sound ground nogoods), and stronger propagation from a per-machine
  disjunctive with optional tasks, which can set indicators from precedences it detects.
- Whether the cutset tier applies can turn on a constraint that joins auxiliary variables to each
  other, a parser detail with no bearing on the problem.
- Negation propagation for a reified body (e1c91de6) is kept. It is what makes branching an
  indicator to false narrow the start times.
