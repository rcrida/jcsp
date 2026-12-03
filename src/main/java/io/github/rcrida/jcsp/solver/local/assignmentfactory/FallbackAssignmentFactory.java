package io.github.rcrida.jcsp.solver.local.assignmentfactory;

import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import lombok.Value;
import org.jspecify.annotations.NonNull;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Delegates to {@link #primary} for the first {@link #primaryCount} calls, then switches
 * permanently to {@link #fallback}. Useful for seeding local search with a structured
 * initial assignment before falling back to a cheaper random strategy.
 */
@Value
@Builder
@EqualsAndHashCode(exclude = "callCount")
@ToString(exclude = "callCount")
public class FallbackAssignmentFactory implements InitialAssignmentFactory {
    @NonNull InitialAssignmentFactory primary;
    int primaryCount;
    @NonNull InitialAssignmentFactory fallback;

    @Builder.Default
    AtomicInteger callCount = new AtomicInteger();

    @Override
    public Assignment getAssignment(@NonNull ConstraintSatisfactionProblem csp) {
        return callCount.getAndIncrement() < primaryCount
                ? primary.getAssignment(csp)
                : fallback.getAssignment(csp);
    }
}
