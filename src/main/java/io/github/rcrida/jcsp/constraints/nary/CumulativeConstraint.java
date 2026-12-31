package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainEvent;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Singular;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * An n-ary constraint that bounds resource usage over time: at every instant, the sum of
 * resources consumed by concurrently executing tasks must not exceed {@link #limit}.
 * Task {@code i} executes during {@code [start[i], start[i] + duration[i])}.
 * <p>
 * Start-time variables may be backed by either {@link io.github.rcrida.jcsp.domains.IntRangeDomain}
 * (integer scheduling) or {@link IntervalDomain} (continuous scheduling). Durations, resources,
 * and the capacity limit are stored as {@code double} in both cases.
 * <p>
 * Beyond the basic satisfiability check, {@link #propagate} implements a timetabling
 * propagator: it identifies each task's <em>compulsory part</em> (the interval that must
 * be occupied regardless of the final start time), builds a mandatory-resource profile via
 * an event-based step function, and tightens each start-time domain to exclude positions
 * that would exceed the capacity. Energetic reasoning then catches a group of tasks that
 * collectively overload a shared window even when no <em>pair</em> of their compulsory parts
 * conflicts, and tightens starts against it; {@link #energyOverload}'s check is the part of it
 * {@link #explainInfeasible} cites from.
 * <p>
 * Equivalent to MiniZinc's {@code cumulative(start, duration, resource, limit)} constraint.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class CumulativeConstraint extends NaryConstraint implements Propagatable {
    @Singular("start")    private final List<Variable<?>> starts;
    @Singular("duration") private final List<Double> durations;
    @Singular("resource") private final List<Double> resources;
    private final double limit;

    /** Integer overload — backward-compatible with existing call sites. */
    public static CumulativeConstraint of(@NonNull List<Variable<Integer>> starts,
                                          @NonNull List<Integer> durations,
                                          @NonNull List<Integer> resources,
                                          int limit) {
        assert starts.size() == durations.size() && starts.size() == resources.size()
                : "starts, durations and resources must have equal length";
        var b = CumulativeConstraint.builder().limit(limit);
        starts.forEach(v -> b.variable(v).start(v));
        durations.forEach(d -> b.duration(d.doubleValue()));
        resources.forEach(r -> b.resource(r.doubleValue()));
        return b.build();
    }

    /** Double overload — for {@link IntervalDomain} start variables. */
    public static CumulativeConstraint of(@NonNull List<Variable<Double>> starts,
                                          @NonNull List<Double> durations,
                                          @NonNull List<Double> resources,
                                          double limit) {
        assert starts.size() == durations.size() && starts.size() == resources.size()
                : "starts, durations and resources must have equal length";
        var b = CumulativeConstraint.builder().limit(limit);
        starts.forEach(v -> b.variable(v).start(v));
        durations.forEach(b::duration);
        resources.forEach(b::resource);
        return b.build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        int n = starts.size();
        List<double[]> events = new ArrayList<>(2 * n);
        for (int i = 0; i < n; i++) {
            var sv = assignment.getValue((Variable<Number>) (Variable<?>) starts.get(i));
            if (sv.isEmpty()) return true; // optimistic for partial assignments
            double s = sv.get().doubleValue();
            events.add(new double[]{s,                         +resources.get(i)});
            events.add(new double[]{s + durations.get(i),     -resources.get(i)});
        }
        events.sort((a, b) -> {
            int cmp = Double.compare(a[0], b[0]);
            return cmp != 0 ? cmp : Double.compare(a[1], b[1]); // releases before claims at same time
        });
        double running = 0;
        for (double[] e : events) {
            running += e[1];
            if (running > limit) return false;
        }
        return true;
    }

    /**
     * Event-based timetabling propagator. Computes mandatory resource usage (compulsory parts),
     * finds overloaded intervals in each task's exclusive profile, and tightens each start-time
     * domain to exclude positions that would cause overload.
     * <p>
     * Works for both integer ({@link IntRangeDomain}) and continuous ({@link IntervalDomain})
     * start variables. For integer domains the algorithm is equivalent to the classic array-based
     * approach; for continuous domains it uses exact double arithmetic throughout. An integer start
     * also loses the starts strictly inside its window that the exclusive profile forbids, which
     * bounds alone leave for search to try and reject one at a time.
     *
     * @param domains current variable domains
     * @return updated domains for start variables whose bounds were tightened or holes removed,
     *         or {@link Optional#empty()} if the constraint is infeasible
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(
            @NonNull Map<Variable<?>, Domain<?>> domains) {
        int n = starts.size();
        double[] est = new double[n];
        double[] lst = new double[n];
        for (int i = 0; i < n; i++) {
            var dom = (Domain<Number>) (Domain<?>) domains.get(starts.get(i));
            est[i] = NumericBounds.min(dom);
            lst[i] = NumericBounds.max(dom);
        }
        List<double[]> events = buildEvents(est, lst);

        // Global overload check (timetabling: compulsory-part events only)
        double running = 0;
        for (double[] e : events) {
            running += e[1];
            if (running > limit) return Optional.empty();
        }

        // Tighten each task's start window
        double[] newEst = est.clone();
        double[] newLst = lst.clone();
        List<List<double[]>> holes = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            var window = taskWindow(i, est, lst, events);
            if (!window.feasible()) return Optional.empty();
            newEst[i] = window.newEst();
            newLst[i] = window.newLst();
            holes.add(window.holes());
        }

        // Energetic reasoning, over the bounds timetabling just tightened -- the pass that acts
        // where no task has a compulsory part and timetabling above can say nothing at all.
        var energetic = CumulativePropagation.energetic(tasks(newEst, newLst));
        if (!energetic.feasible()) return Optional.empty();

        // narrow (rather than rebuilding a range from the new bounds) so a start domain that had
        // values removed from its interior keeps them removed, and so an energetic bound landing
        // between two integers still excludes the value it rules out.
        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int i = 0; i < n; i++) {
            Domain<Number> start = (Domain<Number>) (Domain<?>) domains.get(starts.get(i));
            if (!NumericBounds.narrowInto(updated, starts.get(i), start, energetic.est()[i], energetic.lst()[i])) {
                return Optional.empty();
            }
            if (!holes.get(i).isEmpty() && !punchHoles(updated, starts.get(i), holes.get(i), domains)) {
                return Optional.empty();
            }
        }
        return Optional.of(updated);
    }

    /**
     * Removes from an integer start's domain, as {@code updated} or else {@code domains} holds it,
     * every start inside one of {@code holes}' open ranges; whether any start is left. A continuous
     * start keeps its interval.
     */
    @SuppressWarnings("unchecked")
    private static boolean punchHoles(Map<Variable<?>, Domain<?>> updated, Variable<?> start, List<double[]> holes,
                                      Map<Variable<?>, Domain<?>> domains) {
        Domain<?> current = updated.containsKey(start) ? updated.get(start) : domains.get(start);
        if (!(current instanceof NumericDiscreteDomain<?> numeric)) return true;
        DiscreteDomain<Integer> discrete = (DiscreteDomain<Integer>) current;
        double min = numeric.getMin().doubleValue(), max = numeric.getMax().doubleValue();
        DiscreteDomain.Builder<Integer> builder = null;
        for (double[] hole : holes) {
            int from = (int) Math.max(Math.floor(hole[0]) + 1, min);
            int to = (int) Math.min(Math.ceil(hole[1]) - 1, max);
            for (int value = from; value <= to; value++) {
                if (!discrete.contains(value)) continue;
                if (builder == null) builder = discrete.toBuilder();
                builder.delete(value);
            }
        }
        if (builder == null) return true;
        DiscreteDomain<Integer> punched = builder.build();
        if (punched.isEmpty()) return false;
        updated.put(start, punched);
        return true;
    }

    /**
     * Builds compulsory-part events {@code [time, delta_resource, task_index]}, sorted with
     * releases before claims at the same time. Task {@code i} has a compulsory part
     * {@code [lst[i], est[i]+d[i])} — and so contributes events — only when
     * {@code lst[i] < est[i]+d[i]}.
     */
    private List<double[]> buildEvents(double[] est, double[] lst) {
        List<double[]> events = new ArrayList<>();
        for (int i = 0; i < est.length; i++) {
            double compEnd = est[i] + durations.get(i);
            if (lst[i] < compEnd) {
                events.add(new double[]{lst[i],  +resources.get(i), i});
                events.add(new double[]{compEnd, -resources.get(i), i});
            }
        }
        events.sort((a, b) -> {
            int cmp = Double.compare(a[0], b[0]);
            return cmp != 0 ? cmp : Double.compare(a[1], b[1]); // releases before claims at same time
        });
        return events;
    }

    /**
     * Direct task-interval enumeration of the cumulative <em>overload</em> rule -- the
     * energy-weighted generalisation of {@link DisjunctiveConstraint#edgeFind}'s overload check,
     * not its bound-tightening edge-finding rule (see below for why that half is deliberately not
     * attempted here). For a task set {@code Θ} built from tasks whose current bounds place them
     * entirely inside a shared window (every {@code k∈Θ} has {@code est[k] >= est(Θ)} and
     * {@code lct[k] <= lct(Θ)}, where {@code est(Θ)}/{@code lct(Θ)} are Θ's own running min/max as
     * it grows), each such task is necessarily scheduled entirely within {@code [est(Θ), lct(Θ))}
     * regardless of where exactly within its own window it lands. Θ's tasks therefore collectively
     * require {@code energy(Θ) = Σ duration[k]*resource[k]} somewhere inside a window of capacity
     * {@code limit*(lct(Θ)-est(Θ))} -- exceeding it is a direct infeasibility, even when no
     * <em>pair</em> of their compulsory parts conflicts (timetabling's own blind spot).
     * <p>
     * {@link #propagate} does not run it: energetic reasoning, on bounds timetabling has only
     * tightened, tries the window from Θ's least earliest start to its greatest latest end and
     * counts each of Θ's tasks in full, so it fails wherever this does. {@link #explainInfeasible}
     * runs it to cite the tasks of an overloaded Θ. Reduces exactly to
     * {@link DisjunctiveConstraint#edgeFind}'s overload rule when every {@code resource} and
     * {@code limit} is {@code 1}.
     * <p>
     * Same {@code O(n³)} task-interval enumeration style as {@link DisjunctiveConstraint#edgeFind}
     * (not the optimised {@code O(n)}/{@code O(n log n)} sweep formulations in the literature —
     * same tradeoff {@code DisjunctiveConstraint} already made, revisit only if profiling on a
     * real instance shows this enumeration itself as the bottleneck): outer loop fixes an
     * {@code est} threshold, inner loop grows {@code Θ} by increasing {@code lct} among tasks
     * meeting that threshold.
     * <p>
     * Deliberately does <em>not</em> attempt the bound-tightening half of cumulative edge-finding
     * (pushing an external task {@code j}'s {@code est} the way {@link
     * DisjunctiveConstraint#edgeFind} does for the disjunctive case): that rule's standard proof
     * relies on {@code j} either finishing entirely before {@code Θ}'s window or starting entirely
     * after it, which is exact only when no two tasks can ever coexist on the resource (the
     * disjunctive special case, {@code limit=1}) -- in general cumulative scheduling {@code j} can
     * legitimately overlap {@code Θ}'s window as long as combined usage stays under {@code limit},
     * so that argument doesn't carry over without a separately, carefully re-derived (or
     * faithfully ported, algorithm-and-all) theorem. Left as explicit future work rather than
     * risking a plausible-looking but unsound port.
     *
     * @return the task indices of an overloaded {@code Θ}, or {@link Optional#empty()} if none is found
     */
    Optional<Set<Integer>> energyOverload(double[] est, double[] lct) {
        int n = est.length;
        Integer[] estOrder = IntStream.range(0, n).boxed().toArray(Integer[]::new);
        Arrays.sort(estOrder, Comparator.comparingDouble(i -> est[i]));

        for (int ii = 0; ii < n; ii++) {
            double threshold = est[estOrder[ii]];
            List<Integer> candidates = new ArrayList<>();
            for (int k = 0; k < n; k++) {
                if (est[k] >= threshold) candidates.add(k);
            }
            candidates.sort(Comparator.comparingDouble(k -> lct[k]));

            double sumEnergy = 0;
            double maxLct = Double.NEGATIVE_INFINITY;
            double minEst = Double.POSITIVE_INFINITY;
            List<Integer> thetaSoFar = new ArrayList<>();
            for (int k : candidates) {
                sumEnergy += durations.get(k) * resources.get(k);
                maxLct = Math.max(maxLct, lct[k]);
                minEst = Math.min(minEst, est[k]);
                thetaSoFar.add(k);
                if (sumEnergy > limit * (maxLct - minEst)) {
                    return Optional.of(new LinkedHashSet<>(thetaSoFar));
                }
            }
        }
        return Optional.empty();
    }

    /** This constraint's fixed per-task constants, as the arrays {@link CumulativePropagation} takes. */
    private static double[] toArray(List<Double> values) {
        double[] array = new double[values.size()];
        for (int i = 0; i < array.length; i++) array[i] = values.get(i);
        return array;
    }

    /**
     * Fixed sizes leave nothing for {@link CumulativePropagation.Tasks#minEnergies} to recover --
     * {@code duration * resource} is already exact, and the maximum duration is the duration.
     */
    private CumulativePropagation.Tasks tasks(double[] est, double[] lst) {
        double[] d = toArray(durations);
        double[] r = toArray(resources);
        double[] energy = new double[d.length];
        for (int i = 0; i < d.length; i++) energy[i] = d[i] * r[i];
        return new CumulativePropagation.Tasks(est, lst, d, r, d, energy, limit, Double.POSITIVE_INFINITY);
    }

    /**
     * The tightened start-time window computed for one task, or {@code feasible=false} when none
     * exists, and the open ranges of starts inside it that the exclusive profile still forbids: the
     * timetable's holes, which its bounds alone cannot express.
     */
    private record TaskWindow(boolean feasible, double newEst, double newLst, List<double[]> holes) {}

    /**
     * Builds task {@code i}'s exclusive resource profile (every other task's compulsory-part
     * events) and walks it to find the tightened {@code [newEst, newLst]} start window, exactly as
     * {@link #propagate} did inline. Returns {@code feasible=false} when the forward scan advances
     * {@code newEst} past {@code lst[i]} — no start remains that keeps task {@code i} within
     * capacity given everyone else's mandatory usage.
     */
    private TaskWindow taskWindow(int i, double[] est, double[] lst, List<double[]> events) {
        double di = durations.get(i);
        double ri = resources.get(i);
        double slack = limit - ri; // exclusive profile must not exceed this

        // Exclusive event list: all events except task i's own compulsory contribution
        List<double[]> exEvents = new ArrayList<>(events.size());
        for (double[] e : events) {
            if ((int) e[2] != i) exEvents.add(e);
        }

        // Walk exclusive profile to find intervals [a, b) where runEx > slack.
        // Initialize overload state before any events (handles slack < 0 case where ri > limit).
        List<double[]> overloaded = new ArrayList<>();
        double runEx = 0;
        double overloadStart = runEx > slack ? Double.NEGATIVE_INFINITY : Double.NaN;
        for (double[] e : exEvents) {
            boolean wasOver = runEx > slack;
            runEx += e[1];
            boolean isOver = runEx > slack;
            if (!wasOver && isOver) {
                overloadStart = e[0];
            } else if (wasOver && !isOver) {
                overloaded.add(new double[]{overloadStart, e[0]});
                overloadStart = Double.NaN;
            }
        }
        if (!Double.isNaN(overloadStart)) {
            // Profile still overloaded after all events (e.g. ri > limit)
            overloaded.add(new double[]{overloadStart, Double.POSITIVE_INFINITY});
        }

        // Task at s occupies [s, s+d). It conflicts with overloaded [a, b) iff
        // s+d > a and s < b, i.e., s > a-d and s < b → forbidden start range: (a-d, b).

        // Forward scan: find new EST by advancing past forbidden start windows
        double newEst = est[i];
        boolean changed = true;
        while (changed) {
            changed = false;
            for (double[] ov : overloaded) {
                if (newEst > ov[0] - di && newEst < ov[1]) {
                    newEst = ov[1];
                    changed = true;
                }
            }
        }
        if (newEst > lst[i]) return new TaskWindow(false, newEst, lst[i], List.of());

        // Backward scan: find new LST by retreating before forbidden start windows
        double newLst = lst[i];
        changed = true;
        while (changed) {
            changed = false;
            for (double[] ov : overloaded) {
                if (newLst > ov[0] - di && newLst < ov[1]) {
                    newLst = ov[0] - di;
                    changed = true;
                }
            }
        }
        // A forbidden range strictly between the new bounds leaves a hole the bounds can't express.
        List<double[]> holes = new ArrayList<>();
        for (double[] ov : overloaded) {
            double from = ov[0] - di, to = ov[1];
            if (to > newEst && from < newLst) holes.add(new double[]{from, to});
        }
        return new TaskWindow(true, newEst, newLst, holes);
    }

    /**
     * On infeasibility, rebuilds the same bounds and events as {@link #propagate} (no threading
     * needed: unlike {@link DiffnConstraint} or {@link GlobalCardinalityConstraint}, every task's
     * {@code est}/{@code lst} is read once from the given {@code domains} and never narrowed
     * mid-computation) to find the same failing check, then attributes the conflict to every task
     * whose compulsory part contributed to it, via {@link Propagatable#allSingletonReason}:
     * <ul>
     *   <li><b>Global overload</b>: every task with a non-empty compulsory part contributed an
     *       event to the running-sum check, so all of them are cited together.</li>
     *   <li><b>Energy overload</b> ({@link #energyOverload}): every task in the overloaded
     *       task-interval {@code Θ} it reports.</li>
     *   <li><b>Per-task exclusive-profile failure</b> (task {@code i} has no feasible start left):
     *       task {@code i} itself, plus every <em>other</em> task with a non-empty compulsory part
     *       (exactly the tasks whose events built the exclusive profile {@code i} was checked
     *       against).</li>
     * </ul>
     * Citing only a subset (e.g. skipping a non-singleton compulsory-part task) would be unsound:
     * that task could still narrow to a different value within its current domain and avoid the
     * conflict, so the full set must be singleton before any reason is returned — the same
     * lesson learned from {@link DiffnConstraint}'s joint mandatory-overlap condition.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        int n = starts.size();
        double[] est = new double[n];
        double[] lst = new double[n];
        for (int i = 0; i < n; i++) {
            var dom = (Domain<Number>) (Domain<?>) domains.get(starts.get(i));
            est[i] = NumericBounds.min(dom);
            lst[i] = NumericBounds.max(dom);
        }
        List<double[]> events = buildEvents(est, lst);

        Set<Variable<?>> compulsoryVars = new HashSet<>();
        for (double[] e : events) compulsoryVars.add(starts.get((int) e[2]));

        double running = 0;
        for (double[] e : events) {
            running += e[1];
            if (running > limit) {
                return GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(compulsoryVars, domains));
            }
        }

        double[] lct = new double[n];
        for (int i = 0; i < n; i++) lct[i] = lst[i] + durations.get(i);
        Optional<Set<Integer>> overloadedTheta = energyOverload(est, lct);
        if (overloadedTheta.isPresent()) {
            Set<Variable<?>> culprits = new LinkedHashSet<>();
            for (int idx : overloadedTheta.get()) culprits.add(starts.get(idx));
            return GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(culprits, domains));
        }

        double[] newEst = est.clone();
        double[] newLst = lst.clone();
        for (int i = 0; i < n; i++) {
            TaskWindow window = taskWindow(i, est, lst, events);
            if (!window.feasible()) {
                Set<Variable<?>> culprits = new HashSet<>(compulsoryVars);
                culprits.add(starts.get(i));
                return GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(culprits, domains));
            }
            newEst[i] = window.newEst();
            newLst[i] = window.newLst();
        }

        var energetic = CumulativePropagation.energetic(tasks(newEst, newLst));
        if (!energetic.feasible()) {
            Set<Variable<?>> culprits = new LinkedHashSet<>();
            for (int idx : energetic.overloaded()) culprits.add(starts.get(idx));
            return GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(culprits, domains));
        }
        return Optional.empty();
    }

    @Override
    public String getRelation() {
        String limitStr = (double) (long) limit == limit
                ? String.valueOf((long) limit) : String.valueOf(limit);
        return "cumulative(limit=" + limitStr + ", tasks=" + starts.size() + ")";
    }

    /**
     * {@inheritDoc} {@link #propagate} reads each start only through its least and greatest value,
     * so a value removed from inside a start's domain, its own holes included, gives it nothing.
     */
    @Override
    public int wakeEvents(@NonNull Variable<?> variable) {
        return DomainEvent.MIN | DomainEvent.MAX;
    }

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.CUBIC;
    }
}
