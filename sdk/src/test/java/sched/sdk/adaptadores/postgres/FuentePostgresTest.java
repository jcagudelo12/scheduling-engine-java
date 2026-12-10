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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import sched.sdk.aplicacion.FuenteAcademica.FuenteNoDisponible;
import sched.sdk.aplicacion.OrigenIncremental.Huellas;
import sched.sdk.aplicacion.OrigenIncremental.LecturaCambios;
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
            s.execute(Files.readString(SQL.resolve("004_lectura_incremental.sql")));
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

    // ---- Lectura incremental ----

    private static void admin(String... sentencias) throws SQLException {
        try (Connection c = DriverManager.getConnection(url, "universidad", "admin-clave"); Statement s = c.createStatement()) {
            for (String sql : sentencias) {
                s.execute(sql);
            }
        }
    }

    private static Huellas huellas() throws Exception {
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            return f.leerCompleta().huellas();
        }
    }

    @Test
    void laLecturaIncrementalSoloTraeLosGruposModificadosDespuesDeLaMarca() throws Exception {
        admin("UPDATE grupos SET actualizado_en = now() - interval '1 hour' WHERE codigo = 'MAT1-1'",
                "UPDATE grupos SET actualizado_en = now() WHERE codigo = 'FIS1-1'");
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            LecturaCambios recientes = f.leerCambios(Instant.now().minus(Duration.ofMinutes(10)));
            assertEquals(java.util.Set.of("FIS1-1"), recientes.idsLeidos());
            assertEquals(java.util.Set.of("FIS1-1"), recientes.grupos().keySet());
            assertEquals(2, recientes.filas(), "la fila de huellas y el grupo");

            LecturaCambios todos = f.leerCambios(Instant.now().minus(Duration.ofHours(2)));
            assertEquals(java.util.Set.of("FIS1-1", "MAT1-1"), todos.idsLeidos(), "con el horario completo de cada uno");
            assertEquals(2, todos.grupos().get("MAT1-1").franjas().size());

            assertTrue(f.leerCambios(Instant.now().plus(Duration.ofHours(1))).idsLeidos().isEmpty());
        }
    }

    @Test
    void sinHuellasLaLecturaDeCambiosTraeLosMismosGruposYLaMarcaPeroSinCalcularLaHuella() throws Exception {
        admin("UPDATE grupos SET actualizado_en = now() WHERE codigo = 'FIS1-1'");
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            Instant desde = Instant.now().minus(Duration.ofMinutes(10));
            LecturaCambios con = f.leerCambios(desde, true);
            LecturaCambios sin = f.leerCambios(desde, false);

            assertNull(sin.huellas());
            assertEquals(f.leerCompleta().huellas(), con.huellas());
            assertEquals(con.idsLeidos(), sin.idsLeidos());
            assertEquals(con.grupos(), sin.grupos());
            assertEquals(con.filas(), sin.filas(), "la fila de huellas o la de la hora");
            assertTrue(Duration.between(sin.marca(), Instant.now()).abs().compareTo(Duration.ofSeconds(30)) < 0,
                    "la marca es la hora de la base aunque no haya huellas");
            // Y la conexión sigue sirviendo después de una lectura sin huellas.
            assertEquals(con.huellas(), f.leerCambios(desde, true).huellas());
        }
    }

    @Test
    void conHuellaCadaSeisSegundosElLectorSigueLosCambiosDeCupoYVeLosBorradosAlTocarLaHuella() throws Exception {
        admin("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('H-BORRAR', 'FIS1', '2027-1', 5, 5)",
                "INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES ('H-BORRAR', 2, '08:00', '10:00')");
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            var hora = new Instant[] {Instant.now()};   // reloj simulado: cada ciclo avanza 2 s
            var reloj = new sched.sdk.aplicacion.Reloj() {
                public Instant ahora() { return hora[0]; }
                public void dormir(Duration d) { }
            };
            var contador = new int[2];   // calculadas, omitidas
            var lector = new sched.sdk.aplicacion.LectorIncremental(f, reloj, Duration.ofSeconds(10), Duration.ZERO, Duration.ofSeconds(6))
                    .conMetricas(new sched.sdk.aplicacion.Metricas() {
                        @Override
                        public void huella(boolean calculada) {
                            contador[calculada ? 0 : 1]++;
                        }
                    });
            assertTrue(lector.leer().grupos().containsKey("H-BORRAR"));          // completa (con huellas)

            admin("DELETE FROM grupos WHERE codigo = 'H-BORRAR'", "UPDATE grupos SET cupo_libre = 7 WHERE codigo = 'FIS1-1'",
                    "UPDATE grupos SET actualizado_en = now() WHERE codigo = 'FIS1-1'");
            hora[0] = hora[0].plusSeconds(2);
            var ciclo1 = lector.leer();                                           // incremental sin huella
            assertEquals(7, ciclo1.grupos().get("FIS1-1").cuposLibres(), "el cupo se ve en el acto");
            assertTrue(ciclo1.grupos().containsKey("H-BORRAR"), "el borrado aún no");
            hora[0] = hora[0].plusSeconds(2);
            assertTrue(lector.leer().grupos().containsKey("H-BORRAR"));         // ciclo 2: tampoco
            hora[0] = hora[0].plusSeconds(2);
            assertTrue(!lector.leer().grupos().containsKey("H-BORRAR"), "ciclo 3: toca la huella y se ve el borrado");
            assertEquals("completa", lector.infoUltimaLectura().modo());
            assertEquals(3, contador[0], "calculadas: la lectura completa inicial, el ciclo 3 y la lectura completa que provoca");
            assertEquals(2, contador[1], "omitidas: los ciclos 1 y 2");
        }
    }

    @Test
    void laMarcaEsLaHoraDeLaBaseYNoLaDeEsteEquipo() throws Exception {
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            Instant marca = f.leerCompleta().marca();
            assertTrue(Duration.between(marca, Instant.now()).abs().compareTo(Duration.ofSeconds(30)) < 0);
            assertEquals(f.leerCambios(Instant.EPOCH).huellas(), f.leerCompleta().huellas());
        }
    }

    @Test
    void laHuellaCambiaAlInsertarOBorrarUnGrupoYAlCambiarCreditosOReglas() throws Exception {
        Huellas base = huellas();
        assertEquals(2, base.grupos(), "MAT1-1 y FIS1-1: sin horario o de otro periodo no cuentan");
        assertEquals(21, base.maxCreditos());

        // Alta de un grupo (con horario): cambia el conteo y la huella de identificadores, no la de créditos.
        admin("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('H-NUEVO', 'FIS1', '2027-1', 5, 5)",
                "INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES ('H-NUEVO', 2, '08:00', '10:00')");
        Huellas conAlta = huellas();
        assertEquals(3, conAlta.grupos());
        assertTrue(!conAlta.mismosGrupos(base) && conAlta.mismasReglas(base));

        // Un cambio de cupo NO mueve la huella (solo mira identificadores).
        admin("UPDATE grupos SET cupo_libre = 4 WHERE codigo = 'H-NUEVO'");
        assertEquals(conAlta, huellas());

        // Baja: vuelve a la huella original (es una huella de conjunto, no de historia).
        admin("DELETE FROM grupos WHERE codigo = 'H-NUEVO'");
        assertEquals(base, huellas());

        // Créditos y tope.
        admin("UPDATE asignaturas SET creditos = 6 WHERE codigo = 'MAT1'");
        Huellas conCreditos = huellas();
        assertTrue(!conCreditos.mismasReglas(base) && conCreditos.mismosGrupos(base));
        admin("UPDATE asignaturas SET creditos = 4 WHERE codigo = 'MAT1'",
                "UPDATE periodos SET max_creditos = 22 WHERE activo");
        Huellas conTope = huellas();
        assertEquals(22, conTope.maxCreditos());
        assertEquals(base.huellaCreditos(), conTope.huellaCreditos());
        admin("UPDATE periodos SET max_creditos = 21 WHERE activo");
        assertEquals(base, huellas());
    }

    @Test
    void quitarElHorarioDeUnGrupoLoSacaDeLaHuella() throws Exception {
        Huellas base = huellas();
        try (Connection c = DriverManager.getConnection(url, "universidad", "admin-clave"); Statement s = c.createStatement()) {
            s.execute("CREATE TEMP TABLE respaldo AS SELECT * FROM horarios WHERE grupo = 'FIS1-1'");
            s.execute("DELETE FROM horarios WHERE grupo = 'FIS1-1'");
            assertEquals(base.grupos() - 1, huellas().grupos());
            s.execute("INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) SELECT grupo, dia, hora_inicio, hora_fin FROM respaldo");
        }
        assertEquals(base, huellas());
    }

    @Test
    void elRolDeLecturaLeeLasVistasNuevasYNadaMas() throws Exception {
        try (Connection c = DriverManager.getConnection(url, "sdk_lector", "lector-clave"); Statement s = c.createStatement()) {
            assertTrue(s.executeQuery("SELECT * FROM sdk_grupos_cambios").next());
            assertTrue(s.executeQuery("SELECT * FROM sdk_huellas").next());
            assertThrows(SQLException.class, () -> s.executeQuery("SELECT actualizado_en FROM grupos"));
        }
        try (Connection c = DriverManager.getConnection(url, "sdk_lector", "lector-clave"); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.execute("DELETE FROM grupos"));
        }
    }

    @Test
    void laConexionSeReutilizaEntreLecturas() throws Exception {
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            for (int i = 0; i < 5; i++) {
                f.leer();
                f.leerCambios(Instant.now());
            }
            assertEquals(1, f.conexionesAbiertas());
        }
    }

    @Test
    void laConexionSeIdentificaYTieneTiempoMaximoPorConsulta() throws Exception {
        try (FuentePostgres f = new FuentePostgres(url, "sdk_lector", "lector-clave", FuentePostgres.SQL_GRUPOS,
                FuentePostgres.SQL_ASIGNATURAS, FuentePostgres.SQL_REGLAS, FuentePostgres.SQL_CAMBIOS,
                FuentePostgres.SQL_HUELLAS, 1234)) {
            f.leer();
            try (Connection c = DriverManager.getConnection(url, "universidad", "admin-clave"); Statement s = c.createStatement();
                 var r = s.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE application_name = 'sched-sdk' AND usename = 'sdk_lector'")) {
                r.next();
                assertTrue(r.getInt(1) >= 1);
            }
        }
        // El tiempo máximo hace fallar (y no colgar) una consulta lenta.
        try (FuentePostgres lenta = new FuentePostgres(url, "sdk_lector", "lector-clave",
                "SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute "
                        + "FROM sdk_grupos, (SELECT pg_sleep(3)) x",
                FuentePostgres.SQL_ASIGNATURAS, FuentePostgres.SQL_REGLAS, FuentePostgres.SQL_CAMBIOS,
                FuentePostgres.SQL_HUELLAS, 500)) {
            FuenteNoDisponible e = assertThrows(FuenteNoDisponible.class, lenta::leer);
            assertTrue(e.getMessage().contains("statement timeout"), e.getMessage());
        }
    }

    @Test
    void siSeCaeLaConexionSeReabreSolaYLaLecturaSigue() throws Exception {
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            assertEquals(2, f.leer().grupos().size());
            admin("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE usename = 'sdk_lector'");
            assertEquals(2, f.leer().grupos().size(), "reabre y reintenta en el mismo ciclo");
            assertEquals(2, f.conexionesAbiertas());
            admin("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE usename = 'sdk_lector'");
            assertEquals(2, f.leerCambios(Instant.EPOCH).idsLeidos().size());
            assertEquals(3, f.conexionesAbiertas());
        }
    }

    @Test
    void cuentaLasReconexionesYGuardaCuandoSeModificoCadaGrupoLeido() throws Exception {
        int[] reconexiones = {0};
        sched.sdk.aplicacion.Metricas metricas = new sched.sdk.aplicacion.Metricas() {
            @Override
            public void reconexionJdbc() {
                reconexiones[0]++;
            }
        };
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave").conMetricas(metricas)) {
            Instant antes = Instant.now().minusSeconds(5);
            LecturaCambios c = f.leerCambios(Instant.EPOCH);
            assertEquals(0, reconexiones[0], "la primera conexión no es una reconexión");
            for (String id : c.idsLeidos()) {
                Instant modificado = f.modificadoEn(id);
                assertTrue(modificado != null && modificado.isAfter(antes.minusSeconds(3600)), id + " -> " + modificado);
            }
            assertNull(f.modificadoEn("no-existe"));
            admin("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE usename = 'sdk_lector'");
            f.leerCambios(Instant.EPOCH);
            assertEquals(1, reconexiones[0]);
        }
    }

    @Test
    void sinMetricasNoSeGuardanMarcasPorGrupo() throws Exception {
        try (FuentePostgres f = fuente("sdk_lector", "lector-clave")) {
            LecturaCambios c = f.leerCambios(Instant.EPOCH);
            assertTrue(c.idsLeidos().size() > 0);
            c.idsLeidos().forEach(id -> assertNull(f.modificadoEn(id)));
        }
    }
}
