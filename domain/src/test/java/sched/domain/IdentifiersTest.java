package sched.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class IdentifiersTest {

    @Test
    void acceptsAsciiLettersDigitsAndThreeSymbolsUpToTheLimit() {
        assertTrue(Identifiers.isSafe("azAZ09._-", 64));
        assertTrue(Identifiers.isSafe("a".repeat(64), 64));
    }

    @Test
    void rejectsEmptyAndTooLong() {
        assertFalse(Identifiers.isSafe("", 64));
        assertFalse(Identifiers.isSafe("a".repeat(65), 64));
    }

    @Test
    void rejectsAnyOtherCharacter() {
        for (String value : List.of("a b", " ", "a\n", "a/b", "a:b", "año", "a@b", "a[b", "a`b", "a{b", "\uD83D\uDE00")) {
            assertFalse(Identifiers.isSafe(value, 64), value);
            assertFalse(Identifiers.hasOnlySafeChars(value), value);
        }
    }
}
