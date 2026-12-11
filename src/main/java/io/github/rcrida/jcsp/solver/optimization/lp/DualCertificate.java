package io.github.rcrida.jcsp.solver.optimization.lp;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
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
 * <p>
 * The multipliers stay valid wherever the rows they price do, so a certificate can be re-taken over
 * a narrower box without solving again ({@link #within}): at a descendant of the node it was solved
 * at, every row still holds, and the objective cut only tightens (ADR-0088).
 */
public final class DualCertificate {

    /** Certifies nothing: no bound and no variables. */
    public static final DualCertificate NONE = new DualCertificate(Double.NEGATIVE_INFINITY, 0,
            new Variable<?>[0], new double[0], new double[0], new double[0], Double.NEGATIVE_INFINITY, 0);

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
    /** The problem variables' columns, parallel to {@link #reduced}, {@link #lower} and {@link #upper}. */
    private final Variable<?>[] variables;
    private final double[] reduced;
    private final double[] lower;
    private final double[] upper;
    /** The part of {@link #bound} that does not depend on {@link #variables}' boxes. */
    private final double fixed;
    /** The part of {@link #magnitude} that does not depend on {@link #variables}' boxes. */
    private final double fixedMagnitude;

    private DualCertificate(double bound, double magnitude, Variable<?>[] variables, double[] reduced,
                            double[] lower, double[] upper, double fixed, double fixedMagnitude) {
        this.bound = bound;
        this.magnitude = magnitude;
        this.variables = variables;
        this.reduced = reduced;
        this.lower = lower;
        this.upper = upper;
        this.fixed = fixed;
        this.fixedMagnitude = fixedMagnitude;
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
        double fixed = constant;
        double fixedMagnitude = Math.abs(constant);
        for (int r = 0; r < rowColumns.length; r++) {
            double y = priced(sides[r], multipliers[r], rowLower[r], rowUpper[r]);
            if (y == 0) continue;
            double rhs = y > 0 ? rowLower[r] : rowUpper[r];
            fixed += y * rhs;
            fixedMagnitude += Math.abs(y * rhs);
            for (int k = 0; k < rowColumns[r].length; k++) {
                reduced[rowColumns[r][k]] -= y * rowCoefficients[r][k];
            }
        }
        int n = 0;
        for (int i = 0; i < weights.length; i++) {
            if (!Double.isFinite(reduced[i])) {
                return NONE;
            }
            if (variables[i] == null) {
                double least = least(reduced[i], lower[i], upper[i]);
                fixed += least;
                fixedMagnitude += Math.abs(least);
            } else {
                n++;
            }
        }
        Variable<?>[] problemVariables = new Variable<?>[n];
        double[] problemReduced = new double[n];
        double[] problemLower = new double[n];
        double[] problemUpper = new double[n];
        for (int i = 0, j = 0; i < weights.length; i++) {
            if (variables[i] != null) {
                problemVariables[j] = variables[i];
                problemReduced[j] = reduced[i];
                problemLower[j] = lower[i];
                problemUpper[j++] = upper[i];
            }
        }
        return taken(problemVariables, problemReduced, problemLower, problemUpper, fixed, fixedMagnitude);
    }

    /**
     * The certificate over the given boxes, or {@link #NONE} when the bound is not finite: a column
     * with a non-zero reduced cost and an infinite bound on its cheaper side, or overflow.
     */
    private static DualCertificate taken(Variable<?>[] variables, double[] reduced, double[] lower, double[] upper,
                                         double fixed, double fixedMagnitude) {
        double bound = fixed;
        double magnitude = fixedMagnitude;
        for (int i = 0; i < variables.length; i++) {
            double least = least(reduced[i], lower[i], upper[i]);
            bound += least;
            magnitude += Math.abs(least);
        }
        return Double.isFinite(bound)
                ? new DualCertificate(bound, magnitude, variables, reduced, lower, upper, fixed, fixedMagnitude)
                : NONE;
    }

    /** A column's contribution to the bound: its reduced cost at the cheaper end of its box. */
    private static double least(double reducedCost, double lower, double upper) {
        if (reducedCost > 0) return reducedCost * lower;
        if (reducedCost < 0) return reducedCost * upper;
        return 0;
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
     * This certificate re-taken over each problem variable's domain in {@code csp}, with the same
     * multipliers. Valid wherever every row it priced still holds, as at a descendant of the node it
     * was solved at; one row priced from a looser objective cut than {@code csp}'s still holds there.
     */
    public @NonNull DualCertificate within(@NonNull ConstraintSatisfactionProblem csp) {
        if (variables.length == 0) return this;
        double[] narrowedLower = new double[variables.length];
        double[] narrowedUpper = new double[variables.length];
        for (int i = 0; i < variables.length; i++) {
            double[] box = LpModelBuilder.boundsOf(csp, variables[i]);
            narrowedLower[i] = box[0];
            narrowedUpper[i] = box[1];
        }
        return taken(variables, reduced, narrowedLower, narrowedUpper, fixed, fixedMagnitude);
    }

    /**
     * For each variable whose box shrinks, the box {@code [lo, hi]} of values whose certified bound
     * may be at most {@code limit}: every value outside it costs more than {@code limit} in every
     * point of the relaxation, so in every solution. A margin proportional to the bound's terms absorbs
     * rounding, keeping a value whenever the arithmetic cannot rule it out. A box may come back
     * empty, which means nothing costing at most {@code limit} exists at all.
     */
    public @NonNull Map<Variable<?>, double[]> boundsAtMost(double limit) {
        if (variables.length == 0) return Map.of();
        double margin = MARGIN * (1 + Math.abs(limit) + magnitude);
        Map<Variable<?>, double[]> narrowed = new LinkedHashMap<>();
        for (int i = 0; i < variables.length; i++) {
            double d = reduced[i];
            if (d == 0) continue;
            // The bound with this variable at v is base + d·v.
            double edge = (limit + margin - (bound - least(d, lower[i], upper[i]))) / d;
            if (d > 0 && edge < upper[i]) {
                narrowed.put(variables[i], new double[]{lower[i], edge});
            } else if (d < 0 && edge > lower[i]) {
                narrowed.put(variables[i], new double[]{edge, upper[i]});
            }
        }
        return narrowed;
    }

    /** Relative rounding margin on {@link #boundsAtMost}'s limit. */
    static final double MARGIN = 1e-7;
}
