package io.github.rcrida.jcsp.solver.optimization;

import io.github.rcrida.jcsp.solver.LinearObjective;

/**
 * Decides whether a search node should spend an LP solve on its bound: a schedule paced by the
 * search's failures, and a back-off once the LP has stopped earning it.
 * <p>
 * The schedule (<a href="../../../../../../../docs/adr/0088-a-sparse-lp-schedule-backed-by-stale-dual-certificates.md">ADR-0088</a>)
 * keeps one counter of failed candidates for shallow nodes, those holding at least {@link
 * #SHALLOW_WEIGHT} of the search space, and one for deep nodes. A node solves once its band has seen
 * {@code K} failures since that band's last solve; {@code K} starts at 1 and grows by {@link
 * #SHALLOW_GROWTH} or {@link #DEEP_GROWTH} per solve, and both bands start over at every restart. A
 * node the schedule skips is still bounded and filtered, by the last certificate solved above it.
 * <p>
 * {@link BranchAndBoundSolver} solves one LP per node when its objective is a {@link
 * LinearObjective} (<a href="../../../../../../../docs/adr/0009-joint-continuous-discrete-optimization.md">ADR-0009</a>),
 * and on some problems that bound never prunes anything at all, while accounting for most of the
 * solve. Others depend on it, and lose orders of magnitude in nodes without it -- see
 * <a href="../../../../../../../docs/adr/0046-adaptive-lp-gate-keyed-on-cut-rate.md">ADR-0046</a>
 * for both censuses.
 * <p>
 * So the back-off is keyed on the one signal that distinguishes them: a streak of solves that
 * failed to cut. Until {@link #PATIENCE} consecutive solves have all failed, every node the schedule
 * picks solves. After that the LP runs on one such node in {@link #PATIENCE}, which is enough to
 * notice if it starts cutting again — any cut resets the gate to full rate immediately. A problem
 * whose LP prunes regularly therefore never reaches the streak and is untouched, while one whose
 * LP is dead weight pays about a {@link #PATIENCE}th of the cost.
 * <p>
 * Skipping a bound is always sound: it forgoes pruning, never admits anything. It is only
 * <em>affordable</em> because the incumbent stays enforced regardless, by {@link
 * BranchAndBoundSolver#applyObjectiveCut} applying it as a propagated constraint before the node is
 * branched (ADR-0029). Where there is no such cut to fall back on, a skipped node has no bound at
 * all, so those searches get {@link #alwaysSolving} instead. What a skipped node also forgoes is the
 * LP's most-fractional branching hint, falling back to the configured variable selector.
 * <p>
 * Per-search state, so one is created per {@link BranchAndBoundSolver#getSolutions} call and
 * threaded through the search exactly as the {@link
 * io.github.rcrida.jcsp.solver.backtrackingsearch.selector.AdaptiveVariableSelector} is, for the same
 * reason: two solves from one solver must not share one.
 */
final class LpGate {

    /**
     * Consecutive non-cutting solves tolerated before backing off, and afterwards the reciprocal of
     * the rate the LP is retried at. One constant rather than separate patience/backoff/cap knobs,
     * which is what an earlier adaptive-gate attempt was rejected for
     * (<a href="../../../../../../../docs/adr/0025-lp-model-reuse-across-search-nodes.md">ADR-0025</a>).
     * <p>
     * 128 because the win does not depend on it while the protection does: an instance whose LP
     * prunes regularly cannot accumulate 128 consecutive misses, so the gate provably never engages
     * there, while a dead LP pays 128 solves against the hundreds of thousands it would otherwise
     * run. Swept against both signals -- see
     * <a href="../../../../../../../docs/adr/0046-adaptive-lp-gate-keyed-on-cut-rate.md">ADR-0046</a>
     * for the figures; do not change it without re-measuring both.
     */
    static final int PATIENCE = 128;

    /** The search-space share at or above which a node counts as shallow. */
    static final double SHALLOW_WEIGHT = 0x1p-10;

    /** Factor by which the shallow band's {@code K} grows per solve. */
    static final double SHALLOW_GROWTH = 1.01;

    /** Factor by which the deep band's {@code K} grows per solve. */
    static final double DEEP_GROWTH = 1.1;

    private final int patience;
    private final double shallowGrowth;
    private final double deepGrowth;
    private int missStreak;
    private int skipped;
    /** Each band's {@code K}: a band is due once its failures reach it, so in effect at {@code ⌈K⌉}. */
    private final double[] due = {1, 1};
    /** Each band's failures since its last solve, starting due so each band's first node solves. */
    private final double[] failures = {1, 1};

    LpGate() {
        this(PATIENCE);
    }

    /** Explicit patience, so this policy can be exercised without a 128-node run-up. */
    LpGate(int patience) {
        this(patience, SHALLOW_GROWTH, DEEP_GROWTH);
    }

    /** Explicit patience and schedule growth, so each policy can be exercised on its own. */
    LpGate(int patience, double shallowGrowth, double deepGrowth) {
        this.patience = patience;
        this.shallowGrowth = shallowGrowth;
        this.deepGrowth = deepGrowth;
    }

    /**
     * A gate that never backs off, for a search where the LP bound is the <em>only</em> thing
     * bounding a node: backing off is sound only because the incumbent stays enforced by the
     * objective cut, and an objective with no expressible cut (see {@link
     * ObjectiveCut#isExpressible}) has nothing to stay enforced by. Expressed as unreachable
     * patience rather than a flag, so there is one policy here rather than two.
     */
    static LpGate alwaysSolving() {
        return new LpGate(Integer.MAX_VALUE);
    }

    /** A failed candidate in the search this gate serves. */
    void failed() {
        failures[0]++;
        failures[1]++;
    }

    /** A restart of the search this gate serves: both bands are due again at once. */
    void restarted() {
        due[0] = due[1] = 1;
        failures[0] = failures[1] = 1;
    }

    /**
     * Whether a node holding {@code weight} of the search space should solve the LP. Call exactly
     * once per node, and report the outcome to {@link #record} when it returns {@code true}. A gate
     * that never backs off solves at every node.
     */
    boolean solveThisNode(double weight) {
        if (patience == Integer.MAX_VALUE) {
            return true;
        }
        int band = weight >= SHALLOW_WEIGHT ? 0 : 1;
        if (failures[band] < due[band] || !backOffAllows()) {
            return false;
        }
        failures[band] = 0;
        due[band] *= band == 0 ? shallowGrowth : deepGrowth;
        return true;
    }

    /**
     * Whether the back-off lets a node the schedule picked solve, advancing its skip counter when it
     * does not. A picked node it declines leaves its band due, so the next node of that band asks
     * again.
     */
    private boolean backOffAllows() {
        if (missStreak < patience) {
            return true;
        }
        if (++skipped >= patience) {
            skipped = 0;
            return true;
        }
        return false;
    }

    /** Feeds back whether the LP solve this node just ran pruned it. */
    void record(boolean cut) {
        if (cut) {
            missStreak = 0;
            skipped = 0;
        } else if (missStreak < patience) {
            missStreak++;
        }
    }
}
