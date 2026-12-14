package io.github.rcrida.jcsp.consistency.node;

import lombok.extern.slf4j.Slf4j;
import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import lombok.val;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.unary.UnaryConstraint;
import io.github.rcrida.jcsp.domains.BoundedDomain;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Applies every top-level unary constraint of a problem to its variable's domain, once, before
 * search: a discrete domain loses each value the constraint rejects, and any other domain is
 * narrowed by the constraint's own {@link Propagatable#propagate}, if it has one.
 * <p>
 * Domains only narrow after this, so a constraint it has {@linkplain #entailsUnaryConstraintsOver entailed} can never
 * prune again, and the solver chains do not propagate it during search.
 */
@Slf4j
public class NodeConsistency implements ConstraintConsistency {
    public static NodeConsistency INSTANCE = new NodeConsistency();

    private NodeConsistency() {}

    /**
     * Applies node consistency algorithm to the given constraint satisfaction problem.
     *
     * @param problem The constraint satisfaction problem to apply node consistency to.
     * @return An Optional containing the updated problem if node consistency was applied successfully, or empty if an inconsistency was found.
     */
    @Override
    public Optional<ConstraintSatisfactionProblem> apply(ConstraintSatisfactionProblem problem) {
        val builder = problem.toBuilder();
        val unaryConstraints = problem.getConstraints().stream()
                .filter(c -> c instanceof UnaryConstraint)
                .map(c -> (UnaryConstraint<?>) c)
                .toList();
        val variableDomains = new HashMap<>(problem.getVariableDomains());
        for (UnaryConstraint<?> constraint : unaryConstraints) {
            val variable = constraint.getVariable();
            Optional<? extends Domain<?>> optionalRevisedDomain;
            if (variableDomains.get(variable) instanceof DiscreteDomain<?> domain) {
                optionalRevisedDomain = revise(domain, constraint);
            } else if (constraint instanceof Propagatable propagatable) {
                Optional<Map<Variable<?>, Domain<?>>> propagated = propagatable.propagate(variableDomains);
                if (propagated.isEmpty()) {
                    log.warn("Unary constraint {} is infeasible on its variable's domain", constraint);
                    return Optional.empty();
                }
                optionalRevisedDomain = Optional.ofNullable(propagated.get().get(variable));
            } else {
                continue;
            }
            if (optionalRevisedDomain.isPresent()) {
                Domain<?> revisedDomain = optionalRevisedDomain.get();
                if (revisedDomain.isEmpty()) {
                    log.warn("Domain of variable {} is empty after Node consistency", variable);
                    return Optional.empty();
                }
                builder.variableDomainEntry(variable, revisedDomain);
                variableDomains.put(variable, revisedDomain);
            }
        }
        val nodeConsistentProblem = builder.build();
        log.debug("Node consistent problem {}", nodeConsistentProblem);
        return Optional.of(nodeConsistentProblem);
    }

    /**
     * Whether {@link #apply} leaves a unary constraint necessarily satisfied by every domain its
     * variable can later have, given the domain it was {@code declared} with: true unless that is a
     * continuous {@link BoundedDomain}, which one pass cannot always narrow to the constraint (an
     * interval keeps the boundary of {@code x < c}, and cannot leave out a value or a middle band).
     */
    public static boolean entailsUnaryConstraintsOver(Domain<?> declared) {
        return !(declared instanceof BoundedDomain<?>);
    }

    private Optional<DiscreteDomain<?>> revise(DiscreteDomain<?> domain, UnaryConstraint<?> constraint) {
        val revised = new AtomicBoolean(false);
        val revisedDomainBuilder = domain.toBuilder();
        domain.stream().forEach(x -> {
            if (!constraint.isSatisfiedByValue(x)) {
                revisedDomainBuilder.delete(x);
                revised.set(true);
            }
        });
        return revised.get() ? Optional.of(revisedDomainBuilder.build()) : Optional.empty();
    }
}
