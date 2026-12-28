package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import org.junit.jupiter.api.Test;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/**
 * Tope de minutos de clase por día ({@link Problem#maxDayMinutes()}): casos a mano y, sobre problemas aleatorios,
 * {@link ForwardCheckingSolver} (con y sin criterios, por tanto también {@code RankedSearch}) debe dar lo mismo
 * que la enumeración exhaustiva de {@link BacktrackingSolver}.
 */
class DailyLimitTest {

    private static TimeSlot slot(Weekday day, int fromHour, int toHour) {
        return TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow();
    }

    private static Section section(String id, String course, TimeSlot... slots) {
        return new Section(new SectionId(id), new CourseId(course), List.of(slots), 10);
    }

    private static List<List<String>> ids(SearchResult found) {
        return found.results().stream()
                .map(s -> s.schedule().sections().stream().map(x -> x.id().value()).toList()).toList();
    }

    @Test
    void theSumOfClassesOfTheDayCannotExceedTheMaximum() {
        List<Section> sections = List.of(
                section("A1", "X", slot(Weekday.MONDAY, 8, 10)),
                section("A2", "X", slot(Weekday.TUESDAY, 8, 10)),
                section("B1", "Y", slot(Weekday.MONDAY, 10, 12)),
                section("B2", "Y", slot(Weekday.WEDNESDAY, 10, 12)));
        List<CourseId> courses = List.of(new CourseId("X"), new CourseId("Y"));
        for (Solver solver : List.of(new ForwardCheckingSolver(), new BacktrackingSolver())) {
            // Sin tope: las cuatro combinaciones. Con 3 horas por día, no pueden coincidir A1 y B1 (4 h el lunes).
            Problem free = new Problem(courses, sections, 10, SectionCost.ZERO, null, false, null, 0);
            Problem limited = new Problem(courses, sections, 10, SectionCost.ZERO, null, false, null, 180);
            assertEquals(4, solver.search(free).results().size());
            assertEquals(List.of(List.of("A1", "B2"), List.of("A2", "B1"), List.of("A2", "B2")),
                    ids(solver.search(limited)));
        }
    }

    @Test
    void aSectionThatAloneExceedsTheMaximumLeavesItsCourseWithoutOptions() {
        List<Section> sections = List.of(
                section("A1", "X", slot(Weekday.MONDAY, 8, 12)),
                section("B1", "Y", slot(Weekday.TUESDAY, 8, 9)));
        Problem p = new Problem(List.of(new CourseId("X"), new CourseId("Y")), sections, 5, SectionCost.ZERO, null,
                false, null, 180);
        for (Solver solver : List.of(new ForwardCheckingSolver(), new BacktrackingSolver())) {
            SearchResult found = solver.search(p);
            assertTrue(found.results().isEmpty());
            assertTrue(found.complete());
        }
    }

    @Test
    void forwardCheckingCutsBranchesThatCannotFitAnyMore() {
        // Elegir A1 (3 h el lunes) deja a Y sin ningún grupo que quepa el lunes; el cierre lo detecta sin bajar.
        List<Section> sections = List.of(
                section("A1", "X", slot(Weekday.MONDAY, 8, 11)),
                section("B1", "Y", slot(Weekday.MONDAY, 12, 14)));
        Problem p = new Problem(List.of(new CourseId("X"), new CourseId("Y")), sections, 5, SectionCost.ZERO, null,
                false, null, 240);
        assertTrue(new ForwardCheckingSolver().search(p).results().isEmpty());
    }

    @Test
    void negativeMaximumIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new Problem(List.of(), List.of(), 1, SectionCost.ZERO, null, false, null, -1));
    }

    // ---- Propiedades ----

    private record Case(Problem problem) {
    }

    @Provide
    Arbitrary<Case> cases() {
        return Combinators.combine(
                        Arbitraries.integers().between(1, 5).flatMap(DailyLimitTest::courses),
                        Arbitraries.integers(),
                        Arbitraries.integers().between(1, 8),
                        Arbitraries.integers().between(1, 8),
                        Arbitraries.of(Criterion.values()).list().uniqueElements().ofMaxSize(4),
                        Arbitraries.of(true, false))
                .as((sections, seed, k, hours, order, idOrdered) -> {
                    List<CourseId> courses = sections.stream().map(Section::course).distinct().toList();
                    SectionCost avoid = s -> Math.floorMod(s.id().value().hashCode() ^ seed, 4);
                    Ranking ranking = order.isEmpty()
                            ? null
                            : new Ranking(null, order, avoid, s -> Math.floorMod(s.id().value().hashCode() + seed, 6));
                    SectionCost cost = ranking == null && seed % 2 == 0 ? avoid : SectionCost.ZERO;
                    return new Case(new Problem(courses, sections, k, cost, null, idOrdered, ranking, hours * 60));
                });
    }

    private static Arbitrary<List<Section>> courses(int courseCount) {
        List<Arbitrary<List<Section>>> perCourse = new ArrayList<>();
        for (int c = 0; c < courseCount; c++) {
            perCourse.add(sectionsOf(c));
        }
        return Combinators.combine(perCourse).as(lists -> lists.stream().flatMap(List::stream).toList());
    }

    private static Arbitrary<List<Section>> sectionsOf(int course) {
        return Arbitraries.integers().between(1, 6).flatMap(n -> {
            List<Arbitrary<Section>> sections = new ArrayList<>();
            for (int g = 0; g < n; g++) {
                String id = "C" + course + "-G" + String.format("%02d", g);
                sections.add(slots().map(s -> new Section(new SectionId(id), new CourseId("C" + course), s, 30)));
            }
            return Combinators.combine(sections).as(l -> l);
        });
    }

    private static Arbitrary<List<TimeSlot>> slots() {
        Arbitrary<TimeSlot> slot = Combinators.combine(
                        Arbitraries.of(Weekday.MONDAY, Weekday.TUESDAY, Weekday.WEDNESDAY),
                        Arbitraries.integers().between(7, 15),
                        Arbitraries.integers().between(1, 4))
                .as((day, hour, len) -> slot(day, hour, hour + len));
        // Uno de cada cinco grupos no tiene franjas (sin horario fijo).
        return Arbitraries.frequencyOf(
                Tuple.of(1, Arbitraries.just(List.<TimeSlot>of())),
                Tuple.of(4, slot.list().ofMinSize(1).ofMaxSize(3)));
    }

    private static List<List<Object>> view(SearchResult found, boolean ranked) {
        List<List<Object>> out = new ArrayList<>();
        for (int i = 0; i < found.results().size(); i++) {
            Scored s = found.results().get(i);
            out.add(List.of(s.schedule().sections().stream().map(x -> x.id().value()).toList(), s.cost(),
                    ranked ? found.scores().get(i) : List.of()));
        }
        return out;
    }

    /** Con criterios el resultado es único; sin ellos (y con empates) solo se exige lo que garantiza el solver. */
    @Property(tries = 3000)
    void withTheDailyMaximumForwardCheckingEqualsExhaustiveSearch(@ForAll("cases") Case c) {
        Problem p = c.problem();
        SearchResult expected = new BacktrackingSolver().search(p);
        SearchResult actual = new ForwardCheckingSolver().search(p);
        assertTrue(actual.complete());
        if (p.hasRanking()) {
            assertEquals(view(expected, true), view(actual, true));
        } else if (!p.hasCost()) {
            // Sin costo: las primeras k halladas; el orden puede variar, pero todas deben cumplir y la cantidad coincide.
            assertEquals(expected.results().size(), actual.results().size());
        } else {
            assertEquals(expected.results().stream().map(Scored::cost).toList(),
                    actual.results().stream().map(Scored::cost).toList());
        }
        for (Scored s : actual.results()) {
            assertTrue(!s.schedule().hasClashes());
            int[] perDay = new int[7];
            for (Section section : s.schedule().sections()) {
                // Las franjas de un grupo que se solapan entre sí cuentan una vez: se miden los intervalos ya unidos.
                for (int i = 0; i < section.weekSpans().count(); i++) {
                    perDay[section.weekSpans().start(i) / 1440] += section.weekSpans().end(i) - section.weekSpans().start(i);
                }
            }
            for (int minutes : perDay) {
                assertTrue(minutes <= p.maxDayMinutes());
            }
        }
    }

    /** Con tope enorme el resultado y los nodos son los de siempre. */
    @Property(tries = 300)
    void aHugeMaximumChangesNothing(@ForAll("cases") Case c) {
        Problem p = c.problem();
        Problem unlimited = new Problem(p.courses(), p.candidates(), p.maxResults(), p.cost(), null, p.idOrdered(),
                p.ranking(), 0);
        Problem huge = new Problem(p.courses(), p.candidates(), p.maxResults(), p.cost(), null, p.idOrdered(),
                p.ranking(), 24 * 60 * 10);
        SearchResult a = new ForwardCheckingSolver().search(unlimited);
        SearchResult b = new ForwardCheckingSolver().search(huge);
        assertEquals(view(a, p.hasRanking()), view(b, p.hasRanking()));
    }
}
