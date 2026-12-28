package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Shared bounds propagation for {@code max(vars) op bound} ({@link MaxConstraint}) and
 * {@code min(vars) op bound} ({@link MinConstraint}) — mirror-image constraints ({@code
 * min(x) = -max(-x)}) reduced to one implementation of the "maximize" case, {@link #narrowMax}.
 * {@link MinConstraint} calls it by transforming its own real per-variable {@code [min,max]}
 * bounds into this maximize coordinate space first — negated and swapped, {@code [-max,-min]} —
 * with {@link #flip} applied to its operator and the bound negated ({@code x >= k <=> -x <= -k}),
 * then un-transforms the narrowed result bounds back ({@code realMin = -extremumMax}, {@code
 * realMax = -extremumMin}) before calling {@link io.github.rcrida.jcsp.constraints.NumericBounds#narrow}
 * against its own real, never-negated {@link Domain} objects — the transform is pure {@code
 * double} arithmetic on bounds, it never touches a domain directly.
 */
final class ExtremumPropagation {
    private ExtremumPropagation() {}

    /** {@code x <op> k <=> -x <flip(op)> -k}: negating both sides of an inequality flips its direction. */
    static Operator flip(Operator operator) {
        return switch (operator) {
            case LEQ -> Operator.GEQ;
            case GEQ -> Operator.LEQ;
            case LT -> Operator.GT;
            case GT -> Operator.LT;
            default -> operator; // EQ, NEQ: unaffected by negation
        };
    }

    /**
     * Bounds narrowing for {@code max(vars) op bound}, phrased purely over per-variable {@code
     * double} bounds (not {@link Domain} objects) so {@link MinConstraint} can reuse it via the
     * coordinate transform described in this class's own Javadoc.
     * <p>
     * Upper-bound pass ({@code EQ}/{@code LEQ}/{@code LT}): clips every variable's upper bound
     * down to {@code k}, sound because the class-level feasibility check ({@code globalMin <= k})
     * guarantees each variable's own {@code mins[i]} — a real, currently-present value — already
     * satisfies the target range, so this pass can never itself produce an empty result. Lower-bound
     * pass ({@code EQ}/{@code GEQ}/{@code GT}): when exactly one variable can still reach {@code
     * k}, raises its lower bound up to {@code k} — unlike the upper pass, {@code k} itself isn't
     * guaranteed to be a real present value of a gapped discrete domain, so the caller must check
     * whether narrowing to the returned bounds actually empties that variable's domain.
     *
     * @return {@link Optional#empty()} if infeasible, otherwise the narrowed {@code [min,max]}
     *         pair for every variable (unchanged from the input for one this call didn't narrow)
     */
    static Optional<double[][]> narrowMax(double[] mins, double[] maxs, double k, Operator operator) {
        int n = mins.length;
        double[] newMins = mins.clone();
        double[] newMaxs = maxs.clone();

        boolean upperPassApplies = operator == Operator.EQ || operator == Operator.LEQ || operator == Operator.LT;
        boolean lowerPassApplies = operator == Operator.EQ || operator == Operator.GEQ || operator == Operator.GT;

        if (upperPassApplies) {
            double globalMin = Double.NEGATIVE_INFINITY;
            for (double m : newMins) globalMin = Math.max(globalMin, m);
            boolean strict = operator == Operator.LT;
            if (strict ? globalMin >= k : globalMin > k) return Optional.empty();

            for (int i = 0; i < n; i++) {
                if (newMaxs[i] > k) newMaxs[i] = k;
            }
        }

        if (lowerPassApplies) {
            double globalMax = Double.NEGATIVE_INFINITY;
            for (double m : newMaxs) globalMax = Math.max(globalMax, m);
            boolean strict = operator == Operator.GT;
            if (strict ? globalMax <= k : globalMax < k) return Optional.empty();

            int reachCount = 0, reachIdx = -1;
            for (int i = 0; i < n; i++) {
                if (strict ? newMaxs[i] > k : newMaxs[i] >= k) {
                    reachCount++;
                    reachIdx = i;
                }
            }
            if (reachCount == 1 && newMins[reachIdx] < k) {
                newMins[reachIdx] = k;
            }
        }

        return Optional.of(new double[][]{newMins, newMaxs});
    }

    /** {@code max(vars) op target}'s narrowed bounds: every maxed variable, plus target itself. */
    record TargetNarrowResult(double[] mins, double[] maxs, double targetLo, double targetHi) {}

    /**
     * Bounds narrowing for {@code max(vars) op target}, target itself a variable rather than a
     * fixed bound — the "maximize" direction directly; {@link MinVariableConstraint} reuses this
     * via the same coordinate transform {@link #narrowMax} documents (negate+swap each variable's
     * bounds and {@code target}'s own bounds, flip the operator, then un-transform the result).
     * <p>
     * Deliberately narrows the maxed variables against {@code tLo}/{@code tHi} as given — not the
     * freshly-computed {@code newTLo}/{@code newTHi} — since each of {@code propagate}'s steps is
     * independently sound from the domains this call started with regardless of the others; the
     * surrounding fixpoint loop calls this again until nothing changes, so using {@code target}'s
     * bounds before this call's own target-narrowing step only costs a little tightness within a
     * single call, not soundness.
     *
     * @return {@link Optional#empty()} if infeasible, otherwise the narrowed bounds for every
     *         maxed variable and for {@code target} itself
     */
    static Optional<TargetNarrowResult> narrowMaxAgainstTarget(double[] mins, double[] maxs,
                                                                 double tLo, double tHi, Operator operator) {
        int n = mins.length;
        double[] newMins = mins.clone();
        double[] newMaxs = maxs.clone();
        boolean leqLike = operator == Operator.EQ || operator == Operator.LEQ;
        boolean geqLike = operator == Operator.EQ || operator == Operator.GEQ;

        double mLo = Double.NEGATIVE_INFINITY, mHi = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            mLo = Math.max(mLo, newMins[i]);
            mHi = Math.max(mHi, newMaxs[i]);
        }

        if (leqLike && mLo > tHi) return Optional.empty();
        if (geqLike && mHi < tLo) return Optional.empty();

        double newTLo = leqLike ? Math.max(tLo, mLo) : tLo;
        double newTHi = geqLike ? Math.min(tHi, mHi) : tHi;

        if (leqLike) {
            for (int i = 0; i < n; i++) {
                if (newMaxs[i] > tHi) newMaxs[i] = tHi;
            }
        }

        if (geqLike) {
            int reachCount = 0, reachIdx = -1;
            for (int i = 0; i < n; i++) {
                if (newMaxs[i] >= tLo) {
                    reachCount++;
                    reachIdx = i;
                }
            }
            if (reachCount == 1 && newMins[reachIdx] < tLo) {
                newMins[reachIdx] = tLo;
            }
        }

        return Optional.of(new TargetNarrowResult(newMins, newMaxs, newTLo, newTHi));
    }

    /**
     * Shared {@code explainInfeasible} for both directions, taking the two independent, always-sound
     * explanations {@link MaxConstraint}/{@link MinConstraint} each try: a <em>single-culprit</em>
     * singleton variable already past {@code k} in the direction {@code greaterThan} checks (found
     * as soon as one is seen), or the fully <em>collective</em> reason ({@link
     * Propagatable#allSingletonReason}) when every variable is singleton. Neither replicates {@code
     * propagate}'s own internal branch order — each is checked directly against the current domains
     * and is valid regardless of which branch actually detected the conflict.
     */
    @SuppressWarnings("unchecked")
    static <N extends Number> Optional<NogoodConstraint> explainInfeasible(
            Collection<? extends Variable<?>> variables, Map<Variable<?>, Domain<?>> domains,
            double k, boolean strict, boolean greaterThan,
            boolean singleCulpritPassApplies, boolean collectivePassApplies) {
        if (singleCulpritPassApplies) {
            for (Variable<?> var : variables) {
                Domain<N> dom = (Domain<N>) domains.get(var);
                if (!dom.isSingleton()) continue;
                N value = dom.singleValue().orElseThrow();
                double v = value.doubleValue();
                boolean violates = greaterThan ? (strict ? v >= k : v > k) : (strict ? v <= k : v < k);
                if (violates) {
                    Map<Variable<?>, Object> reason = new HashMap<>();
                    reason.put(var, value);
                    return GroundNogoodConstraint.fromReason(reason);
                }
            }
        }

        if (collectivePassApplies) {
            Map<Variable<?>, Object> reason = Propagatable.allSingletonReason(variables, domains);
            if (!reason.isEmpty()) return GroundNogoodConstraint.fromReason(reason);
        }

        return Optional.empty();
    }

    /**
     * Whether {@code max(vars) == target}/{@code min(vars) == target} qualifies for {@link
     * #propagateEqCoverage}'s value-level coverage reasoning rather than the bounds-only {@code EQ}
     * pass in {@link #narrowMaxAgainstTarget}: {@code operator} must be {@link Operator#EQ}, and
     * every one of {@code vars} plus {@code target} must have a {@link DiscreteDomain} (no
     * continuous {@link io.github.rcrida.jcsp.domains.BoundedDomain} variable involved). It must
     * also have a gap somewhere: when every domain is a contiguous run of integers, the bounds pass
     * already reaches the same fixpoint, without enumerating any domain. Shared by
     * {@link MaxVariableConstraint#propagate} and {@link MinVariableConstraint#propagate} so the
     * eligibility rule can't drift between the two mirror-image constraints. Takes the domains the
     * caller has already fetched, which its bounds pass reads again.
     */
    static boolean eqCoverageEligible(Operator operator, Domain<?>[] varDomains, Domain<?> targetDomain) {
        if (operator != Operator.EQ || !(targetDomain instanceof DiscreteDomain<?>)) return false;
        boolean contiguous = isContiguousIntegers(targetDomain);
        for (Domain<?> domain : varDomains) {
            if (!(domain instanceof DiscreteDomain<?>)) return false;
            if (contiguous) contiguous = isContiguousIntegers(domain);
        }
        return !contiguous;
    }

    /** Whether {@code domain} holds integer values only, with none missing between its bounds. */
    private static boolean isContiguousIntegers(Domain<?> domain) {
        DiscreteDomain<?> discrete = (DiscreteDomain<?>) domain;
        Object first = domain instanceof NumericDomain<?> numeric ? numeric.getMin() : discrete.stream().findFirst().orElse(null);
        if (!(first instanceof Integer)) return false;
        @SuppressWarnings("unchecked") Domain<? extends Number> numeric = (Domain<? extends Number>) domain;
        return discrete.size() == NumericBounds.max(numeric) - NumericBounds.min(numeric) + 1;
    }

    /** Value-level result of {@link #narrowMaxEqCoverage}: whether each of target's values and
     * each maxed variable's values is kept (parallel to the input arrays), as opposed to
     * {@link TargetNarrowResult}'s bounds-only {@code [min,max]} pair. */
    record CoverageResult(boolean[] targetKept, List<boolean[]> varsKept) {}

    /**
     * Full generalized-arc-consistency narrowing for {@code max(vars) == target} over discrete
     * domains — strictly stronger than {@link #narrowMaxAgainstTarget}'s bounds-only {@code EQ}
     * pass, which only reasons about each domain's numeric {@code [min,max]} and can leave an
     * "achievable by bound but not literally present anywhere" gap value sitting in target's
     * domain, or an analogous gap in the sole variable capable of covering target's current
     * maximum. {@link #narrowMaxAgainstTarget}'s {@code LEQ}/{@code GEQ} passes need no such
     * treatment — an inequality only needs <em>some</em> achievable bound to exist, never an exact
     * value match, so ordinary bounds consistency already is generalized arc consistency for those
     * two operators (a value only needs to be {@code <=} or {@code >=} some other variable's own
     * real {@code min}/{@code max}, which is itself always a literal present value — no coverage
     * gap is possible). Only {@code EQ} needs this: it demands some variable's value be <em>exactly
     * equal</em> to target's, which a plain bound can silently overstate when domains have holes.
     * <p>
     * A target value {@code t} is consistent iff {@code t >= mLo} (every variable can drop to its
     * own minimum, all {@code <= t}) and {@code t} is literally present in some maxed variable's
     * domain — the "coverage" condition an inequality never needs. The achievable target set
     * {@code TSet} is exactly the set of target values meeting both; infeasible iff it's empty
     * (which alone subsumes both of {@link #narrowMaxAgainstTarget}'s separate {@code mLo > tHi}
     * / {@code mHi < tLo} checks — either one forces every candidate {@code t} to fail one of the
     * two conditions above).
     * <p>
     * A maxed variable's own value {@code v} is consistent iff {@code v} itself is in {@code TSet}
     * (v can be the determining maximum directly, target set to {@code v}) or some <em>other</em>
     * variable can independently cover a {@code TSet} value strictly greater than {@code v} (that
     * other variable becomes the determining maximum instead, {@code v} rides along underneath
     * it, unconstrained beyond that). Every variable can use {@code max(TSet)} for that "other
     * coverer" role except the sole variable that exclusively covers {@code max(TSet)} itself (if
     * such a variable exists) — excluding its own contribution, that one variable's own threshold
     * is instead the largest {@code TSet} value some other variable can still reach (possibly
     * none, i.e. {@link Double#NEGATIVE_INFINITY}, leaving only the direct {@code v ∈ TSet} case
     * for it).
     *
     * @param varValues    each maxed variable's own currently-present values (real domain
     *                     elements), in the order the caller wants {@code varsKept} back in
     * @param targetValues target's own currently-present values
     * <p>
     * Every value is located once in a sorted copy of {@code targetValues}, by a merge when its
     * variable's values ascend or descend (as a domain's usually do, before or after negation) and
     * by binary search otherwise, so which variables cover each target value is counted in one
     * pass over the variables' values.
     *
     * @return empty if infeasible ({@code TSet} is empty), otherwise whether each value of target
     *         and of every maxed variable is kept, parallel to the arguments
     */
    static Optional<CoverageResult> narrowMaxEqCoverage(List<double[]> varValues, double[] targetValues) {
        int n = varValues.size();
        double[] sorted = sortedCopy(targetValues);
        int[] coverers = new int[sorted.length];
        int[] lastCoverer = new int[sorted.length];
        int[][] positions = new int[n][];
        double mLo = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            double[] values = varValues.get(i);
            int[] at = positionsIn(sorted, values);
            positions[i] = at;
            double localMin = Double.POSITIVE_INFINITY;
            for (int k = 0; k < values.length; k++) {
                if (at[k] >= 0) {
                    coverers[at[k]]++;
                    lastCoverer[at[k]] = i;
                }
                if (values[k] < localMin) localMin = values[k];
            }
            if (localMin > mLo) mLo = localMin;
        }

        boolean[] inTSet = new boolean[sorted.length];
        int t1 = -1;
        for (int s = 0; s < sorted.length; s++) {
            if (sorted[s] >= mLo && coverers[s] > 0) {
                inTSet[s] = true;
                t1 = s;
            }
        }
        if (t1 < 0) return Optional.empty();

        int soleIndex = coverers[t1] == 1 ? lastCoverer[t1] : -1;
        double soleThreshold = Double.NEGATIVE_INFINITY;
        if (soleIndex != -1) {
            boolean[] soleCovers = new boolean[sorted.length];
            for (int s : positions[soleIndex]) {
                if (s >= 0) soleCovers[s] = true;
            }
            for (int s = 0; s < sorted.length; s++) {
                if (inTSet[s] && coverers[s] > (soleCovers[s] ? 1 : 0)) soleThreshold = sorted[s];
            }
        }

        List<boolean[]> varsKept = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double threshold = (i == soleIndex) ? soleThreshold : sorted[t1];
            double[] values = varValues.get(i);
            int[] at = positions[i];
            boolean[] kept = new boolean[values.length];
            for (int k = 0; k < values.length; k++) {
                kept[k] = values[k] <= threshold || (at[k] >= 0 && inTSet[at[k]]);
            }
            varsKept.add(kept);
        }
        int[] targetAt = positionsIn(sorted, targetValues);
        boolean[] targetKept = new boolean[targetValues.length];
        for (int k = 0; k < targetValues.length; k++) targetKept[k] = inTSet[targetAt[k]];
        return Optional.of(new CoverageResult(targetKept, varsKept));
    }

    /** {@code values} in ascending order: itself if it already ascends, else a sorted copy. */
    private static double[] sortedCopy(double[] values) {
        if (order(values) > 0) return values;
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        return sorted;
    }

    /** {@code 1} if {@code values} strictly ascend, {@code -1} if they strictly descend, else {@code 0}. */
    private static int order(double[] values) {
        boolean ascending = true;
        boolean descending = true;
        for (int k = 1; k < values.length && (ascending || descending); k++) {
            ascending &= values[k - 1] < values[k];
            descending &= values[k - 1] > values[k];
        }
        return ascending ? 1 : descending ? -1 : 0;
    }

    /** Where each of {@code values} is in {@code sorted}, ascending and distinct, or {@code -1} where it is absent. */
    private static int[] positionsIn(double[] sorted, double[] values) {
        int[] at = new int[values.length];
        int order = order(values);
        if (order > 0) {
            int s = 0;
            for (int k = 0; k < values.length; k++) {
                while (s < sorted.length && sorted[s] < values[k]) s++;
                at[k] = s < sorted.length && sorted[s] == values[k] ? s : -1;
            }
        } else if (order < 0) {
            int s = sorted.length - 1;
            for (int k = 0; k < values.length; k++) {
                while (s >= 0 && sorted[s] > values[k]) s--;
                at[k] = s >= 0 && sorted[s] == values[k] ? s : -1;
            }
        } else {
            for (int k = 0; k < values.length; k++) {
                int s = Arrays.binarySearch(sorted, values[k]);
                at[k] = s >= 0 ? s : -1;
            }
        }
        return at;
    }

    /**
     * End-to-end {@link #narrowMaxEqCoverage} narrowing directly against real {@link Domain}
     * objects: reads each domain's values as {@code double}s, runs the coverage computation, and
     * narrows every changed domain via {@link #narrowToKept}. {@code negate=true} runs it for
     * {@code min(vars) == target} instead ({@link MinVariableConstraint}), via the same
     * {@code min(x) = -max(-x)} transform {@link #narrowMax} documents — except here the whole
     * value <em>sets</em> are negated up front (not just bounds), since the coverage check needs
     * literal value membership; the result marks values by position, so the domains are narrowed
     * by their own values and nothing is un-negated.
     * <p>
     * Unlike {@link #narrowMax}/{@link #narrowMaxAgainstTarget}, neither {@link #narrowToKept}
     * call here can ever produce an empty domain: {@link CoverageResult#targetKept} is by
     * construction a subset of target's own already-current values (never empty once {@link
     * #narrowMaxEqCoverage} itself returns non-empty), and every maxed variable's kept set always
     * retains at least its own current minimum (which is {@code <= mLo <= t1}, the "generic"
     * threshold every non-sole-coverer variable narrows against) or, for the one sole-coverer
     * variable, at least {@code t1} itself (which that variable covers by definition of being the
     * sole coverer, and which is always in {@link CoverageResult#targetKept}) — so there's no
     * separate infeasibility check to make here beyond {@link #narrowMaxEqCoverage}'s own.
     *
     * @param doms         {@code vars}' domains, in their order
     * @param targetDomain {@code target}'s domain
     * @return empty if infeasible, otherwise the map of variables (from {@code vars} and/or
     *         {@code target}) whose domains were narrowed
     */
    static <N extends Number> Optional<Map<Variable<?>, Domain<?>>> propagateEqCoverage(
            List<Variable<N>> vars, Domain<N>[] doms, Variable<N> target, Domain<N> targetDomain, boolean negate) {
        double sign = negate ? -1.0 : 1.0;
        List<double[]> varValues = new ArrayList<>(doms.length);
        for (Domain<N> domain : doms) varValues.add(signed(domain, sign));

        Optional<CoverageResult> narrowed = narrowMaxEqCoverage(varValues, signed(targetDomain, sign));
        if (narrowed.isEmpty()) return Optional.empty();
        CoverageResult result = narrowed.get();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        narrowToKept(targetDomain, result.targetKept()).ifPresent(d -> updated.put(target, d));
        for (int i = 0; i < doms.length; i++) {
            Variable<N> var = vars.get(i);
            narrowToKept(doms[i], result.varsKept().get(i)).ifPresent(d -> updated.put(var, d));
        }
        return Optional.of(updated);
    }

    /**
     * {@code domain}'s values in {@link DiscreteDomain#asCollection}'s order, each times {@code sign},
     * with {@code -0.0} made {@code 0.0}; read without boxing from a {@link NumericDiscreteDomain}.
     */
    private static double[] signed(Domain<?> domain, double sign) {
        double[] values;
        if (domain instanceof NumericDiscreteDomain<?> numeric) {
            values = numeric.doubleValues();
        } else {
            Object[] objects = ((DiscreteDomain<?>) domain).asCollection().toArray();
            values = new double[objects.length];
            for (int k = 0; k < objects.length; k++) values[k] = ((Number) objects[k]).doubleValue();
        }
        for (int k = 0; k < values.length; k++) values[k] = sign * values[k] + 0.0;
        return values;
    }

    /**
     * {@code domain} without each value, in {@link DiscreteDomain#asCollection}'s order, whose
     * {@code kept} entry is false, mirroring {@link NumericBounds#narrow}'s discrete branch but
     * against an explicit retained value set rather than an interval -- {@link
     * #narrowMaxEqCoverage}'s pruning isn't expressible as a single {@code [min,max]} range. The
     * values are read only when one goes.
     *
     * @return {@link Optional#empty()} if the domain is unchanged, otherwise the narrowed domain
     */
    @SuppressWarnings("unchecked")
    private static Optional<Domain<?>> narrowToKept(Domain<?> domain, boolean[] kept) {
        int first = 0;
        while (first < kept.length && kept[first]) first++;
        if (first == kept.length) return Optional.empty();
        DiscreteDomain<Object> discrete = (DiscreteDomain<Object>) domain;
        Object[] values = discrete.asCollection().toArray();
        DiscreteDomain.Builder<Object> builder = discrete.toBuilder();
        for (int k = first; k < values.length; k++) {
            if (!kept[k]) builder.delete(values[k]);
        }
        return Optional.of(builder.build());
    }
}
