package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.NonFinal;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Energetic reasoning for {@link CumulativeConstraint} and {@link CumulativeVariableConstraint},
 * which reduce to the same per-task bounds and so share one implementation.
 * <p>
 * Both classes already run timetabling, which acts only where a task has a <em>compulsory part</em>
 * ({@code lst < est + duration}) -- a task whose start window is wider than its own duration
 * contributes nothing at all. That is not a corner case: on {@code StripPacking-C1P1}, a 20x20
 * strip packed exactly by 16 rectangles, every rectangle has {@code x in [0, 20 - w]}, so a
 * compulsory part would need {@code w > 10} and no rectangle has one. Timetabling is structurally
 * inert there at any capacity, which is why the instance's redundant projections could fire
 * thousands of times and still leave the search no better off.
 * <p>
 * Energetic reasoning needs no compulsory part. For a window {@code [t1, t2)} it asks how much work
 * each task must do <em>inside</em> that window however it is placed ({@link #minimumWork}), and
 * compares the total against the window's capacity. Exceeding it is a direct infeasibility; falling
 * just short bounds where a single task can be, which is the half that tightens domains. Its grip
 * is tightest exactly where timetabling has none -- a resource with little slack and tasks free to
 * move -- and on a zero-slack instance, where total energy equals capacity times horizon, every
 * window's balance is tight.
 * <p>
 * This is the bound-tightening half {@code energyOverload} deliberately left alone, whose Javadoc
 * declined to port disjunctive edge-finding's rule on the grounds that its proof assumes no two
 * tasks can coexist. That objection is real and still stands for that rule; the energetic argument
 * is a different one, derived in {@link #energetic} below, and never assumes tasks cannot overlap.
 * <p>
 * {@link Tasks#minEnergies} exists because a task with <em>variable</em> size has more energy than
 * its bounds admit separately. A rectangle that is 2x12 or 12x2 has an area of 24 either way, but
 * its width and height domains both reach down to 2, so duration-minimum times resource-minimum
 * reports 4. Across {@code StripPacking-C1P1} that understates the load as 220 of 400 -- a strip
 * packed to the last cell looks 45% empty, and no energetic deduction is available anywhere. The
 * floor is supplied by whoever knows the sizes are linked (the XCSP3 parser reads it off the
 * rotation table) and is only applied to a task the window provably contains, where all of its
 * energy is spent inside by definition.
 */
final class CumulativePropagation {

    private CumulativePropagation() {
    }

    /**
     * The per-task bounds both cumulative constraints reduce to -- {@link CumulativeConstraint}
     * from its fixed durations/resources, {@link CumulativeVariableConstraint} from its
     * duration/resource variables' current domain minima.
     */
    record Tasks(double @NonNull [] est, double @NonNull [] lst,
                 double @NonNull [] durations, double @NonNull [] resources,
                 double @NonNull [] maxDurations, double @NonNull [] minEnergies,
                 double limit, double horizon) {

        int size() {
            return est.length;
        }

        /**
         * The furthest point task {@code i} can reach. {@code lst + maxDuration} is the bound from
         * its own two domains, and {@link #horizon} is any tighter one the caller knows jointly --
         * a rotatable rectangle starts as late as 18 only when it is 2 wide, so its own domains
         * report a reach of 30 on a strip that ends at 20.
         */
        double maxEnd(int i) {
            return Math.min(lst[i] + maxDurations[i], horizon);
        }
    }

    /**
     * Tightened bounds, or -- when {@link #overloaded} is non-null -- the tasks whose combined
     * minimum work exceeded some window's capacity, for the caller to cite as the conflict.
     */
    record Energetic(@Nullable Set<Integer> overloaded, double @NonNull [] est, double @NonNull [] lst) {

        boolean feasible() {
            return overloaded == null;
        }
    }

    /**
     * The work task {@code i} must perform inside {@code [t1, t2)} under <em>any</em> placement
     * allowed by its current bounds: its height times the smallest overlap achievable, which is the
     * lesser of shifting it as far left as possible (overlap {@code ect - t1}) and as far right as
     * possible (overlap {@code t2 - lst}), capped by both the window and the task's own duration.
     * Zero when the task can avoid the window entirely.
     */
    static double minimumWork(double est, double lst, double duration, double resource,
                              double t1, double t2) {
        double overlap = Math.min(Math.min(t2 - t1, duration),
                Math.min(est + duration - t1, t2 - lst));
        return overlap <= 0.0 ? 0.0 : resource * overlap;
    }

    /** The work task {@code i} does inside {@code [t1, t2)} when it starts exactly at {@code s}. */
    private static double workAt(double s, double duration, double resource, double t1, double t2) {
        double overlap = Math.min(s + duration, t2) - Math.max(s, t1);
        return overlap <= 0.0 ? 0.0 : resource * overlap;
    }

    /**
     * One energetic-reasoning pass over every relevant window, returning the tightened bounds.
     * <p>
     * For a window {@code [t1, t2)} of capacity {@code limit * (t2 - t1)}, every task {@code k}
     * consumes at least {@link #minimumWork} of it, so the energy left for any one task {@code i}
     * is {@code rest = capacity - sum over k != i of minimumWork(k)}. Two consequences, both used:
     * <ul>
     *   <li>If the total minimum work exceeds the capacity, no schedule exists -- reported as
     *       {@link Energetic#overloaded}.</li>
     *   <li>{@code i}'s own work in the window, as a function of its start {@code s}, rises while
     *       {@code s} moves into the window and falls once it is leaving, with no second peak. So
     *       the starts that consume more than {@code rest} form one contiguous stretch, and finding
     *       {@code i}'s earliest start already over that budget places the whole of {@code i}'s
     *       remaining domain to the right of it. Everything from {@code t2 - rest/resource} onward
     *       overlaps by at most {@code rest/resource}, so that is the new earliest start; the
     *       mirror argument on {@code i}'s latest start gives {@code t1 + rest/resource} as the new
     *       latest completion.</li>
     * </ul>
     * Unimodality is what makes the adjustment sound, and it is worth being explicit about: a start
     * far enough left that the task finishes before {@code t1} also consumes nothing, so "consumes
     * too much" alone would not justify pushing {@code i} right. It justifies it here only because
     * {@code i} cannot reach that left region -- its own {@code est} is already inside the
     * over-budget stretch.
     * <p>
     * Windows are taken from every {@code est}/{@code lst} as a left edge and every
     * {@code ect}/{@code lct} as a right edge, deduplicated -- the standard relevant-interval set,
     * since a window's balance can only change where some task's bound sits. Bounds tightened
     * earlier in the sweep are used by later windows; the minimum works are not recomputed within a
     * window after one is tightened, which only ever leaves {@code rest} too generous and so is
     * sound.
     * <p>
     * A window's total is computed from every task only when {@link WindowTotals}, which sweeps the
     * right edges of one left edge in order, cannot show that the window leaves room for the largest
     * task; any other window is one the full computation would pass over. So each left edge costs
     * one sort and one sweep, not a pass over every task for every right edge, and the result is
     * the full computation's.
     */
    static @NonNull Energetic energetic(@NonNull Tasks tasks) {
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
        WindowTotals totals = new WindowTotals(tasks);
        for (double t1 : leftEdges) {
            totals.start(t1, est, lst);
            for (double t2 : rightEdges) {
                if (t2 <= t1) continue;
                double capacity = limit * (t2 - t1);
                double room = capacity - maxResource * Math.min(maxDuration, t2 - t1);
                double bound = totals.upTo(t2);
                if (bound + WindowTotals.slack(bound, capacity) <= room) continue;

                double total = 0.0;
                for (int k = 0; k < n; k++) {
                    work[k] = minimumWork(est[k], lst[k], durations[k], resources[k], t1, t2);
                    if (est[k] >= t1 && tasks.maxEnd(k) <= t2) {
                        // k cannot leave the window under any placement, so all of its energy is
                        // spent inside -- which is more than duration-minimum times
                        // resource-minimum whenever the two cannot take their minima together.
                        work[k] = Math.max(work[k], tasks.minEnergies()[k]);
                    }
                    total += work[k];
                }
                if (total > capacity) return new Energetic(contributors(work), est, lst);
                // A task's work in the window is at most its resource over min(duration, width), and
                // its budget is at least capacity - total, so when even the largest task fits
                // that, no bound below moves.
                if (maxResource * Math.min(maxDuration, t2 - t1) <= capacity - total) continue;

                boolean moved = false;
                for (int i = 0; i < n; i++) {
                    if (resources[i] <= 0.0) continue;   // nothing to bound, and nothing to divide by
                    double rest = capacity - (total - work[i]);
                    if (workAt(est[i], durations[i], resources[i], t1, t2) > rest) {
                        double raised = Math.max(est[i], t2 - rest / resources[i]);
                        moved |= raised != est[i];
                        est[i] = raised;
                    }
                    if (workAt(lst[i], durations[i], resources[i], t1, t2) > rest) {
                        double lowered = Math.min(lst[i], t1 + rest / resources[i] - durations[i]);
                        moved |= lowered != lst[i];
                        lst[i] = lowered;
                    }
                    // Bounds that cross need no check of their own: they narrow the start domain to
                    // nothing, which is how the caller already learns the constraint is infeasible.
                }
                // Tighter bounds only add work, so the sweep's totals, taken on the old ones, would
                // now be too low to skip by.
                if (moved) totals.start(t1, est, lst);
            }
        }
        return new Energetic(null, est, lst);
    }

    /**
     * For one left edge {@code t1}, an upper bound on every right edge's total minimum work, read
     * off in increasing {@code t2}. With {@code t1} fixed, {@link #minimumWork} of task {@code k} is
     * {@code resource * clamp(t2 - max(t1, lst), 0, min(duration, est + duration - t1))}: nothing,
     * then a ramp of slope {@code resource}, then level. A task the window contains has its work
     * raised to its minimum energy once {@code t2} reaches {@link Tasks#maxEnd}, a step. Sorting those
     * breakpoints gives every window's total in one sweep.
     * <p>
     * The step is exact when the ramp has levelled by then, and is the whole minimum energy
     * otherwise -- only a {@link Tasks#horizon} short of a task's own reach does that -- which can
     * only overstate. Summing in a different order than the full computation can differ by
     * rounding, which {@link #slack} absorbs.
     */
    private static final class WindowTotals {
        private final Tasks tasks;
        private final double[] times;
        private final double[] slopes;
        private final double[] steps;
        // The sweep's position: this object lives for one call of energetic, never on a constraint.
        @NonFinal private int size;
        @NonFinal private int next;
        @NonFinal private double at;
        @NonFinal private double slope;
        @NonFinal private double total;

        WindowTotals(Tasks tasks) {
            this.tasks = tasks;
            int capacity = 3 * tasks.size();
            times = new double[capacity];
            slopes = new double[capacity];
            steps = new double[capacity];
        }

        /** Begins the sweep for {@code t1} on the bounds {@code est}/{@code lst} hold now. */
        void start(double t1, double[] est, double[] lst) {
            size = 0;
            double[] durations = tasks.durations();
            double[] resources = tasks.resources();
            for (int k = 0; k < est.length; k++) {
                double from = Math.max(t1, lst[k]);
                double length = Math.min(durations[k], est[k] + durations[k] - t1);
                double level = 0.0;
                if (length > 0.0 && resources[k] > 0.0) {
                    add(from, resources[k], 0.0);
                    add(from + length, -resources[k], 0.0);
                    level = resources[k] * length;
                }
                if (est[k] >= t1) {
                    double end = tasks.maxEnd(k);
                    double energy = Math.max(0.0, tasks.minEnergies()[k]);
                    double step = end >= from + length ? Math.max(0.0, energy - level) : energy;
                    if (step > 0.0) add(end, 0.0, step);
                }
            }
            sort(0, size - 1);
            next = 0;
            at = t1;
            slope = 0.0;
            total = 0.0;
        }

        /** The bound for the window ending at {@code t2}, which must not be less than the last one asked for. */
        double upTo(double t2) {
            while (next < size && times[next] <= t2) {
                total += slope * (times[next] - at);
                at = times[next];
                slope += slopes[next];
                total += steps[next];
                next++;
            }
            total += slope * (t2 - at);
            at = t2;
            return total;
        }

        /** Room for the rounding a sum taken in another order can differ by. */
        static double slack(double bound, double capacity) {
            return 1e-9 * (Math.abs(bound) + Math.abs(capacity) + 1.0);
        }

        private void add(double time, double slopeChange, double step) {
            times[size] = time;
            slopes[size] = slopeChange;
            steps[size] = step;
            size++;
        }

        /** Sorts the breakpoints by time; a handful per task, so an insertion sort below a small size. */
        private void sort(int low, int high) {
            while (high - low > 16) {
                double pivot = times[(low + high) >>> 1];
                int i = low, j = high;
                while (i <= j) {
                    while (times[i] < pivot) i++;
                    while (times[j] > pivot) j--;
                    if (i <= j) swap(i++, j--);
                }
                if (j - low < high - i) {
                    sort(low, j);
                    low = i;
                } else {
                    sort(i, high);
                    high = j;
                }
            }
            for (int i = low + 1; i <= high; i++) {
                for (int j = i; j > low && times[j - 1] > times[j]; j--) swap(j - 1, j);
            }
        }

        private void swap(int i, int j) {
            double time = times[i];
            times[i] = times[j];
            times[j] = time;
            double change = slopes[i];
            slopes[i] = slopes[j];
            slopes[j] = change;
            double step = steps[i];
            steps[i] = steps[j];
            steps[j] = step;
        }
    }

    /** The tasks that actually consumed any of the window, which are the ones worth citing. */
    private static Set<Integer> contributors(double[] work) {
        Set<Integer> contributors = new LinkedHashSet<>();
        for (int k = 0; k < work.length; k++) {
            if (work[k] > 0.0) contributors.add(k);
        }
        return contributors;
    }

    /** {@code values} sorted with duplicates dropped -- tasks routinely share a bound. */
    private static double[] distinctSorted(double[] values) {
        Arrays.sort(values);
        int kept = 0;
        for (int i = 0; i < values.length; i++) {
            if (i == 0 || values[i] != values[i - 1]) values[kept++] = values[i];
        }
        return Arrays.copyOf(values, kept);
    }
}
