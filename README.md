# CSP — Constraint Satisfaction Problem Solver

[![Maven Central](https://img.shields.io/maven-central/v/io.github.rcrida/jcsp)](https://central.sonatype.com/artifact/io.github.rcrida/jcsp)

A Java library implementing classic AI algorithms for solving Constraint Satisfaction Problems (CSPs).

## 🧠 Why `jcsp`?

Traditional Java constraint satisfaction problem (CSP) solvers were designed over two decades ago. While powerful for single-threaded tasks, they rely heavily on **global mutable state**, **in-place arrays**, and **imperative trailing stacks**. This legacy architecture makes multi-threading dangerous, cloud integration clunky, and debugging a nightmare.

`jcsp` is built from scratch for **Modern Java (21+)**, reimagining constraint solving through a pure functional and immutable lens.

### 🚀 Key Architectural Advantages

* **Immutable Core Objects:** Variables, domains, solver assignments, and constraint objects are deeply immutable — safe to share across threads. Each `getSolutions()` stream must be consumed sequentially; for concurrent search, create independent solver instances per thread or use the built-in parallel local search restarts.
* **Parallel Local Search:** All local search restart attempts run concurrently via parallel streams, so increasing `maxAttempts` automatically exploits multiple CPU cores. Independent subproblems are also solved concurrently during both systematic and local search.
* **Lazy Streaming API:** `jcsp` exposes solutions as a native, lazy `Stream<Assignment>` rather than callbacks or blocking calls. Map, filter, limit, and collect solutions incrementally using standard Java Stream pipelines.
* **Isolated State Architecture:** Traditional solvers anchor their search to a single, mutable global state. In `jcsp`, the search engine passes lightweight, isolated state objects down the execution path, making search logic predictable and easy to test.
* **100% Instruction and Branch Coverage:** Every production code path is executed and every branch is covered by the test suite — enforced as a build gate by JaCoCo.

### 🛠️ The Architecture at a Glance

| Feature | Traditional Java Solvers | `jcsp` Solver |
| :--- | :--- | :--- |
| **State Model** | Stateful & Mutable (Trailing) | **Deeply Immutable Value Objects** |
| **Concurrency** | Dangerous / Requires Wrappers | **Immutable Core; Parallel Local Search Restarts** |
| **API Paradigm** | Imperative / Event Observers | **Functional / Lazy Streams** |
| **Java Baseline** | Legacy Compatibility (JDK 8/11) | **Modern Java Baseline (JDK 21+)** |
| **Best For** | Heavy, Monolithic CPU Grinds | **Cloud Microservices, Streaming APIs, Parallel Search** |

## Features

- **Complete search**: dom/wdeg ordering with Luby restarts, phase saving and restart nogoods, plus tree solving, cutset conditioning, tree decomposition and independent-subproblem decomposition.
- **Optimization**: branch-and-bound with a propagated objective cut, an LP relaxation for `LinearObjective`s, and opt-in large neighbourhood search. A drained solution stream is a proof of optimality.
- **Propagation**: a combined fixpoint over AC3 and dedicated propagators, including AllDiff and GCC GAC, table GAC, cumulative, disjunctive edge-finding, linear and subset-sum, circuit, regular and lex.
- **A wide constraint catalog**: unary, binary and n-ary constraints, reification, real-valued (`IntervalDomain`) and set (`SetIntervalDomain`) variables.
- **Local search**: min-conflicts and tabu raced in parallel, WalkSAT, and large neighbourhood search.
- **XCSP3**: `Xcsp3Parser` reads competition instances directly, and `Xcsp3ProblemRunner` runs one as the competition does.
- **Honest answers**: `getSolution()` returning `Optional.empty()` means *proved unsatisfiable*; every early stop (limit, cancellation) throws instead.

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
