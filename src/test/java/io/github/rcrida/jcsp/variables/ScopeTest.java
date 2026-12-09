package io.github.rcrida.jcsp.variables;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScopeTest {
    private final Variable.Factory factory = new Variable.Factory();
    private final Variable<Integer> a = factory.create("a");
    private final Variable<Integer> b = factory.create("b");
    private final Variable<Integer> c = factory.create("c");

    @Test
    void ofOneVariable() {
        assertThat(Scope.of(a)).containsExactly(a);
    }

    @Test
    void ofTwoVariablesKeepsTheOrderGiven() {
        assertThat(Scope.of(b, a)).containsExactly(b, a);
        assertThat(Scope.of(a, b)).containsExactly(a, b);
    }

    @Test
    void ofTheSameVariableTwiceHoldsItOnce() {
        assertThat(Scope.of(a, a)).containsExactly(a);
    }

    @Test
    void ofManyVariablesKeepsTheOrderGivenWithoutRepeats() {
        Variable<?>[] many = new Variable<?>[10];
        for (int i = 0; i < many.length; i++) {
            many[i] = factory.create("m" + i);
        }
        var scope = Scope.of(many[9], many[0], many[1], many[2], many[3], many[4], many[5], many[6], many[7], many[8], many[0]);
        assertThat(scope).containsExactly(many[9], many[0], many[1], many[2], many[3], many[4], many[5], many[6], many[7], many[8]);
        assertThat(scope.contains(many[5])).isTrue();
    }

    @Test
    void ofKeepsTheElementType() {
        SequencedSet<Variable<Integer>> typed = Scope.of(a, b, c);
        assertThat(typed).containsExactly(a, b, c);
    }

    @Test
    void equalsAnyOtherSetWithTheSameVariables() {
        assertThat(Scope.of(b, a)).isEqualTo(Set.of(a, b)).hasSameHashCodeAs(Set.of(a, b));
    }

    @Test
    void contains() {
        var scope = Scope.of(a, b);
        assertThat(scope.contains(b)).isTrue();
        assertThat(scope.contains(c)).isFalse();
    }

    @Test
    void reversed() {
        assertThat(Scope.of(a, b).reversed()).containsExactly(b, a);
        assertThat(Scope.of(a, b).getLast()).isEqualTo(b);
    }

    @Test
    void iteratorPastTheEndThrows() {
        var iterator = Scope.of(a).iterator();
        iterator.next();
        assertThatThrownBy(iterator::next).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void isUnmodifiable() {
        assertThatThrownBy(() -> Scope.of(a).add(b)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void byIndexOrdersByVariableIndexAndDropsRepeats() {
        assertThat(Scope.byIndex(List.of(c, a, c, b))).containsExactly(a, b, c);
        assertThatThrownBy(() -> Scope.byIndex(List.of(a)).add(b)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void byIndexOrdersAMapByItsKeysIndex() {
        SequencedMap<Variable<Integer>, Integer> sorted = Scope.byIndex(Map.of(c, 3, a, 1, b, 2));
        assertThat(sorted.sequencedKeySet()).containsExactly(a, b, c);
        assertThat(sorted.firstEntry().getKey()).isEqualTo(a);
        assertThat(sorted).containsEntry(b, 2);
        assertThatThrownBy(() -> sorted.put(a, 9)).isInstanceOf(UnsupportedOperationException.class);
    }
}
