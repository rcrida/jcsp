package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.NonFinal;

import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.PropagatorState;
import io.github.rcrida.jcsp.variables.Variable;

import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The flow-with-lower-bounds machinery shared by {@link GlobalCardinalityConstraint} (fixed
 * {@code [min,max]} occurrence ranges) and {@link GlobalCardinalityVariableConstraint} (each
 * tracked value's occurrence count is itself a variable, re-read fresh on every call). Extracted
 * rather than duplicated -- both build the identical bipartite variable/value flow network and run
 * the identical Régin GAC filtering; the only thing that differs between the two callers is
 * <em>where</em> each tracked value's {@code [lo,hi]} bounds come from, which is why every entry
 * point here takes {@code lo}/{@code hi} as plain {@code int[]} rather than reading them from a
 * constraint field directly. See {@link GlobalCardinalityConstraint}'s own Javadoc for the
 * algorithm itself (Régin, "Generalized Arc Consistency for Global Cardinality Constraint", AAAI
 * 1996) and the merged-untracked-sink / excess-edge design; this class only relocates the
 * mechanism, it doesn't change it.
 */
final class GlobalCardinalityPropagation {
    private GlobalCardinalityPropagation() {}

    /**
     * Node numbering: {@code [0,n)} variables, {@code [n, n+t)} tracked values ({@code t =
     * trackedValues.size()}, in caller-supplied order), {@code n+t} = the single merged sink for
     * every untracked value.
     */
    @SuppressWarnings("unchecked")
    private record FlowNetwork<T>(List<Variable<T>> vars, List<T> trackedValues,
                                   int[][] varAdj, int[] lo, int[] hi) {
        int untrackedNode() { return vars.size() + trackedValues.size(); }
        int bipartiteNodeCount() { return untrackedNode() + 1; }
    }

    /**
     * The part of a network that is a property of the constraint rather than of the domains it is
     * propagated over: which variables are counted, which values are tracked and where each sits.
     * Built once per constraint and handed to every {@link #computeFlow}, which would otherwise
     * rebuild it, value index and all, on every call.
     */
    record Shape<T>(List<Variable<T>> vars, List<T> trackedValues, Map<T, Integer> trackedIndex,
                    Map<Variable<?>, Integer> positions) {
        static <T> Shape<T> of(Set<Variable<T>> variables, List<T> trackedValues) {
            Map<T, Integer> trackedIndex = new HashMap<>();
            for (int k = 0; k < trackedValues.size(); k++) trackedIndex.put(trackedValues.get(k), k);
            List<Variable<T>> vars = List.copyOf(variables);
            Map<Variable<?>, Integer> positions = new HashMap<>();
            for (int i = 0; i < vars.size(); i++) positions.put(vars.get(i), i);
            return new Shape<>(vars, List.copyOf(trackedValues), trackedIndex, positions);
        }
    }

    /**
     * What a cardinality constraint keeps between calls: each counted variable's candidate nodes, so
     * a call rebuilds only the rows of variables that changed, and the last flow's {@linkplain
     * FlowResult#placements placements}, which the next flow starts from. Rows are never changed in
     * place, only replaced, so a copy shares them.
     */
    public static final class FlowState implements PropagatorState {
        private final int[][] rows;
        @NonFinal private int @Nullable [] placements;

        private FlowState(int[][] rows, int @Nullable [] placements) {
            this.rows = rows;
            this.placements = placements;
        }

        @Override
        public FlowState copy() {
            return new FlowState(rows.clone(), placements);
        }

        /** Keeps a {@link FlowResult#feasible} flow's placements for the next call. */
        void remember(FlowResult<?> result) {
            placements = result.placements();
        }
    }

    /** Every counted variable's row, read from {@code domains}, and no placements yet. */
    static <T> FlowState initialState(Shape<T> shape, Map<Variable<?>, Domain<?>> domains) {
        int[][] rows = new int[shape.vars().size()][];
        for (int i = 0; i < rows.length; i++) rows[i] = row(shape, i, domains);
        return new FlowState(rows, null);
    }

    /** Rebuilds {@code variable}'s row from {@code domains}; nothing if it is not counted. */
    static <T> void update(FlowState state, Shape<T> shape, Variable<?> variable, Map<Variable<?>, Domain<?>> domains) {
        Integer i = shape.positions().get(variable);
        if (i != null) state.rows[i] = row(shape, i, domains);
    }

    /** The candidate nodes of counted variable {@code i}: its tracked values, then the untracked node if it has any. */
    @SuppressWarnings("unchecked")
    private static <T> int[] row(Shape<T> shape, int i, Map<Variable<?>, Domain<?>> domains) {
        int n = shape.vars().size();
        int untrackedNode = n + shape.trackedValues().size();
        DiscreteDomain<T> dom = (DiscreteDomain<T>) domains.get(shape.vars().get(i));
        int[] adj = new int[dom.size() + 1];
        int size = 0;
        boolean sawUntracked = false;
        for (T val : dom.asCollection()) {
            Integer idx = shape.trackedIndex().get(val);
            if (idx != null) adj[size++] = n + idx;
            else sawUntracked = true;
        }
        if (sawUntracked) adj[size++] = untrackedNode;
        return Arrays.copyOf(adj, size);
    }

    /**
     * Minimal Edmonds-Karp max-flow: BFS-shortest augmenting paths, residual capacities tracked
     * via paired reverse edges (edge {@code e} and its reverse {@code e ^ 1}, the standard idiom
     * for allocating edges in consecutive forward/reverse pairs).
     */
    private static final class MaxFlow {
        private final int n;
        private final int[] edgeTo;
        private final int[] capacity;
        @NonFinal private int edgeCount;
        /**
         * Per-node incident edge indices as plain {@code int[]} rows with their own lengths, rather
         * than {@code List<List<Integer>>}. Every enqueue and every adjacency step in
         * {@link #bfsAugmentingPath} boxed an {@code int} otherwise, and node indices here run well
         * past {@link Integer}'s cache, so each one allocated: JFR on {@code BinPacking-tab-n1c1w4a}
         * put {@link ArrayDeque#addLast} alone at 71% of the whole solve, and this method's stack at
         * roughly 85%. Rows are appended to in insertion order and grown by doubling, which keeps
         * iteration order identical to the {@link List} form -- max-flow's *value* is independent of
         * augmenting-path order, but which specific maximum flow is found is not, and
         * {@link #findViolatingSubset} reads a min-cut off it.
         */
        private final int[][] adj;
        private final int[] adjSize;
        /** Reused across the augmentations of one {@link #maxflow}, which runs one BFS per unit of flow. */
        private final int[] queue;
        private final int[] parentEdge;
        /** Per node, the {@link #epoch} of the last sweep that reached it. */
        private final int[] visitedAt;
        @NonFinal private int epoch;

        MaxFlow(int n, int maxEdges) {
            this.n = n;
            edgeTo = new int[maxEdges];
            capacity = new int[maxEdges];
            adj = new int[n][];
            adjSize = new int[n];
            queue = new int[n];
            parentEdge = new int[n];
            visitedAt = new int[n];
        }

        private void append(int node, int edge) {
            int[] row = adj[node];
            if (row == null) {
                row = new int[4];
                adj[node] = row;
            } else if (adjSize[node] == row.length) {
                row = Arrays.copyOf(row, row.length * 2);
                adj[node] = row;
            }
            row[adjSize[node]++] = edge;
        }

        int addEdge(int u, int w, int cap) {
            int fwd = edgeCount;
            edgeTo[edgeCount] = w; capacity[edgeCount] = cap; edgeCount++;
            append(u, fwd);
            int rev = edgeCount;
            edgeTo[edgeCount] = u; capacity[edgeCount] = 0; edgeCount++;
            append(w, rev);
            return fwd;
        }

        boolean hasFlow(int forwardEdge) {
            return capacity[forwardEdge ^ 1] > 0;
        }

        /** Whether {@code forwardEdge} has remaining forward residual capacity (room to carry more flow). */
        boolean hasResidualCapacity(int forwardEdge) {
            return capacity[forwardEdge] > 0;
        }

        /**
         * Pushes this path's bottleneck along {@code forwardEdges}, returning how much moved (zero
         * when any edge is already saturated). Only sound for a genuine source-to-sink path, which
         * is why {@link #greedyWarmStart} enumerates the two fixed path shapes rather than taking
         * arbitrary edge lists.
         */
        int pushPath(int... forwardEdges) {
            int bottleneck = Integer.MAX_VALUE;
            for (int e : forwardEdges) bottleneck = Math.min(bottleneck, capacity[e]);
            if (bottleneck == 0) return 0;
            for (int e : forwardEdges) {
                capacity[e] -= bottleneck;
                capacity[e ^ 1] += bottleneck;
            }
            return bottleneck;
        }

        int maxflow(int s, int t) {
            int total = 0;
            while (true) {
                bfsAugmentingPath(s, t);
                if (parentEdge[t] == -1) return total;
                int bottleneck = Integer.MAX_VALUE;
                for (int v = t; v != s; v = edgeTo[parentEdge[v] ^ 1]) {
                    bottleneck = Math.min(bottleneck, capacity[parentEdge[v]]);
                }
                for (int v = t; v != s; v = edgeTo[parentEdge[v] ^ 1]) {
                    capacity[parentEdge[v]] -= bottleneck;
                    capacity[parentEdge[v] ^ 1] += bottleneck;
                }
                total += bottleneck;
            }
        }

        /**
         * Leaves the path in {@link #parentEdge}, where {@code parentEdge[t] == -1} means none exists.
         * Stops on reaching {@code t}, whose parent edge is fixed from then on, and marks visits with
         * {@link #epoch} so that no sweep clears an array.
         */
        private void bfsAugmentingPath(int s, int t) {
            int stamp = ++epoch;
            parentEdge[t] = -1;
            visitedAt[s] = stamp;
            int head = 0;
            int tail = 0;
            queue[tail++] = s;
            while (head < tail) {
                int u = queue[head++];
                int[] row = adj[u];
                for (int i = 0, size = adjSize[u]; i < size; i++) {
                    int e = row[i];
                    int w = edgeTo[e];
                    if (capacity[e] > 0 && visitedAt[w] != stamp) {
                        visitedAt[w] = stamp;
                        parentEdge[w] = e;
                        if (w == t) return;
                        queue[tail++] = w;
                    }
                }
            }
        }

        /** Nodes reachable from {@code s} via positive-residual-capacity edges in the current graph. */
        boolean[] reachableFrom(int s) {
            boolean[] reached = new boolean[n];
            reached[s] = true;
            int head = 0;
            int tail = 0;
            queue[tail++] = s;
            while (head < tail) {
                int u = queue[head++];
                int[] row = adj[u];
                for (int i = 0, size = adjSize[u]; i < size; i++) {
                    int e = row[i];
                    int w = edgeTo[e];
                    if (capacity[e] > 0 && !reached[w]) {
                        reached[w] = true;
                        queue[tail++] = w;
                    }
                }
            }
            return reached;
        }
    }

    /**
     * The feasibility flow computed over {@link FlowNetwork}, shared by {@code propagate} and
     * {@code explainInfeasible} callers so the flow-with-lower-bounds computation lives in exactly
     * one place. {@code candidateEdges[i][k]} is the forward edge, in {@link #flow}, from variable
     * {@code i} to its candidate {@code network.varAdj()[i][k]}, so both callers can query which
     * candidate currently carries flow without recomputing the network. {@link #untrackedToSinkEdge} and
     * {@link #excessEdgeByTrackedIndex} expose the two edge families {@link #buildResidualGraph}
     * needs to represent {@code sinkOriginal}'s own residual capacity; {@code
     * excessEdgeByTrackedIndex[k]} is {@code -1} when tracked value {@code k}'s range has
     * {@code min == max} (no excess edge was added, mirroring the exact-count case's forced,
     * zero-reduced-capacity edge).
     */
    record FlowResult<T>(FlowNetwork<T> network, MaxFlow flow, boolean feasible,
                          int[][] candidateEdges, int superSource,
                          int sinkOriginal, int untrackedToSinkEdge, int[] excessEdgeByTrackedIndex) {
        /**
         * The candidate node each variable's flow runs to, by position in {@link Shape#vars()}: a
         * {@code hint} for the next {@link #computeFlow}. Only for a {@link #feasible} flow, in which
         * every variable carries exactly one unit.
         */
        int[] placements() {
            int[][] varAdj = network.varAdj();
            int[] placed = new int[varAdj.length];
            for (int i = 0; i < varAdj.length; i++) {
                int k = 0;
                while (!flow.hasFlow(candidateEdges[i][k])) k++;
                placed[i] = varAdj[i][k];
            }
            return placed;
        }
    }

    /**
     * Builds the reduced flow-with-lower-bounds network (the standard supersource/supersink
     * elimination of edge lower bounds) and computes max-flow feasibility.
     * <p>
     * Every {@code (S, var)} edge is forced ({@code lo == hi == 1}), so it collapses to zero
     * reduced capacity and is omitted entirely -- it can never carry flow in the reduced graph.
     * Each {@code (trackedValue, T)} edge has bounds {@code [lo_v, hi_v]}: its forced {@code lo_v}
     * portion is likewise omitted (captured instead via the supersource/supersink edges below), but
     * its excess {@code hi_v - lo_v} portion is real reduced capacity and gets its own edge
     * (skipped when {@code lo_v == hi_v}, the exact-count case, where it would be zero-capacity
     * anyway).
     */
    static <T> FlowResult<T> computeFlow(Shape<T> shape, int[] lo, int[] hi, FlowState state) {
        FlowNetwork<T> network = new FlowNetwork<>(shape.vars(), shape.trackedValues(), state.rows, lo, hi);
        int @Nullable [] hint = state.placements;
        int n = network.vars().size();
        int t = network.trackedValues().size();
        int untrackedNode = network.untrackedNode();

        int sourceOriginal = untrackedNode + 1;
        int sinkOriginal = untrackedNode + 2;
        int superSource = untrackedNode + 3;
        int superSink = untrackedNode + 4;
        int totalNodes = untrackedNode + 5;

        int sumLo = 0;
        for (int v : network.lo()) sumLo += v;

        int candidateEdgeCount = 0;
        for (int[] adj : network.varAdj()) candidateEdgeCount += adj.length;
        // edges: n (S'->var) + 1 (S'->T) + candidateEdges (var->tracked/untracked) + 1 (U->T)
        // + t (trackedValue->T', forced lo portion) + t (trackedValue->T, excess hi-lo portion,
        // only some actually added) + 1 (T->S) + 1 (S->T'); each addEdge allocates 2 slots.
        int maxEdges = 2 * (n + 1 + candidateEdgeCount + 1 + t + t + 1 + 1);

        MaxFlow flow = new MaxFlow(totalNodes, maxEdges);
        int[] sourceToVarEdge = new int[n];
        for (int i = 0; i < n; i++) sourceToVarEdge[i] = flow.addEdge(superSource, i, 1);
        int sourceToSinkOriginalEdge = flow.addEdge(superSource, sinkOriginal, sumLo);

        int[][] candidateEdges = new int[n][];
        for (int i = 0; i < n; i++) {
            int[] adj = network.varAdj()[i];
            candidateEdges[i] = new int[adj.length];
            for (int k = 0; k < adj.length; k++) candidateEdges[i][k] = flow.addEdge(i, adj[k], 1);
        }

        int untrackedToSinkEdge = flow.addEdge(untrackedNode, sinkOriginal, n);
        int[] excessEdgeByTrackedIndex = new int[t];
        int[] trackedToSuperSinkEdge = new int[t];
        for (int k = 0; k < t; k++) {
            trackedToSuperSinkEdge[k] = flow.addEdge(network.vars().size() + k, superSink, network.lo()[k]);
            int excess = network.hi()[k] - network.lo()[k];
            excessEdgeByTrackedIndex[k] = excess > 0
                    ? flow.addEdge(network.vars().size() + k, sinkOriginal, excess)
                    : -1;
        }
        int sinkToSourceEdge = flow.addEdge(sinkOriginal, sourceOriginal, n + sumLo + 1);
        int sourceToSuperSinkEdge = flow.addEdge(sourceOriginal, superSink, n);

        int required = n + sumLo;
        int achieved = greedyWarmStart(flow, network.varAdj(), candidateEdges, sourceToVarEdge, trackedToSuperSinkEdge,
                sourceToSinkOriginalEdge, sinkToSourceEdge, sourceToSuperSinkEdge, n,
                untrackedToSinkEdge, excessEdgeByTrackedIndex, hint);
        // required is the supersource's whole capacity, so a flow that reaches it is already maximum,
        // and the search would only sweep once more to find no path.
        if (achieved < required) achieved += flow.maxflow(superSource, superSink);

        return new FlowResult<>(network, flow, achieved == required, candidateEdges, superSource,
                sinkOriginal, untrackedToSinkEdge, excessEdgeByTrackedIndex);
    }

    /**
     * Saturates the augmenting-path shapes that need no search, before
     * {@link MaxFlow#maxflow} looks for the rest: {@code S' -> var -> trackedValue -> T'} for each
     * variable that can take some tracked value with quota left, the bookkeeping path
     * {@code S' -> sinkOriginal -> sourceOriginal -> T'} carrying the forced lower-bound portion, and
     * then {@code S' -> var -> (untracked | trackedValue's excess) -> sinkOriginal -> sourceOriginal -> T'}
     * for each variable still unplaced.
     * <p>
     * Edmonds-Karp spends one whole breadth-first sweep per unit of flow, and this network needs
     * {@code n + sumLo} of them -- on {@code BinPacking-tab-n1c1w4a} about 240 sweeps over 5,000
     * edges for every single call. Nearly all of that flow follows one of the two shapes above and
     * can be placed directly, leaving the search to handle only the variables that actually
     * contend. This is a warm start, not a different algorithm: these are ordinary augmenting
     * paths, so the subsequent {@link MaxFlow#maxflow} still runs to saturation and still returns
     * the same maximum, which is what keeps feasibility and
     * {@link #propagateFromFlow}'s filtering unchanged.
     * <p>
     * Which <em>particular</em> maximum flow is reached does change, and
     * {@link #findViolatingSubset} reads a min-cut off it, so an infeasible network can now cite a
     * different (equally valid) violating subset than it did before.
     * <p>
     * Each variable tries its {@code hint} candidate first, where it has one: the previous flow's
     * placement, which mostly still fits, so the search is left little or nothing.
     *
     * @param hint by variable, the candidate node to try first; {@code null} for none
     * @return how much flow was placed, to be added to what {@link MaxFlow#maxflow} finds next
     */
    private static int greedyWarmStart(MaxFlow flow, int[][] varAdj, int[][] candidateEdges,
                                            int[] sourceToVarEdge, int[] trackedToSuperSinkEdge,
                                            int sourceToSinkOriginalEdge, int sinkToSourceEdge,
                                            int sourceToSuperSinkEdge, int n,
                                            int untrackedToSinkEdge, int[] excessEdgeByTrackedIndex,
                                            int @Nullable [] hint) {
        int placed = 0;
        int[] first = hintedPositions(varAdj, hint);
        for (int i = 0; i < n; i++) {
            for (int step = 0; step < varAdj[i].length; step++) {
                int k = tryOrder(step, first[i]);
                // Candidates are numbered from n, tracked values first, so this is the tracked index
                // and equals t exactly for the merged untracked node -- the one candidate this shape
                // doesn't cover, since its route to the sink runs through sinkOriginal. Left to the
                // second pass below.
                int trackedIndex = varAdj[i][k] - n;
                if (trackedIndex == trackedToSuperSinkEdge.length) continue;
                int pushed = flow.pushPath(sourceToVarEdge[i], candidateEdges[i][k],
                        trackedToSuperSinkEdge[trackedIndex]);
                placed += pushed;
                if (pushed > 0) break;
            }
        }
        placed += flow.pushPath(sourceToSinkOriginalEdge, sinkToSourceEdge, sourceToSuperSinkEdge);
        // Every variable still unplaced, through sinkOriginal: to the untracked node, or to a tracked
        // value's capacity above its minimum.
        for (int i = 0; i < n; i++) {
            if (!flow.hasResidualCapacity(sourceToVarEdge[i])) continue;
            for (int step = 0; step < varAdj[i].length; step++) {
                int k = tryOrder(step, first[i]);
                int trackedIndex = varAdj[i][k] - n;
                int toSink = trackedIndex == trackedToSuperSinkEdge.length
                        ? untrackedToSinkEdge : excessEdgeByTrackedIndex[trackedIndex];
                if (toSink < 0) continue;
                int pushed = flow.pushPath(sourceToVarEdge[i], candidateEdges[i][k], toSink,
                        sinkToSourceEdge, sourceToSuperSinkEdge);
                placed += pushed;
                if (pushed > 0) break;
            }
        }
        return placed;
    }

    /**
     * By variable, the position in its candidates of its {@code hint} node, or {@code 0} where there
     * is no hint or the node is no longer a candidate: trying position 0 first is the unhinted order.
     * A hint comes from the same constraint, so it has one entry per variable.
     */
    private static int[] hintedPositions(int[][] varAdj, int @Nullable [] hint) {
        int[] first = new int[varAdj.length];
        if (hint == null) return first;
        for (int i = 0; i < varAdj.length; i++) {
            for (int k = 0; k < varAdj[i].length; k++) {
                if (varAdj[i][k] == hint[i]) {
                    first[i] = k;
                    break;
                }
            }
        }
        return first;
    }

    /** The candidate position to try at {@code step}: {@code first}, then the rest in order without it. */
    private static int tryOrder(int step, int first) {
        if (step == 0) return first;
        return step <= first ? step - 1 : step;
    }

    /**
     * Builds the residual graph used for GAC filtering: for each variable's currently unused
     * candidate edge, a forward edge {@code (var, candidate)}; for its currently-used one, a
     * reversed edge {@code (candidate, var)} -- the same construction {@link AllDiffConstraint#propagate}
     * uses for 0/1 matching (only reachable via {@link #computeFlow} having already confirmed
     * feasibility, so exactly one candidate per variable carries flow).
     * <p>
     * Also includes {@code sinkOriginal} itself as one extra node (index {@code
     * network.bipartiteNodeCount()}, one past the untracked sink), with residual edges for the
     * untracked sink's own {@code (untrackedNode, sinkOriginal)} edge and each tracked value's
     * excess-capacity edge -- needed for the range case (a real {@code [min,max]} range's excess
     * edge has genuine residual capacity that can bridge otherwise-unconnected tracked values
     * through {@code sinkOriginal}), safely omittable only for an all-exact-count network (every
     * edge's reduced capacity would be zero either way).
     */
    private static <T> IntDigraph buildResidualGraph(FlowResult<T> result) {
        int bipartiteNodes = result.network().bipartiteNodeCount();
        int sinkNode = bipartiteNodes;
        IntDigraph graph = new IntDigraph(bipartiteNodes + 1);

        int[][] varAdj = result.network().varAdj();
        for (int i = 0; i < varAdj.length; i++) {
            for (int k = 0; k < varAdj[i].length; k++) {
                if (result.flow().hasFlow(result.candidateEdges()[i][k])) {
                    graph.add(varAdj[i][k], i);
                } else {
                    graph.add(i, varAdj[i][k]);
                }
            }
        }

        int untrackedNode = result.network().untrackedNode();
        addResidualBothWays(graph, result.flow(), result.untrackedToSinkEdge(), untrackedNode, sinkNode);

        int n = result.network().vars().size();
        int[] excessEdges = result.excessEdgeByTrackedIndex();
        for (int k = 0; k < excessEdges.length; k++) {
            if (excessEdges[k] != -1) {
                addResidualBothWays(graph, result.flow(), excessEdges[k], n + k, sinkNode);
            }
        }
        return graph;
    }

    private static void addResidualBothWays(IntDigraph graph, MaxFlow flow, int forwardEdge, int from, int to) {
        if (flow.hasResidualCapacity(forwardEdge)) graph.add(from, to);
        if (flow.hasFlow(forwardEdge)) graph.add(to, from);
    }

    /**
     * Régin's GAC filtering, generalized from bipartite matching to flow-with-lower-bounds: given
     * an already-feasible {@link FlowResult}, {@link #buildResidualGraph} + {@link TarjanSCC}
     * identify every currently-unused candidate edge that could <em>never</em> be part of any
     * feasible assignment. The merged untracked-value node is checked the same way as any tracked
     * value -- an untracked <em>value</em> is never individually quota-limited, but a specific
     * variable's edge to the merged node can still be GAC-unsafe if every feasible completion needs
     * that variable to supply a tracked value's quota instead. When that edge is unsafe, every
     * untracked value currently in the variable's domain is pruned (there is no single value to
     * cite -- the merged node stands for all of them).
     *
     * @param trackedValueSet {@code result}'s own tracked values, as a {@link Set} for the
     *                        untracked-node membership check (callers already have this list built
     *                        for {@link #computeFlow}, so it's threaded through rather than rebuilt)
     */
    @SuppressWarnings("unchecked")
    static <T> Map<Variable<?>, Domain<?>> propagateFromFlow(FlowResult<T> result, Set<T> trackedValueSet,
                                                               Map<Variable<?>, Domain<?>> domains) {
        int[] scc = TarjanSCC.compute(buildResidualGraph(result));
        int untrackedNode = result.network().untrackedNode();
        int[][] varAdj = result.network().varAdj();

        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        for (int i = 0; i < varAdj.length; i++) {
            Variable<T> var = result.network().vars().get(i);
            DiscreteDomain<T> dom = (DiscreteDomain<T>) domains.get(var);
            DiscreteDomain.Builder<T> builder = null;
            for (int k = 0; k < varAdj[i].length; k++) {
                int candidate = varAdj[i][k];
                if (result.flow().hasFlow(result.candidateEdges()[i][k]) || scc[i] == scc[candidate]) continue;
                if (builder == null) builder = dom.toBuilder();
                if (candidate == untrackedNode) {
                    for (T val : dom.toList()) {
                        if (!trackedValueSet.contains(val)) builder.delete(val);
                    }
                } else {
                    builder.delete(result.network().trackedValues().get(candidate - result.network().vars().size()));
                }
            }
            if (builder != null) updates.put(var, builder.build());
        }
        return updates;
    }

    /**
     * Finds the violating variable subset via the standard max-flow-min-cut construction: nodes
     * still reachable from the flow-with-lower-bounds reduction's supersource, restricted to
     * variable-nodes, once no more augmenting paths exist. This subsumes both Hall-type failure
     * modes a bounded GCC can have -- too many variables chasing too little combined value
     * capacity, or too few variables able to reach a high-minimum value -- without needing to
     * distinguish them: max-flow-min-cut duality certifies infeasibility either way from the same
     * reachable-set computation.
     */
    static <T> Optional<List<Variable<?>>> findViolatingSubset(FlowResult<T> result) {
        if (result.feasible()) return Optional.empty();

        boolean[] reachable = result.flow().reachableFrom(result.superSource());
        List<Variable<?>> z = new ArrayList<>();
        for (int i = 0; i < result.network().vars().size(); i++) {
            if (reachable[i]) z.add(result.network().vars().get(i));
        }
        // z can genuinely be empty: when combined minimums structurally exceed the variable count
        // (Σ lo_v > n) the resulting shortfall isn't attributable to any specific variable's own
        // routing failure -- the deficiency is a pure aggregate-count mismatch the min-cut locates
        // entirely on the value/bookkeeping side of the network.
        return z.isEmpty() ? Optional.empty() : Optional.of(z);
    }
}
