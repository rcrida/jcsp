package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.search.Assignment;
import lombok.experimental.SuperBuilder;
import lombok.val;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.BinaryDecomposable;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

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
 * This implementation is thread-safe as it uses immutable data structures
 * provided by the {@link Assignment} and ensures no internal state mutation.
 */
@SuperBuilder
public class AllDiffConstraint<T> extends UniformNaryConstraint<T> implements Propagatable, BinaryDecomposable {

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
        val binaryConstraints = new HashSet<BinaryConstraint<?, ?>>();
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
                                   List<List<Integer>> varAdj, int[] matchVar, int[] matchVal,
                                   int matchingSize) {}

    @SuppressWarnings("unchecked")
    private MatchingResult computeMatching(Map<Variable<?>, Domain<?>> domains) {
        List<Variable<T>> vars = new ArrayList<>((Set<Variable<T>>) (Set<?>) getVariables());
        int n = vars.size();

        List<Object> valueList = new ArrayList<>();
        Map<Object, Integer> valueIndex = new LinkedHashMap<>();
        for (Variable<T> v : vars) {
            DiscreteDomain<T> dom = (DiscreteDomain<T>) domains.get(v);
            for (T val : dom.toList()) {
                if (!valueIndex.containsKey(val)) {
                    valueIndex.put(val, valueList.size());
                    valueList.add(val);
                }
            }
        }
        int m = valueList.size();

        List<List<Integer>> varAdj = new ArrayList<>(n);
        for (Variable<T> v : vars) {
            DiscreteDomain<T> dom = (DiscreteDomain<T>) domains.get(v);
            varAdj.add(dom.stream().map(val -> valueIndex.get(val)).toList());
        }

        int[] matchVar = new int[n];
        int[] matchVal = new int[m];
        Arrays.fill(matchVar, -1);
        Arrays.fill(matchVal, -1);

        int matchingSize = 0;
        AugmentingPath path = new AugmentingPath(n);
        for (int i = 0; i < n; i++) {
            if (path.augment(i, varAdj, matchVar, matchVal, new boolean[m])) matchingSize++;
        }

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
        MatchingResult matching = computeMatching(domains);
        List<Variable<?>> vars = matching.vars();
        List<Object> valueList = matching.valueList();
        List<List<Integer>> varAdj = matching.varAdj();
        int[] matchVar = matching.matchVar();
        int[] matchVal = matching.matchVal();
        int n = vars.size();
        int m = valueList.size();

        if (matching.matchingSize() < n) return Optional.empty();

        int freeNode = n + m;
        int totalNodes = freeNode + 1;
        List<List<Integer>> graph = new ArrayList<>(totalNodes);
        for (int i = 0; i < totalNodes; i++) graph.add(new ArrayList<>());

        for (int i = 0; i < n; i++) {
            int mv = matchVar[i];
            graph.get(n + mv).add(i);
            for (int vj : varAdj.get(i)) {
                if (vj != mv) graph.get(i).add(n + vj);
            }
        }
        boolean hasFreeValues = false;
        for (int j = 0; j < m; j++) {
            if (matchVal[j] == -1) {
                graph.get(n + j).add(freeNode);
                hasFreeValues = true;
            }
        }
        if (hasFreeValues) {
            for (int j = 0; j < m; j++) graph.get(freeNode).add(n + j);
        }

        int[] scc = TarjanSCC.compute(graph, totalNodes);

        Map<Variable<?>, Domain<?>> updates = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int mv = matchVar[i];
            DiscreteDomain<T> dom = (DiscreteDomain<T>) domains.get(vars.get(i));
            DiscreteDomain.Builder<T> builder = null;
            for (int vj : varAdj.get(i)) {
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
    private Set<Integer> hallViolatingVars(int exposed, List<List<Integer>> varAdj, int[] matchVal) {
        Set<Integer> z = new HashSet<>();
        Set<Integer> visitedValues = new HashSet<>();
        Deque<Integer> queue = new ArrayDeque<>();
        z.add(exposed);
        queue.add(exposed);
        while (!queue.isEmpty()) {
            int i = queue.poll();
            for (int vj : varAdj.get(i)) {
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
     * {@link Optional#empty()} if the matching is already perfect (no violation). Shared by
     * {@link #explainInfeasible} (which further requires every one to be singleton for a ground
     * reason) and range-based citation of the same subset, so the matching/Hall-subset computation
     * lives in exactly one place.
     */
    private Optional<List<Variable<?>>> findHallViolatingSubset(Map<Variable<?>, Domain<?>> domains) {
        MatchingResult matching = computeMatching(domains);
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
     * finds the same matching. One instance serves every search of a matching.
     */
    private static final class AugmentingPath {
        /** The variable at each depth of the current path. */
        private final int[] variables;
        /** How many of that variable's values the search has tried. */
        private final int[] tried;
        /** The value that variable takes on the path. */
        private final int[] values;

        AugmentingPath(int variableCount) {
            variables = new int[variableCount];
            tried = new int[variableCount];
            values = new int[variableCount];
        }

        /** Extends the matching by a path from unmatched variable {@code root}, if there is one. */
        boolean augment(int root, List<List<Integer>> adj, int[] matchVar, int[] matchVal, boolean[] visited) {
            int depth = 0;
            variables[0] = root;
            tried[0] = 0;
            while (depth >= 0) {
                List<Integer> candidates = adj.get(variables[depth]);
                if (tried[depth] == candidates.size()) {
                    depth--;
                    continue;
                }
                int value = candidates.get(tried[depth]++);
                if (visited[value]) continue;
                visited[value] = true;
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

}
