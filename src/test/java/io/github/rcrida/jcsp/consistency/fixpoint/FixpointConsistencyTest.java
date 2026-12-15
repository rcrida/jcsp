package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.nary.AllDiffConstraint;
import io.github.rcrida.jcsp.constraints.nary.CountConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;

public class FixpointConsistencyTest {
    private final Variable.Factory variableFactory = new Variable.Factory();


    @Test
    void narrow_incrementalTypeOverAViewOfOtherDomains_propagatesStatelessly() {
        Variable<Integer> a = variableFactory.create("a"), b = variableFactory.create("b");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 1))
                .variableDomain(b, IntRangeDomain.of(0, 1))
                .countConstraint(Set.of(a, b), 1, Operator.EQ, 2)
                .build();
        var count = FixpointConsistency.of(CountConstraint.class);
        Map<Variable<?>, Domain<?>> expected = Map.of(a, IntRangeDomain.of(1, 1), b, IntRangeDomain.of(1, 1));

        // A plain map serves as both view and updates, so it sees every narrowing as it is written.
        Map<Variable<?>, Domain<?>> plain = new HashMap<>(csp.getVariableDomains());
        assertThat(count.narrow(csp, plain, plain, Set.of(a))).isPresent();
        assertThat(plain).isEqualTo(expected);

        Map<Variable<?>, Domain<?>> otherUpdates = new HashMap<>();
        DomainOverlay otherView = DomainOverlay.of(new HashMap<>(csp.getVariableDomains()), otherUpdates);
        assertThat(count.narrow(csp, otherView, otherUpdates, Set.of(a))).isPresent();
        assertThat(otherUpdates).isEqualTo(expected);
        assertThat(otherView.collectedStates()).isNull();
    }

    @Test
    void unaryType_leavesOutOnlyTheConstraintsNodeConsistencyEntails() {
        Variable<Integer> discrete = variableFactory.create("discrete");
        Variable<Double> continuous = variableFactory.create("continuous");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(discrete, IntRangeDomain.of(0, 9))
                .variableDomain(continuous, IntervalDomain.of(0.0, 9.0))
                .comparatorConstraint(discrete, Operator.LT, 5)
                .comparatorConstraint(continuous, Operator.LT, 5.0)
                .build();

        assertThat(FixpointConsistency.of(UnaryComparatorConstraint.class).variablesCovered(csp))
                .containsExactly(continuous);
    }

    @Test
    void toString_namesTheConstraintType() {
        assertThat(FixpointConsistency.of(SumBoundConstraint.class)).hasToString("FixpointConsistency(SumBoundConstraint)");
    }

    @Test
    void apply_cascadingWakesExceedQueueCapacity_doesNotOverflow() {
        // ConstraintQueue's ring buffer is sized to the filtered constraint count exactly, on the
        // argument that its BitSet admits each position at most once at a time. A cascade enqueues
        // far more times than that in total, so the buffer has to wrap repeatedly: a capacity that
        // was wrong rather than merely tight would throw ArrayIndexOutOfBounds here instead of
        // narrowing. A chain of x[i] + 1 <= x[i+1] over 0..9 pins every x[i] to exactly {i}, each
        // narrowing re-waking the neighbouring link. (BinaryComparatorConstraint is no good for
        // this: it narrows LT as if it were LEQ, so the chain cascades nowhere.)
        var variables = new ArrayList<Variable<Integer>>();
        var builder = ConstraintSatisfactionProblem.builder();
        for (int i = 0; i < 10; i++) {
            Variable<Integer> variable = variableFactory.create("x" + i);
            variables.add(variable);
            builder.variableDomain(variable, IntRangeDomain.of(0, 9));
        }
        for (int i = 0; i + 1 < variables.size(); i++) {
            builder.offsetConstraint(variables.get(i), 1, Operator.LEQ, variables.get(i + 1));
        }
        var result = FixpointConsistency.of(BinaryOffsetConstraint.class).apply(builder.build());
        assertThat(result).isPresent();
        for (int i = 0; i < variables.size(); i++) {
            assertThat(result.get().getDomain(variables.get(i)).singleValue()).hasValue(i);
        }
    }

    @Test
    void apply_noMatchingConstraints_returnsUnchanged() {
        var csp = ConstraintSatisfactionProblem.builder().build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).apply(csp)).hasValue(csp);
    }

    @Test
    void explainConflict_noMatchingConstraints_returnsEmpty() {
        var csp = ConstraintSatisfactionProblem.builder().build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).explainConflict(csp)).isEmpty();
    }

    @Test
    void explainConflict_feasibleConstraintWithUpdates_returnsEmpty() {
        // SumBoundConstraint(x+y≤3) with x,y∈{1..5}: first pass narrows domains (updates non-empty →
        // changed=true branch), second pass makes no further progress → while exits → Optional.empty()
        Variable<Integer> x = variableFactory.create("x");
        Variable<Integer> y = variableFactory.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 5))
                .variableDomain(y, IntRangeDomain.of(1, 5))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).explainConflict(csp)).isEmpty();
    }

    @Test
    void explainConflict_infeasibleConstraint_returnsReason() {
        // SumBoundConstraint(x+y≤3) with x,y∈{5..5}: infeasible on the very first propagate() call, so
        // explainConflict's isInfeasible() ternary branch (as opposed to the empty/feasible one
        // covered above) is exercised, via applyWithReason's own reason derivation.
        Variable<Integer> x = variableFactory.create("x");
        Variable<Integer> y = variableFactory.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(5, 5))
                .variableDomain(y, IntRangeDomain.of(5, 5))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).explainConflict(csp)).isPresent();
    }

    // --- per-object dirty tracking (relevant()/byVariable index) ---

    @Test
    void apply_dirtySetExcludingConstraintVariables_skipsCheckEntirely() {
        // The constraint (x=y=5, sum<=3) is already infeasible if checked -- but the dirty set only
        // names z, which the constraint doesn't reference, so it must be skipped entirely and the
        // CSP returned unchanged, mirroring NogoodFixpointConsistencyTest's identical scenario.
        Variable<Integer> x = variableFactory.create("dtx1");
        Variable<Integer> y = variableFactory.create("dty1");
        Variable<Integer> z = variableFactory.create("dtz1");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(5, 5))
                .variableDomain(y, IntRangeDomain.of(5, 5))
                .variableDomain(z, IntRangeDomain.of(1, 3))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).apply(csp, Set.of(z))).hasValue(csp);
    }

    @Test
    void apply_dirtySetIncludingConstraintVariable_stillDetectsInfeasibility() {
        Variable<Integer> x = variableFactory.create("dtx2");
        Variable<Integer> y = variableFactory.create("dty2");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(5, 5))
                .variableDomain(y, IntRangeDomain.of(5, 5))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).apply(csp, Set.of(x))).isEmpty();
    }

    @Test
    void apply_dirtySetSpanningBothConstraintVariables_dedupesAndDetectsInfeasibility() {
        // Both x and y are dirty, so relevant()'s indexed lookup unions per-variable matches for a
        // constraint referencing both -- must still be deduplicated down to a single check, not
        // applied/counted twice.
        Variable<Integer> x = variableFactory.create("dtx3");
        Variable<Integer> y = variableFactory.create("dty3");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(5, 5))
                .variableDomain(y, IntRangeDomain.of(5, 5))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).apply(csp, Set.of(x, y))).isEmpty();
    }

    @Test
    void apply_nullDirtySet_fullScanStillDetectsInfeasibility() {
        Variable<Integer> x = variableFactory.create("dtx4");
        Variable<Integer> y = variableFactory.create("dty4");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(5, 5))
                .variableDomain(y, IntRangeDomain.of(5, 5))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        assertThat(FixpointConsistency.of(SumBoundConstraint.class).apply(csp, null)).isEmpty();
    }

    @Test
    void applyWithReason_dirtySetExcludingConstraintVariables_skipsCheckEntirely() {
        Variable<Integer> x = variableFactory.create("dtx5");
        Variable<Integer> y = variableFactory.create("dty5");
        Variable<Integer> z = variableFactory.create("dtz5");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(5, 5))
                .variableDomain(y, IntRangeDomain.of(5, 5))
                .variableDomain(z, IntRangeDomain.of(1, 3))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        var result = FixpointConsistency.of(SumBoundConstraint.class).applyWithReason(csp, Set.of(z));
        assertThat(result.isInfeasible()).isFalse();
    }

    @Test
    void applyWithReason_dirtySetIncludingConstraintVariable_stillDetectsInfeasibility() {
        Variable<Integer> x = variableFactory.create("dtx6");
        Variable<Integer> y = variableFactory.create("dty6");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(5, 5))
                .variableDomain(y, IntRangeDomain.of(5, 5))
                .sumConstraint(Set.of(x, y), Operator.LEQ, 3)
                .build();
        var result = FixpointConsistency.of(SumBoundConstraint.class).applyWithReason(csp, Set.of(x));
        assertThat(result.isInfeasible()).isTrue();
    }

    @Test
    void narrow_trackingEvents_wakesAConstraintOnlyForItsEvents() {
        Variable<Integer> a = variableFactory.create("a"), b = variableFactory.create("b");
        var notEquals = spy(BinaryNotEqualsConstraint.of(a, b));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .constraint(notEquals)
                .build();
        var type = FixpointConsistency.of(BinaryNotEqualsConstraint.class);

        // a lost a value but is not yet a single value, which is all that lets != prune.
        assertThat(propagateCalls(type, csp, notEquals, a, IntRangeDomain.of(1, 2), Set.of())).isZero();
        assertThat(propagateCalls(type, csp, notEquals, a, IntRangeDomain.of(1, 2), Set.of(a))).isOne();
        assertThat(propagateCalls(type, csp, notEquals, a, IntRangeDomain.of(1, 2), null)).isOne();
        assertThat(propagateCalls(type, csp, notEquals, a, IntRangeDomain.of(1, 1), Set.of())).isOne();

        // A view that is no overlay over the problem's domains says nothing about where the run began.
        long before = propagations(notEquals);
        Map<Variable<?>, Domain<?>> plain = new HashMap<>(csp.getVariableDomains());
        plain.put(a, IntRangeDomain.of(1, 2));
        assertThat(type.narrow(csp, plain, plain, Set.of(a))).isPresent();
        Map<Variable<?>, Domain<?>> updates = new HashMap<>(Map.of(a, IntRangeDomain.of(1, 2)));
        DomainOverlay elsewhere = DomainOverlay.of(new HashMap<>(csp.getVariableDomains()), updates, Set.of());
        assertThat(type.narrow(csp, elsewhere, updates, Set.of(a))).isPresent();
        assertThat(propagations(notEquals) - before).isEqualTo(2);
    }

    @Test
    void narrow_trackingEvents_wakesEachConstraintOverAVariableByItsOwnEvents() {
        Variable<Integer> a = variableFactory.create("a"), b = variableFactory.create("b"),
                c = variableFactory.create("c");
        var apart = spy(AbsoluteDifferenceConstraint.of(a, b, Operator.NEQ, 1));
        var near = spy(AbsoluteDifferenceConstraint.of(a, c, Operator.LEQ, 5));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .variableDomain(c, IntRangeDomain.of(1, 3))
                .constraint(apart)
                .constraint(near)
                .build();
        var type = FixpointConsistency.of(AbsoluteDifferenceConstraint.class);

        assertThat(propagateCalls(type, csp, apart, a, IntRangeDomain.of(1, 2), Set.of())).isZero();
        assertThat(propagateCalls(type, csp, near, a, IntRangeDomain.of(1, 2), Set.of())).isOne();
    }


    @Test
    void narrow_trackingEvents_stillUpdatesTheStateOfAConstraintItDidNotWake() {
        Set<Variable<Integer>> terms = new LinkedHashSet<>();
        var builder = ConstraintSatisfactionProblem.builder();
        for (int i = 0; i < 8; i++) {
            Variable<Integer> term = variableFactory.create("t" + i);
            terms.add(term);
            builder.variableDomain(term, IntRangeDomain.of(0, 9));
        }
        var sum = spy(SumBoundConstraint.of(terms, Operator.LEQ, 70));
        var csp = builder.constraint(sum).build();
        Variable<Integer> first = terms.iterator().next();

        // Lowering a term's upper bound can't tighten a <= sum, so it isn't woken, but its state hears of it.
        assertThat(propagateCalls(FixpointConsistency.of(SumBoundConstraint.class), csp, sum, first,
                IntRangeDomain.of(0, 5), Set.of())).isZero();
        assertThat(mockingDetails(sum).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("update"))
                .map(invocation -> invocation.getArgument(1)))
                .containsExactly(first);
    }

    @Test
    void byCostClass_splitsATypeIntoEntriesCoveringEveryClassThatPropagateOnlyTheirOwn() {
        var builder = ConstraintSatisfactionProblem.builder();
        List<Variable<Integer>> small = new ArrayList<>(), large = new ArrayList<>();
        for (int i = 0; i < 3; i++) small.add(variableFactory.create("s" + i));
        for (int i = 0; i < 16; i++) large.add(variableFactory.create("l" + i));   // a dear AllDiff
        // The first of each scope is fixed to a value the others hold.
        for (Variable<Integer> v : small) builder.variableDomain(v, v == small.get(0) ? IntRangeDomain.of(1, 1) : IntRangeDomain.of(0, 2));
        for (Variable<Integer> v : large) builder.variableDomain(v, v == large.get(0) ? IntRangeDomain.of(0, 0) : IntRangeDomain.of(-20, 20));
        var csp = builder.allDiffConstraint(new LinkedHashSet<>(small)).allDiffConstraint(new LinkedHashSet<>(large)).build();

        var entries = FixpointConsistency.of(AllDiffConstraint.class).byCostClass(csp);

        assertThat(entries).extracting(FixpointConsistency::getCostClassFrom, FixpointConsistency::getCostClassTo)
                .containsExactly(tuple(Integer.MIN_VALUE, 0), tuple(1, Integer.MAX_VALUE));
        assertThat(entries).extracting(entry -> entry.costClass(csp)).containsExactly(0, 1);
        var cheap = entries.get(0).apply(csp).orElseThrow().getVariableDomains();
        assertThat(cheap.get(small.get(1))).isEqualTo(NumericDiscreteDomain.of(0, 2));
        assertThat(cheap.get(large.get(1))).isEqualTo(IntRangeDomain.of(-20, 20));
        var dear = entries.get(1).apply(csp).orElseThrow().getVariableDomains();
        assertThat(dear.get(small.get(1))).isEqualTo(IntRangeDomain.of(0, 2));
        assertThat(dear.get(large.get(1)).contains(0)).isFalse();
    }
    /**
     * How often {@code spied} propagates in one {@link FixpointConsistency#narrow} run after
     * {@code variable} narrowed to {@code domain}: through a view that tracks events with
     * {@code declared}, or one that doesn't when it is {@code null}.
     */
    private static long propagateCalls(FixpointConsistency<?> type, ConstraintSatisfactionProblem csp,
                                       Propagatable spied, Variable<?> variable, Domain<?> domain,
                                       @Nullable Set<Variable<?>> declared) {
        Map<Variable<?>, Domain<?>> updates = new HashMap<>(Map.of(variable, domain));
        DomainOverlay view = declared == null ? DomainOverlay.of(csp.getVariableDomains(), updates)
                : DomainOverlay.of(csp.getVariableDomains(), updates, declared);
        long before = propagations(spied);
        assertThat(type.narrow(csp, view, updates, Set.of(variable))).isPresent();
        return propagations(spied) - before;
    }

    private static long propagations(Propagatable spied) {
        return mockingDetails(spied).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().startsWith("propagate"))
                .count();
    }
}
