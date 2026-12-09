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
        assertEquals(Duration.ofSeconds(2), c.intervalo());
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
    void laHuellaSeCalculaCadaCincoCiclosPorDefectoYSePuedeCambiar() {
        assertEquals(Configuracion.HUELLA_CADA_POR_DEFECTO, Configuracion.desde(minimo()).huellaCada());
        assertEquals(5, Configuracion.HUELLA_CADA_POR_DEFECTO);
        Map<String, String> env = minimo();
        env.put("SDK_HUELLA_CADA", "1");
        assertEquals(1, Configuracion.desde(env).huellaCada());
        env.put("SDK_HUELLA_CADA", "30");
        assertEquals(30, Configuracion.desde(env).huellaCada());
        for (String malo : new String[] {"0", "-2", "abc", "10001"}) {
            env.put("SDK_HUELLA_CADA", malo);
            assertThrows(Configuracion.ConfiguracionInvalida.class, () -> Configuracion.desde(env), malo);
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
}
