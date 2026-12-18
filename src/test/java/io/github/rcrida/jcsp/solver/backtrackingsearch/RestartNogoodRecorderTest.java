package io.github.rcrida.jcsp.solver.backtrackingsearch;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RestartNogoodRecorderTest {

    private static final Variable.Factory F = new Variable.Factory();
    private static final Variable<Integer> X = F.create("x");
    private static final Variable<Integer> Y = F.create("y");
    private static final Variable<Integer> Z = F.create("z");

    private record Level(Variable<?> getVariable, List<?> getCandidates, int getEntered)
            implements RestartNogoodRecorder.Branch {}

    private static ConstraintSatisfactionProblem csp() {
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 3))
                .variableDomain(Y, IntRangeDomain.of(1, 3))
                .variableDomain(Z, IntRangeDomain.of(1, 3))
                .build();
    }

    @Test
    void recordsEachRefutedCandidateUnderTheDecisionsAboveIt() {
        NogoodStore store = new NogoodStore();
        Statistics statistics = new Statistics();
        var recorder = new RestartNogoodRecorder(RestartNogoods.always(8), store, statistics, SolverListener.NONE);

        // x: 1 refuted, now inside 2. y (under x=2): inside 1, nothing refuted. z (under x=2, y=1):
        // 1 refuted, 2 has just failed -- the top level's current candidate counts.
        recorder.record(List.of(
                new Level(X, List.of(1, 2, 3), 2),
                new Level(Y, List.of(1, 2, 3), 1),
                new Level(Z, List.of(1, 2, 3), 2)));

        assertThat(store.apply(csp()).getConstraints()).containsExactlyInAnyOrder(
                GroundNogoodConstraint.of(Map.of(X, 1)),
                GroundNogoodConstraint.of(Map.of(X, 2, Y, 1, Z, 1)),
                GroundNogoodConstraint.of(Map.of(X, 2, Y, 1, Z, 2)));
        assertThat(statistics.getNogoodsLearned()).isEqualTo(3);
    }

    @Test
    void citesNoMoreThanMaxArityDecisions() {
        NogoodStore store = new NogoodStore();
        var recorder = new RestartNogoodRecorder(RestartNogoods.always(1), store, new Statistics(), SolverListener.NONE);

        recorder.record(List.of(new Level(X, List.of(1, 2), 2), new Level(Y, List.of(1, 2), 2)));

        assertThat(store.apply(csp()).getConstraints()).containsExactly(GroundNogoodConstraint.of(Map.of(X, 1)));
    }
}
