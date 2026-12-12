package io.github.rcrida.jcsp.variables;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
public class VariableTest {
    @Test
    void factory() {
        var variableFactory = new Variable.Factory();
        var name = UUID.randomUUID().toString();
        Variable variable = variableFactory.create(name);
        assertThat(variable.getName()).isEqualTo(name);
    }

    @Test
    void factoryNumbersVariablesFromZeroInCreationOrder() {
        var factory = new Variable.Factory();
        assertThat(factory.create("a").getIndex()).isEqualTo(0);
        assertThat(factory.create("b").getIndex()).isEqualTo(1);
        assertThat(new Variable.Factory().create("a").getIndex()).isEqualTo(0);
    }

    @Test
    void factoryRejectsANameItAlreadyIssued() {
        var factory = new Variable.Factory();
        factory.create("a");
        assertThatThrownBy(() -> factory.create("a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a");
    }

    @Test
    void forkContinuesNumberingAndCountsTheParentsNamesAsIssued() {
        var parent = new Variable.Factory();
        parent.create("a");
        parent.create("b");
        var fork = parent.fork();
        assertThat(fork.create("c").getIndex()).isEqualTo(2);
        assertThatThrownBy(() -> fork.create("a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fork.create("c")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void forksOfOneFactoryAreIndependentOfEachOtherAndOfTheirParent() {
        var parent = new Variable.Factory();
        parent.create("a");
        var first = parent.fork();
        var second = parent.fork();
        assertThat(first.create("x").getIndex()).isEqualTo(1);
        assertThat(second.create("x").getIndex()).isEqualTo(1);
        assertThat(parent.create("x").getIndex()).isEqualTo(1);
    }

    @Test
    void forkOfAForkSeesEveryAncestorsNames() {
        var root = new Variable.Factory();
        root.create("a");
        var middle = root.fork();
        middle.create("b");
        var leaf = middle.fork();
        assertThatThrownBy(() -> leaf.create("a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> leaf.create("b")).isInstanceOf(IllegalArgumentException.class);
        assertThat(leaf.create("c").getIndex()).isEqualTo(2);
    }

    @Test
    void aVariableRemembersTheFactoryThatIssuedIt() {
        var factory = new Variable.Factory();
        var fork = factory.fork();

        assertThat(factory.create("a").getFactory()).isSameAs(factory);
        assertThat(fork.create("b").getFactory()).isSameAs(fork);
    }

    @Test
    void aFactoryIsOnItsOwnLineageAndOnThatOfEveryFactoryItWasForkedFrom() {
        var root = new Variable.Factory();
        var middle = root.fork();
        var leaf = middle.fork();

        assertThat(root.isSameOrForkOf(root)).isTrue();
        assertThat(leaf.isSameOrForkOf(leaf)).isTrue();
        assertThat(leaf.isSameOrForkOf(middle)).isTrue();
        assertThat(leaf.isSameOrForkOf(root)).isTrue();
        assertThat(root.isSameOrForkOf(leaf)).isFalse();
    }

    @Test
    void forksOfOneFactoryAndUnrelatedFactoriesAreOnDifferentLineages() {
        var parent = new Variable.Factory();
        var left = parent.fork();
        var right = parent.fork();

        assertThat(left.isSameOrForkOf(right)).isFalse();
        assertThat(right.isSameOrForkOf(left)).isFalse();
        assertThat(new Variable.Factory().isSameOrForkOf(parent)).isFalse();
    }

    @Test
    void aVariableIsEqualOnlyToItself() {
        var first = new Variable.Factory().create("x");
        var other = new Variable.Factory().create("x");
        assertThat(other.getName()).isEqualTo(first.getName());
        assertThat(other.getIndex()).isEqualTo(first.getIndex());
        assertThat(other).isNotEqualTo(first);
        assertThat(first).isEqualTo(first);
    }

    @Test
    void aVariableHashesFromItsIndexAloneSoHashOrderIsTheSameOnEveryRun() {
        var factory = new Variable.Factory();
        var a = factory.create("a");
        var b = factory.create("b");
        assertThat(new Variable.Factory().create("anything").hashCode()).isEqualTo(a.hashCode());
        assertThat(b.hashCode()).isNotEqualTo(a.hashCode());
    }

    @Test
    void hashCodesOfNeighbouringIndicesAreFarApartNotConsecutive() {
        var factory = new Variable.Factory();
        var a = factory.create("a");
        var b = factory.create("b");
        assertThat(Math.abs((long) b.hashCode() - a.hashCode())).isGreaterThan(1L << 20);
    }

    @Test
    void setsOfVariablesWithEqualIndexSumsHashApart() {
        // A set's hash code is the sum of its elements', so a hash linear in the index would give
        // every three-variable scope with the same index sum the same hash code.
        var factory = new Variable.Factory();
        List<Variable<Object>> variables = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            variables.add(factory.create("v" + i));
        }
        Set<Integer> hashes = new HashSet<>();
        int scopes = 0;
        for (int i = 0; i < 30; i++) {
            for (int j = i + 1; j < 30; j++) {
                for (int k = j + 1; k < 30; k++) {
                    hashes.add(Set.of(variables.get(i), variables.get(j), variables.get(k)).hashCode());
                    scopes++;
                }
            }
        }
        // 4,060 scopes over only 82 distinct index sums.
        assertThat(hashes).hasSize(scopes);
    }

    @Test
    void variableNoFactoryIssuedIsUnindexed() {
        Variable<Integer> custom = () -> "custom";
        assertThat(custom.getIndex()).isEqualTo(Variable.UNINDEXED);
    }
}
