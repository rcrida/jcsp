package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.ComparableBounds;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.domains.BoundedDomain;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.NumericDomain;
import io.github.rcrida.jcsp.variables.Variable;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Propagation shared by {@link IncreasingConstraint}, {@link DecreasingConstraint} and {@link
 * OrderedConstraint}, over a chain {@code v[0] <= v[1] <= ... <= v[n-1]} (or {@code <}), generic over
 * any {@code T extends Comparable<T>}. A decreasing chain is the same computation over its reverse.
 * <p>
 * One pass left to right gives each position the smallest value of its domain at or above (above,
 * when strict) the previous position's; one pass right to left the largest at or below the next
 * position's. Because each bound is a value its domain holds, every value between a position's two
 * bounds extends to a solution, taking the earlier positions' lower bounds and the later ones' upper
 * bounds: generalised arc consistency on discrete domains, bounds consistency on continuous ones, and
 * nothing left for a second call to do, unless a variable occurs at more than one position.
 * <p>
 * Per-position min/max/narrow are delegated to {@link ComparableBounds}, which works over {@link
 * NumericDomain}s and, by natural ordering, any other {@link DiscreteDomain}, so an ordering over
 * {@link String} or enum variables is propagated too.
 */
final class OrderingPropagation {
    private OrderingPropagation() {}

    /** Each position's tightened bounds, each a value of its domain. */
    record Supports<T extends Comparable<T>>(List<T> newMins, List<T> newMaxs) {}

    /**
     * Narrows every variable of {@code chain} to the bounds {@link #supports} gives its positions;
     * empty when a position has no value left. Lower bounds rise and upper bounds fall along the
     * chain, so a variable at several positions takes its last position's lower bound and its first
     * position's upper bound, empty when they cross.
     */
    @SuppressWarnings("unchecked")
    static <T extends Comparable<T>> Optional<Map<Variable<?>, Domain<?>>> propagate(
            List<Variable<T>> chain, Map<Variable<?>, Domain<?>> domains, boolean strict) {
        var supports = supports(chain, domains, strict);
        if (supports.isEmpty()) return Optional.empty();
        Map<Variable<T>, T> mins = new LinkedHashMap<>();
        Map<Variable<T>, T> maxs = new HashMap<>();
        for (int i = 0; i < chain.size(); i++) {
            mins.put(chain.get(i), supports.get().newMins().get(i));
            maxs.putIfAbsent(chain.get(i), supports.get().newMaxs().get(i));
        }
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (var entry : mins.entrySet()) {
            T min = entry.getValue();
            T max = maxs.get(entry.getKey());
            if (min.compareTo(max) > 0) return Optional.empty();
            // Each bound is a value of the domain, so the narrowing is never empty.
            ComparableBounds.narrow((Domain<T>) domains.get(entry.getKey()), min, max)
                    .ifPresent(narrowed -> updated.put(entry.getKey(), narrowed));
        }
        return Optional.of(updated);
    }

    /**
     * The {@linkplain DomainEvent events} on {@code variable} that can let {@link #propagate} prune a
     * chain in which no variable occurs twice, strict or not, from domains it is at its fixpoint on:
     * a position's least value bounds every later position and its greatest every earlier one, and
     * at the fixpoint each bound is one of those, so only a bound moving can prune.
     */
    static <T extends Comparable<T>> int wakeEvents(List<Variable<T>> chain, Variable<?> variable) {
        int position = chain.indexOf(variable);
        return (position < chain.size() - 1 ? DomainEvent.MIN : 0) | (position > 0 ? DomainEvent.MAX : 0);
    }

    /**
     * A nogood's reason for {@link #propagate} failing on {@code chain}: the two ends of a pair
     * whose bounds alone conflict, read from the domains' own bounds, when both are single values;
     * else the stretch of the chain the failing position's lower bound was carried along, when every
     * variable in it is a single value. Empty when {@link #propagate} does not fail, or neither
     * applies.
     */
    static <T extends Comparable<T>> Map<Variable<?>, Object> reason(
            List<Variable<T>> chain, Map<Variable<?>, Domain<?>> domains, boolean strict) {
        int[] failure = failure(chain, domains, strict);
        if (failure == null) return Map.of();
        if (!strict) {
            var bounds = nonDecreasingBounds(chain, domains);
            for (int i = 0; i < chain.size(); i++) {
                if (bounds.newMins().get(i).compareTo(bounds.newMaxs().get(i)) > 0) {
                    var pair = Propagatable.allSingletonReason(
                            List.of(chain.get(bounds.minSource()[i]), chain.get(bounds.maxSource()[i])), domains);
                    if (!pair.isEmpty()) return pair;
                    break;
                }
            }
        }
        return Propagatable.allSingletonReason(chain.subList(failure[0], failure[1] + 1), domains);
    }

    /**
     * @param newMins    each position's lower bound, the largest of its own and every earlier
     *                   position's least value
     * @param newMaxs    each position's upper bound, the dual
     * @param minSource  for each position, the position whose least value set its lower bound: when
     *                   {@code newMins[i] > newMaxs[i]}, it and {@code maxSource[i]} are a
     *                   (possibly non-adjacent) pair whose bounds alone conflict
     * @param maxSource  the dual
     */
    record ChainBounds<T extends Comparable<T>>(List<T> newMins, List<T> newMaxs, int[] minSource, int[] maxSource) {}

    /** The bounds a non-decreasing chain's domains' own bounds imply, holes ignored: {@link #reason}'s pairs. */
    @SuppressWarnings("unchecked")
    static <T extends Comparable<T>> ChainBounds<T> nonDecreasingBounds(
            List<Variable<T>> orderedVariables, Map<Variable<?>, Domain<?>> domains) {
        int n = orderedVariables.size();
        List<T> newMins = new ArrayList<>(n);
        int[] minSource = new int[n];
        T floor = null;
        int floorIdx = -1;
        for (int i = 0; i < n; i++) {
            T min = ComparableBounds.min((Domain<T>) domains.get(orderedVariables.get(i)));
            if (floor == null || min.compareTo(floor) >= 0) {
                floor = min;
                floorIdx = i;
            }
            newMins.add(floor);
            minSource[i] = floorIdx;
        }

        List<T> newMaxs = new ArrayList<>(Collections.nCopies(n, (T) null));
        int[] maxSource = new int[n];
        T ceiling = null;
        int ceilIdx = -1;
        for (int i = n - 1; i >= 0; i--) {
            T max = ComparableBounds.max((Domain<T>) domains.get(orderedVariables.get(i)));
            if (ceiling == null || max.compareTo(ceiling) <= 0) {
                ceiling = max;
                ceilIdx = i;
            }
            newMaxs.set(i, ceiling);
            maxSource[i] = ceilIdx;
        }

        return new ChainBounds<>(newMins, newMaxs, minSource, maxSource);
    }

    /**
     * Each position's lower bound, the smallest value of its domain at or above (above, when
     * {@code strict}) the previous position's, and its upper bound, the largest at or below (below)
     * the next position's. Empty when some position has no such value.
     */
    @SuppressWarnings("unchecked")
    static <T extends Comparable<T>> Optional<Supports<T>> supports(
            List<Variable<T>> chain, Map<Variable<?>, Domain<?>> domains, boolean strict) {
        int n = chain.size();
        List<T> newMins = new ArrayList<>(n);
        T floor = null;
        for (Variable<T> v : chain) {
            Domain<T> d = (Domain<T>) domains.get(v);
            floor = floor == null ? ComparableBounds.min(d) : above(d, floor, strict);
            if (floor == null) return Optional.empty();
            newMins.add(floor);
        }
        // The floors just found are a chain within the domains, so every position has a value at or
        // below the next position's ceiling: this pass cannot fail.
        List<T> newMaxs = new ArrayList<>(Collections.nCopies(n, (T) null));
        T ceiling = null;
        for (int i = n - 1; i >= 0; i--) {
            Domain<T> d = (Domain<T>) domains.get(chain.get(i));
            ceiling = ceiling == null ? ComparableBounds.max(d) : below(d, ceiling, strict);
            newMaxs.set(i, ceiling);
        }
        return Optional.of(new Supports<>(newMins, newMaxs));
    }

    /**
     * Where {@link #supports}' first pass fails, as {@code {from, at}}: {@code at} the position with no
     * value left, {@code from} the last position before it whose lower bound was its own domain's
     * least value, so that {@code at}'s bound was carried from {@code from} alone. {@code null} when
     * it does not fail.
     */
    @SuppressWarnings("unchecked")
    private static <T extends Comparable<T>> int @Nullable [] failure(
            List<Variable<T>> chain, Map<Variable<?>, Domain<?>> domains, boolean strict) {
        T floor = null;
        int from = 0;
        for (int i = 0; i < chain.size(); i++) {
            Domain<T> d = (Domain<T>) domains.get(chain.get(i));
            T next = floor == null ? ComparableBounds.min(d) : above(d, floor, strict);
            if (next == null) return new int[] {from, i};
            if (next.compareTo(ComparableBounds.min(d)) == 0) from = i;
            floor = next;
        }
        return null;
    }

    /** The smallest value of {@code d} at or above {@code x} (strictly above when {@code strict}), or null if none. */
    @SuppressWarnings("unchecked")
    private static <T extends Comparable<T>> @Nullable T above(Domain<T> d, T x, boolean strict) {
        T min = ComparableBounds.min(d);
        int bar = strict ? 0 : -1;
        if (min.compareTo(x) > bar) return min;
        if (d instanceof BoundedDomain<?> bounded) {
            double next = strict ? Math.nextUp(((Number) x).doubleValue()) : ((Number) x).doubleValue();
            return next <= bounded.getMax().doubleValue() ? (T) Double.valueOf(next) : null;
        }
        return ((DiscreteDomain<T>) d).stream().filter(v -> v.compareTo(x) > bar).min(Comparator.naturalOrder()).orElse(null);
    }

    /**
     * The largest value of {@code d} at or below {@code x} (strictly below when {@code strict}), given
     * that {@code d} has one.
     */
    @SuppressWarnings("unchecked")
    private static <T extends Comparable<T>> T below(Domain<T> d, T x, boolean strict) {
        T max = ComparableBounds.max(d);
        int bar = strict ? 0 : 1;
        if (max.compareTo(x) < bar) return max;
        if (d instanceof BoundedDomain<?>) {
            return (T) Double.valueOf(strict ? Math.nextDown(((Number) x).doubleValue()) : ((Number) x).doubleValue());
        }
        return ((DiscreteDomain<T>) d).stream().filter(v -> v.compareTo(x) < bar).max(Comparator.naturalOrder()).orElseThrow();
    }
}
