package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Negatable;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Conjunction of an arbitrary set of constraints: {@code AND(c1, c2, ..., cn)}, satisfied exactly
 * when every conjunct is. Exists to give a conjunction a single {@link Constraint} identity where
 * one is needed as a unit — chiefly as the {@code body} of {@link ReifiedConstraint}/{@link
 * ImplicationConstraint} (reifying "all of these hold" as one indicator) — since without it, a group
 * of constraints can only ever be added to a CSP directly (already an implicit conjunction) and never
 * referenced as one object. Its {@link #negation()} is a {@link NotAndConstraint}, which propagates
 * as a clause through the conjuncts' own negations, so a false indicator narrows only when the one
 * conjunct left open is {@link Negatable}.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class AndConstraint extends NaryConstraint implements Propagatable, Negatable {
    @Getter @NonNull private final Set<Constraint> conjuncts;
    /** Each {@link Negatable} conjunct's {@link Propagatable} negation, built with this constraint. */
    @EqualsAndHashCode.Exclude Map<Constraint, Propagatable> conjunctNegations;

    public static AndConstraint of(@NonNull Set<Constraint> conjuncts) {
        Set<Variable<?>> vars = conjuncts.stream()
                .flatMap(c -> c.getVariables().stream())
                .collect(Collectors.toSet());
        return AndConstraint.builder().variables(vars).conjuncts(Collections.unmodifiableSet(new LinkedHashSet<>(conjuncts))).build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Valuation a) {
        return conjuncts.stream().allMatch(c -> c.isSatisfiedBy(a));
    }

    @Override
    public String getRelation() {
        return conjuncts.stream().map(Constraint::getRelation).sorted()
                .collect(Collectors.joining(" AND ", "(", ")"));
    }

    /** {@code NOT} this conjunction, as a {@link NotAndConstraint}. */
    @Override
    public NotAndConstraint negation() {
        return NotAndConstraint.of(this);
    }

    /**
     * True only when every conjunct {@linkplain #isEntailed is entailed}. {@link
     * ReifiedConstraint#propagate} asks a {@link Propagatable} body this to force its indicator
     * {@code true} early.
     */
    @Override
    public boolean isNecessarilySatisfied(@NonNull Map<Variable<?>, Domain<?>> domains) {
        return conjuncts.stream().allMatch(c -> isEntailed(c, domains));
    }

    /**
     * Whether {@code conjunct}, one of {@link #conjuncts}, holds for every assignment {@code domains}
     * allow: its own {@link Propagatable#isNecessarilySatisfied} says so, or its {@link Negatable}
     * negation is infeasible, or every one of its variables is a single value that satisfies it.
     */
    boolean isEntailed(@NonNull Constraint conjunct, @NonNull Map<Variable<?>, Domain<?>> domains) {
        if (conjunct instanceof Propagatable p && p.isNecessarilySatisfied(domains)) return true;
        Propagatable negation = negationOf(conjunct);
        if (negation != null && negation.isNecessarilyViolated(domains)) return true;
        Map<Variable<?>, Object> singletons = Propagatable.allSingletonReason(conjunct.getVariables(), domains);
        return singletons.size() == conjunct.getVariables().size() && conjunct.isSatisfiedBy(Valuation.of(singletons));
    }

    /** {@code conjunct}'s {@link Negatable#negation()} when it is {@link Propagatable}, else {@code null}. */
    @Nullable Propagatable negationOf(@NonNull Constraint conjunct) {
        return conjunctNegations().get(conjunct);
    }

    private Map<Constraint, Propagatable> conjunctNegations() {
        return conjunctNegations;
    }

    /** Derives {@link #conjunctNegations} from this constraint's own fields, when it is built. */
    private Map<Constraint, Propagatable> buildConjunctNegations() {
        Map<Constraint, Propagatable> negations = new HashMap<>();
        for (Constraint conjunct : conjuncts) {
            if (conjunct instanceof Negatable negatable && negatable.negation() instanceof Propagatable negation) {
                negations.put(conjunct, negation);
            }
        }
        return Map.copyOf(negations);
    }

    /**
     * Outcome of running every {@link Propagatable} conjunct's own {@link Propagatable#propagate} to
     * a shared fixpoint — one conjunct narrowing a variable can unlock further narrowing in a sibling
     * conjunct over the same variable, so a single left-to-right pass isn't enough. Shared by {@link
     * #propagate} (only needs {@link #diff}/{@link #infeasible}) and {@link #explainInfeasible}
     * (additionally needs {@link #failingConjunct}/{@link #domainsAtFailure} to ask the conjunct that
     * actually failed for its own reason), mirroring the shared-outcome pattern {@link
     * InverseConstraint} already uses for its own two-pass propagation.
     * <p>
     * Both {@link #diff} and {@link #domainsAtFailure} carry only the narrowings made during the
     * fixpoint, the latter as a {@link DomainOverlay} over the caller's own domains — the whole
     * problem's domains are never copied, on either path.
     */
    private record FixpointResult(boolean infeasible, Map<Variable<?>, Domain<?>> diff,
                                   @Nullable Propagatable failingConjunct,
                                   @Nullable Map<Variable<?>, Domain<?>> domainsAtFailure) {
        static FixpointResult feasible(Map<Variable<?>, Domain<?>> diff) {
            return new FixpointResult(false, diff, null, null);
        }

        static FixpointResult infeasible(Propagatable failingConjunct, Map<Variable<?>, Domain<?>> domainsAtFailure) {
            return new FixpointResult(true, Map.of(), failingConjunct, domainsAtFailure);
        }
    }

    private FixpointResult runFixpoint(Map<Variable<?>, Domain<?>> domains) {
        Map<Variable<?>, Domain<?>> narrowed = new HashMap<>();
        Map<Variable<?>, Domain<?>> current = DomainOverlay.of(domains, narrowed);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Constraint c : conjuncts) {
                if (!(c instanceof Propagatable p)) continue;
                Optional<Map<Variable<?>, Domain<?>>> result = p.propagate(current);
                if (result.isEmpty()) {
                    return FixpointResult.infeasible(p, DomainOverlay.of(domains, Map.copyOf(narrowed)));
                }
                for (var entry : result.get().entrySet()) {
                    if (!entry.getValue().equals(current.get(entry.getKey()))) {
                        narrowed.put(entry.getKey(), entry.getValue());
                        changed = true;
                    }
                }
            }
        }
        narrowed.entrySet().removeIf(entry -> entry.getValue().equals(domains.get(entry.getKey())));
        return FixpointResult.feasible(narrowed);
    }

    @Override
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        FixpointResult result = runFixpoint(domains);
        return result.infeasible() ? Optional.empty() : Optional.of(result.diff());
    }

    /**
     * Delegates to whichever conjunct's own {@link Propagatable#propagate} actually emptied a domain
     * during {@link #runFixpoint}'s replay, asking that conjunct for its own reason against the
     * domains it saw at that point. Falls back to {@link Propagatable#allSingletonReason} over this
     * constraint's own {@link #getVariables()} — mirroring {@link ReifiedConstraint}/{@link
     * ImplicationConstraint}'s identical fallback — when the failing conjunct doesn't override {@link
     * Propagatable#explainInfeasible} (default: unexplained).
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        FixpointResult result = runFixpoint(domains);
        if (!result.infeasible()) return Optional.empty();
        Optional<NogoodConstraint> reason = result.failingConjunct().explainInfeasible(result.domainsAtFailure());
        return reason.isPresent() ? reason
                : GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(getVariables(), domains));
    }

    /** {@inheritDoc} Its conjuncts are run to their shared fixpoint. */
    @Override
    public boolean isIdempotent() {
        return true;
    }

    /** Hides the derived fields' setters: {@link AndConstraintBuilderImpl#build} sets them. */
    public abstract static class AndConstraintBuilder<C extends AndConstraint, B extends AndConstraintBuilder<C, B>>
            extends NaryConstraint.NaryConstraintBuilder<C, B> {
        private B conjunctNegations(Map<Constraint, Propagatable> conjunctNegations) {
            this.conjunctNegations = conjunctNegations;
            return self();
        }
    }

    private static final class AndConstraintBuilderImpl
            extends AndConstraintBuilder<AndConstraint, AndConstraintBuilderImpl> {
        /** Builds a draft to read the normalised fields from, derives what they determine, then builds. */
        @Override
        public AndConstraint build() {
            AndConstraintBuilder<?, ?> builder = this;
            AndConstraint draft = new AndConstraint(this);
            builder.conjunctNegations(draft.buildConjunctNegations());
            return new AndConstraint(this);
        }
    }
}
