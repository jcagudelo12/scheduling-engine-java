package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import org.junit.jupiter.api.Test;
import sched.domain.Criterion;
import sched.domain.CourseId;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/**
 * Criterios ordenados del estudiante ({@link Ranking}): definiciones de cada criterio con casos a mano y,
 * sobre problemas aleatorios con muchos empates, {@link ForwardCheckingSolver} (ramificación y poda) debe dar
 * el mismo top-K, en el mismo orden y con los mismos puntajes, que la enumeración exhaustiva de
 * {@link BacktrackingSolver}.
 */
class RankingTest {

    private static final int BIG = 1_000_000;

    // ---- Casos a mano ----

    private static Section section(String id, String course, String campus, TimeSlot... slots) {
        return new Section(new SectionId(id), new CourseId(course), List.of(slots), 10, "", campus);
    }

    private static TimeSlot slot(Weekday day, int fromHour, int toHour) {
        return TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow();
    }

    private static Problem problem(List<Section> sections, int k, Ranking ranking) {
        List<CourseId> courses = sections.stream().map(Section::course).distinct().toList();
        return new Problem(courses, sections, k, SectionCost.ZERO, null, false, ranking);
    }

    private static Ranking ranking(Criterion... order) {
        return new Ranking(null, List.of(order), SectionCost.ZERO, s -> 0);
    }

    @Test
    void gapsAreIdleMinutesBetweenConsecutiveClassesOfTheSameDay() {
        List<Section> sections = List.of(
                section("A", "X", "", slot(Weekday.MONDAY, 8, 10)),
                section("B", "Y", "", slot(Weekday.MONDAY, 12, 13), slot(Weekday.TUESDAY, 8, 9)),
                section("C", "Z", "", slot(Weekday.MONDAY, 10, 11)));
        for (Solver solver : List.of(new ForwardCheckingSolver(), new BacktrackingSolver())) {
            // Lunes: 8-10, 10-11, 12-13: un hueco de 60 minutos; martes: una sola clase.
            assertEquals(List.of(60L), solver.search(problem(sections, 1, ranking(Criterion.GAPS))).scores().getFirst());
        }
    }

    @Test
    void daysCountDistinctWeekdaysAndCampusChangesCountConsecutivePairs() {
        List<Section> sections = List.of(
                section("A", "X", "Norte", slot(Weekday.MONDAY, 8, 10)),
                section("B", "Y", "Sur", slot(Weekday.MONDAY, 10, 12)),
                section("C", "Z", "Norte", slot(Weekday.TUESDAY, 8, 10)));
        Ranking ranking = ranking(Criterion.DAYS, Criterion.CAMPUS_CHANGES, Criterion.GAPS);
        for (Solver solver : List.of(new ForwardCheckingSolver(), new BacktrackingSolver())) {
            assertEquals(List.of(2L, 1L, 0L), solver.search(problem(sections, 1, ranking)).scores().getFirst());
        }
    }

    @Test
    void seatsMaximizeTheSmallestAvailableSeatsAndReportIt() {
        List<Section> sections = List.of(
                section("A1", "X", "", slot(Weekday.MONDAY, 8, 10)),
                section("A2", "X", "", slot(Weekday.TUESDAY, 8, 10)),
                section("B1", "Y", "", slot(Weekday.WEDNESDAY, 8, 10)));
        Map<String, Integer> seats = Map.of("A1", 3, "A2", 9, "B1", 5);
        Ranking ranking = new Ranking(null, List.of(Criterion.SEATS), SectionCost.ZERO,
                s -> seats.get(s.id().value()));
        for (Solver solver : List.of(new ForwardCheckingSolver(), new BacktrackingSolver())) {
            SearchResult found = solver.search(problem(sections, 2, ranking));
            assertEquals(List.of("A2", "B1"), found.results().getFirst().schedule().sections().stream()
                    .map(s -> s.id().value()).toList());
            assertEquals(List.of(5L), found.scores().get(0));
            assertEquals(List.of(3L), found.scores().get(1));
        }
    }

    @Test
    void theOrderOfCriteriaDecidesWhichCombinationWins() {
        // A1: un día pero con hueco; A2: dos días sin hueco.
        List<Section> sections = List.of(
                section("A1", "X", "", slot(Weekday.MONDAY, 8, 9), slot(Weekday.MONDAY, 12, 13)),
                section("A2", "X", "", slot(Weekday.MONDAY, 8, 10), slot(Weekday.TUESDAY, 8, 9)));
        String first = new ForwardCheckingSolver().search(problem(sections, 1, ranking(Criterion.DAYS, Criterion.GAPS)))
                .results().getFirst().schedule().sections().getFirst().id().value();
        String second = new ForwardCheckingSolver().search(problem(sections, 1, ranking(Criterion.GAPS, Criterion.DAYS)))
                .results().getFirst().schedule().sections().getFirst().id().value();
        assertEquals("A1", first);
        assertEquals("A2", second);
    }

    @Test
    void tiesAreBrokenByGroupIdsWhateverTheSearchOrder() {
        // Todas empatan en todo: salen por ids, aunque el solver arme los cursos en otro orden.
        List<Section> sections = new ArrayList<>();
        for (int c = 0; c < 3; c++) {
            for (int g = 0; g < 4; g++) {
                Weekday day = Weekday.values()[c * 2 + (g % 2)];
                sections.add(section("C" + c + "-G" + g, "C" + c, "", slot(day, 8 + g, 9 + g)));
            }
        }
        for (boolean idOrdered : List.of(false, true)) {
            Problem p = new Problem(List.of(new CourseId("C0"), new CourseId("C1"), new CourseId("C2")), sections, 5,
                    SectionCost.ZERO, null, idOrdered, ranking(Criterion.AVOID));
            List<Scored> a = new ForwardCheckingSolver().search(p).results();
            List<Scored> b = new BacktrackingSolver().search(p).results();
            assertEquals(b.stream().map(s -> s.schedule()).toList(), a.stream().map(s -> s.schedule()).toList());
        }
    }

    @Test
    void emptyProblemHasOneEmptyScheduleWithZeroScores() {
        Problem p = new Problem(List.of(), List.of(), 3, SectionCost.ZERO, null, false,
                ranking(Criterion.SEATS, Criterion.DAYS));
        for (Solver solver : List.of(new ForwardCheckingSolver(), new BacktrackingSolver())) {
            SearchResult found = solver.search(p);
            assertEquals(1, found.results().size());
            assertEquals(List.of(0L, 0L), found.scores().getFirst());
        }
    }

    // ---- Propiedades ----

    private record Case(Problem problem, int seed) {
    }

    @Provide
    Arbitrary<Case> cases() {
        return Combinators.combine(
                        Arbitraries.integers().between(1, 5).flatMap(RankingTest::courses),
                        Arbitraries.integers(),
                        Arbitraries.integers().between(1, 8),
                        Arbitraries.of(Criterion.values()).list().uniqueElements().ofMinSize(1).ofMaxSize(5),
                        Arbitraries.of(true, false),
                        Arbitraries.of(true, false))
                .as((sections, seed, k, order, withLead, idOrdered) -> {
                    List<CourseId> courses = sections.stream().map(Section::course).distinct().toList();
                    SectionCost avoid = s -> Math.floorMod(s.id().value().hashCode() ^ seed, 4);
                    SectionCost lead = withLead ? s -> Math.floorMod(s.id().value().hashCode() * 31 + seed, 2) : null;
                    java.util.function.ToIntFunction<Section> seats =
                            s -> Math.floorMod(s.id().value().hashCode() + seed * 7, 6);
                    Ranking ranking = new Ranking(lead, order, avoid, seats);
                    return new Case(new Problem(courses, sections, k, SectionCost.ZERO, null, idOrdered, ranking), seed);
                });
    }

    /** Candidatos de cada curso en orden de id, con pocos días, horas y sedes para provocar empates. */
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
                sections.add(Combinators.combine(slots(), Arbitraries.of("", "Norte", "Sur"))
                        .as((s, campus) -> new Section(
                                new SectionId(id), new CourseId("C" + course), s, 30, "", campus)));
            }
            return Combinators.combine(sections).as(l -> l);
        });
    }

    private static Arbitrary<List<TimeSlot>> slots() {
        Arbitrary<TimeSlot> slot = Combinators.combine(
                        Arbitraries.of(Weekday.MONDAY, Weekday.TUESDAY, Weekday.WEDNESDAY, Weekday.THURSDAY),
                        Arbitraries.integers().between(7, 15),
                        Arbitraries.integers().between(1, 2))
                .as((day, hour, len) -> slot(day, hour, hour + len));
        // Uno de cada cinco grupos no tiene franjas (sin horario fijo).
        return Arbitraries.frequencyOf(
                Tuple.of(1, Arbitraries.just(List.<TimeSlot>of())),
                Tuple.of(4, slot.list().ofMinSize(1).ofMaxSize(3)));
    }

    private static List<List<Object>> view(SearchResult found) {
        List<List<Object>> out = new ArrayList<>();
        for (int i = 0; i < found.results().size(); i++) {
            Scored s = found.results().get(i);
            out.add(List.of(s.schedule().sections().stream().map(x -> x.id().value()).toList(), s.cost(),
                    found.scores().get(i)));
        }
        return out;
    }

    @Property(tries = 3000)
    void forwardCheckingEqualsExhaustiveRankingIncludingTies(@ForAll("cases") Case c) {
        SearchResult expected = new BacktrackingSolver().search(c.problem());
        SearchResult actual = new ForwardCheckingSolver().search(c.problem());
        assertTrue(actual.complete());
        assertEquals(view(expected), view(actual));
    }

    @Property(tries = 300)
    void aGenerousTimeLimitChangesNothingWithCriteria(@ForAll("cases") Case c) {
        Problem p = c.problem();
        Problem limited = new Problem(p.courses(), p.candidates(), p.maxResults(), p.cost(),
                Duration.ofSeconds(30), p.idOrdered(), p.ranking());
        SearchResult actual = new ForwardCheckingSolver().search(limited);
        assertTrue(actual.complete());
        assertEquals(view(new ForwardCheckingSolver().search(p)), view(actual));
    }

    @Property(tries = 300)
    void everyReturnedScheduleIsValid(@ForAll("cases") Case c) {
        SearchResult found = new ForwardCheckingSolver().search(c.problem());
        assertEquals(found.results().size(), found.scores().size());
        for (int i = 0; i < found.results().size(); i++) {
            Scored s = found.results().get(i);
            assertTrue(!s.schedule().hasClashes());
            assertEquals(c.problem().courses().size(), s.schedule().sections().size());
            assertEquals(c.problem().ranking().order().size(), found.scores().get(i).size());
        }
    }

    @Test
    void zeroTimeLimitCutsTheSearchAndSaysSo() {
        List<Section> sections = List.of(
                section("A", "X", "", slot(Weekday.MONDAY, 8, 10)),
                section("B", "Y", "", slot(Weekday.TUESDAY, 8, 10)));
        Problem p = new Problem(List.of(new CourseId("X"), new CourseId("Y")), sections, 3, SectionCost.ZERO,
                Duration.ZERO, false, ranking(Criterion.DAYS));
        assertEquals(false, new ForwardCheckingSolver().search(p).complete());
    }
}
