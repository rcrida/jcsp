package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Enforces that two arrays of integer variables are mutual inverses:
 * {@code f[i] == j ↔ invf[j] == i} for all {@code i}, indices and values both 0-based.
 * <p>
 * Both arrays must have the same length {@code n}. A value outside {@code {0..n-1}} names no
 * position, so it satisfies nothing and propagation removes it. Equivalent to MiniZinc's {@code inverse(f, invf)} over 0-based
 * arrays, and to XCSP3's two-array {@code channel} with its default {@code startIndex} of 0.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class InverseConstraint extends NaryConstraint implements Propagatable {
    @NonNull private final List<Variable<Integer>> f;
    @NonNull private final List<Variable<Integer>> invf;

    public static InverseConstraint of(@NonNull List<Variable<Integer>> f,
                                       @NonNull List<Variable<Integer>> invf) {
        assert f.size() == invf.size() : "InverseConstraint requires equal-length arrays";
        return InverseConstraint.builder()
                .variables(f)
                .variables(invf)
                .f(List.copyOf(f))
                .invf(List.copyOf(invf))
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        for (int i = 0; i < f.size(); i++) {
            var fi = assignment.getValue(f.get(i));
            if (fi.isEmpty()) return true;
            int j = fi.get();
            if (!inRange(j)) return false;
            var invfj = assignment.getValue(invf.get(j));
            if (invfj.isEmpty()) return true;
            if (!invfj.get().equals(i)) return false;
        }
        return true;
    }

    /** Whether {@code value} is a position in the arrays. */
    private boolean inRange(int value) {
        return value >= 0 && value < f.size();
    }

    @SuppressWarnings("unchecked")
    private DiscreteDomain<Integer> currentDomain(Variable<Integer> v, Map<Variable<?>, Domain<?>> domains,
                                                  Map<Variable<?>, Domain<?>> updated) {
        return (DiscreteDomain<Integer>) updated.getOrDefault(v, domains.get(v));
    }

    /** Pass 1: prune invf[j] — remove val if it is no position, or if j ∉ dom(f[val]). */
    private PassOutcome invfPruningPass(Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> updated) {
        int n = f.size();
        for (int j = 0; j < n; j++) {
            DiscreteDomain<Integer> invfDom = currentDomain(invf.get(j), domains, updated);
            Set<Variable<?>> culprits = new HashSet<>();
            DiscreteDomain.Builder<Integer> builder = null;
            for (Integer val : invfDom.toList()) {
                if (!inRange(val)) {
                    if (builder == null) builder = invfDom.toBuilder();
                    builder.delete(val);
                } else if (!currentDomain(f.get(val), domains, updated).contains(j)) {
                    if (builder == null) builder = invfDom.toBuilder();
                    builder.delete(val);
                    culprits.add(f.get(val));
                }
            }
            if (builder != null) {
                DiscreteDomain<Integer> pruned = builder.build();
                if (pruned.isEmpty()) {
                    Set<Variable<?>> cited = new HashSet<>(culprits);
                    cited.add(invf.get(j));
                    return PassOutcome.infeasible(
                            Propagatable.allSingletonReason(cited, DomainOverlay.of(domains, updated)));
                }
                updated.put(invf.get(j), pruned);
            }
        }
        return PassOutcome.FEASIBLE;
    }

    /** Pass 2: prune f[i] — remove j if it is no position, or if i ∉ dom(invf[j]) (using updated invf domains). */
    private PassOutcome fPruningPass(Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> updated) {
        int n = f.size();
        for (int i = 0; i < n; i++) {
            DiscreteDomain<Integer> fDom = currentDomain(f.get(i), domains, updated);
            Set<Variable<?>> culprits = new HashSet<>();
            DiscreteDomain.Builder<Integer> builder = null;
            for (Integer j : fDom.toList()) {
                if (!inRange(j)) {
                    if (builder == null) builder = fDom.toBuilder();
                    builder.delete(j);
                } else if (!currentDomain(invf.get(j), domains, updated).contains(i)) {
                    if (builder == null) builder = fDom.toBuilder();
                    builder.delete(j);
                    culprits.add(invf.get(j));
                }
            }
            if (builder != null) {
                DiscreteDomain<Integer> pruned = builder.build();
                if (pruned.isEmpty()) {
                    Set<Variable<?>> cited = new HashSet<>(culprits);
                    cited.add(f.get(i));
                    return PassOutcome.infeasible(
                            Propagatable.allSingletonReason(cited, DomainOverlay.of(domains, updated)));
                }
                updated.put(f.get(i), pruned);
            }
        }
        return PassOutcome.FEASIBLE;
    }

    /**
     * Arc consistency between the two arrays: {@code j ∈ dom(f[i]) ↔ i ∈ dom(invf[j])}.
     * Runs two passes — first pruning invf based on f domains, then pruning f based on the
     * (possibly updated) invf domains.
     */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (invfPruningPass(domains, updated).infeasible()) return Optional.empty();
        if (fPruningPass(domains, updated).infeasible()) return Optional.empty();
        return Optional.of(updated);
    }

    /**
     * Replays {@link #propagate}'s two passes via the same {@link #invfPruningPass}/
     * {@link #fPruningPass} helpers (threading pass 1's updates into pass 2 exactly as
     * {@code propagate} does) to find the same emptied domain. At that point, the emptied
     * variable's every candidate value was excluded by some variable on the opposite array — those
     * "opposite" variables are the culprits.
     * <p>
     * The citation is the culprits <em>plus the emptied variable itself</em>. Omitting the latter is
     * unsound: the wipeout follows from the culprits only relative to the candidates the emptied
     * variable still had, which a <em>different</em> constraint sharing it may have narrowed, so the
     * resulting nogood would forbid assignments that are legal under this constraint's own declared
     * domains. {@code Blackhole-04-3-00.xml.lzma} reported a false {@code UNSATISFIABLE} under CDCL
     * search before this fix — the same defect, and the same correction, as
     * {@link io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint#explainInfeasible}.
     * <p>
     * Sound only when every cited variable is currently singleton, via
     * {@link Propagatable#allSingletonReason}: a non-singleton one could still take a value later
     * that resolves the exclusion, so citing it requires its value to already be pinned.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        PassOutcome pass1 = invfPruningPass(domains, updated);
        if (pass1.infeasible()) return GroundNogoodConstraint.fromReason(pass1.reason());
        PassOutcome pass2 = fPruningPass(domains, updated);
        if (pass2.infeasible()) return GroundNogoodConstraint.fromReason(pass2.reason());
        return Optional.empty();
    }

    @Override
    public String getRelation() {
        return "inverse(f=" + f + ", invf=" + invf + ")";
    }

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.quadratic(getNumVariables());
    }

    /**
     * {@inheritDoc} A value the second pass prunes from one array has already lost its counterpart
     * in the other, provided the arrays are the same list or share no variable: a variable in both
     * at different positions can lose, in the first pass, the support a value checked before it
     * relied on.
     */
    @Override
    public boolean isIdempotent() {
        int n = f.size();
        return f.equals(invf) ? getNumVariables() == n : getNumVariables() == 2 * n;
    }
}
