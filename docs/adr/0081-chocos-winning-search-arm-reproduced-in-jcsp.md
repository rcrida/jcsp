# 0081. Choco's winning search arm, reproduced in jcsp

**Status**: Rejected

## Context

After [ADR-0080](0080-constraints-ac3-never-sees-do-their-own-forward-checking.md) closed the
propagation gaps on Slant, jcsp solved Slant-03 but still not Slant-04 or Slant-07. Choco solves
both. With propagation equal on a replay of Choco's own decisions, the remaining difference is
search.

Choco's default XCSP3 search (`Search.roundRobinSearch` in 6.0.1) is a portfolio rather than one
heuristic. It cycles through 39 combinations of variable heuristic, value heuristic and
last-conflict variant, moving to the next at every restart. Restarts come from an inner/outer
cutoff (50 failures, both factors 1.01), so runs stay around 50-60 failures. Nogoods are recorded
at each restart. A sticky value, the last value the variable was assigned anywhere, is tried first.

Ablating the portfolio in Choco on Slant showed that one arm does the work. That arm is PickOnDom
(Lecoutre et al., CP 2023, in Choco's simplified form): when propagation fails, each variable it
narrowed gains weight, more for those narrowed earlier, and the search picks the unassigned
variable with the highest weight / domain size. Failures for that arm alone, under variations:

| Choco, PickOnDom arm only | Slant-04 | Slant-07 |
|---|---|---|
| Sticky values + inner/outer restarts | 1,765 | 42,130 |
| Without sticky values | 45k | 354k |
| Luby restarts, unit 100 | 19.7k | 296k |
| No restarts | 182k | unsolved |
| Choco's full default portfolio | 22k | 450k |

The other arms that were tried alone fail on Slant: round-robin over the model's arrays, and
reference dom/wdeg. So the winning recipe looked like three ingredients jcsp lacks: PickOnDom,
sticky values and fast restarts.

## Decision (rejected)

Build all three in `DomWdegLubySearch`, behind switches, and keep any that wins on the benchmark
as a `SolverConfig` option:

- **PickOnDom**: a selector crediting the variables AC3 and the fixpoint narrowed in the failing
  propagation, recorded in order with repeats.
- **Sticky values**: the phase memory remembers every assignment, decisions and forced values
  alike, instead of only the deepest path
  ([ADR-0026](0026-solution-guided-phase-saving.md)).
- **Inner/outer restarts**: Choco's schedule, with no restart cap and no stagnation reset.

The three did not reproduce Choco's result. Binary branching was added as a fourth ingredient,
since it is the remaining structural difference between the two searches. Choco branches
`x = v` / `x ≠ v` and propagates the refutation; jcsp enumerates every value of `x` in one node.

## Measured

**On Slant**, no combination of the four solved Slant-04 or Slant-07 within 60s. With all four,
and branching restricted to declared variables, Slant-04 took about 60k conflicts without a
solution, against Choco's 1,765. Without that restriction, PickOnDom branched mostly on the
parser's reification indicators, which Choco's arm never branches on.

**Binary branching on the benchmark.** It was screened over the whole benchmark (`benchmark/`, 73
instances), 60s, seed 1, against the same build with the switch off:

| Answered | |
|---|---|
| Default | 67 |
| Binary branching, restart nogoods off | 59 |
| Binary branching with reduced nld-nogoods | 61 |

- **Restart nogoods** are unsound under binary branching as recorded today. The abandoned branch
  holds negative decisions that the recorded nogoods leave out. The second run records reduced
  nld-nogoods instead (Lecoutre, Sais, Tabary & Vidal, 2007): for each `x ≠ v` on the branch, the
  positive decisions above it plus `x = v`.
- **Gained:** NonTransitiveDice-15-15-4 only. Pentominoes-05-24 took 7s, against 53s by default.
- **Lost (seven):** AlmostMagic-03-070, Dominoes-35, GracefulGraph-K03-P08,
  NumberPartitioning-140, PegSolitaireTable, TilingRythmicCanons and TestScheduling-t050.
- **Speed:** on the 47 instances both answered in over a second, binary branching was 1.07×
  slower (geometric mean).

## Why it lost

The ablation identified what Choco's search needs on Slant, but reproducing it inside jcsp did not
transfer the result. Some differences remain untested, and no single one could be isolated:

- **Trail granularity.** Choco's trail includes events on its internal booleans and views. jcsp's
  trail holds 20-80 variables per failure.
- **Starting point.** Choco's first picks are random over all its variables, because every weight
  starts at zero. The two searches' traces can therefore not be aligned step by step.
- **Throughput.** jcsp spends about 50× longer per conflict, so matching Choco's search would only
  partly close the time gap.

Binary branching, the one ingredient tested on its own on the benchmark, loses six answers net.
The restart nogoods account for only two of the eight lost without them.

## Consequences

`DomWdegLubySearch` keeps d-way branching, dom/wdeg behind the cutset tier, Luby restarts and
deepest-path phase saving. None of the four ingredients becomes an option:

- Binary branching was measured to lose.
- PickOnDom did not win even Slant.
- Sticky values carry ADR-0026's measured trade-off.
- Inner/outer restarts helped nothing on their own.

The prototype is not kept. Should binary branching return, `Inference` would need an entry point
that propagates a narrowing rather than an assignment, and restart nogoods would need reduced
nld-nogoods.
