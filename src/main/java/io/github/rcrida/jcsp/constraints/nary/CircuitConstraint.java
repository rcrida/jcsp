package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.BinaryDecomposable;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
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
 * Enforces that a list of integer "successor" variables forms a single Hamiltonian circuit
 * through all {@code n} nodes. The list is 0-indexed: {@code successors.get(i)} represents
 * node {@code i}, and a value {@code j ∈ {0..n-1}} means "the successor of node {@code i} is
 * node {@code j}". Equivalent to MiniZinc's {@code circuit(successors)} over a 0-based array.
 */
@Slf4j
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class CircuitConstraint extends NaryConstraint implements Propagatable, BinaryDecomposable {
    @Singular("successor") private final List<Variable<Integer>> successors;

    public static CircuitConstraint of(@NonNull List<Variable<Integer>> successors) {
        assert !successors.isEmpty() : "CircuitConstraint requires at least one successor";
        var builder = builder();
        for (var v : successors) {
            builder.variable(v).successor(v);
        }
        return builder.build();
    }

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
        Set<Integer> visited = new HashSet<>();
        int current = 0;
        while (visited.add(current)) {
            current = next[current];
            if (current == 0) break;
        }
        return current == 0 && visited.size() == n;
    }

    @Override
    public Set<BinaryConstraint<?, ?>> getAsBinaryConstraints() {
        return AllDiffConstraint.<Integer>builder()
                .variables(new HashSet<>(successors))
                .build()
                .getAsBinaryConstraints();
    }

    /**
     * All-different successors is a permutation, but a permutation may validly consist of several
     * disjoint sub-cycles rather than one Hamiltonian circuit through every node — the pairwise
     * decomposition above says nothing about sub-tours, so it is not a sound stand-in for this
     * constraint's full semantics.
     */
    @Override
    public boolean isDecompositionComplete() {
        return false;
    }

    /**
     * Over three or more successors, {@link #propagate}'s singleton propagation pass already gives
     * arc consistency on the pairwise not-equals.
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


    /** Step 1: self-loop removal — node i cannot point to itself. */
    private PassOutcome selfLoopPass(Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> updated) {
        int n = successors.size();
        if (n <= 1) return PassOutcome.FEASIBLE;
        for (int i = 0; i < n; i++) {
            DiscreteDomain<Integer> dom = currentDomain(i, domains, updated);
            int self = i;
            if (dom.contains(self)) {
                DiscreteDomain<Integer> pruned = dom.toBuilder().delete(self).build();
                if (pruned.isEmpty()) {
                    Map<Variable<?>, Object> reason = new HashMap<>();
                    Propagatable.addIfSingleton(dom, successors.get(i), reason);
                    return PassOutcome.infeasible(reason);
                }
                log.debug("CircuitConstraint pruned self-loop {} from node {}", self, self);
                updated.put(successors.get(i), pruned);
            }
        }
        return PassOutcome.FEASIBLE;
    }

    /** Step 2: singleton propagation — a fixed successor value is removed from all others. */
    private PassOutcome singletonPropagationPass(Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> updated) {
        return CircuitPropagation.duplicateSuccessorPass(successors, domains, updated);
    }

    /**
     * Step 3: sub-tour elimination — an unfinished chain's endpoint cannot close back to its start,
     * unless the chain already holds every node, when closing it completes the circuit. A chain is
     * walked from its head, the start no assigned node points to.
     */
    private PassOutcome subTourPass(Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> updated) {
        int n = successors.size();
        Map<Integer, Integer> assigned = new HashMap<>();
        for (int i = 0; i < n; i++) {
            DiscreteDomain<Integer> dom = currentDomain(i, domains, updated);
            if (dom.isSingleton()) {
                assigned.put(i, dom.singleValue().orElseThrow());
            }
        }
        Set<Integer> pointedTo = new HashSet<>(assigned.values());
        Map<Integer, Integer> chainStart = new HashMap<>();
        for (int start = 0; start < n; start++) {
            if (!assigned.containsKey(start)) continue;
            Set<Integer> visited = new LinkedHashSet<>();
            int current = start;
            while (assigned.containsKey(current) && !visited.contains(current)) {
                visited.add(current);
                current = assigned.get(current);
            }
            if (visited.contains(current)) {
                if (visited.size() < n) {
                    List<Variable<Integer>> chainVars = visited.stream().map(successors::get).toList();
                    return PassOutcome.infeasible(
                            Propagatable.allSingletonReason(chainVars, DomainOverlay.of(domains, updated)));
                }
            } else if (!pointedTo.contains(start) && visited.size() + 1 < n) {
                chainStart.put(current, start);
            }
        }
        for (var entry : chainStart.entrySet()) {
            int endpoint = entry.getKey();
            int valueToRemove = entry.getValue();
            DiscreteDomain<Integer> dom = currentDomain(endpoint, domains, updated);
            if (dom.contains(valueToRemove)) {
                // endpoint is unassigned (non-singleton), so deleting one value never empties it
                DiscreteDomain<Integer> pruned = dom.toBuilder().delete(valueToRemove).build();
                log.debug("CircuitConstraint pruned sub-tour closure {} from node {}", valueToRemove, endpoint);
                updated.put(successors.get(endpoint), pruned);
            }
        }
        return PassOutcome.FEASIBLE;
    }

    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (selfLoopPass(domains, updated).infeasible()) return Optional.empty();
        if (singletonPropagationPass(domains, updated).infeasible()) return Optional.empty();
        if (subTourPass(domains, updated).infeasible()) return Optional.empty();
        return Optional.of(updated);
    }

    private DiscreteDomain<Integer> currentDomain(int i, Map<Variable<?>, Domain<?>> domains,
                                                  Map<Variable<?>, Domain<?>> updated) {
        return CircuitPropagation.currentDomain(successors, i, domains, updated);
    }

    /**
     * Replays {@link #propagate}'s three passes via the same {@link #selfLoopPass}/
     * {@link #singletonPropagationPass}/{@link #subTourPass} helpers (threading the same narrowed
     * domains, since a self-loop or singleton-propagation prune in an earlier pass can change a
     * later pass's findings) until the same failing pass is found, then returns its reason:
     * <ul>
     *     <li>self-loop removal — the domain that was already pinned to its own self-loop value
     *     is sufficient on its own, via {@link Propagatable#addIfSingleton};</li>
     *     <li>duplicate-successor pruning — both nodes forced to the same successor value are
     *     jointly responsible, since neither singleton alone explains the conflict without the
     *     other;</li>
     *     <li>sub-tour closure — every node on the closed chain is cited via
     *     {@link Propagatable#allSingletonReason}, since each is a singleton by construction
     *     (only assigned nodes are followed) and the closure is a joint property of the whole
     *     chain, not any single link.</li>
     * </ul>
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();

        PassOutcome selfLoop = selfLoopPass(domains, updated);
        if (selfLoop.infeasible()) return GroundNogoodConstraint.fromReason(selfLoop.reason());

        PassOutcome singletonPropagation = singletonPropagationPass(domains, updated);
        if (singletonPropagation.infeasible()) return GroundNogoodConstraint.fromReason(singletonPropagation.reason());

        PassOutcome subTour = subTourPass(domains, updated);
        if (subTour.infeasible()) return GroundNogoodConstraint.fromReason(subTour.reason());

        return Optional.empty();
    }

    @Override
    public String getRelation() {
        return "circuit(n=" + successors.size() + ")";
    }

    /**
     * {@inheritDoc} Each pass acts on successors that are single values: one fixed successor is
     * removed from the others, and a chain of them must not close early. Self-loops go on the first
     * run and cannot return, so only a successor becoming a single value gives it anything new.
     */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return DomainEvent.INSTANTIATE;
    }

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.quadratic(getNumVariables());
    }
}
