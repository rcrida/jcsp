package io.github.rcrida.jcsp.constraints.nary;

/**
 * {@link CumulativePropagation#energetic} as it was before its window totals were swept: every
 * window's total recomputed from every task. The reference the swept version must match exactly.
 */
final class EnergeticReference {
    private EnergeticReference() {
    }

    static CumulativePropagation.Energetic energetic(CumulativePropagation.Tasks tasks) {
        int n = tasks.size();
        double[] est = tasks.est().clone();
        double[] lst = tasks.lst().clone();
        double[] durations = tasks.durations();
        double[] resources = tasks.resources();
        double limit = tasks.limit();

        double[] leftEdges = new double[2 * n];
        double[] rightEdges = new double[2 * n];
        for (int i = 0; i < n; i++) {
            leftEdges[i] = est[i];
            leftEdges[n + i] = lst[i];
            rightEdges[i] = est[i] + durations[i];
            rightEdges[n + i] = lst[i] + durations[i];
        }
        leftEdges = distinctSorted(leftEdges);
        rightEdges = distinctSorted(rightEdges);
        double maxResource = 0.0, maxDuration = 0.0;
        for (int i = 0; i < n; i++) {
            maxResource = Math.max(maxResource, resources[i]);
            maxDuration = Math.max(maxDuration, durations[i]);
        }

        double[] work = new double[n];
        for (double t1 : leftEdges) {
            for (double t2 : rightEdges) {
                if (t2 <= t1) continue;
                double capacity = limit * (t2 - t1);

                double total = 0.0;
                for (int k = 0; k < n; k++) {
                    work[k] = CumulativePropagation.minimumWork(est[k], lst[k], durations[k], resources[k], t1, t2);
                    if (est[k] >= t1 && tasks.maxEnd(k) <= t2) {
                        // k cannot leave the window under any placement, so all of its energy is
                        // spent inside -- which is more than duration-minimum times
                        // resource-minimum whenever the two cannot take their minima together.
                        work[k] = Math.max(work[k], tasks.minEnergies()[k]);
                    }
                    total += work[k];
                }
                if (total > capacity) return new CumulativePropagation.Energetic(contributors(work), est, lst);
                // A task's work in the window is at most its resource over min(duration, width), and
                // its budget is at least capacity - total, so when even the largest task fits
                // that, no bound below moves.
                if (maxResource * Math.min(maxDuration, t2 - t1) <= capacity - total) continue;

                for (int i = 0; i < n; i++) {
                    if (resources[i] <= 0.0) continue;   // nothing to bound, and nothing to divide by
                    double rest = capacity - (total - work[i]);
                    if (workAt(est[i], durations[i], resources[i], t1, t2) > rest) {
                        est[i] = Math.max(est[i], t2 - rest / resources[i]);
                    }
                    if (workAt(lst[i], durations[i], resources[i], t1, t2) > rest) {
                        lst[i] = Math.min(lst[i], t1 + rest / resources[i] - durations[i]);
                    }
                    // Bounds that cross need no check of their own: they narrow the start domain to
                    // nothing, which is how the caller already learns the constraint is infeasible.
                }
            }
        }
        return new CumulativePropagation.Energetic(null, est, lst);
    }


    private static double workAt(double s, double duration, double resource, double t1, double t2) {
        double overlap = Math.min(s + duration, t2) - Math.max(s, t1);
        return overlap <= 0.0 ? 0.0 : resource * overlap;
    }

    private static java.util.Set<Integer> contributors(double[] work) {
        java.util.Set<Integer> contributors = new java.util.LinkedHashSet<>();
        for (int k = 0; k < work.length; k++) {
            if (work[k] > 0.0) contributors.add(k);
        }
        return contributors;
    }

    private static double[] distinctSorted(double[] values) {
        java.util.Arrays.sort(values);
        int kept = 0;
        for (int i = 0; i < values.length; i++) {
            if (i == 0 || values[i] != values[i - 1]) values[kept++] = values[i];
        }
        return java.util.Arrays.copyOf(values, kept);
    }
}
