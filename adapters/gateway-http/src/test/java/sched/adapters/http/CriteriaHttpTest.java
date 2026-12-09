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

/** {@code criteria} por HTTP: validación (400), orden de la respuesta y {@code scores}; sin él, la respuesta de siempre. */
class CriteriaHttpTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
    private MockMvc mvc;

    private static Section section(String id, String course, Weekday day, int fromHour, int toHour) {
        return new Section(new SectionId(id), new CourseId(course),
                List.of(TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow()), 30, "", "Norte");
    }

    @BeforeEach
    void engine() throws Exception {
        CatalogReplica replica = new CatalogReplica();
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, List.of(
                new SectionSeats(section("MAT-A", "MAT", Weekday.MONDAY, 8, 10), 2),
                new SectionSeats(section("MAT-B", "MAT", Weekday.TUESDAY, 8, 10), 9),
                new SectionSeats(section("FIS-A", "FIS", Weekday.MONDAY, 12, 14), 8)),
                List.of(new Course(new CourseId("MAT"), 3), new Course(new CourseId("FIS"), 3)),
                EnrollmentRules.NONE));
        var solver = new ForwardCheckingSolver();
        mvc = MockMvcBuilders.standaloneSetup(
                        new CombinationsController(new GenerateCombinations(solver, replica, 10)),
                        new AlternativesController(new SuggestAlternatives(solver, replica, 10)))
                .setControllerAdvice(new HttpExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }

    private MockHttpServletResponse send(String path, String extra) throws Exception {
        String body = "{\"student_id\":\"s1\",\"eligible_courses\":[\"MAT\",\"FIS\"]"
                + (extra.isEmpty() ? "" : "," + extra) + "}";
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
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

    @Test
    void scoresAppearInTheOrderRequestedAndTheOrderFollowsTheCriteria() throws Exception {
        JsonNode body = ok("/combinations", "\"criteria\":[\"seats\",\"days\",\"campus_changes\"]");
        JsonNode first = body.get("schedules").get(0);
        assertEquals("MAT-B", first.get("sections").get(0).get("section_id").asString());
        assertEquals(0, first.get("penalty").asInt());
        assertEquals(List.of("seats", "days", "campus_changes"), first.get("scores").propertyNames().stream().toList());
        assertEquals(8, first.get("scores").get("seats").asInt());
        assertEquals(2, first.get("scores").get("days").asInt());
        assertEquals(0, first.get("scores").get("campus_changes").asInt());
        assertEquals(2, body.get("schedules").get(1).get("scores").get("seats").asInt());
    }

    @Test
    void withoutCriteriaThereIsNoScoresFieldAndEmptyListIsTheSame() throws Exception {
        String plain = send("/combinations", "").getContentAsString(StandardCharsets.UTF_8);
        assertFalse(plain.contains("scores"));
        assertEquals(plain, send("/combinations", "\"criteria\":[]").getContentAsString(StandardCharsets.UTF_8));
        assertEquals(plain, send("/combinations", "\"criteria\":null").getContentAsString(StandardCharsets.UTF_8));
        assertFalse(send("/alternatives", "\"selection\":{}").getContentAsString(StandardCharsets.UTF_8).contains("scores"));
    }

    @Test
    void unknownRepeatedOrTooManyCriteriaAre400() throws Exception {
        assertTrue(message400("/combinations", "\"criteria\":[\"days\",\"fama\"]").contains("'fama'"));
        assertTrue(message400("/combinations", "\"criteria\":[\"days\",\"days\"]").contains("repetido"));
        assertTrue(message400("/combinations", "\"criteria\":[\"Days\"]").contains("desconocido"));
        assertTrue(message400("/alternatives", "\"criteria\":[\"gaps\",\"gaps\"]").contains("repetido"));
        assertTrue(message400("/combinations", "\"criteria\":[\"days\",\"gaps\",\"avoid\",\"seats\",\"campus_changes\",\"days\"]")
                .contains("criteria"));
        assertEquals(400, send("/combinations", "\"criteria\":[null]").getStatus());
    }

    @Test
    void alternativesCarryScoresAfterTheDistance() throws Exception {
        JsonNode body = ok("/alternatives",
                "\"selection\":{\"MAT\":\"MAT-A\",\"FIS\":\"FIS-A\"},\"criteria\":[\"days\",\"seats\"]");
        JsonNode first = body.get("alternatives").get(0);
        assertEquals(0, first.get("distance").asInt());
        assertEquals(1, first.get("scores").get("days").asInt());
        assertEquals(2, first.get("scores").get("seats").asInt());
        assertEquals(2, body.get("alternatives").get(1).get("scores").get("days").asInt());
    }
}
