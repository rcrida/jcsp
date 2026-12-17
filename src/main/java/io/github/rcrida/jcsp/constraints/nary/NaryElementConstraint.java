package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An n-ary constraint implementing array element access over a list of variables:
 * {@code result = vars[index]}, where both {@link #index} and {@link #result} are variables
 * and {@link #vars} is a list of CSP variables (not fixed values).
 * <p>
 * The {@link #index} variable is 1-based. Out-of-bounds indices are treated as a constraint
 * violation. For partial assignments the constraint is optimistically satisfied — only evaluated
 * once {@link #index}, {@link #result}, and {@code vars[index-1]} are all assigned.
 * <p>
 * Propagation performs three passes over discrete domains:
 * <ol>
 *   <li>Prune {@link #index}: remove value {@code i} if {@code vars[i-1].domain ∩ result.domain = ∅},
 *       or if {@code i} is out of bounds.</li>
 *   <li>Prune {@link #result}: intersect with the union of {@code vars[i-1].domain} for all live
 *       index values {@code i}.</li>
 *   <li>Prune {@code vars[i-1]}: when {@code index.domain} is a singleton {@code {i}}, intersect
 *       {@code vars[i-1].domain} with {@code result.domain}.</li>
 * </ol>
 * Returns {@link Optional#empty()} on infeasibility. Non-discrete (bounded) domains are left
 * unchanged (propagation is a no-op).
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class NaryElementConstraint<T> extends NaryConstraint implements Propagatable {
    @NonNull private final Variable<Integer> index;
    @NonNull private final Variable<T> result;
    @NonNull private final List<Variable<T>> vars;

    public static <T> NaryElementConstraint<T> of(@NonNull Variable<Integer> index,
                                                   @NonNull Variable<T> result,
                                                   @NonNull List<Variable<T>> vars) {
        Set<Variable<?>> allVars = new LinkedHashSet<>();
        allVars.add(index);
        allVars.add(result);
        allVars.addAll(vars);
        return NaryElementConstraint.<T>builder()
                .variables(allVars)
                .index(index)
                .result(result)
                .vars(List.copyOf(vars))
                .build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        if (!assignment.isAssigned(index)) return true;
        Integer i = (Integer) assignment.getValue(index).orElseThrow();
        if (i < 1 || i > vars.size()) return false;
        if (!assignment.isAssigned(result) || !assignment.isAssigned(vars.get(i - 1))) return true;
        T r = (T) assignment.getValue(result).orElseThrow();
        T v = (T) assignment.getValue(vars.get(i - 1)).orElseThrow();
        return r.equals(v);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        Domain<?> rawIndex = domains.get(index);
        Domain<?> rawResult = domains.get(result);

        if (!(rawIndex instanceof DiscreteDomain<?>) || !(rawResult instanceof DiscreteDomain<?>)) {
            return Optional.of(Map.of());
        }

        DiscreteDomain<Integer> indexDomain = (DiscreteDomain<Integer>) rawIndex;
        DiscreteDomain<T> resultDomain = (DiscreteDomain<T>) rawResult;

        List<DiscreteDomain<T>> varDomains = new ArrayList<>(vars.size());
        for (Variable<T> v : vars) {
            Domain<?> d = domains.get(v);
            if (!(d instanceof DiscreteDomain<?>)) return Optional.of(Map.of());
            varDomains.add((DiscreteDomain<T>) d);
        }

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();

        // Pass 1: prune index — remove i if out-of-bounds or vars[i-1].domain ∩ result.domain = ∅
        {
            DiscreteDomain.Builder<Integer> builder = null;
            for (Integer i : indexDomain.asCollection()) {
                if (i >= 1 && i <= vars.size() && intersects(varDomains.get(i - 1), resultDomain)) {
                    continue;
                }
                if (builder == null) builder = indexDomain.toBuilder();
                builder.delete(i);
            }
            if (builder != null) {
                DiscreteDomain<Integer> newIndex = (DiscreteDomain<Integer>) builder.build();
                if (newIndex.isEmpty()) return Optional.empty();
                updated.put(index, newIndex);
                indexDomain = newIndex;
            }
        }

        // Pass 2: prune result — keep a value only if some live vars[i-1] holds it
        {
            Object[] values = resultDomain.asCollection().toArray();
            boolean[] supported = supportedValues(values, indexDomain, varDomains);
            DiscreteDomain.Builder<T> builder = null;
            for (int j = 0; j < values.length; j++) {
                if (supported[j]) continue;
                if (builder == null) builder = resultDomain.toBuilder();
                builder.delete((T) values[j]);
            }
            if (builder != null) {
                DiscreteDomain<T> newResult = (DiscreteDomain<T>) builder.build();
                updated.put(result, newResult);
                resultDomain = newResult;
            }
        }

        // Pass 3: if index is singleton {i}, prune vars[i-1] ∩ result.domain.
        // Pass 1 guarantees i is in [1, vars.size()], so no bounds check needed here.
        if (indexDomain.isSingleton()) {
            Integer i = indexDomain.singleValue().get();
            Variable<T> selectedVar = vars.get(i - 1);
            DiscreteDomain<T> varDom = updated.containsKey(selectedVar)
                    ? (DiscreteDomain<T>) updated.get(selectedVar)
                    : varDomains.get(i - 1);
            DiscreteDomain.Builder<T> builder = null;
            for (T v : varDom.asCollection()) {
                if (resultDomain.contains(v)) continue;
                if (builder == null) builder = varDom.toBuilder();
                builder.delete(v);
            }
            if (builder != null) {
                updated.put(selectedVar, builder.build());
            }
        }

        return Optional.of(updated);
    }

    /**
     * For each of {@code values} (the result's), whether some live {@code vars[i-1]} holds it. Asks each
     * live variable only about the values still unsupported, and stops once none are, rather than adding
     * every value of every live variable to a set to look the result's up in: that hashed all of them on
     * each propagation, which was most of this constraint's time on a scheduling problem whose start
     * times run to hundreds of values. A result already pruned to what the variables can reach, the usual
     * case after the first pass, is found supported by the first live variable or two.
     */
    @SuppressWarnings("unchecked")
    private static <T> boolean[] supportedValues(Object[] values, DiscreteDomain<Integer> indexDomain,
                                                 List<DiscreteDomain<T>> varDomains) {
        boolean[] supported = new boolean[values.length];
        int unsupported = values.length;
        for (Integer i : indexDomain.asCollection()) {
            DiscreteDomain<T> source = varDomains.get(i - 1);
            for (int j = 0; j < values.length && unsupported > 0; j++) {
                if (!supported[j] && source.contains((T) values[j])) {
                    supported[j] = true;
                    unsupported--;
                }
            }
            if (unsupported == 0) break;
        }
        return supported;
    }

    /**
     * Whether the two domains share a value. Numeric domains whose bounds don't overlap share none,
     * found without a scan; otherwise the smaller is walked and the larger asked about each value.
     * A plain loop rather than a stream: this runs once per live index value on every propagation.
     */
    private static boolean intersects(@NonNull DiscreteDomain<?> left, @NonNull DiscreteDomain<?> right) {
        if (left instanceof NumericDomain<?> l && right instanceof NumericDomain<?> r
                && (l.getMax().doubleValue() < r.getMin().doubleValue() || r.getMax().doubleValue() < l.getMin().doubleValue())) {
            return false;
        }
        DiscreteDomain<?> smaller = left.size() <= right.size() ? left : right;
        DiscreteDomain<?> larger = smaller == left ? right : left;
        for (Object candidate : smaller.asCollection()) {
            if (larger.contains(candidate)) return true;
        }
        return false;
    }

    /**
     * The sole infeasibility point is pass 1 emptying {@link #index}'s domain: every candidate
     * {@code i} was excluded either because it's out of bounds (unconditional — no variable
     * involved) or because {@code vars[i-1]}'s domain doesn't overlap {@link #result}'s (depends on
     * both). Since {@code propagate} guarantees {@link #index}, {@link #result}, and every
     * {@code vars[i-1]} were {@link DiscreteDomain} before ever reaching pass 1 (the type guards
     * upstream return {@code Optional.of(Map.of())} otherwise, never {@code Optional.empty()}, and
     * {@code explainInfeasible} is only ever invoked with the same {@code domains} that made
     * {@code propagate} return infeasible), no redundant type check is needed here.
     * <p>
     * Attributes the wipeout to {@link #result}, every {@code vars[i-1]} for in-bounds candidates,
     * <em>and</em> {@link #index} itself — citing {@link #index}'s own current value set is what
     * makes this sound: {@link #index}'s domain can be narrowed by a <em>different</em> constraint
     * sharing that variable (e.g. an {@link AllDiffConstraint}, or a {@code BinaryOffsetConstraint}
     * shifting it for a 1-based encoding) before pass 1 ever runs, so the candidate set pass 1
     * iterates over can already be narrower than {@code [1, vars.size()]}. An earlier version of
     * this method omitted {@link #index} from the citation entirely, silently assuming none of the
     * externally-excluded values could ever provide support in a different branch — unsound, and
     * confirmed via a real regression: {@code QuasiGroup-7-09.xml.lzma} intermittently reported a
     * false {@code UNSATISFIABLE} under CDCL search before this fix (a verified solution existed,
     * but a learned nogood built from the old citation wrongly forbade part of the solution space).
     * <p>
     * Delegates to {@link ValueSetNogoodConstraint#fromCurrentState}, which tries a tighter {@link
     * GroundNogoodConstraint} first (when every cited variable happens to be singleton) and falls
     * back to a {@link ValueSetNogoodConstraint} citing each variable's exact current value set
     * otherwise — sound regardless of whether {@link #index}'s domain has gaps, unlike a {@link
     * RangeNogoodConstraint#fromCurrentBounds} citation would be.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        DiscreteDomain<Integer> indexDomain = (DiscreteDomain<Integer>) domains.get(index);

        Set<Variable<?>> cited = new HashSet<>();
        for (Integer i : indexDomain.toList()) {
            if (i >= 1 && i <= vars.size()) {
                cited.add(vars.get(i - 1));
            }
        }
        if (cited.isEmpty()) return Optional.empty();
        cited.add(result);
        cited.add(index);
        return ValueSetNogoodConstraint.fromCurrentState(cited, domains);
    }

    @Override
    public String getRelation() {
        String varList = vars.stream().map(Object::toString).collect(Collectors.joining(", ", "[", "]"));
        return result + " = " + varList + "[" + index + "]";
    }

    /** {@inheritDoc} A pruned result value was in no live variable, and the selected variable is pruned only to the result. */
    @Override
    public boolean isIdempotent() {
        return true;
    }
}
