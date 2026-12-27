package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.BinaryDecomposable;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.NumericSingletonDomain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Singular;
import lombok.experimental.SuperBuilder;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Enforces that a list of integer "successor" variables forms a single circuit through
 * <em>some</em> of the {@code n} nodes, with every node outside that circuit pointing at itself.
 * The list is 0-indexed: {@code successors.get(i)} represents node {@code i}, a value
 * {@code j != i} means "the successor of node {@code i} is node {@code j}", and
 * {@code successors.get(i) == i} means node {@code i} takes no part in the circuit.
 * <p>
 * This is XCSP3's {@code circuit} and Choco's {@code subCircuit}, and it is strictly weaker than
 * {@link CircuitConstraint}, which is MiniZinc's {@code circuit} and admits no self-loops at all.
 * Reading one as the other is not a conservative approximation in either direction: requiring a
 * Hamiltonian circuit rejects valid sub-circuit solutions, and a caller wanting every node visited
 * gets no such guarantee from this class. See
 * <a href="../../../../../../../docs/adr/0027-xcsp3-circuit-is-a-sub-circuit.md">ADR-0027</a>.
 * <p>
 * Three conditions, matching {@code org.xcsp.parser.callbacks.SolutionChecker}'s own reading of
 * {@code circuit} exactly:
 * <ul>
 *   <li>the successors are a permutation of {@code 0..n-1} — a circuit plus self-loops on the
 *       excluded nodes is a bijection;</li>
 *   <li>at least one node is <em>not</em> a self-loop, so the circuit is non-empty;</li>
 *   <li>following successors from any non-self-loop node returns to it after visiting every
 *       non-self-loop node — one circuit, not several.</li>
 * </ul>
 */
@Slf4j
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class SubCircuitConstraint extends NaryConstraint implements Propagatable, BinaryDecomposable {
    @Singular("successor") private final List<Variable<Integer>> successors;

    public static SubCircuitConstraint of(@NonNull List<Variable<Integer>> successors) {
        assert !successors.isEmpty() : "SubCircuitConstraint requires at least one successor";
        var builder = builder();
        for (var v : successors) {
            builder.variable(v).successor(v);
        }
        return builder.build();
    }

    /**
     * The permutation check runs before the walk, and the walk relies on it: in a permutation every
     * node lies on exactly one cycle, so following successors from any node is guaranteed to return
     * to it, and a self-loop is its own cycle and can never be reached from elsewhere. That is what
     * lets the walk below terminate with no step counter and no self-loop guard.
     */
    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        int n = successors.size();
        int[] next = new int[n];
        for (int i = 0; i < n; i++) {
            var value = assignment.getValue(successors.get(i));
            if (value.isEmpty()) return true;
            int j = value.get();
            if (j < 0 || j >= n) return false;
            next[i] = j;
        }
        boolean[] taken = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (taken[next[i]]) return false;
            taken[next[i]] = true;
        }
        int active = 0;
        int start = -1;
        for (int i = 0; i < n; i++) {
            if (next[i] != i) {
                active++;
                if (start < 0) start = i;
            }
        }
        if (active == 0) return false;
        int current = next[start];
        int steps = 1;
        while (current != start) {
            current = next[current];
            steps++;
        }
        return steps == active;
    }

    /**
     * The same all-different decomposition {@link CircuitConstraint} uses, sound here for the same
     * reason: the successors are a permutation either way.
     */
    @Override
    public Set<BinaryConstraint<?, ?>> getAsBinaryConstraints() {
        return AllDiffConstraint.<Integer>builder()
                .variables(new HashSet<>(successors))
                .build()
                .getAsBinaryConstraints();
    }

    /**
     * A permutation may consist of several disjoint cycles, or of nothing but self-loops; the
     * pairwise decomposition rules out neither, so it is not a sound stand-in for this constraint.
     */
    @Override
    public boolean isDecompositionComplete() {
        return false;
    }

    /**
     * Over three or more successors, {@link #propagate}'s duplicate-successor pass already gives arc
     * consistency on the pairwise not-equals.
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
        return AllDiffConstraint.decomposesIntoNotEquals(getVariables().size(), type);
    }

    /** The node a fixed successor points at, or {@code -1} when this node is not yet fixed. */
    private int fixedNext(int i, Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> updated) {
        DiscreteDomain<Integer> dom = CircuitPropagation.currentDomain(successors, i, domains, updated);
        return dom.isSingleton() ? dom.singleValue().orElseThrow() : -1;
    }

    /**
     * Once the fixed successors close a circuit, that circuit is the whole circuit — this constraint
     * permits exactly one — so every node outside it must be a self-loop, and is forced to be.
     * A node outside that <em>cannot</em> be a self-loop makes the closure infeasible.
     * <p>
     * Only a closed circuit licenses this. An open chain may still grow to take in further nodes,
     * so nothing outside it can be forced yet.
     */
    private Optional<Set<Variable<?>>> closedCircuitPass(Map<Variable<?>, Domain<?>> domains,
                                                          Map<Variable<?>, Domain<?>> updated) {
        int n = successors.size();
        Set<Integer> circuit = closedTravellingNodes(domains, updated);
        if (circuit == null) return Optional.empty();
        if (!isSingleCircuit(circuit, domains, updated)) {
            return Optional.of(citing(circuit));
        }
        for (int k = 0; k < n; k++) {
            if (circuit.contains(k)) continue;
            DiscreteDomain<Integer> dom = CircuitPropagation.currentDomain(successors, k, domains, updated);
            int self = k;
            if (!dom.contains(self)) {
                Set<Variable<?>> cited = citing(circuit);
                cited.add(successors.get(k));
                return Optional.of(cited);
            }
            if (!dom.isSingleton()) {
                log.debug("SubCircuitConstraint forced node {} to a self-loop outside the closed circuit", self);
                updated.put(successors.get(k), NumericSingletonDomain.of(self));
            }
        }
        return Optional.empty();
    }

    private Set<Variable<?>> citing(Set<Integer> nodes) {
        Set<Variable<?>> cited = new HashSet<>();
        nodes.forEach(i -> cited.add(successors.get(i)));
        return cited;
    }

    /**
     * The fixed nodes that travel (are not self-loops), if that set is closed under successor —
     * meaning no chain among them still leads somewhere undecided — or {@code null} otherwise.
     * <p>
     * Closure is what makes the set final: every travelling node's successor is itself a fixed
     * travelling node, so nothing further can join. Combined with the duplicate-successor pass
     * having already established in-degree at most one, such a set is exactly a disjoint union of
     * circuits, which is what lets {@link #isSingleCircuit} walk it without a revisit guard.
     */
    private Set<Integer> closedTravellingNodes(Map<Variable<?>, Domain<?>> domains,
                                               Map<Variable<?>, Domain<?>> updated) {
        int n = successors.size();
        Set<Integer> travelling = new LinkedHashSet<>();
        for (int i = 0; i < n; i++) {
            int following = fixedNext(i, domains, updated);
            if (following >= 0 && following != i) travelling.add(i);
        }
        if (travelling.isEmpty()) return null;
        for (int i : travelling) {
            if (!travelling.contains(fixedNext(i, domains, updated))) return null;
        }
        return travelling;
    }

    /**
     * Whether {@code circuit} is one circuit rather than several, found by walking from any member
     * and counting. Anything else — separate tours, or a walk that never comes back — is infeasible:
     * this constraint permits exactly one circuit, and the successors must be a permutation.
     * <p>
     * The step bound is load-bearing, not defensive. It is tempting to argue the walk must return to
     * {@code start} because the successors are a permutation, but nothing here establishes that:
     * {@link CircuitPropagation#duplicateSuccessorPass} is a single sweep, not a fixpoint, so when it
     * prunes an <em>already-visited</em> node down to a singleton that node's value is never
     * propagated onward. Two nodes can therefore end up fixed on the same successor — for instance
     * {@code n0={1,4}, n3={1,4}, n4={4}}, where eliminating 4 leaves both {@code n0} and {@code n3}
     * pointing at node 1. That is a rho shape, {@code start -> a -> b -> c -> a}, whose walk cycles
     * forever without ever meeting {@code start}. An unbounded loop here hung
     * {@code Mario-easy-4.xml.lzma} indefinitely, unresponsive to cancellation.
     * <p>
     * Reporting such a walk as not-a-single-circuit is sound rather than merely safe: it can only
     * arise from two nodes sharing a successor, which already violates the permutation requirement.
     */
    private boolean isSingleCircuit(Set<Integer> circuit, Map<Variable<?>, Domain<?>> domains,
                                    Map<Variable<?>, Domain<?>> updated) {
        int start = circuit.iterator().next();
        int current = fixedNext(start, domains, updated);
        for (int steps = 1; steps <= circuit.size(); steps++) {
            if (current == start) return steps == circuit.size();
            current = fixedNext(current, domains, updated);
        }
        return false;
    }

    /**
     * At least one node must leave its self-loop. Detected only once every node is fixed, since
     * until then any still-open node may yet become part of the circuit.
     */
    private Optional<Set<Variable<?>>> nonEmptyCircuitPass(Map<Variable<?>, Domain<?>> domains,
                                                            Map<Variable<?>, Domain<?>> updated) {
        int n = successors.size();
        for (int i = 0; i < n; i++) {
            if (fixedNext(i, domains, updated) != i) return Optional.empty();
        }
        Set<Variable<?>> cited = new HashSet<>(successors);
        return Optional.of(cited);
    }

    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (CircuitPropagation.duplicateSuccessorPass(successors, domains, updated).infeasible()) {
            return Optional.empty();
        }
        if (closedCircuitPass(domains, updated).isPresent()) return Optional.empty();
        if (nonEmptyCircuitPass(domains, updated).isPresent()) return Optional.empty();
        return Optional.of(updated);
    }

    /**
     * Replays {@link #propagate}'s passes on the same threaded domains until one fails, then cites
     * that pass's own variables via {@link ValueSetNogoodConstraint#fromCurrentState} — which keeps
     * a cited variable that is not yet singleton by naming its exact current value set, rather than
     * dropping it from the explanation.
     * <p>
     * Every pass cites the node its conclusion actually rests on, the closure pass included: that
     * the outside node cannot be a self-loop is a fact about <em>that node's</em> current domain, so
     * omitting it would assert the circuit alone is contradictory when it is not.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();

        PassOutcome duplicate = CircuitPropagation.duplicateSuccessorPass(successors, domains, updated);
        if (duplicate.infeasible()) return GroundNogoodConstraint.fromReason(duplicate.reason());

        Optional<Set<Variable<?>>> closed = closedCircuitPass(domains, updated);
        if (closed.isPresent()) {
            return ValueSetNogoodConstraint.fromCurrentState(closed.get(),
                    CircuitPropagation.merged(domains, updated));
        }
        Optional<Set<Variable<?>>> empty = nonEmptyCircuitPass(domains, updated);
        if (empty.isPresent()) {
            return ValueSetNogoodConstraint.fromCurrentState(empty.get(),
                    CircuitPropagation.merged(domains, updated));
        }
        return Optional.empty();
    }

    /**
     * {@inheritDoc} Each pass acts on successors that are single values: one fixed successor is
     * removed from the others, a closed circuit forces every node outside it to a self-loop, and
     * nodes all fixed to themselves fail. A removal that leaves a node open gives none of them
     * anything new.
     */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return DomainEvent.INSTANTIATE;
    }

    @Override
    public String getRelation() {
        return "subCircuit(n=" + successors.size() + ")";
    }

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.quadratic(getNumVariables());
    }
}
