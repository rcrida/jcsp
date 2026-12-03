# jcsp — constraint solving for modern Java

[![Maven Central](https://img.shields.io/maven-central/v/io.github.rcrida/jcsp)](https://central.sonatype.com/artifact/io.github.rcrida/jcsp)

jcsp is a constraint programming solver for Java 21+. Describe a problem as variables, domains
and constraints; get back a lazy `Stream` of solutions, or the optimum of an objective.

## Why jcsp

- **Values, not mutable state.** Variables, domains, constraints and assignments are immutable,
  so a solve's state can be shared, inspected and tested without trailing or undo. jcsp trades
  some raw speed for that.
- **Answers you can trust.** `getSolution()` returning `Optional.empty()` is a proof that no
  solution exists; running out of time or being cancelled throws instead. A drained optimization
  stream is a proof of optimality.
- **Real-world inputs.** It reads XCSP3 competition instances directly, and every solution its
  corpus runner finds is checked by the XCSP3 project's own `SolutionChecker`.
- **Streams and parallelism.** Solutions arrive as a `Stream<Assignment>`, independent
  subproblems are solved concurrently, and local-search restarts run in parallel.
- **Decisions on the record.** 100% instruction and branch coverage is a build gate, and
  [79 architecture decision records](docs/adr/README.md) explain why the solver works the way it
  does, including what was measured and rejected.

## Features

- **Complete search**: dom/wdeg ordering with Luby restarts, phase saving and restart nogoods, plus tree solving, cutset conditioning, tree decomposition and independent-subproblem decomposition.
- **Optimization**: branch-and-bound with a propagated objective cut, an LP relaxation for `LinearObjective`s, and opt-in large neighbourhood search. A drained solution stream is a proof of optimality.
- **Propagation**: a combined fixpoint over AC3 and dedicated propagators, including AllDiff and GCC GAC, table GAC, cumulative, disjunctive edge-finding, linear and subset-sum, circuit, regular and lex.
- **A wide constraint catalog**: unary, binary and n-ary constraints, reification, real-valued (`IntervalDomain`) and set (`SetIntervalDomain`) variables.
- **Local search**: min-conflicts and tabu raced in parallel, WalkSAT, and large neighbourhood search.
- **XCSP3**: `Xcsp3Parser` reads competition instances directly, and `Xcsp3ProblemRunner` runs one as the competition does.

## Quick start

```java
ConstraintSatisfactionProblemBuilder builder = ConstraintSatisfactionProblem.builder();
Variable<Integer> v1 = builder.createVariable("v1", IntRangeDomain.of(1, 3));
Variable<Integer> v2 = builder.createVariable("v2", IntRangeDomain.of(1, 3));
Variable<Integer> v3 = builder.createVariable("v3", IntRangeDomain.of(1, 3));

ConstraintSatisfactionProblem csp = builder
    .allDiffConstraint(Set.of(v1, v2, v3))
    .build();

Solver.Factory.INSTANCE.createSolver(csp).getSolutions().forEach(System.out::println);
```

## Documentation

- **[Using jcsp](docs/guide.md)** — optimization, real-valued and set variables, XCSP3 parsing, solver configuration, local search, and every constraint builder method.
- **[How jcsp works](docs/how-it-works.md)** — each capability in detail, and the solver chains `Solver.Factory` builds.
- **[Upgrading](docs/upgrading.md)** — what changes for a caller in each release.
- **[Architecture decisions](docs/adr/README.md)** — why the design is the way it is, including what was tried and rejected.
- **[Benchmarks](docs/benchmarks.md)** — each release's results on a set of 2022–2025 XCSP3 competition instances.

## Installation

```xml
<dependency>
    <groupId>io.github.rcrida</groupId>
    <artifactId>jcsp</artifactId>
    <version>6.0.0</version>
</dependency>
```

Upgrading from 5.x? 6.0.0 moves many types between packages; [docs/upgrading.md](docs/upgrading.md) has the table.

jcsp pulls in [ojAlgo](https://www.ojalgo.org/) (MIT-licensed) as a transitive compile-scope dependency, used for the LP relaxation behind `LinearObjective`-driven optimization, and [xcsp3-tools](https://github.com/xcsp3team/XCSP3-Java-Tools) (MIT-licensed) as a transitive compile-scope dependency, used for `Xcsp3Parser`.

## Building

Requires JDK 21+ and Maven 3.x.

```bash
mvn test          # run all tests
mvn verify        # run tests + generate coverage report (target/site/jacoco/index.html)
```

100% instruction and branch coverage is enforced.

End-to-end integration tests (classic CSP problems and real-world scheduling examples) live in `io.github.rcrida.jcsp.solver.examples`.

Each release's results on a 73-instance benchmark set from the 2022–2025 XCSP3 competitions, split into tiers and into a measured and a held-out half, are recorded in [docs/benchmarks.md](docs/benchmarks.md), with how to rerun them.
