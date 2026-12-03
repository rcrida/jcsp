package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Negatable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * {@code NOT(c1 AND ... AND cn)}: satisfied when at least one conjunct is not, the {@link
 * AndConstraint#negation() negation} of an {@link AndConstraint}. Propagated as a clause: once every
 * conjunct but one is entailed (by {@link AndConstraint}'s own rule), that one must fail, so its own
 * {@link Negatable#negation()} is propagated; once every conjunct is entailed, this is infeasible.
 * A last open conjunct that is not {@link Negatable} narrows nothing.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class NotAndConstraint extends NaryConstraint implements Propagatable {
    @Getter @NonNull private final AndConstraint conjunction;

    public static NotAndConstraint of(@NonNull AndConstraint conjunction) {
        return NotAndConstraint.builder().variables(conjunction.getVariables()).conjunction(conjunction).build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation valuation) {
        return conjunction.getConjuncts().stream().anyMatch(c -> !c.isSatisfiedBy(valuation));
    }

    @Override
    public String getRelation() {
        return "NOT " + conjunction.getRelation();
    }

    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Constraint open = null;
        for (Constraint conjunct : conjunction.getConjuncts()) {
            if (conjunction.isEntailed(conjunct, domains)) continue;
            if (open != null) return Optional.of(Map.of());
            open = conjunct;
        }
        if (open == null) return Optional.empty();
        Propagatable negation = conjunction.negationOf(open);
        return negation != null ? negation.propagate(domains) : Optional.of(Map.of());
    }

    /** Every conjunct's variables, each pinned to its single value: what makes every conjunct entailed. */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Set<Variable<?>> variables = conjunction.getConjuncts().stream()
                .flatMap(c -> c.getVariables().stream()).collect(Collectors.toSet());
        Map<Variable<?>, Object> reason = Propagatable.allSingletonReason(variables, domains);
        return reason.size() == variables.size() ? GroundNogoodConstraint.fromReason(reason) : Optional.empty();
    }
}
