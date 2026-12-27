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
 * An n-ary constraint generalising {@link IncreasingConstraint}/{@link DecreasingConstraint} to
 * all four ordering operators: {@code vars[0] <op> vars[1] <op> ... <op> vars[n-1]} for
 * {@code op} one of {@link Operator#LT}, {@link Operator#LEQ}, {@link Operator#GEQ}, {@link
 * Operator#GT}. Prefer {@link IncreasingConstraint}/{@link DecreasingConstraint} directly for the
 * common {@code LEQ}/{@code GEQ} cases -- this class exists for callers that need a single
 * {@link io.github.rcrida.jcsp.constraints.Constraint} object parameterised by an ordering
 * operator chosen at runtime (e.g. {@code Xcsp3CallbackHandler}'s {@code ordered} mapping, which
 * needs one object to hand to {@code reifyConstraint}/{@code impliesConstraint} rather than the
 * {@code N-1} separate pairwise constraints a direct decomposition would give).
 * <p>
 * {@link #isSatisfiedBy} and {@link #getAsBinaryConstraints} are exact for all four operators.
 * {@link #propagate} is GAC for each on discrete domains, through {@link OrderingPropagation#propagate}:
 * non-strict for {@code LEQ}/{@code GEQ}, strict for {@code LT}/{@code GT}, so a strict chain with two
 * equal neighbours fails.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class OrderedConstraint<T extends Comparable<T>> extends NaryConstraint
        implements BinaryDecomposable, Propagatable {
    @NonNull private final List<Variable<T>> orderedVariables;
    @NonNull private final Operator operator;

    @SuppressWarnings("unchecked")
    public static <T extends Comparable<T>> OrderedConstraint<T> of(
            @NonNull List<? extends Variable<T>> variables, @NonNull Operator operator) {
        assert operator == Operator.LT || operator == Operator.LEQ
                || operator == Operator.GEQ || operator == Operator.GT
                : "OrderedConstraint only supports LT/LEQ/GEQ/GT, got: " + operator;
        return OrderedConstraint.<T>builder()
                .variables(variables)
                .orderedVariables((List<Variable<T>>) (List<?>) variables)
                .operator(operator)
                .build();
    }

    private boolean ascending() {
        return operator == Operator.LT || operator == Operator.LEQ;
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        for (int i = 0; i < orderedVariables.size() - 1; i++) {
            var left = assignment.getValue(orderedVariables.get(i));
            var right = assignment.getValue(orderedVariables.get(i + 1));
            if (left.isPresent() && right.isPresent() && !operator.compare(left.get(), right.get()))
                return false;
        }
        return true;
    }

    @Override
    public Set<BinaryConstraint<?, ?>> getAsBinaryConstraints() {
        var binaryConstraints = new LinkedHashSet<BinaryConstraint<?, ?>>();
        for (int i = 0; i < orderedVariables.size() - 1; i++)
            binaryConstraints.add(BinaryComparatorConstraint.of(orderedVariables.get(i), operator, orderedVariables.get(i + 1)));
        return binaryConstraints;
    }

    private boolean strict() {
        return operator == Operator.LT || operator == Operator.GT;
    }

    /**
     * Over three or more distinct variables, {@link #propagate}'s GAC subsumes arc consistency on the
     * pairs, as for {@link IncreasingConstraint}, strict or not. Over two, the single pair stays an
     * arc; a chain repeating a variable is not GAC in one pass.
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
     * {@link OrderingPropagation#wakeEvents} over the chain in the direction {@link #ascending()}
     * selects, strict or not; any change, for a chain repeating a variable.
     */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return distinct() ? OrderingPropagation.wakeEvents(chain(), variable) : DomainEvent.ANY;
    }

    /** Whether no variable occurs twice in the chain. */
    private boolean distinct() {
        return getVariables().size() == orderedVariables.size();
    }

    /**
     * {@link IncreasingConstraint#propagate}, strictly for {@code LT}/{@code GT}, in whichever
     * direction {@link #ascending()} selects.
     */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return OrderingPropagation.propagate(chain(), domains, strict());
    }

    private List<Variable<T>> chain() {
        return ascending() ? orderedVariables : orderedVariables.reversed();
    }

    /** {@link IncreasingConstraint#explainInfeasible}, in whichever direction {@link #ascending()} selects. */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return GroundNogoodConstraint.fromReason(OrderingPropagation.reason(chain(), domains, strict()));
    }

    @Override
    public String getRelation() {
        return "ordered(" + operator.symbol + ")";
    }
}
