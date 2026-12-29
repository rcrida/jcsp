# Architecture Decision Records

This directory records architecturally significant decisions for jcsp: ones that affect
cross-cutting structure, are hard to reverse, or were chosen over a real rejected alternative that
a future maintainer would otherwise have to rediscover (or re-litigate) from scratch.

## When to write one

Write a new ADR when a decision is:
- **Architecturally significant** — it affects structure that spans multiple classes/packages, a
  public API shape, or a dependency between subsystems.
- **Hard to reverse** — undoing it later means more than a local edit.
- **Contested or non-obvious** — a real alternative was considered and rejected for a specific
  reason, not just "the first thing that worked."

Don't write one for anything a class's own Javadoc already fully explains (mechanical
per-class/per-method behavior, why a specific algorithm cites the variables it does), or for a
decision that's cheap to revisit later. See the root `CLAUDE.md`'s documentation policy for the
full three-way split between Javadoc, `CLAUDE.md`, and this directory.

## Format

Each ADR is `NNNN-title-in-kebab-case.md`, numbered sequentially, using this template:

```markdown
# NNNN. Title

**Status**: Accepted | Proposed | Rejected | Superseded by NNNN

## Context

What problem or constraint forced a decision here.

## Decision

What was actually decided.

## Rejected alternatives

What else was considered (or tried and reverted) and why it lost.

## Consequences

What this decision makes easy, what it makes hard, and what it obligates future changes to do.
```

Add the new ADR to the Index below in the same commit that adds the file — the index is the only
place the set is discoverable as a whole, and it has silently fallen several ADRs behind before.

**Rejected** is for an approach that was actually built and reverted, not one dismissed on paper
(that belongs in the winning ADR's Rejected alternatives section). Such an ADR is worth writing
precisely because the code is gone: without it the next person re-derives the same idea from the
same reasoning and re-does the work to find out it doesn't pay.

An ADR is a record of a decision at the time it was made — later changes that revise the decision
get a new ADR that marks the old one **Superseded by NNNN**, rather than rewriting history in
place. A decision whose implementation later evolved without actually changing the decision itself
(e.g. a performance fix within the same design) can be noted in that same ADR's Consequences
section instead.

## Index

| # | Title | Status |
|---|-------|--------|
| [0001](0001-two-chain-decorator-solver-architecture.md) | Two-chain decorator-based solver architecture | Accepted |
| [0002](0002-nogood-learning-as-first-class-constraints.md) | Nogood learning as first-class propagatable constraints | Accepted |
| [0003](0003-race-competing-strategies-over-predictive-routing.md) | Race competing strategies instead of predictive routing | Accepted |
| [0004](0004-set-cp-as-a-parallel-stack.md) | Set-CP support as a parallel domain/constraint/solver stack | Accepted |
| [0005](0005-config-object-for-solver-configuration.md) | Config-object pattern for solver configuration | Accepted |
| [0006](0006-whitelist-based-domain-constraint-compatibility.md) | Whitelist-based domain/constraint compatibility validation | Accepted |
| [0007](0007-record-based-domain-object-model.md) | Record-based domain object model | Accepted |
| [0008](0008-decomposition-completeness-flag.md) | Decomposition-completeness flag for binary decompositions | Accepted |
| [0009](0009-joint-continuous-discrete-optimization.md) | Joint continuous/discrete optimization (LP relaxation) | Proposed |
| [0010](0010-push-listener-for-solve-progress.md) | Push-listener mechanism for solve progress | Accepted |
| [0011](0011-cancellation-token-for-main-chain-search.md) | Cancellation token for main-chain search | Accepted |
| [0012](0012-per-csp-propagator-filtering.md) | Per-CSP propagator filtering for the fixpoint loop | Accepted |
| [0013](0013-in-tree-jmh-benchmarks.md) | In-tree JMH benchmarks, not a separate module | Accepted |
| [0014](0014-xcsp3-parser-via-callback-library.md) | XCSP3 instance parsing via a callback-driven library, not a hand-rolled parser | Accepted |
| [0015](0015-seeded-restart-tie-breaking-random-by-default.md) | Seeded per-restart tie-breaking, random by default | Accepted |
| [0016](0016-flow-based-gac-for-global-cardinality-constraint.md) | Flow-based GAC for GlobalCardinalityConstraint | Accepted |
| [0017](0017-range-based-gac-for-global-cardinality-constraint.md) | Range-based GAC for GlobalCardinalityConstraint | Accepted |
| [0018](0018-disjunctive-edge-finding-propagator.md) | Disjunctive edge-finding propagator | Accepted |
| [0019](0019-fixpointconsistency-per-object-dirty-tracking.md) | Per-object dirty tracking in FixpointConsistency | Accepted |
| [0020](0020-assignment-relaxation-for-gcc-linked-tables.md) | Assignment-style LP relaxation for GlobalCardinalityConstraint-linked tables | Implemented |
| [0021](0021-bitset-indexed-gac-for-table-constraints.md) | Bitset-indexed GAC for NaryTuplesConstraint | Implemented |
| [0022](0022-bitset-and-residue-arc-consistency-ac3bitrm.md) | Bitset+residue arc consistency (AC3bit+rm) | Accepted |
| [0023](0023-subset-sum-gac-for-linear-equality-constraints.md) | Subset-sum GAC for linear equality constraints | Accepted |
| [0024](0024-propagator-worklist.md) | Propagator worklist instead of a round-robin fixpoint | Superseded by 0091 |
| [0025](0025-lp-model-reuse-across-search-nodes.md) | Reuse the LP model across search nodes by copying, not mutating | Accepted |
| [0026](0026-solution-guided-phase-saving.md) | Solution-guided phase saving, recorded from the deepest path only | Accepted |
| [0027](0027-xcsp3-circuit-is-a-sub-circuit.md) | XCSP3's `circuit` is a sub-circuit, not a Hamiltonian circuit | Accepted |
| [0028](0028-restart-on-solution-rejected-for-branch-and-bound.md) | Restart-on-solution for branch-and-bound, built and rejected | Rejected |
| [0029](0029-objective-cut-as-a-propagated-constraint.md) | Apply the incumbent as a propagated constraint, not only as a branch cut | Accepted |
| [0030](0030-nogood-learning-is-not-cdcl.md) | Nogood learning is not CDCL, and the gap explains why it does not pay | Accepted |
| [0031](0031-domain-overlays-instead-of-whole-map-copies.md) | Overlay the narrowings instead of copying the whole domain map; views and a div/mod propagator both target the wrong cost | Accepted |
| [0032](0032-adaptive-weight-reset-on-stagnant-restarts.md) | Reset dom/wdeg weights after 32 restarts without progress, so restarts stop being variations on one doomed ordering | Accepted |
| [0033](0033-search-space-metrics-that-mean-something.md) | Replace the one-node search-space snapshot with a stable root figure and a depth-first progress estimate | Accepted |
| [0034](0034-tabulating-small-scope-intension-constraints.md) | Compile small-scope intension constraints into GAC tables instead of reified decompositions | Accepted |
| [0035](0035-signed-interval-and-coverage-product-propagation.md) | Signed interval arithmetic plus EQ coverage for product constraints, instead of giving up on any non-positive factor | Accepted |
| [0036](0036-joint-bounds-for-redundant-cumulative-capacity.md) | Derive a 2D noOverlap's redundant cumulative capacity from the instance's joint strip bounds, after parsing | Accepted |
| [0037](0037-energetic-reasoning-for-cumulative-constraints.md) | Energetic reasoning for cumulative constraints, where timetabling has no compulsory part to work from | Accepted |
| [0038](0038-injectable-variable-selector-factory.md) | Inject the satisfaction chain's variable ordering as a factory, on its own interface | Accepted |
| [0039](0039-discard-the-phase-memory-on-stagnation.md) | Discard the remembered path, not just the weights, when restarts stop making progress | Accepted |
| [0040](0040-array-backed-domain-value-sets.md) | Hold a domain's values as an array plus the membership set traversal never touches, not an unmodifiable LinkedHashSet | Accepted |
| [0041](0041-reuse-the-satisfaction-search-for-the-first-solution.md) | Reuse the satisfaction chain's search to find branch-and-bound's first solution, rather than reimplementing restarts inside it | Accepted |
| [0042](0042-tree-decomposition-cost-control.md) | Make tree decomposition's clique enumeration interruptible, decided before it is paid for, and capped for time rather than memory | Accepted |
| [0043](0043-inconclusive-is-not-unsatisfiable.md) | Reserve an empty `getSolution()` for a proven refutation, and throw from every path that stopped early | Accepted |
| [0044](0044-bounded-probes-for-the-starting-incumbent.md) | Tighten branch-and-bound's starting incumbent by asking a feasibility search bounded questions, behind an `IncumbentSeeder` | Accepted |
| [0045](0045-cheap-arc-prechecks-over-excluding-types-from-ac3.md) | Let a binary constraint decline an arc revision it knows cannot prune, rather than excluding its type from AC3 | Accepted |
| [0046](0046-adaptive-lp-gate-keyed-on-cut-rate.md) | Back the per-node LP bound off after a streak of solves that failed to cut, keyed on cut rate rather than frequency | Accepted |
| [0047](0047-declare-caller-narrowed-domains-to-the-inference.md) | Declare caller-narrowed domains to the inference, rather than leaving them to wake nothing | Accepted |
| [0048](0048-a-bound-conditional-nogood-lives-for-one-search.md) | A bound-conditional nogood lives for one search | Accepted |
| [0049](0049-layer-the-objective-bound-into-the-fixpoint.md) | Layer the objective bound into the fixpoint, instead of narrowing with it outside | Superseded by 0050 |
| [0050](0050-the-objective-cut-is-an-ordinary-constraint.md) | The objective cut is an ordinary constraint, not a layer on the problem | Accepted |
| [0051](0051-fail-driven-restarts-for-branch-and-bound.md) | Restart branch-and-bound on a geometric fail-driven schedule whose growing cutoff keeps a drained stream a proof | Accepted |
| [0052](0052-assign-propagation-forced-variables-in-one-step.md) | Assign variables propagation has already forced to one value in a single step, instead of a search node each | Accepted |
| [0053](0053-a-decomposed-refutation-is-final.md) | A decomposed refutation is final, and the decomposition declines as soon as it is too wide | Accepted |
| [0054](0054-restart-schedule-is-a-choice-between-diversifying-and-refuting.md) | The restart schedule trades diversification against refutation, so the default stays Luby and the alternative is opt-in | Accepted |
| [0055](0055-parity-tables-are-reasoned-about-jointly-as-a-gf2-system.md) | Parity tables are reasoned about jointly, as a linear system over GF(2) | Accepted |
| [0056](0056-pigeonholes-are-counted-as-an-all-different-over-hole-choices.md) | Pigeonholes are counted as an all-different over hole choices | Accepted |
| [0057](0057-restart-nogoods-adaptively-kept-by-the-hits-they-score.md) | A restart remembers the branches it refuted, and the search keeps doing so only while that pays | Accepted |
| [0058](0058-narrow-numeric-domains-without-rehashing.md) | Narrow numeric domains without rehashing | Accepted |
| [0059](0059-binary-equality-systems-are-solved-jointly-by-lattice-reduction.md) | Systems of binary linear equalities are solved jointly, by lattice reduction | Accepted |
| [0060](0060-problem-scoped-indexed-variables.md) | Variables are issued by their problem and carry a dense index | Accepted |
| [0061](0061-branch-and-bound-remembers-its-deepest-path.md) | Branch-and-bound remembers its deepest path until it has a solution of its own | Accepted |
| [0062](0062-lex-chains-are-opt-in.md) | Lex chains are an opt-in constraint; the parser keeps emitting pairs | Accepted |
| [0063](0063-value-order-is-a-setting-not-a-default.md) | Value order is a setting, not a new default | Accepted |
| [0064](0064-lex-propagators-run-among-the-cheap-bound-propagators.md) | Lex propagators run among the cheap bound propagators | Accepted |
| [0065](0065-large-neighbourhood-search-is-an-opt-in-wrapper-around-branch-and-bound.md) | Large neighbourhood search is an opt-in wrapper around branch-and-bound | Accepted; default superseded by [0082](0082-large-neighbourhood-search-is-on-by-default.md) |
| [0066](0066-branch-on-a-small-cycle-cutset-first.md) | Branch on a small cycle cutset first | Accepted |
| [0067](0067-unrecognized-wide-intensions-fail-parsing.md) | An unrecognized intension over three or more variables fails parsing | Accepted |
| [0068](0068-a-range-narrowed-by-its-bounds-shares-its-parents-array.md) | A range narrowed by its bounds shares its parent's array | Superseded by 0070 |
| [0069](0069-intrangedomain-is-only-a-factory.md) | `IntRangeDomain` is only a factory | Accepted |
| [0070](0070-an-ascending-domain-narrowed-by-its-bounds-shares-its-parents-array.md) | An ascending domain narrowed by its bounds shares its parent's array | Accepted |
| [0071](0071-intrangedomain-of-shares-a-range-through-a-weak-global-cache.md) | `IntRangeDomain.of` shares a range through a weak global cache | Accepted |
| [0072](0072-one-unheld-value-per-node-when-values-are-interchangeable.md) | One unheld value per node when values are interchangeable | Accepted |
| [0073](0073-break-the-first-runs-ties-by-degree.md) | Break the first run's ties by degree | Accepted |
| [0074](0074-a-constraint-that-propagates-its-own-decomposition-gives-ac3-no-arcs.md) | A constraint that propagates its own decomposition gives AC3 no arcs | Accepted |
| [0075](0075-an-or-without-indicators.md) | An `or` without indicators | Rejected |
| [0076](0076-a-scheduling-search-policy-measured-against-choco.md) | A scheduling search policy, measured against Choco | Proposed |
| [0077](0077-choose-the-variable-heuristic-per-instance-at-restarts.md) | Choose the variable heuristic per instance, at restarts | Rejected |
| [0078](0078-credit-the-constraint-that-failed.md) | Credit the constraint that failed | Superseded by 0094 |
| [0079](0079-packages-are-layered-and-acyclic.md) | Packages are layered and acyclic | Accepted |
| [0080](0080-constraints-ac3-never-sees-do-their-own-forward-checking.md) | Constraints AC3 never sees do their own forward checking | Accepted |
| [0081](0081-chocos-winning-search-arm-reproduced-in-jcsp.md) | Choco's winning search arm, reproduced in jcsp | Rejected |
| [0082](0082-large-neighbourhood-search-is-on-by-default.md) | Large neighbourhood search is on by default | Accepted |
| [0083](0083-search-depth-lives-on-the-heap.md) | Search depth lives on the heap | Accepted |
| [0084](0084-propagation-progress-reports-only-what-changed.md) | Propagation progress reports only what changed | Accepted |
| [0085](0085-incremental-propagator-state-is-handed-over-with-the-domains.md) | Incremental propagator state is handed over with the domains | Accepted |
| [0086](0086-a-constraint-iterates-its-scope-in-variable-index-order.md) | A constraint iterates its scope in variable-index order | Accepted |
| [0087](0087-reduced-cost-filtering-with-a-self-certified-dual-bound.md) | Reduced-cost filtering with a self-certified dual bound | Accepted |
| [0088](0088-a-sparse-lp-schedule-backed-by-stale-dual-certificates.md) | A sparse LP schedule, backed by stale dual certificates | Accepted |
| [0089](0089-per-node-work-follows-the-change-not-the-problem.md) | Per-node work follows the change, not the problem | Accepted |
| [0090](0090-unary-constraints-are-applied-once-before-search.md) | Unary constraints are applied once, before search | Accepted |
| [0091](0091-propagators-run-only-when-they-can-prune-cheapest-first.md) | Propagators run only when they can prune, cheapest first | Accepted (layer 1, part 4); layers 2 and 3 proposed |
| [0092](0092-branch-and-bound-records-restart-nogoods.md) | Branch-and-bound records restart nogoods, and propagates them | Accepted |
| [0093](0093-indices-count-from-zero.md) | Indices count from zero | Accepted |
| [0094](0094-credit-both-the-decision-and-the-constraint-that-failed.md) | Credit both the decision and the constraint that failed | Accepted |
| [0095](0095-inverse-runs-a-matching-over-its-permutation.md) | Inverse runs a matching over its permutation | Accepted |
| [0096](0096-a-constraint-derives-what-it-needs-when-it-is-built.md) | A constraint derives what it needs when it is built | Accepted |
| [0097](0097-variable-target-constraints-share-a-base.md) | Variable-target constraints share a base | Accepted |
| [0098](0098-an-entailable-body-answers-reified-in-one-reading.md) | An entailable body answers Reified in one reading | Accepted |
