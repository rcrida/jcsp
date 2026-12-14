# 0090. Unary constraints are applied once, before search

**Status**: Accepted

## Context

Both solver chains start with `NodeConsistency`, which applies each top-level unary constraint to its
variable's domain. `FixpointPropagation.PROPAGATORS` also registered the four propagating unary
types (`UnaryComparatorConstraint`, `UnaryInSetConstraint`, `SquareConstraint`,
`SetMembershipConstraint`), so every search node woke each of them again whenever its variable
changed. A wake-up probe on the 6.6.0 profile set counted these calls:

| Instance | Unary propagator calls | Calls that pruned |
|---|---|---|
| BlockedQueens-50-1642398261 | 153,812,521 | 0 |
| Coloring-csp-lei450-15a | 22,468 | 0 |
| five others | 2–132 each | 0 |

None ever pruned, and that follows from how the solver works. Once a unary constraint has been
applied, every value left in its variable's domain satisfies it. Every problem the solve goes on to
see descends from that root and only narrows it: search nodes, components, neighbourhoods and
restarts. So the constraint holds for every domain it can meet.

Two gaps stood in the way of relying on that:

- `NodeConsistency` skipped every non-discrete domain. A unary constraint on an `IntervalDomain` or
  `SetIntervalDomain` variable was only ever applied by the search-time fixpoint.
- On a continuous `IntervalDomain`, one pass can't always narrow the domain to exactly the
  constraint's solutions. An interval keeps the boundary of `x < c`, and it can't leave out a
  single value (`x ≠ c`) or a middle band (`x² ≥ b`). Bisection can later narrow such a domain to
  where the constraint prunes or fails, so those constraints aren't entailed.

## Decision

- **`NodeConsistency` applies every unary constraint.** A discrete domain is still revised value by
  value. Any other domain is narrowed by the constraint's own `Propagatable#propagate`, when it has
  one. A unary constraint that can't propagate (`UnaryPredicateConstraint`) on a non-discrete domain
  is left to the satisfaction checks, as before.
- **Search-time propagation leaves out what `NodeConsistency` entailed.**
  `NodeConsistency.entailsUnaryConstraintsOver(declared)` returns true for every domain kind except
  a continuous `BoundedDomain`. The decision uses the variable's *declared* domain
  (`getDeclaredDomains`), so it is fixed for the whole solve.
  - `FixpointConsistency` drops those constraints when it builds its filtered list. They never enter
    its incidence index, so the worklist never wakes them. The ordinary wake-up path doesn't need a
    second mechanism.
  - Unary constraints over continuous variables stay in and are propagated as before.
- **The constraints stay in the problem.** Only propagation changes. `Assignment#isConsistentAmong`,
  which search runs over the constraints touching each assigned variable, still checks them. A
  caller that skips `NodeConsistency` therefore loses only the pruning, never correctness.

Measured with 3 interleaved runs per side, seed 20260830, against `8ab15cad`. Node counts were
identical on all three:

| Instance | Before | After |
|---|---|---|
| BlockedQueens-50-1642398261 | 19.27s | 17.30s (−10%) |
| Coloring-csp-lei450-15a | 7.88s | 7.84s |
| PegSolitaireTable-english-1-4-0-mini | 17.31s | 16.91s (within noise) |

- **The filter is unconditional.** `FixpointConsistency` applies it to every unary type, and
  documents that it assumes `NodeConsistency` ran first. Every chain in main code already does so:
  both `Solver` chains, and `LocalSolver`'s preprocessors. A caller that breaks the assumption, such
  as a solver built directly on `FixpointPropagation.FULL`, loses unary pruning but not correctness
  (see above).

## Entailed unary constraints and entailment in general

Leaving out a propagator that can no longer prune isn't specific to unary constraints. Choco, for
example, makes any propagator *passive* once it is entailed at a search node, and active again on
backtrack. The question is whether the unary case should be handled the same way as every other
propagator, by deciding entailment at each node, rather than by a static filter. For now, it should
not:

1. **Unary entailment is permanent; general entailment isn't.**
   - A unary constraint entailed at the root stays entailed for the whole solve, so nothing has to
     be undone.
   - `x < y` entailed at one node can be live again after backtracking. A general mechanism would
     need per-node state that reverts on backtrack. In jcsp that is a set of passive bits carried in
     `PropagatorStates` and copied with each node's domains (ADR-0085). That per-node cost is paid
     on every node.
2. **Deciding unary entailment costs nothing at search time.** It depends only on the declared
   domain's kind, and is settled once per filtered list.
   - A general mechanism has to test entailment after propagation, on every call.
   - Only four types implement `Propagatable#isNecessarilySatisfied`
     (`BinaryComparatorConstraint`, `BinaryNotEqualsConstraint`, `SetMembershipConstraint`,
     `AndConstraint`), and only reification calls it. Every other type would need its own test
     before it could ever be made passive.
3. **Only the unary case has evidence.** The wake-up probe sorted wake-ups by the kind of domain
   change (none, interior only, wrong bound direction, relevant bound), not by entailment. So how
   often a non-unary constraint is woken after it is entailed hasn't been measured.

General passivation is therefore a separate decision. It would start from that measurement: count
the wake-ups of constraints whose `isNecessarilySatisfied` already holds. If it is adopted, a unary
constraint would become passive at the root and stay so, because states are inherited. That
mechanism would cover this case, and the static filter could then be removed.

## Rejected alternatives

- **Removing the unary types from `PROPAGATORS` altogether.** This would stop propagating unary
  constraints over continuous variables, which one pass doesn't entail. They could then fail only
  at a satisfaction check, after bisection had gone on regardless.
- **An opt-in filter.** A second factory, `FixpointConsistency.afterNodeConsistency(Type.class)`,
  was used only by the `PROPAGATORS` entries. `of` kept propagating every unary constraint, for
  callers that never run `NodeConsistency`, but no caller in main code is one. The cost was a second
  factory, plus a flag in the filter cache's key that every type carried.
- **Testing `isNecessarilySatisfied` on each wake-up.** This still pays for the wake-up and a call
  every time, to rediscover a fact that is fixed before search starts.
- **Leaving `NodeConsistency` discrete-only.** Unary constraints on set and continuous variables
  would then be applied only at search time. The filter couldn't leave out the set ones, because
  nothing would have applied them first.
