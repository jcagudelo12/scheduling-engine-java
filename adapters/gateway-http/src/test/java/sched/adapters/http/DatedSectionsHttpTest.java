package sched.adapters.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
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
import sched.domain.CourseId;
import sched.domain.DateRange;
import sched.domain.EnrollmentRules;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.solver.ForwardCheckingSolver;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/** {@code start_date} y {@code end_date} en las respuestas (ADR 0025): solo en los grupos que los tienen. */
class DatedSectionsHttpTest {

    private static final String BODY = "{\"student_id\":\"s1\",\"eligible_courses\":[\"MAT\"]}";

    private static MockMvc engine(DateRange dates) throws Exception {
        CatalogReplica replica = new CatalogReplica();
        Section section = new Section(new SectionId("MAT-01"), new CourseId("MAT"),
                List.of(TimeSlot.of(Weekday.MONDAY, 420, 540).orElseThrow()), 30, "", "", dates);
        new ApplyLogEntry(replica).execute(new CatalogLogEntry.Snapshot(
                1, List.of(new SectionSeats(section, 9)), List.of(), EnrollmentRules.NONE));
        JsonMapper mapper = JsonMapper.builder().propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
        ForwardCheckingSolver solver = new ForwardCheckingSolver();
        return MockMvcBuilders.standaloneSetup(
                        new CombinationsController(new GenerateCombinations(solver, replica, 10)),
                        new AlternativesController(new SuggestAlternatives(solver, replica, 5)))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                .build();
    }

    private static String send(MockMvc mvc, String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** El primer grupo de la respuesta, tal como viaja. */
    private static String sectionJson(String response) {
        int from = response.indexOf("{\"section_id\"");
        // Tras el grupo se cierra la lista de grupos de la combinación.
        return response.substring(from, response.indexOf("}]", response.indexOf("}]", from) + 2) + 1);
    }

    @Test
    void withoutDatesTheSectionIsWrittenAsBefore() throws Exception {
        MockMvc mvc = engine(null);
        String expected = "{\"section_id\":\"MAT-01\",\"course_id\":\"MAT\",\"slots\":[{\"day\":\"monday\","
                + "\"start_minute\":420,\"end_minute\":540}],\"shift\":null,\"campus\":null,\"seats_left\":9,"
                + "\"almost_full\":false}";
        assertEquals(expected, sectionJson(send(mvc, "/combinations", BODY)));
        assertEquals(expected, sectionJson(send(mvc, "/alternatives",
                BODY.replace("}", ",\"selection\":{}}"))));
    }

    @Test
    void withDatesBothAreAddedAtTheEnd() throws Exception {
        MockMvc mvc = engine(new DateRange(LocalDate.parse("2027-02-01"), LocalDate.parse("2027-03-07")));
        for (String response : List.of(send(mvc, "/combinations", BODY),
                send(mvc, "/alternatives", BODY.replace("}", ",\"selection\":{}}")))) {
            assertEquals(true, sectionJson(response).endsWith(
                    "\"almost_full\":false,\"start_date\":\"2027-02-01\",\"end_date\":\"2027-03-07\"}"), response);
        }
    }
}
