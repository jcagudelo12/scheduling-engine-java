package sched.adapters.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

/** Prioridad por materia en {@code POST /alternatives} (sin Spring Boot): {@code drop_order} y {@code dropped_courses}. */
class PriorityAlternativesHttpTest {

    private static final String SELECTION = "\"selection\":{\"MAT\":\"MAT-01\",\"FIS\":\"FIS-01\",\"QUI\":\"QUI-01\"}";

    private final JsonMapper mapper = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
    private MockMvc mvc;

    private static Section section(String course, Weekday day) {
        return new Section(new SectionId(course + "-01"), new CourseId(course),
                List.of(TimeSlot.of(day, 420, 480).orElseThrow()), 30);
    }

    /** MAT y FIS se cruzan (lunes 7:00); QUI es libre. */
    @BeforeEach
    void engine() throws Exception {
        CatalogReplica replica = new CatalogReplica();
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, List.of(
                new SectionSeats(section("MAT", Weekday.MONDAY), 5),
                new SectionSeats(section("FIS", Weekday.MONDAY), 5),
                new SectionSeats(section("QUI", Weekday.TUESDAY), 5)),
                List.of(new Course(new CourseId("MAT"), 3), new Course(new CourseId("FIS"), 4),
                        new Course(new CourseId("QUI"), 2)), EnrollmentRules.NONE));
        mvc = MockMvcBuilders.standaloneSetup(
                        new AlternativesController(new SuggestAlternatives(new ForwardCheckingSolver(), replica, 5)))
                .setControllerAdvice(new HttpExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }

    private MockHttpServletResponse send(String courses, String extra) throws Exception {
        String body = "{\"student_id\":\"s1\",\"eligible_courses\":" + courses + "," + SELECTION
                + (extra.isEmpty() ? "" : "," + extra) + "}";
        return mvc.perform(post("/alternatives").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
    }

    private JsonNode ok(String courses, String extra) throws Exception {
        MockHttpServletResponse response = send(courses, extra);
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode ok(String extra) throws Exception {
        return ok("[\"MAT\",\"FIS\",\"QUI\"]", extra);
    }

    private String message400(String extra) throws Exception {
        MockHttpServletResponse response = send("[\"MAT\",\"FIS\",\"QUI\"]", extra);
        assertEquals(400, response.getStatus(), response.getContentAsString());
        JsonNode json = mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertEquals("invalid_request", json.get("error").asString());
        return json.get("message").asString();
    }

    @Test
    void absentNullAndEmptyDropOrderAreTheSameAsToday() throws Exception {
        String today = ok("").toString();
        assertEquals(today, ok("\"drop_order\":null").toString());
        assertEquals(today, ok("\"drop_order\":[]").toString());
        JsonNode body = mapper.readTree(today);
        assertEquals(0, body.get("alternatives").size());
        assertFalse(body.has("dropped_courses"));
    }

    @Test
    void theLeastImportantCourseIsDroppedAndReported() throws Exception {
        // FIS es la menos importante: se quita; MAT y QUI quedan (3 + 2 créditos) y FIS no aparece en los cambios.
        JsonNode body = ok("\"drop_order\":[\"FIS\",\"MAT\"]");

        assertEquals(List.of("FIS"), body.get("dropped_courses").valueStream().map(JsonNode::asString).toList());
        assertEquals(5, body.get("total_credits").asInt());
        assertEquals(1, body.get("alternatives").size());
        JsonNode alternative = body.get("alternatives").get(0);
        assertEquals(List.of("MAT-01", "QUI-01"), alternative.get("sections").valueStream()
                .map(s -> s.get("section_id").asString()).sorted().toList());
        assertEquals(0, alternative.get("distance").asInt());
        assertEquals(0, alternative.get("changes").size());
        assertTrue(body.get("complete").asBoolean());
    }

    @Test
    void droppedCoursesIsOmittedWhenNothingWasDropped() throws Exception {
        MockHttpServletResponse response = mvc.perform(post("/alternatives").contentType(MediaType.APPLICATION_JSON)
                .content("{\"student_id\":\"s1\",\"eligible_courses\":[\"MAT\",\"QUI\"],"
                        + "\"selection\":{\"MAT\":\"MAT-01\"},\"drop_order\":[\"QUI\"]}"))
                .andReturn().getResponse();
        assertEquals(200, response.getStatus(), response.getContentAsString());
        JsonNode body = mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertEquals(1, body.get("alternatives").size());
        assertFalse(body.has("dropped_courses"));
    }

    @Test
    void anEnrolledCourseCannotBeDropped() throws Exception {
        assertTrue(message400("\"enrolled\":[\"FIS-01\"],\"drop_order\":[\"FIS\"]")
                .contains("drop_order: 'FIS' tiene el grupo 'FIS-01' ya inscrito"));

        // Con FIS inscrito, la que se puede quitar es MAT, la otra del cruce.
        JsonNode body = ok("\"enrolled\":[\"FIS-01\"],\"drop_order\":[\"MAT\"]");
        assertEquals(List.of("MAT"), body.get("dropped_courses").valueStream().map(JsonNode::asString).toList());
        assertEquals(List.of("FIS-01", "QUI-01"), body.get("alternatives").get(0).get("sections").valueStream()
                .map(s -> s.get("section_id").asString()).sorted().toList());
    }

    @Test
    void anInvalidDropOrderAnswers400() throws Exception {
        assertTrue(message400("\"drop_order\":[\"FIS\",\"FIS\"]").contains("drop_order: 'FIS' está repetido"));
        assertTrue(message400("\"drop_order\":[\"ZZZ\"]").contains("drop_order: 'ZZZ' no está en eligible_courses"));
        assertTrue(message400("\"drop_order\":[\"FI S\"]").contains("drop_order[0]"));
        assertTrue(message400("\"drop_order\":[null]").contains("drop_order[0]"));
        assertTrue(message400("\"drop_order\":[\"MAT\",\"FIS\",\"QUI\",\"MAT\"]").contains("drop_order: 4 elementos"));
    }
}
