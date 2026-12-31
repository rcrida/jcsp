package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.search.Assignment;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.constraints.BinaryDecomposable;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Entailable;
import io.github.rcrida.jcsp.constraints.Entailable.Entailment;
import io.github.rcrida.jcsp.constraints.Negatable;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryReifiedUnaryConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Full reification: {@code indicator <-> body}.
 * The indicator variable is {@code true} exactly when the body constraint is satisfied.
 *
 * <p>For partial assignments the constraint is satisfied optimistically — a definitive
 * check only applies once all body variables are assigned.
 *
 * <p>When the body is a {@link UnaryConstraint}, a binary decomposition is available
 * for AC3 arc propagation between the indicator and the body's variable. {@link Propagatable}
 * (below) additionally covers the n-ary case that decomposition can't reach: without it, an
 * n-ary body (e.g. {@code b <-> AllDiff(...)}) got zero propagation at all — not even AC3 — and
 * was only ever caught by {@link Assignment#isConsistent}'s
 * direct {@code isSatisfiedBy} check, the same class of gap fixed for
 * {@link AtMostOneConstraint}/{@link ExactlyOneConstraint} (see that class's Javadoc).
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class ReifiedConstraint extends NaryConstraint implements BinaryDecomposable, Propagatable {
    @NonNull private final Variable<Boolean> indicator;
    @Getter @NonNull private final Constraint body;
    /** {@link #body}'s {@link Negatable#negation()} when that is {@link Propagatable}, built with this constraint. */
    @EqualsAndHashCode.Exclude Optional<Propagatable> negation;

    private Optional<Propagatable> negation() {
        return negation;
    }

    /** Derives {@link #negation} from this constraint's own fields, when it is built. */
    private Optional<Propagatable> buildNegation() {
        return body instanceof Negatable negatable && negatable.negation() instanceof Propagatable propagatable
                ? Optional.of(propagatable) : Optional.empty();
    }

    public static ReifiedConstraint of(@NonNull Variable<Boolean> indicator, @NonNull Constraint body) {
        Set<Variable<?>> vars = new HashSet<>(body.getVariables());
        vars.add(indicator);
        return ReifiedConstraint.builder().variables(vars).indicator(indicator).body(body).build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation a) {
        Optional<Boolean> indValue = a.getValue(indicator);
        if (indValue.isEmpty()) return true;

        if (!allBodyVarsAssigned(a)) return true;

        return indValue.get() == body.isSatisfiedBy(a);
    }

    @Override
    public Set<BinaryConstraint<?, ?>> getAsBinaryConstraints() {
        if (body instanceof UnaryConstraint<?> unary) {
            return Set.of(asBinary(unary));
        }
        return Set.of();
    }

    private <T> BinaryReifiedUnaryConstraint<T> asBinary(UnaryConstraint<T> unary) {
        return BinaryReifiedUnaryConstraint.<T>builder()
                .left(indicator)
                .right(unary.getVariable())
                .body(unary)
                .build();
    }

    @Override
    public String getRelation() {
        return indicator + " <-> (" + body.getRelation() + ")";
    }

    /**
     * Propagates both directions of {@code indicator <-> body}:
     * <ul>
     *   <li><b>indicator forced true</b>: body must hold, so if {@link #body} is itself
     *       {@link Propagatable} its own {@code propagate} is delegated to directly (infeasible
     *       there means infeasible here too); otherwise, if every body variable is already
     *       singleton, the fully-determined assignment is checked directly via
     *       {@link Constraint#isSatisfiedBy}.</li>
     *   <li><b>indicator forced false</b>: body must not hold. A {@link Negatable} body's negation
     *       is propagated, narrowing the body's variables; any other body is a contradiction once
     *       it must hold: an {@link Entailable} one whose {@link Entailable#entailment} is {@link
     *       Entailment#SATISFIED}, or one fully determined and found satisfied.</li>
     *   <li><b>indicator still open</b>: an {@link Entailable} body is asked its {@link
     *       Entailable#entailment} first, which settles the indicator, or leaves it open with
     *       nothing more to check, unless it is {@link Entailment#UNDECIDED}. Otherwise,
     *       forced to {@link #body}'s value once every body variable
     *       is singleton (the reverse link the unary-only {@link BinaryDecomposable} decomposition
     *       can't express for n-ary bodies); forced {@code true} if a {@link Propagatable} body
     *       reports {@link Propagatable#isNecessarilySatisfied} under the current (possibly
     *       partial) domains — sound because no further narrowing can undo it; otherwise forced
     *       {@code false} if that same body's own {@code propagate} already reports itself
     *       infeasible — sound because that means no completion of the current domains satisfies
     *       {@link #body}, so {@link #indicator} can't be {@code true}; and, for a {@link Negatable}
     *       body, forced {@code true} if its negation reports itself infeasible.</li>
     * </ul>
     * A body not overriding {@link Propagatable#isNecessarilySatisfied} (the default: never) falls
     * straight through to the infeasibility check, same behaviour as before that method existed.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        DiscreteDomain<Boolean> indicatorDomain = (DiscreteDomain<Boolean>) domains.get(indicator);

        if (indicatorDomain.isSingleton()) {
            boolean indicatorTrue = indicatorDomain.singleValue().orElseThrow();
            if (indicatorTrue) {
                if (body instanceof Propagatable propagatableBody) {
                    return propagatableBody.propagate(domains);
                }
                if (bodyFullyDetermined(domains) && !bodySatisfied(domains)) return Optional.empty();
            } else {
                Optional<Propagatable> negated = negation();
                if (negated.isPresent()) return negated.get().propagate(domains);
                if (body instanceof Entailable entailableBody && entailableBody.entailment(domains) == Entailment.SATISFIED) {
                    return Optional.empty();
                }
                if (bodyFullyDetermined(domains) && bodySatisfied(domains)) return Optional.empty();
            }
            return Optional.of(Map.of());
        }

        if (body instanceof Entailable entailableBody) {
            Entailment entailment = entailableBody.entailment(domains);
            if (entailment == Entailment.OPEN) return Optional.of(Map.of());
            if (entailment != Entailment.UNDECIDED) {
                return Optional.of(Map.of(indicator, forceIndicator(indicatorDomain, entailment == Entailment.SATISFIED)));
            }
        }
        if (bodyFullyDetermined(domains)) {
            return Optional.of(Map.of(indicator, forceIndicator(indicatorDomain, bodySatisfied(domains))));
        }
        if (body instanceof Propagatable propagatableBody) {
            if (propagatableBody.isNecessarilySatisfied(domains)) {
                return Optional.of(Map.of(indicator, forceIndicator(indicatorDomain, true)));
            }
            if (propagatableBody.isNecessarilyViolated(domains)) {
                return Optional.of(Map.of(indicator, forceIndicator(indicatorDomain, false)));
            }
        }
        Optional<Propagatable> negated = negation();
        if (negated.isPresent() && negated.get().isNecessarilyViolated(domains)) {
            return Optional.of(Map.of(indicator, forceIndicator(indicatorDomain, true)));
        }
        return Optional.of(Map.of());
    }

    /**
     * Only the two fully-determined-body infeasibility cases are explained precisely (indicator
     * plus every body variable's singleton value — collectively sufficient, mirroring
     * {@link Propagatable#allSingletonReason}'s reasoning). The case where a {@link Propagatable}
     * body reports infeasible while still partially open is left unexplained ({@link Optional#empty()}):
     * combining that reason with {@link #indicator}'s own forced value would require reaching into
     * an arbitrary {@link NogoodConstraint} shape the body might return, which isn't sound to do
     * generically; the caller falls back to the full assignment as the nogood in that case.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        DiscreteDomain<Boolean> indicatorDomain = (DiscreteDomain<Boolean>) domains.get(indicator);
        if (!indicatorDomain.isSingleton() || !bodyFullyDetermined(domains)) return Optional.empty();

        Map<Variable<?>, Object> reason = new HashMap<>(Propagatable.allSingletonReason(body.getVariables(), domains));
        reason.put(indicator, indicatorDomain.singleValue().orElseThrow());
        return GroundNogoodConstraint.fromReason(reason);
    }

    private boolean bodyFullyDetermined(Map<Variable<?>, Domain<?>> domains) {
        for (Variable<?> v : body.getVariables()) {
            if (!domains.get(v).isSingleton()) return false;
        }
        return true;
    }

    private boolean allBodyVarsAssigned(Valuation a) {
        for (Variable<?> v : body.getVariables()) {
            if (a.getValue(v).isEmpty()) return false;
        }
        return true;
    }

    private boolean bodySatisfied(Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Object> values = new HashMap<>();
        for (Variable<?> v : body.getVariables()) {
            values.put(v, domains.get(v).singleValue().orElseThrow());
        }
        return body.isSatisfiedBy(Valuation.of(values));
    }

    private static Domain<Boolean> forceIndicator(DiscreteDomain<Boolean> domain, boolean value) {
        return domain.toBuilder().delete(!value).build();
    }

    /**
     * Its {@link #body}'s level, and at least {@link PropagationCost#LINEAR}: on top of the body's
     * own work, each call tests whether the body is entailed or ruled out. Ranking a reified channel
     * with the cheapest propagators, as its small scope alone would, reruns it on every
     * intermediate change while the sums it watches are still narrowing.
     */
    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        PropagationCost own = body instanceof Propagatable propagatable
                ? propagatable.propagationCost(domains) : PropagationCost.LINEAR;
        return own.compareTo(PropagationCost.LINEAR) < 0 ? PropagationCost.LINEAR : own;
    }

    /**
     * {@inheritDoc} Exactly when {@link #body} and its negation are: once {@link #propagate} has
     * forced the indicator, the body is entailed or violated, so neither prunes anything.
     */
    @Override
    public boolean isIdempotent() {
        return (!(body instanceof Propagatable propagatable) || propagatable.isIdempotent())
                && negation().map(Propagatable::isIdempotent).orElse(true);
    }

    /** Hides the derived fields' setters: {@link ReifiedConstraintBuilderImpl#build} sets them. */
    public abstract static class ReifiedConstraintBuilder<C extends ReifiedConstraint, B extends ReifiedConstraintBuilder<C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        private B negation(Optional<Propagatable> negation) {
            this.negation = negation;
            return self();
        }
    }

    private static final class ReifiedConstraintBuilderImpl
            extends ReifiedConstraintBuilder<ReifiedConstraint, ReifiedConstraintBuilderImpl> {
        /** Builds a draft to read the normalised fields from, derives what they determine, then builds. */
        @Override
        public ReifiedConstraint build() {
            ReifiedConstraintBuilder<?, ?> builder = this;
            ReifiedConstraint draft = new ReifiedConstraint(this);
            builder.negation(draft.buildNegation());
            return new ReifiedConstraint(this);
        }
    }
}
