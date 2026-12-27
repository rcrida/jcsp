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
 * An n-ary constraint that enforces a non-decreasing order on a sequence of variables:
 * {@code vars[0] <= vars[1] <= ... <= vars[n-1]}.
 * <p>
 * Only fully assigned consecutive pairs are checked — partially assigned sequences
 * are optimistically satisfied. Equivalent to MiniZinc's {@code increasing(vars)}.
 * <p>
 * Implements {@link Propagatable} directly rather than relying solely on its {@link
 * BinaryDecomposable} pairs, which only ever reach {@link io.github.rcrida.jcsp.consistency.arc.AC3}
 * (skipping non-{@link io.github.rcrida.jcsp.domains.DiscreteDomain} arcs entirely, so a {@link io.github.rcrida.jcsp.domains.BoundedDomain}
 * chain previously got no propagation at all). {@link #propagate} computes bounds consistency for
 * the whole chain in one pass each direction via {@link OrderingPropagation}, generic over {@code T}
 * itself (not narrowed to {@link Number} the way {@link BinaryComparatorConstraint} is) — since
 * {@link io.github.rcrida.jcsp.domains.BoundedDomain#getMin}/{@code getMax}/{@code withBounds} are
 * already {@code T}-typed, no {@code double} conversion is needed, so even a non-numeric chain (e.g.
 * ordering {@link String}/enum variables) gets real propagation.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class IncreasingConstraint<T extends Comparable<T>> extends NaryConstraint
        implements BinaryDecomposable, Propagatable {
    @NonNull private final List<Variable<T>> orderedVariables;

    @SuppressWarnings("unchecked")
    public static <T extends Comparable<T>> IncreasingConstraint<T> of(
            @NonNull List<? extends Variable<T>> variables) {
        return IncreasingConstraint.<T>builder()
                .variables(variables)
                .orderedVariables((List<Variable<T>>) (List<?>) variables)
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        for (int i = 0; i < orderedVariables.size() - 1; i++) {
            var left  = assignment.getValue(orderedVariables.get(i));
            var right = assignment.getValue(orderedVariables.get(i + 1));
            if (left.isPresent() && right.isPresent() && left.get().compareTo(right.get()) > 0)
                return false;
        }
        return true;
    }

    @Override
    public Set<BinaryConstraint<?, ?>> getAsBinaryConstraints() {
        var binaryConstraints = new LinkedHashSet<BinaryConstraint<?, ?>>();
        for (int i = 0; i < orderedVariables.size() - 1; i++)
            binaryConstraints.add(BinaryComparatorConstraint.of(orderedVariables.get(i), Operator.LEQ, orderedVariables.get(i + 1)));
        return binaryConstraints;
    }

    /**
     * Over three or more distinct variables, {@link #propagate}'s GAC subsumes arc consistency on the
     * pairs. Over two, the single pair stays an arc, so a tree-structured problem keeps it; a chain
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
     * A position's least value bounds every later position, and its greatest every earlier one:
     * at its fixpoint each bound is one of those, so only a bound moving can prune. Any change, for
     * a chain repeating a variable.
     */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        if (!distinct()) return DomainEvent.ANY;
        int last = orderedVariables.size() - 1;
        int position = orderedVariables.indexOf(variable);
        return (position < last ? DomainEvent.MIN : 0) | (position > 0 ? DomainEvent.MAX : 0);
    }

    /** Whether no variable occurs twice in the chain. */
    private boolean distinct() {
        return getVariables().size() == orderedVariables.size();
    }

    /** Generalised arc consistency on the chain, by {@link OrderingPropagation#propagate}. */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return OrderingPropagation.propagate(orderedVariables, domains, false);
    }

    /**
     * The pair or stretch of the chain {@link OrderingPropagation#reason} traces the failure back to,
     * once its variables are single values: sound whatever every other variable holds.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return GroundNogoodConstraint.fromReason(OrderingPropagation.reason(orderedVariables, domains, false));
    }

    @Override
    public String getRelation() {
        return "increasing";
    }
}
