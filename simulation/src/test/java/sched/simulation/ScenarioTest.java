package sched.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.DateRange;
import sched.domain.Preferences;
import sched.domain.StudentContext;
import sched.domain.StudentFilters;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ScenarioTest {

    private static JsonNode json(String text) {
        return JsonMapper.builder().build().readTree(text);
    }

    private static TimeSlot slot(Weekday day, int start, int end) {
        return TimeSlot.of(day, start, end).orElseThrow();
    }

    @Test
    void readsARequestWithItsFiltersAndAddsWhatTheCallerGives() {
        JsonNode body = json("""
                {"student_id": "e1", "eligible_courses": ["B", "A"],
                 "avoid": [{"day": "monday", "start_minute": 360, "end_minute": 480}],
                 "campuses": ["Robledo"],
                 "allowed": [{"day": "Friday", "start_minute": 1080, "end_minute": 1200}]}
                """);

        StudentContext student = Scenario.request(
                body, List.of(), List.of(Criterion.SEATS), Set.of(Weekday.SATURDAY), 360, 12);

        assertEquals(new StudentContext(
                new StudentId("e1"),
                List.of(new CourseId("B"), new CourseId("A")),
                new Preferences(List.of(slot(Weekday.MONDAY, 360, 480))),
                new StudentFilters(Set.of(), Set.of("Robledo"), List.of(slot(Weekday.FRIDAY, 1080, 1200)),
                        Set.of(Weekday.SATURDAY), 360, 12),
                List.of(Criterion.AVOID, Criterion.SEATS)), student);
    }

    @Test
    void givenCriteriaWinAndAbsentFieldsStayEmpty() {
        JsonNode body = json("""
                {"student_id": "e2", "eligible_courses": ["A"], "shifts": ["noche"]}
                """);

        StudentContext student = Scenario.request(
                body, List.of(Criterion.DAYS), List.of(Criterion.SEATS), Set.of(), 0, 0);

        assertEquals(new StudentContext(
                new StudentId("e2"), List.of(new CourseId("A")), Preferences.NONE,
                new StudentFilters(Set.of("noche"), Set.of(), List.of()),
                List.of(Criterion.DAYS)), student);
    }

    @Test
    void readsTheOptionalDatesOfASection(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("scenario.json");
        Files.writeString(file, """
                {"sections": [
                  {"id": "A-1", "course": "A", "capacity": 5, "slots": [],
                   "start_date": "2027-02-01", "end_date": "2027-03-07"},
                  {"id": "A-2", "course": "A", "capacity": 5, "slots": []}]}
                """);

        Scenario scenario = Scenario.load(file);

        assertEquals(new DateRange(LocalDate.parse("2027-02-01"), LocalDate.parse("2027-03-07")),
                scenario.sections().get(0).section().dates().orElseThrow());
        assertEquals(true, scenario.sections().get(1).section().dates().isEmpty());

        Files.writeString(file, """
                {"sections": [{"id": "A-1", "course": "A", "capacity": 5, "start_date": "2027-02-01"}]}
                """);
        assertThrows(IllegalArgumentException.class, () -> Scenario.load(file));
    }

    @Test
    void rejectsAnInvalidWindow() {
        JsonNode body = json("""
                {"student_id": "e3", "eligible_courses": ["A"],
                 "avoid": [{"day": "monday", "start_minute": 480, "end_minute": 480}]}
                """);

        assertThrows(NoSuchElementException.class,
                () -> Scenario.request(body, List.of(), List.of(), Set.of(), 0, 0));
    }
}
