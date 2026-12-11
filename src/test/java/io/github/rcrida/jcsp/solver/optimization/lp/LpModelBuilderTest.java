package io.github.rcrida.jcsp.solver.optimization.lp;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.GlobalCardinalityConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryStarredTuplesConstraint;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.solver.LinearObjective;
import io.github.rcrida.jcsp.solver.optimization.lp.LpBound;
import io.github.rcrida.jcsp.solver.optimization.lp.LpModelBuilder;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.ojalgo.optimisation.Optimisation;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

public class LpModelBuilderTest {
    final Variable.Factory F = new Variable.Factory();

    @Test
    void sumBoundConstraint_geqLowerBound_findsCheaperVariable() {
        // minimize 2x+3y s.t. x+y>=4, x,y in [0,10]; cheapest is all-x: x=4,y=0, cost=8
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 10))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(x, y), Operator.GEQ, 4)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 2.0).coefficient(y, 3.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(8.0, within(1e-6));
        assertThat(bound.get().solution().get(x)).isCloseTo(4.0, within(1e-6));
        assertThat(bound.get().solution().get(y)).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void linearBoundConstraint_eqBound_forcesMinimum() {
        // minimize x s.t. 2x+y=10, y in [0,5], x in [0,10] -> x >= 2.5, achieved at y=5
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 10))
                .variableDomain(y, IntRangeDomain.of(0, 5))
                .linearConstraint(Map.of(x, 2, y, 1), Operator.EQ, 10)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(2.5, within(1e-6));
    }

    @Test
    void sumVariableConstraint_targetVariable_translatesTargetWithNegativeCoefficient() {
        // v1=1, v2=2 (fixed), v1+v2<=t, t in [0,10]; minimize t -> t=3
        Variable<Integer> v1 = F.create("v1");
        Variable<Integer> v2 = F.create("v2");
        Variable<Integer> t = F.create("t");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(v1, IntRangeDomain.of(1, 1))
                .variableDomain(v2, IntRangeDomain.of(2, 2))
                .variableDomain(t, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(v1, v2), Operator.LEQ, t)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(t, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(3.0, within(1e-6));
    }

    @Test
    void linearVariableConstraint_targetVariable_translatesWeightedTermsAndTarget() {
        // v1=2, v2=1 (fixed); 2*v1+3*v2<=t, t in [0,20]; minimize t -> t=7
        Variable<Integer> v1 = F.create("v1");
        Variable<Integer> v2 = F.create("v2");
        Variable<Integer> t = F.create("t");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(v1, IntRangeDomain.of(2, 2))
                .variableDomain(v2, IntRangeDomain.of(1, 1))
                .variableDomain(t, IntRangeDomain.of(0, 20))
                .linearConstraint(Map.of(v1, 2, v2, 3), Operator.LEQ, t)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(t, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(7.0, within(1e-6));
    }

    @Test
    void infeasibleRelaxation_returnsEmpty() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 1))
                .variableDomain(y, IntRangeDomain.of(0, 1))
                .sumConstraint(Set.of(x, y), Operator.GEQ, 5)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        assertThat(LpModelBuilder.solve(csp, objective)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Optimisation.State.class, names = {"OPTIMAL", "DISTINCT"})
    void interpret_optimalSolve_isTheBound(Optimisation.State state) {
        LpBound bound = new LpBound(3.0, Map.of());
        assertThat(LpModelBuilder.interpret(state, () -> bound)).containsSame(bound);
    }

    @Test
    void interpret_infeasibleSolve_isEmpty() {
        assertThat(LpModelBuilder.interpret(Optimisation.State.INFEASIBLE, () -> {
            throw new AssertionError("an infeasible solve has no bound to read");
        })).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Optimisation.State.class, names = {"FAILED", "INVALID", "UNBOUNDED", "UNEXPLORED", "VALID", "APPROXIMATE", "FEASIBLE"})
    void interpret_undecidedSolve_isUnknown_neitherPruningNorBounding(Optimisation.State state) {
        assertThat(LpModelBuilder.interpret(state, () -> {
            throw new AssertionError("only an optimal solve's value is a lower bound");
        })).contains(LpBound.UNKNOWN);
    }

    @Test
    void nonPropagatingOperator_rowSkipped() {
        // A NEQ sum constraint isn't modelled (mirrors SumBoundConstraint's own propagator, which
        // treats NEQ as a no-op) -- the LP bound reflects only the box constraint on x.
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(2, 10))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(x, y), Operator.NEQ, 4)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(2.0, within(1e-6));
    }

    @Test
    void nonPropagatingOperator_linearBoundConstraintRowSkipped() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(2, 10))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .linearConstraint(Map.of(x, 1, y, 1), Operator.LT, 4)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(2.0, within(1e-6));
    }

    @Test
    void nonPropagatingOperator_sumVariableConstraintRowSkipped() {
        Variable<Integer> v1 = F.create("v1");
        Variable<Integer> v2 = F.create("v2");
        Variable<Integer> t = F.create("t");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(v1, IntRangeDomain.of(1, 1))
                .variableDomain(v2, IntRangeDomain.of(2, 2))
                .variableDomain(t, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(v1, v2), Operator.GT, t)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(t, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void nonPropagatingOperator_linearVariableConstraintRowSkipped() {
        Variable<Integer> v1 = F.create("v1");
        Variable<Integer> v2 = F.create("v2");
        Variable<Integer> t = F.create("t");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(v1, IntRangeDomain.of(2, 2))
                .variableDomain(v2, IntRangeDomain.of(1, 1))
                .variableDomain(t, IntRangeDomain.of(0, 20))
                .linearConstraint(Map.of(v1, 2, v2, 3), Operator.NEQ, t)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(t, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void nonLinearConstraintIgnored_boundReflectsOnlyBoxConstraints() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(2, 10))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .notEqualsConstraint(x, y)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(2.0, within(1e-6));
    }

    @Test
    void noRelevantVariables_returnsConstantWithoutBuildingModel() {
        Variable<Integer> x = F.create("x");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 10))
                .build();
        LinearObjective objective = LinearObjective.builder().constant(42.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).contains(new LpBound(42.0, Map.of()));
    }

    @Test
    void noRelevantVariables_withCacheKey_cachesTheEmptinessItself() {
        // The reusable entry holds the variable list, so the second call must answer from the cache
        // rather than rescanning getConstraints() -- including when the list is empty, which is the
        // one cached shape carrying a null model. Both calls return the same constant bound; the
        // point of the second is that it exercises the cached-empty path at all, since a per-node
        // LP solve is exactly this call repeated.
        Variable<Integer> x = F.create("cachedEmptyX");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 10))
                .build();
        LinearObjective objective = LinearObjective.builder().constant(42.0).build();
        Object key = new Object();

        assertThat(LpModelBuilder.solve(csp, objective, key)).contains(new LpBound(42.0, Map.of()));
        assertThat(LpModelBuilder.solve(csp, objective, key)).contains(new LpBound(42.0, Map.of()));
    }

    // ---- assignment relaxation (GlobalCardinalityConstraint + function-table linkage) --------------

    private static GlobalCardinalityConstraint.OccurrenceRange atMostOne() {
        return new GlobalCardinalityConstraint.OccurrenceRange(0, 1);
    }

    @Test
    void gccWithFunctionalLookupTables_assignmentRelaxationTightensBoundBeyondBox() {
        // Two items each pick an option 0,1,2; both prefer option 0 (gain 10) over 1/2 (gain 1),
        // but the GCC forbids two items sharing an option. True joint optimum is 10+1=11 -- a
        // naive per-variable box bound (each g_i independently maxed at 10) would allow 20.
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> s1 = F.create("s1");
        Variable<Integer> g0 = F.create("g0");
        Variable<Integer> g1 = F.create("g1");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 2))
                .variableDomain(s1, IntRangeDomain.of(0, 2))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .variableDomain(g1, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0, s1),
                        Map.of(0, atMostOne(), 1, atMostOne(), 2, atMostOne()))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(s0, 0, g0, 10)),
                        Assignment.of(Map.of(s0, 1, g0, 1)),
                        Assignment.of(Map.of(s0, 2, g0, 1))))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(s1, 0, g1, 10)),
                        Assignment.of(Map.of(s1, 1, g1, 1)),
                        Assignment.of(Map.of(s1, 2, g1, 1))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, -1.0).coefficient(g1, -1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(-11.0, within(1e-6));
    }

    @Test
    void sameFunctionTablesWithoutGcc_boundStaysLooseBoxOnly() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> s1 = F.create("s1");
        Variable<Integer> g0 = F.create("g0");
        Variable<Integer> g1 = F.create("g1");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 2))
                .variableDomain(s1, IntRangeDomain.of(0, 2))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .variableDomain(g1, IntRangeDomain.of(0, 10))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(s0, 0, g0, 10)),
                        Assignment.of(Map.of(s0, 1, g0, 1)),
                        Assignment.of(Map.of(s0, 2, g0, 1))))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(s1, 0, g1, 10)),
                        Assignment.of(Map.of(s1, 1, g1, 1)),
                        Assignment.of(Map.of(s1, 2, g1, 1))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, -1.0).coefficient(g1, -1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(-20.0, within(1e-6));
    }

    @Test
    void gccPresentButNoTableConstraints_boundUnaffected() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> s1 = F.create("s1");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 2))
                .variableDomain(s1, IntRangeDomain.of(0, 2))
                .globalCardinalityRangeConstraint(Set.of(s0, s1),
                        Map.of(0, atMostOne(), 1, atMostOne(), 2, atMostOne()))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(s0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void tableSharingTwoGccVariables_noLinkage() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> s1 = F.create("s1");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 1))
                .variableDomain(s1, IntRangeDomain.of(0, 1))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0, s1), Map.of(0, atMostOne(), 1, atMostOne()))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(s0, 0, s1, 1, g0, 5)),
                        Assignment.of(Map.of(s0, 1, s1, 0, g0, 7))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void ambiguousTable_sameKeyValueTwice_noLinkage() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 0))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0), Map.of(0, atMostOne()))
                .starredTuplesConstraint(Set.of(
                        Map.of(s0, 0, g0, 3),
                        Map.of(s0, 0, g0, 7)))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void starredKeyColumn_noLinkage() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 0))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0), Map.of(0, atMostOne()))
                .starredTuplesConstraint(Set.of(Map.of(s0, NaryStarredTuplesConstraint.STAR, g0, 3)))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void objectiveVariableStarredForOneKeyValue_noLinkage() {
        // g0 is starred (undetermined) when s0=1, so it can't be soundly linked at all --
        // otherwise selecting s0=1 in the LP would wrongly force g0 to 0.
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 1))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0), Map.of(0, atMostOne(), 1, atMostOne()))
                .starredTuplesConstraint(Set.of(
                        Map.of(s0, 0, g0, 9),
                        Map.of(s0, 1, g0, NaryStarredTuplesConstraint.STAR)))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void tableWithNoObjectiveRelevantColumn_noLinkage() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> junk = F.create("junk");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 0))
                .variableDomain(junk, IntRangeDomain.of(0, 10))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0), Map.of(0, atMostOne()))
                .tuplesConstraint(Set.of(Assignment.of(Map.of(s0, 0, junk, 4))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void keyDomainNotFullyCoveredByTuples_noLinkage() {
        // s0's domain has 0 and 1, but the table only has a tuple for 0 -- table's own GAC
        // propagation hasn't (yet) narrowed the domain to match, so trusting it would be unsound.
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 1))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0), Map.of(0, atMostOne(), 1, atMostOne()))
                .tuplesConstraint(Set.of(Assignment.of(Map.of(s0, 0, g0, 9))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void tooManyLiveTuples_exceedsCap_noLinkage() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> g0 = F.create("g0");
        int tupleCount = 65;
        Set<Assignment> tuples = IntStream.range(0, tupleCount)
                .mapToObj(i -> Assignment.of(Map.of(s0, i, g0, i)))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, tupleCount - 1))
                .variableDomain(g0, IntRangeDomain.of(0, tupleCount - 1))
                .globalCardinalityRangeConstraint(Set.of(s0),
                        IntStream.range(0, tupleCount).boxed()
                                .collect(Collectors.toMap(i -> i, i -> atMostOne(), (a, b) -> a, LinkedHashMap::new)))
                .tuplesConstraint(tuples)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void noLiveTuples_allFilteredOutByCurrentDomain_noLinkage() {
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 1))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0), Map.of(0, atMostOne(), 1, atMostOne()))
                .tuplesConstraint(Set.of(Assignment.of(Map.of(s0, 5, g0, 9))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, 1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(0.0, within(1e-6));
    }

    @Test
    void starredTableWithDeadTupleFilteredByDomain_stillFormsLinkage() {
        // s0's domain excludes 2, so that tuple is filtered out as not live; the remaining live
        // tuples still exactly cover the domain and form a valid linkage.
        Variable<Integer> s0 = F.create("s0");
        Variable<Integer> g0 = F.create("g0");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 1))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0), Map.of(0, atMostOne(), 1, atMostOne()))
                .starredTuplesConstraint(Set.of(
                        Map.of(s0, 0, g0, 9),
                        Map.of(s0, 1, g0, 2),
                        Map.of(s0, 2, g0, 100)))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, -1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(-9.0, within(1e-6));
    }

    @Test
    void gccWithMinimumOccurrenceRange_cardinalityRowGetsLowerBound() {
        // A tracked value's occurrence range has a positive minimum (not just LEQ-style [0,max]),
        // exercising the cardinality row's lower-bound branch alongside its upper bound.
        Variable<Integer> item = F.create("item");
        Variable<Integer> gain = F.create("gain");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(item, IntRangeDomain.of(0, 0))
                .variableDomain(gain, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(item),
                        Map.of(0, new GlobalCardinalityConstraint.OccurrenceRange(1, 1)))
                .tuplesConstraint(Set.of(Assignment.of(Map.of(item, 0, gain, 5))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(gain, -1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(-5.0, within(1e-6));
    }

    @Test
    void gccVariableMissingTrackedValue_cardinalityRowSkipsIt() {
        // itemB's domain is fixed to {0}, so it has no indicator for tracked value 1 -- the
        // cardinality row for value 1 must skip it rather than fail. itemB's one-hot forces it
        // onto option 0, which then (via the GCC's at-most-one-per-option cap) blocks itemA from
        // also using option 0, so itemA is forced to option 1 (gain 1) despite preferring option 0
        // (gain 10).
        Variable<Integer> itemA = F.create("itemA");
        Variable<Integer> itemB = F.create("itemB");
        Variable<Integer> gainA = F.create("gainA");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(itemA, IntRangeDomain.of(0, 1))
                .variableDomain(itemB, IntRangeDomain.of(0, 0))
                .variableDomain(gainA, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(itemA, itemB), Map.of(0, atMostOne(), 1, atMostOne()))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(itemA, 0, gainA, 10)),
                        Assignment.of(Map.of(itemA, 1, gainA, 1))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(gainA, -1.0).build();

        var bound = LpModelBuilder.solve(csp, objective);

        assertThat(bound).isPresent();
        assertThat(bound.get().lowerBound()).isCloseTo(-1.0, within(1e-6));
    }

    // --- model reuse across calls sharing a cache key ---

    /** minimize 2x+3y s.t. x+y>=4. */
    private static ConstraintSatisfactionProblem reuseFixture(Variable<Integer> x, Variable<Integer> y, int xMax) {
        return ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, xMax))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(x, y), Operator.GEQ, 4)
                .build();
    }

    @Test
    void cachedModel_refreshesBoundsRatherThanReusingThePreviousNodesDomains() {
        // The bug this guards: a retained model whose variable bounds are not re-applied would
        // answer the second call with the first call's domains. Narrowing x out of the optimum
        // must move the bound from 8 (x=4) to 12+ (y forced in).
        Variable<Integer> x = F.create("reuse_x");
        Variable<Integer> y = F.create("reuse_y");
        LinearObjective objective = LinearObjective.builder().coefficient(x, 2.0).coefficient(y, 3.0).build();
        Object key = new Object();

        // Derived via withDomain, not rebuilt: that is what shares one ConstraintGraph -- and hence
        // one auxiliary cache -- the way successive search nodes do. A freshly built CSP would get a
        // new graph and silently never hit the cache, so this test would prove nothing.
        var wideCsp = reuseFixture(x, y, 10);
        var wide = LpModelBuilder.solve(wideCsp, objective, key);
        assertThat(wide).isPresent();
        assertThat(wide.get().lowerBound()).isCloseTo(8.0, within(1e-6));

        // Same key and graph, x now capped at 1: cheapest is x=1,y=3 -> 2 + 9 = 11.
        var narrowedCsp = wideCsp.withDomain(x, IntRangeDomain.of(0, 1));
        var narrowed = LpModelBuilder.solve(narrowedCsp, objective, key);
        assertThat(narrowed).isPresent();
        assertThat(narrowed.get().lowerBound()).isCloseTo(11.0, within(1e-6));

        // And widening again must recover the original bound, not stay narrow.
        var rewidened = LpModelBuilder.solve(narrowedCsp.withDomain(x, IntRangeDomain.of(0, 10)), objective, key);
        assertThat(rewidened).isPresent();
        assertThat(rewidened.get().lowerBound()).isCloseTo(8.0, within(1e-6));
    }

    @Test
    void cachedModel_differentObjectiveUnderTheSameKey_isRebuiltNotReused() {
        Variable<Integer> x = F.create("objswap_x");
        Variable<Integer> y = F.create("objswap_y");
        Object key = new Object();
        var csp = reuseFixture(x, y, 10);

        var first = LpModelBuilder.solve(csp, LinearObjective.builder()
                .coefficient(x, 2.0).coefficient(y, 3.0).build(), key);
        assertThat(first.orElseThrow().lowerBound()).isCloseTo(8.0, within(1e-6));

        // y is now the cheap one: all-y at y=4 costs 12, vs all-x at x=4 costing 20.
        var second = LpModelBuilder.solve(csp, LinearObjective.builder()
                .coefficient(x, 5.0).coefficient(y, 3.0).build(), key);
        assertThat(second.orElseThrow().lowerBound()).isCloseTo(12.0, within(1e-6));
    }

    @Test
    void cachedModel_assignmentRelaxationRows_areNotReused() {
        // Those rows add ojAlgo variables derived from each call's live domains, so this problem
        // must fall back to a full rebuild -- and still produce the tight -11 bound every time.
        Variable<Integer> s0 = F.create("nocache_s0");
        Variable<Integer> s1 = F.create("nocache_s1");
        Variable<Integer> g0 = F.create("nocache_g0");
        Variable<Integer> g1 = F.create("nocache_g1");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(s0, IntRangeDomain.of(0, 2))
                .variableDomain(s1, IntRangeDomain.of(0, 2))
                .variableDomain(g0, IntRangeDomain.of(0, 10))
                .variableDomain(g1, IntRangeDomain.of(0, 10))
                .globalCardinalityRangeConstraint(Set.of(s0, s1),
                        Map.of(0, atMostOne(), 1, atMostOne(), 2, atMostOne()))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(s0, 0, g0, 10)),
                        Assignment.of(Map.of(s0, 1, g0, 1)),
                        Assignment.of(Map.of(s0, 2, g0, 1))))
                .tuplesConstraint(Set.of(
                        Assignment.of(Map.of(s1, 0, g1, 10)),
                        Assignment.of(Map.of(s1, 1, g1, 1)),
                        Assignment.of(Map.of(s1, 2, g1, 1))))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(g0, -1.0).coefficient(g1, -1.0).build();
        Object key = new Object();

        assertThat(LpModelBuilder.solve(csp, objective, key).orElseThrow().lowerBound()).isCloseTo(-11.0, within(1e-6));
        assertThat(LpModelBuilder.solve(csp, objective, key).orElseThrow().lowerBound()).isCloseTo(-11.0, within(1e-6));
        // Uncached overload, twice over the same problem: exercises the constraint-classification
        // cache's own hit path, which the reusable-model path would otherwise reach only once.
        assertThat(LpModelBuilder.solve(csp, objective).orElseThrow().lowerBound()).isCloseTo(-11.0, within(1e-6));
        assertThat(LpModelBuilder.solve(csp, objective).orElseThrow().lowerBound()).isCloseTo(-11.0, within(1e-6));
        // Learning a nogood keeps the same constraint graph but changes getConstraints()' reference,
        // which invalidates the classification cache. The bound is unaffected: a nogood is not
        // linear, so it contributes no LP row.
        var withNogood = csp.withNogoods(Set.of(GroundNogoodConstraint.of(Map.of(s0, 0))));
        assertThat(LpModelBuilder.solve(withNogood, objective).orElseThrow().lowerBound())
                .isCloseTo(-11.0, within(1e-6));
    }

    // ── Dual certificate (reduced-cost filtering, ADR-0087) ─────────────────

    @Test
    void certificate_ofAPlainRelaxation_certifiesTheLpOptimum_andNarrowsByReducedCost() {
        // min 3x + 5y + 4z s.t. x + y + z >= 6, each in [0, 5]: 19 at x=5, z=1, the row priced at 4.
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        Variable<Integer> z = F.create("z");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 5))
                .variableDomain(y, IntRangeDomain.of(0, 5))
                .variableDomain(z, IntRangeDomain.of(0, 5))
                .sumConstraint(Set.of(x, y, z), Operator.GEQ, 6)
                .build();
        LinearObjective objective = LinearObjective.builder()
                .coefficient(x, 3.0).coefficient(y, 5.0).coefficient(z, 4.0).build();

        LpBound bound = LpModelBuilder.solve(csp, objective).orElseThrow();

        assertThat(bound.certificate().bound()).isCloseTo(19.0, within(1e-6));
        Map<Variable<?>, double[]> boxes = bound.certificate().boundsAtMost(21);
        assertThat(boxes.get(x)[0]).isCloseTo(3.0, within(1e-4));
        assertThat(boxes.get(y)[1]).isCloseTo(2.0, within(1e-4));
    }

    @Test
    void certificate_whenPresolveTurnsAOneVariableRowIntoABound_isWeakerButStillValid() {
        // min x + 3y s.t. x + y >= 4, x <= 3 as a row: the optimum is 6, but presolve makes x <= 3 a
        // bound and drops its multiplier, so the multipliers left certify less. Never more.
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 10))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(x, y), Operator.GEQ, 4)
                .linearConstraint(Map.of(x, 1), Operator.LEQ, 3)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).coefficient(y, 3.0).build();

        LpBound bound = LpModelBuilder.solve(csp, objective).orElseThrow();

        assertThat(bound.lowerBound()).isCloseTo(6.0, within(1e-6));
        assertThat(bound.certificate().bound()).isLessThanOrEqualTo(6.0 + 1e-9);
    }

    @Test
    void certificate_ofAReusedModel_isTakenFromThatNodesOwnBounds() {
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 10))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(x, y), Operator.GEQ, 4)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 2.0).coefficient(y, 3.0).build();
        Object key = new Object();
        LpModelBuilder.solve(csp, objective, key);

        // x <= 1 and, as propagation would have it, y >= 3: 2 + 9 = 11.
        LpBound narrowed = LpModelBuilder.solve(csp.withDomain(x, IntRangeDomain.of(0, 1))
                .withDomain(y, IntRangeDomain.of(3, 10)), objective, key).orElseThrow();

        assertThat(narrowed.lowerBound()).isCloseTo(11.0, within(1e-6));
        assertThat(narrowed.certificate().bound()).isCloseTo(11.0, within(1e-6));
    }

    @Test
    void certificate_whenPresolveTightensABoundItselfAndKeepsAStaleMultiplier_isWeakerButStillValid() {
        // x <= 1 with y's domain unpropagated: presolve derives y >= 3 from the row, then prices the
        // row at 2 instead of 3. The certificate, recomputed from the unpresolved model, gives 8.
        Variable<Integer> x = F.create("x");
        Variable<Integer> y = F.create("y");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 1))
                .variableDomain(y, IntRangeDomain.of(0, 10))
                .sumConstraint(Set.of(x, y), Operator.GEQ, 4)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 2.0).coefficient(y, 3.0).build();

        LpBound bound = LpModelBuilder.solve(csp, objective).orElseThrow();

        assertThat(bound.lowerBound()).isCloseTo(11.0, within(1e-6));
        assertThat(bound.certificate().bound()).isLessThanOrEqualTo(11.0 + 1e-9);
    }

    @Test
    void certificate_withAnUnboundedContinuousColumn_readsItsLimitsAsInfinite() {
        // min x s.t. x - c >= 2, c unbounded: c's multiplier-free reduced cost is 0, so it adds nothing.
        Variable<Double> x = F.create("x");
        Variable<Double> c = F.create("c");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, new IntervalDomain(0, 5))
                .variableDomain(c, new IntervalDomain(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY))
                .linearConstraint(Map.of(x, 1.0, c, -1.0), Operator.GEQ, 2.0)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();

        LpBound bound = LpModelBuilder.solve(csp, objective).orElseThrow();

        assertThat(bound.lowerBound()).isCloseTo(0.0, within(1e-6));
        assertThat(bound.certificate().bound()).isCloseTo(0.0, within(1e-6));
    }

    @ParameterizedTest
    @EnumSource(Optimisation.ConstraintType.class)
    void sideOf_pricesOnlyALowerUpperOrEqualitySide(Optimisation.ConstraintType type) {
        DualCertificate.Side side = LpModelBuilder.sideOf(type);
        switch (type) {
            case LOWER -> assertThat(side).isEqualTo(DualCertificate.Side.LOWER);
            case UPPER -> assertThat(side).isEqualTo(DualCertificate.Side.UPPER);
            case EQUALITY -> assertThat(side).isEqualTo(DualCertificate.Side.EQUALITY);
            default -> assertThat(side).isNull();
        }
    }

    /**
     * Through ojAlgo itself: on small random linear problems, no value a solution costing at most the
     * limit takes is ever narrowed away, checked against every assignment.
     */
    @Test
    void certificate_onRandomProblems_neverNarrowsAwayAValueASolutionWithinTheLimitTakes() {
        java.util.Random random = new java.util.Random(870);
        Operator[] operators = {Operator.LEQ, Operator.GEQ, Operator.EQ};
        int narrowings = 0;
        for (int trial = 0; trial < 600; trial++) {
            List<Variable<Integer>> vars = new java.util.ArrayList<>();
            var builder = ConstraintSatisfactionProblem.builder();
            int[] lows = new int[3];
            int[] highs = new int[3];
            for (int i = 0; i < 3; i++) {
                Variable<Integer> v = F.create("r" + trial + "_" + i);
                vars.add(v);
                lows[i] = random.nextInt(2);
                highs[i] = lows[i] + 1 + random.nextInt(3);
                builder.variableDomain(v, IntRangeDomain.of(lows[i], highs[i]));
            }
            int rows = 1 + random.nextInt(2);
            List<Map<Variable<Integer>, Integer>> rowCoefficients = new java.util.ArrayList<>();
            List<Operator> rowOperators = new java.util.ArrayList<>();
            List<Integer> rowBounds = new java.util.ArrayList<>();
            for (int r = 0; r < rows; r++) {
                Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
                for (Variable<Integer> v : vars) {
                    int c = random.nextInt(7) - 3;
                    if (c != 0) coefficients.put(v, c);
                }
                if (coefficients.isEmpty()) coefficients.put(vars.get(0), 1);
                Operator operator = operators[random.nextInt(operators.length)];
                int rhs = random.nextInt(9) - 2;
                builder.linearConstraint(coefficients, operator, rhs);
                rowCoefficients.add(coefficients);
                rowOperators.add(operator);
                rowBounds.add(rhs);
            }
            var csp = builder.build();
            var objectiveBuilder = LinearObjective.builder();
            double[] weights = new double[3];
            for (int i = 0; i < 3; i++) {
                weights[i] = random.nextInt(11) - 5;
                objectiveBuilder.coefficient(vars.get(i), weights[i]);
            }
            LinearObjective objective = objectiveBuilder.build();
            var bound = LpModelBuilder.solve(csp, objective);
            if (bound.isEmpty()) continue;
            double limit = random.nextInt(15) - 5;
            Map<Variable<?>, double[]> boxes = bound.get().certificate().boundsAtMost(limit);
            narrowings += boxes.size();
            for (int a = lows[0]; a <= highs[0]; a++) {
                for (int b = lows[1]; b <= highs[1]; b++) {
                    for (int c = lows[2]; c <= highs[2]; c++) {
                        Map<Variable<Integer>, Integer> point = Map.of(vars.get(0), a, vars.get(1), b, vars.get(2), c);
                        boolean feasible = true;
                        for (int r = 0; r < rows && feasible; r++) {
                            int activity = rowCoefficients.get(r).entrySet().stream()
                                    .mapToInt(e -> e.getValue() * point.get(e.getKey())).sum();
                            feasible = rowOperators.get(r).compare(activity, rowBounds.get(r));
                        }
                        if (!feasible) continue;
                        double cost = weights[0] * a + weights[1] * b + weights[2] * c;
                        assertThat(bound.get().certificate().bound()).as("trial %d", trial)
                                .isLessThanOrEqualTo(cost + 1e-6);
                        if (cost > limit) continue;
                        for (Variable<Integer> v : vars) {
                            double[] box = boxes.get(v);
                            if (box != null) {
                                assertThat((double) point.get(v)).as("trial %d, %s", trial, v).isBetween(box[0], box[1]);
                            }
                        }
                    }
                }
            }
        }
        assertThat(narrowings).as("the trials exercised narrowing").isGreaterThan(100);
    }
}
