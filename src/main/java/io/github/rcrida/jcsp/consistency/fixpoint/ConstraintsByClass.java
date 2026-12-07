package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Constraint;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A problem's constraints grouped by concrete class in one pass, so that each {@link
 * FixpointConsistency} finds its type's instances by testing classes rather than every constraint.
 * Positions are those of {@code source}'s iteration order, and {@link #instancesOf} returns
 * instances in that order whichever classes they span.
 */
record ConstraintsByClass(Set<Constraint> source, Constraint[] all, Map<Class<?>, int[]> positions) {

    /**
     * {@code csp}'s grouping, cached per problem structure and rebuilt when its constraint set is a
     * different reference, as {@link FixpointConsistency}'s own filter cache is.
     */
    static ConstraintsByClass of(@NonNull ConstraintSatisfactionProblem csp) {
        AtomicReference<ConstraintsByClass> holder =
                csp.computeAuxiliaryCacheIfAbsent(ConstraintsByClass.class, ignored -> new AtomicReference<>());
        Set<Constraint> source = csp.getConstraints();
        ConstraintsByClass cached = holder.get();
        if (cached != null && cached.source() == source) {
            return cached;
        }
        ConstraintsByClass fresh = group(source);
        holder.set(fresh);
        return fresh;
    }

    static ConstraintsByClass group(@NonNull Set<Constraint> source) {
        Constraint[] all = source.toArray(new Constraint[0]);
        Map<Class<?>, int[]> counts = new HashMap<>();
        for (Constraint constraint : all) counts.computeIfAbsent(constraint.getClass(), ignored -> new int[1])[0]++;
        Map<Class<?>, int[]> positions = new HashMap<>();
        counts.forEach((type, count) -> positions.put(type, new int[count[0]]));
        Map<Class<?>, int[]> filled = new HashMap<>();
        for (int position = 0; position < all.length; position++) {
            Class<?> type = all[position].getClass();
            positions.get(type)[filled.computeIfAbsent(type, ignored -> new int[1])[0]++] = position;
        }
        return new ConstraintsByClass(source, all, positions);
    }

    /** The constraints that are instances of {@code type}, in {@link #source}'s order. */
    <C> List<C> instancesOf(@NonNull Class<C> type) {
        List<int[]> matching = new ArrayList<>();
        positions.forEach((concrete, at) -> {
            if (type.isAssignableFrom(concrete)) matching.add(at);
        });
        int[] order = matching.stream().flatMapToInt(Arrays::stream).sorted().toArray();
        List<C> instances = new ArrayList<>(order.length);
        for (int position : order) instances.add(type.cast(all[position]));
        return Collections.unmodifiableList(instances);
    }
}
