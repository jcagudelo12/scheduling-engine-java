package sched.adapters.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import sched.application.ApplyLogEntry;
import sched.application.CatalogLogEntry;
import sched.application.CatalogReplica;
import sched.application.GenerateCombinations;
import sched.application.SuggestAlternatives;
import sched.domain.Course;
import sched.domain.CourseId;
import sched.domain.Criterion;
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

/**
 * Orden por defecto "más cupo primero" (ADR 0019) y marca de grupos casi llenos: configurables, y el {@code criteria}
 * explícito siempre gana.
 */
class DefaultCriteriaHttpTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
    private CatalogReplica replica;

    private static Section section(String id, String course, Weekday day, int fromHour, int toHour) {
        return new Section(new SectionId(id), new CourseId(course),
                List.of(TimeSlot.of(day, fromHour * 60, toHour * 60).orElseThrow()), 30, "", "Norte");
    }

    @BeforeEach
    void catalog() throws Exception {
        replica = new CatalogReplica();
        // MAT-A queda con 2 cupos y MAT-B con 9: sin criterios gana MAT-A (menor id); con "más cupo primero", MAT-B.
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(1, List.of(
                new SectionSeats(section("MAT-A", "MAT", Weekday.MONDAY, 8, 10), 2),
                new SectionSeats(section("MAT-B", "MAT", Weekday.TUESDAY, 8, 10), 9),
                new SectionSeats(section("FIS-A", "FIS", Weekday.MONDAY, 12, 14), 8)),
                List.of(new Course(new CourseId("MAT"), 3), new Course(new CourseId("FIS"), 3)),
                EnrollmentRules.NONE));
    }

    private MockMvc engine(QueryDefaults defaults) {
        var solver = new ForwardCheckingSolver();
        return MockMvcBuilders.standaloneSetup(
                        new CombinationsController(new GenerateCombinations(solver, replica, 10), RequestLimits.DEFAULTS, defaults),
                        new AlternativesController(new SuggestAlternatives(solver, replica, 10), RequestLimits.DEFAULTS, defaults))
                .setControllerAdvice(new HttpExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }

    private JsonNode call(MockMvc mvc, String path, String extra) throws Exception {
        String body = "{\"student_id\":\"s1\",\"eligible_courses\":[\"MAT\",\"FIS\"]"
                + (extra.isEmpty() ? "" : "," + extra) + "}";
        var response = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private static String firstMath(JsonNode combinations) {
        return combinations.get("schedules").get(0).get("sections").get(0).get("section_id").asString();
    }

    private static final QueryDefaults MORE_SEATS = QueryDefaults.parse("seats", 2);

    @Test
    void withoutCriteriaTheDefaultPutsTheGroupWithMoreSeatsFirstAndAddsNoScores() throws Exception {
        JsonNode body = call(engine(MORE_SEATS), "/combinations", "");
        assertEquals("MAT-B", firstMath(body));
        assertFalse(body.toString().contains("scores"), "el orden viene del valor por defecto: no se agregan puntajes");
    }

    @Test
    void anEmptyDefaultRestoresTheOldOrderByPenaltyAndIds() throws Exception {
        assertEquals("MAT-A", firstMath(call(engine(QueryDefaults.parse("", 2)), "/combinations", "")));
        assertEquals("MAT-A", firstMath(call(engine(QueryDefaults.NO_DEFAULT_CRITERIA), "/combinations", "")));
    }

    @Test
    void anExplicitCriteriaListAlwaysWinsAndAnEmptyOneMeansNone() throws Exception {
        MockMvc mvc = engine(MORE_SEATS);
        assertEquals("MAT-A", firstMath(call(mvc, "/combinations", "\"criteria\":[]")));
        JsonNode days = call(mvc, "/combinations", "\"criteria\":[\"days\"]");
        assertEquals("MAT-A", firstMath(days), "por días empatan y gana el menor id");
        assertTrue(days.get("schedules").get(0).has("scores"));
        assertEquals("MAT-B", firstMath(call(mvc, "/combinations", "\"criteria\":[\"seats\"]")));
        assertEquals("MAT-B", firstMath(call(mvc, "/combinations", "\"criteria\":null")));
    }

    @Test
    void whatTheStudentAvoidsOutweighsTheDefault() throws Exception {
        // Evita el martes: MAT-B (martes) tiene penalización; "avoid" va antes que "más cupo" aunque MAT-A tenga menos cupo.
        String avoid = "\"avoid\":[{\"day\":\"tuesday\",\"start_minute\":480,\"end_minute\":600}]";
        JsonNode body = call(engine(MORE_SEATS), "/combinations", avoid);
        assertEquals("MAT-A", firstMath(body));
        assertEquals(0, body.get("schedules").get(0).get("penalty").asInt());
        assertFalse(body.toString().contains("scores"));
    }

    @Test
    void alternativesUseTheDefaultAfterTheDistance() throws Exception {
        String selection = "\"selection\":{\"MAT\":\"MAT-A\",\"FIS\":\"FIS-A\"}";
        JsonNode body = call(engine(MORE_SEATS), "/alternatives", selection);
        JsonNode first = body.get("alternatives").get(0);
        assertEquals(0, first.get("distance").asInt(), "la selección propia sigue primero");
        assertEquals("MAT-A", first.get("sections").get(0).get("section_id").asString());
        assertEquals("MAT-B", body.get("alternatives").get(1).get("sections").get(0).get("section_id").asString());
        assertFalse(body.toString().contains("scores"));
        // Sin selección: sin distancia que pese, gana el grupo con más cupo.
        assertEquals("MAT-B", call(engine(MORE_SEATS), "/alternatives", "\"selection\":{}")
                .get("alternatives").get(0).get("sections").get(0).get("section_id").asString());
    }

    @Test
    void groupsCarryTheirSeatsAndTheAlmostFullFlag() throws Exception {
        JsonNode body = call(engine(MORE_SEATS), "/combinations", "");
        JsonNode mathB = body.get("schedules").get(0).get("sections").get(0);
        assertEquals(9, mathB.get("seats_left").asInt());
        assertFalse(mathB.get("almost_full").asBoolean());
        JsonNode mathA = body.get("schedules").get(1).get("sections").get(0);
        assertEquals("MAT-A", mathA.get("section_id").asString());
        assertEquals(2, mathA.get("seats_left").asInt());
        assertTrue(mathA.get("almost_full").asBoolean());
        // También con el orden de siempre (no depende del criterio por defecto) y en /alternatives.
        JsonNode plain = call(engine(QueryDefaults.NO_DEFAULT_CRITERIA), "/combinations", "");
        assertEquals(2, plain.get("schedules").get(0).get("sections").get(0).get("seats_left").asInt());
        JsonNode alternatives = call(engine(MORE_SEATS), "/alternatives",
                "\"selection\":{\"MAT\":\"MAT-A\",\"FIS\":\"FIS-A\"}");
        JsonNode fis = alternatives.get("alternatives").get(0).get("sections").get(1);
        assertEquals("FIS-A", fis.get("section_id").asString());
        assertEquals(8, fis.get("seats_left").asInt());
        assertFalse(fis.get("almost_full").asBoolean());
    }

    @Test
    void theAlmostFullThresholdIsConfigurable() throws Exception {
        JsonNode never = call(engine(QueryDefaults.parse("seats", 0)), "/combinations", "");
        assertFalse(never.get("schedules").get(1).get("sections").get(0).get("almost_full").asBoolean());
        JsonNode wide = call(engine(QueryDefaults.parse("seats", 9)), "/combinations", "");
        assertTrue(wide.get("schedules").get(0).get("sections").get(0).get("almost_full").asBoolean());
    }

    @Test
    void anEnrolledGroupHasNoSeatsFields() throws Exception {
        JsonNode body = call(engine(MORE_SEATS), "/alternatives",
                "\"selection\":{\"MAT\":\"MAT-A\",\"FIS\":\"FIS-A\"},\"enrolled\":[\"MAT-A\"]");
        JsonNode mat = body.get("alternatives").get(0).get("sections").get(0);
        assertEquals("MAT-A", mat.get("section_id").asString());
        assertFalse(mat.has("seats_left"), "el cupo que falta es el del propio estudiante");
        assertFalse(mat.has("almost_full"));
        assertTrue(body.get("alternatives").get(0).get("sections").get(1).has("seats_left"));
    }

    @Test
    void parsesTheConfigurationAndRejectsMistakes() {
        assertEquals(List.of(Criterion.SEATS), QueryDefaults.parse("seats", 2).criteria());
        assertEquals(List.of(Criterion.DAYS, Criterion.SEATS), QueryDefaults.parse(" days , seats ", 2).criteria());
        assertTrue(QueryDefaults.parse("", 2).criteria().isEmpty());
        assertTrue(QueryDefaults.parse(null, 2).criteria().isEmpty());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> QueryDefaults.parse("cupo", 2))
                .getMessage().contains("'cupo'"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> QueryDefaults.parse("seats,seats", 2))
                .getMessage().contains("repetido"));
        assertThrows(IllegalArgumentException.class, () -> QueryDefaults.parse("seats", -1));
    }
}
