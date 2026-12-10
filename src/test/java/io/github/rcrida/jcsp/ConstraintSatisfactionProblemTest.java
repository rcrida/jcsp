package io.github.rcrida.jcsp;

import lombok.val;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.constraints.nary.NogoodConstraint;
import io.github.rcrida.jcsp.constraints.binary.Arc;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.domains.BooleanDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.NSW;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.NT;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.Q;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.SA;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.T;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.V;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.WA;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.DOMAIN;

@ExtendWith(MockitoExtension.class)
public class ConstraintSatisfactionProblemTest {
    final Variable.Factory VARIABLE_FACTORY = new Variable.Factory();
    @Mock
    Domain<Integer> domain;

    @Test
    void validateConstraints() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        assertThatThrownBy(() -> ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .notEqualsConstraint(a, b)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Constraints reference unknown variables [B]");
    }

    @Test
    void validateConstraints_boundedDomainWithUnsupportedConstraint() {
        Variable<Double> a = VARIABLE_FACTORY.create("A");
        Variable<Double> b = VARIABLE_FACTORY.create("B");
        assertThatThrownBy(() -> ConstraintSatisfactionProblem.builder()
                .variableDomain(a, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .variableDomain(b, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .notEqualsConstraint(a, b)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("BoundedDomain")
                .hasMessageContaining("BinaryNotEqualsConstraint");
    }

    @Test
    void validateConstraints_boundedDomainWithUnsupportedConstraintInsideAndConstraint_recursivelyRejected() {
        Variable<Double> a = VARIABLE_FACTORY.create("A");
        Variable<Double> b = VARIABLE_FACTORY.create("B");
        var and = io.github.rcrida.jcsp.constraints.nary.AndConstraint.of(
                Set.of(BinaryNotEqualsConstraint.of(a, b)));
        assertThatThrownBy(() -> ConstraintSatisfactionProblem.builder()
                .variableDomain(a, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .variableDomain(b, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .constraint(and)
                .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("BoundedDomain")
                .hasMessageContaining("BinaryNotEqualsConstraint");
    }

    @Test
    void validateConstraints_andConstraintWrappingCompatibleConstraint_allowed() {
        Variable<Double> a = VARIABLE_FACTORY.create("A");
        var and = io.github.rcrida.jcsp.constraints.nary.AndConstraint.of(
                Set.of(io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint.of(a, Operator.GEQ, 1.0)));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .constraint(and)
                .build();
        assertThat(csp.getVariableDomains()).containsKey(a);
    }

    @Test
    void validateConstraints_unsupportedConstraintNotReferencingBoundedDomain_allowed() {
        Variable<Double> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> x = VARIABLE_FACTORY.create("X");
        Variable<Integer> y = VARIABLE_FACTORY.create("Y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .variableDomain(x, IntRangeDomain.of(0, 5))
                .variableDomain(y, IntRangeDomain.of(0, 5))
                .sumConstraint(Set.of(a), Operator.EQ, 5.0)
                .notEqualsConstraint(x, y)
                .build();
        assertThat(csp.getVariableDomains()).containsKeys(a, x, y);
    }

    @Test
    void validateConstraints_boundedDomainWithSumConstraint_allowed() {
        Variable<Double> a = VARIABLE_FACTORY.create("A");
        Variable<Double> b = VARIABLE_FACTORY.create("B");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .variableDomain(b, io.github.rcrida.jcsp.domains.IntervalDomain.of(0.0, 10.0))
                .sumConstraint(Set.of(a, b), Operator.EQ, 10.0)
                .build();
        assertThat(csp.getVariableDomains()).containsKeys(a, b);
    }

    @Test
    void getNeightbours() {
        val csp = AustraliaMapColouringTest.problem();
        val expected = Map.of(
                WA, Set.of(NT, SA),
                NT, Set.of(WA, SA, Q),
                SA, Set.of(WA, NT, Q, NSW, V),
                Q, Set.of(NT, SA, NSW),
                NSW, Set.of(SA, Q, V),
                V, Set.of(SA, NSW),
                T, Set.of()
        );
        assertThat(csp.getNeighbours()).isEqualTo(expected);
    }

    @Test
    void decomposeSubproblems_noVariables_returnsEmpty() {
        assertThat(ConstraintSatisfactionProblem.builder().build().decomposeSubproblems()).isEmpty();
    }

    @Test
    void decomposeSubproblems() {
        val csp = AustraliaMapColouringTest.problem();
        val expected = Set.of(
                ConstraintSatisfactionProblem.builder()
                        .variableDomain(WA, DOMAIN)
                        .variableDomain(NT, DOMAIN)
                        .variableDomain(Q, DOMAIN)
                        .variableDomain(NSW, DOMAIN)
                        .variableDomain(V, DOMAIN)
                        .variableDomain(SA, DOMAIN)
                        .notEqualsConstraint(SA, WA)
                        .notEqualsConstraint(SA, NT)
                        .notEqualsConstraint(SA, Q)
                        .notEqualsConstraint(SA, NSW)
                        .notEqualsConstraint(SA, V)
                        .notEqualsConstraint(WA, NT)
                        .notEqualsConstraint(NT, Q)
                        .notEqualsConstraint(Q, NSW)
                        .notEqualsConstraint(NSW, V)
                        .build(),
                ConstraintSatisfactionProblem.builder()
                        .variableDomain(T, DOMAIN)
                        .build()
        );
        assertThat(csp.decomposeSubproblems()).hasValue(expected);
        assertThat(csp.decomposeSubproblems()).hasValue(expected);
    }

    @Test
    void decomposeSubproblems_predicate_bridgeVariableRejected_findsIndependentComponents() {
        // d bridges {x1,x2} and {x3,x4} into one connected component in the *unrestricted* graph
        // (x2-x1-d-x3-x4). Excluding d from connectivity reveals the two groups are otherwise
        // independent -- the scenario BisectionConditioningSolver needs (an already-singleton
        // variable threading two constraints shouldn't force everything into one component).
        Variable<Integer> d = VARIABLE_FACTORY.create("bridge");
        Variable<Integer> x1 = VARIABLE_FACTORY.create("x1");
        Variable<Integer> x2 = VARIABLE_FACTORY.create("x2");
        Variable<Integer> x3 = VARIABLE_FACTORY.create("x3");
        Variable<Integer> x4 = VARIABLE_FACTORY.create("x4");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(d, domain)
                .variableDomain(x1, domain)
                .variableDomain(x2, domain)
                .variableDomain(x3, domain)
                .variableDomain(x4, domain)
                .notEqualsConstraint(x1, d)
                .notEqualsConstraint(x3, d)
                .notEqualsConstraint(x1, x2)
                .notEqualsConstraint(x3, x4)
                .build();

        assertThat(csp.decomposeSubproblems()).isEmpty();

        var restricted = csp.decomposeSubproblems(v -> !v.equals(d));
        assertThat(restricted).isPresent();
        assertThat(restricted.get()).hasSize(2);
        // Connectivity excludes d, but each component's own constraints still reference it, so it's
        // still included (duplicated) in every sub-CSP that needs it -- only connectivity, not
        // sub-CSP membership, is restricted.
        assertThat(restricted.get()).allSatisfy(sub -> assertThat(sub.getVariableDomains()).containsKey(d));
    }

    @Test
    void decomposeSubproblems_predicate_rejectsEverything_returnsEmpty() {
        Variable<Integer> a = VARIABLE_FACTORY.create("predicate_reject_a");
        val csp = ConstraintSatisfactionProblem.builder().variableDomain(a, domain).build();
        assertThat(csp.decomposeSubproblems(v -> false)).isEmpty();
    }

    @Test
    void decomposeSubproblems_predicate_acceptedVariablesStillOneComponent_returnsEmpty() {
        Variable<Integer> a = VARIABLE_FACTORY.create("predicate_connected_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("predicate_connected_b");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .notEqualsConstraint(a, b)
                .build();
        assertThat(csp.decomposeSubproblems(v -> true)).isEmpty();
    }

    @Test
    void getAllBinaryArcs_bothDirectionsPerBinaryConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("arcs_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("arcs_b");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .notEqualsConstraint(a, b)
                .build();
        assertThat(csp.getAllBinaryArcs())
                .containsExactlyInAnyOrder(new Arc(a, b), new Arc(b, a));
    }

    @Test
    void aWideAllDifferent_givesNoArcsButStillDecomposesOnRequest() {
        Variable<Integer> a = VARIABLE_FACTORY.create("wide_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("wide_b");
        Variable<Integer> c = VARIABLE_FACTORY.create("wide_c");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .variableDomain(c, domain)
                .allDiffConstraint(Set.of(a, b, c))
                .build();

        assertThat(csp.getAllBinaryArcs()).isEmpty();
        assertThat(csp.hasBinaryConstraints()).isTrue();
        assertThat(csp.mayHoldBinaryConstraintOf(BinaryNotEqualsConstraint.class)).isTrue();
        assertThat(csp.mayHoldBinaryConstraintOf(io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint.class)).isFalse();
        assertThat(csp.getAllBinaryConstraints()).containsExactlyInAnyOrder(
                BinaryNotEqualsConstraint.of(a, b), BinaryNotEqualsConstraint.of(a, c), BinaryNotEqualsConstraint.of(b, c));
        assertThat(csp.getAllBinaryConstraints()).isSameAs(csp.getAllBinaryConstraints());
    }

    @Test
    void aTwoVariableAllDifferent_keepsItsArc() {
        Variable<Integer> a = VARIABLE_FACTORY.create("narrow_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("narrow_b");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .allDiffConstraint(Set.of(a, b))
                .build();

        assertThat(csp.getAllBinaryArcs()).containsExactlyInAnyOrder(new Arc(a, b), new Arc(b, a));
        assertThat(csp.hasBinaryConstraints()).isTrue();
        assertThat(csp.mayHoldBinaryConstraintOf(BinaryNotEqualsConstraint.class)).isTrue();
        assertThat(csp.getAllBinaryConstraints()).containsExactly(BinaryNotEqualsConstraint.of(a, b));
    }

    @Test
    void noBinaryConstraints_hasNone() {
        Variable<Integer> a = VARIABLE_FACTORY.create("none_a");
        val csp = ConstraintSatisfactionProblem.builder().variableDomain(a, domain).build();

        assertThat(csp.hasBinaryConstraints()).isFalse();
        assertThat(csp.mayHoldBinaryConstraintOf(BinaryNotEqualsConstraint.class)).isFalse();
    }

    @Test
    void getConstraintsTouching_structuralOnly() {
        Variable<Integer> a = VARIABLE_FACTORY.create("touch_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("touch_b");
        Variable<Integer> c = VARIABLE_FACTORY.create("touch_c");
        val ab = BinaryNotEqualsConstraint.of(a, b);
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .variableDomain(c, domain)
                .constraint(ab)
                .build();
        assertThat(csp.getConstraintsTouching(a)).containsExactly(ab);
        assertThat(csp.getConstraintsTouching(b)).containsExactly(ab);
        assertThat(csp.getConstraintsTouching(c)).isEmpty();
    }

    @Test
    void getConstraintsTouching_unionsNogoodsViaLiveIndex() {
        Variable<Integer> a = VARIABLE_FACTORY.create("touch_ng_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("touch_ng_b");
        val ab = BinaryNotEqualsConstraint.of(a, b);
        NogoodConstraint nogood = GroundNogoodConstraint.of(Map.of(a, 1));
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .constraint(ab)
                .build()
                .withNogoods(Set.of(nogood), Map.of(a, Set.of(nogood)));
        assertThat(csp.getConstraintsTouching(a)).containsExactlyInAnyOrder(ab, nogood);
        // b participates in no nogood, so the live index keeps it out of b's set.
        assertThat(csp.getConstraintsTouching(b)).containsExactly(ab);
    }

    @Test
    void getStructuralConstraintsTouching_leavesOutTheNogoods() {
        Variable<Integer> a = VARIABLE_FACTORY.create("touch_struct_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("touch_struct_b");
        val ab = BinaryNotEqualsConstraint.of(a, b);
        NogoodConstraint nogood = GroundNogoodConstraint.of(Map.of(a, 1));
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .constraint(ab)
                .build()
                .withNogoods(Set.of(nogood), Map.of(a, Set.of(nogood)));
        assertThat(csp.getConstraintsTouching(a)).containsExactlyInAnyOrder(ab, nogood);
        assertThat(csp.getStructuralConstraintsTouching(a)).containsExactly(ab);
    }

    @Test
    void getConstraintsTouching_withoutLiveIndex_returnsEveryNogood() {
        Variable<Integer> a = VARIABLE_FACTORY.create("touch_noidx_a");
        Variable<Integer> b = VARIABLE_FACTORY.create("touch_noidx_b");
        val ab = BinaryNotEqualsConstraint.of(a, b);
        NogoodConstraint nogood = GroundNogoodConstraint.of(Map.of(a, 1));
        // Builder-supplied nogoods have no NogoodStore behind them, so nogoodsByVariable is null and
        // every nogood is conservatively returned for every variable.
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .constraint(ab)
                .nogood(nogood)
                .build();
        assertThat(csp.getConstraintsTouching(b)).containsExactlyInAnyOrder(ab, nogood);
    }

    @Test
    void isCyclic() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> c = VARIABLE_FACTORY.create("C");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .variableDomain(c, domain)
                .allDiffConstraint(Set.of(a, b, c))
                .build();
        assertThat(csp.isCyclic()).isTrue();
        assertThat(csp.isTree()).isFalse();
    }

    @Test
    void isFullyConnected() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .build();
        assertThat(csp.isFullyConnected()).isFalse();
        assertThat(csp.isTree()).isFalse();
    }

    @Test
    void isTree_singleVariable() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .build();
        assertThat(csp.isTree()).isTrue();
    }

    @Test
    void isTree_aPathTooLongToRecurseAlongIsAnalysedOnAnExplicitStack() throws InterruptedException {
        // Cycle detection walks the constraint graph depth first, and a path of n variables is n
        // levels deep. 20,000 of them on a 256KB stack overflow a search that recurses once per
        // variable, and are fine for one that keeps its path on the heap.
        boolean isTree = SmallStack.call(() -> {
            var builder = ConstraintSatisfactionProblem.builder();
            List<Variable<Integer>> path = new ArrayList<>();
            for (int i = 0; i < 20_000; i++) {
                Variable<Integer> variable = VARIABLE_FACTORY.create("path" + i);
                path.add(variable);
                builder.variableDomain(variable, domain);
            }
            for (int i = 0; i + 1 < path.size(); i++) {
                builder.notEqualsConstraint(path.get(i), path.get(i + 1));
            }
            return builder.build().isTree();
        });

        assertThat(isTree).isTrue();
    }

    @Test
    void isTree_singleConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> c = VARIABLE_FACTORY.create("C");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, domain)
                .variableDomain(b, domain)
                .variableDomain(c, domain)
                .notEqualsConstraint(a, b)
                .notEqualsConstraint(a, c)
                .build();
        assertThat(csp.isTree()).isTrue();
    }

    @Test
    void valid_multipleConstraintsBetweenVariables() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 100))
                .variableDomain(b, IntRangeDomain.of(0, 100))
                .notEqualsConstraint(a, b)
                .constraint(BinaryOffsetConstraint.<Integer>builder().left(a).right(b).offset(0).operator(Operator.NEQ).build())
                .build();
        assertThat(csp.isTree()).isTrue();
    }

    @Test
    void exactlyOneConstraint_singleVariable_emitsUnaryComparatorConstraint() {
        Variable<Boolean> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, BooleanDomain.INSTANCE)
                .exactlyOneConstraint(Set.of(a))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
        assertThat(csp.getConstraints().iterator().next())
                .isInstanceOf(UnaryComparatorConstraint.class);
    }

    @Test
    void builder_notEqualsChainConstraint_asserts() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        assertThatThrownBy(() -> ConstraintSatisfactionProblem.builder().notEqualsChainConstraint(List.of(a)))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void builder_predicateConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 100))
                .predicateConstraint(a, (Integer v) -> v > 3)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_sumConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 10))
                .variableDomain(b, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(a, b), Operator.EQ, 5)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_countConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 3))
                .variableDomain(b, IntRangeDomain.of(0, 3))
                .countConstraint(Set.of(a, b), 1, Operator.EQ, 1)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_linearConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 5))
                .variableDomain(b, IntRangeDomain.of(0, 5))
                .linearConstraint(Map.of(a, 2, b, 3), Operator.EQ, 12)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_sumConstraintWithVariableTarget() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> target = VARIABLE_FACTORY.create("target");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 10))
                .variableDomain(b, IntRangeDomain.of(0, 10))
                .variableDomain(target, IntRangeDomain.of(0, 20))
                .sumConstraint(Set.of(a, b), Operator.EQ, target)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_absoluteDifferenceConstraintWithVariableTarget() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> target = VARIABLE_FACTORY.create("target");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 10))
                .variableDomain(b, IntRangeDomain.of(0, 10))
                .variableDomain(target, IntRangeDomain.of(0, 10))
                .absoluteDifferenceConstraint(a, b, Operator.EQ, target)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_linearConstraintWithVariableTarget() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> target = VARIABLE_FACTORY.create("target");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 5))
                .variableDomain(b, IntRangeDomain.of(0, 5))
                .variableDomain(target, IntRangeDomain.of(0, 30))
                .linearConstraint(Map.of(a, 2, b, 3), Operator.EQ, target)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_countConstraintWithVariableTarget() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> target = VARIABLE_FACTORY.create("target");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 5))
                .variableDomain(b, IntRangeDomain.of(0, 5))
                .variableDomain(target, IntRangeDomain.of(0, 2))
                .countConstraint(Set.of(a, b), 3, Operator.EQ, target)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_amongConstraintWithVariableTarget() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> target = VARIABLE_FACTORY.create("target");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 5))
                .variableDomain(b, IntRangeDomain.of(0, 5))
                .variableDomain(target, IntRangeDomain.of(0, 2))
                .amongConstraint(Set.of(a, b), Set.of(3, 4), Operator.EQ, target)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void countConstraintWithVariableTarget_solutionsMatchRealCount() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> target = VARIABLE_FACTORY.create("target");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 3))
                .variableDomain(b, IntRangeDomain.of(0, 3))
                .variableDomain(target, IntRangeDomain.of(0, 2))
                .countConstraint(Set.of(a, b), 3, Operator.EQ, target)
                .build();
        val solutions = Solver.Factory.INSTANCE.createSolver(csp).getSolutions().toList();
        assertThat(solutions).isNotEmpty();
        for (Assignment solution : solutions) {
            int count = 0;
            if (solution.getValue(a).orElseThrow() == 3) count++;
            if (solution.getValue(b).orElseThrow() == 3) count++;
            assertThat(count).isEqualTo(solution.getValue(target).orElseThrow());
        }
    }

    @Test
    void sumConstraintWithVariableTarget_propagatesBidirectionally() {
        // a in [0,3], b in [0,3], target pre-narrowed to [0,4] -> forces a+b<=4, and since a,b are
        // otherwise free, the solver must only return solutions respecting the (pre-narrowed)
        // target's upper bound, not the full [0,6] the unconstrained sum could otherwise reach
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> target = VARIABLE_FACTORY.create("target");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 3))
                .variableDomain(b, IntRangeDomain.of(0, 3))
                .variableDomain(target, IntRangeDomain.of(0, 4))
                .sumConstraint(Set.of(a, b), Operator.EQ, target)
                .build();
        val solutions = Solver.Factory.INSTANCE.createSolver(csp).getSolutions().toList();
        assertThat(solutions).isNotEmpty();
        for (Assignment solution : solutions) {
            int sum = solution.getValue(a).orElseThrow() + solution.getValue(b).orElseThrow();
            assertThat(sum).isEqualTo(solution.getValue(target).orElseThrow());
            assertThat(sum).isLessThanOrEqualTo(4);
        }
    }

    @Test
    void builder_cumulativeConstraint() {
        Variable<Integer> s1 = VARIABLE_FACTORY.create("s1");
        Variable<Integer> s2 = VARIABLE_FACTORY.create("s2");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s1, IntRangeDomain.of(0, 5))
                .variableDomain(s2, IntRangeDomain.of(0, 5))
                .cumulativeConstraint(List.of(s1, s2), List.of(2, 2), List.of(1, 1), 1)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_lexConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> c = VARIABLE_FACTORY.create("C");
        Variable<Integer> d = VARIABLE_FACTORY.create("D");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3)).variableDomain(b, IntRangeDomain.of(1, 3))
                .variableDomain(c, IntRangeDomain.of(1, 3)).variableDomain(d, IntRangeDomain.of(1, 3))
                .lexConstraint(List.of(a, b), Operator.LEQ, List.of(c, d))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_globalCardinalityConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> c = VARIABLE_FACTORY.create("C");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .variableDomain(c, IntRangeDomain.of(1, 3))
                .globalCardinalityConstraint(Set.of(a, b, c), Map.of(1, 2, 2, 1))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_logicConstraint() {
        Variable<Boolean> a = VARIABLE_FACTORY.create("A");
        Variable<Boolean> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, io.github.rcrida.jcsp.domains.BooleanDomain.INSTANCE)
                .variableDomain(b, io.github.rcrida.jcsp.domains.BooleanDomain.INSTANCE)
                .logicConstraint(a, io.github.rcrida.jcsp.constraints.LogicOperator.OR, b)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_binaryComparatorConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 5))
                .variableDomain(b, IntRangeDomain.of(1, 5))
                .comparatorConstraint(a, Operator.LEQ, b)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_increasingConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> c = VARIABLE_FACTORY.create("C");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 5))
                .variableDomain(b, IntRangeDomain.of(1, 5))
                .variableDomain(c, IntRangeDomain.of(1, 5))
                .increasingConstraint(List.of(a, b, c))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_decreasingConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        Variable<Integer> c = VARIABLE_FACTORY.create("C");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 5))
                .variableDomain(b, IntRangeDomain.of(1, 5))
                .variableDomain(c, IntRangeDomain.of(1, 5))
                .decreasingConstraint(List.of(a, b, c))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_elementConstraint() {
        Variable<Integer> idx = VARIABLE_FACTORY.create("idx");
        Variable<Integer> res = VARIABLE_FACTORY.create("res");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(idx, IntRangeDomain.of(1, 3))
                .variableDomain(res, IntRangeDomain.of(10, 30))
                .elementConstraint(idx, res, List.of(10, 20, 30))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_tuplesConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 3))
                .variableDomain(b, IntRangeDomain.of(0, 3))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(a, 1, b, 2)),
                        Assignment.of(Map.of(a, 2, b, 1))))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_valueDisjunctionConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 3))
                .variableDomain(b, IntRangeDomain.of(0, 3))
                .valueDisjunctionConstraint(Map.of(a, 1, b, 2))
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void builder_valueConjunctionConstraint() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 3))
                .variableDomain(b, IntRangeDomain.of(0, 3))
                .valueConjunctionConstraint(Map.of(a, 1, b, 2), Operator.EQ)
                .build();
        assertThat(csp.getConstraints()).hasSize(1);
    }

    @Test
    void equals_distinguishesCspsWithSameVariablesButDifferentConstraints() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val withConstraint = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .notEqualsConstraint(a, b)
                .build();
        val withoutConstraint = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .build();
        assertThat(withConstraint).isNotEqualTo(withoutConstraint);

        val sameConstraint = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .notEqualsConstraint(a, b)
                .build();
        assertThat(withConstraint).isEqualTo(sameConstraint);
        assertThat(withConstraint.hashCode()).isEqualTo(sameConstraint.hashCode());
    }

    @Test
    void equals_ignoresNogoods() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .build();
        val withNogood = csp.withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(a, 1))));
        assertThat(csp).isEqualTo(withNogood);
        assertThat(csp.hashCode()).isEqualTo(withNogood.hashCode());
    }

    @Test
    void withNogoods_foldsIntoGetConstraintsWithoutMutatingOriginal() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .build();
        val nogood = GroundNogoodConstraint.of(Map.of(a, 1, b, 2));
        val withNogood = csp.withNogoods(Set.of(nogood));
        assertThat(withNogood.getConstraints()).containsExactly(nogood);
        assertThat(csp.getConstraints()).isEmpty();
    }

    @Test
    void withNogoods_doesNotAffectConstraintGraph() {
        // A NogoodConstraint is neither a BinaryConstraint nor BinaryDecomposable, so even though this
        // nogood spans both variables it must not show up in neighbours/connectivity analysis --
        // withNogoods reuses the existing ConstraintGraph untouched rather than recomputing it.
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .build();
        val withNogood = csp.withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(a, 1, b, 2))));
        assertThat(withNogood.getNeighbours(a)).isEmpty();
        assertThat(withNogood.getNeighbours(b)).isEmpty();
        assertThat(withNogood.isFullyConnected()).isFalse();
    }

    @Test
    void withNogoods_replacesPreviouslySetNogoods() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .build();
        val first = csp.withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(a, 1))));
        val second = first.withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(a, 2))));
        assertThat(second.getConstraints()).containsExactly(GroundNogoodConstraint.of(Map.of(a, 2)));
    }

    @Test
    void withStructureOf_keepsItsDomainsAndNogoodsOverTheTemplatesGraph() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val root = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .build();
        val template = root.toBuilder().constraint(BinaryNotEqualsConstraint.of(a, b)).build();
        val nogood = GroundNogoodConstraint.of(Map.of(a, 3));
        val node = root.withDomain(a, IntRangeDomain.of(1, 2)).withNogoods(Set.of(nogood));

        val structured = node.withStructureOf(template);

        assertThat(structured.getDomain(a)).isEqualTo(IntRangeDomain.of(1, 2));
        assertThat(structured.getConstraints()).containsExactlyInAnyOrder(BinaryNotEqualsConstraint.of(a, b), nogood);
        assertThat(structured.getNeighbours(a)).containsExactly(b);
        assertThat(structured.propagatorStatesOwner()).isSameAs(template.propagatorStatesOwner());
        assertThat(structured.getDeclaredDomains()).isSameAs(template.getDeclaredDomains());
    }

    @Test
    void withStructureOf_aTemplateOverOtherVariables_asserts() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> b = VARIABLE_FACTORY.create("B");
        val one = ConstraintSatisfactionProblem.builder().variableDomain(a, IntRangeDomain.of(1, 3)).build();
        val two = one.toBuilder().variableDomain(b, IntRangeDomain.of(1, 3)).build();
        assertThatThrownBy(() -> one.withStructureOf(two)).isInstanceOf(AssertionError.class);
    }

    @Test
    void withNogoods_referencingUnknownVariable_asserts() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        Variable<Integer> stray = VARIABLE_FACTORY.create("stray");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .build();
        assertThatThrownBy(() -> csp.withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(stray, 1)))))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void withNogoodsAndIndex_attachesIndexToCsp() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .build();
        val nogood = GroundNogoodConstraint.of(Map.of(a, 1));
        val index = Map.<Variable<?>, Set<NogoodConstraint>>of(a, Set.of(nogood));
        val withIndex = csp.withNogoods(Set.of(nogood), index);
        assertThat(withIndex.getNogoodsByVariable()).isEqualTo(index);
    }

    @Test
    void withNogoodsAndIndex_sameNogoodsReference_returnsSameInstance() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .build();
        val nogoods = Set.<NogoodConstraint>of(GroundNogoodConstraint.of(Map.of(a, 1)));
        val first = csp.withNogoods(nogoods, Map.of());
        val second = first.withNogoods(nogoods, Map.of(a, Set.of()));
        assertThat(second).isSameAs(first);
    }

    @Test
    void withDomain_preservesNogoodsByVariableIndex() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val nogood = GroundNogoodConstraint.of(Map.of(a, 1));
        val index = Map.<Variable<?>, Set<NogoodConstraint>>of(a, Set.of(nogood));
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .build()
                .withNogoods(Set.of(nogood), index);
        val narrowed = csp.withDomain(a, IntRangeDomain.of(1, 1));
        assertThat(narrowed.getNogoodsByVariable()).isEqualTo(index);
    }

    @Test
    void builder_nogood_calledTwice_combinesBothIntoOneSet() {
        // @Singular's generated equivalent was removed (see the builder method's javadoc); this
        // exercises its hand-written replacement's "already has some nogoods" combine branch --
        // every other nogood-related test calls .nogood(x) at most once per builder chain.
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val first = GroundNogoodConstraint.of(Map.of(a, 1));
        val second = GroundNogoodConstraint.of(Map.of(a, 2));
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .nogood(first)
                .nogood(second)
                .build();
        assertThat(csp.getNogoods()).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void toBuilder_carriesNogoodsForward() {
        Variable<Integer> a = VARIABLE_FACTORY.create("A");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .build()
                .withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(a, 1))));
        val rebuilt = csp.toBuilder().build();
        assertThat(rebuilt.getConstraints()).isEqualTo(csp.getConstraints());
    }

    @Test
    void getUnsplittableVariables_includesReifiedConstraintWithNonUnaryBody() {
        Variable<Integer> x = VARIABLE_FACTORY.create("x");
        Variable<Integer> y = VARIABLE_FACTORY.create("y");
        Variable<Boolean> b = VARIABLE_FACTORY.create("b");
        val csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .variableDomain(y, IntRangeDomain.of(1, 3))
                .variableDomain(b, BooleanDomain.INSTANCE)
                .reifyConstraint(b, BinaryNotEqualsConstraint.of(x, y))
                .build();
        assertThat(csp.getUnsplittableVariables()).containsExactlyInAnyOrder(b, x, y);
    }

    @Test
    void builderNumbersItsVariablesFromZeroAndRejectsARepeatedName() {
        val builder = ConstraintSatisfactionProblem.builder();
        assertThat(builder.createVariable("a", BooleanDomain.INSTANCE).getIndex()).isEqualTo(0);
        assertThat(builder.createVariable("b", BooleanDomain.INSTANCE).getIndex()).isEqualTo(1);
        assertThat(ConstraintSatisfactionProblem.builder().createVariable("a", BooleanDomain.INSTANCE).getIndex()).isEqualTo(0);
        assertThatThrownBy(() -> builder.createVariable("a", BooleanDomain.INSTANCE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void toBuilderContinuesTheParentsIndexSpaceAndNames() {
        val parentBuilder = ConstraintSatisfactionProblem.builder();
        parentBuilder.createVariable("a", BooleanDomain.INSTANCE);
        parentBuilder.createVariable("b", BooleanDomain.INSTANCE);
        val parent = parentBuilder.build();

        val childBuilder = parent.toBuilder();
        assertThat(childBuilder.createVariable("c", BooleanDomain.INSTANCE).getIndex()).isEqualTo(2);
        assertThatThrownBy(() -> childBuilder.createVariable("a", BooleanDomain.INSTANCE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(childBuilder.build().getNumVariables()).isEqualTo(3);
    }

    @Test
    void aSubproblemContinuesTheParentsIndexSpaceAndNames() {
        val builder = ConstraintSatisfactionProblem.builder();
        builder.createVariable("a", BooleanDomain.INSTANCE);
        builder.createVariable("b", BooleanDomain.INSTANCE);
        val subproblems = builder.build().decomposeSubproblems().orElseThrow();

        assertThat(subproblems).hasSize(2);
        for (val subproblem : subproblems) {
            val childBuilder = subproblem.toBuilder();
            assertThat(childBuilder.createVariable("c", BooleanDomain.INSTANCE).getIndex()).isEqualTo(2);
            assertThatThrownBy(() -> childBuilder.createVariable("a", BooleanDomain.INSTANCE))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aProblemBuiltFromVariablesMadeElsewhereContinuesTheirNumbering() {
        val elsewhere = new Variable.Factory();
        Variable<Boolean> a = elsewhere.create("a");
        Variable<Boolean> b = elsewhere.create("b");
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, BooleanDomain.INSTANCE)
                .variableDomain(b, BooleanDomain.INSTANCE)
                .build();

        val childBuilder = problem.toBuilder();
        assertThat(childBuilder.createVariable("c", BooleanDomain.INSTANCE).getIndex()).isEqualTo(2);
        assertThatThrownBy(() -> childBuilder.createVariable("a", BooleanDomain.INSTANCE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(childBuilder.build().getNumVariables()).isEqualTo(3);
    }

    @Test
    void aVariableMadeElsewhereCannotJoinOneTheBuilderIssued() {
        val builder = ConstraintSatisfactionProblem.builder();
        builder.createVariable("own", BooleanDomain.INSTANCE);
        Variable<Boolean> elsewhere = new Variable.Factory().create("elsewhere");
        builder.variableDomain(elsewhere, BooleanDomain.INSTANCE);

        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("do not share one lineage");
    }

    @Test
    void narrowingKeepsTheFactorySoALaterToBuilderStillContinues() {
        val builder = ConstraintSatisfactionProblem.builder();
        val a = builder.createVariable("a", IntRangeDomain.of(1, 3));
        val narrowed = builder.build()
                .withDomain(a, IntRangeDomain.of(1, 2))
                .withDomains(Map.of(a, IntRangeDomain.of(1, 1)))
                .withNogoods(Set.of());
        assertThat(narrowed.toBuilder().createVariable("b", BooleanDomain.INSTANCE).getIndex()).isEqualTo(1);
    }
}
