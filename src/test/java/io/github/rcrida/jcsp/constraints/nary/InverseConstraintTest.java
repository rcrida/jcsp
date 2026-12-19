package io.github.rcrida.jcsp.constraints.nary;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.solver.Solver;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class InverseConstraintTest {
    static final Variable.Factory F = new Variable.Factory();

    // f = [f0, f1, f2], invf = [g0, g1, g2], values in {0, 1, 2}
    static final Variable<Integer> f0 = F.create("f0");
    static final Variable<Integer> f1 = F.create("f1");
    static final Variable<Integer> f2 = F.create("f2");
    static final Variable<Integer> g0 = F.create("g0");
    static final Variable<Integer> g1 = F.create("g1");
    static final Variable<Integer> g2 = F.create("g2");

    static final List<Variable<Integer>> fVars    = List.of(f0, f1, f2);
    static final List<Variable<Integer>> invfVars = List.of(g0, g1, g2);
    static final InverseConstraint constraint = InverseConstraint.of(fVars, invfVars);

    static Domain<Integer> domain012() { return IntRangeDomain.of(0, 2); }

    @Test
    void satisfiedByValidPermutation() {
        // f = [1,2,0] → invf = [2,0,1]: f[0]=1→invf[1]=0, f[1]=2→invf[2]=1, f[2]=0→invf[0]=2
        var a = Assignment.builder()
                .value(f0, 1).value(f1, 2).value(f2, 0)
                .value(g0, 2).value(g1, 0).value(g2, 1).build();
        assertThat(constraint.isSatisfiedBy(a)).isTrue();
    }

    @Test
    void notSatisfiedByInconsistentInverse() {
        // f = [0,1,2] but invf = [1,0,2] (wrong: invf[0] should be 0 not 1)
        var a = Assignment.builder()
                .value(f0, 0).value(f1, 1).value(f2, 2)
                .value(g0, 1).value(g1, 0).value(g2, 2).build();
        assertThat(constraint.isSatisfiedBy(a)).isFalse();
    }

    @Test
    void optimisticallyTrueForPartialAssignment() {
        assertThat(constraint.isSatisfiedBy(Assignment.builder().value(f0, 0).build())).isTrue();
        assertThat(constraint.isSatisfiedBy(Assignment.builder().build())).isTrue();
    }

    @Test
    void propagate_f_singleton_prunes_invf_for_unavailable_positions() {
        // f0={0}: invf[1] (j=1): value 0 would mean f[0]=1 — impossible since f[0]={0}. Remove 0.
        // invf[2] (j=2): value 0 would mean f[0]=2 — impossible. Remove 0.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(0),
                f1, domain012(), f2, domain012(),
                g0, domain012(), g1, domain012(), g2, domain012());
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(g1)).isEqualTo(NumericDiscreteDomain.of(1, 2));
        assertThat(result.get().get(g2)).isEqualTo(NumericDiscreteDomain.of(1, 2));
    }

    @Test
    void propagate_removes_value_from_invf_when_absent_from_f() {
        // f0 excludes 1: invf[1] can't be 0 (that would mean f[0]=1, impossible)
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(0, 2),
                f1, domain012(), f2, domain012(),
                g0, domain012(), g1, domain012(), g2, domain012());
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(g1)).isEqualTo(NumericDiscreteDomain.of(1, 2));
    }

    @Test
    void propagate_invf_singleton_prunes_f_for_other_positions() {
        // g0={1}: invf[0]=1 means f[1]=0. Positions 0 (f[0]) and 2 (f[2]) cannot map to 0
        // f[0] domain: remove j=0 because 0 ∉ dom(g0={1}) → f0 becomes {1,2}
        // f[2] domain: remove j=0 because 2 ∉ dom(g0={1}) → f2 becomes {1,2}
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, domain012(), f1, domain012(), f2, domain012(),
                g0, NumericDiscreteDomain.of(1),
                g1, domain012(), g2, domain012());
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(f0)).isEqualTo(NumericDiscreteDomain.of(1, 2));
        assertThat(result.get().get(f2)).isEqualTo(NumericDiscreteDomain.of(1, 2));
    }

    @Test
    void propagate_infeasible_emptyDomain() {
        // f0={0}, g0 forced empty: f[0]=0 requires invf[0]=0, but g0={1,2} → g0 would become empty
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(0),
                f1, domain012(), f2, domain012(),
                g0, NumericDiscreteDomain.of(1, 2),
                g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(domains)).isEmpty();
    }

    @Test
    void of_rejectsUnequalLengthArrays() {
        assertThatThrownBy(() -> InverseConstraint.of(List.of(f0), List.of(g0, g1)))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void propagate_pass1_multipleRemovalsFromSameInvf() {
        // f[0]={1,2}, f[1]={1,2}, f[2]={0,1,2}: invf[0] values 0 and 1 both require f's to contain 0,
        // which neither f[0] nor f[1] has → both removed, hitting the builder non-null branch.
        // invf[0] prunes from {0,1,2} to {2}.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(1, 2),
                f1, NumericDiscreteDomain.of(1, 2),
                f2, domain012(),
                g0, domain012(), g1, domain012(), g2, domain012());
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(g0)).isEqualTo(NumericDiscreteDomain.of(2));
    }

    @Test
    void propagate_pass1_infeasible_invfBecomesEmpty() {
        // f[0]={1,2}, f[1]={1,2}, f[2]={1,2}: no f can be 0, so invf[0]={0,1} exhausted → infeasible.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(1, 2),
                f1, NumericDiscreteDomain.of(1, 2),
                f2, NumericDiscreteDomain.of(1, 2),
                g0, NumericDiscreteDomain.of(0, 1),
                g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(domains)).isEmpty();
    }

    @Test
    void propagate_pass2_multipleRemovalsFromSameF() {
        // g0={1,2} (no 0), g1={1,2} (no 0): for f[0] (i=0), both j=0 and j=1 require 0∈dom(invf[j]),
        // which neither g0 nor g1 has → both removed from f[0], hitting the builder non-null branch.
        // f[0] prunes from {0,1,2} to {2}.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, domain012(), f1, domain012(), f2, domain012(),
                g0, NumericDiscreteDomain.of(1, 2),
                g1, NumericDiscreteDomain.of(1, 2),
                g2, domain012());
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(f0)).isEqualTo(NumericDiscreteDomain.of(2));
    }

    // --- values that name no position ---

    @Test
    void aValueOutsideThePositionsSatisfiesNothing() {
        assertThat(constraint.isSatisfiedBy(Assignment.builder().value(f0, 3).build())).isFalse();
        assertThat(constraint.isSatisfiedBy(Assignment.builder().value(f0, -1).build())).isFalse();
    }

    @Test
    void propagate_removesValuesOutsideThePositions_fromBothArrays() {
        var wide = IntRangeDomain.of(-1, 3);
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, wide, f1, domain012(), f2, domain012(),
                g0, domain012(), g1, wide, g2, domain012());
        var result = constraint.propagate(domains);
        assertThat(result).isPresent();
        assertThat(result.get().get(f0)).isEqualTo(NumericDiscreteDomain.of(0, 1, 2));
        assertThat(result.get().get(g1)).isEqualTo(NumericDiscreteDomain.of(0, 1, 2));
    }

    @Test
    void aVariableHoldingOnlyValuesOutsideThePositions_failsCitingItselfAlone() {
        // f0 = 5 is no position whatever the other variables hold, so f0 alone is the reason.
        var outOfRange = NumericDiscreteDomain.of(5);
        var invfDomains = Map.<Variable<?>, Domain<?>>of(
                f0, domain012(), f1, domain012(), f2, domain012(),
                g0, outOfRange, g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(invfDomains)).isEmpty();
        assertThat(constraint.explainInfeasible(invfDomains)).contains(GroundNogoodConstraint.of(Map.of(g0, 5)));
        var fDomains = Map.<Variable<?>, Domain<?>>of(
                f0, outOfRange, f1, domain012(), f2, domain012(),
                g0, domain012(), g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(fDomains)).isEmpty();
        assertThat(constraint.explainInfeasible(fDomains)).contains(GroundNogoodConstraint.of(Map.of(f0, 5)));
    }

    // --- explainInfeasible() ---

    @Test
    void explainInfeasible_pass1_allSingleton_returnsFullReason() {
        // g0={0}: only val=0 is a candidate, requiring f[0] to contain 0. f0={1} excludes it,
        // so g0's only value is removed → g0 empty. The reason must cite g0 as well as f0: f0=1
        // alone is perfectly consistent with the constraint (it merely forces invf[1]=0), and is
        // only contradictory *given* g0's narrowed {0}. Citing f0 alone would assert the globally
        // false "f0 can never be 1".
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(1),
                f1, domain012(), f2, domain012(),
                g0, NumericDiscreteDomain.of(0),
                g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(domains)).isEmpty();
        assertThat(constraint.explainInfeasible(domains))
                .contains(GroundNogoodConstraint.of(Map.of(f0, 1, g0, 0)));
    }

    @Test
    void explainInfeasible_pass1_notAllSingleton_returnsEmpty() {
        // Same setup as propagate_pass1_infeasible_invfBecomesEmpty: f0 and f1 (the culprits
        // excluding invf[0]'s two candidate values) are not singleton, so no reason is sound.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(1, 2),
                f1, NumericDiscreteDomain.of(1, 2),
                f2, NumericDiscreteDomain.of(1, 2),
                g0, NumericDiscreteDomain.of(0, 1),
                g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(domains)).isEmpty();
        assertThat(constraint.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_pass2_allSingleton_returnsFullReason() {
        // f0={0}: pass 1 leaves g0 untouched (no support issue), but pass 2 finds f0's only
        // value (0) unsupported by g0={1} → f0 emptied. Mirror of pass 1: the reason must cite the
        // emptied f0 alongside the culprit g0, since g0=1 is contradictory only given f0's {0}.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(0),
                f1, domain012(), f2, domain012(),
                g0, NumericDiscreteDomain.of(1),
                g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(domains)).isEmpty();
        assertThat(constraint.explainInfeasible(domains))
                .contains(GroundNogoodConstraint.of(Map.of(g0, 1, f0, 0)));
    }

    @Test
    void explainInfeasible_pass2_notAllSingleton_returnsEmpty() {
        // Same setup as propagate_infeasible_emptyDomain: g0 (the culprit excluding f0's only
        // value) is not singleton, so no reason is sound.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, NumericDiscreteDomain.of(0),
                f1, domain012(), f2, domain012(),
                g0, NumericDiscreteDomain.of(1, 2),
                g1, domain012(), g2, domain012());
        assertThat(constraint.propagate(domains)).isEmpty();
        assertThat(constraint.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void explainInfeasible_feasible_returnsEmpty() {
        // Same setup as propagate_pass2_multipleRemovalsFromSameF: propagation prunes domains
        // (in both passes) without ever emptying one, so explainInfeasible finds nothing to report.
        var domains = Map.<Variable<?>, Domain<?>>of(
                f0, domain012(), f1, domain012(), f2, domain012(),
                g0, NumericDiscreteDomain.of(1, 2),
                g1, NumericDiscreteDomain.of(1, 2),
                g2, domain012());
        assertThat(constraint.propagate(domains)).isPresent();
        assertThat(constraint.explainInfeasible(domains)).isEmpty();
    }

    @Test
    void testToString() {
        assertThat(constraint.toString()).isEqualTo("<(f0, f1, f2, g0, g1, g2), inverse(f=[f0, f1, f2], invf=[g0, g1, g2])>");
    }

    @Test
    void of_createsConstraintWithAllVariables() {
        assertThat(constraint.getVariables()).containsExactlyInAnyOrder(f0, f1, f2, g0, g1, g2);
    }

    @Test
    void solver_findsInversePermutation() {
        // f and invf over {0,1,2}: exactly the 6 valid inverse-permutation pairs
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(f0, domain012()).variableDomain(f1, domain012()).variableDomain(f2, domain012())
                .variableDomain(g0, domain012()).variableDomain(g1, domain012()).variableDomain(g2, domain012())
                .inverseConstraint(fVars, invfVars)
                .allDiffConstraint(java.util.Set.of(f0, f1, f2))
                .build();
        var solutions = Solver.Factory.INSTANCE.createSolver(csp).getSolutions().toList();
        assertThat(solutions).hasSize(6); // 3! permutations, each with a unique inverse
        assertThat(solutions).allSatisfy(sol -> {
            int fi0 = sol.getValue(f0).orElseThrow();
            int fi1 = sol.getValue(f1).orElseThrow();
            int fi2 = sol.getValue(f2).orElseThrow();
            assertThat(sol.getValue(invfVars.get(fi0))).hasValue(0);
            assertThat(sol.getValue(invfVars.get(fi1))).hasValue(1);
            assertThat(sol.getValue(invfVars.get(fi2))).hasValue(2);
        });
    }

    @Test
    void solver_infeasible_detectsViaInverseConsistency() {
        // f0 forced to 0 but g0 forced to 1 → f[0]=0 requires invf[0]=0, contradiction
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(f0, NumericDiscreteDomain.of(0))
                .variableDomain(f1, domain012()).variableDomain(f2, domain012())
                .variableDomain(g0, NumericDiscreteDomain.of(1))
                .variableDomain(g1, domain012()).variableDomain(g2, domain012())
                .inverseConstraint(fVars, invfVars)
                .build();
        assertThat(Solver.Factory.INSTANCE.createSolver(csp).getSolutions()).isEmpty();
    }

    @Test
    void isIdempotent_whenTheArraysAreOneListOrShareNoVariable() {
        assertThat(InverseConstraint.of(List.of(f0, f1, f2), List.of(f0, f1, f2)).isIdempotent()).isTrue();
        assertThat(InverseConstraint.of(List.of(f0, f1, f2), List.of(g0, g1, g2)).isIdempotent()).isTrue();
    }

    @Test
    void isIdempotent_notWhenAVariableRepeatsOrIsSharedAtAnotherPosition() {
        assertThat(InverseConstraint.of(List.of(f0, f0, f2), List.of(f0, f0, f2)).isIdempotent()).isFalse();
        assertThat(InverseConstraint.of(List.of(f0, f1, f2), List.of(g0, f2, g2)).isIdempotent()).isFalse();
    }
}
