package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Singular;
import lombok.experimental.SuperBuilder;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * An n-ary constraint requiring a sequence of variables to spell out a word accepted by a
 * deterministic finite {@link Automaton}: starting from the automaton's initial state, each
 * variable's value drives a transition, and the final state after the last variable must be
 * accepting. Equivalent to MiniZinc's {@code regular} constraint.
 * <p>
 * Propagation is full GAC via a forward-backward DP over reachable and productive automaton
 * states. For partial assignments the constraint is optimistically satisfied.
 */
@Slf4j
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class RegularConstraint extends NaryConstraint implements Propagatable {
    @Singular("sequenceVar") private final List<Variable<?>> sequence;
    private final Automaton<?> automaton;

    /** {@link #automaton}'s transitions as arrays, built with this constraint and shared by every call. */
    @EqualsAndHashCode.Exclude AutomatonTable table;

    public static <T> RegularConstraint of(@NonNull List<Variable<T>> sequence, @NonNull Automaton<T> automaton) {
        assert !sequence.isEmpty() : "RegularConstraint requires a non-empty sequence";
        var builder = RegularConstraint.builder();
        for (var v : sequence) builder.variable(v).sequenceVar(v);
        builder.automaton(automaton);
        return builder.build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        var dfa = (Automaton<Object>) automaton;
        int state = dfa.initialState();
        for (var var : sequence) {
            var value = assignment.getValue(var);
            if (value.isEmpty()) return true; // optimistic
            int next = dfa.transition(state, value.get());
            if (next == -1) return false; // invalid transition
            state = next;
        }
        return dfa.acceptingStates().contains(state);
    }

    /**
     * The forward pass's outcome, shared by {@link #propagate} and {@link #explainInfeasible}.
     * {@code states[i]} holds, in its first {@code counts[i]} entries, the states reachable after
     * positions {@code 0..i-1}; {@code values[i]} and {@code symbols[i]} are position {@code i}'s
     * domain values and their {@link AutomatonTable#symbol}s. {@link #failedAt} is the position
     * whose domain left no transition out of {@code states[i]}, or {@code -1} when every position
     * left one.
     */
    private record ForwardPass(int[][] states, int[] counts, Object[][] values, int[][] symbols, int failedAt) {
        boolean failedMidSequence() { return failedAt >= 0; }

        /** Whether some state reachable after the last position is accepting. */
        boolean reachesAccepting(AutomatonTable table) {
            int n = values.length;
            for (int j = 0; j < counts[n]; j++) {
                if (table.accepting(states[n][j])) return true;
            }
            return false;
        }
    }

    private ForwardPass forwardPass(Map<Variable<?>, Domain<?>> domains, AutomatonTable table) {
        int n = sequence.size();
        int[][] states = new int[n + 1][];
        int[] counts = new int[n + 1];
        Object[][] values = new Object[n][];
        int[][] symbols = new int[n][];
        states[0] = new int[] {table.initialState()};
        counts[0] = 1;
        boolean[] seen = new boolean[table.numStates()];
        for (int i = 0; i < n; i++) {
            values[i] = ((DiscreteDomain<?>) domains.get(sequence.get(i))).asCollection().toArray();
            symbols[i] = new int[values[i].length];
            for (int k = 0; k < values[i].length; k++) symbols[i][k] = table.symbol(values[i][k]);
            int[] reached = new int[table.numStates()];
            int count = 0;
            for (int j = 0; j < counts[i]; j++) {
                for (int symbol : symbols[i]) {
                    int next = table.next(states[i][j], symbol);
                    if (next >= 0 && !seen[next]) {
                        seen[next] = true;
                        reached[count++] = next;
                    }
                }
            }
            if (count == 0) return new ForwardPass(states, counts, values, symbols, i);
            for (int j = 0; j < count; j++) seen[reached[j]] = false;
            states[i + 1] = reached;
            counts[i + 1] = count;
        }
        return new ForwardPass(states, counts, values, symbols, -1);
    }

    /**
     * Generalised arc consistency via forward-backward DP. The forward pass finds the automaton
     * states reachable after each position; the backward pass keeps those that can still reach an
     * accepting state, and a value at a position is supported exactly when it leads a reachable
     * state to a productive one, so both are found in the same scan. Unsupported values are pruned.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        int n = sequence.size();
        AutomatonTable table = table();
        ForwardPass forward = forwardPass(domains, table);
        if (forward.failedMidSequence() || !forward.reachesAccepting(table)) {
            log.debug("RegularConstraint: no accepting word (forward wipeout at {})", forward.failedAt());
            return Optional.empty();
        }

        boolean[] productiveAfter = new boolean[table.numStates()];
        for (int j = 0; j < forward.counts()[n]; j++) {
            int state = forward.states()[n][j];
            productiveAfter[state] = table.accepting(state);
        }
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int i = n - 1; i >= 0; i--) {
            Object[] values = forward.values()[i];
            int[] symbols = forward.symbols()[i];
            boolean[] productive = new boolean[table.numStates()];
            boolean[] supported = new boolean[values.length];
            int supportedCount = 0;
            for (int j = 0; j < forward.counts()[i]; j++) {
                int state = forward.states()[i][j];
                for (int k = 0; k < symbols.length; k++) {
                    int next = table.next(state, symbols[k]);
                    if (next >= 0 && productiveAfter[next]) {
                        productive[state] = true;
                        if (!supported[k]) {
                            supported[k] = true;
                            supportedCount++;
                        }
                    }
                }
            }
            if (supportedCount < values.length) {
                // A variable repeated in the sequence keeps what every one of its positions pruned.
                var variable = sequence.get(i);
                var builder = ((DiscreteDomain<Object>) updated.getOrDefault(variable, domains.get(variable))).toBuilder();
                for (int k = 0; k < values.length; k++) {
                    if (!supported[k]) builder.delete(values[k]);
                }
                var narrowed = builder.build();
                if (narrowed.isEmpty()) return Optional.empty();
                updated.put(variable, narrowed);
            }
            productiveAfter = productive;
        }
        log.debug("RegularConstraint propagation: {} domain(s) pruned", updated.size());
        return Optional.of(updated);
    }

    /**
     * Replays {@link #forwardPass} (the same helper {@link #propagate} uses) to find which of the
     * two infeasibility points was hit, then cites the positions that jointly determine it:
     * <ul>
     *   <li><b>Forward-pass wipeout</b> at position {@code i}: {@code reachable[i]} — the set of
     *       states reachable via <em>any</em> combination of values from positions
     *       {@code 0..i-1} — collapses to a single deterministic trajectory only when every one of
     *       those positions is singleton, and position {@code i} itself must be singleton too
     *       (otherwise "no value at position {@code i} has a live transition" is a domain-shape
     *       fact about the whole domain, not a single value, and can't be cited). Sound only when
     *       positions {@code 0..i} are all singleton, via {@link Propagatable#allSingletonReason}.</li>
     *   <li><b>No accepting state reachable</b>: depends on the entire sequence (the accepting-state
     *       set is a fixed automaton property, not variable-dependent), so citing every position is
     *       sound only when the whole sequence is singleton, via
     *       {@link Propagatable#allSingletonReason}.</li>
     * </ul>
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        AutomatonTable table = table();
        ForwardPass forward = forwardPass(domains, table);
        if (forward.failedMidSequence()) {
            return GroundNogoodConstraint.fromReason(
                    Propagatable.allSingletonReason(sequence.subList(0, forward.failedAt() + 1), domains));
        }
        if (!forward.reachesAccepting(table)) {
            return GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(sequence, domains));
        }
        return Optional.empty();
    }

    private AutomatonTable table() {
        return table;
    }

    /** Derives {@link #table} from this constraint's own fields, when it is built. */
    private AutomatonTable buildTable() {
        return new AutomatonTable(automaton);
    }

    @Override
    public String getRelation() {
        return "regular(" + sequence + ", " + automaton.numStates() + " states)";
    }

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.CUBIC;
    }

    /**
     * {@inheritDoc} Generalised arc consistency, unless the sequence repeats a variable: its
     * positions are filtered independently, so pruning one can leave another's support to remove.
     */
    @Override
    public boolean isIdempotent() {
        return sequence.size() == getNumVariables();
    }

    /** Hides the derived fields' setters: {@link RegularConstraintBuilderImpl#build} sets them. */
    public abstract static class RegularConstraintBuilder<C extends RegularConstraint, B extends RegularConstraintBuilder<C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        private B table(AutomatonTable table) {
            this.table = table;
            return self();
        }
    }

    private static final class RegularConstraintBuilderImpl
            extends RegularConstraintBuilder<RegularConstraint, RegularConstraintBuilderImpl> {
        /** Builds a draft to read the normalised fields from, derives what they determine, then builds. */
        @Override
        public RegularConstraint build() {
            RegularConstraintBuilder<?, ?> builder = this;
            RegularConstraint draft = new RegularConstraint(this);
            builder.table(draft.buildTable());
            return new RegularConstraint(this);
        }
    }
}
