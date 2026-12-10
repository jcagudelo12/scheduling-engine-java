package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/**
 * Podas de la cola larga ({@link Equivalence}, poda por soporte de los grupos viables y cota semanal del tope diario).
 * Todas deben ser exactas y no cambiar el orden de exploración: se comparan, sobre problemas aleatorios con muchos
 * grupos equivalentes, empates y topes diarios,
 *
 * <ul>
 *   <li>la búsqueda con las podas activas desde el primer nodo contra la misma búsqueda sin ellas: resultado
 *       idéntico (mismas combinaciones, mismo orden, mismos costos y puntajes), incluso donde el solver solo
 *       garantiza "las primeras halladas";
 *   <li>y, con criterios (resultado único), contra la enumeración exhaustiva de {@link BacktrackingSolver}.
 * </ul>
 */
class TailPruningTest {

    private static TimeSlot slot(Weekday day, int fromHour, int toHour) {
        return TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow();
    }

    private static final List<List<TimeSlot>> PATTERNS = List.of(
            List.of(slot(Weekday.MONDAY, 8, 10)),
            List.of(slot(Weekday.MONDAY, 9, 11)),
            List.of(slot(Weekday.MONDAY, 8, 11), slot(Weekday.WEDNESDAY, 8, 10)),
            List.of(slot(Weekday.TUESDAY, 8, 10)),
            List.of(slot(Weekday.TUESDAY, 10, 13), slot(Weekday.WEDNESDAY, 10, 12)),
            List.of(slot(Weekday.WEDNESDAY, 8, 9)),
            List.of(slot(Weekday.MONDAY, 14, 16), slot(Weekday.TUESDAY, 14, 16)),
            List.of(slot(Weekday.WEDNESDAY, 14, 18)));

    private record Case(Problem problem) {
    }

    private static Arbitrary<Section> section(int course, int index) {
        return Combinators.combine(Arbitraries.of(PATTERNS), Arbitraries.integers().between(0, 3), Arbitraries.of("", "N", "S"))
                .as((slots, seats, campus) -> new Section(new SectionId("C" + course + "-G" + String.format("%02d", index)),
                        new CourseId("C" + course), slots, 10 + seats, "", campus));
    }

    private static Arbitrary<List<Section>> sectionsOf(int course) {
        return Arbitraries.integers().between(1, 7).flatMap(n -> {
            List<Arbitrary<Section>> sections = new ArrayList<>();
            for (int g = 0; g < n; g++) {
                sections.add(section(course, g));
            }
            return Combinators.combine(sections).as(l -> l);
        });
    }

    private static Arbitrary<List<Section>> courses(int count) {
        List<Arbitrary<List<Section>>> perCourse = new ArrayList<>();
        for (int c = 0; c < count; c++) {
            perCourse.add(sectionsOf(c));
        }
        return Combinators.combine(perCourse).as(lists -> lists.stream().flatMap(List::stream).toList());
    }

    @Provide
    Arbitrary<Case> cases() {
        return Combinators.combine(
                        Arbitraries.integers().between(2, 6).flatMap(TailPruningTest::courses),
                        Arbitraries.integers().between(0, 1000),
                        Arbitraries.integers().between(1, 6),
                        Arbitraries.integers().between(0, 8),
                        Arbitraries.of(Criterion.values()).list().uniqueElements().ofMaxSize(4),
                        Arbitraries.of(true, false))
                .as((sections, seed, k, hours, order, idOrdered) -> {
                    List<CourseId> courses = sections.stream().map(Section::course).distinct().toList();
                    // Con semilla par el costo depende solo de las franjas (los equivalentes empatan); si no, del id.
                    SectionCost avoid = seed % 2 == 0
                            ? s -> Math.floorMod(s.slots().hashCode() ^ seed, 3)
                            : s -> Math.floorMod(s.id().value().hashCode() ^ seed, 3);
                    Ranking ranking = order.isEmpty()
                            ? null
                            : new Ranking(null, order, avoid, s -> s.capacity());
                    SectionCost cost = ranking == null && seed % 3 != 0 ? avoid : SectionCost.ZERO;
                    return new Case(new Problem(courses, sections, k, cost, null, idOrdered, ranking, hours * 60));
                });
    }

    private static List<List<Object>> view(SearchResult found) {
        List<List<Object>> out = new ArrayList<>();
        for (int i = 0; i < found.results().size(); i++) {
            Scored s = found.results().get(i);
            out.add(List.of(s.schedule().sections().stream().map(x -> x.id().value()).toList(), s.cost(),
                    found.scores().isEmpty() ? List.of() : found.scores().get(i)));
        }
        return out;
    }

    private static SearchResult run(Problem p, boolean pruned) {
        ForwardCheckingSolver.Stats stats = new ForwardCheckingSolver.Stats();
        stats.equivalenceAfter = pruned ? 0 : Long.MAX_VALUE;
        stats.minSections = 0;
        SearchResult result = new ForwardCheckingSolver().search(p, stats);
        assertTrue(result.complete());
        return result;
    }

    @Property(tries = 4000)
    void thePrunedSearchReturnsExactlyWhatTheUnprunedSearchReturns(@ForAll("cases") Case c) {
        Problem p = c.problem();
        assertEquals(view(run(p, false)), view(run(p, true)));
    }

    @Property(tries = 3000)
    void withCriteriaThePrunedSearchEqualsExhaustiveSearch(@ForAll("cases") Case c) {
        Problem p = c.problem();
        if (!p.hasRanking()) {
            return;
        }
        assertEquals(view(new BacktrackingSolver().search(p)), view(run(p, true)));
    }

    @Property(tries = 3000)
    void withoutCriteriaThePrunedSearchKeepsTheOptimalCosts(@ForAll("cases") Case c) {
        Problem p = c.problem();
        if (p.hasRanking()) {
            return;
        }
        SearchResult expected = new BacktrackingSolver().search(p);
        SearchResult actual = run(p, true);
        if (p.hasCost()) {
            assertEquals(expected.results().stream().map(Scored::cost).toList(),
                    actual.results().stream().map(Scored::cost).toList());
        } else {
            assertEquals(expected.results().size(), actual.results().size());
        }
    }

    // --- Cota de días con soporte y tope diario (cola de criterios + tope): casos con seis días de la semana ---

    private static Arbitrary<List<TimeSlot>> weekSlots() {
        Arbitrary<TimeSlot> one = Combinators.combine(
                        Arbitraries.of(Weekday.MONDAY, Weekday.TUESDAY, Weekday.WEDNESDAY, Weekday.THURSDAY, Weekday.FRIDAY,
                                Weekday.SATURDAY),
                        Arbitraries.integers().between(7, 15),
                        Arbitraries.integers().between(1, 3))
                .as((day, from, hours) -> slot(day, from, from + hours));
        return one.list().ofMinSize(1).ofMaxSize(2).map(list -> list.stream().distinct().toList());
    }

    private static Arbitrary<List<Section>> weekSectionsOf(int course) {
        return Arbitraries.integers().between(2, 6).flatMap(n -> {
            List<Arbitrary<Section>> sections = new ArrayList<>();
            for (int g = 0; g < n; g++) {
                int index = g;
                sections.add(Combinators.combine(weekSlots(), Arbitraries.integers().between(0, 3), Arbitraries.of("", "N"))
                        .as((slots, seats, campus) -> new Section(
                                new SectionId("C" + course + "-G" + String.format("%02d", index)), new CourseId("C" + course),
                                slots, 10 + seats, "", campus)));
            }
            return Combinators.combine(sections).as(l -> l);
        });
    }

    @Provide
    Arbitrary<Case> weekCases() {
        return Arbitraries.integers().between(3, 6).flatMap(count -> {
            List<Arbitrary<List<Section>>> perCourse = new ArrayList<>();
            for (int c = 0; c < count; c++) {
                perCourse.add(weekSectionsOf(c));
            }
            Arbitrary<List<Section>> all = Combinators.combine(perCourse).as(lists -> lists.stream().flatMap(List::stream).toList());
            return Combinators.combine(
                            all,
                            Arbitraries.integers().between(0, 1000),
                            Arbitraries.integers().between(1, 5),
                            Arbitraries.of(0, 2, 3, 4, 6),
                            Arbitraries.of(Criterion.values()).list().uniqueElements().ofMinSize(1).ofMaxSize(4),
                            Arbitraries.of(true, false, false))
                    .as((sections, seed, k, hours, order, daysFirst) -> {
                        List<CourseId> courses = sections.stream().map(Section::course).distinct().toList();
                        List<Criterion> criteria = new ArrayList<>(order);
                        if (daysFirst) {
                            criteria.remove(Criterion.DAYS);
                            criteria.add(0, Criterion.DAYS);
                        }
                        SectionCost avoid = s -> Math.floorMod(s.slots().hashCode() ^ seed, 3);
                        Ranking ranking = new Ranking(null, criteria, avoid, s -> s.capacity());
                        return new Case(new Problem(courses, sections, k, SectionCost.ZERO, null, seed % 2 == 0, ranking,
                                hours * 60));
                    });
        });
    }

    @Property(tries = 3000)
    void withDaysAndDailyLimitThePrunedSearchEqualsExhaustiveSearch(@ForAll("weekCases") Case c) {
        Problem p = c.problem();
        assertEquals(view(new BacktrackingSolver().search(p)), view(run(p, true)));
    }

    @Property(tries = 3000)
    void withDaysAndDailyLimitThePrunedSearchEqualsTheUnprunedOne(@ForAll("weekCases") Case c) {
        Problem p = c.problem();
        assertEquals(view(run(p, false)), view(run(p, true)));
    }

    @Test
    void equivalentSectionsAreExploredOnceWhenTheFirstOneLeadsNowhere() {
        // Tres grupos idénticos del curso A; B y C nunca caben juntos, pero eso solo se ve al elegir un grupo de B.
        List<Section> sections = new ArrayList<>();
        for (int g = 0; g < 3; g++) {
            sections.add(new Section(new SectionId("A" + g), new CourseId("A"), List.of(slot(Weekday.MONDAY, 8, 10)), 10));
        }
        for (int g = 0; g < 4; g++) {
            sections.add(new Section(new SectionId("B" + g), new CourseId("B"), List.of(slot(Weekday.TUESDAY, 8, 10)), 10));
            sections.add(new Section(new SectionId("C" + g), new CourseId("C"), List.of(slot(Weekday.TUESDAY, 9, 11)), 10));
        }
        Problem p = new Problem(List.of(new CourseId("A"), new CourseId("B"), new CourseId("C")), sections, 5,
                SectionCost.ZERO, null, false);
        ForwardCheckingSolver.Stats plain = new ForwardCheckingSolver.Stats();
        plain.equivalenceAfter = Long.MAX_VALUE;
        ForwardCheckingSolver.Stats pruned = new ForwardCheckingSolver.Stats();
        pruned.equivalenceAfter = 0;
        pruned.minSections = 0;
        assertTrue(new ForwardCheckingSolver().search(p, plain).results().isEmpty());
        assertTrue(new ForwardCheckingSolver().search(p, pruned).results().isEmpty());
        assertTrue(pruned.nodes < plain.nodes, "con poda " + pruned.nodes + ", sin ella " + plain.nodes);
    }
}
