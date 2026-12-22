package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.control.Statistics;
import lombok.Value;
import lombok.experimental.NonFinal;
import lombok.experimental.SuperBuilder;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Scope;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

import java.util.Collection;
import java.util.Map;
import java.util.SequencedSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Represents a binary constraint in a constraint satisfaction problem (CSP).
 * A binary constraint defines a condition or restriction that involves two variables.
 * It specifies the relationship between the values of the left and right variables
 * that must be satisfied in order for the constraint to hold.
 */
@Value
@NonFinal
@SuperBuilder
public abstract class BinaryConstraint<L, R> implements Constraint {
    @NonNull Variable<L> left;
    @NonNull Variable<R> right;

    @Override
    public final boolean isSatisfiedBy(@NonNull Valuation assignment) {
        return assignment.getValue(left)
                .flatMap(leftValue -> assignment.getValue(right)
                        .map(rightValue -> isSatisfiedBy(leftValue, rightValue)))
                .orElse(true);
    }

    public Variable<?> getNeighbour(@NonNull Variable<?> variable) {
        assert variable == left || variable == right;
        return variable == left ? right : left;
    }

    public abstract boolean isSatisfiedBy(@NonNull L leftValue, @NonNull R rightValue);

    /**
     * Checks satisfaction directly from two raw values keyed by {@code arc}'s own endpoints,
     * without constructing an {@link Assignment} — {@code arc} is assumed to be one of this
     * constraint's own two arcs, i.e. {@code {arc.getFrom(), arc.getTo()}
     * == {left, right}} in some order, so which of {@code fromValue}/{@code toValue} is the left
     * vs. right value can be determined directly rather than needing an {@link Assignment} to look
     * them up by variable. Exists for {@link io.github.rcrida.jcsp.consistency.arc.AC3#revise},
     * which checks every value pair in a domain product during arc revision — profiling found
     * building a fresh {@link Assignment} (with its own {@code @Singular} map and a new {@link
     * Statistics} instance) per pair to be the dominant cost there.
     */
    public boolean isSatisfiedByArcValues(@NonNull Arc arc, @NonNull Object fromValue, @NonNull Object toValue) {
        return isSatisfiedByArcValues(isArcFromLeft(arc), fromValue, toValue);
    }

    /**
     * Whether {@code arc} runs from this constraint's own left variable, so that a {@code
     * (fromValue, toValue)} pair taken along it is already in left-to-right order.
     * <p>
     * Depends only on the arc, never on the values, so {@link
     * io.github.rcrida.jcsp.consistency.arc.AC3#revise} resolves it once per arc revision and
     * hands the answer to {@link #isSatisfiedByArcValues(boolean, Object, Object)} for every pair
     * in the domain product. Re-deriving it per pair, as the {@link Arc}-taking overload above
     * does, costs a {@link io.github.rcrida.jcsp.variables.Variable} comparison -- which is a
     * comparison of their names -- inside the innermost loop of arc consistency.
     */
    public boolean isArcFromLeft(@NonNull Arc arc) {
        return arc.getFrom().equals(left);
    }

    /**
     * {@link #isSatisfiedByArcValues(Arc, Object, Object)} with the arc's orientation already
     * resolved by {@link #isArcFromLeft}.
     */
    @SuppressWarnings("unchecked")
    public boolean isSatisfiedByArcValues(boolean arcFromLeft, @NonNull Object fromValue, @NonNull Object toValue) {
        return arcFromLeft
                ? isSatisfiedBy((L) fromValue, (R) toValue)
                : isSatisfiedBy((L) toValue, (R) fromValue);
    }

    /**
     * Whether revising an arc against {@code toValues} -- the to-side domain's values -- could
     * delete anything from the from-side domain at all. Checked once per arc revision by {@link
     * io.github.rcrida.jcsp.consistency.arc.AC3#revise}, which skips its whole {@code O(|D_i| *
     * |D_j|)} scan when this returns {@code false}; this default returns {@code true}, so a
     * constraint type that can't decide cheaply pays nothing but one virtual call.
     * <p>
     * An override must be <em>conservative</em>: {@code false} asserts that every from-value has a
     * support in {@code toValues}, so returning it wrongly silently loses propagation. In
     * particular it must return {@code true} whenever {@code toValues} is empty, since then no
     * from-value has a support and revision wipes the from-side domain out. Overriding is only
     * worthwhile for a relation whose support condition is decidable from {@code toValues} alone
     * -- see {@link BinaryNotEqualsConstraint#mayPruneAlongArc}, the one such type here.
     * <p>
     * {@code arcFromLeft} is {@link #isArcFromLeft}'s already-resolved answer, so an asymmetric
     * relation can tell which side {@code toValues} belongs to.
     */
    public boolean mayPruneAlongArc(boolean arcFromLeft, @NonNull Collection<?> toValues) {
        return true;
    }

    /**
     * Whether {@code fromValue}, a value of the arc's from-side, has a supporting value in {@code to},
     * the to-side's domain. This default tries {@code to}'s values in turn with {@link
     * #isSatisfiedByArcValues(boolean, Object, Object)}; a constraint that can find a support
     * directly overrides it with the same answer.
     */
    public boolean hasSupportAlongArc(boolean arcFromLeft, @NonNull Object fromValue, @NonNull DiscreteDomain<?> to) {
        for (Object toValue : to.asCollection()) {
            if (isSatisfiedByArcValues(arcFromLeft, fromValue, toValue)) return true;
        }
        return false;
    }

    /**
     * Forward checking: once either side holds a single value, deletes every value of the other,
     * {@link DiscreteDomain} side that {@link #isSatisfiedBy(Object, Object)} rejects against it.
     * Reads each side from {@code updated} when present, else from {@code domains}, and records any
     * narrowing in {@code updated}.
     * <p>
     * For a propagator whose own narrowing is bounds-only: AC3 removes those values for a
     * constraint in the problem, but a reified body, its negation or a conjunct is never one of
     * AC3's arcs, so this is the only place they go.
     *
     * @return {@code false} if a side is left with no value
     */
    @SuppressWarnings("unchecked")
    protected boolean forwardCheckInto(@NonNull Map<Variable<?>, Domain<?>> domains,
                                       @NonNull Map<Variable<?>, Domain<?>> updated) {
        Domain<L> leftDomain = (Domain<L>) current(left, domains, updated);
        Domain<R> rightDomain = (Domain<R>) current(right, domains, updated);
        if (leftDomain.isSingleton() && rightDomain instanceof DiscreteDomain<R> discrete) {
            L leftValue = leftDomain.singleValue().orElseThrow();
            if (!retainInto(updated, right, discrete, rightValue -> isSatisfiedBy(leftValue, rightValue))) {
                return false;
            }
            rightDomain = (Domain<R>) current(right, domains, updated);
        }
        if (rightDomain.isSingleton() && leftDomain instanceof DiscreteDomain<L> discrete) {
            R rightValue = rightDomain.singleValue().orElseThrow();
            return retainInto(updated, left, discrete, leftValue -> isSatisfiedBy(leftValue, rightValue));
        }
        return true;
    }

    private static Domain<?> current(Variable<?> variable, Map<Variable<?>, Domain<?>> domains,
                                     Map<Variable<?>, Domain<?>> updated) {
        Domain<?> narrowed = updated.get(variable);
        return narrowed != null ? narrowed : domains.get(variable);
    }

    /** Records {@code domain} without the values {@code keep} rejects, if any; {@code false} if none is kept. */
    private static <T> boolean retainInto(Map<Variable<?>, Domain<?>> updated, Variable<?> variable,
                                          DiscreteDomain<T> domain, Predicate<T> keep) {
        DiscreteDomain.Builder<T> builder = null;
        for (T value : domain.toList()) {
            if (!keep.test(value)) {
                if (builder == null) builder = domain.toBuilder();
                builder.delete(value);
            }
        }
        if (builder == null) return true;
        DiscreteDomain<T> narrowed = builder.build();
        if (narrowed.isEmpty()) return false;
        updated.put(variable, narrowed);
        return true;
    }

    @Override
    public SequencedSet<Variable<?>> getVariables() {
        return Scope.of(left, right);
    }

    /** Two: {@link #left} and {@link #right}. */
    public int getNumVariables() {
        return 2;
    }

    @Override
    public String toString() {
        return "<(" + left + ", " + right + "), " + getRelation() + ">";
    }

    /** Declared so that subclasses' builders can name it before Lombok fills it in. */
    public abstract static class BinaryConstraintBuilder<L, R, C extends BinaryConstraint<L, R>,
            B extends BinaryConstraintBuilder<L, R, C, B>> {
    }
}
