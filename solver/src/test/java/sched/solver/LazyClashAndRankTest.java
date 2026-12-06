package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import sched.domain.CourseId;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/**
 * La matriz de cruces perezosa y los rangos por posición ({@link Problem#idOrdered()}) no cambian el
 * resultado: se comparan con la búsqueda general y con el oráculo {@link BacktrackingSolver}.
 */
class LazyClashAndRankTest {

    /** Grupos aleatorios: {@code courses} cursos de {@code perCourse} grupos cada uno, ids ordenables por texto. */
    private static List<Section> randomSections(Random random, int courses, int perCourse) {
        List<Section> sections = new ArrayList<>();
        for (int c = 0; c < courses; c++) {
            for (int g = 0; g < perCourse; g++) {
                List<TimeSlot> slots = new ArrayList<>();
                for (int k = 1 + random.nextInt(3); k > 0; k--) {
                    int start = 360 + 30 * random.nextInt(24);
                    slots.add(TimeSlot.of(Weekday.values()[random.nextInt(5)], start, start + 60 + 30 * random.nextInt(3))
                            .orElseThrow());
                }
                sections.add(new Section(new SectionId("C%02d-G%03d".formatted(c, g)), new CourseId("C" + c), slots, 30));
            }
        }
        return sections;
    }

    private static List<CourseId> courses(int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(c -> new CourseId("C" + c)).toList();
    }

    /** Orden que entrega Catalog.openSectionsOf: por curso y luego por id. */
    private static List<Section> inCatalogOrder(List<Section> sections, int courses) {
        List<Section> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.<Section>comparingInt(s -> Integer.parseInt(s.course().value().substring(1)))
                .thenComparing(Section::id));
        return sorted;
    }

    @Test
    void idOrderedGivesExactlyTheSameResultAsTheGeneralPath() {
        Random random = new Random(7);
        for (int round = 0; round < 150; round++) {
            int courseCount = 2 + random.nextInt(4);
            // Más de 16 grupos por curso para recorrer la ordenación por clave long, y pocos para la de inserción.
            int perCourse = round % 2 == 0 ? 4 + random.nextInt(10) : 17 + random.nextInt(40);
            List<Section> sections = inCatalogOrder(randomSections(random, courseCount, perCourse), courseCount);
            // Costos con muchos empates para ejercitar el desempate por id.
            int salt = random.nextInt(1000);
            SectionCost cost = round % 5 == 0
                    ? SectionCost.ZERO
                    : s -> Math.floorMod(s.id().value().hashCode() + salt, 4);
            int max = 1 + random.nextInt(8);
            List<CourseId> courses = courses(courseCount);
            ForwardCheckingSolver solver = new ForwardCheckingSolver();
            SearchResult general = solver.search(new Problem(courses, sections, max, cost, null, false));
            SearchResult ordered = solver.search(new Problem(courses, sections, max, cost, null, true));
            assertEquals(general.results(), ordered.results(), "ronda " + round);
            assertEquals(general.complete(), ordered.complete());
            assertEquals(general.nodes(), ordered.nodes(), "mismo árbol de búsqueda, ronda " + round);
        }
    }

    @Test
    void aBrokenIdOrderedPromiseFallsBackToTheGeneralRanks() {
        Random random = new Random(5);
        for (int round = 0; round < 60; round++) {
            int courseCount = 2 + random.nextInt(3);
            List<Section> sections = randomSections(random, courseCount, round % 2 == 0 ? 6 : 30);
            java.util.Collections.shuffle(sections, random); // desordenados a propósito
            SectionCost cost = s -> Math.floorMod(s.id().value().hashCode(), 3);
            ForwardCheckingSolver solver = new ForwardCheckingSolver();
            ForwardCheckingSolver.Stats stats = new ForwardCheckingSolver.Stats();
            SearchResult promised = solver.search(new Problem(courses(courseCount), sections, 5, cost, null, true), stats);
            SearchResult general = solver.search(new Problem(courses(courseCount), sections, 5, cost, null, false));
            assertEquals(general.results(), promised.results(), "ronda " + round);
            assertEquals(1, stats.idOrderFallbacks);
        }
        // Con la promesa cierta no hay respaldo.
        List<Section> ordered = inCatalogOrder(randomSections(random, 3, 5), 3);
        ForwardCheckingSolver.Stats stats = new ForwardCheckingSolver.Stats();
        new ForwardCheckingSolver().search(new Problem(courses(3), ordered, 5, SectionCost.ZERO, null, true), stats);
        assertEquals(0, stats.idOrderFallbacks);
    }

    @Test
    void agreesWithTheReferenceSolverOnRandomProblems() {
        Random random = new Random(11);
        for (int round = 0; round < 150; round++) {
            int courseCount = 1 + random.nextInt(4);
            List<Section> sections = inCatalogOrder(randomSections(random, courseCount, 2 + random.nextInt(6)), courseCount);
            int salt = random.nextInt(1000);
            SectionCost cost = s -> Math.floorMod(s.id().value().hashCode() + salt, 5);
            Problem problem = new Problem(courses(courseCount), sections, 1_000_000, cost, null, true);
            List<Scored> fast = new ForwardCheckingSolver().search(problem).results();
            List<Scored> reference = new BacktrackingSolver().search(problem).results();
            assertEquals(describe(reference), describe(fast), "ronda " + round);
        }
    }

    private static List<String> describe(List<Scored> scored) {
        return scored.stream()
                .map(s -> s.cost() + " " + s.schedule().sections().stream().map(x -> x.id().value()).toList())
                .toList();
    }

    @Test
    void conflictRowsAreBuiltOnlyForTheGroupsThatAreTried() {
        Random random = new Random(3);
        int courseCount = 4;
        List<Section> sections = inCatalogOrder(randomSections(random, courseCount, 100), courseCount);
        ForwardCheckingSolver.Stats stats = new ForwardCheckingSolver.Stats();
        SearchResult result = new ForwardCheckingSolver()
                .search(new Problem(courses(courseCount), sections, 3, SectionCost.ZERO, null, true), stats);
        assertTrue(!result.results().isEmpty());
        assertEquals(400, sections.size());
        // Antes se llenaba la matriz de 400 x 400; ahora una fila por grupo probado, y la búsqueda prueba muy pocos.
        assertTrue(stats.conflictRows > 0);
        assertTrue(stats.conflictRows <= stats.nodes + courseCount, "filas " + stats.conflictRows + ", nodos " + stats.nodes);
        assertTrue(stats.conflictRows < 40);
    }
}
