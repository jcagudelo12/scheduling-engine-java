package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/**
 * Grupos sin franjas (sin horario fijo, ADR 0022): no se cruzan con nadie, no suman días, huecos ni minutos del tope
 * diario y no cuentan en los cambios de sede. Cada caso compara {@link ForwardCheckingSolver}, con las podas de la
 * cola larga activas desde el primer nodo y sin ellas, contra la enumeración exhaustiva de {@link BacktrackingSolver}.
 */
class SectionsWithoutSlotsTest {

    private static TimeSlot slot(Weekday day, int fromHour, int toHour) {
        return TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow();
    }

    private static Section section(String id, String course, String campus, TimeSlot... slots) {
        return new Section(new SectionId(id), new CourseId(course), List.of(slots), 10, "", campus);
    }

    private static Ranking ranking(ToIntFunction<Section> seats, SectionCost avoid, Criterion... order) {
        return new Ranking(null, List.of(order), avoid, seats);
    }

    private static Problem problem(List<Section> sections, int k, Ranking ranking, int maxDayMinutes) {
        List<CourseId> courses = sections.stream().map(Section::course).distinct().toList();
        return new Problem(courses, sections, k, SectionCost.ZERO, null, false, ranking, maxDayMinutes);
    }

    private static List<List<String>> ids(SearchResult found) {
        return found.results().stream()
                .map(s -> s.schedule().sections().stream().map(x -> x.id().value()).toList()).toList();
    }

    /** Resultado exhaustivo, comprobando antes que las búsquedas con y sin podas den lo mismo. */
    private static SearchResult checked(Problem p) {
        SearchResult expected = new BacktrackingSolver().search(p);
        for (long after : new long[] {0, Long.MAX_VALUE}) {
            ForwardCheckingSolver.Stats stats = new ForwardCheckingSolver.Stats();
            stats.equivalenceAfter = after;
            stats.minSections = 0;
            SearchResult actual = new ForwardCheckingSolver().search(p, stats);
            assertTrue(actual.complete());
            assertEquals(ids(expected), ids(actual), "podas desde el nodo " + after);
            assertEquals(expected.scores(), actual.scores(), "podas desde el nodo " + after);
        }
        return expected;
    }

    @Test
    void onlyGroupsWithoutSlotsGiveEveryCombinationWithZeroDaysGapsAndCampusChanges() {
        List<Section> sections = List.of(
                section("A1", "X", "Norte"), section("A2", "X", "Sur"),
                section("B1", "Y", "Sur"), section("B2", "Y", ""));
        Ranking ranking = ranking(s -> 3, SectionCost.ZERO, Criterion.DAYS, Criterion.GAPS, Criterion.CAMPUS_CHANGES,
                Criterion.AVOID, Criterion.SEATS);
        // El tope de un minuto por día tampoco los afecta.
        SearchResult found = checked(problem(sections, 10, ranking, 1));
        assertEquals(4, found.results().size());
        for (List<Long> scores : found.scores()) {
            assertEquals(List.of(0L, 0L, 0L, 0L, 3L), scores);
        }
    }

    @Test
    void daysAndGapsFavourTheGroupWithoutSlotsWhenMixed() {
        Section virtual = section("A-VIRTUAL", "X", "");
        Section other = section("B1", "Y", "", slot(Weekday.MONDAY, 8, 9));
        // El grupo con horario va primero por id: si gana el virtual es por el criterio y no por el desempate.
        List<Section> anotherDay = List.of(
                section("A-HORA", "X", "", slot(Weekday.TUESDAY, 8, 9)), virtual, other);
        SearchResult days = checked(problem(anotherDay, 5, ranking(s -> 0, SectionCost.ZERO, Criterion.DAYS), 0));
        assertEquals(List.of(List.of("A-VIRTUAL", "B1"), List.of("A-HORA", "B1")), ids(days));
        assertEquals(List.of(List.of(1L), List.of(2L)), days.scores());

        List<Section> sameDay = List.of(
                section("A-HORA", "X", "", slot(Weekday.MONDAY, 12, 13)), virtual, other);
        SearchResult gaps = checked(problem(sameDay, 5, ranking(s -> 0, SectionCost.ZERO, Criterion.GAPS), 0));
        assertEquals(List.of(List.of("A-VIRTUAL", "B1"), List.of("A-HORA", "B1")), ids(gaps));
        assertEquals(List.of(List.of(0L), List.of(180L)), gaps.scores());
    }

    @Test
    void campusChangesOnlyCountClassesWithSlots() {
        List<Section> sections = List.of(
                section("A1", "X", "Norte", slot(Weekday.MONDAY, 8, 9)),
                section("B-SUR", "Y", "Sur", slot(Weekday.MONDAY, 9, 10)),
                section("B-VIRTUAL", "Y", "Virtual"),
                section("C1", "Z", "Norte", slot(Weekday.MONDAY, 10, 11)));
        SearchResult found = checked(
                problem(sections, 5, ranking(s -> 0, SectionCost.ZERO, Criterion.CAMPUS_CHANGES), 0));
        assertEquals(List.of("A1", "B-VIRTUAL", "C1"), ids(found).getFirst());
        assertEquals(List.of(List.of(0L), List.of(2L)), found.scores());
    }

    @Test
    void avoidAndSeatsStillApplyToGroupsWithoutSlots() {
        List<Section> sections = List.of(
                section("A1", "X", ""), section("A2", "X", ""), section("B1", "Y", "", slot(Weekday.MONDAY, 8, 9)));
        Map<String, Integer> seats = Map.of("A1", 2, "A2", 8, "B1", 9);
        ToIntFunction<Section> seatsOf = s -> seats.get(s.id().value());
        SectionCost avoid = s -> s.id().value().equals("A2") ? 1 : 0;
        assertEquals(List.of("A2", "B1"),
                ids(checked(problem(sections, 2, ranking(seatsOf, avoid, Criterion.SEATS), 0))).getFirst());
        assertEquals(List.of("A1", "B1"),
                ids(checked(problem(sections, 2, ranking(seatsOf, avoid, Criterion.AVOID), 0))).getFirst());
    }

    @Test
    void theDailyMaximumOnlyCountsClassesWithSlots() {
        List<Section> sections = List.of(
                section("A1", "X", "", slot(Weekday.MONDAY, 8, 10)),
                section("B-HORA", "Y", "", slot(Weekday.MONDAY, 10, 12)),
                section("B-VIRTUAL", "Y", ""));
        assertEquals(List.of(List.of("A1", "B-VIRTUAL")),
                ids(checked(problem(sections, 5, ranking(s -> 0, SectionCost.ZERO, Criterion.DAYS), 120))));
        assertEquals(List.of(List.of("A1", "B-VIRTUAL")), ids(checked(problem(sections, 5, null, 120))));
    }

    /**
     * Muchos grupos sin franjas tienen "las mismas franjas" (ninguna), así que las podas por grupos equivalentes los
     * juntan. Los que difieren en cupo, penalización o sede no son intercambiables: ninguno se puede perder.
     */
    @Test
    void equivalentGroupsWithoutSlotsLoseNoAlternativeAndNoBetterSeats() {
        List<Section> sections = new ArrayList<>();
        for (int g = 0; g < 6; g++) {
            sections.add(section("A" + g, "X", g % 2 == 0 ? "Norte" : "Sur"));
        }
        for (int g = 0; g < 4; g++) {
            sections.add(section("B" + g, "Y", "", slot(Weekday.MONDAY, 8, 10)));
            sections.add(section("C" + g, "Z", "", slot(Weekday.MONDAY, 9, 11)));
        }
        sections.add(section("C-VIRTUAL", "Z", ""));
        ToIntFunction<Section> seats = s -> s.id().value().charAt(s.id().value().length() - 1) % 2 + 1;
        SectionCost avoid = s -> s.id().value().equals("A0") ? 1 : 0;
        for (Criterion first : Criterion.values()) {
            Criterion second = first == Criterion.SEATS ? Criterion.DAYS : Criterion.SEATS;
            checked(problem(sections, 1000, ranking(seats, avoid, first, second), 0));
            checked(problem(sections, 3, ranking(seats, avoid, first, second), 0));
            checked(problem(sections, 3, ranking(seats, avoid, first, second), 120));
        }
        // Sin criterios, todas las combinaciones: 6 grupos de X, 4 de Y y el virtual de Z (los demás de Z se cruzan).
        assertEquals(24, ids(checked(problem(sections, 1000, null, 0))).size());
    }

    @Test
    void equivalentGroupsWithoutSlotsAreExploredOnceWhenTheyLeadNowhere() {
        // Tres grupos virtuales idénticos de A; B y C nunca caben juntos, pero eso solo se ve al elegir un grupo de B.
        List<Section> sections = new ArrayList<>();
        for (int g = 0; g < 3; g++) {
            sections.add(section("A" + g, "A", ""));
        }
        for (int g = 0; g < 4; g++) {
            sections.add(section("B" + g, "B", "", slot(Weekday.TUESDAY, 8, 10)));
            sections.add(section("C" + g, "C", "", slot(Weekday.TUESDAY, 9, 11)));
        }
        Problem p = problem(sections, 5, null, 0);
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
