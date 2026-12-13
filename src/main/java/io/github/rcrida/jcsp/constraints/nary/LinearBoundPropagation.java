package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.ArrayList;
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

    private LinearBoundPropagation() {}

    /**
     * A constraint's variables in scope order with their integer coefficients at the same positions:
     * fixed for the constraint's life, so built once rather than on every {@link #propagateInt}.
     * Neither is ever written after construction.
     */
    record IntTerms<N extends Number>(List<Variable<N>> vars, int[] coeffs) {}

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
            List<Variable<N>> vars, int[] coeffs, int bound, Operator operator,
            Map<Variable<?>, Domain<?>> domains) {
        if (operator == Operator.NEQ) {
            return propagateNotEqual(vars, coeffs, bound, domains);
        }
        int n = vars.size();
        int[] minContribs = new int[n];
        int[] maxContribs = new int[n];
        int[] domMins = new int[n];
        int[] domMaxs = new int[n];
        @SuppressWarnings("unchecked")
        DiscreteDomain<N>[] doms = new DiscreteDomain[n];

        for (int i = 0; i < n; i++) {
            @SuppressWarnings("unchecked")
            DiscreteDomain<N> dom = (DiscreteDomain<N>) domains.get(vars.get(i));
            doms[i] = dom;
            int domMin = intMin(dom);
            int domMax = intMax(dom);
            domMins[i] = domMin;
            domMaxs[i] = domMax;
            minContribs[i] = coeffs[i] >= 0 ? coeffs[i] * domMin : coeffs[i] * domMax;
            maxContribs[i] = coeffs[i] >= 0 ? coeffs[i] * domMax : coeffs[i] * domMin;
        }

        int totalMin = 0, totalMax = 0;
        for (int i = 0; i < n; i++) { totalMin += minContribs[i]; totalMax += maxContribs[i]; }

        if ((operator == Operator.EQ  && (bound < totalMin || bound > totalMax)) ||
            (operator == Operator.LEQ && bound < totalMin) ||
            (operator == Operator.GEQ && bound > totalMax)) return Optional.empty();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int i = 0; i < n; i++) {
            if (coeffs[i] == 0) continue;
            DiscreteDomain<N> dom = doms[i];
            int restMin = totalMin - minContribs[i];
            int restMax = totalMax - maxContribs[i];

            int newMin, newMax;
            if (coeffs[i] > 0) {
                newMax = (operator != Operator.GEQ) ? floorDiv(bound - restMin, coeffs[i]) : Integer.MAX_VALUE;
                newMin = (operator != Operator.LEQ) ? ceilDiv(bound - restMax, coeffs[i])  : Integer.MIN_VALUE;
            } else {
                newMin = (operator != Operator.GEQ) ? ceilDiv(bound - restMin, coeffs[i])  : Integer.MIN_VALUE;
                newMax = (operator != Operator.LEQ) ? floorDiv(bound - restMax, coeffs[i]) : Integer.MAX_VALUE;
            }

            // Nothing lies outside the new bounds if they already contain the domain's own, which is most
            // calls; skipping the scan below then saves boxing the whole domain into a list for no change.
            if (newMin <= domMins[i] && newMax >= domMaxs[i]) continue;

            // Past that guard the domain's own min or max is outside the new bounds, so at least one value goes.
            DiscreteDomain<N> pruned = dom instanceof NumericDomain<?> numeric
                    ? (DiscreteDomain<N>) numeric.withBounds(newMin, newMax)
                    : deleteOutside(dom, newMin, newMax);
            if (pruned.isEmpty()) return Optional.empty();
            updated.put(vars.get(i), pruned);
        }

        if (operator == Operator.EQ && SubsetSumCoveragePropagation.eligible(totalMin, totalMax)
                && !boundsAreGac(vars, coeffs, domains, updated)) {
            Optional<Map<Variable<?>, Domain<?>>> coverage =
                    propagateSubsetSumCoverage(vars, coeffs, bound, minContribs, maxContribs, domains, updated);
            if (coverage.isEmpty()) return Optional.empty();
            updated.putAll(coverage.get());
        }

        return Optional.of(updated);
    }

    /**
     * {@link Math#floorDiv(int, int)}, without dividing by a coefficient of {@code ±1}, as nearly
     * every one is; the same results, {@code Integer.MIN_VALUE / -1}'s overflow included.
     */
    private static int floorDiv(int x, int coefficient) {
        return coefficient == 1 ? x : coefficient == -1 ? -x : Math.floorDiv(x, coefficient);
    }

    /** As {@link #floorDiv}, for {@link Math#ceilDiv(int, int)}. */
    private static int ceilDiv(int x, int coefficient) {
        return coefficient == 1 ? x : coefficient == -1 ? -x : Math.ceilDiv(x, coefficient);
    }

    /**
     * {@code dom}'s smallest value as an {@code int}: the bound a {@link NumericDomain} already holds,
     * else one pass over its values. Streaming them costs a pipeline per call, which on a propagator run
     * this often was a third of the time on a linear-heavy problem.
     */
    private static <N extends Number> int intMin(DiscreteDomain<N> dom) {
        return dom instanceof NumericDomain<N> numeric
                ? numeric.getMin().intValue()
                : Collections.min(dom.asCollection(), BY_INT_VALUE).intValue();
    }

    /** As {@link #intMin}, for the largest value. */
    private static <N extends Number> int intMax(DiscreteDomain<N> dom) {
        return dom instanceof NumericDomain<N> numeric
                ? numeric.getMax().intValue()
                : Collections.max(dom.asCollection(), BY_INT_VALUE).intValue();
    }

    /**
     * {@code dom} without its values outside {@code [min, max]}, deleted one at a time: for a discrete
     * domain that is not a {@link NumericDomain}, which {@link NumericDomain#withBounds} would narrow
     * without copying.
     */
    private static <N extends Number> DiscreteDomain<N> deleteOutside(DiscreteDomain<N> dom, int min, int max) {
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
