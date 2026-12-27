package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.BinaryDecomposable;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * An n-ary constraint that enforces a non-increasing order on a sequence of variables:
 * {@code vars[0] >= vars[1] >= ... >= vars[n-1]}.
 * <p>
 * Only fully assigned consecutive pairs are checked — partially assigned sequences
 * are optimistically satisfied. Equivalent to MiniZinc's {@code decreasing(vars)}.
 * <p>
 * Implements {@link Propagatable} directly, same rationale as {@link IncreasingConstraint}. {@code
 * v[0] >= v[1] >= ... >= v[n-1]} holds iff the reversed list is non-decreasing, so
 * {@link #propagate}/{@link #explainInfeasible} simply delegate to {@link OrderingPropagation} over
 * {@code orderedVariables.reversed()} rather than duplicating the bounds computation mirrored.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class DecreasingConstraint<T extends Comparable<T>> extends NaryConstraint
        implements BinaryDecomposable, Propagatable {
    @NonNull private final List<Variable<T>> orderedVariables;

    @SuppressWarnings("unchecked")
    public static <T extends Comparable<T>> DecreasingConstraint<T> of(
            @NonNull List<? extends Variable<T>> variables) {
        return DecreasingConstraint.<T>builder()
                .variables(variables)
                .orderedVariables((List<Variable<T>>) (List<?>) variables)
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        for (int i = 0; i < orderedVariables.size() - 1; i++) {
            var left  = assignment.getValue(orderedVariables.get(i));
            var right = assignment.getValue(orderedVariables.get(i + 1));
            if (left.isPresent() && right.isPresent() && left.get().compareTo(right.get()) < 0)
                return false;
        }
        return true;
    }

    @Override
    public Set<BinaryConstraint<?, ?>> getAsBinaryConstraints() {
        var binaryConstraints = new LinkedHashSet<BinaryConstraint<?, ?>>();
        for (int i = 0; i < orderedVariables.size() - 1; i++)
            binaryConstraints.add(BinaryComparatorConstraint.of(orderedVariables.get(i), Operator.GEQ, orderedVariables.get(i + 1)));
        return binaryConstraints;
    }

    /**
     * Over three or more distinct variables, {@link #propagate}'s GAC subsumes arc consistency on the
     * pairs, as for {@link IncreasingConstraint}. Over two, the single pair stays an arc, so a tree-structured problem keeps it; a chain
     * repeating a variable is not GAC in one pass.
     */
    @Override
    public boolean propagatesItsDecomposition() {
        return getVariables().size() > 2 && distinct();
    }

    /** {@inheritDoc} Each bound is already a value of its domain, so a second pass finds the same ones. */
    @Override
    public boolean isIdempotent() {
        return distinct();
    }

    /**
     * {@link OrderingPropagation#wakeEvents} over the reversed chain, which is non-decreasing: a
     * position's greatest value bounds every later position, its least every earlier one. Any
     * change, for a chain repeating a variable.
     */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return distinct() ? OrderingPropagation.wakeEvents(orderedVariables.reversed(), variable) : DomainEvent.ANY;
    }

    /** Whether no variable occurs twice in the chain. */
    private boolean distinct() {
        return getVariables().size() == orderedVariables.size();
    }

    /** {@link IncreasingConstraint#propagate}, over the reversed variable order. */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return OrderingPropagation.propagate(orderedVariables.reversed(), domains, false);
    }

    /** {@link IncreasingConstraint#explainInfeasible}, over the reversed variable order. */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return GroundNogoodConstraint.fromReason(OrderingPropagation.reason(orderedVariables.reversed(), domains, false));
    }

    @Override
    public String getRelation() {
        return "decreasing";
    }
}
