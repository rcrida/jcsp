package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryPredicateConstraint;
import io.github.rcrida.jcsp.domains.BooleanDomain;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class NotAndConstraintTest {
    private static final Variable.Factory F = new Variable.Factory();
    private static final Variable<Integer> A = F.create("a");
    private static final Variable<Integer> B = F.create("b");
    private static final UnaryComparatorConstraint<Integer> A_EQ_3 = UnaryComparatorConstraint.of(A, Operator.EQ, 3);
    private static final UnaryComparatorConstraint<Integer> B_EQ_4 = UnaryComparatorConstraint.of(B, Operator.EQ, 4);
    private static final NotAndConstraint NOT_BOTH = AndConstraint.of(Set.of(A_EQ_3, B_EQ_4)).negation();

    @Test
    void isSatisfiedBy_holdsExactlyWhenSomeConjunctFails() {
        assertThat(NOT_BOTH.isSatisfiedBy(Valuation.of(Map.of(A, 3, B, 4)))).isFalse();
        assertThat(NOT_BOTH.isSatisfiedBy(Valuation.of(Map.of(A, 3, B, 5)))).isTrue();
        assertThat(NOT_BOTH.isSatisfiedBy(Valuation.of(Map.of(A, 2, B, 4)))).isTrue();
    }

    @Test
    void getRelation_negatesTheConjunction() {
        assertThat(NOT_BOTH.getRelation()).isEqualTo("NOT " + NOT_BOTH.getConjunction().getRelation());
    }

    @Test
    void propagate_twoConjunctsOpen_noChange() {
        assertThat(NOT_BOTH.propagate(Map.of(A, IntRangeDomain.of(1, 5), B, IntRangeDomain.of(1, 5))).orElseThrow()).isEmpty();
    }

    @Test
    void propagate_oneConjunctEntailed_propagatesTheOthersNegation() {
        var result = NOT_BOTH.propagate(Map.of(A, IntRangeDomain.of(3, 3), B, IntRangeDomain.of(1, 5))).orElseThrow();
        assertThat(((DiscreteDomain<Integer>) result.get(B)).toList()).containsExactly(1, 2, 3, 5);
    }

    @Test
    void propagate_oneConjunctAlreadyFailed_noChange() {
        assertThat(NOT_BOTH.propagate(Map.of(A, IntRangeDomain.of(2, 2), B, IntRangeDomain.of(1, 5))).orElseThrow()).isEmpty();
    }

    @Test
    void propagate_everyConjunctEntailed_infeasible() {
        assertThat(NOT_BOTH.propagate(Map.of(A, IntRangeDomain.of(3, 3), B, IntRangeDomain.of(4, 4)))).isEmpty();
    }

    @Test
    void propagate_lastOpenConjunctNotNegatable_noChange() {
        var notBoth = AndConstraint.of(Set.of(A_EQ_3, UnaryPredicateConstraint.<Integer>of(B, v -> v == 4))).negation();
        assertThat(notBoth.propagate(Map.of(A, IntRangeDomain.of(3, 3), B, IntRangeDomain.of(1, 5))).orElseThrow()).isEmpty();
    }

    @Test
    void explainInfeasible_everyVariableSingleton_citesThemAll() {
        var reason = NOT_BOTH.explainInfeasible(Map.of(A, IntRangeDomain.of(3, 3), B, IntRangeDomain.of(4, 4)));
        assertThat(reason).contains(GroundNogoodConstraint.fromReason(Map.of(A, 3, B, 4)).orElseThrow());
    }

    @Test
    void explainInfeasible_aVariableOpen_declines() {
        assertThat(NOT_BOTH.explainInfeasible(Map.of(A, IntRangeDomain.of(3, 3), B, IntRangeDomain.of(1, 5)))).isEmpty();
    }

    @Test
    void addedToAProblemDirectly_prunesAtTheRoot() {
        Variable<Integer> x = F.create("x_direct"), y = F.create("y_direct");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(3, 3))
                .variableDomain(y, IntRangeDomain.of(1, 5))
                .constraint(AndConstraint.of(Set.of(UnaryComparatorConstraint.of(x, Operator.EQ, 3),
                        UnaryComparatorConstraint.of(y, Operator.EQ, 4))).negation())
                .build();
        var pruned = FixpointPropagation.FULL.applyFixpoint(csp, null, SolverListener.NONE, new Statistics(),
                Cancellation.NEVER).orElseThrow();
        assertThat(((DiscreteDomain<Integer>) pruned.getVariableDomains().get(y)).toList()).containsExactly(1, 2, 3, 5);
    }

    @Test
    void reifiedConjunction_falseIndicator_prunesTheLastOpenConjunctAtTheRoot() {
        Variable<Boolean> indicator = F.create("ind");
        Variable<Integer> x = F.create("x"), y = F.create("y");
        var body = AndConstraint.of(Set.of(UnaryComparatorConstraint.of(x, Operator.EQ, 2),
                AbsoluteDifferenceConstraint.of(x, y, Operator.EQ, 1)));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(indicator, BooleanDomain.INSTANCE)
                .variableDomain(x, IntRangeDomain.of(2, 2))
                .variableDomain(y, IntRangeDomain.of(0, 4))
                .reifyConstraint(indicator, body)
                .equalsConstraint(indicator, false)
                .build();
        var ys = Solver.Factory.INSTANCE.createSolver(csp).getSolutions().map(s -> s.getValue(y).orElseThrow()).toList();
        assertThat(ys).containsExactlyInAnyOrder(0, 2, 4);
    }
}
