# 0091. Propagators run only when they can prune, cheapest first

**Status**: Accepted for layer 1 and part 4; layers 2 and 3 proposed

## Context

A propagator is woken whenever any variable in its scope changes, whatever the change was. The
fixpoint passes only *which* variables changed: as `changedSinceLastRun` between passes (ADR-0024),
as `narrowed.keySet()` within `FixpointConsistency.narrow`, and as the seed a search node hands its
fixpoint (ADR-0089). A propagator that can prune only after some kinds of change, or not at all
because it is already entailed, is still called, and returns nothing.

A wake-up probe over the 6.6.0 profile set sorted each wake-up by the change that caused it:

- **none**: no domain in the scope changed since the constraint's last call;
- **interior only**: values were removed, but no bound moved;
- **wrong direction only**: a bound moved, but only in a direction the constraint can't use. This
  was classified for sums and linears only;
- **relevant bound**: anything else.

It also recorded whether each call pruned. These were the largest unproductive wakers:

| Instance | Constraint | Calls | Pruned | Interior only | Wrong direction only |
|---|---|---|---|---|---|
| BlockedQueens-50 | `AbsoluteDifferenceConstraint` (`≠`) | 149.8M | 1.1% | 33.5% | — |
| Coloring-lei450-15a | `BinaryNotEqualsConstraint` | 41.9M | 0.0% | 58.1% | — |
| RoomMate-sr0700 | `RelationLogicConstraint` | 57.4M | 0.4% | 69.5% | — |
| RotatingRostering-044 | `CountConstraint` | 22.1M | 0.1% | 12.0% | — |
| AlmostMagic-03-070 | `SumVariableConstraint` | 20.7M | 19.5% | 28.8% | — |
| AlmostMagic-03-070 | `BinaryComparatorConstraint` | 1.8M | 26.5% | 43.6% | — |
| WarOrPeace-or-09 | `LinearBoundConstraint` | 1.0M | 28.1% | 0% | 47.2% |
| Wordpress-04-06-500 | `SumBoundConstraint` | 0.2M | 17.1% | 0% | 59.3% |
| Takuzu-mini-120 | `SumBoundConstraint` | 0.2M | 2.7% | 0% | 0% |

Four kinds of waste show up. The probe measured the first three; the fourth comes from how the
worklist schedules calls:

1. **The kind of change.** A bounds propagator can't prune after an interior removal, or after a
   bound moves in the wrong direction. A `≠` propagator prunes only once a side is a single value.
   The probe didn't record instantiations, so for `≠` the interior-only column is a lower bound.
2. **The size of the change, given the constraint's current state.** A sum can't prune while the
   rise in its least total stays within its slack, whichever way a bound moved. Takuzu's sums are
   unproductive on 97% of calls, nearly all of them after relevant bound changes. RotatingRostering's
   counts are unproductive on 99.9%.
3. **Entailment.** A constraint that holds for every remaining combination of values can never prune
   again in that subtree. ADR-0090 removed the extreme case of unary constraints, which are entailed
   for the whole solve, but not the general one.
4. **The order of calls.** Most search nodes fail. At a failing node, every expensive call made
   before the cheap call that detects the failure is wasted, and so is every expensive call that
   re-derives what a cheap one would have pruned anyway. Two things in jcsp's scheduling make this
   likely:
   - **Priority is per type.** `PROPAGATORS` orders constraint types by a hand-judged cost, but cost
     varies widely within a type. The probe's average scope sizes run from 28 to 1,332 variables for
     `AllDiffConstraint`, 6 to 811 terms for `LinearBoundConstraint`, and 2 to 120 for
     `SumBoundConstraint`. No single position suits both ends of a type.
   - **A type runs to its own fixpoint before another type runs.** `FixpointConsistency.narrow`
     empties its type's queue in one pass. An expensive global can be re-run many times inside that
     pass while a cheap propagator of a later type, which might fail the node at once, waits.

   Neither has been measured. ADR-0024 kept the existing order of `PROPAGATORS` without evaluating
   it, and ADR-0064 measured one entry's position. Because every propagator only prunes, the order
   can't change the fixpoint when nogood learning is off. So any scheduling change can be checked by
   identical node counts, and its effect is pure speed.

### The reference design, and where it stops

Event-based propagation engines in trail-based CP solvers share a common design. Choco's engine is
one well-documented example. The design has five parts, and each addresses one of the four kinds
of waste above or makes the remaining calls cheaper:

| Part of the reference design | Purpose |
|---|---|
| **Propagation conditions**: each propagator declares, per variable, which domain events wake it (instantiation, lower bound raised, upper bound lowered, any value removed) | waste 1 |
| **Fine-grained events**: the propagator is told about each change as it happens, besides its full filtering call | incremental state, per change |
| **Deltas**: the propagator can read which values were removed since it last looked | incremental state, per value |
| **Priority classes**: each propagator is queued by its own cost class (unary, binary, … linear, quadratic, …), and after every call the cheapest pending propagator runs next | waste 4 |
| **Passivation**: a propagator found entailed is silenced for the current subtree and reactivated on backtrack | waste 3 |

The design has four limits that jcsp doesn't have to share:

- **The conditions are static.** They are event kinds per variable, fixed for the propagator's life.
  Nothing lets a propagator say "wake me when `x` loses the value 3", or "when `x`'s minimum passes
  12". Waste 2 is therefore always paid by calling the propagator.
- **Passivation is trailed.** It is recorded on the solver's trail and undone on backtrack, like
  every other piece of reversible state.
- **Deltas are buffered.** The removed values are kept in per-variable buffers that each propagator
  must consume, because a trailed domain doesn't remember its earlier states.
- **Priority classes are coarse and fixed.** There is a short list of classes, each chosen when the
  propagator is created. A propagator whose real cost falls as search narrows it, such as a table
  whose live tuples shrink, keeps the class it started with.

The first three limits come from mutable, trailed domains. jcsp's domains are immutable, and its
per-node state is handed over with the domains rather than trailed (ADR-0085). Undoing node state
on backtrack therefore costs nothing: the parent's states simply never had the child's changes. A
last-seen domain is a single reference, from which any delta can be computed when it is needed.
The fourth limit is a choice rather than a consequence. A class can be computed from a constraint's
actual size, and held in node state if it should follow the constraint as search narrows it.

The decision below takes the reference design's five parts in turn. It keeps each part's purpose,
and lifts the limits wherever jcsp's state model allows.

## Decision

Waking has three layers, and scheduling is a fourth part. Each layer is cheaper than the call it
saves. Each is opt-in per type, so a type that declares nothing behaves exactly as today.

### Layer 1: domain events and static masks (propagation conditions)

Every domain change raises a set of events, as an `int` bit mask: `REMOVE` (always), `MIN` (a
numeric lower bound rose), `MAX` (a numeric upper bound fell) and `INSTANTIATE` (the domain became
a single value). A change to a non-numeric domain raises `MIN` and `MAX` as well, whether or not
a bound moved: an ordering over strings or enums still reads the domain's extremes, and finding
them here would cost a scan on every change. The events are computed
from `isSingleton`, `getMin` and `getMax` on the domains before and after.

`Propagatable` gains `int wakeEvents(Variable<?> variable)`, which defaults to `ANY`, every event.
The overrides, built in three increments:

| Type | Wake events |
|---|---|
| `BinaryNotEqualsConstraint`; `AbsoluteDifferenceConstraint` with `NEQ` | `INSTANTIATE` |
| `SumBoundConstraint` / `LinearBoundConstraint` with `LEQ`/`LT` | `MIN` on a positive term, `MAX` on a negative one, none on a zero one (mirrored for `GEQ`/`GT`) |
| the same with `NEQ` | `INSTANTIATE`: it acts once every term but one is fixed |
| the same with `EQ` | `ANY`: subset-sum coverage reads interior values |
| `BinaryComparatorConstraint` `x < y` / `x ≤ y` | `MIN` on `x`, `MAX` on `y` (mirrored for `>`); both for `=` |
| `BinaryOffsetConstraint` | as the comparator, plus `INSTANTIATE`, after which a single value forward checks the other side |
| `RelationLogicConstraint` | `MIN \| MAX` on an ordering literal's variables; `ANY` on an `EQ`/`NEQ` literal's, value or variable |
| `NotAllEqualConstraint` (added later) | `INSTANTIATE`: it acts once every variable but one is fixed |
| `CircuitConstraint` (added later) | `INSTANTIATE`: its passes read only fixed successors, once its first run has removed the self-loops |

The mask is fixed per constraint and variable. `FixpointConsistency`'s filter cache stores it per
variable, aligned with the incidence index's positions, and a run's `wake(variable, events)`
queues a constraint only if `mask & events` is non-zero. The check is one `AND`. A type whose masks
are all `ANY` stores none, and runs exactly as before.

### Layer 2: dynamic conditions held in node state (beyond the reference design)

An `IncrementalPropagatable` may also decide from its state whether a change can let it prune:

```java
default boolean wakes(S state, int position, int events, Domain<?> now) { return true; }
```

It is called only after the static mask has passed. It runs after `update` has brought the state up
to date with the change. It may read the changed variable's new domain and the state, and nothing
else. Because the state belongs to the node, any condition it holds is undone on backtrack for free.
That makes conditions possible that static propagation conditions can't express:

- **Thresholds.** A `LEQ` sum wakes only once the rise in its least total brings the slack below its
  largest span. `LinearBoundState` already holds both numbers (ADR-0085). Today it is called and
  returns at once; with this layer it isn't called at all. `BinaryComparatorConstraint` `x < y`
  wakes on `y`'s `MAX` only once that falls to `x`'s maximum or below.
- **Watched values.** A propagator can name the values it watches in each variable's domain, as SAT
  solvers do with watched literals. `ValueDisjunctionConstraint` (a clause) wakes only when one of
  its two watched literals is lost. A count needs to look only at the values that change its counts
  (`ValueCount` already tracks them). Table supports work the same way.

This layer turns eager what is lazy today. Currently pending changes are applied in `takePending`
when the constraint is next called. Under this layer `update` runs at wake time, because `wakes`
has to read an up-to-date state. The work is the same, except that repeated changes to one variable
are no longer merged into one update. The `update` contract already handles each change
incrementally.

### Layer 3: passivity held in node state (passivation, without a trail)

A constraint found to be entailed at a node becomes *passive* for that node's subtree. Its wakes are
skipped until search backtracks above the node.

- **Where the bit lives.** It is kept per position, alongside the states in `PropagatorStates`, and
  handed over to child nodes like them (ADR-0085). Backtracking returns to a parent whose states
  never had the bit, so nothing is undone. A type without incremental state gets a bit set, but no
  state.
- **When it is set.** Entailment is tested only where it is free or cheap:
  - inside `propagateFrom`, from state the type already keeps (a sum knows both its totals);
  - otherwise through `isNecessarilySatisfied`, for types that opt in with a cheap implementation.

  It is never tested on every call by default.
- **What it generalises.** ADR-0090's static filter is the special case of a constraint that is
  passive from the root. It can be folded into this layer once the layer exists.

### Fine-grained events (already present)

`IncrementalPropagatable.update` is jcsp's fine-grained event: the state is told about each changed
variable before the filtering call, `propagateFrom`, runs (ADR-0085). Layer 2 adds the event mask to
what `update` is told, and calls it at wake time rather than when the constraint is next called.

### Delta access (deltas, without buffers)

A state may keep a reference to each variable's domain at its last update. Domains are immutable, so
this costs a pointer, and the state can compute the values removed since then when it needs them.
No buffer is kept or consumed. That is the whole mechanism: it needs no engine support beyond
passing `update` the new domain, which it already gets.

### Part 4: priority per constraint (Gecode's cost levels, and idempotence)

The fixpoint schedules single constraints, not types: one queue for every constraint, in levels.

- **Levels.** `Propagatable#propagationCost(domains)` returns a `PropagationCost`, named after
  Gecode's `PropCost`: `UNARY`, `BINARY`, `TERNARY`, `LINEAR`, `QUADRATIC`, `CUBIC`, `CRAZY`. It
  states the complexity of the constraint's algorithm in its scope, not a measured time. The default
  is `linear(getNumVariables())`: `UNARY` to `TERNARY` for a scope of one to three, else `LINEAR`.
  Matching and flow algorithms (AllDiff, Circuit, NValue, BinPacking, Inverse, Diffn) are
  `quadratic(n)`, the tables `QUADRATIC`, and the cardinality, regular, scheduling and parity
  propagators `CUBIC`. A product's level depends on its domains: an `EQ` product whose factors'
  domains give more than 16 combinations enumerates them, so it is `QUADRATIC` over two factors and
  `CRAZY` over more. A reified constraint takes its body's level, and at least `LINEAR`, since it
  tests entailment and re-runs its channels. Levels are computed when the filter cache is built,
  from the problem's domains then; the cache is rebuilt whenever the constraint set changes (a
  learned nogood, a new objective cut), so a level can differ between nodes, which changes only
  the order.
- **The schedule.** Each `FixpointConsistency` begins a `Run` per fixpoint, which holds its type's
  per-fixpoint state (wake masks, incremental states, pending changes) and pushes each constraint it
  queues onto a `PropagationQueue`: one first-in, first-out queue per level. Each step propagates the
  oldest constraint of the cheapest level that has one, and wakes every run with its narrowing. AC3
  and the nogood pass run, in their order, only once no constraint is queued (ADR-0024). The catalog
  order now only orders constraints first queued at one level. A type's own `apply`, `narrow` and
  `applyWithReason` drain a run of that type alone, so there is one engine.
- **Idempotence.** `Propagatable#isIdempotent()`, `false` by default, says a call always reaches the
  constraint's own fixpoint: called again on the domains it returned, it would narrow nothing. A
  run doesn't queue an idempotent constraint again for its own narrowing. Each `true` is argued from
  the algorithm, not observed: exact GAC (the tables, AllDiff, GlobalCardinality, NotAllEqual, `≠`,
  and Regular when its sequence repeats no variable); a construction that leaves nothing more to do
  (And, which iterates its conjuncts, Element, ValueDisjunction, AtLeastN, Count, and Inverse when its
  arrays are one list or share no variable); and Reified, which is idempotent exactly when its body
  and the body's negation are. A repeated variable makes Regular filter its positions independently,
  and a variable at different positions of Inverse's two arrays lets the first pass remove a support
  that a value it already checked relied on: both narrow again on a second call. A type that is GAC on one path only (Max, Min and the
  product with a variable target) stays `false`.
- **Learning.** `applyFixpointWithReason` runs the same schedule. A failing constraint's run gives its
  reason (`explainInfeasible`, else a range nogood over its scope); a failing AC3 or nogood pass is
  asked again through its own `applyWithReason`, which only happens on failure.
- **Beyond the reference design: a level that follows the node.** A level held in an incremental
  state could follow a constraint's shrinking cost: a table's live tuples, or a sum's unfixed terms.
  Not proposed until a profile shows a constraint's cost changing level within a search.

The order can't change the fixpoint when learning is off, but with learning on it changes which
nogoods are learned (ADR-0024). Part 4 is therefore accepted on identical node counts with learning
off, the default.

### Where the events come from

Neither source needs a new parameter threaded through the code:

- **Within a run.** When a constraint narrows `v`, `view.get(v)` still holds the old domain until
  `updates.putAll`, so the events are exact.
- **When a run is seeded.** The run starts from `changedSinceLastRun`. Its events are computed by
  comparing each variable's domain in `csp`, which is where the fixpoint started, with its domain in
  `view`. That is sound only if every propagator is at its fixpoint on `csp`, which the caller must
  say: `FixpointPropagation.applyFixpoint` takes a `declared` set, and `DomainOverlay` carries it.
  - Only a search node's fixpoint (`Solver.propagationInference`) passes one, with `declared` set to
    `alsoChanged`: its `csp` is the parent's converged problem.
  - A seeded call that passes none, such as bisection's, wakes every constraint over a seed variable
    with `ANY`, as before. A call with no seed wakes everything anyway, and tracks events only for
    the changes made within the run.
  - Domains only narrow, so this gives a *superset* of the events since the propagator last ran.
    It can wake a constraint needlessly, but never miss one.
  - A layer-2 state that keeps its last-seen domain gets exact events whatever the seed says.

### Invariants

1. **A skipped wake still reaches the constraint's state.** An incremental type's state is updated
   for every changed variable in its scope, whether or not the change wakes the constraint, and
   whether or not the constraint is passive. Otherwise the state would be stale when the constraint
   is next called. This includes calls after a backtrack, which inherit a state from before the
   passivity.
2. **A declared change wakes everything.** A variable named in `Inference`'s `alsoChanged`
   (ADR-0047), such as an objective cut's scope, may have no domain change at all, so it raises no
   events. It is seeded with every event, and it clears passivity for the constraints it names.
   `changedSinceLastRun == null` already means "wake everything". So does any run without node
   state, which is any view that isn't an overlay over `csp`, including the learning path's
   `applyWithReason`.

   The probe found that the same holds for a run that starts from a problem not at its fixpoint,
   such as the root fixpoint after preprocessing narrowed domains outside it. MagicHexagon had 4
   calls that pruned although a mask would have skipped them, all in such runs. Those runs pass no
   seed, so they already wake everything.
3. **A condition is never narrower than the pruning.** If a constraint is at its fixpoint, and a
   change neither raises one of its events nor passes its `wakes` test, then propagating it must
   narrow nothing. Equally, a passive constraint must narrow nothing and never fail. Each override
   gets a randomised test of exactly that:
   - start from random domains propagated to a fixpoint;
   - apply random changes that the override says not to wake for;
   - check that `propagate` returns no narrowing.

   The same test checks the constraint's own narrowing. If its changes raise none of its events, it
   isn't woken again, so a second `propagate` on its result must narrow nothing. A propagator that
   isn't idempotent fails this, as `BinaryNotEqualsConstraint` would if instantiating one side did
   not raise `INSTANTIATE`.

   A condition that is too narrow doesn't produce wrong solutions, because assignments are still
   checked, but it weakens the fixpoint. That shows up as changed node counts, which the corpus
   sweep checks.

## Plan and evidence needed

Each layer is accepted on its own measurement, one type per increment. Every increment needs
identical node counts across the finished and tree sweeps, and an interleaved A/B improvement on
the instances it targets.

1. **Extend the probe.** For each wake-up, record its events (including `INSTANTIATE`), whether a
   proposed static mask would skip it, whether a proposed threshold would skip it, and whether
   `isNecessarilySatisfied` already held. For priority, record:
   - each call's time against its constraint's size, per type, to set the cost classes;
   - at every failing fixpoint, the time spent before the failing call by constraints in a dearer
     class than the one that failed. This is what stage A could save.

   Calls are not a cost, so also take each type's share of the run from JFR.
2. **Layer 1**, starting with the `≠` masks (BlockedQueens, Coloring), then comparators, sums,
   linears and `RelationLogic`.
3. **Layer 2**, starting with sum thresholds (Takuzu, MagicHexagon, WarOrPeace), then watched values
   for clauses and counts (RotatingRostering).
4. **Layer 3**, only if step 1 shows enough wakes to entailed constraints. Then fold ADR-0090 into
   it.
5. **Part 4**, if step 1 shows time lost to the order at failing fixpoints: first per-type cost
   classes (stage A), then a schedule per constraint.

The steps are independent. Each can be accepted or dropped on its own measurement.

## Evidence

### Step 1: the probe

Two sweeps of the 6.6.0 profile set. The first timed every call a proposed condition would skip,
summed per instance:

| Instance | Skipped by a static mask | Other |
|---|---|---|
| BlockedQueens-50 | 2,840 ms (`AbsoluteDifferenceConstraint` `≠`) | |
| DiamondFree-60 | 1,530 ms (sums; none of them pruned) | entailed 323 ms |
| Coloring-lei450-15a | 809 ms (`≠`) | entailed 146 ms |
| RoomMate-sr0700 | 362 ms | |
| Spot5-mini-0054 | 234 ms | threshold 56 ms |

- **Thresholds (layer 2):** at most 62 ms on any instance.
- **Entailment (layer 3):** small wherever it could be measured.
- **The order of calls (part 4):** the time spent in a dearer class before the call that failed a
  node bounds what reordering could save. It was 35–64% of the run on many instances: Peg 63%,
  Calvin 64%, AlmostMagic 52%, MagicHexagon 51%, Spot5 50%, Fischer 47%. That is an upper bound. The
  second sweep replayed each failing constraint on the fixpoint's starting domains, and few failed
  there. That gives a lower bound: BlockedQueens 4.2%, RotatingRostering 2.1%, about 0 elsewhere.
  Only a real reorder can settle where between 0–4% and 35–64% the saving lies.

The probe's timer adds its own cost to every call, which inflates the shares of 20–30 ns calls.

### Step 2: layer 1, first increment

The first increment covers `≠` and the sum and linear masks. It was compared with its parent commit
on interleaved runs, 3 each, with the seed fixed:

| Instance | Before | After | Change | Nodes |
|---|---|---|---|---|
| BlockedQueens-50 | 17.45 s | 13.32 s | −24% | 234,703, identical |
| Coloring-lei450-15a | 7.96 s | 6.79 s | −15% | 168,620, identical |
| DiamondFree-60 | 11.02 s | 8.82 s | −20% | 20,761, identical |

Across the finished (83) and tree (10) sweeps, every instance's result, solution check and node
count was identical to the parent's.

### Step 2: layer 1, comparators

The second increment covers `BinaryComparatorConstraint` and `BinaryOffsetConstraint`. The probe
put the comparator time a mask could skip at 53 ms or less on any instance, against runs of 14–25 s.
The A/B (3 interleaved runs, seed fixed) found no change beyond noise, with identical node counts:

| Instance | Before | After | Change |
|---|---|---|---|
| Pentominoes-05-24 | 17.31 s | 17.19 s | −0.7% |
| AlmostMagic-03-070 | 14.79 s | 14.79 s | 0 |
| RotatingRostering-044 | 14.39 s | 14.37 s | 0 |
| Fischer-05-06 | 25.13 s | 25.30 s | +0.7% |

It was kept anyway: the masks are correct, they keep every bounds propagator on the same footing,
and they cost nothing. The risk is that a mask becomes too narrow when `propagate` is later
strengthened. That is small because each mask sits next to the `propagate` it describes.
`WakeEventsTest` also generates comparators over intervals and over letters, so propagation added
for either would be checked against the mask.

Across the finished (83) and tree (10) sweeps, every instance's result, solution check and node
count was identical to the first increment's.

### Step 2: layer 1, `RelationLogicConstraint`

The third increment masks `RelationLogicConstraint`. An ordering literal reads only its sides'
bounds, but it also orders non-numeric values, which no event described. So the increment also made
a non-numeric change raise `MIN | MAX`. The A/B (3 interleaved runs, seed fixed), with identical node
counts:

| Instance | Before | After | Change |
|---|---|---|---|
| RoomMate-sr0700 | 16.99 s | 15.41 s | −9.3% |
| RoomMate-sr0400 | 5.40 s | 5.09 s | −5.8% |
| RotatingRostering-044 | 14.40 s | 14.46 s | noise |
| Wordpress-04-06-500 | 2.78 s | 2.62 s | noise; the probe put 0.1% of its time in skippable calls |

RoomMate gained 1.6 s, more than the probe's estimate of 362 ms. Why was not investigated: the
probe timed each call with its own overhead, and a call it skipped may also have avoided work the
probe never attributed to it.

Across the finished (83) and tree (10) sweeps, every instance's result, solution check and node
count was identical to the comparator increment's.

### Step 5: part 4, stage A

**Is the order worth changing?** The probe's 35–64% upper bound turned out to be mostly variance
between calls of one type and size, which no static class can reorder. PegSolitaire, for instance, is
all tables of two or three variables. So the first test was the smallest reorder the probe pointed
at. `AllDiffConstraint` costs 5.5–7.7 µs a call and ran near the front of the catalog. In
CalvinPuzzle, AlmostMagic and MagicHexagon, cheap tables or sums ran after it and did most of the
failing. Moving AllDiff to just before AC3 kept node counts identical everywhere and cut the finished
sweep's solve time by 6%. The tree sweep's apparent 25% was one fluke run of Rlfap-graph-13-w1, which
has no AllDiff; repeated, it was unchanged. Repeated runs confirmed the largest gains, but also one
loss:

| Instance | Before | AllDiff last | Change |
|---|---|---|---|
| Pyramid-07-500 | 2.25 s | 1.23 s | −45% |
| TilingRythmicCanons1-24 | 8.19 s | 5.79 s | −29% |
| AlmostMagic-03-070 | 14.90 s | 10.79 s | −28% |
| Pentominoes-05-24 | 17.16 s | 13.10 s | −24% |
| CalvinPuzzle-table-07 | 5.67 s | 4.98 s | −12% |
| MagicHexagon-05-0006 | 9.54 s | 8.94 s | −6% |
| BlockedQueens-50 | 13.14 s | 13.18 s | flat |
| SREFLP-mini-Cl07 | 2.39 s | 2.94 s | +23% |

SREFLP's AllDiff is over 7 variables: cheap, and the first to fix the ordering its tables, products
and sums build on. One type wanted two places, which only a per-constraint class can give it.

**Stage A.** `AllDiffConstraint` is the first type to declare a class: `1` from 16 variables, `0`
below. The threshold is provisional: 7 measured better early and 16 better late, and nothing between
has been measured. On repeated runs, with identical node counts:

| Instance | Before | Stage A | Change |
|---|---|---|---|
| SREFLP-mini-Cl07 | 2.39 s | 2.42 s | noise |
| AlmostMagic-03-070 | 14.78 s | 10.82 s | −27% |
| CalvinPuzzle-table-07 | 5.75 s | 5.00 s | −13% |
| Pyramid-07-500 | 2.27 s | 1.22 s | −46% |
| Pentominoes-05-24 | 17.15 s | 13.12 s | −24% |

Across the finished (83) and tree (10) sweeps, every instance's result, solution check and node
count was identical to the parent's. The finished sweep's solve time fell from 292.3 s to 278.2 s
(−4.8%), against 274.9 s with AllDiff moved last. Four single-run slowdowns in the sweep were noise on
repeated runs: Nonogram-125 is bimodal in both builds, and WordDesign1, CostasArray-16 and
AircraftLanding were unchanged.

**Next: a cost for every type.** A constraint's cost grows with its scope within its type, but not
across types. At similar scopes the probe measured `SumVariableConstraint` at 0.1 µs a call, a sum at
1.4 µs and AllDiff at 5.9 µs, and a 100-term linear at 0.5 µs. So a class for every type would be
`log2(scope × weight)`, with the weight per type calibrated from the probe, rather than the scope
alone.

### Step 6: part 4, a schedule per constraint

Measured with interleaved runs, three per instance unless noted, against `main`, over the 93
instances of the finished and tree sweeps ("tuned") and the 54 of `series/`, `tree/` and `sat/`, 44 of
them in no earlier measurement ("unseen"). Five instances are bimodal on both builds, with identical
nodes and two speeds, and are left out of totals: Rlfap-graph-13, both Nonograms, Wordpress,
SportsScheduling and Molnar (and schur, color and ehi among the unseen).

**Cost estimates instead of levels.** A per-type estimate in nanoseconds, from the probe's
calibration, chose between the types' runs. Choosing cost nothing measurable (a scan against bit
masks: −0.1%). The estimates were replaced by complexity levels, which need no calibration and
order constraints the way Gecode and Choco do.

**Levels.** The first build was −0.6%. A profile of AlmostMagic found its overhead in the enqueue's
level lookup, a `HashSet` of dirty variables, and a ring indexed with `%`. With the level cached per
position, a `BitSet` log and power-of-two rings it was −5.4% (−3.7% without the bimodal five). Two
instances lost, each to a level:

- SREFLP, +49%: its products were `TERNARY`, and ran twice as often as under `main`. A product
  enumerating its factors' combinations is dearer than its scope says, hence a level from its
  domains: −13%.
- Slant, +19%: reified comparators at `BINARY` re-ran their channels twice as often. A `LINEAR` floor
  for `ReifiedConstraint`: −10% (a `QUADRATIC` floor was worse).

Tuned: −4.0% (284.2 → 272.7 s), nodes identical. Unseen: +1.3%, nodes identical, with four
consistent losses: GraphColoring-games120 +13%, StillLife-wastage-07 +18%, Sat-flat200-04 +25% and
-03 +18%.

**Idempotence.** Not re-queueing any constraint for its own narrowing changed nodes on 16 of the 93
and cost +27.6%: DiamondFree-40 2.8 → 46.2 s, CostasArray-16 2.6 → 24.4 s, StillLife-04-12 14.6 →
49.3 s. A probe that re-ran each constraint straight after it narrowed found 12 types narrowing
further: sums and linears (one pass computes each bound from the others' old ones), the
comparators, offset, square and absolute difference (a bound landing in a hole), and Lex,
DistinctVectors, BinPacking and GlobalCardinalityVariable. The other 25 never did, over tens of
millions of narrowings. Skipping only those 25: tuned −8.1%, unseen −5.7%, nodes identical on all 147.
The `isIdempotent` marker, set only where the algorithm proves it, gives up little: tuned −7.8%.
Hadamard went from −15% to −4.5%, its product being re-queued again; Slant-03 from +2% to −9%.

| Instance | `main` | Levels and idempotence | Change |
|---|---|---|---|
| SolitaireBattleship-15 | 1.77 s | 1.11 s | −37% |
| Pentominoes-05-24 | 13.11 s | 8.93 s | −32% |
| CrosswordDesign-04 | 1.93 s | 1.33 s | −31% |
| Rostering-25 | 1.90 s | 1.35 s | −29% |
| RotatingRostering-044 | 14.49 s | 10.75 s | −26% |
| CostasArray-16 | 2.55 s | 1.90 s | −26% |
| SREFLP-mini-Cl07 | 2.38 s | 1.84 s | −23% |
| Fischer-05-06 | 25.21 s | 21.03 s | −17% |
| ssa-2670-130 (unseen) | 7.55 s | 6.20 s | −18% |

**What it loses.** Three instances lose 15–33%, nodes identical:

- Sat-flat200 and WordDesign1-025: the constraints cost the same under both engines (clauses 87
  against 86 samples), and the extra time is the loop's own bookkeeping per step, comparable to a
  50 ns clause. A `boolean[]` for the queued flags and a cancellation check every 64 steps made no
  measurable difference.
- StillLife-wastage-07: its sums run 2.5 times as often. Cheap `BINARY` sums and offsets run first and
  re-wake `LINEAR` sums that have already run, where a type that drained its own queue saw many
  changes in one call. This is cheapest-first scheduling's trade-off, in Gecode too.
- Slant-04 and Slant-07, in the benchmark's gap tier and so in neither measured set, run the same
  search 1.7 times slower per node (Slant-04 to 120,179 nodes: 17.0 → 29.0 s). Its reified
  `|d_a − d_b| = 1` constraints move a distance bound one step per call. Under one queue per type
  the reified tables ran between those steps and often failed the node first; at `QUADRATIC` they
  now wait until the stepping ends, which triples the absolute differences' calls. And the
  `BINARY` logic constraints over the distances, which the old order rarely reached, run after
  every step: 20 million calls. Giving every reified constraint `LINEAR` recovers about 60% of the
  gap (21.9 s), untested elsewhere; the rest is cheapest-first interleaving itself.
  After 7.0.0, a profile showed where the reified tables' time went: with the indicator open,
  `isNecessarilyViolated` rebuilt the live tuples on every call, 1–2.6 µs, and almost never forced
  the indicator. Checking a tuple last found live first (and, for a two-variable table, stopping at
  the first supported pair) gives the same answers in a fraction of the time: in 60 s, Slant-04
  went from 565,785 nodes to 1,400,203 (6.6.0: 1,673,899) and Slant-07 from 107,725 to 131,112
  (6.6.0: 116,494).

**The final build**, with the per-type engine deleted and learning on the same schedule: tuned −5.9%
(291.4 → 274.3 s, three runs); the 54 −2.3% (115.3 → 112.7 s, one run), nodes identical on all 147.
GraphColoring-games120 turned out bimodal on both builds (`main` 9.4–17.8 s, this 10.2–17.1 s over
five runs each) and joins the excluded instances; its "+13%" above was the two speeds. Sat-flat200
(+26%) and StillLife-wastage (+16%) remain.

### Later: `NotAllEqualConstraint`

Its GAC prunes nothing until all but one variable is fixed, so it now wakes only on `INSTANTIATE`.
The corpora's Ramsey instances finish in 0.3s either way. On edge-colourings of K_n with no
monochromatic triangle, one `NotAllEqual` per triangle, seeds 1-5: K_33 in 4 colours went from 23.2s
to 13.1s in total, each node 32-47% cheaper on every run over a second, and K_16 in 3 colours from
1.18s to 0.88s. Pruning per fixpoint is unchanged, but node counts moved from 185x fewer to 9x more:
skipped runs change which constraint meets a conflict first, and with it where the weight goes.

### Later: `CircuitConstraint`

Its passes read only fixed successors, so it too wakes only on `INSTANTIATE`. On closed knight's
tours of a 12x12 board, one `circuit` and nothing else, seeds 1-10: 13.6s to 11.7s in total, with
the same node count on every seed, since no other constraint competes for a conflict. Larger boards
time out at 60s either way. No corpus instance builds one: XCSP3's `circuit` is a sub-circuit
(ADR-0027).

## Rejected alternatives

- **`INSTANTIATE` only for `SubCircuitConstraint`**, as for `CircuitConstraint`: sound, since its passes
  also read only fixed successors, but built and reverted. Most of its narrowing already comes from
  instantiations, so it skipped few runs: on knight sub-circuits through random mandatory squares,
  seeds 1-5, node counts were unchanged and totals moved within noise (8x8 +10%, 6x6 -5%), while
  `Mario-easy-4` went from 39,686 nodes to 60,474 and from 0.87s to 1.03s.
- **Passing exact events through every change set.** Every `Set<Variable<?>>` of changed variables
  would become a map from variable to events: between passes, out of `narrow`, and from search into
  the fixpoint. That is a broad change to signatures. Comparing with the start of the fixpoint is
  equally sound, and a state that needs exact events keeps its last-seen domain.
- **Dynamic conditions as a `mayPrune` call on every constraint.** Stateless types would have to
  re-read their scope to decide, which is most of what `propagate` costs. Conditions belong where the
  numbers they test are already kept: in the incremental state.
- **Trailed passivation, as in the reference design.** jcsp has no trail; per-node state is
  handed over (ADR-0085). A trail would be a second state mechanism, kept beside the one that
  already undoes for free.
- **Per-type cost classes as worklist entries (stage A).** Measured and shipped first (step 5), then
  replaced: a class per entry can't order a constraint against another type's within one entry's
  drain, which the schedule per constraint does, and keeping both engines doubled the code.
- **Choosing by failures.** An oracle that ordered types by how often each failed a node: −0.4%, and
  +1.4% when counted from the start domains. A failure is credited to whichever propagator notices
  it, so a propagator that only prunes is never credited, and both lost Pentominoes and Tiling by
  running AllDiff first.
- **Moving Reified earlier in the catalog.** Alone on `main` it was flat (Slant −13%, Fischer +2%).
- **A `QUADRATIC` level for every product.** Hadamard +47%: a product over small domains is cheap. The
  level follows the domains instead.
- **Re-queueing nothing for its own narrowing.** +27.6%, and node counts changed: see step 6.
- **Keeping priority per type.** This was the order before part 4, and it can't separate a 2-term sum from an
  811-term one. The sizes the probe recorded vary by two orders of magnitude within a type.
- **Filtering at the type level only.** This would skip waking a whole type unless some event
  matched. It saves one queue seeding per type, but the cost is in the calls per constraint, and
  those are filtered anyway. It can be added if a profile shows types woken with empty queues.
