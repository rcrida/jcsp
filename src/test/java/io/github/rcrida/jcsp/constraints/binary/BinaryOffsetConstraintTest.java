package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.domains.ObjectSingletonDomain;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.domains.NumericEmptyDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import lombok.val;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class BinaryOffsetConstraintTest {
    static final Variable.Factory VARIABLE_FACTORY = new Variable.Factory();
    static final Variable<Number> LEFT = VARIABLE_FACTORY.create("left");
    static final Variable<Number> RIGHT = VARIABLE_FACTORY.create("right");

    static Stream<Arguments> isSatisfiedBy() {
        return Stream.of(
                Arguments.of(5, Operator.EQ, null, null, true),
                Arguments.of(5, Operator.EQ, null, 19, true),
                Arguments.of(5, Operator.EQ, 0, null, true),
                Arguments.of(5, Operator.EQ, 0, 5, true),
                Arguments.of(5, Operator.EQ, 0, 6, false),
                Arguments.of((byte) 5, Operator.EQ, (byte) 0, (byte) 5, true),
                Arguments.of((short) 5, Operator.EQ, (short) 0, (short) 5, true),
                Arguments.of(5L, Operator.EQ, 0L, 5L, true),
                Arguments.of(5.0f, Operator.EQ, 0.0f, 5.0f, true),
                Arguments.of(5.0, Operator.EQ, 0.0, 5.0, true)
        );
    }

    @ParameterizedTest
    @MethodSource
    void isSatisfiedBy(Number offset, Operator operator, Object left, Object right, boolean expected) {
        val constraint = BinaryOffsetConstraint.of(LEFT, offset, operator, RIGHT);
        val assignmentBuilder = Assignment.builder();
        if (left != null) {
            assignmentBuilder.value(LEFT, left);
        }
        if (right != null) {
            assignmentBuilder.value(RIGHT, right);
        }
        assertThat(constraint.isSatisfiedBy(assignmentBuilder.build())).isEqualTo(expected);
    }

    @Test
    void isSatisfiedBy_unsupportedNumberSubtype() {
        val constraint = BinaryOffsetConstraint.<Number>builder().left(LEFT).right(RIGHT).offset(5).operator(Operator.EQ).build();
        Number unknown = new Number() {
            @Override public int intValue() { return 0; }
            @Override public long longValue() { return 0; }
            @Override public float floatValue() { return 0; }
            @Override public double doubleValue() { return 0; }
        };
        assertThatThrownBy(() -> constraint.isSatisfiedBy(unknown, 5))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unsupported value type: " + unknown.getClass());
    }

    static Stream<Arguments> testToString() {
        return Stream.of(
                Arguments.of((byte) 5, "<(left, right), left + 5 == right>"),
                Arguments.of((byte) -5, "<(left, right), left - 5 == right>"),
                Arguments.of((short) 5, "<(left, right), left + 5 == right>"),
                Arguments.of((short) -5, "<(left, right), left - 5 == right>"),
                Arguments.of(5, "<(left, right), left + 5 == right>"),
                Arguments.of(-5, "<(left, right), left - 5 == right>"),
                Arguments.of(5L, "<(left, right), left + 5 == right>"),
                Arguments.of(-5L, "<(left, right), left - 5 == right>"),
                Arguments.of(5.0f, "<(left, right), left + 5.0 == right>"),
                Arguments.of(-5.0f, "<(left, right), left - 5.0 == right>"),
                Arguments.of(5.0, "<(left, right), left + 5.0 == right>"),
                Arguments.of(-5.0, "<(left, right), left - 5.0 == right>")
        );
    }

    @ParameterizedTest
    @MethodSource
    void testToString(Number offset, String expected) {
        assertThat(BinaryOffsetConstraint.of(LEFT, offset, Operator.EQ, RIGHT)).asString().isEqualTo(expected);
    }

    @Test
    void toString_unsupportedValue() {
        val constraint = BinaryOffsetConstraint.builder().left(LEFT).right(RIGHT).offset(new AtomicInteger(0)).operator(Operator.EQ).build();
        assertThatThrownBy(() -> constraint.toString())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unsupported offset type: class java.util.concurrent.atomic.AtomicInteger");
    }

    @Test
    void negatedOffset_unsupportedValue() {
        val constraint = BinaryOffsetConstraint.builder().left(LEFT).right(RIGHT).offset(new AtomicInteger(0)).operator(Operator.EQ).build();
        assertThatThrownBy(() -> constraint.negatedOffset())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unsupported offset type: class java.util.concurrent.atomic.AtomicInteger");
    }

    @Test
    void of_createsEquivalentConstraint() {
        val expected = BinaryOffsetConstraint.<Number>builder().left(LEFT).right(RIGHT).offset(5).operator(Operator.EQ).build();
        assertThat(BinaryOffsetConstraint.of(LEFT, (Number) 5, Operator.EQ, RIGHT)).isEqualTo(expected);
    }

    // propagate() tests for IntervalDomain — offset=3.0, L+3 op R
    static final Variable<Double> L = VARIABLE_FACTORY.create("l_off");
    static final Variable<Double> R = VARIABLE_FACTORY.create("r_off");
    static final double O = 3.0;

    static Map<Variable<?>, Domain<?>> domains(double lLo, double lHi, double rLo, double rHi) {
        return Map.of(L, IntervalDomain.of(lLo, lHi), R, IntervalDomain.of(rLo, rHi));
    }
    static IntervalDomain left(Map<Variable<?>, Domain<?>> m)  { return (IntervalDomain) m.get(L); }
    static IntervalDomain right(Map<Variable<?>, Domain<?>> m) { return (IntervalDomain) m.get(R); }

    @Test void propagate_neq_noChange() {
        var result = BinaryOffsetConstraint.of(L, O, Operator.NEQ, R).propagate(domains(0, 10, 0, 10));
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    // --- propagate: forward checking once a side is a single value ---

    @Test void propagate_neq_leftSingleton_removesTheOneRightValueItRulesOut() {
        Variable<Integer> il = VARIABLE_FACTORY.create("il_fc1"), ir = VARIABLE_FACTORY.create("ir_fc1");
        var result = BinaryOffsetConstraint.of(il, 1, Operator.NEQ, ir)
                .propagate(Map.of(il, IntRangeDomain.of(2, 2), ir, IntRangeDomain.of(0, 5))).orElseThrow();
        assertThat(result.containsKey(il)).isFalse();
        assertThat(((DiscreteDomain<Integer>) result.get(ir)).toList()).containsExactly(0, 1, 2, 4, 5);
    }

    @Test void propagate_neq_rightSingleton_removesTheOneLeftValueItRulesOut() {
        Variable<Integer> il = VARIABLE_FACTORY.create("il_fc2"), ir = VARIABLE_FACTORY.create("ir_fc2");
        var result = BinaryOffsetConstraint.of(il, 1, Operator.NEQ, ir)
                .propagate(Map.of(il, IntRangeDomain.of(0, 5), ir, IntRangeDomain.of(2, 2))).orElseThrow();
        assertThat(((DiscreteDomain<Integer>) result.get(il)).toList()).containsExactly(0, 2, 3, 4, 5);
        assertThat(result.containsKey(ir)).isFalse();
    }

    @Test void propagate_neq_bothSingletonAndEqualAfterOffset_infeasible() {
        Variable<Integer> il = VARIABLE_FACTORY.create("il_fc3"), ir = VARIABLE_FACTORY.create("ir_fc3");
        assertThat(BinaryOffsetConstraint.of(il, 1, Operator.NEQ, ir)
                .propagate(Map.of(il, IntRangeDomain.of(2, 2), ir, IntRangeDomain.of(3, 3)))).isEmpty();
    }

    @Test void propagate_neq_neitherSingleton_noChange() {
        Variable<Integer> il = VARIABLE_FACTORY.create("il_fc4"), ir = VARIABLE_FACTORY.create("ir_fc4");
        assertThat(BinaryOffsetConstraint.of(il, 1, Operator.NEQ, ir)
                .propagate(Map.of(il, IntRangeDomain.of(0, 5), ir, IntRangeDomain.of(0, 5))).orElseThrow()).isEmpty();
    }

    @Test void propagate_lt_rightSingleton_removesTheBoundaryValueBoundsKeep() {
        // il + 1 < 4: bounds clip il to [0, 3], forward checking removes 3 too
        Variable<Integer> il = VARIABLE_FACTORY.create("il_fc5"), ir = VARIABLE_FACTORY.create("ir_fc5");
        var result = BinaryOffsetConstraint.of(il, 1, Operator.LT, ir)
                .propagate(Map.of(il, IntRangeDomain.of(0, 5), ir, IntRangeDomain.of(4, 4))).orElseThrow();
        assertThat(((DiscreteDomain<Integer>) result.get(il)).toList()).containsExactly(0, 1, 2);
    }

    @Test void propagate_lt_bothSingletonAtTheBoundary_infeasible() {
        Variable<Integer> il = VARIABLE_FACTORY.create("il_fc6"), ir = VARIABLE_FACTORY.create("ir_fc6");
        assertThat(BinaryOffsetConstraint.of(il, 1, Operator.LT, ir)
                .propagate(Map.of(il, IntRangeDomain.of(3, 3), ir, IntRangeDomain.of(4, 4)))).isEmpty();
    }

    @Test void propagate_neq_singletonAgainstAnInterval_leavesTheIntervalAlone() {
        var result = BinaryOffsetConstraint.of(L, O, Operator.NEQ, R).propagate(domains(2, 2, 0, 10));
        assertThat(result.orElseThrow()).isEmpty();
    }

    @Test void propagate_leq_clipsLeftMaxOnly() {
        // L=[0,10], R=[3,8], L+3<=R: L.max=min(10,8-3)=5; R.min=max(3,0+3)=3 unchanged
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagate(domains(0, 10, 3, 8)).orElseThrow();
        assertThat(left(result).getMax()).isEqualTo(5.0);
        assertThat(result.containsKey(R)).isFalse();
    }

    @Test void propagate_leq_clipsRightMinOnly() {
        // L=[0,5], R=[0,10], L+3<=R: L.max=min(5,10-3)=5 unchanged; R.min=max(0,0+3)=3
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagate(domains(0, 5, 0, 10)).orElseThrow();
        assertThat(right(result).getMin()).isEqualTo(3.0);
        assertThat(result.containsKey(L)).isFalse();
    }

    @Test void propagate_lt_sameAsLeq() {
        var result = BinaryOffsetConstraint.of(L, O, Operator.LT, R).propagate(domains(0, 10, 3, 8)).orElseThrow();
        assertThat(left(result).getMax()).isEqualTo(5.0);
    }

    @Test void propagate_geq_clipsLeftMinOnly() {
        // L=[0,10], R=[5,8], L+3>=R: L.min=max(0,5-3)=2; R.max=min(8,10+3)=8 unchanged
        var result = BinaryOffsetConstraint.of(L, O, Operator.GEQ, R).propagate(domains(0, 10, 5, 8)).orElseThrow();
        assertThat(left(result).getMin()).isEqualTo(2.0);
        assertThat(result.containsKey(R)).isFalse();
    }

    @Test void propagate_geq_clipsRightMaxOnly() {
        // L=[5,10], R=[0,20], L+3>=R: L.min=max(5,0-3)=5 unchanged; R.max=min(20,10+3)=13
        var result = BinaryOffsetConstraint.of(L, O, Operator.GEQ, R).propagate(domains(5, 10, 0, 20)).orElseThrow();
        assertThat(right(result).getMax()).isEqualTo(13.0);
        assertThat(result.containsKey(L)).isFalse();
    }

    @Test void propagate_gt_sameAsGeq() {
        var result = BinaryOffsetConstraint.of(L, O, Operator.GT, R).propagate(domains(0, 10, 5, 8)).orElseThrow();
        assertThat(left(result).getMin()).isEqualTo(2.0);
    }

    @Test void propagate_eq_clipsLeftMinAndRightMax() {
        // L=[0,10], R=[5,15], L+3==R: L.min=max(0,5-3)=2; L.max=min(10,15-3)=10 unchanged
        //                              R.min=max(5,0+3)=5 unchanged; R.max=min(15,10+3)=13
        var result = BinaryOffsetConstraint.of(L, O, Operator.EQ, R).propagate(domains(0, 10, 5, 15)).orElseThrow();
        assertThat(left(result).getMin()).isEqualTo(2.0);
        assertThat(right(result).getMax()).isEqualTo(13.0);
    }

    @Test void propagate_infeasible() {
        // L=[5,10], R=[0,3], L+3<=R: L.max=min(10,3-3)=0 < L.min=5 → infeasible
        assertThat(BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagate(domains(5, 10, 0, 3))).isEmpty();
    }

    @Test void propagate_noChange() {
        // L=[0,5], R=[5,10], L+3<=R: L.max=min(5,10-3)=5 unchanged; R.min=max(5,0+3)=5 unchanged
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagate(domains(0, 5, 5, 10));
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test void propagate_bothDiscrete_narrowsRightMin() {
        // il=[0,5], ir=[0,10], il+3<=ir: il.max=min(5,10-3)=7->5 unchanged; ir.min=max(0,0+3)=3 (prunes 0,1,2)
        Variable<Integer> il = VARIABLE_FACTORY.create("il_off"), ir = VARIABLE_FACTORY.create("ir_off");
        var result = BinaryOffsetConstraint.of(il, 3, Operator.LEQ, ir)
                .propagate(Map.of(il, IntRangeDomain.of(0, 5), ir, IntRangeDomain.of(0, 10))).orElseThrow();
        assertThat(result.containsKey(il)).isFalse();
        assertThat(((DiscreteDomain<Integer>) result.get(ir)).toList()).containsExactly(3, 4, 5, 6, 7, 8, 9, 10);
    }

    @Test void propagate_bothDiscrete_infeasible() {
        // il=[5,10], ir=[0,3], il+3<=ir: il.max=min(10,3-3)=0 < il.min=5 -> infeasible
        Variable<Integer> il = VARIABLE_FACTORY.create("il_off2"), ir = VARIABLE_FACTORY.create("ir_off2");
        var result = BinaryOffsetConstraint.of(il, 3, Operator.LEQ, ir)
                .propagate(Map.of(il, IntRangeDomain.of(5, 10), ir, IntRangeDomain.of(0, 3)));
        assertThat(result).isEmpty();
    }

    @Test void propagate_bothDiscrete_narrowingEmptiesGappedDomain_infeasible() {
        // l={0,10} (gap domain), r={4,5}, l+0==r: l narrows to [max(0,4),min(10,5)]=[4,5], a
        // non-empty numeric range, but neither 0 nor 10 lies in it -> narrowing empties l even
        // though the fast newLMin<=newLMax check alone would not have caught this
        Variable<Integer> l = VARIABLE_FACTORY.create("l_off_gap"), r = VARIABLE_FACTORY.create("r_off_gap");
        var lDomain = NumericDiscreteDomain.of(0, 10);
        var rDomain = NumericDiscreteDomain.of(4, 5);
        var result = BinaryOffsetConstraint.of(l, 0, Operator.EQ, r).propagate(Map.of(l, lDomain, r, rDomain));
        assertThat(result).isEmpty();
    }

    @Test void propagate_bothDiscrete_narrowingEmptiesGappedRightDomain_infeasible() {
        // l={4,5}, r={0,10} (gap domain), l+0==r: l is unchanged (already within [4,5]), but r
        // narrows to [4,5] and neither 0 nor 10 lies in it -> narrowing empties r this time
        Variable<Integer> l = VARIABLE_FACTORY.create("l_off_gap2"), r = VARIABLE_FACTORY.create("r_off_gap2");
        var lDomain = NumericDiscreteDomain.of(4, 5);
        var rDomain = NumericDiscreteDomain.of(0, 10);
        var result = BinaryOffsetConstraint.of(l, 0, Operator.EQ, r).propagate(Map.of(l, lDomain, r, rDomain));
        assertThat(result).isEmpty();
    }

    @Test void propagate_leftBounded_rightDiscrete_clipsLeft() {
        // L=Interval[0,10], R={8.0}, L+3<=R: L.max=min(10,8-3)=5
        var discrete = NumericDiscreteDomain.of(8.0);
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R)
                .propagate(Map.of(L, IntervalDomain.of(0.0, 10.0), R, discrete)).orElseThrow();
        assertThat(((IntervalDomain) result.get(L)).getMax()).isEqualTo(5.0);
        assertThat(result.containsKey(R)).isFalse();
    }

    @Test void propagate_leftDiscrete_rightBounded_clipsRight() {
        // L={2.0,5.0}, R=Interval[0,10], L+3>=R: R.max=min(10,5+3)=8
        var discrete = NumericDiscreteDomain.of(2.0, 5.0);
        var result = BinaryOffsetConstraint.of(L, O, Operator.GEQ, R)
                .propagate(Map.of(L, discrete, R, IntervalDomain.of(0.0, 10.0))).orElseThrow();
        assertThat(((IntervalDomain) result.get(R)).getMax()).isEqualTo(8.0);
        assertThat(result.containsKey(L)).isFalse();
    }

    // propagateWithReasons() tests

    @Test void propagateWithReasons_feasible_returnsEmptyReason() {
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagateWithReasons(domains(0, 10, 3, 8));
        assertThat(result.isInfeasible()).isFalse();
        assertThat(result.reason()).isNull();
    }

    @Test void propagateWithReasons_infeasible_leftSingletonRightBounded_declinesReason() {
        // L=[5,5] (singleton), R=[0,3] (a genuine continuous IntervalDomain, non-singleton),
        // L+3<=R is infeasible. An earlier version cited only L unconditionally ("L != 5"), which
        // was unsound: if R's domain here happened to be externally narrowed away from a wider
        // range that still included values >= 8, "L != 5" would wrongly forbid a combination that's
        // actually feasible elsewhere. ValueSetNogoodConstraint#fromCurrentState declines instead
        // (R isn't a DiscreteDomain, so no exact value-set citation is possible either) -- the
        // caller (FixpointConsistency) falls back to RangeNogoodConstraint#fromCurrentBounds over
        // both sides instead, which correctly cites R's own current bounds rather than omitting it.
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagateWithReasons(domains(5, 5, 0, 3));
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isNull();
    }

    @Test void propagateWithReasons_infeasible_bothSingleton_attributesBoth() {
        // L=[5,5], R=[1,1]: L+3<=R is infeasible with both sides pinned to a concrete value --
        // allSingletonReason succeeds here, so the tighter GroundNogoodConstraint is still used.
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagateWithReasons(domains(5, 5, 1, 1));
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(GroundNogoodConstraint.of(Map.of(L, 5.0, R, 1.0)));
    }

    @Test void propagateWithReasons_infeasible_neitherSingleton_returnsEmptyReason() {
        // L=[5,10], R=[0,3]: infeasible, but neither side is pinned to a single value, and neither
        // is a DiscreteDomain (both IntervalDomain) -- ValueSetNogoodConstraint#fromCurrentState
        // declines, leaving the caller's RangeNogoodConstraint fallback to handle it.
        var result = BinaryOffsetConstraint.of(L, O, Operator.LEQ, R).propagateWithReasons(domains(5, 10, 0, 3));
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isNull();
    }

    @Test void propagateWithReasons_infeasible_discreteLeftSingletonRightGapped_citesRightsExactValueSetNotJustLeft() {
        // Regression test for a real unsoundness bug (see Propagatable#addIfSingleton's Javadoc):
        // left=25 (singleton), right's *current* discrete domain is {10,20} -- e.g. as if some
        // other constraint had already excluded 30 from a wider original domain. left+0<=right is
        // infeasible (25 > 20). An earlier version cited only "left != 25" unconditionally, which
        // would wrongly forbid left=25 even in a branch where right could still be, say, 30 (25<=30
        // is feasible). The fixed reason cites right's own current value set too, so a solution
        // using right=30 correctly escapes it.
        Variable<Integer> left = VARIABLE_FACTORY.create("l_off_gap_reason");
        Variable<Integer> right = VARIABLE_FACTORY.create("r_off_gap_reason");
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, IntRangeDomain.of(25, 25),
                right, NumericDiscreteDomain.of(10, 20));
        var result = BinaryOffsetConstraint.of(left, 0, Operator.LEQ, right).propagateWithReasons(domains);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isNotNull();
        var escapeUsingExcludedRightValue = Assignment.of(Map.of(left, 25, right, 30));
        assertThat(result.reason().isSatisfiedBy(escapeUsingExcludedRightValue)).isTrue();
    }

    /**
     * Once one side holds a single integral value, propagation leaves the other side exactly the
     * values that value supports, whatever the operator and integral type: the bounds narrowing plus
     * the point check must remove what checking every value would.
     */
    @ParameterizedTest
    @MethodSource("integralTypes")
    @SuppressWarnings("unchecked")
    void propagate_singleIntegralValue_leavesTheOtherSideExactlyItsSupports(
            java.util.function.IntFunction<Number> type) {
        var random = new java.util.Random(31);
        for (int trial = 0; trial < 400; trial++) {
            Operator operator = Operator.values()[random.nextInt(Operator.values().length)];
            Number offset = type.apply(random.nextInt(7) - 3);
            Number single = type.apply(random.nextInt(10));
            java.util.List<Number> others = new java.util.ArrayList<>();
            for (int v = 0; v < 12; v++) if (random.nextInt(3) > 0) others.add(type.apply(v));
            if (others.isEmpty()) others.add(type.apply(0));
            boolean singleOnLeft = random.nextBoolean();
            var constraint = BinaryOffsetConstraint.<Number>of(LEFT, offset, operator, RIGHT);
            Domain<?> singleDomain = NumericDiscreteDomain.of(single);
            Domain<?> otherDomain = NumericDiscreteDomain.of(others.toArray(Number[]::new));
            Map<Variable<?>, Domain<?>> domains = singleOnLeft
                    ? Map.of(LEFT, singleDomain, RIGHT, otherDomain)
                    : Map.of(LEFT, otherDomain, RIGHT, singleDomain);

            java.util.List<Number> supported = others.stream()
                    .filter(o -> singleOnLeft ? constraint.isSatisfiedBy(single, o) : constraint.isSatisfiedBy(o, single))
                    .toList();
            var result = constraint.propagate(domains);

            String trialName = "trial %d: %s %s %s, single %s on %s, other %s"
                    .formatted(trial, operator, offset, type.apply(0).getClass().getSimpleName(), single,
                            singleOnLeft ? "left" : "right", others);
            if (supported.isEmpty()) {
                assertThat(result).as(trialName).isEmpty();
            } else {
                Variable<?> other = singleOnLeft ? RIGHT : LEFT;
                Domain<?> narrowed = result.orElseThrow().getOrDefault(other, otherDomain);
                assertThat(((DiscreteDomain<Number>) narrowed).toList()).as(trialName)
                        .containsExactlyInAnyOrderElementsOf(supported);
            }
        }
    }

    /** The bounds-only answer must be exactly whether any pair of values satisfies the constraint. */
    @ParameterizedTest
    @MethodSource("integralTypes")
    void isNecessarilyViolated_agreesWithEveryPairOfValues(java.util.function.IntFunction<Number> type) {
        var random = new java.util.Random(37);
        for (int trial = 0; trial < 600; trial++) {
            Operator operator = Operator.values()[random.nextInt(Operator.values().length)];
            Number offset = type.apply(random.nextInt(13) - 6);
            java.util.List<Number> lefts = new java.util.ArrayList<>(), rights = new java.util.ArrayList<>();
            for (int v = 0; v < 10; v++) {
                if (random.nextInt(4) == 0) lefts.add(type.apply(v));
                if (random.nextInt(4) == 0) rights.add(type.apply(v));
            }
            if (lefts.isEmpty()) lefts.add(type.apply(random.nextInt(10)));
            if (rights.isEmpty()) rights.add(type.apply(random.nextInt(10)));
            var constraint = BinaryOffsetConstraint.<Number>of(LEFT, offset, operator, RIGHT);
            Map<Variable<?>, Domain<?>> domains = Map.of(LEFT, NumericDiscreteDomain.of(lefts.toArray(Number[]::new)),
                    RIGHT, NumericDiscreteDomain.of(rights.toArray(Number[]::new)));

            boolean anyPair = lefts.stream().anyMatch(l -> rights.stream().anyMatch(r -> constraint.isSatisfiedBy(l, r)));
            String trialName = "trial %d: %s %s %s, left %s, right %s".formatted(trial, operator, offset,
                    type.apply(0).getClass().getSimpleName(), lefts, rights);
            boolean violated = constraint.isNecessarilyViolated(domains);
            assertThat(violated).as(trialName).isEqualTo(constraint.propagate(domains).isEmpty());
            // EQ's propagation is bounds only, so it alone may miss a gapped domain's lack of pairs.
            if (operator != Operator.EQ) assertThat(violated).as(trialName).isEqualTo(!anyPair);
        }
    }

    @Test
    void isNecessarilyViolated_outsideExactIntegralBoundsAsksPropagate() {
        var lt = BinaryOffsetConstraint.<Number>of(LEFT, 1, Operator.LT, RIGHT);
        // Fractional values, an interval and values too large for exact sums.
        assertThat(lt.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(2.5),
                RIGHT, NumericDiscreteDomain.of(3.5)))).isTrue();
        assertThat(lt.isNecessarilyViolated(Map.of(LEFT, new IntervalDomain(0, 1),
                RIGHT, NumericDiscreteDomain.of(5)))).isFalse();
        assertThat(lt.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(1),
                RIGHT, new IntervalDomain(0, 1)))).isTrue();
        assertThat(lt.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.<Number>of(1, 2),
                RIGHT, NumericDiscreteDomain.of(3)))).isFalse();
        assertThat(lt.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(2),
                RIGHT, new ObjectSingletonDomain<Number>(1)))).isTrue();
        assertThat(lt.isNecessarilyViolated(Map.of(LEFT, new ObjectSingletonDomain<Number>(2),
                RIGHT, NumericDiscreteDomain.of(1)))).isTrue();
        var big = BinaryOffsetConstraint.<Number>of(LEFT, 1L, Operator.LEQ, RIGHT);
        assertThat(big.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(1L << 60),
                RIGHT, NumericDiscreteDomain.of(0L)))).isTrue();
        assertThat(big.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(0L, 1L << 60),
                RIGHT, NumericDiscreteDomain.of(5L)))).isFalse();
        assertThat(big.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(0L),
                RIGHT, NumericDiscreteDomain.of(-(1L << 60))))).isTrue();
        assertThat(big.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(0L),
                RIGHT, NumericDiscreteDomain.of(5L, 1L << 60)))).isFalse();
        var fractionalOffset = BinaryOffsetConstraint.<Number>of(LEFT, 0.5, Operator.LEQ, RIGHT);
        assertThat(fractionalOffset.isNecessarilyViolated(Map.of(LEFT, NumericDiscreteDomain.of(1.0),
                RIGHT, NumericDiscreteDomain.of(1.0)))).isTrue();
    }

    @Test
    void propagate_integralOffsetOverFractionalValues_checksEveryValue() {
        var constraint = BinaryOffsetConstraint.<Number>of(LEFT, 1, Operator.LT, RIGHT);

        // 2.5 + 1 rejects 3.5 itself, a point no integral arithmetic reaches.
        assertThat(constraint.propagate(Map.of(LEFT, NumericDiscreteDomain.of(2.5),
                RIGHT, NumericDiscreteDomain.of(3.0, 3.5, 4.0))).orElseThrow())
                .containsEntry(RIGHT, NumericDiscreteDomain.of(4.0));
        assertThat(constraint.propagate(Map.of(LEFT, NumericDiscreteDomain.of(1.5, 2.5, 3.0),
                RIGHT, NumericDiscreteDomain.of(3.5))).orElseThrow())
                .containsEntry(LEFT, NumericDiscreteDomain.of(1.5));
    }

    @Test
    void propagate_singleIntegralValueAgainstAnInterval_narrowsOnlyItsBounds() {
        var constraint = BinaryOffsetConstraint.<Number>of(LEFT, 1, Operator.LT, RIGHT);

        assertThat(constraint.propagate(Map.of(LEFT, NumericDiscreteDomain.of(2), RIGHT, new IntervalDomain(0, 10)))
                .orElseThrow()).containsEntry(RIGHT, new IntervalDomain(3, 10)).doesNotContainKey(LEFT);
        assertThat(constraint.propagate(Map.of(LEFT, new IntervalDomain(0, 10), RIGHT, NumericDiscreteDomain.of(5)))
                .orElseThrow()).containsEntry(LEFT, new IntervalDomain(0, 4)).doesNotContainKey(RIGHT);
    }

    static Stream<Arguments> integralTypes() {
        return Stream.of(
                Arguments.of((java.util.function.IntFunction<Number>) i -> i),
                Arguments.of((java.util.function.IntFunction<Number>) i -> (long) i),
                Arguments.of((java.util.function.IntFunction<Number>) i -> (short) i),
                Arguments.of((java.util.function.IntFunction<Number>) i -> (byte) i));
    }

    /**
     * Over random integer domains with holes, every operator and offset, and both arc directions,
     * the support an ordering finds at {@code to}'s ends is the one a scan of every value finds.
     */
    @Test
    void hasSupportAlongArc_agreesWithAScanOfEveryValue() {
        Variable<Integer> x = VARIABLE_FACTORY.create("x_support");
        Variable<Integer> y = VARIABLE_FACTORY.create("y_support");
        Random random = new Random(1);
        for (int trial = 0; trial < 2000; trial++) {
            Operator operator = Operator.values()[random.nextInt(Operator.values().length)];
            BinaryOffsetConstraint<Integer> constraint = BinaryOffsetConstraint.of(x, random.nextInt(7) - 3, operator, y);
            boolean arcFromLeft = random.nextBoolean();
            DiscreteDomain<Integer> to = holed(random);
            for (int from = -6; from <= 6; from++) {
                boolean scanned = false;
                for (Integer value : to.toList()) scanned |= constraint.isSatisfiedByArcValues(arcFromLeft, from, value);
                assertThat(constraint.hasSupportAlongArc(arcFromLeft, from, to))
                        .as("%s, from %s %d to %s", constraint, arcFromLeft ? "left" : "right", from, to)
                        .isEqualTo(scanned);
            }
        }
    }

    @Test
    void hasSupportAlongArc_emptyOrNonNumericTo_scans() {
        Variable<Integer> x = VARIABLE_FACTORY.create("x_scan");
        Variable<Integer> y = VARIABLE_FACTORY.create("y_scan");
        BinaryOffsetConstraint<Integer> constraint = BinaryOffsetConstraint.of(x, 1, Operator.LEQ, y);
        assertThat(constraint.hasSupportAlongArc(true, 2, NumericEmptyDomain.<Integer>instance())).isFalse();
        assertThat(constraint.hasSupportAlongArc(true, 2, new ObjectSingletonDomain<>(3))).isTrue();
        assertThat(constraint.hasSupportAlongArc(true, 2, new ObjectSingletonDomain<>(2))).isFalse();
    }

    /** A random subset of [-4, 4], never empty. */
    private static DiscreteDomain<Integer> holed(Random random) {
        List<Integer> values = new ArrayList<>();
        for (int value = -4; value <= 4; value++) if (random.nextInt(3) == 0) values.add(value);
        if (values.isEmpty()) values.add(random.nextInt(9) - 4);
        return NumericDiscreteDomain.of(values.toArray(Integer[]::new));
    }
}
