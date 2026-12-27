package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Scope;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An n-ary constraint that compares the sum of a set of numeric variables to a variable target,
 * rather than a fixed bound: {@code v1 + v2 + ... + vn <op> target}. The sibling of {@link
 * SumBoundConstraint} for when the right-hand side is itself a decision variable — see {@link
 * NumericBounds#propagateWeightedSumVsTarget} for why this needed its own class rather than
 * folding {@link #target} into {@link SumBoundConstraint} with a nullable field (it can't simply
 * extend {@link UniformNaryConstraint} the way {@link SumBoundConstraint} does, since that
 * class's {@code isSatisfiedBy} is {@code final} and can't distinguish {@link #target}'s role from
 * an ordinary summed variable via its generic value-collection bridge).
 * <p>
 * For partial assignments the constraint is optimistically satisfied — only evaluated once every
 * summed variable and {@link #target} are all assigned.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class SumVariableConstraint<N extends Number> extends NaryConstraint implements Propagatable {
    @Getter @NonNull private final Set<Variable<N>> summedVariables;
    @Getter @NonNull private final Variable<N> target;
    @Getter @NonNull private final Operator operator;
    /** {@link #summedVariables} as a list, derived when this constraint is built. */
    @EqualsAndHashCode.Exclude List<Variable<N>> terms;
    /** A coefficient of {@code 1.0} per {@link #terms} entry, derived when this constraint is built. */
    @EqualsAndHashCode.Exclude double[] ones;

    public static <N extends Number> SumVariableConstraint<N> of(@NonNull Set<Variable<N>> variables,
                                                                   @NonNull Operator operator,
                                                                   @NonNull Variable<N> target) {
        Set<Variable<?>> allVars = new LinkedHashSet<>(variables);
        allVars.add(target);
        return SumVariableConstraint.<N>builder()
                .variables(allVars)
                .summedVariables(variables)
                .target(target)
                .operator(operator)
                .build();
    }

    /**
     * Dispatches the sum's numeric type off {@link #target}'s <em>actual assigned value</em>
     * (always available once the containment check passes) rather than a compile-time constant —
     * unlike {@link SumBoundConstraint}, there is no fixed {@code N}-typed {@code bound} to switch
     * on here, and {@link #target}'s runtime value is the only {@code N} instance ever available.
     */
    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.containsAll(getVariables())) return true;
        N targetValue = assignment.getValue(target).orElseThrow();
        return operator.compare(sum(assignment, targetValue), targetValue);
    }

    @SuppressWarnings("unchecked")
    private N sum(@NonNull Valuation assignment, @NonNull N typeSample) {
        return switch (typeSample) {
            case Byte b -> {
                int s = 0;
                for (Variable<N> v : summedVariables) s += assignment.getValue(v).orElseThrow().intValue();
                yield (N) (Number) (byte) s;
            }
            case Short s0 -> {
                int s = 0;
                for (Variable<N> v : summedVariables) s += assignment.getValue(v).orElseThrow().intValue();
                yield (N) (Number) (short) s;
            }
            case Integer i -> {
                int s = 0;
                for (Variable<N> v : summedVariables) s += assignment.getValue(v).orElseThrow().intValue();
                yield (N) (Number) s;
            }
            case Long l -> {
                long s = 0L;
                for (Variable<N> v : summedVariables) s += assignment.getValue(v).orElseThrow().longValue();
                yield (N) (Number) s;
            }
            case Float f -> {
                float s = 0f;
                for (Variable<N> v : summedVariables) s += assignment.getValue(v).orElseThrow().floatValue();
                yield (N) (Number) s;
            }
            case Double d -> {
                double s = 0.0;
                for (Variable<N> v : summedVariables) s += assignment.getValue(v).orElseThrow().doubleValue();
                yield (N) (Number) s;
            }
            default -> throw new IllegalStateException("Unsupported type: " + typeSample.getClass());
        };
    }

    /** Delegates entirely to {@link NumericBounds#propagateWeightedSumVsTarget} with every coefficient {@code 1.0}. */
    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return NumericBounds.propagateWeightedSumVsTarget(terms, ones, target, operator, domains);
    }

    /**
     * Same shape as {@link SumBoundConstraint#explainInfeasible}: the sum's violation depends on
     * the combined contribution of every variable (including {@link #target}, now folded into
     * {@link #getVariables()}), not any single one in isolation, and {@link #propagate}'s bounds
     * test needs no variable singleton, so {@link RangeNogoodConstraint#fromCurrentBounds} is
     * tried first, falling back to {@link Propagatable#allSingletonReason}'s fully collective
     * ground reason only when it can't safely cite some variable's domain as a range.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return RangeNogoodConstraint.fromCurrentBounds(getVariables(), domains)
                .or(() -> GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(getVariables(), domains)));
    }

    @Override
    public String getRelation() {
        String varSum = summedVariables.stream().map(Object::toString).sorted().collect(Collectors.joining(" + "));
        return varSum + " " + operator.symbol + " " + target;
    }

    public abstract static class SumVariableConstraintBuilder<N extends Number, C extends SumVariableConstraint<N>, B extends SumVariableConstraintBuilder<N, C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        /** Stored in ascending {@link Variable#getIndex()} order, as the scope is. */
        public B summedVariables(Set<Variable<N>> summedVariables) {
            this.summedVariables = Scope.byIndex(summedVariables);
            return self();
        }

        /** Set only by {@link SumVariableConstraintBuilderImpl#build}, from {@link #summedVariables}. */
        private B terms(List<Variable<N>> terms, double[] ones) {
            this.terms = terms;
            this.ones = ones;
            return self();
        }
    }

    private static final class SumVariableConstraintBuilderImpl<N extends Number>
            extends SumVariableConstraintBuilder<N, SumVariableConstraint<N>, SumVariableConstraintBuilderImpl<N>> {
        /** Derives {@link #terms} and {@link #ones} from the summed variables, then builds. */
        @Override
        public SumVariableConstraint<N> build() {
            SumVariableConstraintBuilder<N, ?, ?> builder = this;
            List<Variable<N>> terms = List.copyOf(builder.summedVariables);
            double[] ones = new double[terms.size()];
            Arrays.fill(ones, 1.0);
            builder.terms(terms, ones);
            return new SumVariableConstraint<>(this);
        }
    }
}
