# 0083. Search depth lives on the heap

**Status**: Accepted

## Context

A depth-first search is as deep as the decisions on its current path. `DomWdegLubySearch.getSolution` already walked
an explicit stack of frames, after a recursion of one call per decision overflowed a default 2MB thread stack at
about 3,500 variables. Two searches still recursed:

- `BranchAndBoundSolver`, one `flatMap` per level, each level running its subtree inside the frames of every level
  above it, about fifteen frames a level.
- `DomWdegLubySearch.getSolutions`, the same shape.

`PSP1-003_mini_c23` overflowed B&B's stack after its first solution. Its deepest path is about 4,500 decisions: some
200–450 on the machine state `y`, which force production and stock, then about 4,160 on changeover flags `c` that the
model constrains from one side only (`y[t-1][i] ∧ y[t][j] → c[t][i][j]`), so that with `y` fixed each is free but for
its cost and forces nothing. That depth is the model's, not a branching mistake. [ADR-0076](0076-a-scheduling-search-policy-measured-against-choco.md)
had already found B&B overflowing under binary branching on `TestScheduling-t100`.

## Decision

`search.DepthFirst` walks a search whose levels are streams over an explicit stack on the heap. A level yields
`Step`s: a value found, or the stream of a level to descend into, which the walker pushes rather than recursing into.
Each level is still pulled one step at a time and closed when exhausted, as `flatMap` would pull and close it, so
the order of side effects (rejections, failures, `takeWhile` cutoffs, progress completion on close) is unchanged.
Levels still open when the flattened stream is closed, or when a level throws, are closed innermost first.

B&B's `search`, `searchCut` and `searchValues` return a level's steps; its runs are the flattened streams.
`DomWdegLubySearch.searchStream` likewise. A search's depth is then bounded by the heap.

## Alternatives

- **A larger thread stack.** `Xcsp3ProblemRunner` could solve on a thread with a stack of hundreds of megabytes.
  That fixes the command line only: a library caller on an ordinary thread overflows as before, and a
  `StackOverflowError` mid-solve is not something a caller can recover a search from.
- **A hand-written frame per search,** as `searchOne` has. The walker keeps each search's level as the stream
  pipeline it already was, so the change to either search is to what a level returns, not to how it is written.

## Measurements

The 37 bundled optimization instances proved within 60s (from `competition/`, `series/` and `benchmark/`), seed
20260830, before and after: the same nodes, backtracks and restarts on every one, and 192.8s → 192.5s in total.
One instance, `GolombRuler-09-a3`, first differed (211,356 against 211,728 nodes), but the old build gives 211,728
too when rerun: the old build varies between runs on that instance, not the new one.

`PSP1-003_mini_c23`, 60s, default stack: a `StackOverflowError` after the first solution before; five improving
solutions, the last costing 17,002, after.

## Consequences

- No search in either chain recurses per decision. `BacktrackingSearch`, `SetBranchingSolver` and
  `BisectionConditioningSolver` still do; none is known to reach that depth, and each can adopt `DepthFirst` if one does.
- A new search written as one stream per level should yield `Step`s rather than `flatMap` its children.
- `SmallStack` (test sources) runs a test on a 256KB stack, so a depth test fails without the walker at a depth
  cheap enough to build, whatever the JVM's default stack size.
