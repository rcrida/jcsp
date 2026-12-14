package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.Negatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueSetNogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A binary constraint enforcing {@code |left - right| op bound} over numeric variables.
 * <p>
 * Propagation applies interval-arithmetic bounds narrowing via {@link NumericBounds}, which
 * narrows both {@link io.github.rcrida.jcsp.domains.BoundedDomain} (e.g.
 * {@link io.github.rcrida.jcsp.domains.IntervalDomain}) sides via {@code withBounds} and
 * discrete sides via value deletion — so a plain discrete/discrete pair gets real pruning
 * too, not only mixed discrete/bounded ones:
 * <ul>
 *   <li>{@link Operator#LEQ}/{@link Operator#LT}: clips both domains symmetrically —
 *       {@code x ∈ [y.min − d, y.max + d]} and {@code y ∈ [x.min − d, x.max + d]}.</li>
 *   <li>{@link Operator#EQ}: same narrowing plus infeasibility detection when the
 *       maximum achievable distance falls below {@code d}.</li>
 *   <li>{@link Operator#GEQ}/{@link Operator#GT}: infeasibility detection only —
 *       returns empty when no (x, y) pair can achieve the required distance; the feasible
 *       region excludes a middle band, so it can't be expressed as a simple bounds clip.</li>
 *   <li>{@link Operator#NEQ}: no bounds narrowing.</li>
 * </ul>
 * Every operator then {@linkplain #forwardCheckInto forward checks} once a side holds a single
 * value, removing the values bounds leave behind: the middle of {@code |x − 2| = 1}, the band
 * {@code GEQ}/{@code GT} exclude, the two values {@code NEQ} excludes.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class AbsoluteDifferenceConstraint<N extends Number> extends BinaryConstraint<N, N> implements Propagatable, Negatable {
    @NonNull Number bound;
    @NonNull Operator operator;

    public static <N extends Number> AbsoluteDifferenceConstraint<N> of(
            @NonNull Variable<N> left, @NonNull Variable<N> right,
            @NonNull Operator operator, @NonNull N bound) {
        return AbsoluteDifferenceConstraint.<N>builder()
                .left(left).right(right).operator(operator).bound(bound).build();
    }

    /** The same distance comparison with the {@linkplain Operator#negated() negated} operator. */
    @Override
    public AbsoluteDifferenceConstraint<N> negation() {
        return AbsoluteDifferenceConstraint.<N>builder()
                .left(getLeft()).right(getRight()).operator(operator.negated()).bound(bound).build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull N leftValue, @NonNull N rightValue) {
        double diff = Math.abs(leftValue.doubleValue() - rightValue.doubleValue());
        return operator.compare(diff, bound.doubleValue());
    }

    @Override
    public String getRelation() {
        return String.format("|%s - %s| %s %s", getLeft(), getRight(), operator.symbol, bound);
    }

    /** As a disequality, a side prunes the other only once it is a single value; otherwise any change. */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return operator == Operator.NEQ ? DomainEvent.INSTANTIATE : DomainEvent.ANY;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(Map<Variable<?>, Domain<?>> domains) {
        if (operator == Operator.NEQ) return forwardChecked(domains, new HashMap<>());
        Domain<N> lDomain = (Domain<N>) domains.get(getLeft());
        Domain<N> rDomain = (Domain<N>) domains.get(getRight());

        double d = bound.doubleValue();
        double lMin = NumericBounds.min(lDomain);
        double lMax = NumericBounds.max(lDomain);
        double rMin = NumericBounds.min(rDomain);
        double rMax = NumericBounds.max(rDomain);

        if (operator == Operator.GEQ || operator == Operator.GT) {
            double maxDist = Math.max(lMax - rMin, rMax - lMin);
            // GT requires strictly greater: equal max-distance is infeasible for GT but not GEQ
            if (operator == Operator.GT ? maxDist <= d : maxDist < d) return Optional.empty();
            return forwardChecked(domains, new HashMap<>());
        }

        // LEQ, LT, EQ: |x−y| ≤ d ⟺ y−d ≤ x ≤ y+d (and symmetric for y)
        double newLMin = Math.max(lMin, rMin - d);
        double newLMax = Math.min(lMax, rMax + d);
        double newRMin = Math.max(rMin, lMin - d);
        double newRMax = Math.min(rMax, lMax + d);

        if (newLMin > newLMax) return Optional.empty();

        if (operator == Operator.EQ) {
            double maxDist = Math.max(lMax - rMin, rMax - lMin);
            if (maxDist < d) return Optional.empty();
        }

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (!NumericBounds.narrowInto(updated, getLeft(), lDomain, newLMin, newLMax)) return Optional.empty();
        if (!NumericBounds.narrowInto(updated, getRight(), rDomain, newRMin, newRMax)) return Optional.empty();
        return forwardChecked(domains, updated);
    }

    private Optional<Map<Variable<?>, Domain<?>>> forwardChecked(Map<Variable<?>, Domain<?>> domains,
                                                                 Map<Variable<?>, Domain<?>> updated) {
        return forwardCheckInto(domains, updated) ? Optional.of(updated) : Optional.empty();
    }

    /**
     * When bounds narrowing empties the feasible range, attributes the conflict to both sides via
     * {@link ValueSetNogoodConstraint#fromCurrentState} — a {@link GroundNogoodConstraint} when
     * both happen to be singleton, else a {@link ValueSetNogoodConstraint} citing each side's exact
     * current value set, else {@link Optional#empty()} when a side isn't a {@link
     * io.github.rcrida.jcsp.domains.DiscreteDomain} at all. Structurally mirrors {@link
     * BinaryComparatorConstraint#explainInfeasible}, but unlike that constraint, {@link #propagate}
     * here narrows discrete/discrete pairs too (via {@link NumericBounds#narrow}, not just
     * {@link io.github.rcrida.jcsp.domains.BoundedDomain#withBounds}), so this method's infeasible
     * branch is reachable for plain discrete pairs as well, not only mixed discrete/bounded ones.
     * <p>
     * An earlier version cited only whichever side was singleton via {@link
     * Propagatable#addIfSingleton}, independently, omitting the other side entirely — unsound
     * whenever the omitted side's current domain had been narrowed by a <em>different</em>
     * constraint sharing it (see {@link BinaryOffsetConstraint#explainInfeasible}'s Javadoc for the
     * confirmed regression this pattern caused).
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return ValueSetNogoodConstraint.fromCurrentState(Set.of(getLeft(), getRight()), domains);
    }
}
