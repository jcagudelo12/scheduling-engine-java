package sched.sdk.adaptadores.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import sched.sdk.aplicacion.FuenteAcademica.FuenteNoDisponible;
import sched.sdk.aplicacion.OrigenIncremental.Huellas;
import sched.sdk.aplicacion.OrigenIncremental.LecturaCambios;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Franja;

/**
 * El contrato del SDK con la base de la universidad, probado con una base REAL en un contenedor (ADR 0016). Cada base
 * (PostgreSQL, MySQL, MariaDB, SQL Server, Oracle) hereda ESTAS MISMAS pruebas con los mismos datos y debe dar el mismo
 * catálogo; solo cambia cómo se arranca la base, su esquema y cómo se "mata" una conexión. Se saltan sin Docker.
 *
 * <p>Los datos: periodo activo 2027-1 (tope 21) y uno inactivo; MAT1 (4 créditos) y FIS1 (3); un grupo sin horario, otro de
 * un periodo inactivo, una asignatura sin grupos (que no deben salir). Los grupos sin horario marcados a propósito
 * (columna {@code no_schedule}, ADR 0022) los crea y borra cada prueba que los usa.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class FuenteJdbcContratoTest {

    static final ZoneId UTC = ZoneOffset.UTC;

    // ---- Lo que cambia entre bases ----

    abstract Dialecto dialecto();

    /** Arranca el contenedor, crea el esquema y el usuario de solo lectura (sin datos). */
    abstract void crearBase() throws Exception;

    abstract void pararBase();

    abstract String url();

    abstract String usuarioAdmin();

    abstract String claveAdmin();

    String usuarioLector() {
        return "sdk_lector";
    }

    abstract String claveLector();

    /** Cierra desde el servidor todas las conexiones del usuario de lectura (como hace un reinicio o un DBA). */
    abstract void matarConexionesDelLector() throws Exception;

    /** Una consulta de grupos que tarda varios segundos (para probar el tiempo máximo), o {@code null} si no se sabe hacer. */
    String sqlGruposLento() {
        return null;
    }

    /** Ajustes de la conexión de administración (p. ej. la zona horaria de la sesión). */
    void iniciarAdmin(Connection c) throws SQLException {
    }

    /** El literal verdadero/falso de la columna {@code periodos.activo}. */
    String literal(boolean valor) {
        return valor ? "1" : "0";
    }

    /** El literal de una fecha (AAAA-MM-DD) en una sentencia de esta base. */
    String fecha(String iso) {
        return "'" + iso + "'";
    }

    /** Como {@link #fecha}, con hora del día en las bases cuyo DATE la guarda (Oracle). */
    String fechaConHora(String iso) {
        return fecha(iso);
    }

    /** Los modos de calcular la huella que esta base admite: {@code true} = en Java (todas); {@code false} = con SQL (solo PostgreSQL). */
    Stream<Boolean> modosDeHuella() {
        return dialecto().sqlHuellas() == null ? Stream.of(true) : Stream.of(false, true);
    }

    // ---- Preparación ----

    @BeforeAll
    void arrancar() throws Exception {
        crearBase();
        admin("INSERT INTO periodos (codigo, activo, max_creditos) VALUES ('2027-1', " + literal(true) + ", 21)",
                "INSERT INTO periodos (codigo, activo, max_creditos) VALUES ('2026-2', " + literal(false) + ", 99)",
                "INSERT INTO asignaturas (codigo, nombre, creditos) VALUES ('MAT1', 'Cálculo', 4)",
                "INSERT INTO asignaturas (codigo, nombre, creditos) VALUES ('FIS1', 'Física', 3)",
                "INSERT INTO asignaturas (codigo, nombre, creditos) VALUES ('SIN-GRUPO', 'Sin grupo', 2)",
                "INSERT INTO asignaturas (codigo, nombre, creditos) VALUES ('VIEJA', 'Vieja', 5)",
                "INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, jornada, sede) "
                        + "VALUES ('MAT1-1', 'MAT1', '2027-1', 30, 12, 'diurna', 'Norte')",
                "INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('FIS1-1', 'FIS1', '2027-1', 25, 25)",
                "INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('SIN-HORARIO', 'FIS1', '2027-1', 25, 25)",
                "INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('VIEJA-1', 'VIEJA', '2026-2', 25, 25)",
                horario("MAT1-1", 3, "10:30", "12:00"), horario("MAT1-1", 1, "08:00", "10:00"),
                horario("FIS1-1", 5, "00:00", "23:59"), horario("VIEJA-1", 2, "08:00", "10:00"));
    }

    @AfterAll
    void parar() {
        pararBase();
    }

    static String horario(String grupo, int dia, String inicio, String fin) {
        return "INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES ('" + grupo + "', " + dia + ", '" + inicio
                + "', '" + fin + "')";
    }

    // ---- Utilidades ----

    final Connection conectarAdmin() throws SQLException {
        Connection c = DriverManager.getConnection(url(), usuarioAdmin(), claveAdmin());
        iniciarAdmin(c);
        return c;
    }

    final void admin(String... sentencias) throws SQLException {
        try (Connection c = conectarAdmin(); Statement s = c.createStatement()) {
            for (String sql : sentencias) {
                s.execute(sql);
            }
        }
    }

    /** Ejecuta un script de esquema: sentencias separadas por ";" y comentarios "--" (sin PL/SQL ni GO). */
    static void ejecutarScript(Connection c, Path archivo, Map<String, String> sustituciones) throws Exception {
        String texto = Files.readString(archivo);
        for (var e : sustituciones.entrySet()) {
            texto = texto.replace(e.getKey(), e.getValue());
        }
        StringBuilder sinComentarios = new StringBuilder();
        for (String linea : texto.split("\n")) {
            int i = linea.indexOf("--");
            sinComentarios.append(i >= 0 ? linea.substring(0, i) : linea).append('\n');
        }
        try (Statement s = c.createStatement()) {
            for (String sentencia : sinComentarios.toString().split(";")) {
                if (!sentencia.isBlank()) {
                    s.execute(sentencia.strip());
                }
            }
        }
    }

    final void marcar(String codigo, Instant cuando) throws SQLException {
        try (Connection c = conectarAdmin();
             PreparedStatement p = c.prepareStatement("UPDATE grupos SET actualizado_en = ? WHERE codigo = ?")) {
            dialecto().fijarMarca(p, 1, cuando, UTC);
            p.setString(2, codigo);
            p.executeUpdate();
        }
    }

    /** Pone {@code actualizado_en} con la hora de la propia base (la misma expresión que usa el SDK para su marca). */
    final void marcarAhora(String codigo) throws SQLException {
        admin("UPDATE grupos SET actualizado_en = (" + dialecto().sqlAhora() + ") WHERE codigo = '" + codigo + "'");
    }

    final FuenteJdbc fuente(boolean huellasEnJava) {
        return fuente(UTC, huellasEnJava);
    }

    final FuenteJdbc fuente(ZoneId zona, boolean huellasEnJava) {
        return new FuenteJdbc(url(), usuarioLector(), claveLector(), dialecto(), zona, FuenteJdbc.SQL_GRUPOS,
                FuenteJdbc.SQL_ASIGNATURAS, FuenteJdbc.SQL_REGLAS, FuenteJdbc.SQL_CAMBIOS,
                huellasEnJava ? null : dialecto().sqlHuellas(), dialecto().sqlAhora(), FuenteJdbc.TIEMPO_CONSULTA_MS);
    }

    /** La fuente con la huella que la base prefiere (la de por defecto). */
    final FuenteJdbc fuente() {
        return fuente(dialecto().sqlHuellas() == null);
    }

    private Huellas huellas(boolean enJava) throws Exception {
        try (FuenteJdbc f = fuente(enJava)) {
            return f.leerCompleta().huellas();
        }
    }

    // ---- Lectura completa ----

    @Test
    void leeGruposAsignaturasYReglasDelPeriodoActivo() throws Exception {
        FotoCatalogo foto = fuente().leer();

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
        assertEquals(Map.of("MAT1", 4, "FIS1", 3), foto.creditos());
        assertEquals(21, foto.maxCreditos());
    }

    /** El catálogo publicado debe ser idéntico en las cinco bases: mismo contenido exacto, no solo "parecido". */
    @Test
    void elCatalogoEsExactamenteElMismoEnTodasLasBases() throws Exception {
        var esperado = new sched.sdk.dominio.ConstructorDeFoto();
        esperado.agregar(new sched.sdk.dominio.FilaGrupo("MAT1-1", "MAT1", 30, 12, "diurna", "Norte", 3, 630, 720));
        esperado.agregar(new sched.sdk.dominio.FilaGrupo("MAT1-1", "MAT1", 30, 12, "diurna", "Norte", 1, 480, 600));
        esperado.agregar(new sched.sdk.dominio.FilaGrupo("FIS1-1", "FIS1", 25, 25, null, null, 5, 0, 1439));
        esperado.agregarCreditos("MAT1", 4);
        esperado.agregarCreditos("FIS1", 3);
        esperado.maxCreditos(21);
        FotoCatalogo foto = fuente().leer();
        assertEquals(esperado.construir(), foto);
        // La lectura completa con huellas (la del lector incremental) da la misma foto.
        assertEquals(foto, fuente().leerCompleta().foto());
    }

    @Test
    void elUsuarioDeLecturaNoPuedeEscribirNiLeerTablas() throws Exception {
        try (Connection c = DriverManager.getConnection(url(), usuarioLector(), claveLector()); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.execute("DELETE FROM grupos"));
            assertThrows(SQLException.class, () -> s.executeQuery("SELECT * FROM periodos"));
            assertThrows(SQLException.class, () -> s.executeQuery("SELECT actualizado_en FROM grupos"));
            assertTrue(s.executeQuery("SELECT * FROM sdk_grupos_cambios").next());
        }
    }

    @Test
    void unaClaveMalaEsFuenteNoDisponible() {
        FuenteJdbc mala = new FuenteJdbc(url(), usuarioLector(), "mala", dialecto(), UTC, FuenteJdbc.SQL_GRUPOS,
                FuenteJdbc.SQL_ASIGNATURAS, FuenteJdbc.SQL_REGLAS, FuenteJdbc.SQL_CAMBIOS, null, dialecto().sqlAhora(), 5000);
        FuenteNoDisponible e = assertThrows(FuenteNoDisponible.class, mala::leer);
        assertTrue(e.getMessage().contains("base de datos"));
    }

    @Test
    void unaConsultaPropiaConLosMismosNombresDeColumnaFunciona() throws Exception {
        FuenteJdbc propia = new FuenteJdbc(url(), usuarioLector(), claveLector(), dialecto(), UTC,
                "SELECT section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute "
                        + "FROM sdk_grupos WHERE section_id = 'MAT1-1'",
                "SELECT course_id, credits FROM sdk_asignaturas WHERE course_id = 'MAT1'",
                "SELECT max_credits * 0 + 7 AS max_credits FROM sdk_reglas", FuenteJdbc.SQL_CAMBIOS, null,
                dialecto().sqlAhora(), 5000);
        FotoCatalogo foto = propia.leer();
        assertEquals(List.of("MAT1-1"), List.copyOf(foto.grupos().keySet()));
        assertEquals(7, foto.maxCreditos());
        // Las huellas en Java salen de esas mismas consultas propias.
        assertEquals(1, propia.leerCompleta().huellas().grupos());
    }

    // ---- Lectura incremental ----

    @Test
    void laLecturaIncrementalSoloTraeLosGruposModificadosDespuesDeLaMarca() throws Exception {
        marcar("MAT1-1", Instant.now().minus(Duration.ofHours(1)));
        marcarAhora("FIS1-1");
        try (FuenteJdbc f = fuente()) {
            LecturaCambios recientes = f.leerCambios(Instant.now().minus(Duration.ofMinutes(10)));
            assertEquals(Set.of("FIS1-1"), recientes.idsLeidos());
            assertEquals(Set.of("FIS1-1"), recientes.grupos().keySet());
            assertTrue(recientes.filas() >= 2, "al menos la hora y el grupo");

            LecturaCambios todos = f.leerCambios(Instant.now().minus(Duration.ofHours(2)));
            assertEquals(Set.of("FIS1-1", "MAT1-1"), todos.idsLeidos(), "con el horario completo de cada uno");
            assertEquals(2, todos.grupos().get("MAT1-1").franjas().size());

            assertTrue(f.leerCambios(Instant.now().plus(Duration.ofHours(1))).idsLeidos().isEmpty());
        }
    }

    @ParameterizedTest(name = "huellas en Java = {0}")
    @MethodSource("modosDeHuella")
    void sinHuellasLaLecturaDeCambiosTraeLosMismosGruposYLaMarcaPeroSinCalcularLaHuella(boolean enJava) throws Exception {
        marcarAhora("FIS1-1");
        try (FuenteJdbc f = fuente(enJava)) {
            Instant desde = Instant.now().minus(Duration.ofMinutes(10));
            LecturaCambios con = f.leerCambios(desde, true);
            LecturaCambios sin = f.leerCambios(desde, false);

            assertNull(sin.huellas());
            assertEquals(f.leerCompleta().huellas(), con.huellas());
            assertEquals(con.idsLeidos(), sin.idsLeidos());
            assertEquals(con.grupos(), sin.grupos());
            assertTrue(Duration.between(sin.marca(), Instant.now()).abs().compareTo(Duration.ofSeconds(30)) < 0,
                    "la marca es la hora de la base aunque no haya huellas: " + sin.marca());
            // Y la conexión sigue sirviendo después de una lectura sin huellas.
            assertEquals(con.huellas(), f.leerCambios(desde, true).huellas());
        }
    }

    @ParameterizedTest(name = "huellas en Java = {0}")
    @MethodSource("modosDeHuella")
    void conHuellaCadaSeisSegundosElLectorSigueLosCambiosDeCupoYVeLosBorradosAlTocarLaHuella(boolean enJava) throws Exception {
        admin("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('H-BORRAR', 'FIS1', '2027-1', 5, 5)",
                horario("H-BORRAR", 2, "08:00", "10:00"));
        try (FuenteJdbc f = fuente(enJava)) {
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

            admin("DELETE FROM grupos WHERE codigo = 'H-BORRAR'", "UPDATE grupos SET cupo_libre = 7 WHERE codigo = 'FIS1-1'");
            marcarAhora("FIS1-1");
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
        admin("UPDATE grupos SET cupo_libre = 25 WHERE codigo = 'FIS1-1'");
    }

    @ParameterizedTest(name = "huellas en Java = {0}")
    @MethodSource("modosDeHuella")
    void laMarcaEsLaHoraDeLaBaseYNoLaDeEsteEquipo(boolean enJava) throws Exception {
        try (FuenteJdbc f = fuente(enJava)) {
            Instant marca = f.leerCompleta().marca();
            assertTrue(Duration.between(marca, Instant.now()).abs().compareTo(Duration.ofSeconds(30)) < 0, "marca " + marca);
            assertEquals(f.leerCambios(Instant.EPOCH).huellas(), f.leerCompleta().huellas());
        }
    }

    @ParameterizedTest(name = "huellas en Java = {0}")
    @MethodSource("modosDeHuella")
    void laHuellaCambiaAlInsertarOBorrarUnGrupoYAlCambiarCreditosOReglas(boolean enJava) throws Exception {
        Huellas base = huellas(enJava);
        assertEquals(2, base.grupos(), "MAT1-1 y FIS1-1: sin horario o de otro periodo no cuentan");
        assertEquals(21, base.maxCreditos());

        // Alta de un grupo (con horario): cambia el conteo y la huella de identificadores, no la de créditos.
        admin("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('H-NUEVO', 'FIS1', '2027-1', 5, 5)",
                horario("H-NUEVO", 2, "08:00", "10:00"));
        Huellas conAlta = huellas(enJava);
        assertEquals(3, conAlta.grupos());
        assertTrue(!conAlta.mismosGrupos(base) && conAlta.mismasReglas(base));

        // Un grupo con VARIAS franjas cuenta una sola vez.
        admin(horario("H-NUEVO", 4, "08:00", "10:00"));
        assertEquals(conAlta, huellas(enJava));

        // Un cambio de cupo NO mueve la huella (solo mira identificadores).
        admin("UPDATE grupos SET cupo_libre = 4 WHERE codigo = 'H-NUEVO'");
        assertEquals(conAlta, huellas(enJava));

        // Baja: vuelve a la huella original (es una huella de conjunto, no de historia).
        admin("DELETE FROM grupos WHERE codigo = 'H-NUEVO'");
        assertEquals(base, huellas(enJava));

        // Créditos y tope.
        admin("UPDATE asignaturas SET creditos = 6 WHERE codigo = 'MAT1'");
        Huellas conCreditos = huellas(enJava);
        assertTrue(!conCreditos.mismasReglas(base) && conCreditos.mismosGrupos(base));
        admin("UPDATE asignaturas SET creditos = 4 WHERE codigo = 'MAT1'",
                "UPDATE periodos SET max_creditos = 22 WHERE activo = " + literal(true));
        Huellas conTope = huellas(enJava);
        assertEquals(22, conTope.maxCreditos());
        assertEquals(base.huellaCreditos(), conTope.huellaCreditos());
        admin("UPDATE periodos SET max_creditos = 21 WHERE activo = " + literal(true));
        assertEquals(base, huellas(enJava));
    }

    @ParameterizedTest(name = "huellas en Java = {0}")
    @MethodSource("modosDeHuella")
    void quitarElHorarioDeUnGrupoLoSacaDeLaHuella(boolean enJava) throws Exception {
        Huellas base = huellas(enJava);
        admin("DELETE FROM horarios WHERE grupo = 'FIS1-1'");
        assertEquals(base.grupos() - 1, huellas(enJava).grupos());
        admin(horario("FIS1-1", 5, "00:00", "23:59"));
        assertEquals(base, huellas(enJava));
    }

    // ---- Grupos sin horario (ADR 0022) ----

    private String grupoVirtual(String codigo) {
        return "INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, sin_horario) VALUES ('" + codigo
                + "', 'FIS1', '2027-1', 40, 40, " + literal(true) + ")";
    }

    @ParameterizedTest(name = "huellas en Java = {0}")
    @MethodSource("modosDeHuella")
    void unGrupoMarcadoSinHorarioSaleSinFranjasYCuentaEnLaHuella(boolean enJava) throws Exception {
        Huellas base = huellas(enJava);
        admin(grupoVirtual("VIRT-1"));
        try (FuenteJdbc f = fuente(enJava)) {
            var lectura = f.leerCompleta();
            var virtual = lectura.foto().grupos().get("VIRT-1");
            assertEquals(List.of(), virtual.franjas());
            assertEquals(40, virtual.cuposLibres());
            assertTrue(!lectura.foto().grupos().containsKey("SIN-HORARIO"), "sin marca sigue sin salir");
            assertEquals(base.grupos() + 1, lectura.huellas().grupos());
            LecturaCambios cambios = f.leerCambios(Instant.now().minus(Duration.ofMinutes(10)));
            assertEquals(virtual, cambios.grupos().get("VIRT-1"), "la lectura de cambios trae lo mismo");
        } finally {
            admin("DELETE FROM grupos WHERE codigo = 'VIRT-1'");
        }
        assertEquals(base, huellas(enJava));
    }

    @Test
    void pasarDeConHorarioAVirtualYAlRevesSeLeeYSePublicaComoActualizacion() throws Exception {
        admin("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre) VALUES ('CAMBIA', 'FIS1', '2027-1', 5, 5)",
                horario("CAMBIA", 2, "08:00", "10:00"));
        try (FuenteJdbc f = fuente()) {
            FotoCatalogo presencial = f.leer();
            admin("DELETE FROM horarios WHERE grupo = 'CAMBIA'",
                    "UPDATE grupos SET sin_horario = " + literal(true) + " WHERE codigo = 'CAMBIA'");
            marcarAhora("CAMBIA");
            FotoCatalogo virtual = f.leer();
            assertEquals(List.of(), virtual.grupos().get("CAMBIA").franjas());
            assertEquals(virtual.grupos().get("CAMBIA"),
                    f.leerCambios(Instant.now().minus(Duration.ofMinutes(1))).grupos().get("CAMBIA"));
            assertEquals(new sched.sdk.dominio.Diferencias.Cambios(
                    List.of(new sched.sdk.dominio.Cambio.GrupoActualizado(virtual.grupos().get("CAMBIA")))),
                    sched.sdk.dominio.Diferencias.entre(presencial, virtual));

            admin("UPDATE grupos SET sin_horario = " + literal(false) + " WHERE codigo = 'CAMBIA'",
                    horario("CAMBIA", 2, "08:00", "10:00"));
            assertEquals(presencial, f.leer());
        } finally {
            admin("DELETE FROM grupos WHERE codigo = 'CAMBIA'");
        }
    }

    @Test
    void unGrupoMarcadoQueTambienTieneFranjasSeDescarta() throws Exception {
        admin(grupoVirtual("RARO"), horario("RARO", 2, "08:00", "10:00"));
        try (FuenteJdbc f = fuente()) {
            assertEquals(Set.of("FIS1-1", "MAT1-1"), f.leer().grupos().keySet());
            LecturaCambios cambios = f.leerCambios(Instant.now().minus(Duration.ofMinutes(10)));
            assertTrue(cambios.idsLeidos().contains("RARO"), "llega, para reemplazarlo");
            assertTrue(!cambios.grupos().containsKey("RARO"), "pero no se envía");
        } finally {
            admin("DELETE FROM grupos WHERE codigo = 'RARO'");
        }
    }

    /** Vistas creadas antes de la columna opcional: mismas columnas de siempre, sin {@code no_schedule}. */
    @Test
    void unaVistaViejaSinLaColumnaSigueFuncionando() throws Exception {
        String columnas = "section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute";
        admin(grupoVirtual("VIRT-1"));
        try (FuenteJdbc f = new FuenteJdbc(url(), usuarioLector(), claveLector(), dialecto(), UTC,
                "SELECT " + columnas + " FROM sdk_grupos", FuenteJdbc.SQL_ASIGNATURAS, FuenteJdbc.SQL_REGLAS,
                "SELECT " + columnas + ", updated_at FROM sdk_grupos_cambios WHERE updated_at > ?", null,
                dialecto().sqlAhora(), FuenteJdbc.TIEMPO_CONSULTA_MS)) {
            assertEquals(Set.of("FIS1-1", "MAT1-1"), f.leerCompleta().foto().grupos().keySet(),
                    "sin la columna no hay marca: la fila sin franja se descarta como siempre");
            assertEquals(Set.of("FIS1-1", "MAT1-1"), f.leerCambios(Instant.EPOCH).grupos().keySet());
        } finally {
            admin("DELETE FROM grupos WHERE codigo = 'VIRT-1'");
        }
    }

    // ---- Grupos con fechas (ADR 0025) ----

    private String grupoConFechas(String codigo, String inicio, String fin) {
        return "INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, fecha_inicio, fecha_fin) VALUES ('"
                + codigo + "', 'FIS1', '2027-1', 5, 5, " + inicio + ", " + fin + ")";
    }

    @Test
    void lasFechasSeLeenComoFechasDeCalendarioEnCualquierZonaHoraria() throws Exception {
        admin(grupoConFechas("FECHAS", fecha("2027-01-18"), fechaConHora("2027-03-14")), horario("FECHAS", 2, "08:00", "10:00"));
        TimeZone original = TimeZone.getDefault();
        try {
            for (String zona : List.of("UTC", "Pacific/Kiritimati", "Pacific/Pago_Pago", "America/Bogota")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zona));
                try (FuenteJdbc f = fuente(ZoneId.of(zona), dialecto().sqlHuellas() == null)) {
                    var grupo = f.leerCompleta().foto().grupos().get("FECHAS");
                    assertEquals(LocalDate.of(2027, 1, 18), grupo.fechaInicio(), zona);
                    assertEquals(LocalDate.of(2027, 3, 14), grupo.fechaFin(), zona);
                    assertEquals(grupo, f.leerCambios(Instant.EPOCH).grupos().get("FECHAS"), zona);
                    var sinFechas = f.leer().grupos().get("MAT1-1");
                    assertNull(sinFechas.fechaInicio());
                    assertNull(sinFechas.fechaFin());
                }
            }
        } finally {
            TimeZone.setDefault(original);
            admin("DELETE FROM grupos WHERE codigo = 'FECHAS'");
        }
    }

    @ParameterizedTest(name = "huellas en Java = {0}")
    @MethodSource("modosDeHuella")
    void cambiarSoloLasFechasSeVePorLaMarcaYNoMueveLaHuella(boolean enJava) throws Exception {
        admin(grupoConFechas("FECHAS", "NULL", "NULL"), horario("FECHAS", 2, "08:00", "10:00"));
        try (FuenteJdbc f = fuente(enJava)) {
            var antes = f.leerCompleta();
            admin("UPDATE grupos SET fecha_inicio = " + fecha("2027-03-15") + ", fecha_fin = " + fecha("2027-05-23")
                    + " WHERE codigo = 'FECHAS'");
            marcarAhora("FECHAS");
            var cambios = f.leerCambios(Instant.now().minus(Duration.ofMinutes(1)));
            var conFechas = cambios.grupos().get("FECHAS");
            assertEquals(LocalDate.of(2027, 3, 15), conFechas.fechaInicio());
            assertEquals(LocalDate.of(2027, 5, 23), conFechas.fechaFin());
            assertEquals(antes.huellas(), cambios.huellas(), "la huella solo mira identificadores");
            assertEquals(new sched.sdk.dominio.Diferencias.Cambios(
                            List.of(new sched.sdk.dominio.Cambio.GrupoActualizado(conFechas))),
                    sched.sdk.dominio.Diferencias.entre(antes.foto(), f.leer()));
            admin("UPDATE grupos SET fecha_inicio = NULL, fecha_fin = NULL WHERE codigo = 'FECHAS'");
            assertEquals(antes.foto(), f.leer());
        } finally {
            admin("DELETE FROM grupos WHERE codigo = 'FECHAS'");
        }
    }

    @Test
    void elEsquemaDeEjemploExigeLasDosFechasEnOrden() {
        assertThrows(SQLException.class, () -> admin(grupoConFechas("MALO", fecha("2027-01-18"), "NULL")));
        assertThrows(SQLException.class, () -> admin(grupoConFechas("MALO", "NULL", fecha("2027-01-18"))));
        assertThrows(SQLException.class, () -> admin(grupoConFechas("MALO", fecha("2027-01-19"), fecha("2027-01-18"))));
    }

    /** Vistas creadas antes de las columnas opcionales {@code start_date} y {@code end_date}. */
    @Test
    void unaVistaSinLasColumnasDeFechaSigueFuncionando() throws Exception {
        String columnas = "section_id, course_id, capacity, available_seats, shift, campus, day, start_minute, end_minute, no_schedule";
        admin(grupoConFechas("FECHAS", fecha("2027-01-18"), fecha("2027-03-14")), horario("FECHAS", 2, "08:00", "10:00"));
        try (FuenteJdbc f = new FuenteJdbc(url(), usuarioLector(), claveLector(), dialecto(), UTC,
                "SELECT " + columnas + " FROM sdk_grupos", FuenteJdbc.SQL_ASIGNATURAS, FuenteJdbc.SQL_REGLAS,
                "SELECT " + columnas + ", updated_at FROM sdk_grupos_cambios WHERE updated_at > ?", null,
                dialecto().sqlAhora(), FuenteJdbc.TIEMPO_CONSULTA_MS)) {
            var completa = f.leerCompleta().foto().grupos().get("FECHAS");
            assertNull(completa.fechaInicio());
            assertNull(completa.fechaFin());
            assertEquals(completa, f.leerCambios(Instant.EPOCH).grupos().get("FECHAS"));
        } finally {
            admin("DELETE FROM grupos WHERE codigo = 'FECHAS'");
        }
    }

    // ---- Marcas de tiempo ----

    @Test
    void laMarcaDelGrupoYLaDeLaBaseSonComparablesYElSolapeLaCubre() throws Exception {
        marcarAhora("FIS1-1");
        try (FuenteJdbc f = fuente().conMetricas(new sched.sdk.aplicacion.Metricas() { })) {
            var lectura = f.leerCambios(Instant.now().minus(Duration.ofMinutes(5)));
            Instant modificado = f.modificadoEn("FIS1-1");
            assertTrue(modificado != null
                    && Duration.between(modificado, Instant.now()).abs().compareTo(Duration.ofSeconds(30)) < 0,
                    "la marca del grupo, en UTC, es de hace segundos: " + modificado);
            // Mismo reloj para las dos: lo que se escribió "ahora" cae antes de la marca de la base, y con el solape (10 s) se relee.
            assertTrue(!modificado.isAfter(lectura.marca().plusSeconds(1)), modificado + " vs " + lectura.marca());
            assertTrue(f.leerCambios(lectura.marca().minusSeconds(10)).idsLeidos().contains("FIS1-1"));
        }
    }

    @Test
    void unaMarcaConPrecisionDeSegundosSeRelee() throws Exception {
        // Una base con precisión de segundos guarda 10:00:07 aunque el cambio fuera a las 10:00:07,9: el solape lo cubre.
        Instant redondeada = Instant.now().minusSeconds(3).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        marcar("FIS1-1", redondeada);
        try (FuenteJdbc f = fuente()) {
            assertTrue(f.leerCambios(Instant.now().minusSeconds(10)).idsLeidos().contains("FIS1-1"));
            assertTrue(!f.leerCambios(Instant.now().plusSeconds(10)).idsLeidos().contains("FIS1-1"));
        }
    }

    @Test
    void lasFechasSinZonaSeInterpretanEnLaZonaIndicada() throws Exception {
        assumeTrue(dialecto() != Dialecto.POSTGRESQL, "PostgreSQL usa timestamptz: no hay fechas sin zona");
        ZoneId bogota = ZoneId.of("America/Bogota");
        marcar("FIS1-1", Instant.now());   // se guarda en UTC
        // Con otra zona, el SDK lee la misma fecha como si fuera hora de Bogotá: 5 horas de diferencia.
        try (FuenteJdbc f = fuente(bogota, true).conMetricas(new sched.sdk.aplicacion.Metricas() { })) {
            f.leerCambios(Instant.EPOCH);
            Instant leido = f.modificadoEn("FIS1-1");
            long segundos = Duration.between(Instant.now(), leido).toSeconds();
            assertTrue(Math.abs(segundos - 5 * 3600) < 120, "la hora UTC leída como hora de Bogotá (UTC-5) se adelanta 5 h: " + segundos);
        }
    }

    // ---- Conexión ----

    @Test
    void laConexionSeReutilizaEntreLecturas() throws Exception {
        try (FuenteJdbc f = fuente()) {
            for (int i = 0; i < 5; i++) {
                f.leer();
                f.leerCambios(Instant.now());
            }
            assertEquals(1, f.conexionesAbiertas());
        }
    }

    @Test
    void siSeCaeLaConexionSeReabreSolaYLaLecturaSigue() throws Exception {
        try (FuenteJdbc f = fuente()) {
            assertEquals(2, f.leer().grupos().size());
            matarConexionesDelLector();
            assertEquals(2, f.leer().grupos().size(), "reabre y reintenta en el mismo ciclo");
            assertEquals(2, f.conexionesAbiertas());
            matarConexionesDelLector();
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
        try (FuenteJdbc f = fuente().conMetricas(metricas)) {
            Instant antes = Instant.now().minusSeconds(5);
            LecturaCambios c = f.leerCambios(Instant.EPOCH);
            assertEquals(0, reconexiones[0], "la primera conexión no es una reconexión");
            for (String id : c.idsLeidos()) {
                Instant modificado = f.modificadoEn(id);
                assertTrue(modificado != null && modificado.isAfter(antes.minusSeconds(3600)), id + " -> " + modificado);
            }
            assertNull(f.modificadoEn("no-existe"));
            matarConexionesDelLector();
            f.leerCambios(Instant.EPOCH);
            assertEquals(1, reconexiones[0]);
        }
    }

    @Test
    void sinMetricasNoSeGuardanMarcasPorGrupo() throws Exception {
        try (FuenteJdbc f = fuente()) {
            LecturaCambios c = f.leerCambios(Instant.EPOCH);
            assertTrue(c.idsLeidos().size() > 0);
            c.idsLeidos().forEach(id -> assertNull(f.modificadoEn(id)));
        }
    }

    @Test
    void unaConsultaQueSePasaDelTiempoMaximoFallaEnVezDeColgarse() throws Exception {
        String lenta = sqlGruposLento();
        assumeTrue(lenta != null);
        try (FuenteJdbc f = new FuenteJdbc(url(), usuarioLector(), claveLector(), dialecto(), UTC, lenta,
                FuenteJdbc.SQL_ASIGNATURAS, FuenteJdbc.SQL_REGLAS, FuenteJdbc.SQL_CAMBIOS, null, dialecto().sqlAhora(), 1000)) {
            long inicio = System.nanoTime();
            assertThrows(FuenteNoDisponible.class, f::leer);
            assertTrue(Duration.ofNanos(System.nanoTime() - inicio).toSeconds() < 8, "no esperó a que terminara la consulta lenta");
        }
    }

    // ---- Medida del costo por ciclo (bench/results/sdk-multibase.md): ./mvnw -pl sdk -Psdk-medida test ----

    /**
     * Carga un catálogo de 2 000 grupos (con 2 franjas cada uno) y mide, en milisegundos, lo que cuesta cada tipo de ciclo.
     * Escribe el resultado en sdk/target/medida-multibase/&lt;clase&gt;.txt. No es una prueba de corrección: solo corre con
     * {@code -Psdk-medida}.
     */
    @Test
    @org.junit.jupiter.api.Tag("medida")
    void medirElCostoPorCiclo() throws Exception {
        final int grupos = 2000;
        try (Connection c = conectarAdmin(); Statement s = c.createStatement()) {
            for (int i = 0; i < 200; i++) {
                s.addBatch("INSERT INTO asignaturas (codigo, nombre, creditos) VALUES ('C%03d', 'Curso %d', %d)".formatted(i, i, 2 + i % 3));
            }
            for (int i = 0; i < grupos; i++) {
                s.addBatch(("INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, jornada, sede) "
                        + "VALUES ('G%04d', 'C%03d', '2027-1', 30, %d, %s, %s)").formatted(i, i % 200, i % 31,
                        i % 2 == 0 ? "'diurna'" : "'nocturna'", i % 3 == 0 ? "NULL" : "'Norte'"));
            }
            s.executeBatch();
            for (int i = 0; i < grupos; i++) {
                s.addBatch(horario("G%04d".formatted(i), 1 + i % 5, "%02d:00".formatted(6 + i % 10), "%02d:00".formatted(8 + i % 10)));
                s.addBatch(horario("G%04d".formatted(i), 1 + (i + 2) % 5, "%02d:30".formatted(6 + i % 10), "%02d:30".formatted(8 + i % 10)));
            }
            s.executeBatch();
        }
        boolean huellaEnJava = dialecto().sqlHuellas() == null;
        StringBuilder out = new StringBuilder();
        String version;
        String controlador;
        try (Connection c = conectarAdmin()) {
            version = c.getMetaData().getDatabaseProductName() + " " + c.getMetaData().getDatabaseProductVersion().lines().findFirst().orElse("");
            controlador = c.getMetaData().getDriverName() + " " + c.getMetaData().getDriverVersion();
        }
        out.append("base: ").append(version).append('\n').append("controlador: ").append(controlador).append('\n');
        for (boolean enJava : modosDeHuella().toList()) {
            out.append("\n== huella ").append(enJava ? "calculada en Java" : "con SQL (vista sdk_huellas)").append(" ==\n");
            try (FuenteJdbc f = fuente(enJava)) {
                FotoCatalogo foto = f.leerCompleta().foto();
                out.append("grupos=%d huella_catalogo=%s\n".formatted(foto.grupos().size(), resumenDe(foto)));
                medir(out, "lectura completa con huellas (ms)", 15, () -> f.leerCompleta());
                medir(out, "lectura completa sin huellas (ms)", 15, () -> f.leer());
                Instant ahora = Instant.now().plusSeconds(60);
                medir(out, "ciclo incremental SIN cambios y SIN huella (ms)", 60, () -> f.leerCambios(ahora, false));
                medir(out, "ciclo incremental SIN cambios y CON huella (ms)", 60, () -> f.leerCambios(ahora, true));
                admin("UPDATE grupos SET cupo_libre = cupo_libre WHERE codigo < 'G0020'");
                marcarAhoraVarios("G0020");
                Instant hace = Instant.now().minusSeconds(30);
                medir(out, "ciclo incremental con ~20 grupos cambiados, sin huella (ms)", 60, () -> f.leerCambios(hace, false));
            }
        }
        Path destino = Path.of("target", "medida-multibase");
        Files.createDirectories(destino);
        Files.writeString(destino.resolve(getClass().getSimpleName() + ".txt"), out.toString());
        System.out.println(out);
    }

    private void marcarAhoraVarios(String antesDe) throws SQLException {
        admin("UPDATE grupos SET actualizado_en = (" + dialecto().sqlAhora() + ") WHERE codigo < '" + antesDe + "'");
    }

    @FunctionalInterface
    private interface Operacion {
        void ejecutar() throws Exception;
    }

    /** Mediana y p95 de {@code veces} ejecuciones, tras 5 de calentamiento. */
    private static void medir(StringBuilder out, String nombre, int veces, Operacion operacion) throws Exception {
        for (int i = 0; i < 5; i++) {
            operacion.ejecutar();
        }
        double[] ms = new double[veces];
        for (int i = 0; i < veces; i++) {
            long t = System.nanoTime();
            operacion.ejecutar();
            ms[i] = (System.nanoTime() - t) / 1e6;
        }
        java.util.Arrays.sort(ms);
        out.append("%-62s mediana=%.1f p95=%.1f\n".formatted(nombre, ms[veces / 2], ms[(int) Math.ceil(veces * 0.95) - 1]));
    }

    /** Un resumen estable del catálogo (SHA-256 del contenido ordenado) para comparar bases entre sí. */
    private static String resumenDe(FotoCatalogo foto) throws Exception {
        StringBuilder sb = new StringBuilder();
        foto.gruposOrdenados().forEach((id, g) -> sb.append(id).append('|').append(g).append('\n'));
        new java.util.TreeMap<>(foto.creditos()).forEach((k, v) -> sb.append(k).append('=').append(v).append(';'));
        sb.append(foto.maxCreditos());
        byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(h).substring(0, 16);
    }
}
