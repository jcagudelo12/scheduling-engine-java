package sched.sdk.adaptadores.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import sched.sdk.aplicacion.FuenteAcademica.FuenteNoDisponible;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Franja;

/**
 * Lee las vistas reales de la universidad simulada (university/db/*.sql) en un PostgreSQL de verdad, con el rol de
 * solo lectura. Se salta limpiamente si no hay Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
class FuentePostgresTest {

    private static final Path SQL = Path.of("..", "university", "db");
    private static GenericContainer<?> postgres;
    private static String url;

    @BeforeAll
    static void arrancar() throws Exception {
        postgres = new GenericContainer<>("postgres:17.6-alpine")
                .withEnv("POSTGRES_USER", "universidad")
                .withEnv("POSTGRES_PASSWORD", "admin-clave")
                .withEnv("POSTGRES_DB", "universidad")
                .withExposedPorts(5432)
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2));
        postgres.start();
        url = "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/universidad";

        try (Connection c = DriverManager.getConnection(url, "universidad", "admin-clave"); Statement s = c.createStatement()) {
            s.execute(Files.readString(SQL.resolve("001_esquema.sql")));
            s.execute(Files.readString(SQL.resolve("002_vistas_sdk.sql")));
            // El rol de solo lectura que crea university/app/migrar.py, y sus permisos.
            s.execute("CREATE ROLE sdk_lector LOGIN PASSWORD 'lector-clave'");
            s.execute(Files.readString(SQL.resolve("003_permisos.sql")));
            s.execute("INSERT INTO periodos (codigo, activo, max_creditos) VALUES ('2027-1', true, 21), ('2026-2', false, 99)");
            s.execute("INSERT INTO asignaturas (codigo, nombre, creditos) VALUES "
                    + "('MAT1', 'Cálculo', 4), ('FIS1', 'Física', 3), ('SIN-GRUPO', 'Sin grupo', 2), ('VIEJA', 'Vieja', 5)");
            s.execute("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, jornada, sede) VALUES "
                    + "('MAT1-1', 'MAT1', '2027-1', 30, 12, 'diurna', 'Norte'), "
                    + "('FIS1-1', 'FIS1', '2027-1', 25, 25, NULL, NULL), "
                    + "('SIN-HORARIO', 'FIS1', '2027-1', 25, 25, NULL, NULL), "
                    + "('VIEJA-1', 'VIEJA', '2026-2', 25, 25, NULL, NULL)");
            s.execute("INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES "
                    + "('MAT1-1', 3, '10:30', '12:00'), ('MAT1-1', 1, '08:00', '10:00'), "
                    + "('FIS1-1', 5, '00:00', '23:59'), ('VIEJA-1', 2, '08:00', '10:00')");
        }
    }

    @AfterAll
    static void parar() {
        if (postgres != null) {
            postgres.stop();
        }
    }

    private static FuentePostgres fuente(String usuario, String clave) {
        return new FuentePostgres(url, usuario, clave, FuentePostgres.SQL_GRUPOS, FuentePostgres.SQL_ASIGNATURAS,
                FuentePostgres.SQL_REGLAS);
    }

    @Test
    void leeGruposAsignaturasYReglasDelPeriodoActivo() throws Exception {
        FotoCatalogo foto = fuente("sdk_lector", "lector-clave").leer();

        assertEquals(List.of("FIS1-1", "MAT1-1"), List.copyOf(foto.gruposOrdenados().keySet()),
                "sin el grupo sin horario ni el de un periodo inactivo");
        var mat = foto.grupos().get("MAT1-1");
        assertEquals("MAT1", mat.curso());
        assertEquals(30, mat.cupo());
        assertEquals(12, mat.cuposLibres());
        assertEquals("diurna", mat.jornada());
        assertEquals("Norte", mat.sede());
        assertEquals(List.of(new Franja(1, 480, 600), new Franja(3, 630, 720)), mat.franjas(), "una fila por franja, ordenadas");
        var fis = foto.grupos().get("FIS1-1");
        assertNull(fis.jornada());
        assertNull(fis.sede());
        assertEquals(new Franja(5, 0, 1439), fis.franjas().get(0));
        // FIS1 tiene un grupo sin horario pero también uno con horario: cuenta. SIN-GRUPO y VIEJA, no.
        assertEquals(java.util.Map.of("MAT1", 4, "FIS1", 3), foto.creditos());
        assertEquals(21, foto.maxCreditos());
    }

    @Test
    void elRolDeLecturaNoPuedeEscribirNiLeerTablas() throws Exception {
        try (Connection c = DriverManager.getConnection(url, "sdk_lector", "lector-clave"); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.execute("DELETE FROM grupos"));
            assertThrows(SQLException.class, () -> s.executeQuery("SELECT * FROM estudiantes"));
        }
    }

    @Test
    void unaClaveMalaEsFuenteNoDisponible() {
        FuenteNoDisponible e = assertThrows(FuenteNoDisponible.class, () -> fuente("sdk_lector", "mala").leer());
        assertTrue(e.getMessage().contains("base de datos"));
    }

    @Test
    void unaConsultaPropiaConLosMismosNombresDeColumnaFunciona() throws Exception {
        FuentePostgres propia = new FuentePostgres(url, "universidad", "admin-clave",
                "SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute "
                        + "FROM sdk_grupos WHERE section_id = 'MAT1-1'",
                "SELECT course_id, credits FROM sdk_asignaturas WHERE course_id = 'MAT1'",
                "SELECT 7 AS max_credits");
        FotoCatalogo foto = propia.leer();
        assertEquals(List.of("MAT1-1"), List.copyOf(foto.grupos().keySet()));
        assertEquals(7, foto.maxCreditos());
    }
}
