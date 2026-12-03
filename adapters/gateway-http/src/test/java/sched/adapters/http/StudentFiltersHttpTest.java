package sched.adapters.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import sched.application.ApplyLogEntry;
import sched.application.CatalogLogEntry;
import sched.application.CatalogReplica;
import sched.application.GenerateCombinations;
import sched.application.SuggestAlternatives;
import sched.domain.Course;
import sched.domain.CourseId;
import sched.domain.EnrollmentRules;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.ForwardCheckingSolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/** Filtros estrictos por HTTP (sin Spring Boot): lectura del JSON en snake_case, validación y respuesta. */
class StudentFiltersHttpTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
    private MockMvc mvc;

    private static Section section(String id, String course, int start, String shift, String campus) {
        return new Section(new SectionId(id), new CourseId(course),
                List.of(TimeSlot.of(Weekday.MONDAY, start, start + 120).orElseThrow()), 30, shift, campus);
    }

    @BeforeEach
    void engine() throws Exception {
        CatalogReplica replica = new CatalogReplica();
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, List.of(
                new SectionSeats(section("MAT-AM", "MAT", 360, "diurna", "Norte"), 5),
                new SectionSeats(section("MAT-PM", "MAT", 1080, "nocturna", "Centro"), 5),
                new SectionSeats(new Section(new SectionId("MAT-X"), new CourseId("MAT"),
                        List.of(TimeSlot.of(Weekday.FRIDAY, 600, 720).orElseThrow()), 30), 5)),
                List.of(new Course(new CourseId("MAT"), 3)), EnrollmentRules.NONE));
        var solver = new ForwardCheckingSolver();
        mvc = MockMvcBuilders.standaloneSetup(
                        new CombinationsController(new GenerateCombinations(solver, replica, 10)),
                        new AlternativesController(new SuggestAlternatives(solver, replica, 10)))
                .setControllerAdvice(new HttpExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }

    private MockHttpServletResponse send(String path, String extra) throws Exception {
        String body = "{\"student_id\":\"s1\",\"eligible_courses\":[\"MAT\"]" + (extra.isEmpty() ? "" : "," + extra) + "}";
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
    }

    private JsonNode ok(String path, String extra) throws Exception {
        MockHttpServletResponse response = send(path, extra);
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private String message400(String path, String extra) throws Exception {
        MockHttpServletResponse response = send(path, extra);
        assertEquals(400, response.getStatus(), response.getContentAsString());
        JsonNode json = mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertEquals("invalid_request", json.get("error").asString());
        return json.get("message").asString();
    }

    private static List<String> sectionIds(JsonNode schedules) {
        return schedules.get(0).get("sections").valueStream().map(s -> s.get("section_id").asString()).toList();
    }

    @Test
    void withoutFiltersEveryGroupIsReturnedWithShiftAndCampus() throws Exception {
        JsonNode body = ok("/combinations", "");
        assertEquals(3, body.get("schedules").size());
        assertEquals(0, body.get("courses_without_options").size());
        JsonNode first = body.get("schedules").get(0).get("sections").get(0);
        assertEquals("MAT-AM", first.get("section_id").asString());
        assertEquals("diurna", first.get("shift").asString());
        assertEquals("Norte", first.get("campus").asString());
        // El grupo sin jornada ni sede las devuelve nulas.
        JsonNode last = body.get("schedules").get(2).get("sections").get(0);
        assertTrue(last.get("shift").isNull());
        assertTrue(last.get("campus").isNull());
    }

    @Test
    void shiftsFilterTheGroups() throws Exception {
        JsonNode body = ok("/combinations", "\"shifts\":[\"NOCTURNA\"]");
        assertEquals(1, body.get("schedules").size());
        assertEquals(List.of("MAT-PM"), sectionIds(body.get("schedules")));
    }

    @Test
    void campusesFilterTheGroups() throws Exception {
        JsonNode body = ok("/combinations", "\"campuses\":[\" norte \"]");
        assertEquals(List.of("MAT-AM"), sectionIds(body.get("schedules")));
        assertEquals(1, body.get("schedules").size());
    }

    @Test
    void allowedWindowsFilterTheGroupsAndCombineWithCampus() throws Exception {
        String allowed = "\"allowed\":[{\"day\":\"monday\",\"start_minute\":360,\"end_minute\":420},"
                + "{\"day\":\"monday\",\"start_minute\":420,\"end_minute\":480}]";
        assertEquals(List.of("MAT-AM"), sectionIds(ok("/combinations", allowed).get("schedules")));
        JsonNode other = ok("/combinations", allowed + ",\"campuses\":[\"Centro\"]");
        assertEquals(0, other.get("schedules").size());
        assertEquals(List.of("MAT"), other.get("courses_without_options").valueStream().map(JsonNode::asString).toList());
    }

    @Test
    void avoidStillOrdersAndCombinesWithFilters() throws Exception {
        JsonNode body = ok("/combinations", "\"shifts\":[\"diurna\",\"nocturna\"],"
                + "\"avoid\":[{\"day\":\"monday\",\"start_minute\":360,\"end_minute\":480}]");
        assertEquals(List.of("MAT-PM"), sectionIds(body.get("schedules")));
        assertEquals(2, body.get("schedules").size());
    }

    @Test
    void emptyListsMeanNoFilter() throws Exception {
        assertEquals(3, ok("/combinations", "\"shifts\":[],\"campuses\":[],\"allowed\":[]").get("schedules").size());
    }

    @Test
    void shiftsAndAllowedTogetherAnswer400() throws Exception {
        String both = "\"shifts\":[\"diurna\"],\"allowed\":[{\"day\":\"monday\",\"start_minute\":360,\"end_minute\":480}]";
        for (String path : new String[] {"/combinations", "/alternatives"}) {
            String message = message400(path, both);
            assertTrue(message.contains("shifts") && message.contains("allowed") && message.contains("a la vez"), message);
        }
    }

    @Test
    void invalidFiltersAnswer400() throws Exception {
        assertTrue(message400("/combinations", "\"shifts\":[" + "\"a\",".repeat(10) + "\"b\"]").contains("shifts: 11"));
        assertTrue(message400("/combinations", "\"campuses\":[" + "\"a\",".repeat(20) + "\"b\"]").contains("campuses: 21"));
        assertTrue(message400("/combinations", "\"shifts\":[\"" + "x".repeat(65) + "\"]").contains("shifts[0]"));
        assertTrue(message400("/combinations", "\"campuses\":[\"  \"]").contains("campuses[0]"));
        assertTrue(message400("/alternatives", "\"campuses\":[\"Sede\\u0007\"]").contains("campuses[0]"));
        assertTrue(message400("/combinations", "\"shifts\":[null]").contains("shifts[0]"));
        assertTrue(message400("/combinations", "\"allowed\":[{\"day\":\"monday\",\"start_minute\":500,\"end_minute\":400}]")
                .contains("allowed[0]"));
        assertTrue(message400("/alternatives", "\"allowed\":[{\"day\":\"lunes\",\"start_minute\":1,\"end_minute\":400}]")
                .contains("allowed[0]: día inválido"));
        String tooMany = "{\"day\":\"monday\",\"start_minute\":1,\"end_minute\":2},".repeat(42)
                + "{\"day\":\"monday\",\"start_minute\":1,\"end_minute\":2}";
        assertTrue(message400("/combinations", "\"allowed\":[" + tooMany + "]").contains("allowed: 43"));
    }

    @Test
    void alternativesApplyFiltersExemptEnrolledAndReportCourses() throws Exception {
        String selection = "\"selection\":{\"MAT\":\"MAT-AM\"}";
        JsonNode body = ok("/alternatives", selection + ",\"shifts\":[\"nocturna\"]");
        assertFalse(body.get("selection_valid").asBoolean());
        JsonNode best = body.get("alternatives").get(0);
        assertEquals("MAT-PM", best.get("sections").get(0).get("section_id").asString());
        assertEquals("filtered", best.get("changes").get(0).get("reason").asString());
        assertEquals("nocturna", best.get("sections").get(0).get("shift").asString());

        JsonNode enrolled = ok("/alternatives", selection + ",\"enrolled\":[\"MAT-AM\"],\"shifts\":[\"nocturna\"]");
        assertTrue(enrolled.get("selection_valid").asBoolean());
        assertEquals(0, enrolled.get("alternatives").get(0).get("distance").asInt());

        JsonNode none = ok("/alternatives", "\"shifts\":[\"sabatina\"]");
        assertEquals(0, none.get("alternatives").size());
        assertEquals("MAT", none.get("courses_without_options").get(0).asString());
    }

    private static void assertFalse(boolean value) {
        org.junit.jupiter.api.Assertions.assertFalse(value);
    }
}
