package io.github.rcrida.jcsp.parser.xcsp3;

import io.github.rcrida.jcsp.control.Cancellation;
import org.jspecify.annotations.Nullable;
import org.xcsp.parser.callbacks.SolutionChecker;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Drives {@link Xcsp3ProblemRunner} over a whole batch of XCSP3 instances, one fresh {@code java}
 * process per instance via {@link ProcessBuilder} — the same per-instance process isolation a
 * real XCSP3 Competition run uses (see {@link Xcsp3ProblemRunner}'s own Javadoc), rather than
 * calling {@link Xcsp3ProblemRunner#main} in-process across the batch, which would let JIT
 * warm-up, GC state, and any accidental static leak carry over between instances the way a real
 * competition run never does.
 * <p>
 * Not a {@code *Test} class — not run by Surefire, same as {@code
 * io.github.rcrida.jcsp.benchmark.NogoodPropagationBenchmark}/{@code
 * io.github.rcrida.jcsp.solver.examples.csplib.CsplibBenchmarks}. Run via {@code mvn
 * test-compile} then {@code java -cp target/classes:target/test-classes:$(mvn -q
 * dependency:build-classpath -Dmdep.outputFile=/dev/stdout)
 * io.github.rcrida.jcsp.parser.xcsp3.Xcsp3CompetitionRunner [instanceDirectory] [timeLimitSeconds]}.
 * Instances are found in {@code instanceDirectory} and every folder below it, and each is named by
 * its path relative to {@code instanceDirectory}.
 * With no arguments, runs the small real-instance corpus bundled at {@code
 * src/test/resources/xcsp3/competition/} — sourced from {@code xcsp3team/XCSP3-Java-Tools}'s own
 * parser-conformance test fixtures (real competition-distributed {@code .xml.lzma} files, not
 * fabricated ones; MIT-licensed, matching this project's own {@code xcsp3-tools} dependency) —
 * under a {@value #DEFAULT_TIME_LIMIT_SECONDS}-second-per-instance budget. Every {@code s
 * SATISFIABLE}/{@code s OPTIMUM FOUND} result is also independently re-verified against the
 * original instance file via {@code org.xcsp.parser.callbacks.SolutionChecker} (see {@link
 * #crossCheck}) — a mismatch there indicates a real soundness bug (jcsp accepted or produced an
 * assignment that violates the instance's own constraints), not just a performance regression.
 * {@code SolutionChecker} can only validate a claimed solution, so a {@code s UNSATISFIABLE}
 * result is reported {@code "-"} (skipped) in the Check column rather than confirmed or refuted.
 * The Objective column (see {@link #bestObjective}) carries the best objective value an
 * optimization instance reached, blank for a satisfaction instance and {@code "-"} when no
 * solution was found. Each row's Model column (see {@link #modelInfo}) also reports
 * variable/constraint counts both as the source XCSP3 file itself declares them and as the parsed {@code
 * ConstraintSatisfactionProblem} ends up with -- the gap between the two is every synthetic
 * variable/constraint {@link Xcsp3CallbackHandler} adds internally (reification indicators, {@code
 * addIff}'s fresh indicators, etc.).
 */
public final class Xcsp3CompetitionRunner {

    private static final long DEFAULT_TIME_LIMIT_SECONDS = 60;

    /**
     * Extra time beyond {@code timeLimitSeconds} allowed before a child process is forcibly
     * killed. {@link Xcsp3ProblemRunner} enforces its own budget internally via {@link
     * Cancellation}, so a well-behaved child should exit at or just
     * after {@code timeLimitSeconds} regardless — this margin only guards against a genuinely
     * wedged JVM (e.g. a bug that leaves search unresponsive to cancellation), which this harness
     * should report as a hang rather than block the whole batch on forever.
     */
    private static final long PROCESS_KILL_MARGIN_SECONDS = 10;

    /**
     * Passed through to each child {@link Xcsp3ProblemRunner} process as a fixed {@code
     * RestartRandomization} seed (see that class's own Javadoc), the same fixed-seed-for-comparison
     * pattern {@code NogoodPropagationBenchmark}/{@code CsplibBenchmarks} already use elsewhere in
     * this project. This batch's whole purpose is comparing solved/unknown counts across separate
     * runs (typically before/after a code change) -- a fresh random seed per child process would
     * make dom/wdeg restart tie-breaking a confounding source of run-to-run variance on top of the
     * one this harness actually wants to measure. With it, an instance answered within the time
     * limit repeats its search exactly in every launch; only where the limit cuts a search off
     * varies.
     */
    private static final long DEFAULT_RESTART_RANDOMIZATION_SEED = 20260830L;

    private Xcsp3CompetitionRunner() {
    }

    /**
     * {@code [instanceDir] [timeLimitSeconds] [restartRandomizationSeed] [lns|nolns]}; the last forces
     * the large neighbourhood search on or off, and is the library's default when absent. The seed defaults to
     * {@link #DEFAULT_RESTART_RANDOMIZATION_SEED} and is worth overriding for one reason: several
     * bundled instances are bimodal, solving immediately under some seeds and not at all under
     * others, so a single run of this harness is one sample per arm rather than a measurement.
     * {@code Bibd-sum-06-050-25-03-10} spans 1,539 to over 196,000 nodes across eight seeds. Sweep
     * a few seeds and compare the distributions whenever a change touches search order, and
     * especially whenever it touches seed derivation itself.
     * <p>
     * {@code -Dxcsp3.runner.modelInfo=false} skips {@link #modelInfo}'s parse, which runs in this
     * process with no time limit: one instance whose parse thrashes the heap would otherwise stall
     * the whole sweep. The model column then reads {@code -}.
     */
    public static void main(String[] args) throws IOException, URISyntaxException, InterruptedException {
        Path directory = args.length >= 1 ? Path.of(args[0]) : bundledInstanceDirectory();
        long timeLimitSeconds = args.length >= 2 ? Long.parseLong(args[1]) : DEFAULT_TIME_LIMIT_SECONDS;
        long seed = args.length >= 3 ? Long.parseLong(args[2]) : DEFAULT_RESTART_RANDOMIZATION_SEED;
        String neighbourhoods = args.length >= 4 ? args[3] : null;
        run(directory, timeLimitSeconds, seed, neighbourhoods, System.out);
    }

    private static Path bundledInstanceDirectory() throws URISyntaxException {
        URL resource = Xcsp3CompetitionRunner.class.getResource("/xcsp3/competition");
        if (resource == null) {
            throw new IllegalStateException(
                    "Bundled instance directory /xcsp3/competition is missing from the classpath "
                            + "(expected src/test/resources/xcsp3/competition on target/test-classes)");
        }
        return Paths.get(resource.toURI());
    }

    private static final String ROW_FORMAT = "%-32s %-8s %-20s %-10s %-12s %-24s %-14s %-14s %-14s %s";

    static void run(Path directory, long timeLimitSeconds, long seed, PrintStream out) throws IOException, InterruptedException {
        run(directory, timeLimitSeconds, seed, null, out);
    }

    /**
     * As above, passing {@code neighbourhoods} ({@code lns} or {@code nolns}) to each instance's {@link
     * Xcsp3ProblemRunner} to force the large neighbourhood search on or off; {@code null} leaves the
     * library's default.
     */
    static void run(Path directory, long timeLimitSeconds, long seed, @Nullable String neighbourhoods, PrintStream out)
            throws IOException, InterruptedException {
        List<Path> instances;
        try (Stream<Path> files = Files.walk(directory)) {
            instances = files.filter(Files::isRegularFile).filter(Xcsp3CompetitionRunner::isXcsp3Instance)
                    .sorted().toList();
        }
        String header = ROW_FORMAT.formatted("Instance", "Time(s)", "Result", "Check", "Objective",
                "Model (xcsp3->csp)", "Space Before", "Space At Root", "Space Left", "Statistics");
        out.println(header);
        out.println("-".repeat(header.length()));
        int solved = 0, unknown = 0, failed = 0, checkMismatches = 0;
        int optimumFound = 0, feasibleOnly = 0, optimizationInstances = 0;
        double solveSeconds = 0;
        Map<String, FolderTally> byFolder = new TreeMap<>();
        long batchStartNanos = System.nanoTime();
        for (Path instance : instances) {
            Result result = runOne(instance, timeLimitSeconds, seed, neighbourhoods);
            byFolder.computeIfAbsent(folderOf(directory.relativize(instance)), folder -> new FolderTally())
                    .add(category(result.summary()) == Category.SOLVED, result.elapsedSeconds());
            out.println(ROW_FORMAT.formatted(instanceName(directory.relativize(instance)), "%.2f".formatted(result.elapsedSeconds()),
                    result.summary(), result.crossCheck(), result.objective(), result.model(),
                    formatSearchSpace(result.searchSpaceBefore()), formatSearchSpace(result.searchSpaceAtRoot()),
                    formatSpaceLeftPercent(result.searchSpaceAtRoot(), result.searchSpaceLeft()),
                    result.statsLine()));
            switch (category(result.summary())) {
                case SOLVED -> solved++;
                case UNKNOWN -> unknown++;
                case FAILED -> failed++;
            }
            if (result.crossCheck().startsWith("MISMATCH") || result.crossCheck().startsWith("CHECK ERROR")) {
                checkMismatches++;
            }
            if (result.optimization()) {
                optimizationInstances++;
                if (result.summary().startsWith("s SATISFIABLE")) feasibleOnly++;
            }
            if (result.summary().startsWith("s OPTIMUM")) optimumFound++;
            solveSeconds += result.elapsedSeconds();
        }
        double batchSeconds = (System.nanoTime() - batchStartNanos) / 1_000_000_000.0;
        out.println();
        out.printf("%d solved, %d unknown/timeout, %d failed (of %d)%n", solved, unknown, failed, instances.size());
        // Separate from the solved count on purpose: an optimization instance that returns a
        // feasible solution without proving it optimal is "solved" for the line above but is a
        // weaker result than one that proves it, and the two move independently -- a change can
        // convert SATISFIABLE into OPTIMUM FOUND without the solved count shifting at all.
        out.printf("%d optimum found, %d feasible without proof (of %d optimization instances)%n",
                optimumFound, feasibleOnly, optimizationInstances);
        // Two totals, because they answer different questions. The solve total is the sum of the
        // child processes' times to their answers (see runOne) and is the figure to compare between runs of this
        // harness -- it is the only one that moves when the solver changes. The batch total adds
        // the per-instance overhead: this process's {@link #modelInfo} parse and SolutionChecker
        // pass, and each child's output and JVM exit after its answer (including the exit's wait
        // for any C2 compile in flight). None of it is charged against the time limit, so it
        // answers "how long will this take" and nothing about the solver.
        out.printf("%.1fs total solve time, %.1fs total batch wall-clock (%.1fs harness overhead)%n",
                solveSeconds, batchSeconds, batchSeconds - solveSeconds);
        if (checkMismatches > 0) {
            out.printf("%d SolutionChecker cross-check MISMATCH(ES) -- see Check column above%n", checkMismatches);
        }
        if (byFolder.size() > 1) {
            printFolderTable(byFolder, out);
        }
    }

    /** How many instances one folder held, how many were answered, and their total solve time. */
    private static final class FolderTally {
        private int instances;
        private int answered;
        private double seconds;

        void add(boolean answered, double seconds) {
            instances++;
            if (answered) this.answered++;
            this.seconds += seconds;
        }
    }

    /** The folder an instance sits in, relative to the run's directory: {@code .} at its top. */
    private static String folderOf(Path relativeInstance) {
        Path parent = relativeInstance.getParent();
        return parent == null ? "." : parent.toString();
    }

    /**
     * The per-folder totals as a markdown table, for a run over a tree such as {@code
     * xcsp3/benchmark}, whose folders are its splits and tiers; release notes carry it.
     */
    private static void printFolderTable(Map<String, FolderTally> byFolder, PrintStream out) {
        out.println();
        out.println("| Folder | Instances | Answered | Solve time (s) |");
        out.println("|---|---:|---:|---:|");
        FolderTally total = new FolderTally();
        byFolder.forEach((folder, tally) -> {
            out.printf("| %s | %d | %d | %.1f |%n", folder, tally.instances, tally.answered, tally.seconds);
            total.instances += tally.instances;
            total.answered += tally.answered;
            total.seconds += tally.seconds;
        });
        out.printf("| **Total** | %d | %d | %.1f |%n", total.instances, total.answered, total.seconds);
    }

    private static boolean isXcsp3Instance(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".xml") || name.endsWith(".xml.lzma");
    }

    private record Result(double elapsedSeconds, String summary, String statsLine, String crossCheck, String model,
                           boolean optimization, String objective,
                           String searchSpaceBefore, String searchSpaceAtRoot, String searchSpaceLeft) {}

    /** {@link #modelInfo}'s display string for an instance's model sizes. */
    private record Model(String info) {}

    /**
     * Compacts a raw (potentially very long -- {@link io.github.rcrida.jcsp.ConstraintSatisfactionProblem#getSearchSpace()}
     * is a {@link java.math.BigInteger}) digit string into scientific notation once it's too wide
     * for a table cell, operating on the digit string itself (no re-parsing back into a {@code
     * BigInteger}) since only the digit count and leading digits matter for display.
     */
    private static String formatSearchSpace(String raw) {
        if (!raw.chars().allMatch(Character::isDigit) || raw.length() <= 12) {
            return raw;
        }
        String mantissa = raw.charAt(0) + "." + raw.substring(1, 4);
        return mantissa + "e" + (raw.length() - 1);
    }

    /**
     * Unexplored space as a percentage of the space at the root, which is the readable form: both
     * figures routinely run to twenty-plus digits and {@link #formatSearchSpace} compacts them to
     * the same three significant figures, hiding exactly the difference this column exists to show.
     * Six decimal places because a hard instance sits very close to 100% -- {@code Steiner3-08}
     * leaves 99.999902% after 20 seconds, and fewer places would round that to a flat 100%.
     */
    private static String formatSpaceLeftPercent(String atRoot, String left) {
        if (!atRoot.chars().allMatch(Character::isDigit) || !left.chars().allMatch(Character::isDigit)) {
            return "(no search-space)";
        }
        BigDecimal root = new BigDecimal(atRoot);
        if (root.signum() == 0) return "(no search-space)";
        return new BigDecimal(left).multiply(BigDecimal.valueOf(100))
                .divide(root, 6, RoundingMode.HALF_UP)
                .toPlainString() + "%";
    }

    private enum Category {SOLVED, UNKNOWN, FAILED}

    private static Category category(String summary) {
        if (summary.equals("s UNKNOWN")) return Category.UNKNOWN;
        if (summary.startsWith("s SATISFIABLE") || summary.startsWith("s UNSATISFIABLE") || summary.startsWith("s OPTIMUM")) {
            return Category.SOLVED;
        }
        return Category.FAILED;
    }

    /**
     * Spawns {@code java -cp <this JVM's own classpath> Xcsp3ProblemRunner <instance>
     * <timeLimitSeconds>} and captures its output.
     * <p>
     * The time is until the child's first status ({@code s}) line arrives, not until it exits: a
     * JVM's exit waits for any C2 compilation still in progress, which added up to 0.6s to some
     * launches of an instance answered in 0.4s, and not to others, with the same search.
     * <p>
     * A reader thread drains the output as it arrives, so the pipe never fills: at 64KB the child
     * would block on its write before it could exit or reach its {@link Cancellation} check, and be
     * reported as "HUNG". A {@code v} line alone can be 150KB ({@code bmc-ibm-3-04_X2}). This thread
     * waits on the process with {@link Process#waitFor(long, TimeUnit)} and kills it with {@link
     * Process#destroyForcibly()} past the limit, which ends the reader's input, so a wedged child,
     * one unresponsive to its own {@link Cancellation} budget, cannot block the harness.
     */
    private static Result runOne(Path instance, long timeLimitSeconds, long seed, @Nullable String neighbourhoods)
            throws IOException, InterruptedException {
        Model model = Boolean.parseBoolean(System.getProperty("xcsp3.runner.modelInfo", "true"))
                ? modelInfo(instance) : new Model("-");

        String javaBin = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        String classpath = System.getProperty("java.class.path");
        List<String> command = new ArrayList<>(List.of(
                javaBin, "-cp", classpath, "-Dorg.slf4j.simpleLogger.defaultLogLevel=error",
                Xcsp3ProblemRunner.class.getName(), instance.toString(), String.valueOf(timeLimitSeconds),
                String.valueOf(seed)));
        if (neighbourhoods != null) {
            command.add(neighbourhoods);
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);

        long startNanos = System.nanoTime();
        Process process = builder.start();
        FutureTask<ChildOutput> reading = new FutureTask<>(() -> ChildOutput.read(process.getInputStream()));
        Thread.ofVirtual().start(reading);
        boolean finished = process.waitFor(timeLimitSeconds + PROCESS_KILL_MARGIN_SECONDS, TimeUnit.SECONDS);
        long exitNanos = System.nanoTime();
        if (!finished) {
            process.destroyForcibly().waitFor();
        }
        ChildOutput child;
        try {
            child = reading.get();
        } catch (ExecutionException e) {
            throw new IOException("reading the child's output failed", e.getCause());
        }
        String output = child.text();
        boolean optimization = declaresObjective(output);
        if (!finished) {
            double killedAfter = (exitNanos - startNanos) / 1_000_000_000.0;
            return new Result(killedAfter, "HUNG (killed after " + killedAfter + "s)",
                    "(no stats -- process killed)", "-", model.info(), optimization,
                    bestObjective("", optimization),
                    "(no search-space)", "(no search-space)", "(no search-space)");
        }
        double elapsedSeconds = ((child.answerNanos() < 0 ? exitNanos : child.answerNanos()) - startNanos) / 1_000_000_000.0;
        String summary = firstResultLine(output);
        return new Result(elapsedSeconds, summary, statsLine(output), crossCheck(instance, summary, output),
                model.info(), optimization, bestObjective(output, optimization),
                cLine(output, "c search-space-before: "), cLine(output, "c search-space-at-root: "),
                cLine(output, "c search-space-remaining: "));
    }

    /**
     * A child's whole output, and when its first status ({@code s}) line arrived: its {@link
     * System#nanoTime()}, or {@code -1} if it printed none.
     */
    private record ChildOutput(String text, long answerNanos) {
        /** Reads {@code in} to its end, timestamping the first status line as it arrives. */
        static ChildOutput read(InputStream in) throws IOException {
            StringBuilder text = new StringBuilder();
            long answerNanos = -1;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (answerNanos < 0 && line.startsWith("s ")) {
                        answerNanos = System.nanoTime();
                    }
                    text.append(line).append('\n');
                }
            }
            return new ChildOutput(text.toString(), answerNanos);
        }
    }

    /**
     * Parses {@code instance} directly in this process -- separately from the {@link
     * Xcsp3ProblemRunner} child process spawned for the timed solve below, and not counted against
     * {@code timeLimitSeconds} -- purely to report model size: how many variables/constraints the
     * source XCSP3 file itself declares ({@link Xcsp3Instance#declaredVariableNames()}/{@link
     * Xcsp3Instance#declaredConstraintCount()}) versus how many the parsed {@link
     * io.github.rcrida.jcsp.ConstraintSatisfactionProblem} actually ends up with ({@link
     * io.github.rcrida.jcsp.ConstraintSatisfactionProblem#getVariableDomains()}/{@link
     * io.github.rcrida.jcsp.ConstraintSatisfactionProblem#getConstraints()}) -- the gap between the
     * two is every synthetic variable/constraint {@link Xcsp3CallbackHandler} adds internally
     * (reification indicators, {@code addIff}'s fresh indicators, etc.). A parse failure here (e.g.
     * {@link UnsupportedXcsp3ConstraintException} for a construct this parser doesn't map) is
     * reported inline rather than propagated -- the child process below independently re-parses the
     * same file and reports its own failure via {@link #firstResultLine}, so this method failing
     * shouldn't abort the whole batch. That includes {@link OutOfMemoryError}: a table too large to
     * parse here is the child's to report, and the parse's own garbage is unreachable once caught.
     */
    private static Model modelInfo(Path instance) {
        try {
            Xcsp3Instance parsed = Xcsp3Parser.parse(instance);
            return new Model("%dv/%dc -> %dv/%dc".formatted(
                    parsed.declaredVariableNames().size(), parsed.declaredConstraintCount(),
                    parsed.csp().getVariableDomains().size(), parsed.csp().getConstraints().size()));
        } catch (Exception e) {
            return new Model("PARSE ERROR");
        } catch (OutOfMemoryError e) {
            return new Model("PARSE OOM");
        }
    }

    /**
     * Whether the child reported an objective on its {@code c objective:} line, which it prints
     * once parsed and before solving -- so an optimization instance that finds no solution, or is
     * killed, still counts in the summary's {@code optimum found} denominator. Taken from the child,
     * not from {@link #modelInfo}, so it holds when that parse is switched off. An instance whose
     * child never finished parsing reports none and counts as not optimizing.
     */
    private static boolean declaresObjective(String output) {
        return output.lines().anyMatch(line -> line.equals("c objective: minimize") || line.equals("c objective: maximize"));
    }

    /**
     * Independently re-verifies a {@code s SATISFIABLE}/{@code s OPTIMUM FOUND} result against the
     * original instance file via {@code org.xcsp.parser.callbacks.SolutionChecker} -- the same
     * checker real XCSP3 Competition entries are validated with (see {@link
     * Xcsp3ProblemRunnerSolutionCheckerTest} for the equivalent single-instance test coverage of
     * this exact mechanism). Skipped ({@code "-"}) for every other outcome: {@code
     * SolutionChecker} can only validate a claimed solution, so there's nothing to check against a
     * {@code s UNSATISFIABLE}/{@code s UNKNOWN}/{@code HUNG} result. {@code SolutionChecker}'s own
     * competition-mode constructor prints "OK"/"INVALID Solution!" directly to {@link System#out}
     * regardless of caller -- temporarily redirected here so it doesn't interleave with this
     * class's own table output; {@link SolutionChecker#violatedCtrs}/{@link
     * SolutionChecker#invalidObjs} (both public fields) are read directly afterward instead of
     * parsing that captured text.
     */
    private static String crossCheck(Path instance, String summary, String output) {
        if (!summary.startsWith("s SATISFIABLE") && !summary.startsWith("s OPTIMUM")) {
            return "-";
        }
        PrintStream realOut = System.out;
        try {
            System.setOut(new PrintStream(java.io.OutputStream.nullOutputStream()));
            SolutionChecker checker = new SolutionChecker(true, instance.toString(),
                    new ByteArrayInputStream(output.getBytes(StandardCharsets.UTF_8)));
            int errors = checker.violatedCtrs.size() + checker.invalidObjs.size();
            return errors == 0 ? "OK" : "MISMATCH (" + errors + " errors)";
        } catch (Exception e) {
            return "CHECK ERROR: " + e;
        } finally {
            System.setOut(realOut);
        }
    }

    private static String firstResultLine(String output) {
        return output.lines()
                .filter(line -> line.startsWith("s ") || line.contains("Exception"))
                .findFirst()
                .orElse("NO OUTPUT");
    }

    /**
     * {@link Xcsp3ProblemRunner#solve} always prints exactly one {@code c stats: ...} line as its
     * last line of output, regardless of outcome (SAT, UNSAT, UNKNOWN, or OPTIMUM FOUND) -- the one
     * case that line is genuinely absent is a raw, uncaught exception (e.g. {@code
     * UnsupportedXcsp3ConstraintException} from the parser) thrown before {@link
     * Xcsp3ProblemRunner#solve} is ever reached, which {@link #firstResultLine} already reports via
     * its own {@code Exception} match instead.
     */
    private static String statsLine(String output) {
        return output.lines()
                .filter(line -> line.startsWith("c stats: "))
                .findFirst()
                .orElse("(no stats)");
    }

    /**
     * The value on the last {@code o} line of a captured child transcript -- {@link
     * Xcsp3ProblemRunner} prints one per improving solution, already converted back into the
     * instance's own sense (a {@code maximize} instance's negated internal objective is un-negated
     * there), so the last one is the best objective that solve reached. Whether that value is
     * optimal is the Result column's business, not this one's: an {@code s SATISFIABLE} row's
     * objective is the incumbent the budget ran out on.
     * <p>
     * Empty for a satisfaction instance, which has no objective to report, and {@code "-"} for an
     * optimization instance that produced no {@code o} line at all (no solution found, a parse
     * failure, or a killed process). {@code optimization} comes from {@link #modelInfo}'s parse
     * rather than from the presence of {@code o} lines, so those two cases stay distinguishable.
     */
    private static String bestObjective(String output, boolean optimization) {
        if (!optimization) {
            return "";
        }
        return output.lines()
                .filter(line -> line.startsWith("o "))
                .reduce((earlier, later) -> later)
                .map(line -> line.substring("o ".length()))
                .orElse("-");
    }

    /**
     * Picks {@code prefix}'s own {@code c} line out of a captured child transcript, stripped of the
     * prefix itself -- unlike {@link #statsLine}, which keeps its {@code "c stats: "} prefix since
     * it's displayed as-is in the table's own labeled Statistics column. Used for {@link
     * Xcsp3ProblemRunner#solve}'s {@code c search-space-before:}, {@code c search-space-at-root:}
     * and {@code c search-space-remaining:} lines, each destined for its own already-labeled table
     * column (see {@code docs/adr/0033-search-space-metrics-that-mean-something.md}).
     */
    private static String cLine(String output, String prefix) {
        return output.lines()
                .filter(line -> line.startsWith(prefix))
                .findFirst()
                .map(line -> line.substring(prefix.length()))
                .orElse("(no search-space)");
    }

    /** {@code instance}'s path below the instance directory, without the extension, so nested series stay distinct. */
    private static String instanceName(Path instance) {
        String name = instance.toString().replace(instance.getFileSystem().getSeparator(), "/");
        if (name.endsWith(".xml.lzma")) return name.substring(0, name.length() - ".xml.lzma".length());
        if (name.endsWith(".xml")) return name.substring(0, name.length() - ".xml".length());
        return name;
    }
}
