package io.github.rcrida.jcsp.solver.backtrackingsearch.selector;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ConflictCreditTest {
    private final Variable.Factory factory = new Variable.Factory();
    private final Variable<Integer> v1 = factory.create("v1");
    private final Variable<Integer> v2 = factory.create("v2");
    private final Variable<Integer> v3 = factory.create("v3");
    private final Variable<Integer> v4 = factory.create("v4");

    /** v1 != v2, v1 != v3 and v3 != v4: v1 is the decision, v3-v4 the culprit away from it. */
    private final ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
            .variableDomain(v1, IntRangeDomain.of(0, 3))
            .variableDomain(v2, IntRangeDomain.of(0, 3))
            .variableDomain(v3, IntRangeDomain.of(0, 3))
            .variableDomain(v4, IntRangeDomain.of(0, 3))
            .notEqualsConstraint(v1, v2)
            .notEqualsConstraint(v1, v3)
            .notEqualsConstraint(v3, v4)
            .build();
    private final Constraint c34 = csp.getConstraints().stream()
            .filter(c -> c.getVariables().contains(v4)).findFirst().orElseThrow();
    private final Assignment v1Assigned = Assignment.of(Map.of(v1, 0));

    private DomWdegVariableSelector selector(ConflictCredit credit) {
        return new DomWdegVariableSelector(new LinkedHashSet<>(csp.getConstraints()), TieBreak.Factory.FIRST.create(Set.of()),
                credit);
    }

    /** The weighted degrees of {@code variables} with nothing assigned. */
    private static long[] degrees(DomWdegVariableSelector selector, Variable<?>... variables) {
        long[] degrees = new long[variables.length];
        for (int i = 0; i < variables.length; i++) degrees[i] = selector.weightedDegreeOf(variables[i], Assignment.empty());
        return degrees;
    }

    @Test
    void decision_creditsTheDecisionsActiveConstraints_ignoringTheCulprit() {
        var selector = selector(ConflictCredit.DECISION);
        selector.onConflict(new Conflict(v1, v1Assigned, c34));
        // c12 and c13 rise to 2; c34 stays 1.
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void culprit_creditsOnlyTheConstraintThatFailed() {
        var selector = selector(ConflictCredit.CULPRIT);
        selector.onConflict(new Conflict(v1, v1Assigned, c34));
        selector.onConflict(new Conflict(v1, v1Assigned, c34));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(1, 4, 3);
    }

    @Test
    void culprit_withNoCulprit_creditsTheDecision() {
        var selector = selector(ConflictCredit.CULPRIT);
        selector.onConflict(new Conflict(v1, v1Assigned));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void culprit_thatTheWeightsDontHold_creditsTheDecision() {
        var selector = selector(ConflictCredit.CULPRIT);
        selector.onConflict(new Conflict(v1, v1Assigned, GroundNogoodConstraint.of(Map.of(v3, 0, v4, 0))));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void culpritIsMatchedByIdentity_notByEquality() {
        var selector = selector(ConflictCredit.CULPRIT);
        Constraint equalCopy = ConstraintSatisfactionProblem.builder()
                .variableDomain(v3, IntRangeDomain.of(0, 3)).variableDomain(v4, IntRangeDomain.of(0, 3))
                .notEqualsConstraint(v3, v4).build().getConstraints().iterator().next();
        assertThat(equalCopy).isEqualTo(c34).isNotSameAs(c34);

        selector.onConflict(new Conflict(v1, v1Assigned, equalCopy));

        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void decisionAndCulprit_creditsBoth() {
        var selector = selector(ConflictCredit.DECISION_AND_CULPRIT);
        selector.onConflict(new Conflict(v1, v1Assigned, c34));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 4, 2);
    }

    @Test
    void decisionAndCulprit_withNoCulprit_creditsTheDecision() {
        var selector = selector(ConflictCredit.DECISION_AND_CULPRIT);
        selector.onConflict(new Conflict(v1, v1Assigned));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void factoriesPassTheirRuleToTheSelector() {
        for (var factory : new AdaptiveVariableSelector.Factory[] {
                AdaptiveVariableSelector.Factory.domWdeg(TieBreak.Factory.FIRST, ConflictCredit.CULPRIT),
                AdaptiveVariableSelector.Factory.cutsetFirst(TieBreak.Factory.FIRST, ConflictCredit.CULPRIT)}) {
            AdaptiveVariableSelector selector = factory.createSelector(new LinkedHashSet<>(csp.getConstraints()));
            // Crediting c34 twice makes v3 (4/4) the pick over v1 (4/2); crediting the decision
            // twice instead would make v1 (4/6) the pick.
            selector.onConflict(new Conflict(v1, v1Assigned, c34));
            selector.onConflict(new Conflict(v1, v1Assigned, c34));
            assertThat(selector.select(csp, Assignment.empty())).isEqualTo(v3);
        }
    }
}
