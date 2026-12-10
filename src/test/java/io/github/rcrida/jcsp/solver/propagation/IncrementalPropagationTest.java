package io.github.rcrida.jcsp.solver.propagation;

import io.github.rcrida.jcsp.domains.NumericSingletonDomain;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.NaryStarredTuplesConstraint;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.control.Statistics;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fixpoints that start from the states an earlier fixpoint handed over against fixpoints that read
 * every state afresh, over random search trees that revisit ancestors as backtracking does.
 */
class IncrementalPropagationTest {

    private static final int VALUES = 4;

    @Test
    void searchFromHandedOverStates_matchesFreshPropagation() {
        Random random = new Random(20261208);
        int compared = 0, carried = 0;
        for (int trial = 0; trial < 150; trial++) {
            ConstraintSatisfactionProblem csp = randomProblem(random);
            Optional<ConstraintSatisfactionProblem> root = fixpoint(csp, Map.of(), null);
            if (root.isEmpty()) continue;
            List<ConstraintSatisfactionProblem> open = new ArrayList<>(List.of(root.get()));
            for (int step = 0; step < 40 && !open.isEmpty(); step++) {
                ConstraintSatisfactionProblem node = open.get(random.nextInt(open.size()));
                List<Variable<?>> undecided = node.getVariableDomains().entrySet().stream()
                        .filter(e -> !e.getValue().isSingleton()).<Variable<?>>map(Map.Entry::getKey).toList();
                if (undecided.isEmpty()) {
                    open.remove(node);
                    continue;
                }
                Variable<?> variable = undecided.get(random.nextInt(undecided.size()));
                Domain<?> narrowed = narrow((DiscreteDomain<?>) node.getVariableDomains().get(variable), random);
                if (node.getPropagatorStates() != null) carried++;

                Optional<ConstraintSatisfactionProblem> incremental = fixpoint(node, Map.of(variable, narrowed), Set.of(variable));
                Optional<ConstraintSatisfactionProblem> fresh = fixpoint(node.withDomain(variable, narrowed), Map.of(), null);

                assertThat(incremental.map(ConstraintSatisfactionProblem::getVariableDomains))
                        .isEqualTo(fresh.map(ConstraintSatisfactionProblem::getVariableDomains));
                compared++;
                incremental.ifPresent(open::add);
            }
        }
        assertThat(compared).isGreaterThan(2000);
        assertThat(carried).isGreaterThan(compared / 2);
    }

    private static Optional<ConstraintSatisfactionProblem> fixpoint(ConstraintSatisfactionProblem csp,
                                                                     Map<Variable<?>, Domain<?>> updates,
                                                                     Set<Variable<?>> seed) {
        return FixpointPropagation.FULL.applyFixpoint(csp, updates, seed, SolverListener.NONE, new Statistics(), Cancellation.NEVER);
    }

    /** {@code domain} less one value, or narrowed to one. */
    private static Domain<?> narrow(DiscreteDomain<?> domain, Random random) {
        List<?> values = domain.toList();
        Object chosen = values.get(random.nextInt(values.size()));
        if (random.nextBoolean()) return chosen instanceof Number number ? NumericSingletonDomain.of(number) : DiscreteDomain.of(chosen);
        @SuppressWarnings("unchecked")
        DiscreteDomain.Builder<Object> builder = (DiscreteDomain.Builder<Object>) domain.toBuilder();
        return builder.delete(chosen).build();
    }

    private static ConstraintSatisfactionProblem randomProblem(Random random) {
        Variable.Factory factory = new Variable.Factory();
        var builder = ConstraintSatisfactionProblem.builder();
        List<Variable<Integer>> variables = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Variable<Integer> variable = factory.create("x" + i);
            builder.variableDomain(variable, IntRangeDomain.of(0, VALUES - 1));
            variables.add(variable);
        }
        Operator[] operators = {Operator.EQ, Operator.LEQ, Operator.GEQ};
        for (int c = 0; c < 4; c++) {
            Set<Variable<Integer>> counted = subset(variables, random);
            builder.countConstraint(counted, random.nextInt(VALUES), operators[random.nextInt(3)],
                    random.nextInt(counted.size() + 1));
        }
        for (int c = 0; c < 2; c++) {
            Variable<Integer> target = factory.create("t" + c);
            builder.variableDomain(target, IntRangeDomain.of(0, 6));
            builder.countConstraint(subset(variables, random), random.nextInt(VALUES), operators[random.nextInt(3)], target);
        }
        builder.notEqualsConstraint(variables.get(0), variables.get(1));
        for (int arity : new int[]{2, 3, 4}) {
            builder.tuplesConstraint(tuples(variables, arity, false, random).stream().map(Valuation::of)
                    .collect(Collectors.toSet()));
        }
        builder.starredTuplesConstraint(tuples(variables, 4, true, random));
        return builder.build();
    }

    /** Random tuples over {@code arity} distinct variables, a cell in four starred when {@code starred}. */
    private static Set<Map<Variable<?>, Object>> tuples(List<Variable<Integer>> variables, int arity,
                                                         boolean starred, Random random) {
        List<Variable<Integer>> shuffled = new ArrayList<>(variables);
        Collections.shuffle(shuffled, random);
        List<Variable<Integer>> scope = shuffled.subList(0, arity);
        Set<Map<Variable<?>, Object>> tuples = new HashSet<>();
        while (tuples.size() < 4 * arity) {
            Map<Variable<?>, Object> tuple = new HashMap<>();
            for (Variable<Integer> variable : scope) {
                tuple.put(variable, starred && random.nextInt(4) == 0 ? NaryStarredTuplesConstraint.STAR : random.nextInt(VALUES));
            }
            tuples.add(tuple);
        }
        return tuples;
    }

    private static Set<Variable<Integer>> subset(List<Variable<Integer>> variables, Random random) {
        Set<Variable<Integer>> subset = new HashSet<>();
        while (subset.size() < 3 + random.nextInt(5)) subset.add(variables.get(random.nextInt(variables.size())));
        return subset;
    }
}
