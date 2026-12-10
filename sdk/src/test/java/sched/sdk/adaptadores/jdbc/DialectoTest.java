package sched.sdk.adaptadores.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class DialectoTest {

    @Test
    void laUrlDecideElDialecto() {
        assertEquals(Dialecto.POSTGRESQL, Dialecto.desdeUrl("jdbc:postgresql://h:5432/u"));
        assertEquals(Dialecto.MYSQL, Dialecto.desdeUrl("jdbc:mysql://h/u"));
        assertEquals(Dialecto.MYSQL, Dialecto.desdeUrl("JDBC:MariaDB://h/u"));
        assertEquals(Dialecto.SQLSERVER, Dialecto.desdeUrl("jdbc:sqlserver://h;databaseName=u"));
        assertEquals(Dialecto.ORACLE, Dialecto.desdeUrl("jdbc:oracle:thin:@//h:1521/s"));
        assertNull(Dialecto.desdeUrl("jdbc:h2:mem:x"));
    }

    @Test
    void elNombreDecideElDialectoConAlias() {
        assertEquals(Dialecto.POSTGRESQL, Dialecto.desdeNombre("postgres"));
        assertEquals(Dialecto.MYSQL, Dialecto.desdeNombre(" MariaDB "));
        assertEquals(Dialecto.SQLSERVER, Dialecto.desdeNombre("mssql"));
        assertEquals(Dialecto.ORACLE, Dialecto.desdeNombre("oracle"));
        assertThrows(IllegalArgumentException.class, () -> Dialecto.desdeNombre("db2"));
    }

    @Test
    void todasLasBasesTienenSuHoraDelServidorYSoloPostgresqlTieneHuellaEnSql() {
        for (Dialecto d : Dialecto.values()) {
            assertTrue(d.sqlAhora().contains("db_now"), d.name());
            assertEquals(d == Dialecto.POSTGRESQL, d.sqlHuellas() != null, d.name());
        }
        assertTrue(Dialecto.ORACLE.sqlAhora().contains("dual"), "Oracle exige FROM dual");
    }

    @Test
    void reconoceLosErroresDeConexionDeCadaBase() {
        assertTrue(Dialecto.POSTGRESQL.esFalloDeConexion(new SQLException("x", "57P01")));
        assertTrue(Dialecto.POSTGRESQL.esFalloDeConexion(new SQLException("x", "08006")));
        assertFalse(Dialecto.POSTGRESQL.esFalloDeConexion(new SQLException("x", "42P01")), "tabla inexistente");
        assertTrue(Dialecto.MYSQL.esFalloDeConexion(new SQLException("x", "08S01")));
        assertTrue(Dialecto.MYSQL.esFalloDeConexion(new SQLException("Connection was killed", "70100", 1927)));
        assertFalse(Dialecto.MYSQL.esFalloDeConexion(new SQLException("x", "42S02", 1146)));
        assertTrue(Dialecto.SQLSERVER.esFalloDeConexion(new SQLException("x", "08S01")));
        assertTrue(Dialecto.SQLSERVER.esFalloDeConexion(new SQLException("x", null, 596)));
        assertFalse(Dialecto.SQLSERVER.esFalloDeConexion(new SQLException("x", "S0002", 208)));
        assertTrue(Dialecto.ORACLE.esFalloDeConexion(new SQLException("ORA-03113", "08000", 3113)));
        assertTrue(Dialecto.ORACLE.esFalloDeConexion(new SQLException("ORA-00028", "72000", 28)));
        assertFalse(Dialecto.ORACLE.esFalloDeConexion(new SQLException("ORA-00942", "42000", 942)));
    }

    @Test
    void laHuellaNoDependeDelOrdenYDetectaCambios() {
        long a = Huella.de("MAT1-1") + Huella.de("FIS1-1") + Huella.de("QUI1-1");
        long b = Huella.de("QUI1-1") + Huella.de("MAT1-1") + Huella.de("FIS1-1");
        assertEquals(a, b);
        assertNotEquals(a, Huella.de("MAT1-1") + Huella.de("FIS1-1"));
        assertNotEquals(Huella.de("MAT1", 4), Huella.de("MAT1", 5));
        assertNotEquals(Huella.de("MAT1", 4), Huella.de("MAT2", 4));
        assertNotEquals(Huella.de("ab"), Huella.de("ba"));
    }
}
