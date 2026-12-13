package sched.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Protege la arquitectura hexagonal (ADR 0001): las dependencias van hacia adentro. Importa las
 * clases compiladas de todos los módulos ({@code sched.classes.dirs}, ver el pom) y comprueba las
 * reglas de dependencia entre paquetes.
 *
 * <pre>
 *   domain  <-  solver  <-  application  <-  adapters  <-  server
 *                                  proto (conversiones y contratos gRPC/protobuf)
 * </pre>
 */
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        String property = System.getProperty("sched.classes.dirs");
        if (property == null || property.isBlank()) {
            throw new IllegalStateException("falta sched.classes.dirs: corra las pruebas con Maven (./mvnw verify)");
        }
        List<Path> dirs = Arrays.stream(property.split(",")).map(Path::of).map(Path::normalize).toList();
        for (Path dir : dirs) {
            if (!Files.isDirectory(dir)) {
                throw new IllegalStateException(dir + " no existe: compile todos los módulos antes "
                        + "(./mvnw verify desde la raíz, o -pl quality -am sin saltar simulation y benchmarks)");
            }
        }
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPaths(dirs);
        if (classes.size() < 100) {
            throw new IllegalStateException("se importaron muy pocas clases (" + classes.size() + "): revise sched.classes.dirs");
        }
    }

    @Test
    void domainDependsOnNothingOutsideJava() {
        ArchRule rule = classes().that().resideInAPackage("sched.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("sched.domain..", "java..");
        rule.check(classes);
    }

    @Test
    void solverDependsOnlyOnDomain() {
        ArchRule rule = classes().that().resideInAPackage("sched.solver..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage("sched.solver..", "sched.domain..", "java..");
        rule.check(classes);
    }

    @Test
    void applicationDoesNotKnowAdaptersFrameworksOrTransports() {
        ArchRule rule = noClasses().that().resideInAPackage("sched.application..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "sched.adapters..", "sched.server..", "sched.simulation..", "sched.proto..",
                        "org.springframework..",
                        "io.grpc..", "com.google.protobuf..",
                        "io.nats..",
                        "tools.jackson..", "com.fasterxml.jackson..",
                        "io.micrometer..");
        rule.check(classes);
    }

    @Test
    void applicationOnlyUsesDomainSolverAndLogging() {
        ArchRule rule = classes().that().resideInAPackage("sched.application..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "sched.application..", "sched.domain..", "sched.solver..", "java..", "org.slf4j..");
        rule.check(classes);
    }

    @Test
    void adaptersDoNotDependOnEachOther() {
        slices().assignedFrom(adapters()).should().notDependOnEachOther().check(classes);
    }

    /** Protege la regla anterior de quedarse vacía: los cinco adaptadores de hoy se descubren como rebanadas. */
    @Test
    void adaptersAreDiscoveredAutomatically() {
        Set<String> packages = adapterPackages();
        Set<String> found = new HashSet<>();
        for (String pkg : packages) {
            found.add(adapterOf(pkg, packages));
        }
        org.junit.jupiter.api.Assertions.assertTrue(
                found.containsAll(Set.of("http", "grpc.catalog", "grpc.events", "nats", "inmemory")), found.toString());
    }

    @Test
    void nothingDependsOnServerOrSimulation() {
        ArchRule rule = noClasses().that().resideOutsideOfPackages("sched.server..", "sched.simulation..")
                .should().dependOnClassesThat().resideInAnyPackage("sched.server..", "sched.simulation..");
        rule.check(classes);
    }

    /** El SDK es un hexágono propio (ADR 0007): del motor solo conoce el contrato generado de proto/. */
    @Test
    void sdkOnlyDependsOnTheGeneratedContract() {
        ArchRule rule = classes().that().resideInAPackage("sched.sdk..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "sched.sdk..", "sched.proto.institution..", "java..", "io.grpc..", "com.google.protobuf..",
                        "org.slf4j..", "org.postgresql..", "io.prometheus..", "com.sun.net.httpserver..");
        rule.check(classes);
    }

    @Test
    void sdkCoreDoesNotKnowTransportsOrDatabases() {
        ArchRule rule = noClasses().that().resideInAnyPackage("sched.sdk.dominio..", "sched.sdk.aplicacion..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "sched.sdk.adaptadores..", "sched.proto..", "io.grpc..", "com.google.protobuf..",
                        "java.sql..", "org.postgresql..", "io.prometheus..", "com.sun.net.httpserver..");
        rule.check(classes);
    }

    /** {@code sched.sdk} (Configuracion y Main) es la raíz de composición: lo demás del SDK no la conoce. */
    @Test
    void sdkRootPackageIsTheCompositionRoot() {
        ArchRule rule = noClasses().that().resideInAnyPackage(
                        "sched.sdk.dominio..", "sched.sdk.aplicacion..", "sched.sdk.adaptadores..")
                .should().dependOnClassesThat().resideInAPackage("sched.sdk");
        rule.check(classes);
    }

    @Test
    void sdkDomainIsPure() {
        ArchRule rule = classes().that().resideInAPackage("sched.sdk.dominio..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("sched.sdk.dominio..", "java..");
        rule.check(classes);
    }

    @Test
    void nothingDependsOnBenchmarks() {
        ArchRule rule = noClasses().that().resideOutsideOfPackage("sched.benchmarks..")
                .should().dependOnClassesThat().resideInAPackage("sched.benchmarks..");
        rule.check(classes);
    }

    @Test
    void topLevelPackagesHaveNoCycles() {
        slices().matching("sched.(*)..").should().beFreeOfCycles().check(classes);
    }

    private static final String ADAPTERS_BASE = "sched.adapters.";

    /** Paquetes bajo {@code sched.adapters} que tienen clases propias. */
    private static Set<String> adapterPackages() {
        Set<String> packages = new HashSet<>();
        for (JavaClass javaClass : classes) {
            if (javaClass.getPackageName().startsWith(ADAPTERS_BASE)) {
                packages.add(javaClass.getPackageName());
            }
        }
        return packages;
    }

    /**
     * El adaptador de un paquete: el ancestro más corto (o el propio paquete) bajo {@code sched.adapters} que tiene
     * clases, sin ese prefijo ({@code http} incluye {@code http.auth}; {@code grpc.catalog} y {@code grpc.events} son
     * dos). {@code null} si el paquete no es de un adaptador.
     */
    private static String adapterOf(String pkg, Set<String> packagesWithClasses) {
        if (!pkg.startsWith(ADAPTERS_BASE)) {
            return null;
        }
        String[] parts = pkg.split("\\.");
        StringBuilder candidate = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            candidate.append('.').append(parts[i]);
            if (packagesWithClasses.contains(candidate.toString())) {
                return candidate.substring(ADAPTERS_BASE.length());
            }
        }
        return null;
    }

    /** Cada adaptador es una rebanada; se calculan de las clases importadas, así uno nuevo entra sin tocar esta prueba. */
    private static SliceAssignment adapters() {
        Set<String> packages = adapterPackages();
        return new SliceAssignment() {
            @Override
            public SliceIdentifier getIdentifierOf(JavaClass javaClass) {
                String adapter = adapterOf(javaClass.getPackageName(), packages);
                return adapter == null ? SliceIdentifier.ignore() : SliceIdentifier.of(adapter);
            }

            @Override
            public String getDescription() {
                return "adaptadores (sched.adapters.*)";
            }
        };
    }
}
