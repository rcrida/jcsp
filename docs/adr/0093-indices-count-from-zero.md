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
practice. The copy cost more than a variable:

- **dom/wdeg never saw the constraint.** Propagation fixes the copy whenever the original is fixed,
  so search never branches on it. The weight a failing element constraint earns goes to the copy's
  weighted degree, which never reaches the original's, so the heuristic chose decision variables as
  though the element constraints were not there.
- **Every node assigned it.** A propagation-fixed copy is one more forced assignment, and one more
  constraint check, per index variable per node.

`TSPTW-n020w080-1` showed the first effect. Refuting `cost <= 328` (the optimum is 329) with
restarts off:

| | Choco 6.0.1 fails | jcsp backtracks |
|---|---|---|
| Fixed order x[1], x[2], … | 409k | 320k |
| dom/wdeg | 127k | over 880k, unproved at 90s |

With any fixed order jcsp's tree is smaller than Choco's, so its propagation is not the gap. A
dom/wdeg written from scratch over the same model reached 1.04M backtracks. Treating `x$shift1` as
`x` and crediting the constraint that failed, as Choco does, brought it to 150k. Crediting the
failing constraint alone gave 808k. (jcsp's `nodesExplored` counts every forced assignment as a
node, so it is not comparable with Choco's nodes; backtracks are comparable with Choco's fails.)

## Decision

All five constraints count from 0: `index == 0` selects the first entry, a successor value is the
next node's position in the list, and `f[i] == j ↔ invf[j] == i`. The parser shifts only an index
whose instance declares a non-zero `startIndex`.

This changes what existing models mean without breaking their compilation, so it is a major
version, and `docs/upgrading.md` lists each constraint.

## Rejected alternatives

- **A `startIndex` field on each constraint, defaulting to 1.** Compatible with 7.x models, and the
  parser could pass any `startIndex` without a copy. It keeps the one convention jcsp does not
  otherwise use as the default, and adds an offset to every index read in five propagators to
  serve a non-zero `startIndex`, which is rare; the copy stays for that case.
- **Make dom/wdeg see through offset copies.** Aliasing `x$shift1` to `x` in the selector fixes
  the weighting, but not the extra forced assignment per node, and leaves a model-level artefact for
  each heuristic to know about.

## Consequences

Crediting the constraint that failed is worth measuring again:
[ADR-0078](0078-credit-the-constraint-that-failed.md) rejected it on measurements taken while every
element constraint's credit went to a copy no heuristic branches on, and on `TSPTW` the two changes
are only worth having together.
