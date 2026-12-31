# 0098. An entailable body answers Reified in one reading

**Status**: Accepted

## Context

With its indicator open, `ReifiedConstraint#propagate` asks up to four questions of its body, in
turn:
- whether every body variable is fixed;
- the body's `isNecessarilySatisfied`;
- its `isNecessarilyViolated`;
- its negation's `isNecessarilyViolated`.

Each reads the body's domains again, and most calls end with none of them deciding anything. On
`TestScheduling-t100m20r10-1`, Reified held 55% of the profile's samples. Its bodies are
`BinaryOffsetConstraint`s, whose violation checks each read both sides' bounds. Domain lookups
dominated: `DomainOverlay.get` walks a chain of overlays. On `NonTransitiveDice-15-15-4`, Reified
held 37%. Its `BinaryComparatorConstraint` bodies inherited `isNecessarilyViolated` from
`Propagatable`, which runs `propagate` and builds the narrowed domains it then discards.

For an ordering between two numeric variables, both sides' bounds decide everything at once: the
comparison holds for every pair, for none, or for some pairs and not others. In the last case
nothing more is to be learned, so Reified can stop.

## Decision

`Entailable extends Propagatable` adds `entailment(domains)`, which answers one of four values:
- `SATISFIED`: every assignment from the domains satisfies the constraint;
- `VIOLATED`: `propagate` would report the domains infeasible;
- `OPEN`: some assignment satisfies it and another violates it, proven;
- `UNDECIDED`: none of these is established.

`Entailable` derives `isNecessarilySatisfied` and `isNecessarilyViolated` from it, the latter
falling back to `propagate` only when `UNDECIDED`. So a constraint states its reasoning once, and
`AndConstraint` and `ImplicationConstraint`, which call those two methods, use it unchanged.

`ReifiedConstraint` asks an `Entailable` body first. `SATISFIED` and `VIOLATED` fix the indicator,
`OPEN` ends the call with no change, and `UNDECIDED` continues with the checks above. Any other
body meets those checks in their former order, so its behaviour and cost are unchanged.

Two constraints implement it, from their bounds:
- `BinaryOffsetConstraint`, for integral values under an ordering operator. Its separate
  `isNecessarilyViolated` is gone, since `entailment` covers it.
- `BinaryComparatorConstraint`, for numeric values under an ordering operator, intervals included.
  Its `isNecessarilySatisfied` became `entailment`.

Equality is `UNDECIDED` in both unless both sides are one and the same value. Bounds cannot decide
it, since a gap inside a domain can leave overlapping bounds with no common value. So is `NEQ`, a
fractional offset, and a non-numeric pair.

`EntailableTest` checks each implementation on random domains: each answer against enumeration of
every assignment (or, over intervals, its four pairs of extremes), and both derived checks against
enumeration and `propagate`.

## Rejected alternatives

- **A default `entailment` on `Propagatable`**, composed from the two existing checks, as first
  prototyped. Every body would then go through `entailment`, so Reified could not keep the former
  order for bodies that only have the defaults. Putting the entailment call first would run a full
  `propagate` for a fixed body, where `isSatisfiedBy` used to decide it. Keeping the fixed-body check
  first would need Reified to know whether `entailment` was overridden. A type says that directly.
- **`Entailable` exact by contract**, with no `UNDECIDED`. `BinaryOffsetConstraint` is exact from its
  bounds only under an ordering operator over integral values, so it would have to split by
  operator, or give up the interface for its equalities. `UNDECIDED` costs one value and lets an
  implementation decide exactly where it can.
- **Caching whether the body is `Entailable` in a field derived at build time.** An `instanceof`
  per call costs as little as the `Propagatable` test already there.

## Consequences

Measured at fixed node counts, three runs per build against 55dbebc8. Each run searched the same
path as before:

| Instance | Nodes | Before | After |
|---|---:|---:|---:|
| `TestScheduling-t100m20r10-1` | 60k | 12.2–12.9s | 9.5–9.7s (−22%) |
| `TestScheduling-t050m20r05-1` | 60k | 5.5–5.9s | 4.7–4.9s (−15%) |
| `NonTransitiveDice-15-15-4` | 2M | 6.8–7.0s | 5.6–5.7s (−18%) |
| `Slant-07` | 300k | 39.3–39.5s | 38.7–40.7s |

Slant's Reified time is in bodies that do not implement it.

- `BinaryOffsetConstraint` now also reports itself necessarily satisfied, from its bounds, to
  `AndConstraint` and `ImplicationConstraint`. Before, it reported only infeasibility. That can
  only prune sooner. None of the benchmark instances uses it there.
- A new `Entailable` must be added to `EntailableTest`.
- `AbsoluteDifferenceConstraint` implements it too. Its bounds cannot decide it: `propagate` forward
  checks a fixed side value by value, and a gap inside a domain can leave overlapping bounds with no
  satisfying pair. So it answers only `OPEN`, when actual pairs of values near its bounds show both
  outcomes, and otherwise `UNDECIDED`. Against 6b60b7bf, same paths:

  | Instance | Nodes | Before | After |
  |---|---:|---:|---:|
  | `Slant-03` | 305k | 3.9–4.0s | 3.6–3.7s (−9%) |
  | `Slant-04` | 300k | 42.3–42.8s | 35.1–36.0s (−16%) |
  | `Slant-07` | 300k | 39.3–39.7s | 33.8–36.6s (−10%) |

- `BinaryEqualsConstraint` and `BinaryNotEqualsConstraint` implement it exactly: whether the two
  domains share a value, and whether both are the same single value. Before, Reified over `x ≠ y`
  learned "not violated" from `BinaryEqualsConstraint.propagate`, which builds two `HashSet`s.
  `BinaryNotEqualsConstraint` is now also necessarily satisfied once its domains are disjoint,
  rather than only once a side is a single value the other lacks. `ReifiedConstraint` and
  `AndConstraint` already reached that answer through the negation's check. Summed over seeds 1–5,
  same paths:

  | Instance | Before | After |
  |---|---:|---:|
  | `WordDesign1-words-025` | 4.0–4.1s | 2.9–3.1s (−26%) |
  | `Hamming-30-15-07-12` | 4.1–4.2s | 2.9s (−30%) |

- `NaryTuplesConstraint` implements it exactly. Its tuples are distinct, so the domains satisfy it
  everywhere when every combination of their values is a live tuple: certain when the live tuples
  number the domains' product, impossible when none is live, otherwise open. A product larger than
  the table needs only whether any tuple is live. A table has no negation, so before this a
  reified table never forced its indicator true, and with the indicator false it failed only once
  every body variable was assigned. `ReifiedConstraint` now fails a false indicator as soon as an
  `Entailable` body without a negation is `SATISFIED`. Random dives below the root of
  `EchelonStock2-A10` had found 11% of reified-table checks with a value no tuple supports, and 136
  false indicators over bodies that had to hold. The three-seed benchmark against 84480855 is
  unchanged: 82, 83 and 85 solved under both, time ×0.99, and the unproven objectives equal or
  better. No instance there was limited by it.
- `UnaryComparatorConstraint` is left out. A reified unary body never reached its violation check
  on the benchmark; on Slant its calls come from `AndConstraint` conjuncts, under 2% of the time.
