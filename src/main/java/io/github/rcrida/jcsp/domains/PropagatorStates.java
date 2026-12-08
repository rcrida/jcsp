package io.github.rcrida.jcsp.domains;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/**
 * The {@link PropagatorState}s incremental propagators derived from one set of domains, kept with
 * those domains so the next fixpoint over them starts from them. States are filed under a {@link Key}
 * per propagator, by that propagator's own constraint positions, and every key belongs to one
 * {@link Owner}, the constraint graph those positions refer to.
 * <p>
 * A fixpoint run collects its states in an instance from {@link #forRun}, and {@link #handOver}
 * then freezes it into the instance carried by the domains the run produced. Nothing is put into a
 * frozen instance, and the states it holds are never changed: a later run changes a
 * {@link PropagatorState#copy}.
 */
public final class PropagatorStates {

    /** Identifies one constraint graph: states filed for another graph's owner are never mixed in. */
    public static final class Owner {
    }

    /**
     * Files one propagator's states for one {@link Owner}, at positions {@code 0} to {@code size - 1}.
     * A new key for the same {@code propagator}, made when its constraints change, supersedes the
     * old one: states under the old key are dropped once a run files any under the new one.
     *
     * @param <S> the propagator's state type
     */
    public static final class Key<S extends PropagatorState> {
        private final Owner owner;
        private final Object propagator;
        private final int size;

        public Key(@NonNull Owner owner, @NonNull Object propagator, int size) {
            this.owner = owner;
            this.propagator = propagator;
            this.size = size;
        }

        public Owner owner() {
            return owner;
        }
    }

    private final Owner owner;
    private Key<?>[] keys;
    private PropagatorState[][] states;
    private boolean frozen;

    private PropagatorStates(Owner owner, Key<?>[] keys, PropagatorState[][] states, boolean frozen) {
        this.owner = owner;
        this.keys = keys;
        this.states = states;
        this.frozen = frozen;
    }

    /** An empty, changeable instance for one fixpoint run over {@code owner}'s graph. */
    public static PropagatorStates forRun(@NonNull Owner owner) {
        return new PropagatorStates(owner, new Key<?>[0], new PropagatorState[0][], false);
    }

    public Owner owner() {
        return owner;
    }

    /** The state filed under {@code key} at {@code position}, or {@code null} if there is none. */
    @SuppressWarnings("unchecked")   // put admits only an S under a Key<S>
    public <S extends PropagatorState> @Nullable S get(@NonNull Key<S> key, int position) {
        PropagatorState[] filed = filed(key);
        return filed == null ? null : (S) filed[position];
    }

    /** Files {@code state} under {@code key} at {@code position}, in an instance from {@link #forRun}. */
    public <S extends PropagatorState> void put(@NonNull Key<S> key, int position, @NonNull S state) {
        assert !frozen : "handed over";
        assert key.owner == owner : "a key of another graph";
        PropagatorState[] filed = filed(key);
        if (filed == null) {
            filed = new PropagatorState[key.size];
            keys = Arrays.copyOf(keys, keys.length + 1);
            states = Arrays.copyOf(states, states.length + 1);
            keys[keys.length - 1] = key;
            states[states.length - 1] = filed;
        }
        filed[position] = state;
    }

    /** Drops every state filed under {@code key}, in an instance from {@link #forRun}. */
    public void clear(@NonNull Key<?> key) {
        assert !frozen : "handed over";
        PropagatorState[] filed = filed(key);
        if (filed != null) Arrays.fill(filed, null);
    }

    private boolean filesFor(Object propagator) {
        for (Key<?> key : keys) {
            if (key.propagator == propagator) return true;
        }
        return false;
    }

    private PropagatorState @Nullable [] filed(Key<?> key) {
        for (int k = 0; k < keys.length; k++) {
            if (keys[k] == key) return states[k];
        }
        return null;
    }

    /**
     * The states for the domains this run derived from {@code base}'s: this run's own, and
     * {@code base}'s wherever this run filed none, under the same owner and not superseded by a
     * key of this run's. A state the run left alone
     * still describes the derived domains, since a run brings up to date every constraint it narrowed
     * a variable of. Freezes this instance.
     */
    public PropagatorStates handOver(@Nullable PropagatorStates base) {
        frozen = true;
        if (base == null || base.owner != owner) return this;
        Key<?>[] mergedKeys = keys;
        PropagatorState[][] merged = states.clone();
        for (int k = 0; k < mergedKeys.length; k++) {
            PropagatorState[] inherited = base.filed(mergedKeys[k]);
            if (inherited == null) continue;
            PropagatorState[] combined = inherited.clone();
            PropagatorState[] own = merged[k];
            for (int i = 0; i < own.length; i++) {
                if (own[i] != null) combined[i] = own[i];
            }
            merged[k] = combined;
        }
        for (int k = 0; k < base.keys.length; k++) {
            if (!filesFor(base.keys[k].propagator)) {
                mergedKeys = Arrays.copyOf(mergedKeys, mergedKeys.length + 1);
                merged = Arrays.copyOf(merged, merged.length + 1);
                mergedKeys[mergedKeys.length - 1] = base.keys[k];
                merged[merged.length - 1] = base.states[k];
            }
        }
        return new PropagatorStates(owner, mergedKeys, merged, true);
    }
}
