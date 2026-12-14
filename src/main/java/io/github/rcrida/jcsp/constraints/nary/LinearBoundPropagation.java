package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Bounds propagation for {@code Σ coefficients[i]*vars[i] <op> bound}, shared by {@link
 * LinearBoundConstraint} (real per-variable coefficients) and {@link SumBoundConstraint} — an
 * unweighted sum is exactly this with every coefficient fixed at {@code 1}, provably so: with
 * {@code coeffs[i] = 1}, {@code Math.floorDiv}/{@code Math.ceilDiv} by {@code 1} are the identity,
 * collapsing this class's {@code newMax}/{@code newMin} derivation to {@link SumBoundConstraint}'s
 * own direct {@code k - (totalMin - mins[i])} / {@code k - (totalMax - maxs[i])} formulas.
 * <p>
 * {@code propagateInt}'s {@code EQ} case additionally runs {@link
 * SubsetSumCoveragePropagation#computeSubsetSumCoverage} — real value-level GAC beyond this
 * class's own bounds-only pass — whenever {@link SubsetSumCoveragePropagation#eligible} judges the
 * achievable-sum range small enough; see that class's own Javadoc for why bounds consistency alone
 * is insufficient for {@code EQ} over gapped discrete domains.
 */
final class LinearBoundPropagation {
    private static final Set<Operator> BOUNDS_OPERATORS = EnumSet.of(Operator.EQ, Operator.LEQ, Operator.GEQ);
    /** Orders numbers as {@code int}s, as the bounds derivation below reads them. */
    private static final Comparator<Number> BY_INT_VALUE = Comparator.comparingInt(Number::intValue);

    /**
     * The fewest terms a constraint keeps a {@link LinearBoundState} for: provisional, from too few
     * sizes to place the crossover. See ADR-0085.
     */
    static final int MIN_STATEFUL_TERMS = 8;

    private LinearBoundPropagation() {}

    /**
     * A constraint's variables in scope order with their integer coefficients and variable indices at
     * the same positions: fixed for the constraint's life, so built once rather than on every {@link
     * #propagateInt}. None is ever written after construction.
     */
    record IntTerms<N extends Number>(List<Variable<N>> vars, int[] coeffs, int[] indices) {
        IntTerms {
            assert coeffs.length == vars.size() : "a coefficient per variable";
            assert ascending(indices) : "variables in ascending index order, as a scope is";
        }

        /** {@code vars}, which must be in ascending {@link Variable#getIndex()} order, as a scope is. */
        IntTerms(List<Variable<N>> vars, int[] coeffs) {
            this(vars, coeffs, vars.stream().mapToInt(Variable::getIndex).toArray());
        }

        private static boolean ascending(int[] indices) {
            for (int i = 1; i < indices.length; i++) {
                if (indices[i - 1] >= indices[i]) return false;
            }
            return true;
        }

        /** {@code variable}'s position, found by its index. */
        int position(Variable<?> variable) {
            return Arrays.binarySearch(indices, variable.getIndex());
        }
    }

    /**
     * Whether {@code operator} propagates from a {@link LinearBoundState}: those the bounds
     * derivation serves. A disequality reads its scope only to find the last open term.
     */
    static boolean propagatesFromState(Operator operator) {
        return BOUNDS_OPERATORS.contains(operator);
    }

    /**
     * The {@linkplain DomainEvent events} on a term with {@code coefficient} that can let a sum under
     * {@code operator} prune. An inequality reads only the side of each term that bounds the sum's
     * least (or greatest) total, so only that side moving can tighten another term; a disequality acts
     * once every term but one is fixed. Equality reads values for its coverage pass, so any change.
     */
    static int wakeEvents(Operator operator, double coefficient) {
        return switch (operator) {
            case EQ -> DomainEvent.ANY;
            case NEQ -> DomainEvent.INSTANTIATE;
            case LEQ, LT -> coefficient > 0 ? DomainEvent.MIN : coefficient < 0 ? DomainEvent.MAX : 0;
            case GEQ, GT -> coefficient > 0 ? DomainEvent.MAX : coefficient < 0 ? DomainEvent.MIN : 0;
        };
    }

    /** Whether {@link #propagateInt} does anything for {@code operator}. */
    static boolean propagatesInt(Operator operator) {
        return BOUNDS_OPERATORS.contains(operator) || operator == Operator.NEQ;
    }

    /**
     * Whether {@link #propagateDouble} does anything for {@code operator}. {@code NEQ} is not among
     * them: that pass derives bounds, which for a disequality it would wrongly treat as equality.
     */
    static boolean propagatesDouble(Operator operator) {
        return BOUNDS_OPERATORS.contains(operator);
    }

    /**
     * {@code Σ coefficients[i]*vars[i] ≠ bound} propagates only once a single term is left open:
     * the sum of the fixed terms then leaves exactly one value for it that would reach the bound,
     * and that value is removed. With every term fixed the constraint is violated when the sum is
     * the bound. With two or more terms open nothing can be concluded, and bounds say nothing about
     * a disequality, so this is a separate pass from the bounds derivation below. A term with
     * coefficient {@code 0} never matters and is skipped whether or not it is fixed.
     */
    @SuppressWarnings("unchecked")
    private static <N extends Number> Optional<Map<Variable<?>, Domain<?>>> propagateNotEqual(
            List<Variable<N>> vars, int[] coeffs, int bound, Map<Variable<?>, Domain<?>> domains) {
        long fixed = 0;
        int open = -1;
        for (int i = 0; i < vars.size(); i++) {
            if (coeffs[i] == 0) continue;
            Domain<?> domain = domains.get(vars.get(i));
            if (domain.isSingleton()) {
                fixed += (long) coeffs[i] * ((Number) domain.singleValue().orElseThrow()).longValue();
            } else if (open >= 0) {
                return Optional.of(Map.of());
            } else {
                open = i;
            }
        }
        long remaining = bound - fixed;
        if (open < 0) {
            return remaining == 0 ? Optional.empty() : Optional.of(Map.of());
        }
        if (remaining % coeffs[open] != 0) {
            return Optional.of(Map.of());
        }
        long forbidden = remaining / coeffs[open];
        DiscreteDomain<N> domain = (DiscreteDomain<N>) domains.get(vars.get(open));
        DiscreteDomain.Builder<N> builder = null;
        for (N value : domain.toList()) {
            if (value.longValue() == forbidden) {
                builder = domain.toBuilder();
                builder.delete(value);
                break;
            }
        }
        return builder == null
                ? Optional.of(Map.of())
                : Optional.of(Map.of(vars.get(open), builder.build()));
    }

    static <N extends Number> Optional<Map<Variable<?>, Domain<?>>> propagateInt(
            IntTerms<N> terms, int bound, Operator operator, Map<Variable<?>, Domain<?>> domains) {
        if (operator == Operator.NEQ) {
            return propagateNotEqual(terms.vars(), terms.coeffs(), bound, domains);
        }
        return propagateFrom(terms, bound, operator, domains, initialState(terms, domains));
    }

    /** The state for {@code domains}, read from every term. */
    @SuppressWarnings("unchecked")
    static LinearBoundState initialState(IntTerms<?> terms, Map<Variable<?>, Domain<?>> domains) {
        int n = terms.vars().size();
        LinearBoundState state = new LinearBoundState(n);
        for (int i = 0; i < n; i++) {
            read(state, terms.coeffs()[i], i, (DiscreteDomain<? extends Number>) domains.get(terms.vars().get(i)));
            state.totalMin += state.minContribs[i];
            state.totalMax += state.maxContribs[i];
            state.maxSpan = Math.max(state.maxSpan, span(state, i));
            if (state.irregularTerms[i]) state.irregular++;
        }
        return state;
    }

    /** Brings {@code state} up to date with {@code variable}'s domain in {@code domains}. */
    @SuppressWarnings("unchecked")
    static void update(LinearBoundState state, IntTerms<?> terms, Variable<?> variable,
                       Map<Variable<?>, Domain<?>> domains) {
        int i = terms.position(variable);
        int oldMin = state.minContribs[i];
        int oldMax = state.maxContribs[i];
        boolean wasIrregular = state.irregularTerms[i];
        read(state, terms.coeffs()[i], i, (DiscreteDomain<? extends Number>) domains.get(variable));
        state.totalMin += state.minContribs[i] - (long) oldMin;
        state.totalMax += state.maxContribs[i] - (long) oldMax;
        state.maxSpan = Math.max(state.maxSpan, span(state, i));
        if (state.irregularTerms[i] != wasIrregular) state.irregular += wasIrregular ? -1 : 1;
    }

    /** Reads term {@code i}, with coefficient {@code coeff}, from {@code dom} into {@code state}. */
    private static void read(LinearBoundState state, int coeff, int i, DiscreteDomain<? extends Number> dom) {
        int domMin = intMin(dom);
        int domMax = intMax(dom);
        state.minContribs[i] = coeff >= 0 ? coeff * domMin : coeff * domMax;
        state.maxContribs[i] = coeff >= 0 ? coeff * domMax : coeff * domMin;
        state.irregularTerms[i] = Math.abs(coeff) != 1 || (long) domMax - domMin + 1 != dom.size();
    }

    private static long span(LinearBoundState state, int i) {
        return (long) state.maxContribs[i] - state.minContribs[i];
    }

    /**
     * {@link #propagateInt}, from a {@code state} that describes {@code domains}. A term's bounds
     * narrow only if its span exceeds the slack between the bound and the sum's least (or greatest)
     * total, so while {@link LinearBoundState#maxSpan} does not, no term is read at all; most calls
     * are like that.
     */
    @SuppressWarnings("unchecked")
    static <N extends Number> Optional<Map<Variable<?>, Domain<?>>> propagateFrom(
            IntTerms<N> terms, int bound, Operator operator, Map<Variable<?>, Domain<?>> domains,
            LinearBoundState state) {
        long totalMin = state.totalMin;
        long totalMax = state.totalMax;
        if ((operator == Operator.EQ  && (bound < totalMin || bound > totalMax)) ||
            (operator == Operator.LEQ && bound < totalMin) ||
            (operator == Operator.GEQ && bound > totalMax)) return Optional.empty();

        // How far each term's contribution may rise above its least, and fall below its greatest.
        long upSlack = operator != Operator.GEQ ? bound - totalMin : Long.MAX_VALUE;
        long downSlack = operator != Operator.LEQ ? totalMax - bound : Long.MAX_VALUE;
        long slack = Math.min(upSlack, downSlack);

        List<Variable<N>> vars = terms.vars();
        int[] coeffs = terms.coeffs();
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        if (state.maxSpan > slack) {
            long maxSpan = 0;
            for (int i = 0; i < vars.size(); i++) {
                long span = span(state, i);
                maxSpan = Math.max(maxSpan, span);
                if (span <= slack) continue;
                long restMin = totalMin - state.minContribs[i];
                long restMax = totalMax - state.maxContribs[i];

                long newMin, newMax;
                if (coeffs[i] > 0) {
                    newMax = (operator != Operator.GEQ) ? Math.floorDiv(bound - restMin, coeffs[i]) : Long.MAX_VALUE;
                    newMin = (operator != Operator.LEQ) ? Math.ceilDiv(bound - restMax, coeffs[i])  : Long.MIN_VALUE;
                } else {
                    newMin = (operator != Operator.GEQ) ? Math.ceilDiv(bound - restMin, coeffs[i])  : Long.MIN_VALUE;
                    newMax = (operator != Operator.LEQ) ? Math.floorDiv(bound - restMax, coeffs[i]) : Long.MAX_VALUE;
                }

                // A span over the slack puts a new bound strictly inside the domain's own, so a value goes.
                DiscreteDomain<N> dom = (DiscreteDomain<N>) domains.get(vars.get(i));
                DiscreteDomain<N> pruned = dom instanceof NumericDomain<?> numeric
                        ? (DiscreteDomain<N>) numeric.withBounds(newMin, newMax)
                        : deleteOutside(dom, newMin, newMax);
                if (pruned.isEmpty()) return Optional.empty();
                updated.put(vars.get(i), pruned);
            }
            state.maxSpan = maxSpan;
        }

        if (operator == Operator.EQ && SubsetSumCoveragePropagation.eligible(totalMin, totalMax)
                && !(updated.isEmpty() ? state.irregular == 0 : boundsAreGac(vars, coeffs, domains, updated))) {
            Optional<Map<Variable<?>, Domain<?>>> coverage = propagateSubsetSumCoverage(
                    vars, coeffs, bound, state.minContribs, state.maxContribs, domains, updated);
            if (coverage.isEmpty()) return Optional.empty();
            updated.putAll(coverage.get());
        }

        return Optional.of(updated);
    }

    /**
     * {@code dom}'s smallest value as an {@code int}: the bound a {@link NumericDomain} already holds,
     * else one pass over its values. Streaming them costs a pipeline per call, which on a propagator run
     * this often was a third of the time on a linear-heavy problem.
     */
    private static int intMin(DiscreteDomain<? extends Number> dom) {
        return dom instanceof NumericDomain<?> numeric
                ? numeric.getMin().intValue()
                : Collections.min(dom.asCollection(), BY_INT_VALUE).intValue();
    }

    /** As {@link #intMin}, for the largest value. */
    private static int intMax(DiscreteDomain<? extends Number> dom) {
        return dom instanceof NumericDomain<?> numeric
                ? numeric.getMax().intValue()
                : Collections.max(dom.asCollection(), BY_INT_VALUE).intValue();
    }

    /**
     * {@code dom} without its values outside {@code [min, max]}, deleted one at a time: for a discrete
     * domain that is not a {@link NumericDomain}, which {@link NumericDomain#withBounds} would narrow
     * without copying.
     */
    private static <N extends Number> DiscreteDomain<N> deleteOutside(DiscreteDomain<N> dom, long min, long max) {
        DiscreteDomain.Builder<N> builder = dom.toBuilder();
        for (N val : dom.toList()) {
            int v = val.intValue();
            if (v < min || v > max) builder.delete(val);
        }
        return builder.build();
    }

    /**
     * Whether the coverage pass could prune nothing the bounds pass will not: with every coefficient
     * {@code ±1} and every domain an unbroken run of integers, the rest of the sum takes every integer
     * between its bounds, so once the bounds settle every value between them has a support. Coverage
     * would box each domain into a set to learn that, which on wide domains was most of a scheduling
     * model's propagation time.
     */
    @SuppressWarnings("unchecked")
    private static <N extends Number> boolean boundsAreGac(List<Variable<N>> vars, int[] coeffs,
                                                           Map<Variable<?>, Domain<?>> domains,
                                                           Map<Variable<?>, Domain<?>> boundsNarrowed) {
        for (int i = 0; i < vars.size(); i++) {
            if (Math.abs(coeffs[i]) != 1) return false;
            Domain<?> narrowed = boundsNarrowed.get(vars.get(i));
            DiscreteDomain<N> dom = (DiscreteDomain<N>) (narrowed != null ? narrowed : domains.get(vars.get(i)));
            if ((long) intMax(dom) - intMin(dom) + 1 != dom.size()) return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static <N extends Number> Optional<Map<Variable<?>, Domain<?>>> propagateSubsetSumCoverage(
            List<Variable<N>> vars, int[] coeffs, int bound, int[] minContribs, int[] maxContribs,
            Map<Variable<?>, Domain<?>> domains, Map<Variable<?>, Domain<?>> boundsNarrowed) {
        int n = vars.size();
        List<int[]> values = new ArrayList<>(n);
        DiscreteDomain<N>[] doms = new DiscreteDomain[n];
        for (int i = 0; i < n; i++) {
            Domain<?> narrowed = boundsNarrowed.get(vars.get(i));
            DiscreteDomain<N> dom = (DiscreteDomain<N>) (narrowed != null ? narrowed : domains.get(vars.get(i)));
            doms[i] = dom;
            int[] ints = new int[dom.size()];
            int k = 0;
            for (N value : dom.asCollection()) ints[k++] = value.intValue();
            values.add(ints);
        }

        Optional<boolean[][]> kept =
                SubsetSumCoveragePropagation.computeSubsetSumCoverage(values, coeffs, minContribs, maxContribs, bound);
        if (kept.isEmpty()) return Optional.empty();

        // kept.get().get(i) is guaranteed non-empty here (SubsetSumCoveragePropagation itself
        // returns Optional.empty() the moment any term's retained set is empty), so narrowing a
        // domain down to it can never itself produce an empty domain -- same reasoning
        // ExtremumPropagation#propagateEqCoverage's own Javadoc documents for its narrowToValues
        // calls, and why no separate infeasibility check is needed in this loop.
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int i = 0; i < n; i++) {
            // The flags are parallel to values.get(i), collected from this domain in this same order;
            // none means the term keeps every value, so there is nothing to walk.
            boolean[] keep = kept.get()[i];
            if (keep == null) continue;
            // Flags at all mean at least one value goes.
            DiscreteDomain<N> dom = doms[i];
            DiscreteDomain.Builder<N> builder = dom.toBuilder();
            int k = 0;
            for (N val : dom.asCollection()) {
                if (!keep[k++]) builder.delete(val);
            }
            updated.put(vars.get(i), builder.build());
        }
        return Optional.of(updated);
    }

    static <N extends Number> Optional<Map<Variable<?>, Domain<?>>> propagateDouble(
            List<Variable<N>> vars, double[] coeffs, double bound, Operator operator,
            Map<Variable<?>, Domain<?>> domains) {
        int n = vars.size();
        double[] minContribs = new double[n];
        double[] maxContribs = new double[n];

        for (int i = 0; i < n; i++) {
            @SuppressWarnings("unchecked")
            Domain<N> dom = (Domain<N>) domains.get(vars.get(i));
            double domMin = NumericBounds.min(dom);
            double domMax = NumericBounds.max(dom);
            minContribs[i] = coeffs[i] >= 0 ? coeffs[i] * domMin : coeffs[i] * domMax;
            maxContribs[i] = coeffs[i] >= 0 ? coeffs[i] * domMax : coeffs[i] * domMin;
        }

        double totalMin = 0, totalMax = 0;
        for (int i = 0; i < n; i++) { totalMin += minContribs[i]; totalMax += maxContribs[i]; }

        if ((operator == Operator.EQ  && (bound < totalMin || bound > totalMax)) ||
            (operator == Operator.LEQ && bound < totalMin) ||
            (operator == Operator.GEQ && bound > totalMax)) return Optional.empty();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int i = 0; i < n; i++) {
            if (coeffs[i] == 0) continue;
            @SuppressWarnings("unchecked")
            Domain<N> dom = (Domain<N>) domains.get(vars.get(i));
            double restMin = totalMin - minContribs[i];
            double restMax = totalMax - maxContribs[i];

            double newMin, newMax;
            if (coeffs[i] > 0) {
                newMax = (operator != Operator.GEQ) ? (bound - restMin) / coeffs[i] : Double.POSITIVE_INFINITY;
                newMin = (operator != Operator.LEQ) ? (bound - restMax) / coeffs[i] : Double.NEGATIVE_INFINITY;
            } else {
                newMin = (operator != Operator.GEQ) ? (bound - restMin) / coeffs[i] : Double.NEGATIVE_INFINITY;
                newMax = (operator != Operator.LEQ) ? (bound - restMax) / coeffs[i] : Double.POSITIVE_INFINITY;
            }

            if (!NumericBounds.narrowInto(updated, vars.get(i), dom, newMin, newMax)) return Optional.empty();
        }
        return Optional.of(updated);
    }
}
