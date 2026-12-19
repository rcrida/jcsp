package io.github.rcrida.jcsp.consistency.arc;

import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.constraints.binary.Arc;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import lombok.val;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.GroundNogoodConstraint;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.DomainOverlay;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.domains.EnumDomain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.IntervalDomain;
import io.github.rcrida.jcsp.constraints.binary.BinaryTuple;
import io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.Colour.GREEN;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.Colour.RED;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.NT;
import static io.github.rcrida.jcsp.solver.examples.AustraliaMapColouringTest.WA;

public class AC3Test {
    private final Variable.Factory variableFactory = new Variable.Factory();

    @Test
    void toString_isReadable() {
        assertThat(AC3.INSTANCE).hasToString("AC3");
    }

    @Test
    void applyYEqualsX2() {
        val domain = IntRangeDomain.of(0, 10);
        val tuples = List.of(
                BinaryTuple.of(0, 0),
                BinaryTuple.of(1, 1),
                BinaryTuple.of(2, 4),
                BinaryTuple.of(3, 9)
        );
        val builder = ConstraintSatisfactionProblem.builder();
        Variable<Object> left = variableFactory.create("left");
        Variable<Object> right = variableFactory.create("right");
        builder.variableDomainEntry(left, domain);
        builder.variableDomainEntry(right, domain);
        builder.constraint(BinaryTuplesConstraint.of(left, right, Set.copyOf(tuples)));
        val problem = builder.build();
        System.out.println(problem);
        val arcConstrainedProblem = AC3.INSTANCE.apply(problem).get();
        System.out.println(arcConstrainedProblem);
        assertThat(arcConstrainedProblem.getVariableDomains().get(left)).isEqualTo(NumericDiscreteDomain.of(0, 1, 2, 3));
        assertThat(arcConstrainedProblem.getVariableDomains().get(right)).isEqualTo(NumericDiscreteDomain.of(0, 1, 4, 9));
    }

    @Test
    void narrow_withACancellation_stopsBeforeTheNextArc() {
        val domain = IntRangeDomain.of(0, 10);
        val builder = ConstraintSatisfactionProblem.builder();
        Variable<Object> left = variableFactory.create("left");
        Variable<Object> right = variableFactory.create("right");
        builder.variableDomainEntry(left, domain);
        builder.variableDomainEntry(right, domain);
        builder.constraint(BinaryTuplesConstraint.of(left, right, Set.of(BinaryTuple.of(0, 0), BinaryTuple.of(2, 4))));
        val problem = builder.build();
        Map<Variable<?>, Domain<?>> running = new HashMap<>();
        Map<Variable<?>, Domain<?>> cancelled = new HashMap<>();
        val cancellation = new Cancellation();
        cancellation.cancel();

        val narrowed = AC3.INSTANCE.narrow(problem, DomainOverlay.of(problem.getVariableDomains(), running), running, null,
                Cancellation.NEVER);
        val stopped = AC3.INSTANCE.narrow(problem, DomainOverlay.of(problem.getVariableDomains(), cancelled), cancelled, null,
                cancellation);

        assertThat(narrowed.changed()).isEqualTo(Set.of(left, right));
        assertThat(running.get(left)).isEqualTo(NumericDiscreteDomain.of(0, 2));
        assertThat(stopped.changed()).isEqualTo(Set.of());
        assertThat(cancelled).isEmpty();
    }

    @Test
    void emptyProblem() {
        val builder = ConstraintSatisfactionProblem.builder();
        val problem = builder.build();
        System.out.println(problem);
        val arcConstrainedProblem = AC3.INSTANCE.apply(problem).get();
        assertThat(arcConstrainedProblem.getVariableDomains()).isEmpty();
    }

    @Test
    void singleVariableNoConstraints() {
        val domain = IntRangeDomain.of(0, 5);
        val builder = ConstraintSatisfactionProblem.builder();
        val variable = builder.createVariable("x", domain);
        builder.variableDomain(variable, domain);
        val problem = builder.build();
        System.out.println(problem);
        val arcConstrainedProblem = AC3.INSTANCE.apply(problem).get();
        assertThat(arcConstrainedProblem.getVariableDomains().get(variable)).isEqualTo(domain);
    }

    @Test
    void applyAustraliaMapColouring() {
        val problem = AustraliaMapColouringTest.problem();
        System.out.println(problem);
        val arcConstrainedProblem = AC3.INSTANCE.apply(problem).get();
        System.out.println(arcConstrainedProblem);
        arcConstrainedProblem.getVariableDomains().keySet().stream().forEach(state -> {
            assertThat(arcConstrainedProblem.getVariableDomains().get(state)).isEqualTo(AustraliaMapColouringTest.DOMAIN);
        });
    }

    @Test
    void reviseArc_revisedDomain() {
        val twoColours = new EnumDomain<>(EnumSet.of(RED, GREEN));
        val redOnly = new EnumDomain<>(EnumSet.of(RED));
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, twoColours)
                .variableDomain(NT, redOnly)
                .notEqualsConstraint(WA, NT)
                .build();
        val result = AC3.INSTANCE.revise(problem, Arc.of(WA, NT));
        assertThat(((DiscreteDomain<?>) result.get().getDomain(WA)).toList()).isEqualTo(List.of(GREEN));
    }

    @Test
    void applyQueue_revisesTheGivenArcs() {
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, new EnumDomain<>(EnumSet.of(RED, GREEN)))
                .variableDomain(NT, new EnumDomain<>(EnumSet.of(RED)))
                .notEqualsConstraint(WA, NT)
                .build();

        val result = AC3.INSTANCE.applyQueue(problem, new ArrayDeque<>(List.of(Arc.of(WA, NT))));

        assertThat(((DiscreteDomain<?>) result.orElseThrow().getDomain(WA)).toList()).isEqualTo(List.of(GREEN));
    }

    @Test
    void applyQueueWithReason_revisesTheGivenArcs() {
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, new EnumDomain<>(EnumSet.of(RED, GREEN)))
                .variableDomain(NT, new EnumDomain<>(EnumSet.of(RED)))
                .notEqualsConstraint(WA, NT)
                .build();

        val result = AC3.INSTANCE.applyQueueWithReason(problem, new ArrayDeque<>(List.of(Arc.of(WA, NT))));

        assertThat(result.isInfeasible()).isFalse();
        assertThat(((DiscreteDomain<?>) result.problem().getDomain(WA)).toList()).isEqualTo(List.of(GREEN));
    }

    @Test
    void reviseArcConstraint_threeArgOverload_revisedDomain() {
        // Same scenario as reviseArc_revisedDomain, but exercising the public 3-arg revise(problem,
        // arc, constraint) overload directly, which delegates to the Map-based private helper that
        // applyQueue/explainConflict call with their own progressively-narrowed domains instead.
        val twoColours = new EnumDomain<>(EnumSet.of(RED, GREEN));
        val redOnly = new EnumDomain<>(EnumSet.of(RED));
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, twoColours)
                .variableDomain(NT, redOnly)
                .notEqualsConstraint(WA, NT)
                .build();
        val result = AC3.INSTANCE.revise(problem, Arc.of(WA, NT), BinaryNotEqualsConstraint.of(WA, NT));
        assertThat(result.get().toList()).isEqualTo(List.of(GREEN));
    }

    @Test
    void reviseArc_noRevisionNeeded() {
        val twoColours = new EnumDomain<>(EnumSet.of(RED, GREEN));
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, twoColours)
                .variableDomain(NT, twoColours)
                .notEqualsConstraint(WA, NT)
                .build();
        val result = AC3.INSTANCE.revise(problem, Arc.of(WA, NT));
        assertThat(result.get().getDomain(WA)).isEqualTo(twoColours);
    }

    @Test
    void reviseArc_emptyDomain() {
        val redOnly = new EnumDomain<>(EnumSet.of(RED));
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, redOnly)
                .variableDomain(NT, redOnly)
                .notEqualsConstraint(WA, NT)
                .build();
        assertThat(AC3.INSTANCE.revise(problem, Arc.of(WA, NT))).isEmpty();
    }

    @Test
    void reviseArc_emptyToSideDomain_stillWipesFromSide() {
        // BinaryNotEqualsConstraint#mayPruneAlongArc must answer true for an empty to-side, not just
        // for a singleton one: nothing in D_i has a support, so the revision has to run and empty
        // D_i out. A `size() == 1` precheck would decline this arc and silently report "no
        // revision" for an infeasible one. Goes through the package-private Map-based overload
        // because ConstraintSatisfactionProblem's own builder rejects an empty declared domain.
        val domains = Map.<Variable<?>, Domain<?>>of(
                WA, new EnumDomain<>(EnumSet.of(RED, GREEN)),
                NT, new EnumDomain<>(EnumSet.noneOf(AustraliaMapColouringTest.Colour.class)));
        val revised = AC3.revise(domains, Arc.of(WA, NT), BinaryNotEqualsConstraint.of(WA, NT));
        assertThat(revised).isPresent();
        assertThat(revised.get().isEmpty()).isTrue();
    }

    @Test
    void reviseArc_twoValuedToSideDomain_declinedWithoutScanning() {
        // The mayPruneAlongArc precheck's false branch: two to-values support every from-value, so a
        // disequality arc cannot prune and revise returns its "no revision" answer without scanning
        // the domain product. Observably identical to a scan that deletes nothing -- the point is
        // that the scan is skipped -- so this pins the answer, and ADR-0045 records the measurement.
        val twoColours = new EnumDomain<>(EnumSet.of(RED, GREEN));
        val domains = Map.<Variable<?>, Domain<?>>of(WA, twoColours, NT, twoColours);
        assertThat(AC3.revise(domains, Arc.of(WA, NT), BinaryNotEqualsConstraint.of(WA, NT))).isEmpty();
    }

    @Test
    void intervalDomain_fromNotDiscrete_skippedByAC3() {
        // Both IntervalDomain: AC3 skips the arc at the first instanceof check (from is not discrete).
        Variable<Double> x = variableFactory.create("x_ac3a");
        Variable<Double> y = variableFactory.create("y_ac3a");
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntervalDomain.of(0.0, 10.0))
                .variableDomain(y, IntervalDomain.of(0.0, 10.0))
                .comparatorConstraint(x, Operator.LEQ, y)
                .build();
        var result = AC3.INSTANCE.apply(csp);
        assertThat(result).isPresent();
        assertThat(result.get().getDomain(x)).isEqualTo(IntervalDomain.of(0.0, 10.0));
        assertThat(result.get().getDomain(y)).isEqualTo(IntervalDomain.of(0.0, 10.0));
    }

    @Test
    void intervalDomain_toNotDiscrete_skippedByAC3() {
        // Mixed: discrete Double from-variable, IntervalDomain to-variable.
        // AC3 passes the first instanceof check (from IS discrete) but skips at the second (to is not).
        Variable<Double> d = variableFactory.create("d_ac3b");
        Variable<Double> c = variableFactory.create("c_ac3b");
        var discreteDoubleDomain = NumericDiscreteDomain.of(2.0, 5.0);
        var csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(d, discreteDoubleDomain)
                .variableDomain(c, IntervalDomain.of(0.0, 10.0))
                .comparatorConstraint(d, Operator.LEQ, c)
                .build();
        var result = AC3.INSTANCE.apply(csp);
        assertThat(result).isPresent();
        assertThat(result.get().getDomain(d)).isEqualTo(discreteDoubleDomain);
        assertThat(result.get().getDomain(c)).isEqualTo(IntervalDomain.of(0.0, 10.0));
    }

    @Test
    void explainConflict_bothSidesSingleton_returnsSoundReason() {
        // Same setup as reviseArc_emptyDomain: WA and NT both fixed to RED, notEquals violated.
        // Both sides singleton -> the pair alone is a sound, structural reason.
        val redOnly = new EnumDomain<>(EnumSet.of(RED));
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, redOnly)
                .variableDomain(NT, redOnly)
                .notEqualsConstraint(WA, NT)
                .build();
        assertThat(AC3.INSTANCE.explainConflict(problem)).contains(GroundNogoodConstraint.of(Map.of(WA, RED, NT, RED)));
    }

    @Test
    void explainConflict_neitherSideSingleton_returnsEmptyOptional() {
        // Same setup as inconsistent(): both domains have 11 values, none of which can ever
        // satisfy the sole tuple (0,11) since 11 isn't even in either domain. AC3 still wipes a
        // domain, but since neither side is singleton, no sound reason can be cited -- deliberately
        // ground-only (see AC3#explainConflict's javadoc for why it doesn't fall back to a
        // range-based nogood the way FixpointConsistency does), so this reports Optional.empty()
        // (a GroundNogoodConstraint can't be built from an empty reason map), signalling the caller
        // to fall back to the full assignment -- same observable shape as no wipeout at all.
        val domain = IntRangeDomain.of(0, 10);
        val tuples = List.of(BinaryTuple.of(0, 11));
        val builder = ConstraintSatisfactionProblem.builder();
        Variable<Object> left = variableFactory.create("left_ec");
        Variable<Object> right = variableFactory.create("right_ec");
        builder.variableDomainEntry(left, domain);
        builder.variableDomainEntry(right, domain);
        builder.constraint(BinaryTuplesConstraint.of(left, right, Set.copyOf(tuples)));
        val problem = builder.build();
        assertThat(AC3.INSTANCE.explainConflict(problem)).isEmpty();
    }

    @Test
    void explainConflict_noWipeout_returnsEmptyOptional() {
        // Same setup as reviseArc_noRevisionNeeded: no domain is ever wiped, so explainConflict
        // must report no conflict at all (Optional.empty()), not just an empty reason.
        val twoColours = new EnumDomain<>(EnumSet.of(RED, GREEN));
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, twoColours)
                .variableDomain(NT, twoColours)
                .notEqualsConstraint(WA, NT)
                .build();
        assertThat(AC3.INSTANCE.explainConflict(problem)).isEmpty();
    }

    @Test
    void applyWithReason_twoArgOverload_delegatesToApplyQueueWithReason() {
        val redOnly = new EnumDomain<>(EnumSet.of(RED));
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(WA, redOnly)
                .variableDomain(NT, redOnly)
                .notEqualsConstraint(WA, NT)
                .build();
        assertThat(AC3.INSTANCE.applyWithReason(problem, null).isInfeasible()).isTrue();
    }

    @Test
    void applyQueueWithReason_narrowsWithoutWipeout_requeuesOtherNeighbours() {
        // a-b-c chain: revising arc(b, c) narrows b (to {1}, not wiped), which must requeue b's
        // other neighbour arc(a, b) rather than stopping at the first narrowing -- exercises
        // applyQueueWithReason's own "narrowed, not wiped" branch directly. applyQueue's parallel
        // branch is already covered elsewhere (e.g. applyYEqualsX2), but applyQueueWithReason is a
        // separate traversal with its own copy of this logic.
        Variable<Integer> a = variableFactory.create("a_requeue");
        Variable<Integer> b = variableFactory.create("b_requeue");
        Variable<Integer> c = variableFactory.create("c_requeue");
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(1, 3))
                .variableDomain(b, IntRangeDomain.of(1, 3))
                .variableDomain(c, IntRangeDomain.of(1, 1))
                .notEqualsConstraint(a, b)
                .comparatorConstraint(b, Operator.LEQ, c)
                .build();
        assertThat(AC3.INSTANCE.explainConflict(problem)).isEmpty();
        val result = AC3.INSTANCE.apply(problem).get();
        assertThat(((DiscreteDomain<Integer>) result.getDomain(b)).toList()).containsExactly(1);
        assertThat(((DiscreteDomain<Integer>) result.getDomain(a)).toList()).containsExactlyInAnyOrder(2, 3);
    }

    @Test
    void inconsistent() {
        val domain = IntRangeDomain.of(0, 10);
        val tuples = List.of(
                BinaryTuple.of(0, 11)
        );
        val builder = ConstraintSatisfactionProblem.builder();
        Variable<Object> left = variableFactory.create("left");
        Variable<Object> right = variableFactory.create("right");
        builder.variableDomainEntry(left, domain);
        builder.variableDomainEntry(right, domain);
        builder.constraint(BinaryTuplesConstraint.of(left, right, Set.copyOf(tuples)));
        val problem = builder.build();
        System.out.println(problem);
        assertThat(AC3.INSTANCE.apply(problem)).isEmpty();
    }

    /**
     * The contract {@link FixpointPropagation}'s propagator worklist
     * relies on to tell, in O(1), that a pass changed nothing and so woke nothing. An already
     * arc-consistent problem must come back as the very same object, not an equal copy.
     */
    @Test
    void apply_revisesNothing_returnsTheSameProblemInstance() {
        Variable<Integer> x = variableFactory.create("same_ref_x");
        Variable<Integer> y = variableFactory.create("same_ref_y");
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 3))
                .variableDomain(y, IntRangeDomain.of(0, 3))
                .constraint(BinaryComparatorConstraint.of(x, Operator.LEQ, y))
                .build();
        // Already arc-consistent: every value of each side has a support on the other.
        assertThat(AC3.INSTANCE.apply(problem)).containsSame(problem);
        assertThat(AC3.INSTANCE.apply(problem, null)).containsSame(problem);
        assertThat(AC3.INSTANCE.applyWithReason(problem, null).problem()).isSameAs(problem);
    }

    @Test
    void apply_revisesSomething_returnsANarrowedCopy() {
        Variable<Integer> x = variableFactory.create("narrowed_x");
        Variable<Integer> y = variableFactory.create("narrowed_y");
        val problem = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(0, 5))
                .variableDomain(y, IntRangeDomain.of(0, 2))
                .constraint(BinaryComparatorConstraint.of(x, Operator.LEQ, y))
                .build();
        val result = AC3.INSTANCE.apply(problem).orElseThrow();
        assertThat(result).isNotSameAs(problem);
        assertThat(result.getVariableDomains().get(x)).isEqualTo(IntRangeDomain.of(0, 2));
    }
}
