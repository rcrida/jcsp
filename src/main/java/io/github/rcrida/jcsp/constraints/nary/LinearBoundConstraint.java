package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.IncrementalPropagatable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Scope;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * An n-ary constraint that compares a weighted sum of numeric variables to a fixed bound:
 * {@code a1*v1 + a2*v2 + ... + an*vn <op> bound}.
 * <p>
 * Coefficients and variables are supplied as a {@link Map}. For partial assignments the
 * constraint is optimistically satisfied — only evaluated once all variables are assigned.
 * <p>
 * Equivalent to MiniZinc's {@code linear(coefficients, variables, bound)} constraint.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class LinearBoundConstraint<N extends Number> extends NaryConstraint
        implements IncrementalPropagatable<LinearBoundState> {
    @Getter @NonNull private final Map<Variable<N>, N> coefficients;
    @Getter @NonNull private final Operator operator;
    @Getter @NonNull private final N bound;
    /** The scope and its coefficients for {@link LinearBoundPropagation#propagateInt}, derived when this constraint is built. */
    @EqualsAndHashCode.Exclude LinearBoundPropagation.IntTerms<N> intTerms;

    public static <N extends Number> LinearBoundConstraint<N> of(@NonNull Map<Variable<N>, N> coefficients,
                                                            @NonNull Operator operator,
                                                            @NonNull N bound) {
        return LinearBoundConstraint.<N>builder()
                .variables(coefficients.keySet())
                .coefficients(coefficients)
                .operator(operator)
                .bound(bound)
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        return operator.compare(weightedSum(assignment), bound);
    }

    /** By {@code operator} and the sign of {@code variable}'s coefficient; see {@link LinearBoundPropagation#wakeEvents}. */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return LinearBoundPropagation.wakeEvents(operator, coefficients.get(variable).doubleValue());
    }

    /**
     * Bounds propagation for weighted sums. For each variable {@code v_i} with coefficient {@code c_i},
     * computes the tightest domain bounds consistent with the constraint given the current domains of
     * all other variables. Negative coefficients flip the min/max contributions and reverse the bound
     * direction when deriving per-variable limits. Applied for EQ, LEQ, and GEQ; NEQ removes the one
     * value of the last open variable that would reach the bound, and only for integral bounds.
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

    private LinearBoundPropagation.IntTerms<N> intTerms() {
        return intTerms;
    }

    /** Derives {@link #intTerms} from this constraint's own fields, when it is built. */
    @SuppressWarnings("unchecked")
    private LinearBoundPropagation.IntTerms<N> buildIntTerms() {
        List<Variable<N>> vars = List.copyOf((Collection<Variable<N>>) (Collection<?>) getVariables());
        int[] coeffs = new int[vars.size()];
        for (int i = 0; i < vars.size(); i++) coeffs[i] = coefficients.get(vars.get(i)).intValue();
        return new LinearBoundPropagation.IntTerms<>(vars, coeffs);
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

    @SuppressWarnings("unchecked")
    private Optional<Map<Variable<?>, Domain<?>>> propagateDouble(@NonNull Map<Variable<?>, Domain<?>> domains) {
        List<Variable<N>> vars = new ArrayList<>((Collection<Variable<N>>) (Collection<?>) getVariables());
        double[] coeffs = new double[vars.size()];
        for (int i = 0; i < vars.size(); i++) coeffs[i] = coefficients.get(vars.get(i)).doubleValue();
        return LinearBoundPropagation.propagateDouble(vars, coeffs, bound.doubleValue(), operator, domains);
    }

    /**
     * On infeasibility, the weighted sum's violation depends on the combined contribution of
     * every variable, not any single variable in isolation — unlike {@link MaxConstraint}/
     * {@link MinConstraint}, a weighted sum has no monotonic "one value alone already breaks the
     * bound" case. {@link #propagate}'s own bounds-only infeasibility test ({@code totalMin}/
     * {@code totalMax} against {@link #bound}) only ever depends on each variable's current domain
     * bounds, not on any variable being singleton, so {@link RangeNogoodConstraint#fromCurrentBounds}
     * is tried first. It falls back to {@link ValueSetNogoodConstraint#fromCurrentState} — not
     * {@link Propagatable#allSingletonReason} directly — because {@code propagate}'s {@code EQ}
     * case also runs {@link SubsetSumCoveragePropagation#computeSubsetSumCoverage}, whose
     * infeasibility can be detected while other cited variables are still non-singleton (that's
     * the whole point of value-level coverage over gapped discrete domains); {@code
     * allSingletonReason} alone would be unsound there, the same reasoning {@link
     * MaxVariableConstraint#explainInfeasible} already documents for its own coverage path.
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

    @SuppressWarnings("unchecked")
    private N weightedSum(Valuation assignment) {
        return switch (bound) {
            case Byte b -> {
                int s = 0;
                for (var e : coefficients.entrySet())
                    s += e.getValue().intValue() * assignment.getValue(e.getKey()).orElseThrow().intValue();
                yield (N) (Number)(byte) s;
            }
            case Short s -> {
                int sum = 0;
                for (var e : coefficients.entrySet())
                    sum += e.getValue().intValue() * assignment.getValue(e.getKey()).orElseThrow().intValue();
                yield (N) (Number)(short) sum;
            }
            case Integer i -> {
                int sum = 0;
                for (var e : coefficients.entrySet())
                    sum += e.getValue().intValue() * assignment.getValue(e.getKey()).orElseThrow().intValue();
                yield (N) (Number) sum;
            }
            case Long l -> {
                long sum = 0L;
                for (var e : coefficients.entrySet())
                    sum += e.getValue().longValue() * assignment.getValue(e.getKey()).orElseThrow().longValue();
                yield (N) (Number) sum;
            }
            case Float f -> {
                float sum = 0f;
                for (var e : coefficients.entrySet())
                    sum += e.getValue().floatValue() * assignment.getValue(e.getKey()).orElseThrow().floatValue();
                yield (N) (Number) sum;
            }
            case Double d -> {
                double sum = 0.0;
                for (var e : coefficients.entrySet())
                    sum += e.getValue().doubleValue() * assignment.getValue(e.getKey()).orElseThrow().doubleValue();
                yield (N) (Number) sum;
            }
            default -> throw new IllegalStateException("Unsupported bound type: " + bound.getClass());
        };
    }

    @Override
    public String getRelation() {
        String terms = coefficients.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(Object::toString)))
                .map(e -> e.getValue() + "*" + e.getKey())
                .collect(Collectors.joining(" + "));
        return terms + " " + operator.symbol + " " + bound;
    }

    public abstract static class LinearBoundConstraintBuilder<N extends Number, C extends LinearBoundConstraint<N>, B extends LinearBoundConstraintBuilder<N, C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /** Stored in ascending {@link Variable#getIndex()} order, as the scope is. */
        public B coefficients(Map<Variable<N>, N> coefficients) {
            this.coefficients = Scope.byIndex(coefficients);
            return self();
        }

        /** Set only by {@link LinearBoundConstraintBuilderImpl#build}, from what the rest derives. */
        private B intTerms(LinearBoundPropagation.IntTerms<N> intTerms) {
            this.intTerms = intTerms;
            return self();
        }
    }

    private static final class LinearBoundConstraintBuilderImpl<N extends Number>
            extends LinearBoundConstraintBuilder<N, LinearBoundConstraint<N>, LinearBoundConstraintBuilderImpl<N>> {
        /** Builds a draft to read the normalised fields from, derives what they determine, then builds. */
        @Override
        public LinearBoundConstraint<N> build() {
            LinearBoundConstraintBuilder<N, ?, ?> builder = this;
            LinearBoundConstraint<N> draft = new LinearBoundConstraint<>(this);
            builder.intTerms(draft.buildIntTerms());
            return new LinearBoundConstraint<>(this);
        }
    }
}
