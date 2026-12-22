package io.github.rcrida.jcsp.constraints.nary;

import lombok.experimental.PackagePrivate;

import lombok.experimental.NonFinal;

import io.github.rcrida.jcsp.domains.PropagatorState;

/**
 * What {@link SumBoundConstraint} and {@link LinearBoundConstraint} read from their domains to
 * propagate: each term's least and greatest contribution to the sum, with their totals, kept up to
 * date one term at a time.
 */
public final class LinearBoundState implements PropagatorState {
    @PackagePrivate final int[] minContribs;
    @PackagePrivate final int[] maxContribs;
    /** Per term, whether its coefficient is not {@code ±1} or its domain has a gap. */
    @PackagePrivate final boolean[] irregularTerms;
    @PackagePrivate @NonFinal long totalMin;
    @PackagePrivate @NonFinal long totalMax;
    /** At least every term's span, its greatest less its least contribution: exact when read afresh. */
    @PackagePrivate @NonFinal long maxSpan;
    /** How many of {@link #irregularTerms} are set. */
    @PackagePrivate @NonFinal int irregular;

    LinearBoundState(int terms) {
        minContribs = new int[terms];
        maxContribs = new int[terms];
        irregularTerms = new boolean[terms];
    }

    private LinearBoundState(LinearBoundState other) {
        minContribs = other.minContribs.clone();
        maxContribs = other.maxContribs.clone();
        irregularTerms = other.irregularTerms.clone();
        totalMin = other.totalMin;
        totalMax = other.totalMax;
        maxSpan = other.maxSpan;
        irregular = other.irregular;
    }

    @Override
    public LinearBoundState copy() {
        return new LinearBoundState(this);
    }
}
