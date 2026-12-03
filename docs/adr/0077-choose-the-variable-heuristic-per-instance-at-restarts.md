# 0077. Choose the variable heuristic per instance, at restarts

**Status**: Rejected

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

## Decision (rejected)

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

## Measured

Steps 1 and 2 were built as prototypes and A/B tested over the whole benchmark (`benchmark/`, 73
instances), 60s, seeds 1-3, each arm alongside the default:

| Answered | seed 1 | seed 2 | seed 3 | any seed |
|---|---|---|---|---|
| Default (dom/wdeg behind the cutset tier) | 66 | 64 | 63 | 68 |
| CHS alone | 62 | 59 | 60 | 67 |
| Tournament over the two | 59 | 61 | 59 | 64 |

- **CHS** used Choco 6.0.2's constants (step 0.4 decaying to 0.06, D 10⁻⁴, decay 0.995 on
  stagnation), kept last-conflict and the tie-break, and credited conflicts the way dom/wdeg does
  (the decision variable's active constraints; see
  [ADR-0078](0078-credit-the-constraint-that-failed.md)). It is weaker alone but complementary: it
  alone solved NonTransitiveDice-15-15-4 (3 of 3 seeds), MagicHexagon-05-0006 (3 of 3, against 1)
  and Slant-03, and dom/wdeg alone Pb-fpga40-38 (3 of 3), RotatingRostering, Dominoes,
  BlockedQueens, FRB and NumberPartitioning. Picking the better arm per instance and seed after the
  fact would have answered 70, 67 and 66: a ceiling of 3-4 answers per seed.
- **The tournament** ran in `DomWdegLubySearch` only (so in the satisfaction chain and B&B's
  seeder and probes, not B&B's own runs). Luby's unit-length runs alternated between the arms;
  every longer run played the arm whose unit runs had scored the higher mean; a run's score was the
  search space its refuted values cut off, as a log-scale share of its root's. Both arms heard every
  conflict, restart and stagnation. It won NonTransitiveDice (3 of 3, in 6-8s) and Fischer-05-06
  (3 of 3, against 2), and lost 13 instances on at least one seed the default answered, among them
  BlockedQueens, RotatingRostering, PegSolitaireTable, AlmostMagic-03-070, Pentominoes-05-24 and
  TestScheduling-t050.

## Why it lost

The score picked the wrong arm where dom/wdeg is the better one. On instances the tournament lost,
CHS played twice as many runs as dom/wdeg (BlockedQueens 384:190, PegSolitaireTable 705:348), which
means it held the long runs; on RotatingRostering the two traded the lead (195:186). A unit run of
100 fails measures how fast a heuristic refutes near the root, and that does not predict which one
finds a solution in a long run. Where few runs fit in the time (NumberPartitioning-140, 15 runs),
the unit runs spent on CHS alone cost the default's answer.

## Consequences

dom/wdeg behind the cutset tier stays the only heuristic. The ceiling a perfect choice between it
and CHS offers, 3-4 answers per seed, is smaller than what this scoring loses, so a second heuristic
is not worth adding until there is a way to tell, early in a solve, which one to commit to. The
prototypes (`ChsVariableSelector`, `TournamentSelector`) are not kept.
