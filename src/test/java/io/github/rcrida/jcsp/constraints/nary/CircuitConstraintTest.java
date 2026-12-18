package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class CircuitConstraintTest {
    final Variable.Factory F = new Variable.Factory();

    Variable<Integer> s0 = F.create("s0");
    Variable<Integer> s1 = F.create("s1");
    Variable<Integer> s2 = F.create("s2");
    Variable<Integer> s3 = F.create("s3");

    static NumericDiscreteDomain<Integer> dom(Integer... values) {
        return NumericDiscreteDomain.of(values);
    }

    // --- decomposition ---

    @Test
    void decomposition_overThreeSuccessors_isPropagatedByTheConstraintItself() {
        var wide = CircuitConstraint.of(List.of(s0, s1, s2));
        var pair = CircuitConstraint.of(List.of(s0, s1));

        assertThat(wide.propagatesItsDecomposition()).isTrue();
        assertThat(pair.propagatesItsDecomposition()).isFalse();
        assertThat(pair.hasBinaryDecomposition()).isTrue();
        assertThat(CircuitConstraint.of(List.of(s0)).hasBinaryDecomposition()).isFalse();
        assertThat(wide.mayDecomposeInto(io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint.class)).isTrue();
    }

    // --- factory ---

    @Test
    void of_empty_asserts() {
        assertThatThrownBy(() -> CircuitConstraint.of(List.of()))
                .isInstanceOf(AssertionError.class);
    }

    // --- isSatisfiedBy ---

    @Test
    void isSatisfiedBy_validCircuit() {
        // 0->1->2->0
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(s0, 1, s1, 2, s2, 0)))).isTrue();
    }

    @Test
    void isSatisfiedBy_subTour() {
        // 0->1->0 (node 2 isolated)
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(s0, 1, s1, 0, s2, 2)))).isFalse();
    }

    @Test
    void isSatisfiedBy_revisitsNonStartNode() {
        // 0->1, 1->2, 2->1, 3->3: path from node 0 revisits node 1 without closing to node 0
        var c = CircuitConstraint.of(List.of(s0, s1, s2, s3));
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(s0, 1, s1, 2, s2, 1, s3, 3)))).isFalse();
    }

    @Test
    void isSatisfiedBy_partialAssignment_optimistic() {
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(s0, 1)))).isTrue();
    }

    @Test
    void isSatisfiedBy_valueAboveRange() {
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(s0, 3, s1, 0, s2, 1)))).isFalse();
    }

    @Test
    void isSatisfiedBy_valueBelowRange() {
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        assertThat(c.isSatisfiedBy(Assignment.of(Map.of(s0, -1, s1, 0, s2, 1)))).isFalse();
    }

    // --- getAsBinaryConstraints ---

    @Test
    void getAsBinaryConstraints_nThreeGivesThreePairs() {
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        assertThat(c.getAsBinaryConstraints()).hasSize(3);
    }

    // --- propagate ---

    @Test
    void propagate_singleNode_noChange() {
        // n == 1: self-loop removal skipped; node 0 -> 0 is the only (degenerate) circuit
        var c = CircuitConstraint.of(List.of(s0));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(s0, dom(0)));
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagate_noChange_returnsEmptyMap() {
        // Self-loop free, all-different consistent, no singletons.
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(
                s0, dom(1, 2), s1, dom(0, 2), s2, dom(0, 1)));
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagate_selfLoopRemoval() {
        // Every node may point to itself; propagation strips the self-value from each.
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(
                s0, dom(0, 1, 2), s1, dom(0, 1, 2), s2, dom(0, 1, 2)));
        assertThat(result).isPresent();
        assertThat(result.get().get(s0)).isEqualTo(dom(1, 2));
        assertThat(result.get().get(s1)).isEqualTo(dom(0, 2));
        assertThat(result.get().get(s2)).isEqualTo(dom(0, 1));
    }

    @Test
    void propagate_selfLoopRemovalCausesEmptyDomain() {
        // Node 0 can only point to itself -> empty after self-loop removal.
        var c = CircuitConstraint.of(List.of(s0, s1));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(s0, dom(0), s1, dom(0, 1)));
        assertThat(result).isEmpty();
    }

    @Test
    void propagate_singletonPropagation() {
        // s0 fixed to 1 -> value 1 removed from every other domain that holds it.
        var c = CircuitConstraint.of(List.of(s0, s1, s2, s3));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(
                s0, dom(1), s1, dom(2, 3), s2, dom(0, 1, 3), s3, dom(0, 2)));
        assertThat(result).isPresent();
        assertThat(result.get().get(s2)).isEqualTo(dom(0, 3));
        assertThat(result.get()).containsOnlyKeys(s2);
    }

    @Test
    void propagate_singletonPropagationCausesEmptyDomain() {
        // s0 fixed to 2; s1's only value is 2 -> emptied.
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(
                s0, dom(2), s1, dom(2), s2, dom(0, 1)));
        assertThat(result).isEmpty();
    }

    @Test
    void propagate_subTourElimination() {
        // s0 fixed to 1, s3 fixed to 2: open chains 0->1 and 3->2 whose endpoints
        // (nodes 1 and 2) must not close back to their chain starts (nodes 0 and 3).
        var c = CircuitConstraint.of(List.of(s0, s1, s2, s3));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(
                s0, dom(1), s1, dom(0, 3), s2, dom(0, 3), s3, dom(1, 2)));
        assertThat(result).isPresent();
        // s3 -> {2} via singleton step (s0=1 removes 1 from s3)
        assertThat(result.get().get(s3)).isEqualTo(dom(2));
        // endpoint node 1 (s1) cannot return to chain start node 0: drop value 0
        assertThat(result.get().get(s1)).isEqualTo(dom(3));
        // endpoint node 2 (s2) cannot return to chain start node 3: drop value 3
        assertThat(result.get().get(s2)).isEqualTo(dom(0));
    }

    @Test
    void propagate_prematureCycle_returnsEmpty() {
        // s0=1, s1=0 form the sub-cycle 0->1->0 before all 4 nodes are covered.
        var c = CircuitConstraint.of(List.of(s0, s1, s2, s3));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(
                s0, dom(1), s1, dom(0), s2, dom(0, 3), s3, dom(0, 2)));
        assertThat(result).isEmpty();
    }

    @Test
    void propagate_fullCircuit_noPruning() {
        // All singletons forming the full circuit 0->1->2->0: valid, nothing to prune.
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        var result = c.propagate(Map.<Variable<?>, Domain<?>>of(
                s0, dom(1), s1, dom(2), s2, dom(0)));
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    // --- explainInfeasible ---

    @Test
    void explainInfeasible_selfLoopForced_attributesSingleNode() {
        // Node 0 can only point to itself -> the singleton self-loop alone is a sufficient reason.
        var c = CircuitConstraint.of(List.of(s0, s1));
        var domains = Map.<Variable<?>, Domain<?>>of(s0, dom(0), s1, dom(0, 1));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(GroundNogoodConstraint.of(Map.of(s0, 0)));
    }

    @Test
    void explainInfeasible_duplicateSuccessor_attributesBothNodes() {
        // s0 fixed to 2; s1's only value is 2 -> both singletons pointing to the same node 2.
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        var domains = Map.<Variable<?>, Domain<?>>of(s0, dom(2), s1, dom(2), s2, dom(0, 1));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(GroundNogoodConstraint.of(Map.of(s0, 2, s1, 2)));
    }

    @Test
    void explainInfeasible_prematureCycle_attributesWholeChain() {
        // s0=1, s1=0 form the sub-cycle 0->1->0 before all 4 nodes are covered.
        var c = CircuitConstraint.of(List.of(s0, s1, s2, s3));
        var domains = Map.<Variable<?>, Domain<?>>of(
                s0, dom(1), s1, dom(0), s2, dom(0, 3), s3, dom(0, 2));
        assertThat(c.propagate(domains)).isEmpty();
        assertThat(c.explainInfeasible(domains)).contains(GroundNogoodConstraint.of(Map.of(s0, 1, s1, 0)));
    }

    @Test
    void explainInfeasible_noConflict_returnsEmptyReason() {
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        var domains = Map.<Variable<?>, Domain<?>>of(
                s0, dom(1, 2), s1, dom(0, 2), s2, dom(0, 1));
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_singleNode_returnsEmptyReason() {
        // n == 1: self-loop removal is skipped entirely (n > 1 guard is false).
        var c = CircuitConstraint.of(List.of(s0));
        var domains = Map.<Variable<?>, Domain<?>>of(s0, dom(0));
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_selfLoopPrunedWithoutEmptying_cascadesToValidCircuit() {
        // s0's self-loop (0) is pruned from {0,2} leaving {2} (non-empty) rather than emptying it;
        // that singleton then cascades through singleton-propagation into a fully valid circuit
        // 0->2->1->0, so no conflict is ever found -- exercises the self-loop prune's non-empty path.
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        var domains = Map.<Variable<?>, Domain<?>>of(s0, dom(0, 2), s1, dom(0, 2), s2, dom(0, 1));
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_chainReachesUnassignedNode_returnsEmptyReason() {
        // s0 is fixed to node 1, but node 1 (s1) is left open -- the chain from s0 breaks off at
        // an unassigned node rather than closing a cycle, so subtour detection finds nothing.
        var c = CircuitConstraint.of(List.of(s0, s1, s2, s3));
        var domains = Map.<Variable<?>, Domain<?>>of(
                s0, dom(1), s1, dom(0, 2), s2, dom(0, 3), s3, dom(0, 2));
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_fullValidCircuit_returnsEmptyReason() {
        // 0->1->2->3->0: every node singleton, forming one complete Hamiltonian circuit across
        // all four nodes -- the chain closes with visited.size() == n, so it's not a sub-tour.
        var c = CircuitConstraint.of(List.of(s0, s1, s2, s3));
        var domains = Map.<Variable<?>, Domain<?>>of(
                s0, dom(1), s1, dom(2), s2, dom(3), s3, dom(0));
        assertThat(c.explainInfeasible(domains)).isEmpty();
    }

    // --- toString / equality ---

    @Test
    void toString_showsRelation() {
        var c = CircuitConstraint.of(List.of(s0, s1, s2));
        assertThat(c.toString()).isEqualTo("<(s0, s1, s2), circuit(n=3)>");
    }

    @Test
    void equality() {
        var a = CircuitConstraint.of(List.of(s0, s1, s2));
        var b = CircuitConstraint.of(List.of(s0, s1, s2));
        var different = CircuitConstraint.of(List.of(s0, s1));
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(different);
        assertThat(a).isNotEqualTo(null);
        assertThat(a).isNotEqualTo("not a constraint");
    }

    // --- CSP builder method ---

    @Test
    void cspBuilder_circuitConstraint_method() {
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, dom(1, 2))
                .variableDomain(s1, dom(0, 2))
                .variableDomain(s2, dom(0, 1))
                .circuitConstraint(List.of(s0, s1, s2))
                .build();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp).getSolutions()).hasSize(2);
    }

    // --- solver integration ---

    @Test
    void solver_threeNodeCircuit_solutionCount() {
        // Domains exclude self-loops; the only Hamiltonian circuits are
        // 0->1->2->0 and 0->2->1->0.
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, dom(1, 2))
                .variableDomain(s1, dom(0, 2))
                .variableDomain(s2, dom(0, 1))
                .constraint(CircuitConstraint.of(List.of(s0, s1, s2)))
                .build();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp).getSolutions()).hasSize(2);
    }

    // --- sub-tour pass: a chain over every node ---

    @Test
    void propagate_aChainThroughEveryNode_mayCloseBackToItsStart() {
        // The singleton pass fixes n0 -> 2, completing the chain 5 -> 0 -> 2 -> 4 -> 3 -> 1,
        // whose endpoint 1 must close back to 5: that is the circuit, not a sub-tour.
        List<Variable<Integer>> s = java.util.stream.IntStream.range(0, 6).mapToObj(i -> F.<Integer>create("n" + i)).toList();
        var circuit = CircuitConstraint.of(s);
        Map<Variable<?>, Domain<?>> domains = Map.of(s.get(0), dom(2, 3), s.get(1), dom(2, 5), s.get(2), dom(4),
                s.get(3), dom(1), s.get(4), dom(3), s.get(5), dom(0));

        var result = circuit.propagate(domains);

        assertThat(result).isPresent();
        assertThat(result.get().get(s.get(0))).isEqualTo(dom(2));
        assertThat(result.get().getOrDefault(s.get(1), domains.get(s.get(1))).contains(5)).isTrue();
    }

    @Test
    void propagate_keepsEveryValueOfEveryCircuitTheDomainsAllow() {
        var random = new java.util.Random(75);
        List<Variable<Integer>> all = java.util.stream.IntStream.range(0, 6).mapToObj(i -> F.<Integer>create("r" + i)).toList();
        for (int trial = 0; trial < 3000; trial++) {
            int n = 3 + random.nextInt(4);
            List<Variable<Integer>> s = all.subList(0, n);
            Map<Variable<?>, Domain<?>> domains = new java.util.HashMap<>();
            for (var v : s) {
                List<Integer> values = new java.util.ArrayList<>();
                for (int value = 0; value < n; value++) if (random.nextInt(3) > 0) values.add(value);
                if (values.isEmpty()) values.add(random.nextInt(n));
                domains.put(v, NumericDiscreteDomain.of(values.toArray(Integer[]::new)));
            }
            var result = CircuitConstraint.of(s).propagate(domains);
            for (int[] tour : circuitsWithin(s, domains)) {
                assertThat(result).as("trial %d: %s", trial, domains).isPresent();
                for (int i = 0; i < n; i++) {
                    Domain<?> kept = result.get().getOrDefault(s.get(i), domains.get(s.get(i)));
                    assertThat(kept.contains(tour[i])).as("trial %d: %s", trial, domains).isTrue();
                }
            }
        }
    }

    /** Every Hamiltonian circuit, as a successor array, whose successors {@code domains} allow. */
    private static List<int[]> circuitsWithin(List<Variable<Integer>> s, Map<Variable<?>, Domain<?>> domains) {
        int n = s.size();
        List<int[]> circuits = new java.util.ArrayList<>();
        int[] tour = new int[n];
        extend(0, 1, new boolean[n], tour, s, domains, circuits);
        return circuits;
    }

    private static void extend(int node, int depth, boolean[] visited, int[] tour, List<Variable<Integer>> s,
                               Map<Variable<?>, Domain<?>> domains, List<int[]> circuits) {
        int n = s.size();
        visited[node] = true;
        for (int next = 0; next < n; next++) {
            boolean closes = depth == n && next == 0;
            if ((closes || !visited[next]) && domains.get(s.get(node)).contains(next)) {
                tour[node] = next;
                if (closes) circuits.add(tour.clone());
                else if (depth < n) extend(next, depth + 1, visited, tour, s, domains, circuits);
            }
        }
        visited[node] = false;
    }
}
