package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.NonFinal;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import java.util.Map;
import lombok.experimental.SuperBuilder;
import lombok.val;
import io.github.rcrida.jcsp.constraints.IncrementalPropagatable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.BinaryDecomposable;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.domains.PropagatorState;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.*;
import java.util.stream.IntStream;

/**
 * Represents the "all-different" constraint in a constraint satisfaction problem (CSP).
 * This constraint ensures that all variables involved in the assignment have distinct values.
 * <p>
 * The following rules are used for evaluation:
 * - If the assignment contains fewer than two values, the constraint is trivially satisfied.
 * - For two assigned values, the constraint is satisfied if the values are different.
 * - For three or more assigned values, the constraint ensures all values are unique.
 * <p>
 * Its propagation keeps a {@link MatchingState}: the variable/value graph, rebuilt only for the
 * variables that changed, and the last maximum matching, which the next one starts from.
 */
@SuperBuilder
public class AllDiffConstraint<T> extends UniformNaryConstraint<T>
        implements IncrementalPropagatable<AllDiffConstraint.MatchingState>, BinaryDecomposable {

    /**
     * The variable/value graph of one set of domains and a maximum matching in it, kept between
     * calls. Values are numbered once, from the domains the state was first read from; later domains
     * are subsets of those, so every value they hold is already numbered. Rows and the matching are
     * replaced, never changed in place, so a copy shares them.
     */
    public static final class MatchingState implements PropagatorState {
        /** The scope, in the order every array of this state follows, and each variable's position in it. */
        private final List<? extends Variable<?>> vars;
        private final Map<Variable<?>, Integer> positions;
        private final ValueIndex values;
        /**
         * Per variable, by position in the scope, the numbers of the values its domain holds, or
         * {@code null} once the domain has changed: a row is rebuilt only when a matching needs it.
         */
        private final int[] @Nullable [] rows;
        /** Per variable, the number of the value it was matched to, or {@code -1}. */
        @NonFinal private int[] matching;

        private MatchingState(List<? extends Variable<?>> vars, Map<Variable<?>, Integer> positions,
                              ValueIndex values, int[][] rows, int[] matching) {
            this.vars = vars;
            this.positions = positions;
            this.values = values;
            this.rows = rows;
            this.matching = matching;
        }

        @Override
        public MatchingState copy() {
            return new MatchingState(vars, positions, values, rows.clone(), matching);
        }
    }

    @Override
    protected boolean isSatisfiedByValues(@NonNull Collection<T> values) {
        val size = values.size();
        if (size < 2) return true;
        if (size == 2) {
            val iterator = values.iterator();
            return !Objects.equals(iterator.next(), iterator.next());
        }
        val deduped = new HashSet<T>();
        for (T value : values) {
            if (!deduped.add(value)) return false;
        }
        return true;
    }

    @Override
    public String getRelation() {
        return "AllDiff";
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Set<BinaryConstraint<?, ?>> getAsBinaryConstraints() {
        val variables = new ArrayList<>(getVariables());
        val binaryConstraints = new LinkedHashSet<BinaryConstraint<?, ?>>();
        for (int i = 0; i < variables.size(); i++) {
            for (int j = i + 1; j < variables.size(); j++) {
                binaryConstraints.add(BinaryNotEqualsConstraint.of(
                        (Variable) variables.get(i),
                        (Variable) variables.get(j)));
            }
        }
        return binaryConstraints;
    }

    /**
     * Over three or more variables, {@link #propagate}'s GAC subsumes arc consistency on the pairwise
     * not-equals. Over two, the single pair stays an arc, so a tree-structured problem keeps it.
     */
    @Override
    public boolean propagatesItsDecomposition() {
        return getVariables().size() > 2;
    }

    @Override
    public boolean hasBinaryDecomposition() {
        return getVariables().size() >= 2;
    }

    @Override
    public boolean mayDecomposeInto(Class<?> type) {
        return decomposesIntoNotEquals(getVariables().size(), type);
    }

    /** Whether pairwise not-equals over {@code arity} distinct variables hold an instance of {@code type}. */
    static boolean decomposesIntoNotEquals(int arity, Class<?> type) {
        return arity >= 2 && type.isAssignableFrom(BinaryNotEqualsConstraint.class);
    }

    /**
     * The bipartite variable/value graph and maximum matching, shared by {@link #propagate} and
     * {@link #explainInfeasible} so the matching computation lives in exactly one place.
     */
    private record MatchingResult(List<Variable<?>> vars, List<Object> valueList,
                                   int[][] varAdj, int[] matchVar, int[] matchVal,
                                   int matchingSize) {}

    /**
     * Numbers the values of one matching's domains in the order {@link #add} first sees them: by
     * offset from the smallest when every domain is a {@link NumericDomain} of {@link Integer}s over a
     * span at most {@link #DENSE_FACTOR} times their total size, by hash otherwise.
     */
    private static final class ValueIndex {
        static final int DENSE_FACTOR = 4;

        final List<Object> values = new ArrayList<>();
        private final int min;
        /** Per offset from {@link #min}, the value's number plus one; zero for a value not yet seen. */
        private final int @Nullable [] byOffset;
        private final @Nullable Map<Object, Integer> byHash;

        private ValueIndex(int min, int @Nullable [] byOffset) {
            this.min = min;
            this.byOffset = byOffset;
            this.byHash = byOffset == null ? new HashMap<>() : null;
        }

        static ValueIndex over(DiscreteDomain<?>[] domains) {
            long min = Long.MAX_VALUE, max = Long.MIN_VALUE, total = 0;
            for (DiscreteDomain<?> domain : domains) {
                if (domain.isEmpty()) continue;
                if (!(domain instanceof NumericDomain<?> numeric && numeric.getMin() instanceof Integer low)) {
                    return new ValueIndex(0, null);
                }
                min = Math.min(min, low);
                max = Math.max(max, (Integer) numeric.getMax());
                total += domain.size();
            }
            if (total == 0 || max - min + 1 > DENSE_FACTOR * total) return new ValueIndex(0, null);
            return new ValueIndex((int) min, new int[(int) (max - min + 1)]);
        }

        /** {@code value}'s number, numbering it next if it is new. */
        int add(Object value) {
            if (byOffset == null) return byHash.computeIfAbsent(value, key -> addNew(value));
            int offset = (Integer) value - min;
            if (byOffset[offset] == 0) byOffset[offset] = addNew(value) + 1;
            return byOffset[offset] - 1;
        }

        /** The number of {@code value}, which {@link #add} has seen. */
        int indexOf(Object value) {
            return byOffset == null ? byHash.get(value) : byOffset[(Integer) value - min] - 1;
        }

        private int addNew(Object value) {
            values.add(value);
            return values.size() - 1;
        }
    }

    /**
     * Régin's residual graph of a matching that covers every variable, read from the matching rather
     * than built. Nodes are the {@code n} variables, then the {@code m} values, then one free node. A
     * variable points to its values except the one it is matched to ({@code matchedAt} is that
     * value's position in its row), a value to the variable matched to it or else to the free node,
     * and the free node to every value when any value is free.
     */
    private record ResidualGraph(int n, int m, int[][] varAdj, int[] matchVal, int[] matchedAt,
                                 boolean hasFreeValues) implements TarjanSCC.Graph {
        @Override
        public int nodeCount() {
            return n + m + 1;
        }

        @Override
        public int degree(int node) {
            if (node < n) return varAdj[node].length - 1;
            if (node < n + m) return 1;
            return hasFreeValues ? m : 0;
        }

        @Override
        public int successor(int node, int index) {
            if (node < n) return n + varAdj[node][index < matchedAt[node] ? index : index + 1];
            if (node < n + m) {
                int variable = matchVal[node - n];
                return variable == -1 ? n + m : variable;
            }
            return n + index;
        }
    }

    /** The scope's variables and, at the same positions, their domains, fetched once per call. */
    private record ScopeDomains<T>(List<Variable<T>> vars, DiscreteDomain<T>[] doms) {}

    @SuppressWarnings("unchecked")
    private ScopeDomains<T> scopeDomains(Map<Variable<?>, Domain<?>> domains, MatchingState state) {
        List<Variable<T>> vars = (List<Variable<T>>) state.vars;
        DiscreteDomain<T>[] doms = new DiscreteDomain[vars.size()];
        for (int i = 0; i < doms.length; i++) doms[i] = (DiscreteDomain<T>) domains.get(vars.get(i));
        return new ScopeDomains<>(vars, doms);
    }

    /** {@code domains}' graph, read from every variable, and no matching yet. */
    @Override
    @SuppressWarnings("unchecked")
    public MatchingState initialState(@NonNull Map<Variable<?>, Domain<?>> domains) {
        List<Variable<T>> vars = List.copyOf((Set<Variable<T>>) (Set<?>) getVariables());
        Map<Variable<?>, Integer> positions = HashMap.newHashMap(vars.size());
        for (int i = 0; i < vars.size(); i++) positions.put(vars.get(i), i);
        DiscreteDomain<T>[] doms = new DiscreteDomain[vars.size()];
        for (int i = 0; i < doms.length; i++) doms[i] = (DiscreteDomain<T>) domains.get(vars.get(i));
        ValueIndex values = ValueIndex.over(doms);
        int[][] rows = new int[doms.length][];
        int[] matching = new int[doms.length];
        for (int i = 0; i < doms.length; i++) {
            Collection<T> domain = doms[i].asCollection();
            int[] row = new int[domain.size()];
            int k = 0;
            for (T value : domain) row[k++] = values.add(value);
            rows[i] = row;
            matching[i] = -1;
        }
        return new MatchingState(vars, positions, values, rows, matching);
    }

    /**
     * Drops {@code variable}'s row, which the next matching rebuilds: about half of all calls end
     * at {@link #admitsNoHallSet} and need no row at all.
     */
    @Override
    public void update(@NonNull MatchingState state, @NonNull Variable<?> variable,
                       @NonNull Map<Variable<?>, Domain<?>> domains) {
        state.rows[state.positions.get(variable)] = null;
    }

    /**
     * A maximum matching in {@code state}'s graph, which describes {@code scope}'s domains, starting
     * from {@code state}'s last matching where it still holds.
     */
    @SuppressWarnings("unchecked")
    private MatchingResult computeMatching(ScopeDomains<T> scope, MatchingState state) {
        List<Variable<T>> vars = scope.vars();
        DiscreteDomain<T>[] doms = scope.doms();
        int n = vars.size();
        int[][] varAdj = state.rows;
        for (int i = 0; i < n; i++) {
            if (varAdj[i] != null) continue;
            Collection<T> domain = doms[i].asCollection();
            int[] row = new int[domain.size()];
            int k = 0;
            for (T value : domain) row[k++] = state.values.indexOf(value);
            varAdj[i] = row;
        }
        List<Object> valueList = state.values.values;
        int m = valueList.size();

        int[] matchVar = new int[n];
        int[] matchVal = new int[m];
        Arrays.fill(matchVar, -1);
        Arrays.fill(matchVal, -1);

        // Start from the last matching where it still holds; then a free value greedily, and only
        // then search for augmenting paths: from a near-maximum matching few roots are left.
        int matchingSize = 0;
        int[] previous = state.matching;
        for (int i = 0; i < n; i++) {
            // A matching is injective, so no earlier variable has claimed the value yet.
            int j = previous[i];
            if (j != -1 && doms[i].contains(valueList.get(j))) {
                matchVar[i] = j;
                matchVal[j] = i;
                matchingSize++;
            }
        }
        for (int i = 0; i < n; i++) {
            if (matchVar[i] != -1) continue;
            for (int j : varAdj[i]) {
                if (matchVal[j] == -1) {
                    matchVar[i] = j;
                    matchVal[j] = i;
                    matchingSize++;
                    break;
                }
            }
        }
        AugmentingPath path = new AugmentingPath(n, m);
        for (int i = 0; i < n; i++) {
            if (matchVar[i] == -1 && path.augment(i, varAdj, matchVar, matchVal)) matchingSize++;
        }

        state.matching = matchVar;
        return new MatchingResult((List<Variable<?>>) (List<?>) vars, valueList, varAdj, matchVar, matchVal, matchingSize);
    }

    /**
     * Régin's GAC propagator: bipartite matching + Tarjan SCC.
     * Detects naked pairs/triples and any other Hall-set violation without backtracking.
     *
     * @see <a href="https://doi.org/10.1016/0004-3702(94)90060-4">Régin (1994)</a>
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return propagateFrom(domains, initialState(domains));
    }

    /** {@link #propagate}, from the graph and last matching kept in {@code state}. */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagateFrom(@NonNull Map<Variable<?>, Domain<?>> domains,
                                                                @NonNull MatchingState state) {
        ScopeDomains<T> scope = scopeDomains(domains, state);
        if (admitsNoHallSet(scope.doms())) return Optional.of(Map.of());
        MatchingResult matching = computeMatching(scope, state);
        List<Variable<?>> vars = matching.vars();
        List<Object> valueList = matching.valueList();
        int[][] varAdj = matching.varAdj();
        int[] matchVar = matching.matchVar();
        int[] matchVal = matching.matchVal();
        int n = vars.size();
        int m = valueList.size();

        if (matching.matchingSize() < n) return Optional.empty();

        int[] matchedAt = new int[n];
        for (int i = 0; i < n; i++) {
            int[] adjacent = varAdj[i];
            int k = 0;
            while (adjacent[k] != matchVar[i]) k++;
            matchedAt[i] = k;
        }
        boolean hasFreeValues = false;
        for (int j = 0; j < m && !hasFreeValues; j++) hasFreeValues = matchVal[j] == -1;

        int[] scc = TarjanSCC.compute(new ResidualGraph(n, m, varAdj, matchVal, matchedAt, hasFreeValues));

        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int mv = matchVar[i];
            DiscreteDomain<T> dom = scope.doms()[i];
            DiscreteDomain.Builder<T> builder = null;
            for (int vj : varAdj[i]) {
                if (vj != mv && scc[i] != scc[n + vj]) {
                    if (builder == null) builder = dom.toBuilder();
                    builder.delete((T) valueList.get(vj));
                }
            }
            if (builder != null) {
                updates.put(vars.get(i), builder.build());
            }
        }
        return Optional.of(updates);
    }

    /**
     * Whether no set of variables can be a Hall set -- {@code k} variables whose domains hold at
     * most {@code k} values between them -- so {@link #propagate} would find {@code domains}
     * feasible and prune nothing, which only a Hall set causes. A Hall set of unassigned variables
     * needs {@code k} of them with at most {@code k} values each, for some {@code k} below their
     * number; an assigned variable joins one only through a value another domain still holds.
     * Reads sizes and assigned values, never a whole domain unless it is smaller than the assigned values.
     */
    private static boolean admitsNoHallSet(DiscreteDomain<?>[] doms) {
        int n = doms.length;
        int[] countBySize = new int[n];
        int unassigned = 0;
        for (DiscreteDomain<?> domain : doms) {
            int size = domain.size();
            if (size == 0) return false;
            if (size > 1) {
                unassigned++;
                if (size < n) countBySize[size]++;
            }
        }
        int atMost = 0;
        for (int k = 2; k < unassigned; k++) {
            atMost += countBySize[k];
            if (atMost >= k) return false;
        }
        Set<Object> assigned = HashSet.newHashSet(n - unassigned);
        for (DiscreteDomain<?> domain : doms) {
            if (domain.isSingleton() && !assigned.add(domain.singleValue().orElseThrow())) return false;
        }
        for (DiscreteDomain<?> domain : doms) {
            if (domain.isSingleton()) continue;
            // Collections.disjoint looks values up in its first argument when that is a Set,
            // iterating the second; so the smaller side is passed second.
            Collection<?> values = domain.asCollection();
            boolean clear = values.size() <= assigned.size()
                    ? Collections.disjoint(assigned, values)
                    : Collections.disjoint(values, assigned);
            if (!clear) return false;
        }
        return true;
    }

    /**
     * Finds the Hall-violating variable subset via the standard alternating-reachability
     * construction (the constructive proof of König/Hall's theorem): starting from a variable left
     * unmatched by the maximum matching, {@code z} is every variable reachable by alternating
     * paths. This set is guaranteed to have {@code |N(z)| < |z|} — a genuine Hall violation — since
     * `exposed` has no augmenting path in a maximum matching.
     * <p>
     * Deliberately no {@code matchedVar != -1} or {@code z.add(...)}-truthiness guard: both are
     * mathematically impossible to fail here. A free value reachable from {@code exposed} would
     * itself complete an augmenting path from {@code exposed}, contradicting the matching's
     * maximality; and since the matching is injective, each variable is matched to exactly one
     * value, so it can only ever be proposed for {@code z}-membership once. Adding checks for
     * cases that provably can't happen would only create untestable dead branches under this
     * project's 100%-branch-coverage requirement.
     */
    private Set<Integer> hallViolatingVars(int exposed, int[][] varAdj, int[] matchVal) {
        Set<Integer> z = new HashSet<>();
        Set<Integer> visitedValues = new HashSet<>();
        Deque<Integer> queue = new ArrayDeque<>();
        z.add(exposed);
        queue.add(exposed);
        while (!queue.isEmpty()) {
            int i = queue.poll();
            for (int vj : varAdj[i]) {
                if (visitedValues.add(vj)) {
                    int matchedVar = matchVal[vj];
                    z.add(matchedVar);
                    queue.add(matchedVar);
                }
            }
        }
        return z;
    }

    /**
     * Finds the Hall-violating variable subset via {@link #hallViolatingVars}, or
     * {@link Optional#empty()} if the matching is already perfect (no violation): the subset
     * {@link #explainInfeasible} cites, as a ground or a range reason. Its matching starts from a
     * fresh state, so the subset depends on {@code domains} alone.
     */
    private Optional<List<Variable<?>>> findHallViolatingSubset(Map<Variable<?>, Domain<?>> domains) {
        // A fresh state: the subset grows from whichever variable the matching leaves exposed, so a
        // kept matching would let the explanation depend on what this constraint saw before.
        MatchingState state = initialState(domains);
        MatchingResult matching = computeMatching(scopeDomains(domains, state), state);
        int n = matching.vars().size();
        if (matching.matchingSize() >= n) return Optional.empty();

        // matchingSize < n guarantees some variable is unmatched.
        int exposed = IntStream.range(0, n).filter(i -> matching.matchVar()[i] == -1).findFirst().orElseThrow();
        Set<Integer> z = hallViolatingVars(exposed, matching.varAdj(), matching.matchVal());
        return Optional.of(z.stream().map(matching.vars()::get).toList());
    }

    /**
     * Attributes a Hall-set violation to the Hall-violating subset found by
     * {@link #findHallViolatingSubset}: first tries a ground reason via
     * {@link Propagatable#allSingletonReason} — sound only when every variable in the subset is
     * currently singleton, and by pigeonhole always reducible to a simple pairwise collision when
     * it applies, since a singleton subset of size {@code k} occupies at most {@code k-1} distinct
     * values. When that's not available (e.g. three variables each with domain {@code {1,2}}, the
     * actual reason Régin's algorithm exists instead of plain pairwise decomposition), falls back
     * to a {@link RangeNogoodConstraint} over the same subset's current bounds — sound because
     * {@link #propagate} already reported infeasible given exactly these domains, and tighter than
     * the generic {@link io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency} tier-2 fallback would be, since it's scoped to just
     * the Hall-violating subset rather than every variable this constraint covers.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return findHallViolatingSubset(domains).flatMap(zVars -> {
            Map<Variable<?>, Object> ground = Propagatable.allSingletonReason(zVars, domains);
            if (!ground.isEmpty()) return GroundNogoodConstraint.fromReason(ground);
            return RangeNogoodConstraint.fromCurrentBounds(zVars, domains);
        });
    }

    /**
     * Kuhn's augmenting-path search, depth first, with the path on explicit stacks rather than the
     * thread's: a path can pass through every variable, and recursing that deep overflowed the
     * stack at a few thousand. It tries values in the same order a recursive search would, so it
     * finds the same matching. One instance serves every search of a matching, marking the values
     * each search has visited with that search's own stamp instead of clearing an array per root.
     */
    private static final class AugmentingPath {
        /** The variable at each depth of the current path. */
        private final int[] variables;
        /** How many of that variable's values the search has tried. */
        private final int[] tried;
        /** The value that variable takes on the path. */
        private final int[] values;
        /** Per value, the stamp of the last search that visited it. */
        private final int[] visitedAt;
        @NonFinal private int stamp;

        AugmentingPath(int variableCount, int valueCount) {
            variables = new int[variableCount];
            tried = new int[variableCount];
            values = new int[variableCount];
            visitedAt = new int[valueCount];
        }

        /** Extends the matching by a path from unmatched variable {@code root}, if there is one. */
        boolean augment(int root, int[][] adj, int[] matchVar, int[] matchVal) {
            stamp++;
            int depth = 0;
            variables[0] = root;
            tried[0] = 0;
            while (depth >= 0) {
                int[] candidates = adj[variables[depth]];
                if (tried[depth] == candidates.length) {
                    depth--;
                    continue;
                }
                int value = candidates[tried[depth]++];
                if (visitedAt[value] == stamp) continue;
                visitedAt[value] = stamp;
                values[depth] = value;
                if (matchVal[value] == -1) {
                    for (int d = depth; d >= 0; d--) {
                        matchVar[variables[d]] = values[d];
                        matchVal[values[d]] = variables[d];
                    }
                    return true;
                }
                depth++;
                variables[depth] = matchVal[value];
                tried[depth] = 0;
            }
            return false;
        }
    }


    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.quadratic(getNumVariables());
    }

    /** {@inheritDoc} Régin's generalised arc consistency. */
    @Override
    public boolean isIdempotent() {
        return true;
    }
}
