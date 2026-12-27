# 0074. A constraint that propagates its own decomposition gives AC3 no arcs

**Status**: Accepted

## Context

`ConstraintGraph` turned every `BinaryDecomposable` into its pairwise binary constraints when a
problem was built, and AC3 revised all of their arcs. For `AllDiffConstraint`, `CircuitConstraint`
and `SubCircuitConstraint` that is a not-equals per pair of variables, quadratic in the arity.
`KnightTour2-80` (2022 competition) has one `circuit` over 6,400 successors: building the problem
took 95s and left 5.6GB on the heap, holding 41 million arcs, before any search began.

Those arcs add no pruning. `AllDiffConstraint.propagate` is Régin's GAC, strictly stronger than arc
consistency on the pairwise not-equals. `CircuitConstraint` and `SubCircuitConstraint` remove a
fixed successor from every other node, and because `FixpointConsistency`'s queue re-wakes a
constraint after its own narrowing, that pass runs to a fixpoint, which is exactly arc consistency on
the pairs.

The decomposition does have uses other than propagation: `withVariableSubset` builds it as real
constraints when cutset conditioning cuts a constraint across a variable subset, and local search
scores conflicts per pair.

## Decision

`BinaryDecomposable` gains `propagatesItsDecomposition()`, true for those three constraints over
three or more variables. `ConstraintGraph` keeps such a decomposition out of its arcs; AC3 and the
fixpoint never see it. `getAllBinaryConstraints()` still returns it, built on the first request and
memoized per graph, for cutset splitting and local search. Checks that only need to know whether a
decomposition exists, or whether it contains a given constraint type, go through
`hasBinaryDecomposition()` and `mayDecomposeInto(type)`, which those constraints answer without
building it.

Over two variables the single pair stays an arc: such a constraint can be a tree edge, and
`TreeSolver` relies on AC3 alone.

`LocalSolver.Factory.PREPROCESSORS` now runs `AllDiffConstraint`, `CircuitConstraint` and
`SubCircuitConstraint` propagation. It used to leave AllDiff's GAC out as too costly for a one-off
pass, relying on AC3 over the pairs; with no pairs, local search would lose all of that pruning.

## Rejected alternatives

**Capping the expansion by arity**, giving AC3 the pairs only below some size. The pairs prune
nothing at any arity for these three constraints, so a cap would keep a cost that buys nothing and
add a tuning knob.

**Generating arcs lazily** instead of materializing them. It would fix the memory, but AC3 would
still revise millions of arcs per pass for pruning the constraints' own propagators already do.

**Giving `CircuitConstraint` and `SubCircuitConstraint` Régin's GAC over their successors**, since
both are permutations. Built and measured, then reverted: a pass that ran `AllDiffConstraint.propagate`
over the successors on every call, after the cheap passes. On the 33 `circuit` instances of the
2022-2025 competitions (VRP_LC, KnightTour2, CrazyFrog, TSPTW2) plus `Mario-easy-4` and
`Tpp-3-3-20-1`, at 30s, it solved nothing new and lost two of the three VRP_LC solutions, with
2-10x fewer nodes in the time on CrazyFrog and KnightTour2: the matching is rebuilt from scratch on
every call, and the fixpoint re-wakes the constraint after its own narrowings. `Tpp-3-3-20-1` went
from 0.37s to 1.03s and `Mario-easy-4` from 1.53s to 2.34s. Pruning was not what these models
lacked: neither version finds a 10x10 knight's tour in 30s.

**Keeping AC3 the only local-search preprocessor for these constraints.** Measured with
`MinConflicts`/`Tabu` through `LocalSolver` (20 runs, 10 attempts of 2,000 steps, two rounds):
without the pairs and without the propagators, `Sudoku-s01a-alldiff` dropped from 20/20 solved to
2-5/20, because its clues no longer eliminate values from the other cells of their rows, columns and
boxes. With the propagators it is back to 20/20 at the same 2ms median.

## Consequences

Measured against the build before this change, with `Xcsp3CompetitionRunner` at 60s:

| corpus | instances | solve time before | after |
|---|---|---|---|
| competition | 85 | 568.6s | 558.3s |
| series | 26 | 161.5s | 148.0s |
| benchmark/measured | 36 | 542.9s | 521.1s |

No status, objective or checker verdict changed. Node counts changed on a handful of instances, as
ADR-0045 predicts when AC3's arcs change: which propagator finds a conflict first decides which
constraint's weight is bumped. `KnightTour2-80` now builds in 0.23s on 64MB.

Local search over clue-free problems runs faster per attempt (`Ortholatin-005` 395ms to 229ms per
run, `ColouredQueens-07` 313ms to 179ms) with unchanged success rates.

A future `BinaryDecomposable` whose own propagation subsumes arc consistency on its decomposition
should override `propagatesItsDecomposition()` too, along with the two cheap queries. A caller that
needs the pairs must use `getAllBinaryConstraints()`, which is costly for a wide constraint the first
time it is called, never the arc views.

`AtMostOneConstraint`, and with it `ExactlyOneConstraint`, joined the three later on the same terms:
its propagation is GAC, so over three or more variables its pairwise NANDs are no longer arcs. No
XCSP3 instance builds either constraint, so the corpora cannot measure it; on a boolean n-queens
model (rows and columns `ExactlyOne`, diagonals `AtMostOne`), seeds 1-5, building the problem went
from 0.17s to 0.05s at n=50 and from 0.62s to 0.11s at n=80, and solving from 11.0s to 4.4s and from
73.8s to 35.5s in total. Each node costs about a third as much; node counts moved both ways, from
2.7x fewer to 3.1x more, as the n-ary constraint now takes the weight the pairs did.

`AllEqualConstraint` followed: its one-pass intersection is GAC, so its equality chain, n-1 arcs
rather than quadratically many, is no longer AC3's either. The corpora's one `allEqual` instance,
`Domino-300-300`, is solved by propagation at the root either way. On random graph colouring with
each of 100 nodes a group of m variables under `allEqual` (5 colours, seeds 1-5), the total solve
went from 21.7s to 9.0s at m=20 and from 58.1s to 16.9s at m=40, each node 15-58% cheaper on every
run long enough to time; node counts moved both ways, from 20x fewer to 24x more.

`IncreasingConstraint` and `DecreasingConstraint` followed, once their shared chain pass became GAC:
each position's bound is now snapped to a value its domain holds before the next position reads it,
where it used to carry the raw bound past a hole, which left a second call something to prune. Over
three or more distinct variables their n-1 arcs are no longer AC3's; a chain repeating a variable
keeps them, since one pass is not GAC there. The XCSP3 parser builds neither, so the corpora cannot
measure them. On a chain of n variables over one domain with holes, with AllDiff and pairwise offset
exclusions, counting every solution (n = 9 and 10, seeds 1-5, both directions), solution counts were
equal, nodes within 0.2%, and total time between -6% and +3%: n-1 arcs cost AC3 little beside AllDiff.

`OrderedConstraint`, which the parser builds for every `<ordered>` whatever its operator, followed
with the same declarations, strict or not: between a position's two snapped bounds every earlier
lower bound is strictly below and every later upper bound strictly above, so one pass is GAC there
too. It turned out never to have been in the fixpoint's catalog, so its chains had been propagated
by AC3's pairs alone; dropping the pairs first left them unpropagated (BinPacking2 0.9s to over 60s).
Registered, on the 13 corpus instances with an `<ordered>` constraint over two rounds,
NonTransitiveDice-15-15-4 went from no answer in 60s to a solution in 34s, LotteryDesign 1.25s to
1.1s and Fastfood-ff10 2.35s to 2.04s, and the rest were within noise. `ArchitectureTest` now fails
for any constraint that propagates its own decomposition but is absent from the catalog.
`IncreasingConstraint` and `DecreasingConstraint` were then removed: they had become `OrderedConstraint`
over `LEQ` and `GEQ`, and the builder's `increasingConstraint`/`decreasingConstraint` now build that.

`SubCircuitConstraint` already left its pairs to its own propagation, but was woken by any change.
Each of its passes reads only successors fixed to a single value, so it now wakes, as
`CircuitConstraint` does, only when a successor is instantiated. On a knight's sub-circuit through
the mandatory squares of a 6x8 to 8x8 board, six board and seed pairs, nodes were identical and total
time fell from 256s to 208s (-19%). Mario-easy-4, one of the two corpus instances with a `<circuit>`,
changed path: fewer wake-ups change which constraint a failure is blamed on, and so dom/wdeg's weights.
With only the decision credited its nodes were identical on both builds; with the default credit,
over seeds 1-6, nodes were 357k before and 349k after, and time 6.4s and 5.4s, though seed 1 alone
went from 39.7k to 60.5k nodes. Tpp-3-3-20-1 was unchanged.

`CumulativeConstraint` reads and narrows only its starts' bounds, so it now wakes only when one moves.
A sweep of the benchmark set had ranked it second by time in calls that narrowed nothing (33s over
four instances), but on those four, Rcpsp-j120-01-08 and three TestScheduling, nodes per 60s and best
objectives were unchanged over two rounds: those calls were woken by a bound moving, which the mask
keeps. Time in calls that prune nothing is a ceiling on what a narrower mask recovers, not an estimate.
