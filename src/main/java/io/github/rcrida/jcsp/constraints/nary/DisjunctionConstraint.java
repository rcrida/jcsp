package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.consistency.Propagatable;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * At least one of several {@link Propagatable} constraints holds, without a boolean per disjunct:
 * the XCSP3 {@code or(...)} of relations such as {@code or(ne(m_i,m_j), le(add(s_i,d_i),s_j),
 * le(add(s_j,d_j),s_i))}. Reifying each disjunct into an indicator gives the search two-valued
 * variables that dom/wdeg prefers to the problem's own, and decides a precedence graph through them
 * whose contradictions bounds propagation finds only slowly; this constraint leaves the search to
 * the disjuncts' variables.
 * <p>
 * Propagation is unit propagation over the disjuncts' own propagators: once every disjunct but one
 * reports itself infeasible under the current domains, that one is propagated; once all do, the
 * constraint fails. A disjunct that {@linkplain Propagatable#isNecessarilySatisfied necessarily
 * holds} ends propagation early.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class DisjunctionConstraint extends NaryConstraint implements Propagatable {
    @Getter @NonNull private final List<Propagatable> disjuncts;

    /**
     * @param disjuncts at least two constraints, each {@link Propagatable}
     */
    public static DisjunctionConstraint of(@NonNull List<? extends Constraint> disjuncts) {
        assert disjuncts.size() >= 2 : "a disjunction needs at least two disjuncts";
        assert disjuncts.stream().allMatch(Propagatable.class::isInstance) : "every disjunct must be Propagatable";
        Set<Variable<?>> variables = new LinkedHashSet<>();
        disjuncts.forEach(disjunct -> variables.addAll(disjunct.getVariables()));
        return builder().variables(variables)
                .disjuncts(disjuncts.stream().map(Propagatable.class::cast).toList())
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        return disjuncts.stream().anyMatch(disjunct -> ((Constraint) disjunct).isSatisfiedBy(assignment));
    }

    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Optional<Map<Variable<?>, Domain<?>>> onlyFeasible = Optional.empty();
        int feasible = 0;
        for (Propagatable disjunct : disjuncts) {
            if (disjunct.isNecessarilySatisfied(domains)) return Optional.of(Map.of());
            Optional<Map<Variable<?>, Domain<?>>> narrowed = disjunct.propagate(domains);
            if (narrowed.isPresent()) {
                if (++feasible > 1) return Optional.of(Map.of());
                onlyFeasible = narrowed;
            }
        }
        return onlyFeasible;
    }

    @Override
    public boolean isNecessarilySatisfied(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return disjuncts.stream().anyMatch(disjunct -> disjunct.isNecessarilySatisfied(domains));
    }

    /** Every disjunct failed against the current domains, so they jointly explain it. */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return ValueSetNogoodConstraint.fromCurrentState(getVariables(), domains);
    }

    @Override
    public String getRelation() {
        return "or(" + disjuncts.size() + " relations)";
    }
}
