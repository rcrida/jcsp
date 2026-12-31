package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.constraints.Entailable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.Negatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueSetNogoodConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Represents a binary constraint with an offset applied to the left operand.
 * This class is an extension of the {@link BinaryConstraint} and allows for a numerical offset
 * adjustment to the left operand before comparison using a specified {@link Operator}.
 * <p>
 * The constraint is considered satisfied if the condition defined by the operator
 * holds true after the offset is applied to the left operand and compared to the right operand.
 * If either operand is null, the constraint is treated as implicitly satisfied.
 * <p>
 * This class supports various numerical types for the offset, including {@link Byte}, {@link Short},
 * {@link Integer}, {@link Long}, {@link Float}, and {@link Double}.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class BinaryOffsetConstraint<N extends Number> extends BinaryConstraint<N, N> implements Entailable, Negatable {
    @NonNull Number offset;
    @NonNull Operator operator;

    public static <N extends Number> BinaryOffsetConstraint<N> of(@NonNull Variable<N> left, @NonNull N offset,
                                                                  @NonNull Operator operator, @NonNull Variable<N> right) {
        return BinaryOffsetConstraint.<N>builder().left(left).right(right).operator(operator).offset(offset).build();
    }

    /** The same offset comparison with the {@linkplain Operator#negated() negated} operator. */
    @Override
    public BinaryOffsetConstraint<N> negation() {
        return BinaryOffsetConstraint.<N>builder().left(getLeft()).right(getRight())
                .operator(operator.negated()).offset(offset).build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull N left, @NonNull N right) {
        return operator.compare(offsetValue(left), right);
    }

    @Override
    public String getRelation() {
        return isOffsetNegative()
                ? String.format("%s - %s %s %s", getLeft(), negatedOffset(), operator.symbol, getRight())
                : String.format("%s + %s %s %s", getLeft(), offset, operator.symbol, getRight());
    }

    Number negatedOffset() {
        return switch (offset) {
            case Byte b -> (byte) -b;
            case Short s -> (short) -s;
            case Integer i -> -i;
            case Long l -> -l;
            case Float f -> -f;
            case Double d -> -d;
            default -> throw new IllegalStateException("Unsupported offset type: " + offset.getClass());
        };
    }

    private boolean isOffsetNegative() {
        return switch (offset) {
            case Byte b -> b < 0;
            case Short s -> s < 0;
            case Integer i -> i < 0;
            case Long l -> l < 0L;
            case Float f -> f < 0.0f;
            case Double d -> d < 0.0;
            default -> throw new IllegalStateException("Unsupported offset type: " + offset.getClass());
        };
    }

    private Number offsetValue(@NonNull N value) {
        return switch (value) {
            case Byte b -> (byte) (b + offset.byteValue());
            case Short s -> (short) (s + offset.shortValue());
            case Integer i -> i + offset.intValue();
            case Long l -> l + offset.longValue();
            case Float f -> f + offset.floatValue();
            case Double d -> d + offset.doubleValue();
            default -> throw new IllegalStateException("Unsupported value type: " + value.getClass());
        };
    }

    /**
     * {@inheritDoc} An ordering is monotone in each side, so a value with any support has one at an
     * end of {@code to}: only its least and greatest values are tried. {@link Operator#EQ} and
     * {@link Operator#NEQ} try every value.
     */
    @Override
    public boolean hasSupportAlongArc(boolean arcFromLeft, @NonNull Object fromValue, @NonNull DiscreteDomain<?> to) {
        if (operator == Operator.EQ || operator == Operator.NEQ || to.isEmpty() || !(to instanceof NumericDomain<?> numeric)) {
            return super.hasSupportAlongArc(arcFromLeft, fromValue, to);
        }
        return isSatisfiedByArcValues(arcFromLeft, fromValue, numeric.getMin())
                || isSatisfiedByArcValues(arcFromLeft, fromValue, numeric.getMax());
    }

    /**
     * The bound that narrows the other side's, as for {@link BinaryComparatorConstraint}, and
     * {@link DomainEvent#INSTANTIATE}, after which a single value forward checks the other side.
     */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return BinaryComparatorConstraint.boundsWakeEvents(operator, getLeft(), getRight(), variable)
                | DomainEvent.INSTANTIATE;
    }

    /**
     * Narrows both bounds, then {@linkplain #forwardCheckInto forward checks} once a side holds a
     * single value: that removes what bounds cannot, a {@link Operator#NEQ} value and the boundary
     * value a strict {@link Operator#LT}/{@link Operator#GT} excludes. {@link Operator#NEQ} narrows
     * no bound.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(Map<Variable<?>, Domain<?>> domains) {
        if (operator == Operator.NEQ) {
            Map<Variable<?>, Domain<?>> updated = new HashMap<>();
            return forwardCheckPointsInto(domains, updated) ? Optional.of(updated) : Optional.empty();
        }
        Domain<N> lDomain = (Domain<N>) domains.get(getLeft());
        Domain<N> rDomain = (Domain<N>) domains.get(getRight());
        double o = offset.doubleValue();
        double lMin = NumericBounds.min(lDomain), lMax = NumericBounds.max(lDomain);
        double rMin = NumericBounds.min(rDomain), rMax = NumericBounds.max(rDomain);
        double newLMin = lMin, newLMax = lMax, newRMin = rMin, newRMax = rMax;
        if (operator == Operator.LEQ || operator == Operator.LT) {
            newLMax = Math.min(lMax, rMax - o);
            newRMin = Math.max(rMin, lMin + o);
        } else if (operator == Operator.GEQ || operator == Operator.GT) {
            newLMin = Math.max(lMin, rMin - o);
            newRMax = Math.min(rMax, lMax + o);
        } else { // EQ
            newLMin = Math.max(lMin, rMin - o);
            newLMax = Math.min(lMax, rMax - o);
            newRMin = Math.max(rMin, lMin + o);
            newRMax = Math.min(rMax, lMax + o);
        }
        if (newLMin > newLMax) return Optional.empty();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (!NumericBounds.narrowInto(updated, getLeft(), lDomain, newLMin, newLMax)) return Optional.empty();
        if (!NumericBounds.narrowInto(updated, getRight(), rDomain, newRMin, newRMax)) return Optional.empty();
        return forwardCheckPointsInto(domains, updated) ? Optional.of(updated) : Optional.empty();
    }

    /**
     * {@link #forwardCheckInto} for integral values once {@code updated} holds what bounds narrowing
     * left ({@link Operator#NEQ} narrows no bound). A single value on one side then rejects at most
     * one value on the other, the point where {@code left + offset} equals {@code right}, and only
     * under {@link Operator#NEQ}, {@link Operator#LT} or {@link Operator#GT}: so that point is all
     * this checks, instead of every value. Any other value type, whose double bounds may round,
     * still has every value checked.
     *
     * @return {@code false} if a side is left with no value
     */
    @SuppressWarnings("unchecked")
    private boolean forwardCheckPointsInto(Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> updated) {
        Domain<N> leftDomain = (Domain<N>) updated.getOrDefault(getLeft(), domains.get(getLeft()));
        Domain<N> rightDomain = (Domain<N>) updated.getOrDefault(getRight(), domains.get(getRight()));
        boolean pointOnly = isIntegral(offset)
                && (!leftDomain.isSingleton() || isIntegral(leftDomain.singleValue().orElseThrow()))
                && (!rightDomain.isSingleton() || isIntegral(rightDomain.singleValue().orElseThrow()));
        if (!pointOnly) return forwardCheckInto(domains, updated);
        if (operator == Operator.LEQ || operator == Operator.GEQ || operator == Operator.EQ) return true;
        if (leftDomain.isSingleton() && rightDomain instanceof DiscreteDomain<N> discrete) {
            if (!deleteInto(updated, getRight(), discrete, (N) offsetValue(leftDomain.singleValue().orElseThrow()))) {
                return false;
            }
            rightDomain = (Domain<N>) updated.getOrDefault(getRight(), rightDomain);
        }
        if (rightDomain.isSingleton() && leftDomain instanceof DiscreteDomain<N> discrete) {
            return deleteInto(updated, getLeft(), discrete, (N) minusOffset(rightDomain.singleValue().orElseThrow()));
        }
        return true;
    }

    /** Records {@code domain} without {@code value} if it holds it; {@code false} if nothing is left. */
    private static <T> boolean deleteInto(Map<Variable<?>, Domain<?>> updated, Variable<?> variable,
                                          DiscreteDomain<T> domain, T value) {
        if (!domain.contains(value)) return true;
        DiscreteDomain<T> narrowed = domain.toBuilder().delete(value).build();
        if (narrowed.isEmpty()) return false;
        updated.put(variable, narrowed);
        return true;
    }

    /**
     * Decided from the bounds alone, for integral values under an ordering operator: with {@code l}
     * the left side plus the offset, {@code l <= r} holds for every pair once {@code max(l) <= min(r)}
     * and for none once {@code max(r) < min(l)}, which is when {@link #propagate}'s narrowing
     * empties a side; otherwise the pair of opposite extremes shows each outcome. Strict operators
     * and {@code >=} follow. {@link Operator#EQ}, {@link Operator#NEQ} and other values are
     * {@link Entailment#UNDECIDED}.
     */
    @Override
    public Entailment entailment(Map<Variable<?>, Domain<?>> domains) {
        if (operator == Operator.EQ || operator == Operator.NEQ || !isExactIntegral(offset)
                || !(domains.get(getLeft()) instanceof NumericDomain<?> left)
                || !(domains.get(getRight()) instanceof NumericDomain<?> right)
                || !isExactIntegral(left.getMin()) || !isExactIntegral(left.getMax())
                || !isExactIntegral(right.getMin()) || !isExactIntegral(right.getMax())) {
            return Entailment.UNDECIDED;
        }
        double o = offset.doubleValue();
        double lMin = left.getMin().doubleValue() + o, lMax = left.getMax().doubleValue() + o;
        double rMin = right.getMin().doubleValue(), rMax = right.getMax().doubleValue();
        boolean satisfied, violated;
        switch (operator) {
            case LEQ -> { satisfied = lMax <= rMin; violated = rMax < lMin; }
            case LT -> { satisfied = lMax < rMin; violated = rMax <= lMin; }
            case GEQ -> { satisfied = lMin >= rMax; violated = lMax < rMin; }
            default -> { satisfied = lMin > rMax; violated = lMax <= rMin; }
        }
        return satisfied ? Entailment.SATISFIED : violated ? Entailment.VIOLATED : Entailment.OPEN;
    }

    /** An integral value small enough that every sum and difference of two of them is exact in a double. */
    private static boolean isExactIntegral(Number number) {
        return isIntegral(number) && Math.abs(number.longValue()) < (1L << 51);
    }

    private static boolean isIntegral(Number number) {
        return number instanceof Integer || number instanceof Long || number instanceof Short || number instanceof Byte;
    }

    /** The left value {@code value} is the {@link #offsetValue} of, for an integral {@code value}. */
    private Number minusOffset(@NonNull N value) {
        return switch (value) {
            case Byte b -> (byte) (b - offset.byteValue());
            case Short s -> (short) (s - offset.shortValue());
            case Integer i -> i - offset.intValue();
            default -> (Long) value - offset.longValue();
        };
    }

    /**
     * When bounds narrowing empties the feasible range, attributes the conflict to both sides via
     * {@link ValueSetNogoodConstraint#fromCurrentState} — a {@link GroundNogoodConstraint} when
     * both happen to be singleton, else a {@link ValueSetNogoodConstraint} citing each side's exact
     * current value set, else {@link Optional#empty()} when a side isn't a {@link
     * io.github.rcrida.jcsp.domains.DiscreteDomain} at all. Structurally mirrors {@link
     * BinaryComparatorConstraint#explainInfeasible}, but unlike that constraint, {@link #propagate}
     * here narrows discrete/discrete pairs too (via
     * {@link io.github.rcrida.jcsp.constraints.NumericBounds#narrow}, not just
     * {@link io.github.rcrida.jcsp.domains.BoundedDomain#withBounds}), so this method's
     * infeasible branch is reachable for plain discrete pairs as well, not only mixed
     * discrete/bounded ones.
     * <p>
     * An earlier version cited only whichever side was singleton via {@link
     * Propagatable#addIfSingleton}, independently, omitting the other side entirely — unsound
     * whenever the omitted side's current domain had been narrowed by a <em>different</em>
     * constraint sharing it. Confirmed via a real regression: {@code QuasiGroup-7-09.xml.lzma}
     * (whose encoding shifts index variables through this constraint before feeding them into
     * {@link io.github.rcrida.jcsp.constraints.nary.NaryElementConstraint}) intermittently reported
     * a false {@code UNSATISFIABLE} under CDCL search before this fix.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return ValueSetNogoodConstraint.fromCurrentState(Set.of(getLeft(), getRight()), domains);
    }
}
