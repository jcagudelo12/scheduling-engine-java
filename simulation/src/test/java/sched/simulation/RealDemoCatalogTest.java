package sched.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sched.domain.Course;
import sched.simulation.experiment.RealDemoCatalog;

class RealDemoCatalogTest {

    /** Los tests de Maven corren dentro de simulation/; la raíz del repositorio está un nivel arriba. */
    private static final Path PLANS = Path.of("..", RealDemoCatalog.DEFAULT_PLANS);

    @TempDir
    Path dir;

    @Test
    void loadsTheRealPlansWithValidCreditsGroupsAndIds() throws Exception {
        Path out = dir.resolve("sub/real.json");
        String summary = RealDemoCatalog.write(out, 42, PLANS);
        Scenario scenario = Scenario.load(out);

        assertTrue(summary.contains("materias reales"));
        assertTrue(scenario.courses().size() > 300, "hay cientos de materias reales: " + scenario.courses().size());
        assertTrue(scenario.courses().stream().allMatch(c -> c.credits() > 0 && c.credits() <= 12));
        assertEquals(scenario.courses().size(), scenario.courses().stream().map(Course::id).distinct().count());
        Pattern lab = Pattern.compile("[A-Z0-9-]{1,20}");   // lo que acepta el laboratorio al firmar tokens
        assertTrue(scenario.courses().stream().allMatch(c -> lab.matcher(c.id().value()).matches()));

        Set<String> courseIds = scenario.courses().stream().map(c -> c.id().value()).collect(Collectors.toSet());
        Set<String> withGroups = new HashSet<>();
        Set<String> sectionIds = new HashSet<>();
        for (var seats : scenario.sections()) {
            var s = seats.section();
            assertTrue(courseIds.contains(s.course().value()));
            assertTrue(sectionIds.add(s.id().value()), "id de grupo repetido " + s.id());
            assertFalse(s.slots().isEmpty());
            assertTrue(s.capacity() > 0 && seats.available() >= 0 && seats.available() <= s.capacity());
            assertTrue(Set.of("mañana", "tarde", "noche").contains(s.shift()));
            assertFalse(s.campus().isBlank());
            withGroups.add(s.course().value());
        }
        assertEquals(courseIds, withGroups, "todo curso tiene al menos un grupo");
        assertEquals(RealDemoCatalog.STUDENTS, scenario.students().size());
        assertEquals(20, scenario.rules().maxCredits());
        for (var student : scenario.students()) {
            assertTrue(courseIds.containsAll(student.eligibleCourses().stream().map(c -> c.value()).toList()));
            int credits = student.eligibleCourses().stream().mapToInt(id -> scenario.courses().stream()
                    .filter(c -> c.id().equals(id)).findFirst().orElseThrow().credits()).sum();
            assertTrue(credits <= 20);
        }
    }

    @Test
    void usesRealItmSubjectNamesAndCredits() throws Exception {
        Path out = dir.resolve("real.json");
        RealDemoCatalog.write(out, 42, PLANS);
        String json = Files.readString(out);

        // Nombre del PDF sin marcas ("Álgebra Lineal p" -> "Álgebra Lineal") e id legible en mayúsculas.
        assertTrue(json.contains("\"id\" : \"ALGEBRA-LINEAL\""), "id legible");
        assertTrue(json.contains("\"name\" : \"Álgebra Lineal\""), "nombre real sin marcas del PDF");
        assertFalse(json.contains("(33)"), "sin las marcas de tipo del PDF");
    }

    @Test
    void sameSeedGivesTheSameFileAndAnotherSeedDiffers() throws Exception {
        RealDemoCatalog.write(dir.resolve("a.json"), 1, PLANS);
        RealDemoCatalog.write(dir.resolve("b.json"), 1, PLANS);
        RealDemoCatalog.write(dir.resolve("c.json"), 2, PLANS);

        assertEquals(Files.readString(dir.resolve("a.json")), Files.readString(dir.resolve("b.json")));
        assertFalse(Files.readString(dir.resolve("a.json")).equals(Files.readString(dir.resolve("c.json"))));
        // La oferta de materias no depende de la semilla: solo los grupos y los estudiantes.
        assertEquals(Scenario.load(dir.resolve("a.json")).courses(), Scenario.load(dir.resolve("c.json")).courses());
    }

    @Test
    void theExampleStudentsHaveCombinationsToShow() throws Exception {
        Path out = dir.resolve("real.json");
        RealDemoCatalog.write(out, 42, PLANS);

        var results = Simulation.run(Scenario.load(out));
        assertEquals(RealDemoCatalog.STUDENTS, results.size());
        assertTrue(results.values().stream().filter(r -> r.combinations() > 0).count() >= RealDemoCatalog.STUDENTS / 2);
    }

    @Test
    void aMissingPlansFileIsAClearError() {
        IOException e = assertThrows(IOException.class, () -> RealDemoCatalog.write(dir.resolve("x.json"), 1, dir.resolve("no.json")));
        assertTrue(e.getMessage().contains("sintetico"));
    }
}
