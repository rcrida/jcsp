package io.github.rcrida.jcsp.constraints.binary;

import lombok.Value;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

/**
 * Represents a directed edge between two variables.
 */
@Value
public class Arc {
    Variable<?> from;
    Variable<?> to;

    public static Arc of(@NonNull Variable<?> from, @NonNull Variable<?> to) {
        return new Arc(from, to);
    }

    public Arc(@NonNull Variable<?> from, @NonNull Variable<?> to) {
        assert from != to;
        this.from = from;
        this.to = to;
    }

    @Override
    public String toString() {
        return "(" + from + " -> " + to + ")";
    }
}
