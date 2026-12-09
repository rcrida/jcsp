package io.github.rcrida.jcsp.constraints.nary;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * An {@link Automaton}'s transitions as an array indexed by state and symbol, each value of its
 * alphabet numbered once, so {@link RegularConstraint} looks a value up once per position instead
 * of once per state.
 */
final class AutomatonTable {
    private final Map<Object, Integer> symbols = new HashMap<>();
    /** {@code next[state][symbol]}, or {@code -1} where the automaton has no transition. */
    private final int[][] next;
    private final boolean[] accepting;
    private final int initialState;

    AutomatonTable(Automaton<?> automaton) {
        automaton.transitions().values().forEach(row -> row.keySet().forEach(value -> symbols.putIfAbsent(value, symbols.size())));
        next = new int[automaton.numStates()][symbols.size()];
        for (int[] row : next) Arrays.fill(row, -1);
        automaton.transitions().forEach((state, row) -> row.forEach((value, to) -> next[state][symbols.get(value)] = to));
        accepting = new boolean[automaton.numStates()];
        automaton.acceptingStates().forEach(state -> accepting[state] = true);
        initialState = automaton.initialState();
    }

    int numStates() {
        return next.length;
    }

    int initialState() {
        return initialState;
    }

    boolean accepting(int state) {
        return accepting[state];
    }

    /** The value's symbol, or {@code -1} when no transition reads it. */
    int symbol(Object value) {
        Integer symbol = symbols.get(value);
        return symbol == null ? -1 : symbol;
    }

    /** The state {@code symbol} leads to from {@code state}, or {@code -1}; {@code symbol} may be {@code -1}. */
    int next(int state, int symbol) {
        return symbol < 0 ? -1 : next[state][symbol];
    }
}
