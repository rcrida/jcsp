package io.github.rcrida.jcsp.solver.optimization;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class LpGateTest {

    private static final double SHALLOW = 1.0;
    private static final double DEEP = LpGate.SHALLOW_WEIGHT / 2;

    /** A gate whose schedule never grows, so with one failure per node only the back-off decides. */
    private static LpGate patienceOnly(int patience) {
        return new LpGate(patience, 1, 1);
    }

    /** Runs {@code n} nodes, each after one failure, whose LP solve does not cut; returns how many solved. */
    private static int solvesOver(LpGate gate, int nodes) {
        int solves = 0;
        for (int i = 0; i < nodes; i++) {
            gate.failed();
            if (gate.solveThisNode(SHALLOW)) {
                solves++;
                gate.record(false);
            }
        }
        return solves;
    }

    @Test
    void beforeThePatienceStreak_everyNodeSolves() {
        LpGate gate = patienceOnly(4);
        assertThat(solvesOver(gate, 4)).isEqualTo(4);
    }

    @Test
    void afterThePatienceStreak_solvesOneNodeInPatience() {
        LpGate gate = patienceOnly(4);
        solvesOver(gate, 4);
        // Backed off: the next 4 nodes yield one solve, the retry probe.
        assertThat(solvesOver(gate, 4)).isEqualTo(1);
        assertThat(solvesOver(gate, 8)).isEqualTo(2);
    }

    @Test
    void aCutResetsToFullRate() {
        LpGate gate = patienceOnly(4);
        solvesOver(gate, 4);
        gate.failed();
        assertThat(gate.solveThisNode(SHALLOW)).isFalse();

        // Reach the retry probe and let it cut this time.
        do {
            gate.failed();
        } while (!gate.solveThisNode(SHALLOW));
        gate.record(true);

        assertThat(solvesOver(gate, 4)).isEqualTo(4);
    }

    @Test
    void aCutPartWayThroughAStreakPreventsBackingOff() {
        LpGate gate = patienceOnly(4);
        for (int i = 0; i < 3; i++) {
            gate.failed();
            assertThat(gate.solveThisNode(SHALLOW)).isTrue();
            gate.record(false);
        }
        gate.failed();
        assertThat(gate.solveThisNode(SHALLOW)).isTrue();
        gate.record(true);

        // The streak restarted, so a further patience-1 misses still must not back off.
        assertThat(solvesOver(gate, 3)).isEqualTo(3);
    }

    @Test
    void theMissStreakDoesNotRunAwayWhileBackedOff() {
        // record(false) is still called on every retry probe; the streak is capped at patience so it
        // cannot overflow or drift the retry rate over a long solve.
        LpGate gate = patienceOnly(2);
        assertThat(solvesOver(gate, 10_000)).isEqualTo(2 + (10_000 - 2) / 2);
    }

    @Test
    void alwaysSolvingNeverBacksOff() {
        // For a search where the LP bound is the only thing bounding a node, because the objective
        // has no expressible cut to keep the incumbent enforced: no schedule and no back-off.
        LpGate gate = LpGate.alwaysSolving();
        for (int i = 0; i < 10_000; i++) {
            assertThat(gate.solveThisNode(i % 2 == 0 ? SHALLOW : DEEP)).isTrue();
            gate.record(false);
        }
    }

    @Test
    void patienceOfOneBacksOffImmediately() {
        LpGate gate = patienceOnly(1);
        // Solves, misses, and from then on every node is a retry probe, so nothing is ever skipped.
        assertThat(solvesOver(gate, 5)).isEqualTo(5);
    }

    @Test
    void theFirstNodeOfEachBandSolvesAtOnce_thenWaitsForItsFailures() {
        LpGate gate = new LpGate(LpGate.PATIENCE, 2, 3);

        assertThat(gate.solveThisNode(SHALLOW)).isTrue();
        assertThat(gate.solveThisNode(DEEP)).isTrue();
        // Shallow K is now 2 and deep K 3: one failure is not enough for either.
        gate.failed();
        assertThat(gate.solveThisNode(SHALLOW)).isFalse();
        assertThat(gate.solveThisNode(DEEP)).isFalse();
        gate.failed();
        assertThat(gate.solveThisNode(SHALLOW)).isTrue();
        assertThat(gate.solveThisNode(DEEP)).isFalse();
        gate.failed();
        assertThat(gate.solveThisNode(DEEP)).isTrue();
    }

    @Test
    void aRestartMakesBothBandsDueAgain() {
        LpGate gate = new LpGate(LpGate.PATIENCE, 2, 3);
        gate.solveThisNode(SHALLOW);
        gate.solveThisNode(DEEP);
        assertThat(gate.solveThisNode(SHALLOW)).isFalse();

        gate.restarted();

        assertThat(gate.solveThisNode(SHALLOW)).isTrue();
        assertThat(gate.solveThisNode(DEEP)).isTrue();
    }

    @Test
    void theDefaultScheduleGrowsTheDeepBandFasterThanTheShallowOne() {
        LpGate gate = new LpGate();
        int shallow = 0;
        int deep = 0;
        for (int i = 0; i < 1_000; i++) {
            gate.failed();
            if (gate.solveThisNode(SHALLOW)) {
                shallow++;
                gate.record(true);
            }
            if (gate.solveThisNode(DEEP)) {
                deep++;
                gate.record(true);
            }
        }
        assertThat(deep).isLessThan(shallow).isGreaterThan(0);
    }
}
