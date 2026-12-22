package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.PackagePrivate;

import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.PropagatorState;

/**
 * The tuples of a table still live over some domains, as a bit set one bit per tuple, and the domain
 * of each scope variable it was last narrowed by: the {@link io.github.rcrida.jcsp.constraints.IncrementalPropagatable}
 * state of {@link NaryTuplesConstraint} and {@link NaryStarredTuplesConstraint}, kept up to date by
 * {@link TupleSupportIndex}.
 */
public final class LiveTuples implements PropagatorState {
    @PackagePrivate final long[] live;
    @PackagePrivate final Domain<?>[] seen;

    LiveTuples(long[] live, Domain<?>[] seen) {
        this.live = live;
        this.seen = seen;
    }

    /** A state that holds nothing, for a table propagated without one. */
    static LiveTuples none() {
        return new LiveTuples(new long[0], new Domain<?>[0]);
    }

    @Override
    public LiveTuples copy() {
        return new LiveTuples(live.clone(), seen.clone());
    }
}
