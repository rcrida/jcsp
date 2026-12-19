package io.github.rcrida.jcsp.solver.backtrackingsearch.selector;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.solver.RestartRandomization;
import io.github.rcrida.jcsp.solver.backtrackingsearch.DomWdegLubySearch;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Variable selector implementing the dom/wdeg heuristic (Boussemart et al. 2004).
 * <p>
 * Each constraint carries a weight initialised to 1. When MAC inference causes a domain
 * wipeout, the {@link ConflictCredit} raises some of them (see {@link #onConflict}): by default,
 * those of all active constraints on the decision variable. The selector picks the unassigned variable with the
 * smallest ratio of {@code domainSize / weightedDegree}, where weighted degree is the sum
 * of weights of constraints that involve the variable and at least one other unassigned
 * variable. Variables with no active constraints get ratio {@code Double.MAX_VALUE} and are
 * therefore chosen last.
 * <p>
 * The constructor's {@code constraints} set is fixed for the life of the instance and indexed
 * once into integer arrays (see {@link #slotByIndex}), rather than re-derived from the live CSP
 * on every {@link #select}/{@link #onConflict} call: {@link NogoodConstraint}s are never active
 * (see below) and {@code csp.getConstraints()} in production always includes every nogood
 * learned so far (up to {@code 20 * variableCount}, see {@link NogoodStore}), so re-scanning it
 * per unassigned variable per node would mean re-discovering and discarding every one of those
 * nogoods again and again for no benefit.
 * <p>
 * Instances are stateful and not thread-safe. Create one per solve call; weights accumulate
 * across Luby restarts within the same call.
 * <p>
 * Ties in {@link #select}'s minimum ratio go to a {@link TieBreak}, listed in {@code
 * csp.getVariableDomains()}'s iteration order, and {@link #onRestart} passes each restart's
 * {@link RestartRandomization} source on to it.
 * <p>
 * {@link #onValueRejected} implements last-conflict reasoning (Lecoutre, Saïs, Tabary &amp; Vion
 * 2009): {@link #select} checks it first, ahead of the dom/wdeg ratio computation (and its own
 * tie-break) entirely, and immediately re-selects the most recently failed variable as long as it's
 * still unassigned. This is a different mechanism from dom/wdeg's own weight accumulation, not a
 * substitute for it -- weights are a slow, aggregate signal that dominates the ratio only after
 * many nodes' worth of evidence, while last-conflict is an immediate, per-backtrack override that
 * exploits failure locality (whatever variable just blocked progress is likely to block it again
 * nearby) to fail fast and prune a larger subtree, instead of wasting nodes on other variables
 * before naturally working back around to the same bottleneck.
 */
public class DomWdegVariableSelector implements AdaptiveVariableSelector {

    /**
     * The constraint graph as integer indices into flat arrays, built once, so that {@link #select},
     * which runs at every search node, reads arrays -- no per-constraint hash lookup (a {@link
     * Constraint#hashCode} is not {@code O(1)} for a large table) and no {@link Assignment} query
     * per scope entry. What depends on the assignment is kept across calls: {@link #advance} updates
     * it by a node's change since its parent, so a node pays for its own changes, not the problem's
     * size, and {@link #sync} walks the whole assignment when no parent is known (see <a
     * href="../../../../../../../../docs/adr/0089-per-node-work-follows-the-change-not-the-problem.md">ADR-0089</a>).
     * <p>
     * Only variables that appear in some structural constraint are indexed; any other has no
     * weighted degree, so {@link #select} gives it the worst ratio without looking further.
     */
    private final Variable<?>[] variables;
    /**
     * Per {@link Variable#getIndex()}, the variable's position in {@link #variables}, or -1. Read
     * through {@link #slotOf}, which also confirms the variable is exactly the one indexed.
     */
    private final int[] slotByIndex;
    /** Per constraint, the indices of its variables. */
    private final int[][] scope;
    /** Per variable, the indices of the constraints it appears in. */
    private final int[][] incident;
    /** Per constraint; each starts at 1 and is raised by {@link #onConflict}. */
    private final long[] weights;
    /**
     * Per constraint, per position in its {@link #scope}, the variable's own share of the weight on
     * top of {@link #weights}, raised by a {@link ConflictCredit} that credits variables unequally;
     * a row is {@code null} until it is first raised.
     */
    private final double[][] shares;
    /** Per variable: whether the assignment last {@linkplain #sync synced} holds it. */
    private final boolean[] assigned;
    /** Per constraint: how many of its variables the assignment last synced leaves unassigned. */
    private final int[] unassigned;
    /**
     * Per variable: the summed {@link #weights} and own {@link #shares} of its constraints with two or
     * more unassigned variables, kept for every variable, assigned or not. Whole numbers while no
     * share is raised, so exact.
     */
    private final double[] weightedDegree;
    /** The variables {@link #assigned} marks, in the first {@link #heldCount} entries. */
    private final int[] held;
    private int heldCount;
    /** Per variable, the {@link #epoch} of the last sync whose assignment held it. */
    private final long[] seenAt;
    private long epoch;
    /** The assignment last synced, so that syncing it again does nothing. */
    private @Nullable Assignment synced;
    /**
     * Per {@link Variable#getIndex()}, a set bit for each indexed variable {@link #assigned} does not
     * mark, so {@link #best} visits the unassigned ones alone, in index order.
     */
    private final long[] free;
    /**
     * The assignments synced along the current search path, root first, each with where its own
     * entries start in {@link #held}: {@link #advance} pops back to a node's parent here instead of
     * walking the whole assignment. Reset to the one synced whenever {@link #sync} walks it.
     */
    private final List<Assignment> trail = new ArrayList<>();
    private int[] trailStart = new int[16];
    /** The problem whose variables {@link #unweighed} lists. */
    private @Nullable ConstraintSatisfactionProblem unweighedOf;
    /** {@link #unweighedOf}'s variables in no structural constraint, in index order. */
    private Variable<?>[] unweighed = new Variable<?>[0];
    /** The ratio {@link #tied} holds, while {@link #best} ranks. */
    private double bestRatio;
    /**
     * {@link #best}'s variables tied at the best ratio, as {@link #variables} slots, or as {@code
     * -(k + 1)} for the {@code k}th of {@link #tiedUnweighed}, a variable in no structural
     * constraint. Kept as ints and reused: where most variables have no active constraint, thousands
     * can tie at every node, and storing that many references into a list cost more than ranking them.
     */
    private int[] tied = new int[16];
    private int tiedCount;
    /** The tied variables that have no slot; see {@link #tied}. */
    private final List<Variable<?>> tiedUnweighed = new ArrayList<>();
    /** {@link #tied} as the variables it stands for, in order, for the {@link #tieBreak}. */
    private final List<Variable<?>> tiedView = new AbstractList<>() {
        @Override
        public Variable<?> get(int i) {
            Objects.checkIndex(i, tiedCount);
            int t = tied[i];
            return t >= 0 ? variables[t] : tiedUnweighed.get(-t - 1);
        }

        @Override
        public int size() {
            return tiedCount;
        }
    };
    private final TieBreak tieBreak;
    private final ConflictCredit credit;
    /**
     * Each indexed constraint's position in {@link #scope}, by identity: a culprit is the instance
     * propagation ran, which is the instance this selector was built from. Built on the first
     * {@link ConstraintWeights#increment}, so a rule that never asks costs nothing.
     */
    private @Nullable IdentityHashMap<Constraint, Integer> constraintIndex;
    private final List<Constraint> structural;
    /** {@link #weights} as {@link #credit} sees them. */
    private final ConstraintWeights weightsView = new ConstraintWeights() {
        @Override
        public void incrementActiveOn(@NonNull Variable<?> variable, @NonNull Assignment assignment) {
            int index = slotOf(variable);
            if (index < 0) return;
            for (int ci : incident[index]) {
                if (isActive(ci, index, assignment)) raise(ci);
            }
        }

        @Override
        public boolean increment(@NonNull Constraint constraint) {
            int ci = indexOf(constraint);
            if (ci < 0) return false;
            raise(ci);
            return true;
        }

        @Override
        public boolean increment(@NonNull Constraint constraint, @NonNull Share share) {
            int ci = indexOf(constraint);
            if (ci < 0) return false;
            if (shares[ci] == null) shares[ci] = new double[scope[ci].length];
            boolean counts = unassigned[ci] >= 2;
            for (int k = 0; k < scope[ci].length; k++) {
                double amount = share.of(variables[scope[ci][k]]);
                shares[ci][k] += amount;
                if (counts) weightedDegree[scope[ci][k]] += amount;
            }
            return true;
        }

        /** {@code constraint}'s position in {@link #scope}, or -1 if the weights hold no such instance. */
        private int indexOf(Constraint constraint) {
            if (constraintIndex == null) {
                constraintIndex = new IdentityHashMap<>();
                for (int ci = 0; ci < structural.size(); ci++) constraintIndex.put(structural.get(ci), ci);
            }
            Integer ci = constraintIndex.get(constraint);
            return ci == null ? -1 : ci;
        }
    };
    private @Nullable Variable<?> lastConflictVariable;

    /** Breaks ties with {@link TieBreak.Factory#RANDOM}. */
    public DomWdegVariableSelector(@NonNull Set<Constraint> constraints) {
        this(constraints, TieBreak.Factory.RANDOM.create(constraints));
    }

    /** Credits conflicts by {@link ConflictCredit#DECISION}. */
    public DomWdegVariableSelector(@NonNull Set<Constraint> constraints, @NonNull TieBreak tieBreak) {
        this(constraints, tieBreak, ConflictCredit.DECISION);
    }

    /**
     * {@link NogoodConstraint}s in {@code constraints} are dropped entirely rather than indexed:
     * they are derived artifacts of the current search path rather than structural problem
     * constraints, so counting them would leak weight the heuristic wasn't designed to see into
     * variable ordering. In production this constructor only ever sees the top-level CSP's
     * structural constraints (before any nogood has been learned), so this is a no-op there —
     * the filter exists for direct/test construction with a nogood already present.
     */
    public DomWdegVariableSelector(@NonNull Set<Constraint> constraints, @NonNull TieBreak tieBreak,
                                   @NonNull ConflictCredit credit) {
        this.tieBreak = tieBreak;
        this.credit = credit;
        structural = constraints.stream().filter(c -> !(c instanceof NogoodConstraint)).toList();
        int highest = -1;
        for (Constraint constraint : structural) {
            for (Variable<?> v : constraint.getVariables()) {
                if (v.getIndex() == Variable.UNINDEXED) {
                    throw new IllegalArgumentException("Variable was not issued by a Variable.Factory: " + v);
                }
                highest = Math.max(highest, v.getIndex());
            }
        }
        slotByIndex = new int[highest + 1];
        Arrays.fill(slotByIndex, -1);
        List<Variable<?>> indexed = new ArrayList<>();
        scope = new int[structural.size()][];
        for (int ci = 0; ci < structural.size(); ci++) {
            Collection<? extends Variable<?>> vars = structural.get(ci).getVariables();
            scope[ci] = new int[vars.size()];
            int k = 0;
            for (Variable<?> v : vars) {
                int slot = slotByIndex[v.getIndex()];
                if (slot < 0) {
                    slot = indexed.size();
                    slotByIndex[v.getIndex()] = slot;
                    indexed.add(v);
                } else if (indexed.get(slot) != v) {
                    throw new IllegalArgumentException("Variables " + indexed.get(slot) + " and " + v
                            + " share index " + v.getIndex());
                }
                scope[ci][k++] = slot;
            }
        }
        variables = indexed.toArray(new Variable<?>[0]);
        int[] degree = new int[variables.length];
        for (int[] vars : scope) {
            for (int v : vars) degree[v]++;
        }
        incident = new int[variables.length][];
        for (int v = 0; v < variables.length; v++) incident[v] = new int[degree[v]];
        int[] filled = new int[variables.length];
        for (int ci = 0; ci < scope.length; ci++) {
            for (int v : scope[ci]) incident[v][filled[v]++] = ci;
        }
        weights = new long[scope.length];
        Arrays.fill(weights, 1L);
        shares = new double[scope.length][];
        assigned = new boolean[variables.length];
        unassigned = new int[scope.length];
        for (int ci = 0; ci < scope.length; ci++) unassigned[ci] = scope[ci].length;
        weightedDegree = new double[variables.length];
        recomputeWeightedDegrees();
        held = new int[variables.length];
        seenAt = new long[variables.length];
        free = new long[(slotByIndex.length + 63) >>> 6];
        for (Variable<?> variable : variables) free[variable.getIndex() >>> 6] |= 1L << variable.getIndex();
    }

    /**
     * Raises the weights {@link ConflictCredit} picks for {@code conflict} -- dom/wdeg's response to
     * {@link AdaptiveVariableSelector#onConflict}, which MAC inference returning empty raises.
     */
    @Override
    public void onConflict(@NonNull Conflict conflict) {
        credit.credit(conflict, weightsView);
    }

    /** Raises constraint {@code ci}'s weight by one, and the weighted degrees it counts towards. */
    private void raise(int ci) {
        weights[ci]++;
        if (unassigned[ci] >= 2) {
            for (int v : scope[ci]) weightedDegree[v]++;
        }
    }

    /** Passes the restart, and its source of randomness, to the {@link TieBreak}. */
    @Override
    public void onRestart(@Nullable Random random) {
        tieBreak.onRestart(random);
    }

    /**
     * Returns every constraint weight to its initial {@code 1} and clears the last-conflict
     * variable, so the next {@link #select} is guided by domain sizes alone rather than by failures
     * accumulated before this point -- dom/wdeg's response to
     * {@link AdaptiveVariableSelector#onStagnation}.
     * <p>
     * Raised only by {@link DomWdegLubySearch#getSolution}, and only
     * after a run of restarts that made no progress -- weights surviving a restart is what makes
     * each one build on the last, so discarding them pays only once that accumulation is
     * demonstrably steering every restart back into the same dead region. Affects variable ordering
     * alone, so it cannot change soundness or completeness.
     */
    @Override
    public void onStagnation() {
        Arrays.fill(weights, 1L);
        Arrays.fill(shares, null);
        recomputeWeightedDegrees();
        lastConflictVariable = null;
    }

    /**
     * Records {@code variable} as the site of the most recent search failure -- dom/wdeg's
     * response to {@link AdaptiveVariableSelector#onValueRejected}, which every rejected candidate
     * raises, whether an inference pass detected the wipeout (the {@link #onConflict} sites) or the
     * direct consistency check that precedes inference did. See this class's own Javadoc for why
     * last-conflict is a different mechanism from the weighting, not a substitute for it.
     */
    @Override
    public void onValueRejected(@NonNull Variable<?> variable) {
        lastConflictVariable = variable;
    }

    @Override
    public Variable<?> select(@NonNull ConstraintSatisfactionProblem csp, @NonNull Assignment assignment) {
        return best(csp, assignment, csp.getVariableDomains().keySet(), null)
                .orElseThrow(() -> new IllegalStateException("No unassigned variable found"));
    }

    /**
     * {@link #select(ConstraintSatisfactionProblem, Assignment)}, having first updated what depends
     * on the assignment by the change since {@code parent} rather than by walking {@code assignment}.
     */
    @Override
    public Variable<?> select(@NonNull ConstraintSatisfactionProblem csp, @NonNull Assignment assignment,
                              @NonNull Assignment parent, @NonNull Collection<Variable<?>> assignedSinceParent) {
        advance(assignment, parent, assignedSinceParent);
        return select(csp, assignment);
    }

    /**
     * Brings the assignment-dependent state up to {@code assignment}, which is {@code parent} plus
     * {@code assignedSinceParent}: pops the {@link #trail} back to {@code parent}, unmarking what
     * the nodes above it assigned, then marks {@code assignedSinceParent}, so a node costs its own
     * changes. Walks {@code assignment} as {@link #sync} does when {@code parent} is not on the trail.
     */
    void advance(@NonNull Assignment assignment, @NonNull Assignment parent,
                 @NonNull Collection<Variable<?>> assignedSinceParent) {
        if (assignment == synced) return;
        assert assignment.size() == parent.size() + assignedSinceParent.stream().filter(v -> !parent.isAssigned(v)).count()
                && assignedSinceParent.stream().allMatch(assignment::isAssigned)
                : "the assignment is not its parent plus the change";
        int level = trail.size() - 1;
        while (level >= 0 && trail.get(level) != parent) level--;
        if (level < 0) {
            sync(assignment);
            return;
        }
        int keep = level + 1 < trail.size() ? trailStart[level + 1] : heldCount;
        for (int i = keep; i < heldCount; i++) unassign(held[i]);
        heldCount = keep;
        trail.subList(level + 1, trail.size()).clear();
        push(assignment, heldCount);
        for (Variable<?> variable : assignedSinceParent) {
            int index = slotOf(variable);
            if (index >= 0 && !assigned[index]) {
                assign(index);
                held[heldCount++] = index;
            }
        }
        synced = assignment;
    }

    /** Puts {@code assignment} on the {@link #trail}, its own entries starting at {@code start} in {@link #held}. */
    private void push(Assignment assignment, int start) {
        if (trail.size() == trailStart.length) trailStart = Arrays.copyOf(trailStart, trail.size() * 2);
        trailStart[trail.size()] = start;
        trail.add(assignment);
    }

    /**
     * What {@link #select} would choose if {@code candidates} were the only variables, or empty when
     * none of them is still unassigned in {@code csp}. Last-conflict applies only to a candidate, and
     * ties are broken among candidates alone. Returns before ranking anything when every candidate is
     * assigned, so asking about a small set that has run out costs a lookup per candidate.
     */
    public Optional<Variable<?>> selectAmong(@NonNull ConstraintSatisfactionProblem csp, @NonNull Assignment assignment,
                                             @NonNull Set<Variable<?>> candidates) {
        for (Variable<?> candidate : candidates) {
            if (csp.getVariableDomains().containsKey(candidate) && !assignment.isAssigned(candidate)) {
                return best(csp, assignment, candidates, candidates);
            }
        }
        return Optional.empty();
    }

    /**
     * The unassigned variable of {@code csp}, among {@code scan}, with the smallest dom/wdeg ratio --
     * after the last-conflict variable, if it is unassigned and {@code eligible} (or {@code
     * eligible} is {@code null}, accepting every variable).
     */
    private Optional<Variable<?>> best(ConstraintSatisfactionProblem csp, Assignment assignment,
                                       Collection<? extends Variable<?>> scan, @Nullable Set<Variable<?>> eligible) {
        if (lastConflictVariable != null && csp.getVariableDomains().containsKey(lastConflictVariable)
                && !assignment.isAssigned(lastConflictVariable)
                && (eligible == null || eligible.contains(lastConflictVariable))) {
            return Optional.of(lastConflictVariable);
        }
        sync(assignment);
        bestRatio = Double.MAX_VALUE;
        tiedCount = 0;
        tiedUnweighed.clear();
        if (eligible == null) {
            rankAll(csp, assignment);
        } else {
            for (Variable<?> variable : scan) {
                Domain<?> domain = csp.getVariableDomains().get(variable);
                if (domain == null) continue;
                int index = slotOf(variable);
                if (index < 0) {
                    rankUnweighed(variable, assignment);
                } else if (!assigned[index]) {
                    rank(ratio(index, domain.size()), index, null);
                }
            }
        }
        if (tiedCount == 0) return Optional.empty();
        return Optional.of(tiedCount == 1 ? tiedView.get(0) : tieBreak.choose(tiedView, assignment));
    }

    /**
     * Ranks every unassigned variable of {@code csp} in index order, as a scan of its domains would,
     * but visits only the {@link #free} indexed ones and {@link #unweighed}, merged by index.
     */
    private void rankAll(ConstraintSatisfactionProblem csp, Assignment assignment) {
        Map<Variable<?>, Domain<?>> domains = csp.getVariableDomains();
        Variable<?>[] extra = unweighed(csp);
        int next = 0;
        for (int index = nextFree(0); index >= 0; index = nextFree(index + 1)) {
            while (next < extra.length && extra[next].getIndex() < index) rankUnweighed(extra[next++], assignment);
            int slot = slotByIndex[index];
            Domain<?> domain = domains.get(variables[slot]);
            if (domain != null) rank(ratio(slot, domain.size()), slot, null);
        }
        while (next < extra.length) rankUnweighed(extra[next++], assignment);
    }

    /** The first index at or after {@code from} with its {@link #free} bit set, or -1. */
    private int nextFree(int from) {
        int word = from >>> 6;
        if (word >= free.length) return -1;
        long bits = free[word] & (-1L << from);
        while (bits == 0) {
            if (++word == free.length) return -1;
            bits = free[word];
        }
        return (word << 6) + Long.numberOfTrailingZeros(bits);
    }

    /**
     * {@code csp}'s variables in no structural constraint, in index order, worked out once per variable
     * set. Keyed by the latest problem asked about, never an older one, so the next, derived from it,
     * matches at once and no stale problem is kept alive.
     */
    private Variable<?>[] unweighed(ConstraintSatisfactionProblem csp) {
        if (unweighedOf == null || !csp.hasSameVariablesAs(unweighedOf)) {
            List<Variable<?>> found = new ArrayList<>();
            for (Variable<?> variable : csp.getVariableDomains().keySet()) {
                if (slotOf(variable) < 0) found.add(variable);
            }
            unweighed = found.toArray(new Variable<?>[0]);
        }
        unweighedOf = csp;
        return unweighed;
    }

    /** Ranks {@code variable}, in no structural constraint, if it is unassigned: nothing to weigh it by. */
    private void rankUnweighed(Variable<?> variable, Assignment assignment) {
        if (!assignment.isAssigned(variable)) rank(Double.MAX_VALUE, -1, variable);
    }

    /**
     * Adds a variable at {@code ratio} to {@link #tied} if it ties {@link #bestRatio}, or restarts
     * {@link #tied} with it if it beats it: the {@code slot}, or {@code unweighedVariable} when that
     * is -1.
     */
    private void rank(double ratio, int slot, @Nullable Variable<?> unweighedVariable) {
        if (ratio < bestRatio) {
            bestRatio = ratio;
            tiedCount = 0;
            tiedUnweighed.clear();
        } else if (ratio != bestRatio) {
            return;
        }
        int entry = slot;
        if (unweighedVariable != null) {
            tiedUnweighed.add(unweighedVariable);
            entry = -tiedUnweighed.size();
        }
        if (tiedCount == tied.length) tied = Arrays.copyOf(tied, tiedCount * 2);
        tied[tiedCount++] = entry;
    }

    /**
     * {@code variable}'s position in {@link #variables}, or -1 if it is in no structural constraint:
     * issued after construction (an index past {@link #slotByIndex}), never indexed, or another
     * variable sharing an indexed one's index.
     */
    private int slotOf(Variable<?> variable) {
        int index = variable.getIndex();
        if (index < 0 || index >= slotByIndex.length) return -1;
        int slot = slotByIndex[index];
        return slot >= 0 && variables[slot] == variable ? slot : -1;
    }

    /**
     * Brings {@link #assigned}, {@link #unassigned} and {@link #weightedDegree} up to date with
     * {@code assignment}: marks the variables it holds that the last synced assignment did not, then
     * unmarks the {@link #held} ones it no longer holds. One pass over the assignment, plus each
     * changed variable's constraints.
     */
    private void sync(@NonNull Assignment assignment) {
        if (assignment == synced) return;
        synced = assignment;
        epoch++;
        for (Variable<?> variable : assignment.variables()) {
            int index = slotOf(variable);
            if (index < 0) continue;
            seenAt[index] = epoch;
            if (!assigned[index]) {
                assign(index);
                held[heldCount++] = index;
            }
        }
        int kept = 0;
        for (int i = 0; i < heldCount; i++) {
            int index = held[i];
            if (seenAt[index] == epoch) {
                held[kept++] = index;
            } else {
                unassign(index);
            }
        }
        heldCount = kept;
        // Every held entry is this assignment's own: the trail starts again from it.
        trail.clear();
        push(assignment, 0);
    }

    /** Marks {@code variable} assigned; a constraint left with one unassigned variable stops counting. */
    private void assign(int variable) {
        assigned[variable] = true;
        int index = variables[variable].getIndex();
        free[index >>> 6] &= ~(1L << index);
        for (int ci : incident[variable]) {
            if (unassigned[ci]-- == 2) addToWeightedDegrees(ci, -1);
        }
    }

    /** Marks {@code variable} unassigned; a constraint back to two unassigned variables counts again. */
    private void unassign(int variable) {
        assigned[variable] = false;
        int index = variables[variable].getIndex();
        free[index >>> 6] |= 1L << index;
        for (int ci : incident[variable]) {
            if (++unassigned[ci] == 2) addToWeightedDegrees(ci, 1);
        }
    }

    /** Adds ({@code sign} 1) or removes ({@code sign} -1) {@code constraint}'s weight and shares. */
    private void addToWeightedDegrees(int constraint, int sign) {
        double[] share = shares[constraint];
        for (int k = 0; k < scope[constraint].length; k++) {
            double amount = weights[constraint] + (share == null ? 0 : share[k]);
            weightedDegree[scope[constraint][k]] += sign * amount;
        }
    }

    /** Sets {@link #weightedDegree} from scratch, from {@link #weights} and {@link #unassigned}. */
    private void recomputeWeightedDegrees() {
        Arrays.fill(weightedDegree, 0L);
        for (int ci = 0; ci < scope.length; ci++) {
            if (unassigned[ci] >= 2) addToWeightedDegrees(ci, 1);
        }
    }

    /**
     * {@code variable}'s weighted degree in {@code assignment}: the summed weights of its constraints
     * with two or more unassigned variables. Only for tests.
     */
    double weightedDegreeOf(@NonNull Variable<?> variable, @NonNull Assignment assignment) {
        sync(assignment);
        int index = slotOf(variable);
        return index < 0 ? 0 : weightedDegree[index];
    }

    /**
     * The weighted degree sums the weights of {@code variable}'s constraints that have at least one
     * other unassigned variable. {@code variable} is itself unassigned, so that is a constraint
     * with two or more unassigned variables.
     */
    private double ratio(int variable, long domainSize) {
        double wdeg = weightedDegree[variable];
        return wdeg <= 0 ? Double.MAX_VALUE : domainSize / wdeg;
    }

    /** A constraint is "active" w.r.t. {@code variable} if it has at least one other variable
     *  still unassigned in {@code assignment}. Callers only ever pass a constraint drawn from
     *  {@code variable}'s own {@link #incident} entry, so it's already guaranteed to involve it and
     *  to not be a {@link NogoodConstraint}. Only {@link #onConflict}'s credit asks, which is rare beside
     *  {@link #select}, so it questions the {@link Assignment} directly. */
    private boolean isActive(int constraint, int variable, @NonNull Assignment assignment) {
        for (int v : scope[constraint]) {
            if (v != variable && !assignment.isAssigned(variables[v])) return true;
        }
        return false;
    }
}
