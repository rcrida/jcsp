package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A binary constraint implementing array element access: {@code result = array[index]}.
 * <p>
 * The left variable holds a 0-based index into a fixed array; the right variable is
 * constrained to equal the value at that position. Out-of-bounds indices are treated
 * as a constraint violation.
 * <p>
 * Equivalent to MiniZinc's {@code element(i, array, result)} constraint over a 0-based array, and to
 * XCSP3's {@code element} with its default {@code startIndex} of 0.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class BinaryElementConstraint<T> extends BinaryConstraint<Integer, T> {
    @NonNull private final List<T> array;

    /** Each value of {@link #array} and the 0-based indices it is at, built on first use; derived, so outside identity. */
    @EqualsAndHashCode.Exclude
    private final AtomicReference<Map<Object, int[]>> indicesOf = new AtomicReference<>();

    public static <T> BinaryElementConstraint<T> of(@NonNull Variable<Integer> index,
                                               @NonNull Variable<T> result,
                                               @NonNull List<T> array) {
        return BinaryElementConstraint.<T>builder()
                .left(index)
                .right(result)
                .array(List.copyOf(array))
                .build();
    }

    @Override
    public boolean isSatisfiedBy(@NonNull Integer index, @NonNull T result) {
        if (index < 0 || index >= array.size()) return false;
        return array.get(index).equals(result);
    }

    /**
     * An index is supported if {@code to} holds its entry; a result if {@code to} holds any index it
     * is at.
     */
    @Override
    public boolean hasSupportAlongArc(boolean arcFromLeft, @NonNull Object fromValue, @NonNull DiscreteDomain<?> to) {
        if (arcFromLeft) {
            int index = (Integer) fromValue;
            return index >= 0 && index < array.size() && to.contains(array.get(index));
        }
        int[] indices = indicesOf().get(fromValue);
        if (indices == null) return false;
        for (int index : indices) {
            if (to.contains(index)) return true;
        }
        return false;
    }

    private Map<Object, int[]> indicesOf() {
        Map<Object, int[]> existing = indicesOf.get();
        if (existing != null) return existing;
        Map<Object, int[]> built = new HashMap<>();
        for (int i = 0; i < array.size(); i++) {
            int[] previous = built.get(array.get(i));
            int[] extended = previous == null ? new int[1] : Arrays.copyOf(previous, previous.length + 1);
            extended[extended.length - 1] = i;
            built.put(array.get(i), extended);
        }
        indicesOf.compareAndSet(null, built);
        return indicesOf.get();
    }

    @Override
    public String getRelation() {
        return getRight() + " = " + array + "[" + getLeft() + "]";
    }
}
