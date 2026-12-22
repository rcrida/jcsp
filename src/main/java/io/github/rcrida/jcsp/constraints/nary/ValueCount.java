package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.NonFinal;

import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.PropagatorState;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * How many of a set of counted variables are already fixed to one value, and how many more could
 * still take it, kept per variable so {@link CountConstraint} and {@link CountVariableConstraint}
 * can bring them up to date one variable at a time. Only {@link State} is public, as those
 * constraints' {@link io.github.rcrida.jcsp.constraints.IncrementalPropagatable} state.
 */
public final class ValueCount {
    private static final byte IMPOSSIBLE = 0, POSSIBLE = 1, DEFINITE = 2;

    private ValueCount() {
    }

    /** The counted variables in a fixed order, and each one's position in it. */
    static final class Scope {
        private final Variable<?>[] variables;
        private final Map<Variable<?>, Integer> positions = new IdentityHashMap<>();

        Scope(@NonNull Collection<? extends Variable<?>> counted) {
            variables = counted.toArray(new Variable<?>[0]);
            for (int i = 0; i < variables.length; i++) positions.put(variables[i], i);
        }
    }

    /** Each counted variable's class, and how many are in each. */
    public static final class State implements PropagatorState {
        private final byte[] classes;
        @NonFinal private int definite;
        @NonFinal private int possible;

        private State(byte[] classes, int definite, int possible) {
            this.classes = classes;
            this.definite = definite;
            this.possible = possible;
        }

        @Override
        public State copy() {
            return new State(classes.clone(), definite, possible);
        }

        /** The variables already fixed to the value. */
        int definite() {
            return definite;
        }

        /** The variables already fixed to the value, and those that could still take it. */
        int reachable() {
            return definite + possible;
        }
    }

    /** {@code value}'s classes over {@code domains}, read from every counted variable. */
    static State initialState(@NonNull Scope scope, @NonNull Object value, @NonNull Map<Variable<?>, Domain<?>> domains) {
        State state = new State(new byte[scope.variables.length], 0, 0);
        for (int i = 0; i < scope.variables.length; i++) {
            byte c = classOf(domains.get(scope.variables[i]), value);
            state.classes[i] = c;
            if (c == DEFINITE) state.definite++;
            else if (c == POSSIBLE) state.possible++;
        }
        return state;
    }

    /** Reclassifies {@code variable} from its domain in {@code domains}; nothing if it is not counted. */
    static void update(@NonNull State state, @NonNull Scope scope, @NonNull Object value,
                       @NonNull Variable<?> variable, @NonNull Map<Variable<?>, Domain<?>> domains) {
        Integer position = scope.positions.get(variable);
        if (position == null) return;
        byte before = state.classes[position];
        byte after = classOf(domains.get(variable), value);
        if (before == after) return;
        state.classes[position] = after;
        if (before == DEFINITE) state.definite--;
        else if (before == POSSIBLE) state.possible--;
        if (after == DEFINITE) state.definite++;
        else if (after == POSSIBLE) state.possible++;
    }

    /** The counted variables that could take the value but are not fixed to it. */
    @SuppressWarnings("unchecked")
    static <T> List<Variable<T>> possible(@NonNull State state, @NonNull Scope scope) {
        List<Variable<T>> possible = new ArrayList<>(state.possible);
        for (int i = 0; i < scope.variables.length; i++) {
            if (state.classes[i] == POSSIBLE) possible.add((Variable<T>) scope.variables[i]);
        }
        return possible;
    }

    private static byte classOf(Domain<?> domain, Object value) {
        if (!domain.contains(value)) return IMPOSSIBLE;
        return domain.isSingleton() ? DEFINITE : POSSIBLE;
    }
}
