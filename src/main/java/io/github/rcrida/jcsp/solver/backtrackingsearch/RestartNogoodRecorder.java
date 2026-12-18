package io.github.rcrida.jcsp.solver.backtrackingsearch;

import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.variables.Variable;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records, under {@link RestartNogoods}, the branches a run abandoned at its restart cutoff had
 * already refuted, and judges whether they are paying. Made fresh per search, so two searches never
 * share a hit count or a verdict. Used by {@link DomWdegLubySearch} and by branch-and-bound.
 */
@Slf4j
public final class RestartNogoodRecorder {

    /** One branching level of the abandoned path. */
    public interface Branch {
        /** The variable branched on. */
        Variable<?> getVariable();

        /** Its candidate values, in the order they are tried. */
        List<?> getCandidates();

        /** How many candidates the search has entered here; the last of them is the one in progress. */
        int getEntered();
    }

    private final RestartNogoods restartNogoods;
    private final NogoodStore nogoodStore;
    private final Statistics statistics;
    private final SolverListener listener;
    private final GroundNogoodConstraint.Hits hits = new GroundNogoodConstraint.Hits();
    private final List<NogoodConstraint> recorded = new ArrayList<>();
    private boolean recording;
    private boolean judged;

    public RestartNogoodRecorder(@NonNull RestartNogoods restartNogoods, @NonNull NogoodStore nogoodStore,
                                 @NonNull Statistics statistics, @NonNull SolverListener listener) {
        this.restartNogoods = restartNogoods;
        this.nogoodStore = nogoodStore;
        this.statistics = statistics;
        this.listener = listener;
        this.recording = restartNogoods.isEnabled();
        this.judged = !restartNogoods.isAdaptive();
    }

    /**
     * One nogood per candidate the abandoned {@code path} (root first) had already refuted: the
     * decisions above it plus the candidate. The candidate each lower level is inside is interrupted,
     * not refuted, and the last level's has just failed, so it counts. Forced values are consequences
     * of the decisions and are not cited. Nothing deeper than {@link RestartNogoods#maxArity()}
     * decisions is kept.
     */
    public void record(@NonNull List<? extends Branch> path) {
        if (!recording) return;
        Map<Variable<?>, Object> decisions = new LinkedHashMap<>();
        List<NogoodConstraint> batch = new ArrayList<>();
        for (int i = 0; i < path.size() && i < restartNogoods.maxArity(); i++) {
            Branch branch = path.get(i);
            boolean top = i == path.size() - 1;
            int refuted = top ? branch.getEntered() : branch.getEntered() - 1;
            for (int c = 0; c < refuted; c++) {
                Map<Variable<?>, Object> literals = new LinkedHashMap<>(decisions);
                literals.put(branch.getVariable(), branch.getCandidates().get(c));
                batch.add(GroundNogoodConstraint.of(Valuation.of(literals), hits));
            }
            if (!top) decisions.put(branch.getVariable(), branch.getCandidates().get(branch.getEntered() - 1));
        }
        nogoodStore.recordAll(batch);
        recorded.addAll(batch);
        for (NogoodConstraint nogood : batch) {
            statistics.incrementNogoodsLearned();
            listener.onNogoodLearned(nogood);
        }
    }

    /**
     * Called at each restart with the backtracks the search has spent so far. Once there are enough to
     * judge by, keeps the recorded nogoods only if they have done work often enough; otherwise forgets
     * them (and only them, not nogoods learned some other way) and stops recording.
     */
    public void restarted(long backtracks) {
        if (judged || backtracks < restartNogoods.window()) return;
        judged = true;
        double rate = hits.count() / (double) backtracks;
        log.debug("restart nogoods did work {} times in {} backtracks ({} per backtrack, need {})",
                hits.count(), backtracks, rate, restartNogoods.minHitRate());
        if (rate < restartNogoods.minHitRate()) {
            nogoodStore.remove(recorded);
            recorded.clear();
            recording = false;
        }
    }
}
