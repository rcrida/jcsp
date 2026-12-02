# 0077. Choose the variable heuristic per instance, at restarts

**Status**: Proposed

## Context

jcsp branches with one variable-ordering heuristic everywhere: dom/wdeg with last-conflict
(`DomWdegVariableSelector`), behind a cutset-first tier
([ADR-0066](0066-branch-on-a-small-cycle-cutset-first.md)). Some instances need something else, and
no fixed choice serves them all:

- TestScheduling and AlmostMagic-03-070 defeat dom/wdeg in both jcsp and Choco. On AlmostMagic,
  Choco's dom/wdeg finds no solution in 60s, while its round-robin strategy solves it in 0.43s
  ([ADR-0076](0076-a-scheduling-search-policy-measured-against-choco.md)).
- A round-robin policy adopted as the default lost 19 of the first 41 benchmark instances' answers
  (ADR-0076). Restricting branching to declared variables, tried in September 2026, failed the same
  way.

The literature treats this as per-instance algorithm selection. Two approaches fit a single-threaded
solver without a training corpus:

- **Per node** (Xia & Yap, AAAI 2018): a bandit picks the heuristic at every search node, rewarded
  by how small a subtree turns out. Over four heuristics on 363 instances from the 2009 competition
  (AbsCon, 1800s), it solved 323-328 against 311-314 for the single heuristics. The authors report
  higher overhead and call the results preliminary.
- **Per restart** (Wattez, Koriche, Lecoutre, Paparrizou & Tabary, ECAI 2020; Koriche, Lecoutre,
  Paparrizou & Wattez, IJCAI 2022): each restart run uses one heuristic, and its reward is the
  normalised size of the tree it pruned. The 2022 paper argues that the goal is to identify the best
  arm and commit, not to minimise regret, because a late run costs far more than an early one. Its
  Adaptive Single Tournament (AST) follows the Luby sequence's structure: short runs compare
  heuristics in pairs, longer runs replay the winner. Over 8 heuristics on 810 XCSP3 instances from
  the 2017-2019 competitions (ACE, Luby unit 150, 2400s), AST solved 553-557, UCB 550, a uniform
  random choice 547, the best single heuristic (chs) 528, and the oracle 574. They disabled
  last-conflict so as not to bias the comparison; whether arms shared constraint weights is not
  discussed.

## Decision (proposed)

Select the variable heuristic per restart run with AST, in `DomWdegLubySearch` first: its Luby
restarts and `AdaptiveVariableSelector.onRestart` already give the run boundaries. Branch-and-bound's
own runs ([ADR-0051](0051-fail-driven-restarts-for-branch-and-bound.md)) would follow if it pays.

Arms need to exist first. jcsp has dom/wdeg, its cutset-first tier, minimum remaining values and
random. The strongest single arms in the 2022 study, CHS and CACD, are absent, as are activity- and
impact-based search. Order of work:

1. Add CHS (conflict-history search) as a selector of its own, and measure it alone against dom/wdeg
   over the benchmark. It is worth a bandit only if it wins on instances dom/wdeg loses.
2. Add AST over dom/wdeg and CHS, rewarded by the run's normalised pruned tree size.
3. Consider further arms (CACD, a round-robin order) only once 1-2 pay.

## Open questions

- **Shared state:** dom/wdeg's constraint weights, the phase memory and restart nogoods are kept
  across runs. An arm could see weights another arm accumulated. Sharing them may help or bias the
  comparison.
- **Last-conflict:** jcsp builds it into dom/wdeg. The 2022 study disabled it for fairness; here it
  might have to be an arm property.
- **Reward:** jcsp's `SearchProgress` already estimates the explored fraction of the search space
  (ADR-0033), which may serve as the pruned-tree measure.
- **Restart policies:** the papers vary only the variable order. Choco's TestScheduling advantage
  also came from binary branching and short restarts (ADR-0076), which this would not capture.

## Consequences

- No default behaviour changes until an A/B over the benchmark, several seeds, shows the selection
  beating dom/wdeg alone; the 2022 study's margin (about 5% more solved) is the scale to expect.
- A run spent on a weaker arm is lost time on instances dom/wdeg already solves; AST bounds that by
  committing early, which is why it is preferred over UCB here.
