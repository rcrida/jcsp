package io.github.rcrida.jcsp.constraints.nary;

import java.util.Arrays;

/**
 * A directed graph over nodes {@code [0, n)}, each node's successors held in an {@code int} row in
 * the order they were added, so that a residual graph rebuilt on every propagation boxes nothing.
 */
final class IntDigraph implements TarjanSCC.Graph {
    private final int[][] rows;
    private final int[] degrees;

    IntDigraph(int nodeCount) {
        rows = new int[nodeCount][];
        degrees = new int[nodeCount];
    }

    @Override
    public int nodeCount() {
        return rows.length;
    }

    void add(int from, int to) {
        int[] row = rows[from];
        if (row == null) {
            row = new int[4];
            rows[from] = row;
        } else if (degrees[from] == row.length) {
            row = Arrays.copyOf(row, row.length * 2);
            rows[from] = row;
        }
        row[degrees[from]++] = to;
    }

    @Override
    public int degree(int node) {
        return degrees[node];
    }

    /** The {@code index}-th successor added to {@code node}. */
    @Override
    public int successor(int node, int index) {
        return rows[node][index];
    }
}
