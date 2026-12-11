package io.github.rcrida.jcsp.solver.optimization.lp;

import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A lower bound on a minimization's objective, certified by weak duality from row multipliers, and
 * each variable's reduced cost against it, for reduced-cost filtering (see ADR-0087).
 * <p>
 * For a relaxation {@code min c·x + constant} over rows {@code lo ≤ a·x ≤ hi} and a box {@code l ≤ x
 * ≤ u}, any multipliers {@code y} whose signs suit the row sides they price give {@code d = c − Aᵀy}
 * and the bound {@link #bound} {@code = constant + Σ y·rhs + Σ min(d·l, d·u)}, which no point of the
 * relaxation undercuts. It is computed here from the model's own rows rather than taken from the
 * solver, so it holds whatever multipliers it was given: a solver's are only a suggestion, and a
 * wrong or missing one makes the bound weaker, never invalid. The bound is linear in each variable,
 * so the values a variable cannot take in any point costing at most a limit lie at one end of its
 * box: {@link #boundsAtMost} gives the box that is left.
 */
public final class DualCertificate {

    /** Certifies nothing: no bound and no variables. */
    public static final DualCertificate NONE =
            new DualCertificate(Double.NEGATIVE_INFINITY, 0, Map.of());

    /** One variable's reduced cost and the box the bound was taken over. */
    record Term(double reducedCost, double lower, double upper) {
        /** This variable's contribution to {@link #bound}: its reduced cost at the cheaper end of its box. */
        double least() {
            if (reducedCost > 0) return reducedCost * lower;
            if (reducedCost < 0) return reducedCost * upper;
            return 0;
        }
    }

    /** Which side of a row a multiplier prices, as the solver reports it. */
    public enum Side {
        /** {@code a·x ≥ lo}: priced by a multiplier of at least zero. */
        LOWER,
        /** {@code a·x ≤ hi}: priced by a multiplier of at most zero. */
        UPPER,
        /** {@code a·x = lo = hi}: priced by a multiplier of either sign. */
        EQUALITY
    }

    private final double bound;
    private final double magnitude;
    private final Map<Variable<?>, Term> terms;

    private DualCertificate(double bound, double magnitude, Map<Variable<?>, Term> terms) {
        this.bound = bound;
        this.magnitude = magnitude;
        this.terms = terms;
    }

    /**
     * Certifies a relaxation from {@code multipliers}, one per row (zero for an unpriced row). Columns
     * are the model's variables in its own order; {@code variables} names each one that is a problem
     * variable and is {@code null} for any the relaxation added for itself, which still count towards
     * the bound but are never narrowed.
     *
     * @param constant    the objective's constant term
     * @param weights     each column's objective coefficient
     * @param lower       each column's lower bound, possibly {@link Double#NEGATIVE_INFINITY}
     * @param upper       each column's upper bound, possibly {@link Double#POSITIVE_INFINITY}
     * @param variables   each column's problem variable, or {@code null}
     * @param rowColumns  each row's columns with a non-zero coefficient
     * @param rowCoefficients each row's coefficients, parallel to {@code rowColumns}
     * @param rowLower    each row's lower side, {@link Double#NaN} where unset
     * @param rowUpper    each row's upper side, {@link Double#NaN} where unset
     * @param multipliers each row's multiplier as suggested, or {@code 0}
     * @param sides       the side each row's multiplier prices, or {@code null} for an unpriced row
     */
    static DualCertificate of(double constant, double[] weights, double[] lower, double[] upper,
                              @Nullable Variable<?>[] variables, int[][] rowColumns, double[][] rowCoefficients,
                              double[] rowLower, double[] rowUpper, double[] multipliers,
                              @Nullable Side[] sides) {
        double[] reduced = weights.clone();
        double bound = constant;
        double magnitude = Math.abs(constant);
        for (int r = 0; r < rowColumns.length; r++) {
            double y = priced(sides[r], multipliers[r], rowLower[r], rowUpper[r]);
            if (y == 0) continue;
            double rhs = y > 0 ? rowLower[r] : rowUpper[r];
            bound += y * rhs;
            magnitude += Math.abs(y * rhs);
            for (int k = 0; k < rowColumns[r].length; k++) {
                reduced[rowColumns[r][k]] -= y * rowCoefficients[r][k];
            }
        }
        Map<Variable<?>, Term> terms = new LinkedHashMap<>();
        for (int i = 0; i < weights.length; i++) {
            Term term = new Term(reduced[i], lower[i], upper[i]);
            double least = term.least();
            if (!Double.isFinite(least)) {
                return NONE;
            }
            bound += least;
            magnitude += Math.abs(least);
            if (variables[i] != null) terms.put(variables[i], term);
        }
        return Double.isFinite(bound) ? new DualCertificate(bound, magnitude, terms) : NONE;
    }

    /**
     * The multiplier actually used for one row: the suggestion clamped to the sign its side allows,
     * and zero where the side it prices is not set. An equality must have both sides equal.
     */
    private static double priced(@Nullable Side side, double suggested, double rowLower, double rowUpper) {
        if (side == null || Double.isNaN(suggested)) return 0;
        return switch (side) {
            case LOWER -> Double.isNaN(rowLower) ? 0 : Math.max(0, suggested);
            case UPPER -> Double.isNaN(rowUpper) ? 0 : Math.min(0, suggested);
            case EQUALITY -> Double.isNaN(rowLower) || rowLower != rowUpper ? 0 : suggested;
        };
    }

    /** The certified lower bound, {@link Double#NEGATIVE_INFINITY} when nothing is certified. */
    public double bound() {
        return bound;
    }

    /**
     * For each variable whose box shrinks, the box {@code [lo, hi]} of values whose certified bound
     * may be at most {@code limit}: every value outside it costs more than {@code limit} in every
     * point of the relaxation, so in every solution. A margin proportional to the bound's terms absorbs
     * rounding, keeping a value whenever the arithmetic cannot rule it out. A box may come back
     * empty, which means nothing costing at most {@code limit} exists at all.
     */
    public @NonNull Map<Variable<?>, double[]> boundsAtMost(double limit) {
        if (terms.isEmpty()) return Map.of();
        double margin = MARGIN * (1 + Math.abs(limit) + magnitude);
        Map<Variable<?>, double[]> narrowed = new LinkedHashMap<>();
        for (Map.Entry<Variable<?>, Term> entry : terms.entrySet()) {
            Term term = entry.getValue();
            double d = term.reducedCost();
            if (d == 0) continue;
            // The bound with this variable at v is base + d·v.
            double edge = (limit + margin - (bound - term.least())) / d;
            if (d > 0 && edge < term.upper()) {
                narrowed.put(entry.getKey(), new double[]{term.lower(), edge});
            } else if (d < 0 && edge > term.lower()) {
                narrowed.put(entry.getKey(), new double[]{edge, term.upper()});
            }
        }
        return narrowed;
    }

    /** Relative rounding margin on {@link #boundsAtMost}'s limit. */
    static final double MARGIN = 1e-7;
}
