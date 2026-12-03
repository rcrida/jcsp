# 0080. Constraints AC3 never sees do their own forward checking

**Status**: Accepted

## Context

AC3 revises the arcs of a problem's own binary constraints. A constraint that sits inside another
one is never one of those arcs: a `ReifiedConstraint`'s body, the negation a false indicator
propagates, and the conjuncts of an `AndConstraint` body. For those, the constraint's own
`propagate` is all the pruning there is.

Two propagators were written on the assumption that AC3 would finish their job.
`BinaryOffsetConstraint` and `AbsoluteDifferenceConstraint` narrowed bounds only, and for `NEQ`
returned no change at all ("delegated to AC3"). Inside a reification that left:

- a false indicator over an offset or absolute-difference body pruning nothing, although
  the 6.0.0 upgrade notes said those negations propagate;
- `|x − 2| = 1` keeping `x = 2`, a value with no support, because it lies between the bounds;
- a false indicator over an `AndConstraint` body checked only once the whole body was assigned,
  since `AndConstraint` had no negation.

XCSP3's Slant series is built from exactly these (`or(ne(e, v), eq(dist(d, d'), 1))`, and
`count(and(eq(e, v), eq(d, add(d', 1))))`). Replaying Choco's first decisions in both solvers from
identical roots, after the first decision Choco had 59 distance variables fixed and jcsp 17. Both
solvers then branched on the same variables, so the difference was propagation, not search.

## Decision

`BinaryConstraint.forwardCheckInto` deletes, once either side holds a single value, every value
of the other side that `isSatisfiedBy` rejects against it. `BinaryOffsetConstraint` and
`AbsoluteDifferenceConstraint` call it after their bounds pass, for every operator, so `NEQ`
removes its one or two values, `EQ` its interior holes, and the strict and `GEQ`/`GT` forms what
bounds can't express.

`AndConstraint` is `Negatable`. Its negation, `NotAndConstraint`, propagates as a clause: when
every conjunct but one is entailed, the last one's own negation is propagated; when all are, it is
infeasible. A conjunct counts as entailed when its own `isNecessarilySatisfied` says so, when its
negation's `propagate` reports infeasible, or when it is fully assigned and satisfied — the
negation test is what lets a `UnaryComparatorConstraint` or offset conjunct, which reports no
entailment of its own, count without being assigned.

With these, jcsp's propagation after each of Choco's first 17 Slant decisions matches Choco's
exactly.

On the benchmark set (73 instances, 3 seeds, 60s), `Slant-03` goes from 0/3 solved to 3/3
(1.9–11.4s); no other instance changes solved count or median time by more than 25%. `Slant-04`
and `Slant-07` stay unsolved, which is search: Choco solves them only through its restart
portfolio.

## Rejected alternatives

- **Full support filtering when neither side is a single value.** Exact arc consistency on `EQ`
  needs a support check per value. It pruned nothing more on Slant than the single-value forward
  check, and `ReifiedConstraint` with an open indicator runs both the body's and the negation's
  `propagate` on every wake, so it doubled the propagation time.
- **Making `NaryTuplesConstraint` `Negatable`** (as a conflict table), so that tabulated
  relations inside a reification get a negation. Gave no further pruning on Slant and ran about
  100× slower.
- **Leaving this to AC3** by decomposing reified bodies into binary arcs. A reified body's arcs
  hold only conditionally on the indicator, which AC3's arcs can't express.
