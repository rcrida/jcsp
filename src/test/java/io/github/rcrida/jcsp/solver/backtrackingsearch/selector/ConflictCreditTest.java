package io.github.rcrida.jcsp.solver.backtrackingsearch.selector;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.consistency.Culprit;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.NumericEmptyDomain;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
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

    /** {@code constraint} as a culprit that failed on the problem's declared domains. */
    private Culprit blame(Constraint constraint) {
        return new Culprit(constraint, csp.getVariableDomains());
    }

    private DomWdegVariableSelector selector(ConflictCredit credit) {
        return new DomWdegVariableSelector(new LinkedHashSet<>(csp.getConstraints()), TieBreak.Factory.FIRST.create(Set.of()),
                credit);
    }

    /** The weighted degrees of {@code variables} with nothing assigned. */
    private static double[] degrees(DomWdegVariableSelector selector, Variable<?>... variables) {
        double[] degrees = new double[variables.length];
        for (int i = 0; i < variables.length; i++) degrees[i] = selector.weightedDegreeOf(variables[i], Assignment.empty());
        return degrees;
    }

    @Test
    void decision_creditsTheDecisionsActiveConstraints_ignoringTheCulprit() {
        var selector = selector(ConflictCredit.DECISION);
        selector.onConflict(new Conflict(v1, v1Assigned, blame(c34)));
        // c12 and c13 rise to 2; c34 stays 1.
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void culprit_creditsOnlyTheConstraintThatFailed() {
        var selector = selector(ConflictCredit.CULPRIT);
        selector.onConflict(new Conflict(v1, v1Assigned, blame(c34)));
        selector.onConflict(new Conflict(v1, v1Assigned, blame(c34)));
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
        selector.onConflict(new Conflict(v1, v1Assigned, blame(GroundNogoodConstraint.of(Map.of(v3, 0, v4, 0)))));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void culpritIsMatchedByIdentity_notByEquality() {
        var selector = selector(ConflictCredit.CULPRIT);
        Constraint equalCopy = ConstraintSatisfactionProblem.builder()
                .variableDomain(v3, IntRangeDomain.of(0, 3)).variableDomain(v4, IntRangeDomain.of(0, 3))
                .notEqualsConstraint(v3, v4).build().getConstraints().iterator().next();
        assertThat(equalCopy).isEqualTo(c34).isNotSameAs(c34);

        selector.onConflict(new Conflict(v1, v1Assigned, blame(equalCopy)));

        assertThat(degrees(selector, v2, v3, v4)).containsExactly(2, 3, 1);
    }

    @Test
    void decisionAndCulprit_creditsBoth() {
        var selector = selector(ConflictCredit.DECISION_AND_CULPRIT);
        selector.onConflict(new Conflict(v1, v1Assigned, blame(c34)));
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
            selector.onConflict(new Conflict(v1, v1Assigned, blame(c34)));
            selector.onConflict(new Conflict(v1, v1Assigned, blame(c34)));
            assertThat(selector.select(csp, Assignment.empty())).isEqualTo(v3);
        }
    }

    @Test
    void caCd_spreadsTheCulpritsCreditOverItsUnassignedVariables_byTheirDomainSizes() {
        var selector = selector(ConflictCredit.CA_CD);
        // c34 has two unassigned variables: v3 with 2 values gets 1/(2*2), v4 with 4 values 1/(2*4).
        selector.onConflict(new Conflict(v1, v1Assigned, culpritOn(c34, 2, 4)));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(1, 2.25, 1.125);
        selector.onConflict(new Conflict(v1, v1Assigned, culpritOn(c34, 2, 4)));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(1, 2.5, 1.25);
    }

    @Test
    void caCd_givesAnAssignedVariableNothing_andAnEmptiedDomainCountsAsHalfAValue() {
        var selector = selector(ConflictCredit.CA_CD);
        Assignment v3Assigned = Assignment.of(Map.of(v1, 0, v3, 0));
        // Only v4 is unassigned: 1/(1*0.5), its emptied domain counting as half a value.
        selector.onConflict(new Conflict(v1, v3Assigned, culpritOn(c34, 1, 0)));
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(1, 2, 3);
    }

    @Test
    void caCd_sharesFollowTheirConstraintInAndOutOfTheWeightedDegree() {
        var selector = selector(ConflictCredit.CA_CD);
        Assignment v3Assigned = Assignment.of(Map.of(v3, 0));
        // Raised while c34 has one unassigned variable, so not counted until it has two again.
        assertThat(selector.weightedDegreeOf(v4, v3Assigned)).isZero();
        selector.onConflict(new Conflict(v1, v1Assigned, culpritOn(c34, 2, 4)));
        assertThat(selector.weightedDegreeOf(v4, v3Assigned)).isZero();
        assertThat(degrees(selector, v3, v4)).containsExactly(2.25, 1.125);
        assertThat(selector.weightedDegreeOf(v4, v3Assigned)).isZero();
        assertThat(degrees(selector, v3, v4)).containsExactly(2.25, 1.125);

        selector.onStagnation();

        assertThat(degrees(selector, v3, v4)).containsExactly(2, 1);
    }

    @Test
    void caCd_withoutAUsableCulprit_creditsTheDecision() {
        var selector = selector(ConflictCredit.CA_CD);
        selector.onConflict(new Conflict(v1, v1Assigned));
        selector.onConflict(new Conflict(v1, v1Assigned, blame(GroundNogoodConstraint.of(Map.of(v3, 0, v4, 0)))));
        selector.onConflict(new Conflict(v1, Assignment.of(Map.of(v1, 0, v3, 0, v4, 0)), blame(c34)));
        // Three decision credits: c12 to 4, and c13 to 3, as the last leaves v3 assigned.
        assertThat(degrees(selector, v2, v3, v4)).containsExactly(4, 4, 1);
    }

    /** c34 as a culprit that failed with v3 holding {@code v3Size} values and v4 {@code v4Size}. */
    private Culprit culpritOn(Constraint constraint, int v3Size, int v4Size) {
        Map<Variable<?>, Domain<?>> domains = new HashMap<>(csp.getVariableDomains());
        domains.put(v3, sized(v3Size));
        domains.put(v4, sized(v4Size));
        return new Culprit(constraint, domains);
    }

    private static Domain<?> sized(int size) {
        return size == 0 ? NumericEmptyDomain.instance() : IntRangeDomain.of(0, size - 1);
    }
}
