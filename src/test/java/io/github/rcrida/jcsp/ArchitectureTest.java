package io.github.rcrida.jcsp;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * The package layering, checked against the compiled main classes. Layers, bottom to top:
 * {@code variables}; {@code assignments} (values) and {@code control} (cancellation, limits,
 * statistics); {@code domains}; {@code constraints}; the root package; {@code consistency};
 * {@code search} (search state and listeners); {@code solver}; {@code parser}. Each may depend only
 * on layers below it.
 */
class ArchitectureTest {
    private static final String ROOT = "io.github.rcrida.jcsp";

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
    }

    @Test
    void topLevelPackagesAreFreeOfCycles() {
        check(slices().matching(ROOT + ".(*)..").should().beFreeOfCycles());
    }

    /**
     * The top-level {@code solver} package is left out: it holds the API and {@code Solver.Factory},
     * which builds every solver, so it and its subpackages necessarily depend on each other.
     */
    @Test
    void solverSubpackagesAreFreeOfCycles() {
        check(slices().matching(ROOT + ".solver.(*)..").should().beFreeOfCycles());
    }

    @Test
    void packagesDependOnlyOnLayersBelowThem() {
        check(layeredArchitecture()
                .consideringOnlyDependenciesInLayers()
                .layer("Variables").definedBy(ROOT + ".variables..")
                .layer("Assignments").definedBy(ROOT + ".assignments..")
                .layer("Control").definedBy(ROOT + ".control..")
                .layer("Domains").definedBy(ROOT + ".domains..")
                .layer("Constraints").definedBy(ROOT + ".constraints..")
                .layer("Root").definedBy(ROOT)
                .layer("Consistency").definedBy(ROOT + ".consistency..")
                .layer("Search").definedBy(ROOT + ".search..")
                .layer("Solver").definedBy(ROOT + ".solver..")
                .layer("Parser").definedBy(ROOT + ".parser..")
                .whereLayer("Parser").mayNotBeAccessedByAnyLayer()
                .whereLayer("Solver").mayOnlyBeAccessedByLayers("Parser")
                .whereLayer("Search").mayOnlyBeAccessedByLayers("Solver", "Parser")
                .whereLayer("Consistency").mayOnlyBeAccessedByLayers("Search", "Solver", "Parser")
                .whereLayer("Root").mayOnlyBeAccessedByLayers("Consistency", "Search", "Solver", "Parser")
                .whereLayer("Constraints").mayOnlyBeAccessedByLayers(
                        "Root", "Consistency", "Search", "Solver", "Parser")
                .whereLayer("Domains").mayOnlyBeAccessedByLayers(
                        "Constraints", "Root", "Consistency", "Search", "Solver", "Parser")
                .whereLayer("Control").mayOnlyBeAccessedByLayers(
                        "Domains", "Constraints", "Root", "Consistency", "Search", "Solver", "Parser")
                .whereLayer("Assignments").mayOnlyBeAccessedByLayers(
                        "Domains", "Constraints", "Root", "Consistency", "Search", "Solver", "Parser")
                .whereLayer("Variables").mayOnlyBeAccessedByLayers(
                        "Assignments", "Domains", "Constraints", "Root", "Consistency", "Search", "Solver", "Parser"));
    }

    @Test
    void ojAlgoIsConfinedToTheLpRelaxation() {
        check(noClasses().that().resideOutsideOfPackage(ROOT + ".solver.optimization.lp..")
                .should().dependOnClassesThat().resideInAPackage("org.ojalgo.."));
    }

    /**
     * A constraint belongs to a problem, which is immutable and may be solved by several threads at
     * once, so it holds nothing it changes after construction: what it derives is computed when it is
     * built, and what a propagation learns is kept in an {@link
     * io.github.rcrida.jcsp.constraints.IncrementalPropagatable} state, beside the domains. The
     * {@code constraints} package's {@code lombok.config} makes every field final unless marked
     * {@code @NonFinal}; this also rules out holders that are final but changeable.
     * <p>
     * Lombok's {@code $hashCodeCache} is exempt: an idempotent write of a value equality already fixes.
     */
    @Test
    void constraintsHoldNoMutableState() {
        check(fields().that().areDeclaredInClassesThat().areAssignableTo(ROOT + ".constraints.Constraint")
                .and().doNotHaveName("$hashCodeCache")
                .should().beFinal()
                .andShould().notHaveModifier(JavaModifier.VOLATILE)
                .andShould().notHaveRawType(resideInAPackage("java.util.concurrent.atomic"))
                .andShould().notHaveRawType(assignableTo(java.util.concurrent.ConcurrentMap.class))
                .because("a constraint is shared by every problem derived from it, and by concurrent solves"));
    }

    /**
     * A constraint that {@linkplain io.github.rcrida.jcsp.constraints.BinaryDecomposable#propagatesItsDecomposition
     * propagates its own decomposition} gives AC3 no arcs, so unless the fixpoint's catalog runs its
     * propagator, nothing propagates it at all.
     */
    @Test
    void aConstraintThatDropsItsArcsIsInThePropagatorCatalog() throws ClassNotFoundException {
        List<Class<?>> registered = new ArrayList<>();
        for (var propagator : io.github.rcrida.jcsp.solver.propagation.FixpointPropagation.PROPAGATORS) {
            if (propagator instanceof io.github.rcrida.jcsp.consistency.fixpoint.FixpointConsistency<?> fixpoint) {
                registered.add(fixpoint.getConstraintType());
            }
        }
        List<String> missing = new ArrayList<>();
        for (JavaClass type : classes) {
            if (type.isInterface() || type.getModifiers().contains(JavaModifier.ABSTRACT)) continue;
            if (type.getAllMethods().stream().noneMatch(method -> method.getName().equals("propagatesItsDecomposition")
                    && !method.getOwner().isInterface())) continue;
            Class<?> reflected = Class.forName(type.getName());
            if (registered.stream().noneMatch(constraintType -> constraintType.isAssignableFrom(reflected))) {
                missing.add(type.getSimpleName());
            }
        }
        assertThat(missing).isEmpty();
    }

    private static void check(ArchRule rule) {
        rule.check(classes);
    }
}
