package io.github.rcrida.jcsp.search;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NogoodStoreTest {

    private final Variable.Factory VF = new Variable.Factory();
    private final Variable<Integer> X = VF.create("x");
    private final Variable<Integer> Y = VF.create("y");
    private final Variable<Integer> Z = VF.create("z");

    private NogoodConstraint nogood(Map<Variable<?>, Object> forbidden) {
        return GroundNogoodConstraint.of(forbidden);
    }

    private ConstraintSatisfactionProblem csp() {
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 3))
                .variableDomain(Y, IntRangeDomain.of(1, 3))
                .variableDomain(Z, IntRangeDomain.of(1, 3))
                .build();
    }

    private ConstraintSatisfactionProblem cspWithVariableCount(int count) {
        var builder = ConstraintSatisfactionProblem.builder();
        for (int i = 0; i < count; i++) {
            builder.variableDomain(VF.create("v" + i), IntRangeDomain.of(1, 3));
        }
        return builder.build();
    }

    @Test
    void emptyStoreAppliesToCspUnchanged() {
        NogoodStore store = new NogoodStore();
        var csp = csp();
        assertThat(store.apply(csp)).isSameAs(csp);
    }

    @Test
    void sizeReflectsRecordedNogoods() {
        NogoodStore store = new NogoodStore();
        assertThat(store.size()).isZero();
        store.record(nogood(Map.of(X, 1)));
        assertThat(store.size()).isEqualTo(1);
        store.record(nogood(Map.of(Y, 2)));
        assertThat(store.size()).isEqualTo(2);
    }

    @Test
    void recordingTheSameNogoodTwiceDoesNotGrowSize() {
        // GroundNogoodConstraint has value-based equality on its forbidden map, and the store is
        // Set-backed, so re-deriving the same nogood (e.g. independently in two branches) collapses
        // into one entry.
        NogoodStore store = new NogoodStore();
        store.record(nogood(Map.of(X, 1, Y, 2)));
        store.record(nogood(Map.of(X, 1, Y, 2)));
        assertThat(store.size()).isEqualTo(1);
    }

    @Test
    void applyAddsNogoodConstraintToCsp() {
        NogoodStore store = new NogoodStore();
        store.record(nogood(Map.of(X, 1, Y, 2)));
        var augmented = store.apply(csp());
        assertThat(augmented.getConstraints()).contains(nogood(Map.of(X, 1, Y, 2)));
    }

    @Test
    void applyIsIdempotentAcrossRepeatedCalls() {
        // Simulates re-applying at every search node without needing to track what's already
        // present: applying twice in a row must not throw or duplicate anything visible.
        NogoodStore store = new NogoodStore();
        store.record(nogood(Map.of(X, 1)));
        var csp = csp();
        var once = store.apply(csp);
        var twice = store.apply(once);
        assertThat(twice.getConstraints()).isEqualTo(once.getConstraints());
    }

    @Test
    void equalsAndHashCodeExcludeMutableSet() {
        NogoodStore a = new NogoodStore();
        NogoodStore b = new NogoodStore();
        a.record(nogood(Map.of(X, 1)));
        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void constructorRejectsNonPositiveMaxNogoods() {
        assertThatThrownBy(() -> new NogoodStore(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NogoodStore(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void forProblemFloorsAtMinimumForSmallProblems() {
        // 20 (budget per variable) * 2 variables = 40, below the 50 floor.
        assertThat(NogoodStore.forProblem(cspWithVariableCount(2)).getMaxNogoods()).isEqualTo(50);
    }

    @Test
    void forProblemScalesWithVariableCountForLargeProblems() {
        // 20 (budget per variable) * 30 variables = 600, above the 50 floor.
        assertThat(NogoodStore.forProblem(cspWithVariableCount(30)).getMaxNogoods()).isEqualTo(600);
    }

    @Test
    void recordingBeyondCapEvictsLargestArityNogoodFirst() {
        // Cap of 2: a 3-variable nogood recorded first, then two 1-variable ones. The third
        // record() call pushes size to 3, evicting the largest-arity (3-variable) nogood even
        // though it was recorded earliest -- arity, not recency, drives eviction.
        NogoodStore store = new NogoodStore(2);
        store.record(nogood(Map.of(X, 1, Y, 1, Z, 1)));
        store.record(nogood(Map.of(X, 2)));
        store.record(nogood(Map.of(Y, 2)));

        assertThat(store.size()).isEqualTo(2);
        var constraints = store.apply(csp()).getConstraints();
        assertThat(constraints).doesNotContain(nogood(Map.of(X, 1, Y, 1, Z, 1)));
        assertThat(constraints).contains(nogood(Map.of(X, 2)));
        assertThat(constraints).contains(nogood(Map.of(Y, 2)));
    }

    @Test
    void amongEqualArityEvictionTakesTheOldestFirst() {
        // Every order of recording: whichever came first goes, whatever the nogoods' hash order.
        List<NogoodConstraint> three = List.of(nogood(Map.of(X, 1)), nogood(Map.of(Y, 1)), nogood(Map.of(Z, 1)));
        for (List<Integer> order : List.of(List.of(0, 1, 2), List.of(1, 2, 0), List.of(2, 0, 1),
                List.of(2, 1, 0), List.of(0, 2, 1), List.of(1, 0, 2))) {
            NogoodStore store = new NogoodStore(2);
            order.forEach(i -> store.record(three.get(i)));

            assertThat(store.apply(csp()).getConstraints()).as("order %s", order)
                    .doesNotContain(three.get(order.get(0)))
                    .contains(three.get(order.get(1)), three.get(order.get(2)));
        }
    }

    @Test
    void recordAllKeepsTheSameNogoodsAsRecordingEachInTurn() {
        List<NogoodConstraint> batch = List.of(nogood(Map.of(X, 1, Y, 1, Z, 1)), nogood(Map.of(X, 2)),
                nogood(Map.of(Y, 2, Z, 2)), nogood(Map.of(Y, 3)), nogood(Map.of(Z, 3)));
        NogoodStore oneByOne = new NogoodStore(3);
        batch.forEach(oneByOne::record);
        NogoodStore together = new NogoodStore(3);
        together.recordAll(batch);

        assertThat(together.size()).isEqualTo(3);
        assertThat(together.apply(csp()).getConstraints())
                .containsExactlyInAnyOrderElementsOf(oneByOne.apply(csp()).getConstraints());
    }

    @Test
    void recordAllOfNothingNewLeavesTheStoreAsItWas() {
        NogoodStore store = new NogoodStore(2);
        store.record(nogood(Map.of(X, 1)));

        store.recordAll(List.of(nogood(Map.of(X, 1))));
        store.recordAll(List.of());

        assertThat(store.size()).isEqualTo(1);
        assertThat(store.apply(csp()).getConstraints()).containsExactly(nogood(Map.of(X, 1)));
    }

    @Test
    void evictedNogoodIsNotAppliedAfterEviction() {
        // apply() always reflects the current nogood set, so an evicted nogood must not reappear
        // even after an earlier apply() call already observed it present.
        NogoodStore store = new NogoodStore(2);
        store.record(nogood(Map.of(X, 1, Y, 1, Z, 1)));
        store.record(nogood(Map.of(X, 2)));
        store.apply(csp()); // observes the 3-variable nogood while it is still present

        store.record(nogood(Map.of(Y, 2))); // pushes size to 3, evicting the 3-variable nogood

        var constraints = store.apply(csp()).getConstraints();
        assertThat(constraints).doesNotContain(nogood(Map.of(X, 1, Y, 1, Z, 1)));
    }

    @Test
    void clearForgetsEverythingRecordedSoFar() {
        // For an owner whose nogoods were only valid under a bound it is about to drop -- see
        // BranchAndBoundSolver#nogoodStore.
        NogoodStore store = new NogoodStore();
        store.record(nogood(Map.of(X, 1, Y, 2)));
        var csp = csp();

        store.clear();

        assertThat(store.size()).isZero();
        assertThat(store.apply(csp)).as("an emptied store applies as an empty one does").isSameAs(csp);
    }

    @Test
    void removeForgetsOnlyTheNamedNogoodsAndTheirIndexEntries() {
        NogoodStore store = new NogoodStore();
        var keptOnX = nogood(Map.of(X, 1));
        var forgottenOnX = nogood(Map.of(X, 2, Y, 2));
        var notRecorded = nogood(Map.of(Z, 3));
        store.record(keptOnX);
        store.record(forgottenOnX);

        store.remove(java.util.List.of(forgottenOnX, notRecorded));

        var augmented = store.apply(csp());
        assertThat(store.size()).isEqualTo(1);
        assertThat(augmented.getNogoods()).containsExactly(keptOnX);
        assertThat(augmented.getNogoodsByVariable().get(X)).containsExactly(keptOnX);
        assertThat(augmented.getNogoodsByVariable().get(Y)).isEmpty();
    }

    @Test
    void applyAttachesByVariableIndexToCsp() {
        NogoodStore store = new NogoodStore();
        var xOnly = nogood(Map.of(X, 1));
        store.record(xOnly);
        var augmented = store.apply(csp());
        assertThat(augmented.getNogoodsByVariable()).containsEntry(X, java.util.Set.of(xOnly));
    }

    @Test
    void byVariableIndexAccumulatesMultipleNogoodsSharingAVariable() {
        // Exercises computeIfAbsent's "entry already present" branch: X already has an index entry
        // from the first record() call, so the second must add to it rather than replace it.
        NogoodStore store = new NogoodStore();
        var first = nogood(Map.of(X, 1));
        var second = nogood(Map.of(X, 2, Y, 1));
        store.record(first);
        store.record(second);
        var augmented = store.apply(csp());
        assertThat(augmented.getNogoodsByVariable()).containsEntry(X, java.util.Set.of(first, second));
        assertThat(augmented.getNogoodsByVariable()).containsEntry(Y, java.util.Set.of(second));
    }

    @Test
    void evictionRemovesNogoodFromByVariableIndex() {
        NogoodStore store = new NogoodStore(2);
        var evicted = nogood(Map.of(X, 1, Y, 1, Z, 1));
        store.record(evicted);
        store.record(nogood(Map.of(X, 2)));
        store.record(nogood(Map.of(Y, 2))); // pushes size to 3, evicting `evicted`

        var augmented = store.apply(csp());
        assertThat(augmented.getNogoodsByVariable().get(Z)).isEmpty();
        assertThat(augmented.getNogoodsByVariable().get(X)).doesNotContain(evicted);
        assertThat(augmented.getNogoodsByVariable().get(Y)).doesNotContain(evicted);
    }

    @Test
    void emptyStoreLeavesNogoodsByVariableAbsent() {
        NogoodStore store = new NogoodStore();
        assertThat(store.apply(csp()).getNogoodsByVariable()).isNull();
    }
}
