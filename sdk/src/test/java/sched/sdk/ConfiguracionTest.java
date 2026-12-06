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
}
