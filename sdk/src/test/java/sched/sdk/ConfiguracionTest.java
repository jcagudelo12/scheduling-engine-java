package sched.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfiguracionTest {

    private static Map<String, String> minimo() {
        Map<String, String> env = new HashMap<>();
        env.put("SDK_DB_URL", "jdbc:postgresql://db:5432/u");
        env.put("SDK_DB_USUARIO", "lector");
        env.put("SDK_DB_CLAVE", "secreta");
        env.put("SDK_MOTOR", "ingest:50051");
        env.put("SDK_TLS", "disabled");
        return env;
    }

    @Test
    void valoresPorDefecto() {
        Configuracion c = Configuracion.desde(minimo());
        assertEquals(Duration.ofMillis(200), c.intervalo().min());
        assertEquals(Duration.ofSeconds(2), c.intervalo().max());
        assertFalse(c.intervalo().esFija());
        assertEquals(200, c.gruposPorBloque());
        assertFalse(c.tls());
        assertTrue(c.sqlGrupos().contains("sdk_grupos"));
    }

    @Test
    void tlsPorDefectoExigeCertificados() {
        Map<String, String> env = minimo();
        env.remove("SDK_TLS");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env));
    }

    @Test
    void claveDesdeArchivoYNoSeImprime(@TempDir Path carpeta) throws IOException {
        Path archivo = carpeta.resolve("clave");
        Files.writeString(archivo, "desdearchivo\n");
        Map<String, String> env = minimo();
        env.remove("SDK_DB_CLAVE");
        env.put("SDK_DB_CLAVE_ARCHIVO", archivo.toString());
        Configuracion c = Configuracion.desde(env);
        assertEquals("desdearchivo", c.dbClave());
        assertFalse(c.toString().contains("desdearchivo"));
    }

    @Test
    void rechazaValoresInvalidos() {
        Map<String, String> env = minimo();
        env.put("SDK_INTERVALO_MS", "abc");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env));
        Map<String, String> sinMotor = minimo();
        sinMotor.remove("SDK_MOTOR");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(sinMotor));
    }

    @Test
    void losEnviosEnVueloTienenUnDefectoYSeValidan() {
        assertEquals(Configuracion.ENVIOS_EN_VUELO_POR_DEFECTO, Configuracion.desde(minimo()).enviosEnVuelo());
        Map<String, String> env = minimo();
        env.put("SDK_ENVIOS_EN_VUELO", "1");
        assertEquals(1, Configuracion.desde(env).enviosEnVuelo(), "1 = de uno en uno, como antes");
        env.put("SDK_ENVIOS_EN_VUELO", "64");
        assertEquals(64, Configuracion.desde(env).enviosEnVuelo());
        for (String invalido : new String[] {"0", "-3", "abc", String.valueOf(Configuracion.ENVIOS_EN_VUELO_MAXIMO + 1)}) {
            env.put("SDK_ENVIOS_EN_VUELO", invalido);
            assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env), invalido);
        }
    }

    @Test
    void deteccionIncrementalPorDefectoConSolapeYLecturaCompletaPeriodica() {
        Configuracion c = Configuracion.desde(minimo());
        assertEquals(Configuracion.Deteccion.INCREMENTAL, c.deteccion());
        assertEquals(Duration.ofSeconds(10), c.solape());
        assertEquals(Duration.ofSeconds(60), c.lecturaCompletaCada());
        assertEquals(5000, c.tiempoConsultaMs());
        assertTrue(c.incrementalPosible());
    }

    @Test
    void deteccionCompletaYLecturaCompletaPeriodicaEnCeroSeAceptan() {
        Map<String, String> env = minimo();
        env.put("SDK_DETECCION", "COMPLETA");
        env.put("SDK_LECTURA_COMPLETA_CADA_MS", "0");
        env.put("SDK_SOLAPE_MS", "3000");
        Configuracion c = Configuracion.desde(env);
        assertEquals(Configuracion.Deteccion.COMPLETA, c.deteccion());
        assertTrue(c.lecturaCompletaCada().isZero());
        assertEquals(Duration.ofSeconds(3), c.solape());
        env.put("SDK_DETECCION", "magia");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env));
    }

    @Test
    void laHuellaSeCalculaCadaDiezSegundosPorDefectoYSePuedeCambiar() {
        assertEquals(Duration.ofSeconds(10), Configuracion.desde(minimo()).huellaCada());
        assertEquals(10_000, Configuracion.HUELLA_CADA_MS_POR_DEFECTO);
        Map<String, String> env = minimo();
        env.put("SDK_HUELLA_CADA_MS", "0");
        assertEquals(Duration.ZERO, Configuracion.desde(env).huellaCada());
        env.put("SDK_HUELLA_CADA_MS", "30000");
        assertEquals(Duration.ofSeconds(30), Configuracion.desde(env).huellaCada());
        for (String malo : new String[] {"-2", "abc"}) {
            env.put("SDK_HUELLA_CADA_MS", malo);
            assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env), malo);
        }
    }

    @Test
    void laHuellaEnCiclosDeAntesSigueFuncionandoComoNCiclosDelIntervalo() {
        Map<String, String> env = minimo();
        env.put("SDK_INTERVALO_MS", "2000");
        env.put("SDK_HUELLA_CADA", "5");
        assertEquals(Duration.ofSeconds(10), Configuracion.desde(env).huellaCada());
        env.put("SDK_HUELLA_CADA", "1");
        assertEquals(Duration.ZERO, Configuracion.desde(env).huellaCada(), "1 = en todos los ciclos");
        env.put("SDK_HUELLA_CADA", "30");
        assertEquals(Duration.ofSeconds(60), Configuracion.desde(env).huellaCada());
        // Con intervalo adaptable, N ciclos del intervalo más largo.
        env.remove("SDK_INTERVALO_MS");
        env.put("SDK_INTERVALO_MAX_MS", "3000");
        env.put("SDK_HUELLA_CADA", "4");
        assertEquals(Duration.ofSeconds(12), Configuracion.desde(env).huellaCada());
        for (String malo : new String[] {"0", "-2", "abc", "10001"}) {
            env.put("SDK_HUELLA_CADA", malo);
            assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env), malo);
        }
        env.put("SDK_HUELLA_CADA", "5");
        env.put("SDK_HUELLA_CADA_MS", "5000");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env), "las dos a la vez es ambiguo");
    }

    @Test
    void elIntervaloFijoDeAntesSigueSiendoFijo() {
        Map<String, String> env = minimo();
        env.put("SDK_INTERVALO_MS", "1500");
        Configuracion c = Configuracion.desde(env);
        assertTrue(c.intervalo().esFija());
        assertEquals(Duration.ofMillis(1500), c.intervalo().min());
        assertEquals(Duration.ofMillis(1500), c.intervalo().max());
    }

    @Test
    void minIgualMaxEsIntervaloFijo() {
        Map<String, String> env = minimo();
        env.put("SDK_INTERVALO_MIN_MS", "500");
        env.put("SDK_INTERVALO_MAX_MS", "500");
        assertTrue(Configuracion.desde(env).intervalo().esFija());
    }

    @Test
    void elIntervaloAdaptableTomaMinimoMaximoYAjustesAvanzados() {
        Map<String, String> env = minimo();
        env.put("SDK_INTERVALO_MIN_MS", "250");
        env.put("SDK_INTERVALO_MAX_MS", "5000");
        env.put("SDK_INTERVALO_CICLOS_VACIOS", "4");
        env.put("SDK_INTERVALO_FACTOR_SUBIDA", "2");
        env.put("SDK_INTERVALO_FACTOR_LECTURA", "0");
        var p = Configuracion.desde(env).intervalo();
        assertEquals(Duration.ofMillis(250), p.min());
        assertEquals(Duration.ofSeconds(5), p.max());
        assertEquals(4, p.ciclosVaciosParaSubir());
        assertEquals(2.0, p.factorSubida());
        assertEquals(0.0, p.factorLectura(), "0 desactiva la protección");
    }

    @Test
    void siSoloSeIndicaUnLimiteElOtroSeAjusta() {
        Map<String, String> env = minimo();
        env.put("SDK_INTERVALO_MIN_MS", "3000");
        var p = Configuracion.desde(env).intervalo();
        assertEquals(Duration.ofSeconds(3), p.max(), "el máximo por defecto (2 s) quedaría por debajo del mínimo");
        env.remove("SDK_INTERVALO_MIN_MS");
        env.put("SDK_INTERVALO_MAX_MS", "150");
        p = Configuracion.desde(env).intervalo();
        assertEquals(Duration.ofMillis(150), p.min(), "el mínimo por defecto (200 ms) quedaría por encima del máximo");
    }

    @Test
    void rechazaIntervalosIncoherentes() {
        for (Map<String, String> extra : List.of(
                Map.of("SDK_INTERVALO_MIN_MS", "3000", "SDK_INTERVALO_MAX_MS", "1000"),
                Map.of("SDK_INTERVALO_MS", "1000", "SDK_INTERVALO_MIN_MS", "500"),
                Map.of("SDK_INTERVALO_MIN_MS", "0"),
                Map.of("SDK_INTERVALO_FACTOR_SUBIDA", "1"),
                Map.of("SDK_INTERVALO_FACTOR_LECTURA", "-1"),
                Map.of("SDK_INTERVALO_FACTOR_LECTURA", "mucho"),
                Map.of("SDK_INTERVALO_CICLOS_VACIOS", "0"))) {
            Map<String, String> env = minimo();
            env.putAll(extra);
            assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env), extra.toString());
        }
    }

    @Test
    void conConsultasPropiasSinConsultasDeCambiosLoIncrementalNoEsPosible() {
        Map<String, String> env = minimo();
        env.put("SDK_SQL_GRUPOS", "SELECT 1");
        assertFalse(Configuracion.desde(env).incrementalPosible());
        env.put("SDK_SQL_CAMBIOS", "SELECT 2 WHERE ? IS NULL");
        env.put("SDK_SQL_HUELLAS", "SELECT 3");
        assertTrue(Configuracion.desde(env).incrementalPosible());
    }

    @Test
    void lasMetricasVienenActivasEnElPuertoPorDefectoYSePuedenCambiarODesactivar() {
        Configuracion c = Configuracion.desde(minimo());
        assertEquals(9464, c.metricasPuerto());
        assertEquals("0.0.0.0", c.metricasDireccion());
        Map<String, String> env = minimo();
        env.put("SDK_METRICAS_PUERTO", "9999");
        env.put("SDK_METRICAS_DIRECCION", "127.0.0.1");
        assertEquals(9999, Configuracion.desde(env).metricasPuerto());
        assertEquals("127.0.0.1", Configuracion.desde(env).metricasDireccion());
        env.put("SDK_METRICAS_PUERTO", "0");
        assertEquals(0, Configuracion.desde(env).metricasPuerto());
        env.put("SDK_METRICAS_PUERTO", "70000");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env));
        env.put("SDK_METRICAS_PUERTO", "abc");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env));
    }

    // ---- Otras bases (ADR 0016) ----

    @Test
    void laBaseSeDetectaDeLaUrlYPostgresqlEsElComportamientoDeSiempre() {
        Configuracion c = Configuracion.desde(minimo());
        assertEquals(sched.sdk.adaptadores.jdbc.Dialecto.POSTGRESQL, c.dialecto());
        assertEquals(java.time.ZoneOffset.UTC, c.zonaDb());
        assertTrue(c.sqlHuellas().contains("sdk_huellas"), "en PostgreSQL la huella sigue siendo la vista");
        assertTrue(c.incrementalPosible());
    }

    @Test
    void cadaBaseSeDetectaDeSuUrlYLasQueNoTienenVistaDeHuellasLaCalculanEnJava() {
        var casos = Map.of(
                "jdbc:mysql://h:3306/u", sched.sdk.adaptadores.jdbc.Dialecto.MYSQL,
                "jdbc:mariadb://h:3306/u", sched.sdk.adaptadores.jdbc.Dialecto.MYSQL,
                "jdbc:sqlserver://h:1433;databaseName=u", sched.sdk.adaptadores.jdbc.Dialecto.SQLSERVER,
                "jdbc:oracle:thin:@//h:1521/FREEPDB1", sched.sdk.adaptadores.jdbc.Dialecto.ORACLE);
        casos.forEach((url, dialecto) -> {
            Map<String, String> env = minimo();
            env.put("SDK_DB_URL", url);
            Configuracion c = Configuracion.desde(env);
            assertEquals(dialecto, c.dialecto(), url);
            assertEquals(null, c.sqlHuellas(), "huellas en Java: " + url);
            assertTrue(c.sqlAhora().toLowerCase().contains("select"));
            assertTrue(c.incrementalPosible());
        });
    }

    @Test
    void sdkDbDialectoManda() {
        Map<String, String> env = minimo();
        env.put("SDK_DB_URL", "jdbc:otracosa://h/u");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env), "URL desconocida sin dialecto");
        env.put("SDK_DB_DIALECTO", "Oracle");
        assertEquals(sched.sdk.adaptadores.jdbc.Dialecto.ORACLE, Configuracion.desde(env).dialecto());
        env.put("SDK_DB_DIALECTO", "db2");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env));
    }

    @Test
    void laZonaDeLaBaseYElModoDeHuellaSeValidan() {
        Map<String, String> env = minimo();
        env.put("SDK_DB_ZONA", "America/Bogota");
        assertEquals(java.time.ZoneId.of("America/Bogota"), Configuracion.desde(env).zonaDb());
        env.put("SDK_DB_ZONA", "Marte/Olimpo");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env));

        Map<String, String> pg = minimo();
        pg.put("SDK_HUELLA_MODO", "java");
        assertEquals(null, Configuracion.desde(pg).sqlHuellas(), "PostgreSQL también puede calcular la huella en Java");
        pg.put("SDK_SQL_HUELLAS", "SELECT 1");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(pg), "java + consulta propia");
        pg.put("SDK_HUELLA_MODO", "otro");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(pg));

        Map<String, String> mysql = minimo();
        mysql.put("SDK_DB_URL", "jdbc:mysql://h/u");
        mysql.put("SDK_HUELLA_MODO", "sql");
        assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(mysql), "sql sin consulta por defecto");
        mysql.put("SDK_SQL_HUELLAS", "SELECT 1");
        assertEquals("SELECT 1", Configuracion.desde(mysql).sqlHuellas());
    }

    @Test
    void conHuellasEnJavaBastaConUnaConsultaPropiaDeCambios() {
        Map<String, String> env = minimo();
        env.put("SDK_DB_URL", "jdbc:mysql://h/u");
        env.put("SDK_SQL_GRUPOS", "SELECT 1");
        assertFalse(Configuracion.desde(env).incrementalPosible());
        env.put("SDK_SQL_CAMBIOS", "SELECT 2 WHERE ? IS NULL");
        assertTrue(Configuracion.desde(env).incrementalPosible(), "la huella en Java sale de las consultas propias");
    }
}
