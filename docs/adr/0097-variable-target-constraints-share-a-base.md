# 0097. Variable-target constraints share a base

**Status**: Accepted

## Context

Nine constraints compare some terms with a variable target, `terms <op> target`:
`LinearVariableConstraint`, `SumVariableConstraint`, `MaxVariableConstraint`,
`MinVariableConstraint`, `ProductVariableConstraint`, `LinearBooleanVariableConstraint` and
`AbsoluteDifferenceVariableConstraint`; `CountVariableConstraint` and `AmongVariableConstraint`
compare a count of them. Each extended `NaryConstraint` directly, since
`UniformNaryConstraint#isSatisfiedBy` is final, and each repeated the same parts: a target, an
operator, and an `of()` that assembled the scope from the terms and the target.

Propagation indexes its terms, so four of them derived a list of their terms when they were built,
and Count an index of its counted variables, each through its own `BuilderImpl.build()`
([ADR-0096](0096-a-constraint-derives-what-it-needs-when-it-is-built.md)). Three others did not, and `ProductVariableConstraint` and `LinearBooleanVariableConstraint`
copied their terms into a new list on every call; LinearBoolean also unboxed every coefficient from
its map on every call.

## Decision

`VariableTargetConstraint<T, N>` holds the target, the operator and the terms. `T` is the terms'
value type, `N` the target's, which differ only for `LinearBooleanVariableConstraint`.

- Its builder's `target(...)` sets the target and adds it to the scope.
- Its protected `terms(Collection)` sets the terms, in their order, and adds them to the scope. A
  subclass's builder calls it from the setter of the typed field it keeps its terms in, such as
  `summedVariables` or `coefficients`; `AbsoluteDifferenceVariableConstraint` calls it once both
  `left` and `right` are set. A builder therefore builds one constraint, as `of()` uses it.
- An array a subclass derives from its own field is set in the same setter, through a private
  setter the builder declares so that Lombok generates no public one: Linear's and LinearBoolean's
  coefficients as doubles. One derived from the terms alone, such as Sum's all-ones coefficients or
  Count's index, is a field initialiser.
- The terms are excluded from `equals` and `hashCode`; the typed field they come from is not.

The terms are not the scope less the target. The scope orders the target by its index among the
terms, keeps a target that is also a term once, as in `max(x, y) = x`, and is untyped.

## Rejected alternatives

- **Dropping `final` from `UniformNaryConstraint#isSatisfiedBy`.** It offers these classes nothing
  else: it hands the values over as an unordered collection, and LinearBoolean's terms and target
  have different types.
- **A hand-written builder constructor, `buildMethodName` with a final `build()`, or a hand-declared
  `construct()`.** On a generic `@SuperBuilder` class Lombok 1.18 generates each of these anyway, and
  the duplicate does not compile. It honours a hand-written setter, which is why the scope and the
  derived fields are set there.
- **`NValueConstraint` on the base.** Its count variable always equals the number of distinct
  values, so it has no operator to hold, and it would carry one that is always `EQ`.

## Consequences

- No class of this shape can leave its terms underived, and the five `BuilderImpl`s are gone.
- At fixed node counts, every search followed the same path as before. NonTransitiveDice-15-15-4,
  where `LinearBooleanVariableConstraint` dominates, went from 7.3–7.4s to 7.0s in each of three
  runs. Hadamard-21 (`ProductVariableConstraint`), GeneralizedMKP, KMedian, EchelonStock2,
  LinearArrangement, TSPTW and Slant-07 were unchanged within noise, as were ItemsetMining-k1-anneal
  and Slant-07 once Count and Among joined.
