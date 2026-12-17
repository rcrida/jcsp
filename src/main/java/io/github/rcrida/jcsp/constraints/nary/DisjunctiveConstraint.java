package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.NumericBounds;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.EqualsAndHashCode;
import lombok.Singular;
import lombok.experimental.SuperBuilder;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * A unary-resource ("disjunctive") scheduling constraint: no two tasks may overlap. Task
 * {@code i} executes during {@code [start[i], start[i] + duration[i])}. Equivalent to
 * {@link CumulativeConstraint} with every resource requirement and the capacity {@code limit}
 * fixed to {@code 1} — but implemented with a strictly stronger propagator: {@link
 * CumulativeConstraint#propagate} only performs timetabling (compulsory-part overlap detection),
 * which contributes nothing until tasks' domains have already narrowed enough for compulsory
 * parts to exist. This class additionally implements two of the standard unary-resource filtering
 * rules, both reasoning about groups of tasks' combined time windows rather than individual
 * compulsory parts, and so able to tighten bounds even when no task has a compulsory part at all:
 * <ul>
 *   <li><b>overload checking</b> and <b>edge-finding</b> (Carlier &amp; Pinson 1989; Baptiste, Le
 *       Pape &amp; Nuijten 2001; Vilim 2007) — see {@link #edgeFind};</li>
 *   <li><b>detectable precedences</b> (Vilim 2004) — see {@link #detectablePrecedences}.</li>
 * </ul>
 * Neither rule subsumes the other, so {@link #tighten} runs both against the same bounds and keeps
 * the tightest window each task gets. The remaining rule of the standard set, <em>not-first/
 * not-last</em>, is deliberately absent rather than merely missing: it was implemented under two
 * different {@code Θ} enumerations and reverted both times, changing no outcome anywhere in the
 * XCSP3 corpus while costing 22-35% of node throughput on {@code Taillard-js-015-15-0}. See
 * ADR-0018 before implementing it a third time.
 * <p>
 * Discrete ({@link io.github.rcrida.jcsp.domains.IntRangeDomain}) start-time variables only —
 * unlike {@link CumulativeConstraint}, this has no continuous ({@link
 * io.github.rcrida.jcsp.domains.IntervalDomain}) sibling overload: with no {@code limit}/{@code
 * resources} parameter to disambiguate on (fixed at 1), an {@code Integer}/{@code Double} pair of
 * {@code of(...)} overloads would erase to identical signatures (JLS 8.4.2), the same pitfall
 * {@link LinearBooleanBoundConstraint}/{@link io.github.rcrida.jcsp.constraints.nary.DiffnVariableConstraint}
 * were named apart to avoid. No real use case in this codebase needs continuous disjunctive
 * scheduling; {@code cumulativeConstraint(..., 1)} remains available (with weaker propagation)
 * for anyone who does.
 */
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
public class DisjunctiveConstraint extends NaryConstraint implements Propagatable {
    @Singular("start")    private final List<Variable<Integer>> starts;
    @Singular("duration") private final List<Integer> durations;

    public static DisjunctiveConstraint of(@NonNull List<Variable<Integer>> starts,
                                           @NonNull List<Integer> durations) {
        assert starts.size() == durations.size() : "starts and durations must have equal length";
        var b = DisjunctiveConstraint.builder();
        starts.forEach(v -> b.variable(v).start(v));
        durations.forEach(b::duration);
        return b.build();
    }

    /**
     * Sorts assigned tasks by start time and checks only consecutive pairs for overlap — sufficient
     * to detect any overlap, not just adjacent ones: if two non-adjacent intervals in start-sorted
     * order overlapped, the interval immediately after the first would necessarily start before the
     * first's end too, so some adjacent pair would already have failed the check.
     */
    @Override
    public boolean isSatisfiedBy(@NonNull Valuation assignment) {
        int n = starts.size();
        List<int[]> intervals = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Optional<Integer> sv = assignment.getValue(starts.get(i));
            if (sv.isEmpty()) return true; // optimistic for partial assignments
            int s = sv.get();
            intervals.add(new int[]{s, s + durations.get(i)});
        }
        intervals.sort(Comparator.comparingInt(iv -> iv[0]));
        for (int i = 1; i < intervals.size(); i++) {
            if (intervals.get(i)[0] < intervals.get(i - 1)[1]) return false;
        }
        return true;
    }

    /**
     * Runs {@link #tighten} over the current bounds and narrows every task whose window it moved,
     * via {@link NumericBounds#narrow}. A task whose combined {@code [est, lst]} window becomes
     * empty (rather than a pass detecting an overload on its own) signals infeasibility from the
     * <em>interaction</em> of the passes.
     */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Map<Variable<?>, Domain<?>>> propagate(@NonNull Map<Variable<?>, Domain<?>> domains) {
        int n = starts.size();
        TaskBounds bounds = readBounds(domains);
        Tightened tightened = tighten(bounds);
        if (tightened.overloaded() != null) return Optional.empty();

        Map<Variable<?>, Domain<?>> updated = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int newEst = tightened.est()[i];
            int newLst = tightened.lst()[i];
            if (newEst > newLst) return Optional.empty();
            if (newEst != bounds.est()[i] || newLst != bounds.lst()[i]) {
                Variable<Integer> variable = starts.get(i);
                Domain<Integer> dom = (Domain<Integer>) domains.get(variable);
                if (!NumericBounds.narrowInto(updated, variable, dom, newEst, newLst)) return Optional.empty();
            }
        }
        return Optional.of(updated);
    }

    /** One task's-eye view of {@code domains}, as every pass below consumes it. */
    private record TaskBounds(int[] est, int[] lst, int[] dur, int[] lct) {}

    /**
     * Reads each task's window out of {@code domains}. {@code lct} is {@code lst + duration}, the
     * form the rules are stated in.
     */
    @SuppressWarnings("unchecked")
    private TaskBounds readBounds(Map<Variable<?>, Domain<?>> domains) {
        int n = starts.size();
        int[] est = new int[n];
        int[] lst = new int[n];
        int[] dur = new int[n];
        int[] lct = new int[n];
        for (int i = 0; i < n; i++) {
            Domain<Integer> dom = (Domain<Integer>) domains.get(starts.get(i));
            est[i] = (int) NumericBounds.min(dom);
            lst[i] = (int) NumericBounds.max(dom);
            dur[i] = durations.get(i);
            lct[i] = lst[i] + dur[i];
        }
        return new TaskBounds(est, lst, dur, lct);
    }

    /**
     * Every pass's combined verdict: either an overloaded task-index set, or the tightest
     * {@code [est, lst]} window each task admits. Exactly one of {@link #overloaded} and the two
     * bound arrays is populated.
     */
    private record Tightened(@Nullable Set<Integer> overloaded, int[] est, int[] lst) {}

    /**
     * Runs both filtering rules in both time directions over one set of task bounds, and takes the
     * tightest window each produced for each task.
     * <p>
     * {@link #edgeFind} and {@link #detectablePrecedences} are complementary -- neither subsumes
     * the other (see {@link #detectablePrecedences}'s own worked example for a bound only it
     * finds) -- so both run against the <em>same</em> input bounds rather than in sequence. Their
     * joint fixpoint is reached by {@link io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency}
     * re-running this constraint, not by iterating here.
     * <p>
     * Each rule runs once forwards and once on the time-reversed instance -- {@code est ← -lct},
     * {@code lct ← -est} -- so the mirror rules tightening {@code lst} need no separately derived
     * algorithm; see {@link #edgeFind}'s own Javadoc.
     * <p>
     * Shared by {@link #propagate} and {@link #explainInfeasible} so the set of rules, and the
     * order they combine in, is stated once: an explanation derived from fewer rules than the
     * propagation that rejected the node would be weaker than it needs to be, and one derived
     * from more would cite tasks the rejection never consulted.
     */
    private static Tightened tighten(TaskBounds bounds) {
        int[] est = bounds.est();
        int[] lst = bounds.lst();
        int[] dur = bounds.dur();
        int[] lct = bounds.lct();
        int n = est.length;

        EdgeFindResult forward = edgeFind(est, lct, dur);
        if (forward.infeasible()) return new Tightened(forward.culprits(), est, lst);
        int[] forwardPrecedences = detectablePrecedences(est, lct, dur);

        int[] revEst = new int[n];
        int[] revLct = new int[n];
        for (int i = 0; i < n; i++) {
            revEst[i] = -lct[i];
            revLct[i] = -est[i];
        }
        int[] backwardEdge = tightenedEst(revEst, revLct, dur);
        int[] backwardPrecedences = detectablePrecedences(revEst, revLct, dur);

        int[] newEst = new int[n];
        int[] newLst = new int[n];
        for (int i = 0; i < n; i++) {
            newEst[i] = Math.max(est[i], Math.max(forward.newEst()[i], forwardPrecedences[i]));
            newLst[i] = Math.min(lst[i], Math.min(-backwardEdge[i] - dur[i], -backwardPrecedences[i] - dur[i]));
        }
        return new Tightened(null, newEst, newLst);
    }

    /**
     * Re-derives the same {@link #tighten} passes {@link #propagate} did (no state threaded
     * between the two calls, matching {@link CumulativeConstraint#explainInfeasible}'s own
     * from-scratch re-derivation): if a pass itself reported an overloaded task set, that set
     * is the culprit. Otherwise re-checks the same combined {@code [est, lst]} window per task
     * {@link #propagate} computes — if some task's combined {@code est > lst} (the passes'
     * bounds interacting rather than any one alone overloading), cites every task in this constraint
     * rather than tracking which sub-groups each pass's bound came from, a deliberately simpler
     * (still sound, only less tight) fallback. If neither condition holds (this constraint is
     * actually feasible against {@code domains} — a real case, not just a defensive check: this
     * method must be safe to call standalone, not only after {@link #propagate} itself returned
     * infeasible), returns {@link Optional#empty()}. Either way a culprit set is cited,
     * {@link RangeNogoodConstraint#fromCurrentBounds} is tried first (sound without requiring any
     * cited task to be singleton), falling back to {@link GroundNogoodConstraint} via {@link
     * Propagatable#allSingletonReason} only when a cited domain can't be soundly cited as a range.
     */
    @Override
    public Optional<NogoodConstraint> explainInfeasible(@NonNull Map<Variable<?>, Domain<?>> domains) {
        int n = starts.size();
        Tightened tightened = tighten(readBounds(domains));
        if (tightened.overloaded() != null) {
            return citeCulprits(indicesToVariables(tightened.overloaded()), domains);
        }
        for (int i = 0; i < n; i++) {
            if (tightened.est()[i] > tightened.lst()[i]) return citeCulprits(getVariables(), domains);
        }
        return Optional.empty();
    }

    /**
     * Runs {@link #edgeFind} and returns its tightened {@code est} array directly, relying on it
     * never reporting infeasible. Valid only once a <em>separate</em> {@link #edgeFind} call (the
     * forward-direction one, in both {@link #propagate} and {@link #explainInfeasible}) has already
     * confirmed no task-interval is overloaded: since the overload rule (as derived in {@link
     * #edgeFind}'s own Javadoc) is symmetric under the same time-reversal used to get from forward
     * to backward — {@code minEst(Θ) + p(Θ) > maxLct(Θ)} names the exact same real quantities either
     * way — a direction that already ran clean guarantees the other direction's own overload check
     * can never trigger either. Not asserted (unlike this class's caller-facing {@link #of}
     * precondition): this is an internal algorithmic invariant established by the derivation above,
     * not a contract a caller could violate, the same posture {@link CumulativeConstraint}'s own
     * internal helpers take toward properties their own Javadoc argues for rather than checks at
     * runtime. Named for what it's used for (the backward/{@code lst}-tightening pass) rather than
     * being a second, differently-scoped copy of {@link #edgeFind} itself.
     */
    private static int[] tightenedEst(int[] est, int[] lct, int[] dur) {
        return edgeFind(est, lct, dur).newEst();
    }

    private Set<Variable<?>> indicesToVariables(Set<Integer> indices) {
        Set<Variable<?>> vars = new LinkedHashSet<>();
        for (int idx : indices) vars.add(starts.get(idx));
        return vars;
    }

    private static Optional<NogoodConstraint> citeCulprits(Collection<? extends Variable<?>> culprits,
                                                            Map<Variable<?>, Domain<?>> domains) {
        return RangeNogoodConstraint.fromCurrentBounds(culprits, domains)
                .or(() -> GroundNogoodConstraint.fromReason(Propagatable.allSingletonReason(culprits, domains)));
    }

    /** The result of one {@link #edgeFind} sweep: either an infeasible task-index set, or tightened {@code est} values. */
    private record EdgeFindResult(boolean infeasible, int[] newEst, Set<Integer> culprits) {
        static EdgeFindResult infeasible(Set<Integer> culprits) { return new EdgeFindResult(true, null, culprits); }
        static EdgeFindResult feasible(int[] newEst) { return new EdgeFindResult(false, newEst, null); }
    }

    /**
     * Direct task-interval enumeration edge-finding (Vilim 2007's "Edge-Finding Rule", O(n³)
     * worst case — not the fully-optimized O(n log n) Θ-Λ-tree algorithm; see this class's own
     * top-level Javadoc reference list). For a task set {@code Θ}, define {@code est(Θ)} = min
     * {@code est} over {@code Θ}, {@code lct(Θ)} = max {@code lct} over {@code Θ}, {@code p(Θ)} =
     * sum of durations over {@code Θ}.
     * <p>
     * <b>Overload rule</b>: if {@code est(Θ) + p(Θ) > lct(Θ)} for any {@code Θ}, infeasible — {@code
     * Θ}'s own tasks can't fit in their combined window.
     * <p>
     * <b>Edge-finding rule</b>: for {@code Θ} and task {@code j ∉ Θ} with {@code est_j ≥ est(Θ)}, if
     * {@code est(Θ) + p(Θ) + p_j > lct(Θ)}, then {@code j} cannot finish by {@code lct(Θ)} alongside
     * every task of {@code Θ}, forcing {@code est_j ← max(est_j, est(Θ) + p(Θ))}.
     * <p>
     * Only "task-interval" {@code Θ}s — of the form {@code {k : est_k ≥ est_i, lct_k ≤ lct_l}} for
     * some pair of tasks {@code i, l} — can ever produce the tightest bound (a standard result in
     * the edge-finding literature), so it suffices to enumerate {@code O(n²)} such sets rather than
     * all {@code 2ⁿ} subsets: the outer loop fixes an {@code est} threshold (one of the {@code n}
     * tasks' own {@code est} values), the inner loop grows {@code Θ} by increasing {@code lct} among
     * tasks meeting that threshold. The threshold only <em>restricts the candidate set</em> though —
     * the actual {@code est(Θ)}/{@code lct(Θ)} used in both rules above is {@code Θ}'s own running
     * min/max as it grows, not the threshold itself (using the threshold directly there would be
     * unsound whenever {@code Θ} doesn't yet contain the task that defined it).
     * <p>
     * <b>Worked example</b> (edge-finding tightening a bound timetabling alone never could, since no
     * task here has a compulsory part at all): three duration-3 tasks, task 1 and 2 both with window
     * {@code [0,6)}, task 3 with window {@code [0,9)}. {@code Θ={1,2}}: {@code est(Θ)=0, p(Θ)=6,
     * lct(Θ)=6} — not overloaded alone. But task 3 has {@code est_3=0 ≥ est(Θ)=0}, and
     * {@code est(Θ)+p(Θ)+p_3 = 9 > lct(Θ)=6}, forcing {@code est_3 ← max(0, 0+6) = 6}.
     * <p>
     * Called twice by {@link #propagate}/{@link #explainInfeasible} — once directly (tightening
     * {@code est}), once on a time-reversed instance (tightening {@code lst}): reversing lets the
     * same forward rule derive the mirror "{@code j} must finish before {@code Θ} starts" bound
     * without a second, separately-derived algorithm.
     *
     * @param est current earliest-start times
     * @param lct current latest-completion times ({@code lst + duration})
     * @param dur fixed task durations
     */
    private static EdgeFindResult edgeFind(int[] est, int[] lct, int[] dur) {
        int n = est.length;
        int[] newEst = est.clone();
        // Both orders are loop-invariant, so both are built once per call. The lct order used to
        // be re-derived inside the outer loop -- a fresh boxed list sorted by a comparator on
        // every one of the n iterations -- which JFR put at 23.9% of a Taillard-js-015-15-0
        // solve. Filtering the single pre-sorted order by the est threshold yields exactly the
        // same candidate sequence, ties included.
        int[] estOrder = orderedBy(est);
        int[] lctOrder = orderedBy(lct);
        boolean[] inTheta = new boolean[n];

        for (int ii = 0; ii < n; ii++) {
            int threshold = est[estOrder[ii]];
            int sumP = 0;
            int maxLct = Integer.MIN_VALUE;
            int minEst = Integer.MAX_VALUE;
            Arrays.fill(inTheta, false);

            for (int k : lctOrder) {
                if (est[k] < threshold) continue;
                sumP += dur[k];
                maxLct = Math.max(maxLct, lct[k]);
                minEst = Math.min(minEst, est[k]);
                inTheta[k] = true;

                if (minEst + sumP > maxLct) {
                    // Θ in the order it was grown, rebuilt from inTheta rather than accumulated
                    // alongside it: this path runs at most once per call, the other n² times do not.
                    Set<Integer> culprits = new LinkedHashSet<>();
                    for (int c : lctOrder) {
                        if (inTheta[c]) culprits.add(c);
                    }
                    return EdgeFindResult.infeasible(culprits);
                }

                for (int j = 0; j < n; j++) {
                    if (inTheta[j] || est[j] < minEst) continue;
                    if (minEst + sumP + dur[j] > maxLct) {
                        newEst[j] = Math.max(newEst[j], minEst + sumP);
                    }
                }
            }
        }
        return EdgeFindResult.feasible(newEst);
    }

    /**
     * Indices {@code 0..n-1} ordered by {@code keys} ascending, ties by index — exactly what a
     * stable sort of a boxed {@code Integer[]} through {@link Comparator#comparingInt} produces,
     * which is what {@link #edgeFind} used to do twice over. Packs each key into a {@code long}'s
     * high word and the index into its low word, so one primitive {@link Arrays#sort} orders by
     * key and then by index with no boxing and no per-comparison call. Keys here are task times,
     * nowhere near the range where the packing would lose information.
     */
    private static int[] orderedBy(int[] keys) {
        int n = keys.length;
        long[] packed = new long[n];
        for (int i = 0; i < n; i++) {
            packed[i] = ((long) keys[i] << 32) | i;
        }
        Arrays.sort(packed);
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = (int) packed[i];
        }
        return order;
    }

    /**
     * Detectable precedences (Vilim 2004), the rule {@link #edgeFind} structurally cannot express.
     * On a unary resource exactly one of any two tasks runs first, so whenever task {@code i}
     * demonstrably cannot run first — {@code est_i + p_i > lst_j}, i.e. {@code i} could not be
     * finished even by {@code j}'s latest start — the precedence {@code j → i} is forced. Gathering
     * every such {@code j} gives {@code DPrec(i)}, a set that must complete in full before
     * {@code i} starts, so {@code est_i ← max(est_i, ect(DPrec(i)))}.
     * <p>
     * {@code ect(Θ)}, the earliest every task of {@code Θ} can be finished, is
     * {@code max over Ω ⊆ Θ of (est(Ω) + p(Ω))}. As with {@link #edgeFind}'s task intervals the
     * only {@code Ω} that can attain that maximum are the {@code n} suffixes
     * {@code {j ∈ Θ : est_j ≥ t}}, so a single descending-{@code est} scan accumulating {@code p}
     * computes it: at each task the running sum is exactly {@code p} over the tasks whose
     * {@code est} is at least that task's own.
     * <p>
     * <b>Worked example</b>, a bound neither the overload rule nor edge-finding reaches: task A
     * with {@code p=1} in {@code [0,2)}, task B with {@code p=1} in {@code [10,12)}, task C with
     * {@code p=20} in {@code [0,100)}. {@code est_C + p_C = 20} exceeds both {@code lst_A = 1} and
     * {@code lst_B = 11}, so C cannot run before either and {@code DPrec(C) = {A, B}}. B alone
     * cannot finish before 11, so {@code ect({A,B}) = 11} and {@code est_C ← 11}. Edge-finding
     * reaches only 2 here: the task intervals that could tighten C are those with
     * {@code est(Θ) ≤ est_C = 0}, which excludes every {@code Θ} containing B.
     * <p>
     * Excluding {@code i} from its own {@code DPrec} is load-bearing, not hygiene: a task with a
     * compulsory part satisfies {@code est_i + p_i > lst_i} against itself.
     * <p>
     * Called on the forward and the time-reversed instance by {@link #tighten}, exactly as
     * {@link #edgeFind} is.
     *
     * @param est current earliest-start times
     * @param lct current latest-completion times ({@code lst + duration})
     * @param dur fixed task durations
     */
    private static int[] detectablePrecedences(int[] est, int[] lct, int[] dur) {
        int n = est.length;
        int[] newEst = est.clone();
        Integer[] byDescendingEst = IntStream.range(0, n).boxed().toArray(Integer[]::new);
        Arrays.sort(byDescendingEst, Comparator.comparingInt((Integer i) -> est[i]).reversed());

        for (int i = 0; i < n; i++) {
            int earliestEndOfI = est[i] + dur[i];
            int sumP = 0;
            int ect = Integer.MIN_VALUE;
            for (int j : byDescendingEst) {
                if (j == i || lct[j] - dur[j] >= earliestEndOfI) continue;
                sumP += dur[j];
                ect = Math.max(ect, est[j] + sumP);
            }
            if (ect > newEst[i]) newEst[i] = ect;
        }
        return newEst;
    }

    @Override
    public String getRelation() {
        return "disjunctive(tasks=" + starts.size() + ")";
    }

    @Override
    public PropagationCost propagationCost(Map<Variable<?>, Domain<?>> domains) {
        return PropagationCost.CUBIC;
    }
}
