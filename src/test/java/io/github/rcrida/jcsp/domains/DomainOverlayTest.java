package io.github.rcrida.jcsp.domains;

import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DomainOverlayTest {
    final Variable.Factory F = new Variable.Factory();

    private static Map<Variable<?>, Domain<?>> base(Variable<?> a, Domain<?> da, Variable<?> b, Domain<?> db) {
        Map<Variable<?>, Domain<?>> map = new LinkedHashMap<>();
        map.put(a, da);
        map.put(b, db);
        return map;
    }

    @Test
    void isOver_isTrueOnlyForTheBaseItself() {
        Map<Variable<?>, Domain<?>> base = new HashMap<>();
        DomainOverlay overlay = DomainOverlay.of(base, new HashMap<>());
        assertThat(overlay.isOver(base)).isTrue();
        assertThat(overlay.isOver(new HashMap<>())).isFalse();
    }

    @Test
    void runStates_areKeptForOneOwnerAndBegunAfreshForAnother() {
        DomainOverlay overlay = DomainOverlay.of(new HashMap<>(), new HashMap<>());
        assertThat(overlay.collectedStates()).isNull();
        var owner = new PropagatorStates.Owner();
        PropagatorStates first = overlay.runStates(owner);
        assertThat(overlay.runStates(owner)).isSameAs(first);
        assertThat(overlay.collectedStates()).isSameAs(first);
        var other = new PropagatorStates.Owner();
        assertThat(overlay.runStates(other).owner()).isSameAs(other);
    }

    @Test
    void get_variableWithAnUpdate_readsTheUpdate() {
        Variable<Integer> x = F.create("x"), y = F.create("y");
        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        updates.put(x, IntRangeDomain.of(2, 3));
        Map<Variable<?>, Domain<?>> overlay =
                DomainOverlay.of(base(x, IntRangeDomain.of(1, 9), y, IntRangeDomain.of(4, 6)), updates);
        assertThat(overlay.get(x)).isEqualTo(IntRangeDomain.of(2, 3));
    }

    @Test
    void get_variableWithoutAnUpdate_fallsThroughToTheBase() {
        Variable<Integer> x = F.create("x"), y = F.create("y");
        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        updates.put(x, IntRangeDomain.of(2, 3));
        Map<Variable<?>, Domain<?>> overlay =
                DomainOverlay.of(base(x, IntRangeDomain.of(1, 9), y, IntRangeDomain.of(4, 6)), updates);
        assertThat(overlay.get(y)).isEqualTo(IntRangeDomain.of(4, 6));
    }

    @Test
    void get_variableInNeitherMap_isNull() {
        Variable<Integer> x = F.create("x"), y = F.create("y"), absent = F.create("absent");
        Map<Variable<?>, Domain<?>> overlay =
                DomainOverlay.of(base(x, IntRangeDomain.of(1, 9), y, IntRangeDomain.of(4, 6)), new HashMap<>());
        assertThat(overlay.get(absent)).isNull();
    }

    /** The updates map is read live, so narrowing after construction is visible through the view. */
    @Test
    void get_updateRecordedAfterConstruction_isVisible() {
        Variable<Integer> x = F.create("x"), y = F.create("y");
        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        Map<Variable<?>, Domain<?>> overlay =
                DomainOverlay.of(base(x, IntRangeDomain.of(1, 9), y, IntRangeDomain.of(4, 6)), updates);
        assertThat(overlay.get(x)).isEqualTo(IntRangeDomain.of(1, 9));
        updates.put(x, IntRangeDomain.of(7, 7));
        assertThat(overlay.get(x)).isEqualTo(IntRangeDomain.of(7, 7));
    }

    @Test
    void entrySet_mergesUpdatesOverTheBase() {
        Variable<Integer> x = F.create("x"), y = F.create("y");
        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        updates.put(x, IntRangeDomain.of(2, 3));
        Map<Variable<?>, Domain<?>> overlay =
                DomainOverlay.of(base(x, IntRangeDomain.of(1, 9), y, IntRangeDomain.of(4, 6)), updates);
        assertThat(overlay).containsOnly(
                Map.entry(x, IntRangeDomain.of(2, 3)),
                Map.entry(y, IntRangeDomain.of(4, 6)));
    }

    @Test
    void eventsSinceBase_areAnyUnlessTracked() {
        Variable<Integer> x = F.create("x"), y = F.create("y");
        Map<Variable<?>, Domain<?>> updates = new HashMap<>(Map.of(x, IntRangeDomain.of(2, 5)));
        DomainOverlay untracked = DomainOverlay.of(base(x, IntRangeDomain.of(1, 5), y, IntRangeDomain.of(1, 5)), updates);
        assertThat(untracked.tracksEvents()).isFalse();
        assertThat(untracked.eventsSinceBase(x)).isEqualTo(DomainEvent.ANY);
    }

    @Test
    void eventsSinceBase_areTheDiffsExceptForDeclaredOrUnchangedVariables() {
        Variable<Integer> x = F.create("x"), y = F.create("y"), z = F.create("z");
        Map<Variable<?>, Domain<?>> base = base(x, IntRangeDomain.of(1, 5), y, IntRangeDomain.of(1, 5));
        base.put(z, IntRangeDomain.of(1, 5));
        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        updates.put(x, IntRangeDomain.of(2, 5));
        updates.put(y, IntRangeDomain.of(1, 4));
        DomainOverlay overlay = DomainOverlay.of(base, updates, Set.of(y));
        assertThat(overlay.tracksEvents()).isTrue();
        assertThat(overlay.eventsSinceBase(x)).isEqualTo(DomainEvent.REMOVE | DomainEvent.MIN);
        assertThat(overlay.eventsSinceBase(y)).isEqualTo(DomainEvent.ANY);
        assertThat(overlay.eventsSinceBase(z)).isEqualTo(DomainEvent.ANY);
    }
}
