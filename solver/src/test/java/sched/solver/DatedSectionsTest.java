package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.DateRange;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/** Grupos que duran solo parte del periodo (ADR 0025), con los resultados calculados a mano. */
class DatedSectionsTest {

    // 2027-02-01 es lunes.
    private static final DateRange FIRST_HALF = range("2027-02-01", "2027-03-28");
    private static final DateRange SECOND_HALF = range("2027-03-29", "2027-05-23");

    private static DateRange range(String start, String end) {
        return new DateRange(LocalDate.parse(start), LocalDate.parse(end));
    }

    private static TimeSlot slot(Weekday day, int from, int to) {
        return TimeSlot.of(day, from * 60, to * 60).orElseThrow();
    }

    private static Section section(String id, DateRange dates, TimeSlot... slots) {
        return section(id, dates, "", slots);
    }

    private static Section section(String id, DateRange dates, String campus, TimeSlot... slots) {
        return new Section(new SectionId(id), new CourseId(id.substring(0, 1)), List.of(slots), 30, "", campus, dates);
    }

    private static Problem problem(DateRange period, int dailyMinutes, List<Criterion> criteria, Section... sections) {
        List<CourseId> courses = new ArrayList<>(List.of(sections).stream().map(Section::course).distinct().toList());
        Ranking ranking = criteria.isEmpty() ? null : new Ranking(null, criteria, SectionCost.ZERO, Section::capacity);
        return new Problem(courses, List.of(sections), 20, SectionCost.ZERO, null, false, ranking, dailyMinutes, period);
    }

    /** Lo que responde el solver rápido y el de referencia: los mismos valores de criterios. */
    private static List<List<Long>> scores(Problem p) {
        SearchResult fast = new ForwardCheckingSolver().search(p);
        SearchResult reference = new BacktrackingSolver().search(p);
        assertEquals(reference.results(), fast.results());
        assertEquals(reference.scores(), fast.scores());
        return fast.scores();
    }

    private static int count(Problem p) {
        int fast = new ForwardCheckingSolver().search(p).results().size();
        assertEquals(new BacktrackingSolver().search(p).results().size(), fast);
        return fast;
    }

    @Test
    void twoHalvesAtTheSameTimeFitTogether() {
        assertEquals(1, count(problem(null, 0, List.of(),
                section("A1", FIRST_HALF, slot(Weekday.MONDAY, 8, 10)),
                section("B1", SECOND_HALF, slot(Weekday.MONDAY, 8, 10)))));
    }

    @Test
    void halvesSharingTheBoundaryDayClashOnlyOnThatWeekday() {
        // Comparten solo el lunes 2027-03-29.
        DateRange first = range("2027-02-01", "2027-03-29");
        assertEquals(0, count(problem(null, 0, List.of(),
                section("A1", first, slot(Weekday.MONDAY, 8, 10)),
                section("B1", SECOND_HALF, slot(Weekday.MONDAY, 8, 10)))));
        assertEquals(1, count(problem(null, 0, List.of(),
                section("A1", first, slot(Weekday.TUESDAY, 8, 10)),
                section("B1", SECOND_HALF, slot(Weekday.TUESDAY, 8, 10)))));
    }

    @Test
    void aStretchThatIsOnlyASundayHasNoMonday() {
        // Entre las dos mitades queda el domingo 2027-03-28: un hueco de lunes ahí no existe.
        DateRange first = range("2027-02-01", "2027-03-27");
        List<List<Long>> gaps = scores(problem(null, 0, List.of(Criterion.GAPS),
                section("A1", null, slot(Weekday.MONDAY, 8, 9)),
                section("B1", null, slot(Weekday.MONDAY, 12, 13)),
                section("C1", first, slot(Weekday.MONDAY, 9, 12)),
                section("D1", SECOND_HALF, slot(Weekday.MONDAY, 9, 12))));
        assertEquals(List.of(List.of(0L)), gaps);
    }

    @Test
    void gapsAreThoseOfTheWorstStretch() {
        // Lunes 8-9 y 12-13 todo el periodo; la clase del medio (10-11) solo en la primera mitad. Primera: 2 h de
        // hueco; segunda: 3 h.
        assertEquals(List.of(List.of(180L)), scores(problem(null, 0, List.of(Criterion.GAPS),
                section("A1", null, slot(Weekday.MONDAY, 8, 9)),
                section("B1", null, slot(Weekday.MONDAY, 12, 13)),
                section("C1", FIRST_HALF, slot(Weekday.MONDAY, 10, 11)),
                section("D1", SECOND_HALF, slot(Weekday.TUESDAY, 10, 11)))));
    }

    @Test
    void theCatalogPeriodAddsStretchesWithoutTheMiddleClass() {
        Section[] sections = {
            section("A1", null, slot(Weekday.MONDAY, 8, 9)),
            section("B1", null, slot(Weekday.MONDAY, 12, 13)),
            section("C1", FIRST_HALF, slot(Weekday.MONDAY, 10, 11))};
        // Solo con los candidatos, el periodo es la primera mitad: 2 h.
        assertEquals(List.of(List.of(120L)), scores(problem(null, 0, List.of(Criterion.GAPS), sections)));
        // Con grupos con fechas en la segunda mitad (del catálogo), hay un tramo sin C1: 3 h.
        DateRange whole = range("2027-02-01", "2027-05-23");
        assertEquals(List.of(List.of(180L)), scores(problem(whole, 0, List.of(Criterion.GAPS), sections)));
    }

    @Test
    void withoutDatedCandidatesTheCatalogPeriodIsIgnored() {
        // En el catálogo hay un taller de lunes a miércoles que nadie de esta solicitud pide.
        DateRange workshop = range("2027-02-01", "2027-02-03");
        Section[] sections = {
            section("A1", null, "N", slot(Weekday.THURSDAY, 8, 9)),
            section("B1", null, "S", slot(Weekday.THURSDAY, 11, 12)),
            section("C1", null, "N", slot(Weekday.SATURDAY, 8, 9)),
            section("D1", null, "S", slot(Weekday.SATURDAY, 12, 13))};
        List<Criterion> criteria = List.of(Criterion.GAPS, Criterion.CAMPUS_CHANGES);
        // 2 h el jueves y 3 h el sábado; un cambio de sede cada día.
        assertEquals(List.of(List.of(300L, 2L)), scores(problem(workshop, 0, criteria, sections)));
        assertEquals(scores(problem(null, 0, criteria, sections)), scores(problem(workshop, 0, criteria, sections)));
    }

    @Test
    void campusChangesAreThoseOfTheWorstStretchAndDaysAreTheUnion() {
        // Primera mitad: N, S el lunes (1 cambio). Segunda: el martes N, S, N (2 cambios).
        assertEquals(List.of(List.of(2L, 2L)), scores(problem(null, 0, List.of(Criterion.CAMPUS_CHANGES, Criterion.DAYS),
                section("A1", FIRST_HALF, "N", slot(Weekday.MONDAY, 8, 9)),
                section("B1", FIRST_HALF, "S", slot(Weekday.MONDAY, 9, 10)),
                section("C1", SECOND_HALF, "N", slot(Weekday.TUESDAY, 8, 9)),
                section("D1", SECOND_HALF, "S", slot(Weekday.TUESDAY, 9, 10)),
                section("E1", SECOND_HALF, "N", slot(Weekday.TUESDAY, 10, 11)))));
    }

    @Test
    void theDailyLimitIsCheckedInEveryStretch() {
        Section whole = section("A1", null, slot(Weekday.MONDAY, 8, 10));
        Section first = section("B1", FIRST_HALF, slot(Weekday.MONDAY, 10, 12));
        Section second = section("C1", SECOND_HALF, slot(Weekday.MONDAY, 12, 14));
        // En ningún tramo se juntan B1 y C1: el lunes nunca pasa de 4 h.
        assertEquals(1, count(problem(null, 240, List.of(), whole, first, second)));
        // Con 3 h, A1 + B1 ya se pasa.
        assertEquals(0, count(problem(null, 180, List.of(), whole, first, second)));
    }

    @Test
    void sectionsOfTheWholePeriodCountOutsideTheDatedOnes() {
        // El único grupo con fechas dura de lunes a miércoles, pero los viernes de todo el periodo siguen existiendo.
        DateRange short1 = range("2027-02-01", "2027-02-03");
        Section[] sections = {
            section("A1", null, slot(Weekday.FRIDAY, 8, 10)),
            section("B1", null, slot(Weekday.FRIDAY, 10, 12)),
            section("C1", short1, slot(Weekday.MONDAY, 8, 10))};
        assertEquals(0, count(problem(null, 180, List.of(), sections)));
        assertEquals(1, count(problem(null, 240, List.of(), sections)));
    }

    @Test
    void threeModulesInARow() {
        DateRange one = range("2027-02-01", "2027-03-07");
        DateRange two = range("2027-03-08", "2027-04-11");
        DateRange three = range("2027-04-12", "2027-05-16");
        // Los tres a la misma hora caben juntos; con el grupo de todo el periodo, los huecos son los del módulo más lejano.
        Problem p = problem(null, 240, List.of(Criterion.GAPS),
                section("A1", null, slot(Weekday.MONDAY, 8, 10)),
                section("B1", one, slot(Weekday.MONDAY, 10, 12)),
                section("C1", two, slot(Weekday.MONDAY, 11, 12)),
                section("D1", three, slot(Weekday.MONDAY, 12, 14)));
        assertEquals(List.of(List.of(120L)), scores(p));
    }

    @Test
    void aDatedSectionAgainstAnUndatedOneClashesOnlyOnItsWeekdays() {
        // De lunes a miércoles de una misma semana: no tiene viernes, aunque su franja diga viernes.
        DateRange mondayToWednesday = range("2027-02-01", "2027-02-03");
        Section dated = section("A1", mondayToWednesday, slot(Weekday.FRIDAY, 8, 10));
        Section undated = section("B1", null, slot(Weekday.FRIDAY, 8, 10));
        assertTrue(!dated.clashesWith(undated) && !undated.clashesWith(dated));
        assertEquals(1, count(problem(null, 0, List.of(), dated, undated)));
        // La misma pareja en miércoles sí se cruza.
        assertEquals(0, count(problem(null, 0, List.of(),
                section("A1", mondayToWednesday, slot(Weekday.WEDNESDAY, 8, 10)),
                section("B1", null, slot(Weekday.WEDNESDAY, 8, 10)))));
    }

    @Test
    void aSlotOnAWeekdayOutsideTheDatesNeverHappens() {
        DateRange monday = range("2027-02-01", "2027-02-01");
        Section ghost = section("A1", monday, slot(Weekday.FRIDAY, 8, 10));
        assertTrue(!ghost.clashesWith(section("B1", null, slot(Weekday.FRIDAY, 8, 10))));
        assertEquals(1, count(problem(null, 60, List.of(), ghost)));
    }
}
