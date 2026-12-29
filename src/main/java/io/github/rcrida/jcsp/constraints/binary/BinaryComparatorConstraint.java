package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.constraints.Entailable;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.Negatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueSetNogoodConstraint;
import io.github.rcrida.jcsp.domains.BoundedDomain;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.solver.Inference;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import io.github.rcrida.jcsp.solver.propagation.PropagationFixpointSolver;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A binary constraint that compares two variables of the same type using an {@link Operator}:
 * {@code left <op> right}, e.g. {@code v1 <= v2} or {@code v1 != v2}.
 * <p>
 * Works with any {@link Comparable} type — not limited to {@link Number} like
 * {@link BinaryOffsetConstraint}. Useful as the binary decomposition of ordering
 * constraints such as {@link io.github.rcrida.jcsp.constraints.nary.OrderedConstraint}.
 * Implements {@link Propagatable} to narrow bounds via {@link NumericBounds}: {@link BoundedDomain}
 * sides via {@code withBounds}, discrete sides via value deletion — including a plain
 * discrete/discrete pair, as long as its values are actually {@link Number}s (both sides share
 * the same type parameter, so checking one side settles it for both). {@link Operator#LT} and
 * {@link Operator#GT} clip strictly, to the adjacent {@code double} ({@link Math#nextDown}/
 * {@link Math#nextUp}), so two equal singletons fail. For a non-numeric
 * {@link Comparable} pair (e.g. ordering {@link String} or enum variables), propagation stays
 * a no-op and the ordering is enforced purely by {@code isSatisfiedBy} plus AC3 during search,
 * since {@link NumericBounds} has no notion of bounds for a type it can't convert to
 * {@code double}.
 * <p>
 * {@link Operator#NEQ} is not accepted -- see {@link #of}. Use {@link BinaryNotEqualsConstraint}.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class BinaryComparatorConstraint<T extends Comparable<T>> extends BinaryConstraint<T, T> implements Entailable, Negatable {
    @NonNull private final Operator operator;

    /**
     * @throws IllegalArgumentException for {@link Operator#NEQ}. Disequality belongs to
     *         {@link BinaryNotEqualsConstraint}, which carries a real {@code O(1)} propagator and is
     *         generic over any {@code T} rather than only {@link Comparable} ones. This class could
     *         only ever have treated NEQ as a no-op -- there is no bounds narrowing to do, since
     *         removing one interior value from a range leaves the range unchanged -- so accepting
     *         the operator advertised propagation it never performed.
     */
    public static <T extends Comparable<T>> BinaryComparatorConstraint<T> of(
            @NonNull Variable<T> left, @NonNull Operator operator, @NonNull Variable<T> right) {
        if (operator == Operator.NEQ) {
            throw new IllegalArgumentException(
                    "BinaryComparatorConstraint does not support NEQ; use BinaryNotEqualsConstraint.of(left, right)");
        }
        return BinaryComparatorConstraint.<T>builder()
                .left(left).operator(operator).right(right).build();
    }

    /**
     * The same comparison with the {@linkplain Operator#negated() negated} operator, except that
     * equality negates to a {@link BinaryNotEqualsConstraint}, the only disequality {@link #of} allows.
     */
    @Override
    public BinaryConstraint<T, T> negation() {
        return operator == Operator.EQ
                ? BinaryNotEqualsConstraint.of(getLeft(), getRight())
                : of(getLeft(), operator.negated(), getRight());
    }

    @Override
    public boolean isSatisfiedBy(@NonNull T leftValue, @NonNull T rightValue) {
        return operator.compare(leftValue, rightValue);
    }

    @Override
    public String getRelation() {
        return getLeft() + " " + operator.symbol + " " + getRight();
    }

    /** {@code variable}'s bound that the other side's bound is narrowed by; see {@link #boundsWakeEvents}. */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return boundsWakeEvents(operator, getLeft(), getRight(), variable);
    }

    /**
     * The {@linkplain DomainEvent events} on {@code variable} that can let bounds propagation of
     * {@code left <operator> right} prune: for {@code left <= right}, a rise of the left's least value
     * or a fall of the right's greatest; mirrored for {@code >=}; both for {@code ==}. Nothing for
     * {@link Operator#NEQ}, which narrows no bound.
     */
    static int boundsWakeEvents(Operator operator, Variable<?> left, Variable<?> right, Variable<?> variable) {
        boolean isLeft = variable.equals(left), isRight = variable.equals(right);
        return switch (operator) {
            case LEQ, LT -> (isLeft ? DomainEvent.MIN : 0) | (isRight ? DomainEvent.MAX : 0);
            case GEQ, GT -> (isLeft ? DomainEvent.MAX : 0) | (isRight ? DomainEvent.MIN : 0);
            case EQ -> DomainEvent.MIN | DomainEvent.MAX;
            case NEQ -> 0;
        };
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(Map<Variable<?>, Domain<?>> domains) {
        // Unreachable through of(), which rejects NEQ. Retained for the @SuperBuilder path, which
        // bypasses that check: without it NEQ would fall through to the EQ branch below and narrow
        // both sides to their intersection, which is not merely useless but wrong.
        if (operator == Operator.NEQ) return Optional.of(Map.of());
        Domain<?> lDomain = domains.get(getLeft());
        Domain<?> rDomain = domains.get(getRight());
        boolean lBounded = lDomain instanceof BoundedDomain<?>;
        boolean rBounded = rDomain instanceof BoundedDomain<?>;
        // A plain discrete/discrete pair only benefits if its values are actually Numbers —
        // both sides share the same type parameter, so checking one side settles it for both.
        if (!lBounded && !rBounded && !isNumericDiscrete(lDomain)) return Optional.of(Map.of());

        Domain<? extends Number> lNumeric = (Domain<? extends Number>) lDomain;
        Domain<? extends Number> rNumeric = (Domain<? extends Number>) rDomain;
        double lMin = NumericBounds.min(lNumeric);
        double lMax = NumericBounds.max(lNumeric);
        double rMin = NumericBounds.min(rNumeric);
        double rMax = NumericBounds.max(rNumeric);
        double newLMin = lMin, newLMax = lMax, newRMin = rMin, newRMax = rMax;
        if (operator == Operator.LEQ) {
            newLMax = Math.min(lMax, rMax);
            newRMin = Math.max(rMin, lMin);
        } else if (operator == Operator.LT) {
            newLMax = Math.min(lMax, Math.nextDown(rMax));
            newRMin = Math.max(rMin, Math.nextUp(lMin));
        } else if (operator == Operator.GEQ) {
            newLMin = Math.max(lMin, rMin);
            newRMax = Math.min(rMax, lMax);
        } else if (operator == Operator.GT) {
            newLMin = Math.max(lMin, Math.nextUp(rMin));
            newRMax = Math.min(rMax, Math.nextDown(lMax));
        } else { // EQ
            newLMin = newRMin = Math.max(lMin, rMin);
            newLMax = newRMax = Math.min(lMax, rMax);
        }
        if (newLMin > newLMax) return Optional.empty();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (!NumericBounds.narrowInto(updated, getLeft(), lNumeric, newLMin, newLMax)) return Optional.empty();
        if (!NumericBounds.narrowInto(updated, getRight(), rNumeric, newRMin, newRMax)) return Optional.empty();
        return Optional.of(updated);
    }

    /**
     * Decided from the two sides' bounds. An ordering holds for every pair once every left value is
     * on the required side of every right value, and for none once no left value is, which is when
     * {@link #propagate}'s narrowing empties a side; otherwise the pair of opposite extremes shows
     * each outcome. {@link Operator#EQ} is {@link Entailment#SATISFIED} once both sides are the same
     * single value and otherwise {@link Entailment#UNDECIDED}, since a gap inside a domain can
     * leave overlapping bounds with no common value. A non-numeric pair, which has no bounds to
     * compare, is {@link Entailment#UNDECIDED}.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Entailment entailment(Map<Variable<?>, Domain<?>> domains) {
        if (operator == Operator.NEQ) return Entailment.UNDECIDED;
        Domain<?> lDomain = domains.get(getLeft());
        Domain<?> rDomain = domains.get(getRight());
        if (!(lDomain instanceof BoundedDomain<?>) && !(rDomain instanceof BoundedDomain<?>)
                && !isNumericDiscrete(lDomain)) {
            return Entailment.UNDECIDED;
        }
        double lMin = NumericBounds.min((Domain<? extends Number>) lDomain);
        double lMax = NumericBounds.max((Domain<? extends Number>) lDomain);
        double rMin = NumericBounds.min((Domain<? extends Number>) rDomain);
        double rMax = NumericBounds.max((Domain<? extends Number>) rDomain);
        boolean satisfied, violated;
        switch (operator) {
            case LT -> { satisfied = lMax < rMin; violated = lMin >= rMax; }
            case LEQ -> { satisfied = lMax <= rMin; violated = lMin > rMax; }
            case GT -> { satisfied = lMin > rMax; violated = lMax <= rMin; }
            case GEQ -> { satisfied = lMin >= rMax; violated = lMax < rMin; }
            default -> {
                return lMin == lMax && rMin == rMax && lMin == rMin ? Entailment.SATISFIED : Entailment.UNDECIDED;
            }
        }
        return satisfied ? Entailment.SATISFIED : violated ? Entailment.VIOLATED : Entailment.OPEN;
    }

    /**
     * Whether a plain (non-{@link BoundedDomain}) discrete domain holds {@link Number} values,
     * i.e. whether {@link NumericBounds} can be applied to it at all. Peeking a single value
     * suffices since a {@link DiscreteDomain}'s values are uniformly typed.
     */
    private static boolean isNumericDiscrete(Domain<?> domain) {
        return ((DiscreteDomain<?>) domain).stream().findFirst().orElseThrow() instanceof Number;
    }

    /**
     * When bounds narrowing empties the feasible range, attributes the conflict to both sides via
     * {@link ValueSetNogoodConstraint#fromCurrentState} — a {@link GroundNogoodConstraint} when
     * both happen to be singleton, else a {@link ValueSetNogoodConstraint} citing each side's exact
     * current value set, else {@link Optional#empty()} when a side isn't a {@link DiscreteDomain}
     * at all (e.g. one side is {@link BoundedDomain}; callers fall back further, e.g. to {@link
     * io.github.rcrida.jcsp.constraints.nary.RangeNogoodConstraint#fromCurrentBounds}, or to the
     * full assignment).
     * <p>
     * An earlier version of this method cited only whichever side was singleton via {@link
     * Propagatable#addIfSingleton}, independently, omitting the other side entirely — unsound
     * whenever the omitted side's current domain had been narrowed by a <em>different</em>
     * constraint sharing it: the derived nogood then implicitly (and wrongly) assumed the omitted
     * side's excluded values could never provide support in a different branch. Confirmed via a
     * real regression: {@code QuasiGroup-7-09.xml.lzma} (whose encoding chains this constraint
     * with {@link io.github.rcrida.jcsp.constraints.nary.NaryElementConstraint} through shifted
     * index variables) intermittently reported a false {@code UNSATISFIABLE} under CDCL search
     * before this fix.
     * <p>
     * This is the reference implementation of {@link Propagatable#explainInfeasible}. Its benefit
     * varies by domain-type pairing, since {@link #propagate} only narrows when the pair is
     * numeric (bounded, or discrete with {@link Number} values) — see the class javadoc.
     * <ul>
     *     <li>Discrete/discrete numeric pairs: real benefit, reachable whenever narrowing empties
     *     one side — the same mechanism as {@link BinaryOffsetConstraint}.</li>
     *     <li>Discrete/discrete non-numeric pairs (e.g. ordering {@link String} or enum
     *     variables): no benefit. {@link #propagate} is a no-op for these (delegates entirely
     *     to AC3), so this method's infeasible branch is unreachable.</li>
     *     <li>Bounded/bounded pairs: usually no benefit either. A conflict between two intervals
     *     is typically caught during preprocessing — {@link PropagationFixpointSolver}'s
     *     snap-then-reconverge loop, run once before search — which reports the CSP UNSAT
     *     directly from the solver-decorator chain without ever invoking
     *     {@link Inference#applyWithReason} (that only runs inside {@link DomWdegLubySearch}'s
     *     search loop).</li>
     *     <li>Mixed discrete/bounded pairs: the one case with real payoff. By the time search
     *     runs, the bounded side is already snapped to a singleton; if a live discrete variable's
     *     search-time assignment then conflicts with it, MAC wraps that assignment in a singleton
     *     {@link io.github.rcrida.jcsp.domains.ObjectSingletonDomain} before this method runs, so it attributes the conflict to
     *     {@code {discreteVar: assignedValue}} (plus the bounded side) instead of the caller
     *     falling back to the entire accumulated partial assignment — a nogood that prunes that
     *     discrete choice across branches and Luby restarts, not just the one search path.</li>
     * </ul>
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return ValueSetNogoodConstraint.fromCurrentState(Set.of(getLeft(), getRight()), domains);
    }
}
