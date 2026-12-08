package io.github.rcrida.jcsp.constraints.nary;

import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class TarjanSCCTest {

    /** {@code 0 -> 1 -> ... -> n-1}, plus {@code n-1 -> 0} when {@code closed}. */
    private static IntDigraph chain(int n, boolean closed) {
        IntDigraph graph = new IntDigraph(n);
        for (int i = 0; i + 1 < n; i++) graph.add(i, i + 1);
        if (closed) graph.add(n - 1, 0);
        return graph;
    }

    @Test
    void smallGraph_componentsNumberedInTheOrderTheyComplete() {
        // 0 <-> 1 -> 2 <-> 3, and 4 alone: {2,3} completes first, then {0,1}, then {4}.
        IntDigraph graph = new IntDigraph(5);
        graph.add(0, 1);
        graph.add(1, 0);
        graph.add(1, 2);
        graph.add(2, 3);
        graph.add(3, 2);

        assertThat(TarjanSCC.compute(graph)).containsExactly(1, 1, 0, 0, 2);
    }

    @Test
    void aPathThroughEveryNode_isSearchedWithoutRecursing() {
        // Each node of an open chain is its own component, completed deepest first; closing it
        // makes one. A recursive search overflowed the thread's stack well before this length.
        int n = 100_000;

        assertThat(TarjanSCC.compute(chain(n, false))).containsExactly(IntStream.range(0, n).map(i -> n - 1 - i).toArray());
        assertThat(TarjanSCC.compute(chain(n, true))).containsOnly(0);
    }
}
