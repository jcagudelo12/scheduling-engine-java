package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.DateRange;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/**
 * La búsqueda rápida contra {@link BacktrackingSolver} con grupos con y sin fechas (ADR 0025), con y sin criterios, con
 * tope diario, con muchos empates y con las podas de la cola larga activas desde el primer nodo.
 */
class DatedSectionsPropertiesTest {

    private static final LocalDate MONDAY = LocalDate.of(2027, 2, 1);

    private static DateRange days(int from, int to) {
        return new DateRange(MONDAY.plusDays(from), MONDAY.plusDays(to));
    }

    /** Mitades, módulos, mitades que comparten un día, un domingo suelto, un solo día y rangos cualesquiera. */
    private static Arbitrary<List<DateRange>> dateChoices() {
        Arbitrary<DateRange> any = Combinators.combine(
                        Arbitraries.integers().between(0, 34), Arbitraries.integers().between(0, 20))
                .as((from, length) -> days(from, from + length));
        Arbitrary<DateRange> fixed = Arbitraries.of(
                days(0, 13), days(14, 27), days(0, 14), days(0, 12), days(14, 34), days(6, 6), days(0, 9), days(10, 18),
                days(19, 27), days(0, 2));
        return Arbitraries.frequencyOf(Tuple.of(3, fixed), Tuple.of(1, any)).list().ofMinSize(1).ofMaxSize(4);
    }

    private static Arbitrary<List<TimeSlot>> slots() {
        Arbitrary<TimeSlot> one = Combinators.combine(
                        Arbitraries.of(Weekday.MONDAY, Weekday.TUESDAY, Weekday.WEDNESDAY, Weekday.SUNDAY),
                        Arbitraries.integers().between(7, 15),
                        Arbitraries.integers().between(1, 3))
                .as((day, from, hours) -> TimeSlot.of(day, from * 60, (from + hours) * 60).orElseThrow());
        return Arbitraries.frequencyOf(
                Tuple.of(1, Arbitraries.just(List.<TimeSlot>of())),
                Tuple.of(6, one.list().ofMinSize(1).ofMaxSize(2).map(list -> list.stream().distinct().toList())));
    }

    /** Pocas franjas distintas: muchos grupos iguales en todo menos, quizá, en las fechas (empates y equivalentes). */
    private static Arbitrary<List<TimeSlot>> fewSlots() {
        return Arbitraries.of(
                List.of(slot(Weekday.MONDAY, 8, 10)),
                List.of(slot(Weekday.MONDAY, 9, 11)),
                List.of(slot(Weekday.MONDAY, 12, 13)),
                List.of(slot(Weekday.TUESDAY, 8, 10)),
                List.<TimeSlot>of());
    }

    private static TimeSlot slot(Weekday day, int from, int to) {
        return TimeSlot.of(day, from * 60, to * 60).orElseThrow();
    }

    private static Arbitrary<List<Section>> sectionsOf(
            int course, int min, int max, List<DateRange> dates, Arbitrary<List<TimeSlot>> slots, int seatValues) {
        // Uno de cada tres grupos, más o menos, dura todo el periodo.
        Arbitrary<Integer> pick = Arbitraries.integers().between(-2, dates.size() - 1);
        return Arbitraries.integers().between(min, max).flatMap(n -> {
            List<Arbitrary<Section>> sections = new ArrayList<>();
            for (int g = 0; g < n; g++) {
                String id = "C" + course + "-G" + String.format("%02d", g);
                sections.add(Combinators.combine(
                                slots, Arbitraries.integers().between(0, seatValues - 1),
                                seatValues > 1 ? Arbitraries.of("", "N") : Arbitraries.just(""), pick)
                        .as((chosen, seats, campus, at) -> new Section(new SectionId(id), new CourseId("C" + course),
                                chosen, 10 + seats, "", campus, at < 0 ? null : dates.get(at))));
            }
            return Combinators.combine(sections).as(l -> l);
        });
    }

    private static Arbitrary<Problem> problems(int minCourses, int maxCourses, int minSections, int maxSections) {
        return problems(minCourses, maxCourses, minSections, maxSections, slots(), 3);
    }

    private static Arbitrary<Problem> problems(int minCourses, int maxCourses, int minSections, int maxSections,
            Arbitrary<List<TimeSlot>> slots, int seatValues) {
        return Combinators.combine(Arbitraries.integers().between(minCourses, maxCourses), dateChoices())
                .flatAs((count, dates) -> {
                    List<Arbitrary<List<Section>>> perCourse = new ArrayList<>();
                    for (int c = 0; c < count; c++) {
                        perCourse.add(sectionsOf(c, minSections, maxSections, dates, slots, seatValues));
                    }
                    Arbitrary<List<Section>> all = Combinators.combine(perCourse)
                            .as(lists -> lists.stream().flatMap(List::stream).toList());
                    return Combinators.combine(
                                    all,
                                    Arbitraries.integers().between(0, 1000),
                                    Arbitraries.integers().between(1, 6),
                                    Arbitraries.of(0, 0, 2, 3, 4, 6),
                                    Arbitraries.of(Criterion.values()).list().uniqueElements().ofMaxSize(4),
                                    Arbitraries.of(null, null, days(0, 34), days(-7, 41)))
                            .as((sections, seed, k, hours, order, period) -> {
                                List<CourseId> courses = sections.stream().map(Section::course).distinct().toList();
                                SectionCost avoid = seed % 2 == 0
                                        ? s -> Math.floorMod(s.slots().hashCode() ^ seed, 3)
                                        : s -> Math.floorMod(s.id().value().hashCode() ^ seed, 3);
                                Ranking ranking = order.isEmpty()
                                        ? null
                                        : new Ranking(null, order, avoid, Section::capacity);
                                SectionCost cost = ranking == null && seed % 3 != 0 ? avoid : SectionCost.ZERO;
                                return new Problem(courses, sections, k, cost, null, seed % 5 != 0, ranking, hours * 60,
                                        period);
                            });
                });
    }

    @Provide
    Arbitrary<Problem> small() {
        return problems(2, 5, 1, 6);
    }

    /** Más de {@value Equivalence#MIN_SECTIONS} candidatos: las podas de la cola larga se activan solas. */
    @Provide
    Arbitrary<Problem> large() {
        return problems(4, 4, 17, 19);
    }

    @Provide
    Arbitrary<Problem> twins() {
        return problems(3, 5, 3, 7, fewSlots(), 1);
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

    private static void compare(Problem p, ForwardCheckingSolver.Stats stats) {
        SearchResult expected = new BacktrackingSolver().search(p);
        SearchResult actual = new ForwardCheckingSolver().search(p, stats);
        assertTrue(actual.complete());
        if (p.hasRanking()) {
            assertEquals(view(expected), view(actual));
        } else if (p.hasCost()) {
            assertEquals(expected.results().stream().map(Scored::cost).toList(),
                    actual.results().stream().map(Scored::cost).toList());
        } else {
            assertEquals(expected.results().size(), actual.results().size());
        }
        actual.results().forEach(s -> assertFalse(s.schedule().hasClashes()));
    }

    private static ForwardCheckingSolver.Stats eager() {
        ForwardCheckingSolver.Stats stats = new ForwardCheckingSolver.Stats();
        stats.equivalenceAfter = 0;
        stats.minSections = 0;
        return stats;
    }

    @Property(tries = 2000)
    void theFastSearchEqualsExhaustiveSearch(@ForAll("small") Problem p) {
        compare(p, new ForwardCheckingSolver.Stats());
    }

    @Property(tries = 3000)
    void withTailPruningFromTheFirstNodeItStillEqualsExhaustiveSearch(@ForAll("small") Problem p) {
        compare(p, eager());
    }

    @Property(tries = 3000)
    void sectionsThatDifferOnlyInTheirDatesAreNotInterchangeable(@ForAll("twins") Problem p) {
        compare(p, eager());
    }

    @Property(tries = 60)
    void largeProblemsEqualExhaustiveSearch(@ForAll("large") Problem p) {
        compare(p, new ForwardCheckingSolver.Stats());
    }
}
