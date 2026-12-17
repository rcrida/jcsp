package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.consistency.ConstraintConsistency;
import io.github.rcrida.jcsp.search.NogoodStore;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class NogoodFixpointConsistencyTest {

    static final Variable.Factory F = new Variable.Factory();
    static final Variable<Integer> X = F.create("nfc-x");
    static final Variable<Integer> Y = F.create("nfc-y");
    static final Variable<Integer> Z = F.create("nfc-z");

    @Test
    void toString_isReadable() {
        assertThat(NogoodFixpointConsistency.INSTANCE).hasToString("NogoodFixpointConsistency");
    }

    @Test
    void apply_noNogoods_returnsUnchanged() {
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 3))
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp)).hasValue(csp);
    }

    @Test
    void apply_singleArgDelegatesToFullScan_prunesUndeterminedLiteral() {
        // X is singleton at its forbidden value (falsified); Y is open and still contains its
        // forbidden value (undetermined) -- propagation prunes it from Y.
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(1, 3))
                .nogood(nogood)
                .build();
        var result = NogoodFixpointConsistency.INSTANCE.apply(csp);
        assertThat(result).isPresent();
        assertThat(result.get().getDomain(Y)).isEqualTo(IntRangeDomain.of(1, 3).toBuilder().delete(2).build());
    }

    @Test
    void apply_nullDirty_infeasibleNogoodDetected() {
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .nogood(nogood)
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp, null)).isEmpty();
    }

    @Test
    void apply_dirtySetExcludingAllNogoodVariables_skipsCheckEntirely() {
        // The nogood (x=1, y=2) is already falsified by the given domains, so checking it would
        // report infeasible -- but the dirty set only names z, which the nogood doesn't reference,
        // so it must be skipped entirely and the CSP returned unchanged.
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .variableDomain(Z, IntRangeDomain.of(1, 3))
                .nogood(nogood)
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp, Set.of(Z))).hasValue(csp);
    }

    @Test
    void apply_dirtySetIncludingNogoodVariable_stillDetectsInfeasibility() {
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .variableDomain(Z, IntRangeDomain.of(1, 3))
                .nogood(nogood)
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp, Set.of(X))).isEmpty();
    }

    @Test
    void apply_dirtySetIncludingBothNogoodVariables_stillDetectsInfeasibility() {
        // The nogood spans X and Y, both named in the dirty set -- relevant()'s indexed lookup
        // unions per-variable matches, so this nogood is found via two separate index entries
        // (one per variable) and must still be deduplicated down to a single check, not applied
        // twice or skipped.
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .nogood(nogood)
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp, Set.of(X, Y))).isEmpty();
    }

    @Test
    void apply_withStoreIndex_singleDirtyVariable_stillDetectsInfeasibility() {
        // csp comes from NogoodStore#apply, so it carries a real byVariable index -- this exercises
        // relevant()'s indexed lookup (fromIndex's single-variable fast path) rather than the
        // Collections.disjoint fallback the other tests above exercise.
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var store = new NogoodStore();
        store.record(nogood);
        var csp = store.apply(ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .build());
        assertThat(csp.getNogoodsByVariable()).isNotNull();
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp, Set.of(X))).isEmpty();
    }

    @Test
    void apply_withStoreIndex_multipleDirtyVariables_dedupesAndDetectsInfeasibility() {
        // Both X and Y are dirty, so fromIndex's multi-variable branch must union the two index
        // entries and deduplicate the shared nogood rather than checking it twice.
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var store = new NogoodStore();
        store.record(nogood);
        var csp = store.apply(ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .build());
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp, Set.of(X, Y))).isEmpty();
    }

    @Test
    void apply_withStoreIndex_dirtyVariableNotReferenced_skipsCheckEntirely() {
        // Z isn't referenced by the recorded nogood, so its index entry is absent entirely --
        // exercises fromIndex's getOrDefault(v, Set.of()) empty-result path.
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var store = new NogoodStore();
        store.record(nogood);
        var csp = store.apply(ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .variableDomain(Z, IntRangeDomain.of(1, 3))
                .build());
        assertThat(NogoodFixpointConsistency.INSTANCE.apply(csp, Set.of(Z))).hasValue(csp);
    }

    @Test
    void explainConflict_noNogoods_returnsEmpty() {
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 3))
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.explainConflict(csp)).isEmpty();
    }

    @Test
    void explainConflict_feasibleWithNarrowing_returnsEmpty() {
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(1, 3))
                .nogood(nogood)
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.explainConflict(csp)).isEmpty();
    }

    @Test
    void explainConflict_infeasible_returnsNogoodAsItsOwnReason() {
        var nogood = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .nogood(nogood)
                .build();
        assertThat(NogoodFixpointConsistency.INSTANCE.explainConflict(csp)).contains(nogood);
    }

    // ── narrow: in place, as the default's copy-and-diff would ─────────────────

    /** {@code csp} carrying the nogoods, through a store's index when {@code indexed}. */
    private static ConstraintSatisfactionProblem withNogoods(ConstraintSatisfactionProblem csp, boolean indexed,
                                                             GroundNogoodConstraint... nogoods) {
        if (!indexed) return csp.withNogoods(Set.<NogoodConstraint>of(nogoods));
        var store = new NogoodStore();
        for (var nogood : nogoods) store.record(nogood);
        return store.apply(csp);
    }

    @Test
    void narrow_writesWhatTheDefaultCopyAndDiffWould() {
        // X fixed forces Y to 1 through the first nogood, which forces Z off 3 through the second: a
        // fixpoint of two rounds whichever nogood is checked first, when every nogood is checked.
        var first = GroundNogoodConstraint.of(Map.of(X, 1, Y, 2));
        var second = GroundNogoodConstraint.of(Map.of(Y, 1, Z, 3));
        var base = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(1, 2))
                .variableDomain(Z, IntRangeDomain.of(1, 3))
                .build();
        for (boolean indexed : new boolean[]{false, true}) {
            var csp = withNogoods(base, indexed, first, second);
            for (Set<Variable<?>> changed : java.util.Arrays.asList(null, Set.<Variable<?>>of(X))) {
                Map<Variable<?>, Domain<?>> updates = new LinkedHashMap<>();
                Map<Variable<?>, Domain<?>> expected = new LinkedHashMap<>();

                var narrowed = NogoodFixpointConsistency.INSTANCE.narrow(csp,
                        DomainOverlay.of(csp.getVariableDomains(), updates), updates, changed);
                var copied = ConstraintConsistency.narrowByApplying(csp, expected,
                        c -> NogoodFixpointConsistency.INSTANCE.apply(c, changed));

                assertThat(narrowed).as("indexed %s, changed %s", indexed, changed).isEqualTo(copied);
                // Told only X changed, it checks the nogoods over X; the fixpoint wakes it again for Y.
                assertThat(narrowed.orElseThrow()).containsExactlyInAnyOrderElementsOf(
                        changed == null ? List.of(Y, Z) : List.of(Y));
                assertThat(updates).isEqualTo(expected);
            }
        }
    }

    @Test
    void narrow_reportsAWipeout() {
        var csp = withNogoods(ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(2, 2))
                .build(), true, GroundNogoodConstraint.of(Map.of(X, 1, Y, 2)));
        Map<Variable<?>, Domain<?>> updates = new LinkedHashMap<>();

        assertThat(NogoodFixpointConsistency.INSTANCE.narrow(csp,
                DomainOverlay.of(csp.getVariableDomains(), updates), updates, Set.of(X))).isEmpty();
    }

    @Test
    void narrow_withNothingToCheck_changesNothing() {
        var bare = ConstraintSatisfactionProblem.builder()
                .variableDomain(X, IntRangeDomain.of(1, 1))
                .variableDomain(Y, IntRangeDomain.of(1, 3))
                .variableDomain(Z, IntRangeDomain.of(1, 3))
                .build();
        var unrelated = withNogoods(bare, true, GroundNogoodConstraint.of(Map.of(X, 1, Y, 2)));
        for (var csp : List.of(bare, unrelated)) {
            Map<Variable<?>, Domain<?>> updates = new LinkedHashMap<>();

            assertThat(NogoodFixpointConsistency.INSTANCE.narrow(csp,
                    DomainOverlay.of(csp.getVariableDomains(), updates), updates, Set.of(Z))).contains(Set.of());
            assertThat(updates).isEmpty();
        }
    }

    @Test
    void applyWithReason_checksOnlyTheNogoodsOverAChangedVariable_andReturnsTheSameProblemWhenNothingNarrows() {
        Variable<Integer> x = F.create("rx"), y = F.create("ry"), z = F.create("rz");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .variableDomain(y, IntRangeDomain.of(1, 2))
                .variableDomain(z, IntRangeDomain.of(1, 3))
                .nogood(GroundNogoodConstraint.of(Map.of(x, 1, y, 2)))
                .build();
        // No nogood mentions z; the one over x is checked but, with both its variables open, prunes nothing.
        assertThat(NogoodFixpointConsistency.INSTANCE.applyWithReason(csp, Set.of(z)).problem()).isSameAs(csp);
        assertThat(NogoodFixpointConsistency.INSTANCE.applyWithReason(csp, Set.of(x)).problem()).isSameAs(csp);
    }
}
