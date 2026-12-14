package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.IncrementalPropagatable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * An n-ary constraint that compares the sum of a set of numeric variables to a fixed bound
 * using a specified {@link Operator}: {@code v1 + v2 + ... + vn <op> bound}.
 * <p>
 * For partial assignments the constraint is optimistically satisfied — only evaluated
 * once all variables are assigned.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class SumBoundConstraint<N extends Number> extends UniformNaryConstraint<N>
        implements IncrementalPropagatable<LinearBoundState> {
    @Getter @NonNull private final N bound;
    @Getter @NonNull private final Operator operator;
    /** The scope and its unit coefficients for {@link LinearBoundPropagation#propagateInt}, built on first use. */
    @EqualsAndHashCode.Exclude
    private final AtomicReference<LinearBoundPropagation.IntTerms<N>> intTerms = new AtomicReference<>();

    public static <N extends Number> SumBoundConstraint<N> of(@NonNull Set<Variable<N>> variables,
                                                         @NonNull Operator operator,
                                                         @NonNull N bound) {
        return SumBoundConstraint.<N>builder()
                .variables(variables)
                .operator(operator)
                .bound(bound)
                .build();
    }

    @Override
    protected boolean isSatisfiedByValues(@NonNull Collection<N> values) {
        if (values.size() < getVariables().size()) return true;
        return operator.compare(sum(values), bound);
    }

    @SuppressWarnings("unchecked")
    private N sum(Collection<N> values) {
        return switch (bound) {
            case Byte b    -> (N) (Number)(byte)  values.stream().mapToInt(Number::intValue).sum();
            case Short s   -> (N) (Number)(short) values.stream().mapToInt(Number::intValue).sum();
            case Integer i -> (N) (Number)        values.stream().mapToInt(Number::intValue).sum();
            case Long l    -> (N) (Number)        values.stream().mapToLong(Number::longValue).sum();
            case Float f -> {
                float s = 0f;
                for (N v : values) s += v.floatValue();
                yield (N) (Number) s;
            }
            case Double d  -> (N) (Number)        values.stream().mapToDouble(Number::doubleValue).sum();
            default -> throw new IllegalStateException("Unsupported bound type: " + bound.getClass());
        };
    }

    /** By {@code operator}, every term having coefficient 1; see {@link LinearBoundPropagation#wakeEvents}. */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return LinearBoundPropagation.wakeEvents(operator, 1);
    }

    /**
     * Bounds propagation: for each variable, tightens its domain to the range of values that
     * could still participate in a satisfying sum, given the current domains of all other variables.
     * Applied for EQ, LEQ, and GEQ; NEQ removes the one value of the last open variable that would
     * reach the bound, and only for integral bounds. Other operators return an empty update map.
     *
     * @param domains current variable domains
     * @return updated domains for variables whose bounds were tightened,
     *         or {@link Optional#empty()} if the constraint is provably infeasible
     */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        if (bound instanceof Double || bound instanceof Float) {
            return LinearBoundPropagation.propagatesDouble(operator) ? propagateDouble(domains) : Optional.of(Map.of());
        }
        return LinearBoundPropagation.propagatesInt(operator) ? propagateInt(domains) : Optional.of(Map.of());
    }

    private Optional<Map<Variable<?>, Domain<?>>> propagateInt(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return LinearBoundPropagation.propagateInt(intTerms(), bound.intValue(), operator, domains);
    }

    @SuppressWarnings({"unchecked"})
    private LinearBoundPropagation.IntTerms<N> intTerms() {
        LinearBoundPropagation.IntTerms<N> terms = intTerms.get();
        if (terms == null) {
            List<Variable<N>> vars = List.copyOf((Collection<Variable<N>>) (Collection<?>) getVariables());
            int[] coeffs = new int[vars.size()];
            Arrays.fill(coeffs, 1);
            terms = new LinearBoundPropagation.IntTerms<>(vars, coeffs);
            intTerms.set(terms);
        }
        return terms;
    }

    /** An integral bound under {@link Operator#EQ}, {@link Operator#LEQ} or {@link Operator#GEQ}, over enough terms to pay. */
    @Override
    public boolean keepsState() {
        return !(bound instanceof Double || bound instanceof Float)
                && LinearBoundPropagation.propagatesFromState(operator)
                && getVariables().size() >= LinearBoundPropagation.MIN_STATEFUL_TERMS;
    }

    @Override
    public LinearBoundState initialState(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return LinearBoundPropagation.initialState(intTerms(), domains);
    }

    @Override
    public void update(@NonNull LinearBoundState state, @NonNull Variable<?> variable,
                       @NonNull Map<Variable<?>, Domain<?>> domains) {
        LinearBoundPropagation.update(state, intTerms(), variable, domains);
    }

    /** {@link #propagate}, from {@code state} when this constraint {@linkplain #keepsState keeps one}. */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagateFrom(@NonNull Map<Variable<?>, Domain<?>> domains,
                                                                @NonNull LinearBoundState state) {
        return keepsState()
                ? LinearBoundPropagation.propagateFrom(intTerms(), bound.intValue(), operator, domains, state)
                : propagate(domains);
    }

    @SuppressWarnings({"unchecked"})
    private Optional<Map<Variable<?>, Domain<?>>> propagateDouble(@NonNull Map<Variable<?>, Domain<?>> domains) {
        List<Variable<N>> vars = new ArrayList<>((Collection<Variable<N>>) (Collection<?>) getVariables());
        double[] coeffs = new double[vars.size()];
        Arrays.fill(coeffs, 1.0);
        return LinearBoundPropagation.propagateDouble(vars, coeffs, bound.doubleValue(), operator, domains);
    }

    /**
     * On infeasibility, the sum's violation depends on the combined total of every variable, not
     * any single variable in isolation — unlike {@link MaxConstraint}/{@link MinConstraint}, sum
     * has no monotonic "one value alone already breaks the bound" case. {@link #propagate}'s own
     * bounds-only infeasibility test ({@code totalMin}/{@code totalMax} against {@link #bound})
     * only ever depends on each variable's current domain bounds, not on any variable being
     * singleton, so {@link RangeNogoodConstraint#fromCurrentBounds} — citing each variable's
     * current bounding interval rather than requiring a ground value — is tried first. It falls
     * back to {@link ValueSetNogoodConstraint#fromCurrentState} — not {@link
     * Propagatable#allSingletonReason} directly — because {@code propagate}'s {@code EQ} case also
     * runs {@link SubsetSumCoveragePropagation#computeSubsetSumCoverage} (via the shared {@link
     * LinearBoundPropagation#propagateInt}), whose infeasibility can be detected while other cited
     * variables are still non-singleton; {@code allSingletonReason} alone would be unsound there,
     * the same reasoning {@link MaxVariableConstraint#explainInfeasible} already documents for its
     * own coverage path.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        // A disequality is violated only by one exact combination, so a nogood over bounding
        // intervals would claim far more than propagate() ever established.
        if (operator == Operator.NEQ) {
            return ValueSetNogoodConstraint.fromCurrentState(getVariables(), domains);
        }
        return RangeNogoodConstraint.fromCurrentBounds(getVariables(), domains)
                .or(() -> ValueSetNogoodConstraint.fromCurrentState(getVariables(), domains));
    }

    @Override
    public String getRelation() {
        String varSum = getVariables().stream()
                .map(Object::toString)
                .sorted()
                .collect(Collectors.joining(" + "));
        return varSum + " " + operator.symbol + " " + bound;
    }
}
