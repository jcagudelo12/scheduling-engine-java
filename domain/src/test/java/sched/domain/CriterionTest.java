package sched.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CriterionTest {

    @Test
    void wireNamesAreTheOnesOfTheHttpApi() {
        assertEquals(List.of("days", "gaps", "avoid", "seats", "campus_changes"),
                Arrays.stream(Criterion.values()).map(Criterion::wireName).toList());
    }

    @Test
    void everyCriterionIsFoundByItsWireName() {
        for (Criterion criterion : Criterion.values()) {
            assertEquals(Optional.of(criterion), Criterion.fromWireName(criterion.wireName()));
        }
    }

    @Test
    void unknownNamesAreNotFound() {
        // Se compara el texto exacto: ni mayúsculas, ni espacios, ni el nombre de la constante con otra forma.
        for (String name : List.of("", "credits", "DAYS", "Days", " days", "days ", "CAMPUS_CHANGES",
                "campus-changes", "campus changes")) {
            assertEquals(Optional.empty(), Criterion.fromWireName(name), "'" + name + "'");
        }
        assertTrue(Criterion.fromWireName(null).isEmpty());
    }

    @Test
    void avoidGoesFirstWhenTheStudentAsksForItAndTheDefaultsDoNotHaveIt() {
        List<Criterion> defaults = List.of(Criterion.SEATS, Criterion.GAPS);
        assertEquals(List.of(Criterion.AVOID, Criterion.SEATS, Criterion.GAPS),
                Criterion.whenAbsent(defaults, true));
        assertEquals(List.of(Criterion.SEATS, Criterion.GAPS), defaults);
    }

    @Test
    void theDefaultsAreKeptWhenThereIsNothingToAvoid() {
        List<Criterion> defaults = List.of(Criterion.SEATS, Criterion.GAPS);
        assertEquals(defaults, Criterion.whenAbsent(defaults, false));
    }

    @Test
    void avoidKeepsItsPlaceWhenTheDefaultsAlreadyHaveIt() {
        List<Criterion> defaults = List.of(Criterion.SEATS, Criterion.AVOID, Criterion.DAYS);
        assertEquals(defaults, Criterion.whenAbsent(defaults, true));
    }

    @Test
    void withoutDefaultsTheListStaysEmpty() {
        assertTrue(Criterion.whenAbsent(List.of(), true).isEmpty());
        assertTrue(Criterion.whenAbsent(List.of(), false).isEmpty());
    }
}
