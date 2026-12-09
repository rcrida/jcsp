package io.github.rcrida.jcsp.variables;

import org.jspecify.annotations.NonNull;

import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;

/**
 * Unmodifiable {@link SequencedSet}s of variables, such as a constraint's scope, and maps keyed by
 * them, that iterate in a stated order.
 * {@link Set#of} and {@link Set#copyOf} iterate in an order salted per JVM launch.
 */
public final class Scope {

    private static final Comparator<Variable<?>> BY_INDEX = Comparator.comparingInt(Variable::getIndex);

    /** Above this many variables a scope is hashed, so that {@link Collection#contains} stays cheap. */
    private static final int MAX_ARRAY_SCOPE = 8;

    private Scope() {
    }

    /** {@code variables} in the order given, each kept once, at its first occurrence. */
    @SafeVarargs
    public static <V extends Variable<?>> SequencedSet<V> of(@NonNull V... variables) {
        if (variables.length > MAX_ARRAY_SCOPE) {
            return Collections.unmodifiableSequencedSet(new LinkedHashSet<>(Arrays.asList(variables)));
        }
        Object[] distinct = new Object[variables.length];
        int size = 0;
        for (V variable : variables) {
            if (!contains(distinct, size, variable)) {
                distinct[size++] = variable;
            }
        }
        return new ArrayScope<>(Arrays.copyOf(distinct, size));
    }

    /** {@code variables} in ascending {@link Variable#getIndex()} order, each kept once. */
    public static <V extends Variable<?>> SequencedSet<V> byIndex(@NonNull Collection<? extends V> variables) {
        List<V> sorted = new ArrayList<>(variables);
        sorted.sort(BY_INDEX);
        return Collections.unmodifiableSequencedSet(new LinkedHashSet<>(sorted));
    }

    /** {@code map}'s entries in ascending {@link Variable#getIndex()} order of their keys. */
    public static <K extends Variable<?>, V> SequencedMap<K, V> byIndex(@NonNull Map<? extends K, ? extends V> map) {
        List<K> keys = new ArrayList<>(map.keySet());
        keys.sort(BY_INDEX);
        LinkedHashMap<K, V> sorted = LinkedHashMap.newLinkedHashMap(keys.size());
        for (K key : keys) {
            sorted.put(key, map.get(key));
        }
        return Collections.unmodifiableSequencedMap(sorted);
    }

    private static boolean contains(Object[] elements, int size, Object o) {
        for (int i = 0; i < size; i++) {
            if (elements[i].equals(o)) return true;
        }
        return false;
    }

    private static final class ArrayScope<V> extends AbstractSet<V> implements SequencedSet<V> {
        private final Object[] elements;

        ArrayScope(Object[] elements) {
            this.elements = elements;
        }

        @Override
        public int size() {
            return elements.length;
        }

        @Override
        public boolean contains(Object o) {
            return Scope.contains(elements, elements.length, o);
        }

        @Override
        public Iterator<V> iterator() {
            return new Iterator<>() {
                private int index = 0;

                @Override
                public boolean hasNext() {
                    return index < elements.length;
                }

                @SuppressWarnings("unchecked")
                @Override
                public V next() {
                    if (!hasNext()) throw new NoSuchElementException();
                    return (V) elements[index++];
                }
            };
        }

        @Override
        public SequencedSet<V> reversed() {
            Object[] reversed = new Object[elements.length];
            for (int i = 0; i < elements.length; i++) {
                reversed[i] = elements[elements.length - 1 - i];
            }
            return new ArrayScope<>(reversed);
        }
    }
}
