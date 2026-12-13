package sched.sdk;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MainTest {

    /** PostgreSQL y SQL Server van dentro del jar; MySQL, MariaDB y Oracle, aparte (ADR 0018). */
    @Test
    void reconoceLosControladoresDelClasspath() {
        assertTrue(Main.hayControlador("jdbc:postgresql://db:5432/universidad"));
        assertTrue(Main.hayControlador("jdbc:sqlserver://db:1433;databaseName=universidad"));
    }

    @Test
    void avisaCuandoNoHayControlador() {
        assertFalse(Main.hayControlador("jdbc:basequenoexiste://db/universidad"));
    }
}
