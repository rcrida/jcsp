package io.github.rcrida.jcsp.domains;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PropagatorStatesTest {

    private record Marker(String name) implements PropagatorState {
        @Override
        public Marker copy() {
            return new Marker(name);
        }
    }

    private final PropagatorStates.Owner owner = new PropagatorStates.Owner();
    private final PropagatorStates.Key<Marker> key = new PropagatorStates.Key<>(owner, "count", 3);
    private final PropagatorStates.Key<Marker> otherKey = new PropagatorStates.Key<>(owner, "sum", 2);

    @Test
    void put_filesByKeyAndPosition() {
        PropagatorStates run = PropagatorStates.forRun(owner);
        assertThat(run.owner()).isSameAs(owner);
        assertThat(run.get(key, 0)).isNull();
        Marker a = new Marker("a"), b = new Marker("b");
        run.put(key, 0, a);
        run.put(key, 2, b);
        assertThat(run.get(key, 0)).isSameAs(a);
        assertThat(run.get(key, 1)).isNull();
        assertThat(run.get(key, 2)).isSameAs(b);
        assertThat(run.get(otherKey, 0)).isNull();
    }

    @Test
    void clear_dropsOnlyThatKeysStates() {
        PropagatorStates run = PropagatorStates.forRun(owner);
        run.clear(key);
        run.put(key, 0, new Marker("a"));
        run.put(otherKey, 0, new Marker("b"));
        run.clear(key);
        assertThat(run.get(key, 0)).isNull();
        assertThat(run.get(otherKey, 0)).isNotNull();
    }

    @Test
    void handOver_withoutABaseOfTheSameOwner_isTheRunItself() {
        PropagatorStates run = PropagatorStates.forRun(owner);
        assertThat(run.handOver(null)).isSameAs(run);
        PropagatorStates foreign = PropagatorStates.forRun(new PropagatorStates.Owner()).handOver(null);
        PropagatorStates second = PropagatorStates.forRun(owner);
        assertThat(second.handOver(foreign)).isSameAs(second);
    }

    @Test
    void handOver_overlaysTheRunsStatesOnTheBases() {
        Marker kept = new Marker("kept"), replaced = new Marker("replaced"), other = new Marker("other");
        PropagatorStates first = PropagatorStates.forRun(owner);
        first.put(key, 0, kept);
        first.put(key, 1, replaced);
        first.put(otherKey, 1, other);
        PropagatorStates base = first.handOver(null);

        Marker fresh = new Marker("fresh");
        PropagatorStates run = PropagatorStates.forRun(owner);
        run.put(key, 1, fresh);
        PropagatorStates derived = run.handOver(base);

        assertThat(derived.get(key, 0)).isSameAs(kept);
        assertThat(derived.get(key, 1)).isSameAs(fresh);
        assertThat(derived.get(key, 2)).isNull();
        assertThat(derived.get(otherKey, 1)).isSameAs(other);
        assertThat(base.get(key, 1)).as("the base is unchanged").isSameAs(replaced);
    }

    @Test
    void handOver_aRunKeyNewToTheBaseSupersedesTheBasesKeyForTheSamePropagator() {
        PropagatorStates first = PropagatorStates.forRun(owner);
        first.put(key, 0, new Marker("stale"));
        PropagatorStates base = first.handOver(null);

        PropagatorStates.Key<Marker> rebuilt = new PropagatorStates.Key<>(owner, "count", 4);
        PropagatorStates run = PropagatorStates.forRun(owner);
        Marker current = new Marker("current");
        run.put(rebuilt, 3, current);
        PropagatorStates derived = run.handOver(base);

        assertThat(derived.get(key, 0)).isNull();
        assertThat(derived.get(rebuilt, 3)).isSameAs(current);
    }

    @Test
    void put_refusesAHandedOverInstanceAndAnotherGraphsKey() {
        PropagatorStates run = PropagatorStates.forRun(owner);
        var foreign = new PropagatorStates.Key<Marker>(new PropagatorStates.Owner(), "count", 1);
        assertThatThrownBy(() -> run.put(foreign, 0, new Marker("x"))).isInstanceOf(AssertionError.class);
        run.handOver(null);
        assertThatThrownBy(() -> run.put(key, 0, new Marker("x"))).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> run.clear(key)).isInstanceOf(AssertionError.class);
    }
}
