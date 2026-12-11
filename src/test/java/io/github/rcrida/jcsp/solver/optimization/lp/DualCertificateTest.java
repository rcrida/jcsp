package io.github.rcrida.jcsp.solver.optimization.lp;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.solver.optimization.lp.DualCertificate.Side;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DualCertificateTest {
    private static final double NaN = Double.NaN;
    final Variable.Factory F = new Variable.Factory();

    /** min 3x + 5y + 4z s.t. x + y + z ≥ 6, each in [0, 5]; LP optimum 19 at x=5, z=1, priced by 4. */
    private DualCertificate workedExample(double multiplier, Side side, Variable<?>... variables) {
        return DualCertificate.of(0, new double[]{3, 5, 4}, new double[]{0, 0, 0}, new double[]{5, 5, 5},
                variables, new int[][]{{0, 1, 2}}, new double[][]{{1, 1, 1}},
                new double[]{6}, new double[]{NaN}, new double[]{multiplier}, new Side[]{side});
    }

    @Test
    void workedExample_removesTheValuesNoImprovementCanTake() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        Variable<Integer> z = F.create("z");
        DualCertificate certificate = workedExample(4, Side.LOWER, x, y, z);

        assertThat(certificate.bound()).isCloseTo(19, within(1e-9));
        // An improvement on 22 costs at most 21: x ≤ 2 costs ≥ 22 and y ≥ 3 costs ≥ 22; z's reduced cost is 0.
        Map<Variable<?>, double[]> boxes = certificate.boundsAtMost(21);
        assertThat(boxes).containsOnlyKeys(x, y);
        assertThat(boxes.get(x)[0]).isCloseTo(3, within(1e-5));
        assertThat(boxes.get(x)[1]).isEqualTo(5);
        assertThat(boxes.get(y)[0]).isEqualTo(0);
        assertThat(boxes.get(y)[1]).isCloseTo(2, within(1e-5));
    }

    @Test
    void aMultiplierOfTheWrongSign_isClampedToZero_andTheBoundStillHolds() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        Variable<Integer> z = F.create("z");
        DualCertificate certificate = workedExample(-4, Side.LOWER, x, y, z);

        // Unpriced, only the box bounds the cost: 0. y = 5 still costs 25 > 21, so y is cut at 4.2.
        assertThat(certificate.bound()).isEqualTo(0);
        assertThat(certificate.boundsAtMost(21)).containsOnlyKeys(y);
        assertThat(certificate.boundsAtMost(21).get(y)[1]).isCloseTo(4.2, within(1e-5));
    }

    @Test
    void aRowPricedOnASideItDoesNotHave_isUnpriced() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        Variable<Integer> z = F.create("z");

        assertThat(workedExample(-4, Side.UPPER, x, y, z).bound()).isEqualTo(0);
        assertThat(workedExample(4, Side.EQUALITY, x, y, z).bound()).isEqualTo(0);
        assertThat(workedExample(4, null, x, y, z).bound()).isEqualTo(0);
        assertThat(workedExample(NaN, Side.LOWER, x, y, z).bound()).isEqualTo(0);
    }

    @Test
    void upperAndEqualityRows_arePricedFromTheirOwnSide() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        // min -x - 2y s.t. x + y ≤ 4, x + 3y ≤ 10 (both priced -0.5), x, y in [0, 10]: optimum -7.
        DualCertificate upper = DualCertificate.of(0, new double[]{-1, -2}, new double[]{0, 0},
                new double[]{10, 10}, new Variable<?>[]{x, y}, new int[][]{{0, 1}, {0, 1}},
                new double[][]{{1, 1}, {1, 3}}, new double[]{NaN, NaN}, new double[]{4, 10},
                new double[]{-0.5, -0.5}, new Side[]{Side.UPPER, Side.UPPER});
        assertThat(upper.bound()).isCloseTo(-7, within(1e-9));
        // min -x s.t. x + y = 4 (priced -0.5), x - y ≤ 2 (priced -0.5), x, y in [0, 10]: optimum -3.
        DualCertificate equality = DualCertificate.of(0, new double[]{-1, 0}, new double[]{0, 0},
                new double[]{10, 10}, new Variable<?>[]{x, y}, new int[][]{{0, 1}, {0, 1}},
                new double[][]{{1, 1}, {1, -1}}, new double[]{4, NaN}, new double[]{4, 2},
                new double[]{-0.5, -0.5}, new Side[]{Side.EQUALITY, Side.UPPER});
        assertThat(equality.bound()).isCloseTo(-3, within(1e-9));
    }

    @Test
    void anEqualityWithUnequalSides_isUnpriced() {
        Variable<Integer> x = F.create("x");
        DualCertificate certificate = DualCertificate.of(0, new double[]{1}, new double[]{0},
                new double[]{10}, new Variable<?>[]{x}, new int[][]{{0}}, new double[][]{{1}},
                new double[]{2}, new double[]{3}, new double[]{1}, new Side[]{Side.EQUALITY});

        assertThat(certificate.bound()).isEqualTo(0);
    }

    @Test
    void anUnboundedColumnWithANonZeroReducedCost_certifiesNothing() {
        Variable<Integer> x = F.create("x");
        DualCertificate certificate = DualCertificate.of(0, new double[]{1}, new double[]{Double.NEGATIVE_INFINITY},
                new double[]{10}, new Variable<?>[]{x}, new int[0][], new double[0][],
                new double[0], new double[0], new double[0], new Side[0]);

        assertThat(certificate).isSameAs(DualCertificate.NONE);
        assertThat(certificate.bound()).isEqualTo(Double.NEGATIVE_INFINITY);
        assertThat(certificate.boundsAtMost(0)).isEmpty();
    }

    @Test
    void anUnboundedColumnWithAZeroReducedCost_addsNothingToTheBound() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        // min y s.t. x - y ≤ 0 priced 0 ... x free, weight 0: contributes 0 rather than 0·∞.
        DualCertificate certificate = DualCertificate.of(1, new double[]{0, 1},
                new double[]{Double.NEGATIVE_INFINITY, 2}, new double[]{Double.POSITIVE_INFINITY, 9},
                new Variable<?>[]{x, y}, new int[0][], new double[0][], new double[0], new double[0],
                new double[0], new Side[0]);

        assertThat(certificate.bound()).isEqualTo(3);
        assertThat(certificate.boundsAtMost(5)).containsOnlyKeys(y);
    }

    @Test
    void withinNarrowerBoxes_reTakesTheBoundWithTheSameMultipliers() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        Variable<Integer> z = F.create("z");
        DualCertificate certificate = workedExample(4, Side.LOWER, x, y, z);
        // x's reduced cost is -1, y's 1, z's 0: x ≤ 2 adds 3 and y ≥ 3 adds 3 to 19.
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 2))
                .variableDomain(y, IntRangeDomain.of(3, 5))
                .variableDomain(z, IntRangeDomain.of(1, 4))
                .build();

        DualCertificate within = certificate.within(csp);

        assertThat(within.bound()).isCloseTo(25, within(1e-9));
        assertThat(certificate.bound()).isCloseTo(19, within(1e-9));
        // 25 is past 21: every value left of x and y is now ruled out.
        assertThat(within.boundsAtMost(21).get(x)[0]).isGreaterThan(within.boundsAtMost(21).get(x)[1]);
    }

    @Test
    void withinKeepsAColumnTheRelaxationAddedForItselfAsItWas() {
        Variable<Integer> x = F.create("x");
        DualCertificate certificate = DualCertificate.of(0, new double[]{1, 1}, new double[]{2, 3},
                new double[]{9, 9}, new Variable<?>[]{x, null}, new int[0][], new double[0][],
                new double[0], new double[0], new double[0], new Side[0]);
        var csp = ConstraintSatisfactionProblem.builder().variableDomain(x, IntRangeDomain.of(4, 9)).build();

        assertThat(certificate.within(csp).bound()).isEqualTo(7);
    }

    @Test
    void withinOfNothing_isNothing() {
        var csp = ConstraintSatisfactionProblem.builder().variableDomain(F.create("x"), IntRangeDomain.of(0, 1)).build();

        assertThat(DualCertificate.NONE.within(csp)).isSameAs(DualCertificate.NONE);
    }

    @Test
    void aReducedCostThatIsNotANumber_certifiesNothing() {
        Variable<Integer> x = F.create("x");
        DualCertificate certificate = DualCertificate.of(0, new double[]{NaN}, new double[]{0},
                new double[]{1}, new Variable<?>[]{x}, new int[0][], new double[0][],
                new double[0], new double[0], new double[0], new Side[0]);

        assertThat(certificate).isSameAs(DualCertificate.NONE);
    }

    @Test
    void aBoundThatOverflows_certifiesNothing() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        DualCertificate certificate = DualCertificate.of(0, new double[]{Double.MAX_VALUE, Double.MAX_VALUE},
                new double[]{1, 1}, new double[]{2, 2}, new Variable<?>[]{x, y}, new int[0][], new double[0][],
                new double[0], new double[0], new double[0], new Side[0]);

        assertThat(certificate).isSameAs(DualCertificate.NONE);
    }

    @Test
    void aColumnTheRelaxationAddedForItself_countsTowardsTheBoundButIsNeverNarrowed() {
        Variable<Integer> x = F.create("x");
        DualCertificate certificate = DualCertificate.of(0, new double[]{1, 1}, new double[]{2, 3},
                new double[]{9, 9}, new Variable<?>[]{x, null}, new int[0][], new double[0][],
                new double[0], new double[0], new double[0], new Side[0]);

        assertThat(certificate.bound()).isEqualTo(5);
        assertThat(certificate.boundsAtMost(6)).containsOnlyKeys(x);
    }

    @Test
    void aBoundAlreadyOverTheLimit_emptiesEveryBoxItNarrows() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        Variable<Integer> z = F.create("z");
        Map<Variable<?>, double[]> boxes = workedExample(4, Side.LOWER, x, y, z).boundsAtMost(18);

        assertThat(boxes.get(x)[0]).isGreaterThan(boxes.get(x)[1]);
        assertThat(boxes.get(y)[0]).isGreaterThan(boxes.get(y)[1]);
    }

    /**
     * Whatever multipliers it is given, a certificate never bounds a feasible point above its cost,
     * and never narrows away a value some feasible point costing at most the limit takes. Checked by
     * enumerating every integer point of small random problems with random, often wrong, multipliers.
     */
    @Test
    void randomProblems_neverLoseAValueAPointWithinTheLimitTakes() {
        Random random = new Random(87);
        Variable<Integer> va = F.create("a");
        Variable<Integer> vb = F.create("b");
        Variable<Integer> vc = F.create("c");
        // A fourth column the relaxation added for itself: it counts towards the bound, is never
        // narrowed, and keeps its box when the certificate is re-taken.
        Variable<?>[] variables = {va, vb, vc, null};
        Side[] allSides = {Side.LOWER, Side.UPPER, Side.EQUALITY, null};
        int narrowings = 0;
        int retaken = 0;
        for (int trial = 0; trial < 4000; trial++) {
            int n = 4;
            double[] weights = new double[n];
            double[] lower = new double[n];
            double[] upper = new double[n];
            for (int i = 0; i < n; i++) {
                weights[i] = random.nextInt(11) - 5;
                lower[i] = random.nextInt(3);
                upper[i] = lower[i] + random.nextInt(4);
            }
            int rows = 1 + random.nextInt(3);
            int[][] columns = new int[rows][];
            double[][] coefficients = new double[rows][];
            double[] rowLower = new double[rows];
            double[] rowUpper = new double[rows];
            double[] multipliers = new double[rows];
            Side[] sides = new Side[rows];
            for (int r = 0; r < rows; r++) {
                columns[r] = new int[]{0, 1, 2, 3};
                coefficients[r] = new double[]{random.nextInt(7) - 3, random.nextInt(7) - 3, random.nextInt(7) - 3,
                        random.nextInt(7) - 3};
                double a = random.nextInt(13) - 4;
                double b = a + random.nextInt(6);
                switch (random.nextInt(4)) {
                    case 0 -> { rowLower[r] = a; rowUpper[r] = NaN; }
                    case 1 -> { rowLower[r] = NaN; rowUpper[r] = b; }
                    case 2 -> { rowLower[r] = a; rowUpper[r] = a; }
                    default -> { rowLower[r] = a; rowUpper[r] = b; }
                }
                multipliers[r] = (random.nextDouble() - 0.5) * 8;
                sides[r] = allSides[random.nextInt(allSides.length)];
            }
            double constant = random.nextInt(5);
            DualCertificate certificate = DualCertificate.of(constant, weights, lower, upper, variables,
                    columns, coefficients, rowLower, rowUpper, multipliers, sides);
            double limit = constant + random.nextInt(21) - 8;
            // Half the trials re-take the certificate over a random sub-box, as below the node it was
            // solved at, and check it against the points of that sub-box alone.
            if (random.nextBoolean()) {
                for (int i = 0; i < 3; i++) {
                    double lo = lower[i] + random.nextInt((int) (upper[i] - lower[i]) + 1);
                    upper[i] = lo + random.nextInt((int) (upper[i] - lo) + 1);
                    lower[i] = lo;
                }
                certificate = certificate.within(ConstraintSatisfactionProblem.builder()
                        .variableDomain(va, IntRangeDomain.of((int) lower[0], (int) upper[0]))
                        .variableDomain(vb, IntRangeDomain.of((int) lower[1], (int) upper[1]))
                        .variableDomain(vc, IntRangeDomain.of((int) lower[2], (int) upper[2]))
                        .build());
                retaken++;
            }
            Map<Variable<?>, double[]> boxes = certificate.boundsAtMost(limit);
            narrowings += boxes.size();
            for (int a = (int) lower[0]; a <= upper[0]; a++) {
                for (int b = (int) lower[1]; b <= upper[1]; b++) {
                    for (int c = (int) lower[2]; c <= upper[2]; c++) {
                      for (int e = (int) lower[3]; e <= upper[3]; e++) {
                        int[] point = {a, b, c, e};
                        if (!feasible(point, coefficients, rowLower, rowUpper)) continue;
                        double cost = constant + weights[0] * a + weights[1] * b + weights[2] * c + weights[3] * e;
                        assertThat(certificate.bound()).as("trial %d", trial).isLessThanOrEqualTo(cost + 1e-9);
                        if (cost > limit) continue;
                        for (int i = 0; i < n; i++) {
                            double[] box = boxes.get(variables[i]);
                            if (box != null) {
                                assertThat((double) point[i]).as("trial %d, column %d", trial, i)
                                        .isBetween(box[0], box[1]);
                            }
                        }
                      }
                    }
                }
            }
        }
        assertThat(narrowings).as("the trials exercised narrowing").isGreaterThan(1000);
        assertThat(retaken).as("the trials re-took certificates").isGreaterThan(1000);
    }

    private static boolean feasible(int[] point, double[][] coefficients, double[] rowLower, double[] rowUpper) {
        for (int r = 0; r < coefficients.length; r++) {
            double activity = 0;
            for (int i = 0; i < point.length; i++) activity += coefficients[r][i] * point[i];
            if (!Double.isNaN(rowLower[r]) && activity < rowLower[r]) return false;
            if (!Double.isNaN(rowUpper[r]) && activity > rowUpper[r]) return false;
        }
        return true;
    }
}
