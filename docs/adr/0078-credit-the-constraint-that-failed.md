# 0078. Credit the constraint that failed

**Status**: Superseded by [0094](0094-credit-both-the-decision-and-the-constraint-that-failed.md)

## Context

When inference ends in a wipeout, `DomWdegVariableSelector.onConflict(variable, nextAssignment)`
increments every constraint on `variable` that still has another unassigned variable. `variable` is
the **decision** variable, the one the search just assigned, not the variable whose domain emptied
and not the constraint that emptied it: neither `Inference` nor `FixpointPropagation` reports
either. dom/wdeg as defined (Boussemart, Hemery, Lecoutre & Sais, ECAI 2004) credits the failing
constraint instead, and Choco does so.

## Decision (rejected)

Report the failing constraints from inference and credit by them. Built and A/B tested, then
reverted:

- A `Narrowing` record returned by `ConstraintConsistency.narrow`, and a `culprits` set on
  `ConsistencyResult`. `FixpointConsistency` named the constraint whose `propagate` failed and
  `AC3` the binary constraint whose revision emptied a domain; both fixpoint loops, `MAC`, the
  no-learning `Inference` wrapper and the two searches passed them to a new
  `AdaptiveVariableSelector.onConflict(variable, nextAssignment, culprits)` overload. Where no
  culprit was known (a nogood, the objective cut, a binary piece of a decomposed constraint), the
  existing rule applied.
- Two credit rules on top:
  1. **Culprit only**: increment each failing constraint.
  2. **Decision reaching the culprit**: increment each active constraint on the decision variable
     that also holds a variable, other than the decision variable, of a failing constraint; when
     none does, the existing rule.

Whole benchmark (`benchmark/`, 73 instances), 60s, seeds 1-3, each rule run alongside the existing
rule:

| Answered | seed 1 | seed 2 | seed 3 | any seed |
|---|---|---|---|---|
| Existing rule (decision variable's constraints) | 66 | 64 | 63 | 68 |
| Decision reaching the culprit | 60 | 58 | 59 | 64 |
| Culprit only | 57 | 55 | 60 | 64 |

Both lose Rostering-25-22-25, RotatingRostering-044-2-3, PegSolitaireTable-english-1-4-0-mini and
Coloring-csp-lei450-15a. Culprit only also slows quick instances that still finish:
CoveringArray-3-06-2-12 from 1.7s to 23.6s, Pentominoes-05-18 from 1.8s to 11.1s.

## Why it lost

A tally of conflicts on eight instances culprit-only lost, run both ways (30s, seed 1), ruled out
three explanations:

- Weight on auxiliary variables: practically every pick, and every culprit's scope, is declared.
- A mix of rules: a culprit is named and indexed in practically every conflict.
- Cheap binary constraints taking the blame: culprits are globals (Lex, Sum, Product,
  LinearBound, AllDiff, Element).

What changes is where failures happen. Crediting the culprit concentrates weight on one constraint
family (Lex's share of failures on DiamondFree-40 rises from 73% to 91%, AllDiff's on Rostering
from 67% to 99%), and the search drifts to decisions that fail far away: failures more than one
constraint from the decision rise from 13% to 91% on CoveringArray, from 7% to 26% on Hadamard-21.

The ordering — existing rule, then decision reaching the culprit, then culprit only — follows how
much of the decision variable's neighbourhood each credits. The existing rule's strength is not
locating the failure but raising the failing decision's own weighted degree, much as
failure-based heuristics score decision variables by how often assigning them fails.

## Consequences

The existing rule stays. Narrowing it toward the place of failure is the wrong direction; crediting
*more* of the decisions responsible is the direction the measurements leave open.

A probe found minimal decision explanations by deletion — drop one assigned variable at a time and
re-propagate from the restart's root — at sampled conflicts (60s, seed 1). Every explanation was
made of decisions only and contained the latest decision:

| Instance | decisions on path | in minimal explanation |
|---|---|---|
| NumberPartitioning-140 | 9.2 | 2.7 |
| Pentominoes-05-18 | 18.5 | 5.1 |
| Rostering-25-22-25 | 20.2 | 5.3 |
| CoveringArray-3-06-2-12 | 16.4 | 10.5 |
| Hadamard-21 | 32.9 | 22.4 |
| Pb-fpga40-38 | 780 | 678 |

So the existing rule credits one of the responsible decisions, and often there are several.
Explanation-based weighted degree (Hebrard & Siala, CPAIOR 2017) credits them all. jcsp cannot
produce such explanations cheaply: `explainInfeasible` describes the current domains, not how they
were derived (see [ADR-0030](0030-nogood-learning-is-not-cdcl.md)), and the deletion probe costs
one propagation per assigned variable per conflict.

Crediting them all was tried with that probe before building anything to make it cheap: the
existing rule, applied to every decision of each conflict's minimal decision explanation rather
than to the latest alone, compared by nodes to a solution (seeds 1-3, at most 600s):

| Instance | existing rule | every explained decision |
|---|---|---|
| CoveringArray-3-06-2-12 | 34k / 52k / 54k | none by 187k / 151k / 172k |
| Pentominoes-05-18 | 6.9k / 72k / 2.6k | none by 35k / 3.0k / none by 36k |
| Hadamard-21 | 1.48M / 347k / 29k | 418k / 540k / 88k |
| NumberPartitioning-140 | 5.4k / 8.7k / 7.4k | none by 10.2k / (cut off) / (cut off) |

Worse in eight of the ten comparable runs. Spreading the credit over the 5-23 decisions of an
explanation dilutes it as much as moving it to the failing constraint does. This pushed the
explanation through constraint weights; Hebrard & Siala weight variables, which was not tried.
