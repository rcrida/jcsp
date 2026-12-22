# 0095. Inverse runs a matching over its permutation

**Status**: Accepted

## Context

`InverseConstraint` (`f[i] == j ↔ invf[j] == i`) propagated by two channelling passes, which keep
`j ∈ dom(f[i])` exactly when `i ∈ dom(invf[j])`. That is arc consistency on the channelling, not
generalised arc consistency: it misses every Hall set. With `f0, f1 ∈ {0, 1}` and `f2 ∈ {0, 1, 2}`,
`f2` must be 2, but channelling keeps 0 and 1 in it while `invf[0]` and `invf[1]` still hold 2.

Every solution makes `f` a permutation. A model that posts no `allDifferent` of its own on either
array, as XCSP3's `Blackhole` does with its `channel`, got no Hall reasoning anywhere.

## Decision

`propagate` runs a third pass: an `AllDiffConstraint` over `f`, built once per constraint, applies
Régin's matching to the channelled domains, and the first channelling pass mirrors what it removes
into `invf`. One matching serves both arrays, since `f[i] == j` and `invf[j] == i` are one pair.
A failure of this pass is explained by the `AllDiffConstraint`'s Hall set alone, which is sound
because every solution of the inverse is one of the permutation's.

Over two arrays that share no variable this is GAC. Over one list (XCSP3's one-array `channel`, an
involution) it is sound but not exact: a matching over `f` cannot tell an involution from any
permutation, and exact filtering there needs a matching in a general graph. `isIdempotent()` keeps
its condition: in the one-list case the channelled graph is symmetric, so a pair is in some perfect
matching exactly when its mirror is, and mirroring removes nothing more.
`InverseConstraintTest` checks both against brute force on random domains.

## Rejected alternatives

**Leaving the Hall reasoning to a model's own `allDifferent`.** It is what the channelling relied
on, but a model need not post one, and `Blackhole-04-3-00` doesn't.

**Following ADR-0074, which rejected the same matching for `CircuitConstraint`.** There it ran
after cheap passes that already did most of the work, on models whose difficulty lay elsewhere, and
it rebuilt its matching from scratch on every call. `AllDiffConstraint` now starts from its last
matching, kept in its state ([ADR-0085](0085-incremental-propagator-state-is-handed-over-with-the-domains.md)),
which `InverseConstraint` keeps as its own; and here the pass is the only Hall reasoning the model has.

## Consequences

Measured against the build before, fixed seed:

| model | nodes before | after | time before | after |
|---|---|---|---|---|
| dual n-queens, every solution, n=8 | 20,092 | 1,549 | 0.34s | 0.10s |
| the same, n=10 | 943,439 | 18,042 | 3.86s | 0.32s |
| `Blackhole-04-3-00` | 1,241 | 32 | 0.19s | 0.14s |
| `MisteryShopper-5-10-3-6-0_c24` (UNSAT) | 1,466 | 1,466 | 0.91s | 0.91s |

Dual n-queens ties a row view to a column view by `inverse` alone, with pairwise diagonal
constraints. Where a model also posts `allDifferent` on both views the matching is redundant: node
counts are unchanged and solving every 12-queens solution took 2.54s against 2.40s.

A future constraint that implies a permutation without propagating one can reuse the same pass.
