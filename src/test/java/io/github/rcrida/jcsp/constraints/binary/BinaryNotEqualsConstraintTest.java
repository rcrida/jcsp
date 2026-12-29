package io.github.rcrida.jcsp.constraints.binary;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class BinaryNotEqualsConstraintTest {
    final Variable.Factory VARIABLE_FACTORY = new Variable.Factory();

    Variable<Integer> left = VARIABLE_FACTORY.create("left");
    Variable<Integer> right = VARIABLE_FACTORY.create("right");
    BinaryNotEqualsConstraint<Integer> constraint;

    @BeforeEach
    void setUp() {
        constraint = BinaryNotEqualsConstraint.<Integer>builder()
                .left(left)
                .right(right)
                .build();
    }

    @Test
    void isSatisfied_true() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(left, 0, right, 1)))).isTrue();
    }

    @Test
    void isSatisfied_false() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(left, 0, right, 0)))).isFalse();
    }

    @Test
    void isSatisfied_unknowns() {
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of()))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(left, 0)))).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.of(Map.of(right, 1)))).isTrue();
    }

    @Test
    void mayPruneAlongArc_twoOrMoreToValues_declined() {
        // Two to-values support every from-value, so an arc revision can delete nothing.
        assertThat(constraint.mayPruneAlongArc(true, List.of(0, 1))).isFalse();
        assertThat(constraint.mayPruneAlongArc(false, List.of(0, 1, 2))).isFalse();
    }

    @Test
    void mayPruneAlongArc_singletonToValues_allowed() {
        // The one value could equal a from-value, which is exactly what revision deletes.
        assertThat(constraint.mayPruneAlongArc(true, List.of(0))).isTrue();
    }

    @Test
    void mayPruneAlongArc_emptyToValues_allowed() {
        // Nothing supports anything, so revision must run and empty the from-side domain out --
        // the reason the rule is size() <= 1 and not size() == 1.
        assertThat(constraint.mayPruneAlongArc(true, List.of())).isTrue();
    }

    @Test
    void getNeighbour() {
        assertThat(constraint.getNeighbour(left)).isEqualTo(right);
        assertThat(constraint.getNeighbour(right)).isEqualTo(left);
    }

    @Test
    void getNeighbour_incorrect() {
        assertThatThrownBy(() -> constraint.getNeighbour(VARIABLE_FACTORY.create("another")))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void testToString() {
        assertThat(constraint.toString()).isEqualTo("<(left, right), left != right>");
    }

    @Test
    void of_createsEquivalentConstraint() {
        assertThat(BinaryNotEqualsConstraint.of(left, right)).isEqualTo(constraint);
    }

    // --- propagate() ---

    @Test
    void propagate_leftSingleton_deletesFromRightWhenPresent() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(1),
                right, NumericDiscreteDomain.of(1, 2, 3));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(right)).isEqualTo(NumericDiscreteDomain.of(2, 3));
        assertThat(result.get()).doesNotContainKey(left);
    }

    @Test
    void propagate_leftSingleton_valueAbsentFromRight_returnsEmptyMap() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(1),
                right, NumericDiscreteDomain.of(2, 3));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagate_rightSingleton_deletesFromLeftWhenPresent() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(1, 2, 3),
                right, NumericDiscreteDomain.of(2));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(left)).isEqualTo(NumericDiscreteDomain.of(1, 3));
        assertThat(result.get()).doesNotContainKey(right);
    }

    @Test
    void propagate_neitherSingleton_returnsEmptyMap() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(1, 2),
                right, NumericDiscreteDomain.of(1, 2));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagate_bothSingletonDistinctValues_returnsEmptyMap() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(1),
                right, NumericDiscreteDomain.of(2));
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void propagate_bothSingletonSameValue_infeasible() {
        // The classic x != x conflict: left's own deletion attempt on right empties it.
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(5),
                right, NumericDiscreteDomain.of(5));
        assertThat(constraint.propagate(domains)).isEmpty();
    }

    // --- propagateWithReasons() ---

    @Test
    void propagateWithReasons_feasible_returnsEmptyReason() {
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(1),
                right, NumericDiscreteDomain.of(1, 2, 3));
        var result = constraint.propagateWithReasons(domains);
        assertThat(result.isInfeasible()).isFalse();
    }

    @Test
    void propagateWithReasons_infeasible_bothAlreadySingleton_attributesBothViaGroundReason() {
        // Infeasibility for this constraint can only ever arise when both sides are already
        // singleton with the same value -- deleting one value from a domain that still has 2+
        // values can never empty it. So ValueSetNogoodConstraint#fromCurrentState's own
        // allSingletonReason fast path always fires here, never its value-set fallback (unlike
        // BinaryEqualsConstraint, which can wipe a non-singleton side directly).
        var domains = Map.<Variable<?>, Domain<?>>of(
                left, NumericDiscreteDomain.of(5),
                right, NumericDiscreteDomain.of(5));
        var result = constraint.propagateWithReasons(domains);
        assertThat(result.isInfeasible()).isTrue();
        assertThat(result.reason()).isEqualTo(GroundNogoodConstraint.of(Map.of(left, 5, right, 5)));
    }

    @Test
    void isNecessarilySatisfied_leftSingletonMissingFromRight_isTrue() {
        assertThat(constraint.isNecessarilySatisfied(Map.of(left, NumericDiscreteDomain.of(1), right, NumericDiscreteDomain.of(2, 3)))).isTrue();
    }

    @Test
    void isNecessarilySatisfied_rightSingletonMissingFromLeft_isTrue() {
        assertThat(constraint.isNecessarilySatisfied(Map.of(left, NumericDiscreteDomain.of(2, 3), right, NumericDiscreteDomain.of(1)))).isTrue();
    }

    @Test
    void isNecessarilySatisfied_singletonStillOnTheOtherSide_isFalse() {
        assertThat(constraint.isNecessarilySatisfied(Map.of(left, NumericDiscreteDomain.of(2), right, NumericDiscreteDomain.of(2, 3)))).isFalse();
        assertThat(constraint.isNecessarilySatisfied(Map.of(left, NumericDiscreteDomain.of(2, 3), right, NumericDiscreteDomain.of(3)))).isFalse();
    }

    @Test
    void isNecessarilySatisfied_neitherSingletonButDisjoint_isTrue() {
        assertThat(constraint.isNecessarilySatisfied(Map.of(left, NumericDiscreteDomain.of(0, 1), right, NumericDiscreteDomain.of(2, 3)))).isTrue();
    }

    @Test
    void isNecessarilySatisfied_neitherSingletonAndOverlapping_isFalse() {
        assertThat(constraint.isNecessarilySatisfied(Map.of(left, NumericDiscreteDomain.of(0, 1), right, NumericDiscreteDomain.of(1, 3)))).isFalse();
    }
}
