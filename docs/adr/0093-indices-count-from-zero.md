# 0093. Indices count from zero

**Status**: Accepted

## Context

`BinaryElementConstraint`, `NaryElementConstraint`, `InverseConstraint`, `CircuitConstraint` and
`SubCircuitConstraint` took their indices, and their successor or inverse values, counting from 1, as
MiniZinc's globals do. Nothing else in jcsp counts from 1: a constraint's `List` is read with
`List.get`, XCSP3's `startIndex` defaults to 0, and Choco's `element` offset defaults to 0.

The parser bridged the gap with `Xcsp3CallbackHandler#shiftVariable`: for every index variable of a
0-based `element`, `channel` or `circuit` it created a copy `x$shift1`, linked by
`x + 1 == x$shift1`, and posted the constraint on the copy. That is nearly every such constraint in
practice, so a parsed model was not the instance's model: `TSPTW-n020w080-1` grew from 127 variables
and 150 constraints to 148 and 171. Each copy is one more variable for search to rank, and one more
forced assignment and constraint check per node.

The copy also changed what dom/wdeg sees. The weight an element constraint earns goes to the copy's
weighted degree, not the original's. Search branches on a copy when it ties with its original, but
the copies carry the element constraints' weight between them, while the original is ranked by its
other constraints.

## Decision

All five constraints count from 0: `index == 0` selects the first entry, a successor value is the
next node's position in the list, and `f[i] == j ↔ invf[j] == i`. The parser shifts only an index
whose instance declares a non-zero `startIndex`, so a parsed model is the instance's.

This changes what existing models mean without breaking their compilation, so it is a major
version, and `docs/upgrading.md` lists each constraint.

## Rejected alternatives

- **A `startIndex` field on each constraint, defaulting to 1.** Compatible with 7.x models, and the
  parser could pass any `startIndex` without a copy. It keeps the one convention jcsp does not
  otherwise use as the default, and adds an offset to every index read in five propagators to
  serve a non-zero `startIndex`, which is rare; the copy stays for that case.

## Consequences

Propagation is unchanged: with the element constraints posted on copies `y[i] = x[i]` written into
the instance, the 0-based build reproduces 7.x's `TSPTW` runs exactly (the same backtracks,
restarts and nogoods on seeds 1-3), and under a fixed variable order the models with and without
copies explore the same tree.

Search is not, and `TSPTW-n020w080-1` loses its proof. `Xcsp3CompetitionRunner`, 60s, seeds 1-3:

| | Proof of 329 | Backtracks |
|---|---|---|
| 7.x, element constraints on `x$shift1` | 22.5s / 16.1s / 21.4s | 163k / 114k / 166k |
| 0-based, on `x` | none in 60s | 613k / 573k / 573k |
| 0-based, element constraints left out of dom/wdeg | 31.3s / 24.9s / 39.9s | 165k / 116k / 224k |

The large neighbourhood search and the cutset are not the cause: with neighbourhoods off 7.x still
proves the optimum and the 0-based build still does not, and no cutset is small enough on this
instance, so both run plain dom/wdeg. What changed is that the element constraints now count towards
`x`'s weighted degree. dom/wdeg credits a failure to every active constraint on the decision
variable, and every other variable of `x[i]`'s three element constraints is determined by `x`, so a
failure at `x[i]` raises `x[i]` alone, and the ranking settles on whichever `x` keeps failing. That
reading is inferred, not separately measured.

Of the other six benchmark instances with `element` or `channel`, none changes its answer;
`KMedian-aux-pmed04`'s 60s objectives improve and `CoveringArray-3-06-2-12` is slower on one seed of
three.

The loss is accepted for the conventional numbering and a model that matches the instance. It bears
on how dom/wdeg credits a failure rather than on this decision:
[ADR-0078](0078-credit-the-constraint-that-failed.md) rejected crediting the constraint that failed on
measurements taken while every element constraint's credit went to a copy, and that rule proves
`TSPTW` again. [ADR-0094](0094-credit-both-the-decision-and-the-constraint-that-failed.md) made
crediting both the default.
