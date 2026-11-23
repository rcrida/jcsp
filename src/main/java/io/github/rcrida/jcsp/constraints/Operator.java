package io.github.rcrida.jcsp.constraints;

/**
 * This enum represents a set of binary operators that can be used for comparison.
 * Each operator is associated with a symbol and provides a specific implementation
 * of a comparison between two objects.
 * <p>
 * The operators include:
 * - EQ: Equal to (==)
 * - NEQ: Not equal to (!=)
 * - LT: Less than (&lt;)
 * - GT: Greater than (&gt;)
 * - LEQ: Less than or equal to (&lt;=)
 * - GEQ: Greater than or equal to (&gt;=)
 *<p>
 * Instances of this enum are capable of comparing two objects based on their type.
 * For objects that implement the {@link Comparable} interface, comparisons are done
 * using the natural ordering defined by the {@link Comparable#compareTo(Object)} method.
 * For equality-based operators (EQ and NEQ), comparisons rely on the {@link Object#equals(Object)} method.
 */
@SuppressWarnings("unchecked")
public enum Operator {
    EQ("==") {
        @Override
        public boolean compare(Object left, Object right) {
            return left.equals(right);
        }
    },
    NEQ("!=") {
        @Override
        public boolean compare(Object left, Object right) {
            return !left.equals(right);
        }
    },
    LT("<") {
        @Override
        public boolean compare(Object left, Object right) {
            return ((Comparable<Object>) left).compareTo(right) < 0;
        }
    },
    GT(">") {
        @Override
        public boolean compare(Object left, Object right) {
            return ((Comparable<Object>) left).compareTo(right) > 0;
        }
    },
    LEQ("<=") {
        @Override
        public boolean compare(Object left, Object right) {
            return ((Comparable<Object>) left).compareTo(right) <= 0;
        }
    },
    GEQ(">=") {
        @Override
        public boolean compare(Object left, Object right) {
            return ((Comparable<Object>) left).compareTo(right) >= 0;
        }
    };

    public final String symbol;

    Operator(String symbol) {
        this.symbol = symbol;
    }

    public Operator reversed() {
        return switch (this) {
            case EQ -> EQ;
            case NEQ -> NEQ;
            case LT -> GEQ;
            case GT -> LEQ;
            case LEQ -> GT;
            case GEQ -> LT;
        };
    }

    /** The operator that holds exactly where this one does not: {@code <} for {@code >=}, {@code ==} for {@code !=}. */
    public Operator negated() {
        return switch (this) {
            case EQ -> NEQ;
            case NEQ -> EQ;
            case LT -> GEQ;
            case GT -> LEQ;
            case LEQ -> GT;
            case GEQ -> LT;
        };
    }

    public abstract boolean compare(Object left, Object right);
}
