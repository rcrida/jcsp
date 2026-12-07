package io.github.rcrida.jcsp.parser.xcsp3;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.solver.optimization.neighbourhood.LargeNeighbourhoodSearch;
import io.github.rcrida.jcsp.solver.LinearObjective;
import io.github.rcrida.jcsp.solver.RestartRandomization;
import io.github.rcrida.jcsp.search.listener.SolverListener;
import io.github.rcrida.jcsp.variables.Variable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class Xcsp3ProblemRunnerTest {

    @TempDir
    Path tempDir;

    private final Variable.Factory F = new Variable.Factory();

    private static PrintStream printStreamInto(ByteArrayOutputStream buffer) {
        return new PrintStream(buffer, true, StandardCharsets.UTF_8);
    }

    // ---- main() / run() -- the real CLI entry points ----------------------------------------------------------

    @Test void main_parsesFileAndSolvesWithinBudget() throws IOException {
        Path instanceFile = tempDir.resolve("instance.xml");
        Files.writeString(instanceFile, """
                <instance format="XCSP3" type="CSP">
                <variables><var id="x"> 0..2 </var></variables>
                <constraints><intension> ge(x,0) </intension></constraints>
                </instance>
                """);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(printStreamInto(buffer));
        try {
            Xcsp3ProblemRunner.main(new String[]{instanceFile.toString(), "60"});
        } finally {
            System.setOut(new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8));
        }
        assertThat(buffer.toString(StandardCharsets.UTF_8)).contains("s SATISFIABLE").contains("v <instantiation><list> x </list>");
    }

    @Test void watchdog_beforeAnyAnswer_answersUnknownMutesTheSolveAndExits() {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        var answers = new Xcsp3ProblemRunner.AnswerStream(printStreamInto(buffer));
        List<Integer> exits = new java.util.ArrayList<>();
        answers.println("c still parsing");

        new Xcsp3ProblemRunner.Watchdog(answers, exits::add).fire();
        answers.println("s SATISFIABLE");

        assertThat(buffer.toString(StandardCharsets.UTF_8).lines())
                .containsExactly("c still parsing", "c no answer 5s past the time limit", "s UNKNOWN");
        assertThat(exits).containsExactly(0);
    }

    @Test void watchdog_onceTheAnswerHasBegun_leavesItToFinish() {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        var answers = new Xcsp3ProblemRunner.AnswerStream(printStreamInto(buffer));
        List<Integer> exits = new java.util.ArrayList<>();
        answers.println("s SATISFIABLE");

        new Xcsp3ProblemRunner.Watchdog(answers, exits::add).fire();
        answers.println("v <instantiation/>");

        assertThat(buffer.toString(StandardCharsets.UTF_8).lines()).containsExactly("s SATISFIABLE", "v <instantiation/>");
        assertThat(exits).isEmpty();
    }

    @Test void parseAndSolve_cancelledDuringTheParse_reportsUnknown() throws IOException {
        Path instanceFile = tempDir.resolve("instance.xml");
        Files.writeString(instanceFile, """
                <instance format="XCSP3" type="CSP">
                <variables><var id="x"> 0..2 </var></variables>
                <constraints><intension> ge(x,0) </intension></constraints>
                </instance>
                """);
        Cancellation cancellation = new Cancellation();
        cancellation.cancel();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        Xcsp3ProblemRunner.parseAndSolve(instanceFile, cancellation, null, LargeNeighbourhoodSearch.OFF, printStreamInto(buffer));

        assertThat(buffer.toString(StandardCharsets.UTF_8)).contains("c parse cancelled").contains("s UNKNOWN");
    }

    @Test void main_withThirdArgument_pinsRestartRandomizationSeed() throws IOException {
        // The optional third CLI argument (a RestartRandomization seed) is what
        // Xcsp3CompetitionRunner passes so separate runs are comparable -- see Xcsp3ProblemRunner's
        // own Javadoc. Exercises the args.length >= 3 branch specifically.
        Path instanceFile = tempDir.resolve("instance.xml");
        Files.writeString(instanceFile, """
                <instance format="XCSP3" type="CSP">
                <variables><var id="x"> 0..2 </var></variables>
                <constraints><intension> ge(x,0) </intension></constraints>
                </instance>
                """);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(printStreamInto(buffer));
        try {
            Xcsp3ProblemRunner.main(new String[]{instanceFile.toString(), "60", "42"});
        } finally {
            System.setOut(new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8));
        }
        assertThat(buffer.toString(StandardCharsets.UTF_8)).contains("s SATISFIABLE").contains("v <instantiation><list> x </list>");
    }

    private String mainOutputFor(String... arguments) throws IOException {
        Path instanceFile = tempDir.resolve("optimisation.xml");
        Files.writeString(instanceFile, """
                <instance format="XCSP3" type="COP">
                <variables><var id="x"> 0..3 </var><var id="y"> 0..3 </var><var id="z"> 0..3 </var></variables>
                <constraints><intension> ge(add(x,y,z),2) </intension></constraints>
                <objectives><minimize type="sum"><list> x y z </list><coeffs> 1 1 1 </coeffs></minimize></objectives>
                </instance>
                """);
        String[] args = new String[arguments.length + 1];
        args[0] = instanceFile.toString();
        System.arraycopy(arguments, 0, args, 1, arguments.length);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(printStreamInto(buffer));
        try {
            Xcsp3ProblemRunner.main(args);
        } finally {
            System.setOut(new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8));
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    @Test void main_withFourthArgumentLns_searchesTheNeighbourhoodsAndStillProvesTheOptimum() throws IOException {
        assertThat(mainOutputFor("60", "42", "lns")).contains("s OPTIMUM FOUND").contains("o 2");
    }

    @Test void main_withFourthArgumentNolns_stillProvesTheOptimum() throws IOException {
        assertThat(mainOutputFor("60", "42", "nolns")).contains("s OPTIMUM FOUND").contains("o 2");
    }

    @Test void main_withAnyOtherFourthArgument_ignoresIt() throws IOException {
        assertThat(mainOutputFor("60", "42", "something")).contains("s OPTIMUM FOUND").contains("o 2");
    }

    @Test void neighbourhoodsFor_lnsForcesTheSearchOn_nolnsForcesItOff_andAnythingElseLeavesTheDefault() {
        assertThat(Xcsp3ProblemRunner.neighbourhoodsFor("lns")).isSameAs(LargeNeighbourhoodSearch.DEFAULT);
        assertThat(Xcsp3ProblemRunner.neighbourhoodsFor("nolns")).isSameAs(LargeNeighbourhoodSearch.OFF);
        assertThat(Xcsp3ProblemRunner.neighbourhoodsFor("something")).isNull();
    }

    // ---- satisfaction chain -------------------------------------------------------------------------------------

    @Test void satisfaction_solvableProblem_reportsSatisfiableWithSolutionLine() {
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, null, false, Set.of("x"), 0);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, SolverListener.NONE, printStreamInto(buffer));

        String output = buffer.toString(StandardCharsets.UTF_8);
        assertThat(output).contains("s SATISFIABLE").contains("v <instantiation><list> x </list>").contains("c stats: Statistics(");
    }

    @Test void satisfaction_withFixedRestartRandomizationSeed_stillSolvesCorrectly() {
        // Exercises the 5-arg solve overload and configBuilder's restartRandomization != null
        // branch -- the fixed-seed path Xcsp3CompetitionRunner relies on for comparable runs.
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, null, false, Set.of("x"), 0);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, SolverListener.NONE,
                RestartRandomization.seeded(42), printStreamInto(buffer));

        String output = buffer.toString(StandardCharsets.UTF_8);
        assertThat(output).contains("s SATISFIABLE").contains("v <instantiation><list> x </list>");
    }

    @Test void satisfaction_infeasibleProblem_reportsUnsatisfiable() {
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(x, 1)
                .notEqualsConstraint(x, 2)
                .build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, null, false, Set.of("x"), 0);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, SolverListener.NONE, printStreamInto(buffer));

        List<String> lines = buffer.toString(StandardCharsets.UTF_8).lines().toList();
        assertThat(lines.get(0)).isEqualTo("c search-space-before: 2");
        assertThat(lines.get(1)).isEqualTo("c objective: none");
        assertThat(lines.get(2)).isEqualTo("s UNSATISFIABLE");
        assertThat(lines.get(3)).startsWith("c stats: Statistics(");
        assertThat(lines).hasSize(4); // never cancelled -- nothing after the stats line
    }

    @Test void satisfaction_cancelledBeforeSearchCompletes_reportsUnknown() {
        // A pre-cancelled token is caught silently during the chain's one-time preprocessing pass
        // (indistinguishable there from genuine UNSAT -- see solveSatisfaction's own Javadoc), so
        // this needs a listener that cancels only once real backtracking search has started, on a
        // problem with enough variables that the very first search node can't already be a complete
        // solution -- otherwise the search would finish before ever re-checking cancellation.
        List<Variable<Integer>> vars = List.of(F.create("a"), F.create("b"), F.create("c"), F.create("d"));
        var builder = ConstraintSatisfactionProblem.builder();
        for (Variable<Integer> v : vars) {
            builder = builder.variableDomain(v, IntRangeDomain.of(1, 4));
        }
        for (int i = 0; i < vars.size(); i++) {
            for (int j = i + 1; j < vars.size(); j++) {
                builder = builder.notEqualsConstraint(vars.get(i), vars.get(j));
            }
        }
        Xcsp3Instance instance = new Xcsp3Instance(builder.build(), null, false,
                vars.stream().map(Variable::getName).collect(Collectors.toCollection(LinkedHashSet::new)), 0);
        Cancellation cancellation = new Cancellation();
        SolverListener cancelOnFirstNode = new SolverListener() {
            @Override
            public void onNodeExplored(Variable<?> variable, Object value, Assignment assignment) {
                cancellation.cancel();
            }
        };

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, cancellation, cancelOnFirstNode, printStreamInto(buffer));

        List<String> lines = buffer.toString(StandardCharsets.UTF_8).lines().toList();
        assertThat(lines.get(0)).isEqualTo("c search-space-before: 256");
        assertThat(lines.get(1)).isEqualTo("c objective: none");
        assertThat(lines.get(2)).isEqualTo("s UNKNOWN");
        assertThat(lines.get(3)).startsWith("c stats: Statistics(");
        // Asserted by content rather than index: a cancelled solve reports the stable
        // post-preprocessing figure, plus, when search actually began, the unexplored-fraction
        // estimate.
        assertThat(lines).contains("c search-space-at-root: 256");
    }

    @Test void maximizing_declaresItsObjectiveBeforeSolving() {
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, -1.0).build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, objective, true, Set.of("x"), 0);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, SolverListener.NONE, printStreamInto(buffer));

        assertThat(buffer.toString(StandardCharsets.UTF_8).lines().toList().get(1)).isEqualTo("c objective: maximize");
    }

    // ---- optimization chain -------------------------------------------------------------------------------------

    @Test void optimization_provenOptimal_reportsOptimumFoundWithBoundAndSolutionLine() {
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, objective, false, Set.of("x"), 0);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, SolverListener.NONE, printStreamInto(buffer));

        String output = buffer.toString(StandardCharsets.UTF_8);
        assertThat(output).contains("o 1").contains("s OPTIMUM FOUND")
                .contains("v <instantiation><list> x </list><values> 1 </values></instantiation>")
                .contains("c stats: Statistics(");
    }

    @Test void optimization_infeasibleProblem_reportsUnsatisfiable() {
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 2))
                .notEqualsConstraint(x, 1)
                .notEqualsConstraint(x, 2)
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, objective, false, Set.of("x"), 0);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, SolverListener.NONE, printStreamInto(buffer));

        List<String> lines = buffer.toString(StandardCharsets.UTF_8).lines().toList();
        assertThat(lines.get(0)).isEqualTo("c search-space-before: 2");
        assertThat(lines.get(1)).isEqualTo("c objective: minimize");
        assertThat(lines.get(2)).isEqualTo("s UNSATISFIABLE");
        assertThat(lines.get(3)).startsWith("c stats: Statistics(");
        assertThat(lines).hasSize(4); // never cancelled -- nothing after the stats line
    }

    @Test void optimization_cancelledBeforeAnySolutionFound_reportsUnknown() {
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, objective, false, Set.of("x"), 0);
        Cancellation cancellation = new Cancellation();
        cancellation.cancel();

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, cancellation, SolverListener.NONE, printStreamInto(buffer));

        List<String> lines = buffer.toString(StandardCharsets.UTF_8).lines().toList();
        assertThat(lines.get(0)).isEqualTo("c search-space-before: 3");
        assertThat(lines.get(1)).isEqualTo("c objective: minimize");
        assertThat(lines.get(2)).isEqualTo("s UNKNOWN");
        assertThat(lines.get(3)).startsWith("c stats: Statistics(");
    }

    @Test void optimization_cancelledAfterFirstIncumbent_reportsSatisfiableNotProvenOptimal() {
        // A listener that cancels the moment the first improving solution is found -- a deterministic
        // stand-in for "time ran out mid-search" that doesn't rely on real wall-clock timing.
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, 1.0).build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, objective, false, Set.of("x"), 0);
        Cancellation cancellation = new Cancellation();
        SolverListener cancelOnFirstIncumbent = new SolverListener() {
            @Override
            public void onIncumbentImproved(Assignment solution, double cost) {
                cancellation.cancel();
            }
        };

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, cancellation, cancelOnFirstIncumbent, printStreamInto(buffer));

        String output = buffer.toString(StandardCharsets.UTF_8);
        assertThat(output).contains("s SATISFIABLE").doesNotContain("OPTIMUM");
    }

    @Test void optimization_multipleImprovingSolutions_printsOneOLinePerIncumbentAsFound() {
        // allDiffConstraint over 3 variables/3 values forces genuine combinatorial search (the LP
        // relaxation can't see AllDiff at all, so its bound is loose and B&B must branch through
        // several complete permutations before proving the true minimum) -- a real scenario where
        // more than one improving solution is found along the way, not just an instant jump to
        // the optimum. Verified generically against a listener's own incumbent count/order, rather
        // than a hardcoded expected count, so this doesn't couple to search-heuristic internals.
        Variable<Integer> a = F.create("a");
        Variable<Integer> b = F.create("b");
        Variable<Integer> c = F.create("c");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(a, IntRangeDomain.of(0, 2))
                .variableDomain(b, IntRangeDomain.of(0, 2))
                .variableDomain(c, IntRangeDomain.of(0, 2))
                .allDiffConstraint(Set.of(a, b, c))
                .build();
        // Halved coefficients, so the objective is linear but not exactly cuttable: ObjectiveCut
        // declines a fractional bound rather than loosening it by an epsilon, so BoundedFirstSolution
        // declines to probe and branch-and-bound's own search produces the whole progression. That is
        // this test's subject -- that each o line is printed as its incumbent is found, which needs
        // more than one of them to mean anything. With an integral objective the descent now lands on
        // the optimum directly and a single o line is all there is to see (the ADR-0044
        // Taillard-os-04-04-0 shape), which is the seeder working, not this contract holding.
        // Ordering within the six solutions is unchanged, since halving is monotone.
        LinearObjective objective = LinearObjective.builder().coefficient(a, 0.5).coefficient(b, 1.0).coefficient(c, 1.5).build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, objective, false, Set.of("a", "b", "c"), 0);
        List<Double> incumbentCosts = new ArrayList<>();
        SolverListener listener = new SolverListener() {
            @Override
            public void onIncumbentImproved(Assignment solution, double cost) {
                incumbentCosts.add(cost);
            }
        };

        // Seeded, because the first improving solution now comes from the satisfaction chain's own
        // search (ADR-0041), whose tie-breaking is reseeded randomly per config by default. Five of
        // this problem's six solutions cost more than the optimal 4, so a run that happens to find
        // the optimum first emits a single o line and has nothing to assert ordering over -- a flaky
        // test rather than a wrong one.
        //
        // Searched for rather than pinned to one literal: a fixed seed couples this test to the
        // exact seed-to-restart derivation inside RestartRandomization#seeded, so any change there
        // flips it between the common case and the one-in-six one for reasons that have nothing to
        // do with what it checks. Verified when an experimental derivation did exactly that to the
        // seed this used to pin. Most seeds give several improvements, so the loop exits at once.
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        for (long seed = 1; seed <= 20 && incumbentCosts.size() <= 1; seed++) {
            incumbentCosts.clear();
            buffer = new ByteArrayOutputStream();
            Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, listener, RestartRandomization.seeded(seed), printStreamInto(buffer));
        }

        List<String> oLines = buffer.toString(StandardCharsets.UTF_8).lines().filter(line -> line.startsWith("o ")).toList();
        assertThat(incumbentCosts).as("no seed in 1..20 produced more than one improving solution").hasSizeGreaterThan(1);
        assertThat(oLines).hasSize(incumbentCosts.size());
        for (int i = 0; i < oLines.size(); i++) {
            assertThat(oLines.get(i)).isEqualTo("o " + Math.round(incumbentCosts.get(i)));
        }
        List<String> lines = buffer.toString(StandardCharsets.UTF_8).lines().toList();
        assertThat(lines.indexOf(oLines.get(oLines.size() - 1))).isLessThan(lines.indexOf("s OPTIMUM FOUND"));
    }

    @Test void optimization_maximizeObjective_reportsBoundInOriginalXcsp3Sense() {
        // objective() is minimize-oriented internally (coefficient negated); maximize=true means the
        // "o" line must negate it back to XCSP3's own sense before printing.
        Variable<Integer> x = F.create("x");
        ConstraintSatisfactionProblem csp = ConstraintSatisfactionProblem.builder()
                .variableDomain(x, IntRangeDomain.of(1, 3))
                .build();
        LinearObjective objective = LinearObjective.builder().coefficient(x, -1.0).build();
        Xcsp3Instance instance = new Xcsp3Instance(csp, objective, true, Set.of("x"), 0);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Xcsp3ProblemRunner.solve(instance, Cancellation.NEVER, SolverListener.NONE, printStreamInto(buffer));

        assertThat(buffer.toString(StandardCharsets.UTF_8)).contains("o 3")
                .contains("v <instantiation><list> x </list><values> 3 </values></instantiation>");
    }
}
