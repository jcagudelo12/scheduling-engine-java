package sched.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** {@code SCHED_WARMUP*}: valores inválidos impiden arrancar con un mensaje claro; en {@code ingest} no hay calentamiento. */
class WarmupSettingsTest {

    @Test
    void parsesOnAndOff() {
        WarmupSettings on = WarmupSettings.parse("on", "on", 10, 60, 0);
        assertTrue(on.enabled());
        assertEquals(Duration.ofSeconds(10), on.min());
        assertEquals(Duration.ofSeconds(60), on.max());
        assertTrue(on.effectiveThreads() >= 1);
        assertFalse(WarmupSettings.parse("off", "on", 10, 60, 0).enabled());
        assertEquals(3, WarmupSettings.parse("on", "off", 0, 1, 3).effectiveThreads());
    }

    @Test
    void invalidValuesFailWithAClearMessage() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WarmupSettings.parse("si", "on", 10, 60, 0))
                .getMessage().contains("SCHED_WARMUP inválido"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WarmupSettings.parse("ON", "on", 10, 60, 0))
                .getMessage().contains("on u off"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WarmupSettings.parse("on", "on", -1, 60, 0))
                .getMessage().contains("SCHED_WARMUP_MIN_S"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WarmupSettings.parse("on", "on", 0, 0, 0))
                .getMessage().contains("SCHED_WARMUP_MAX_S"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WarmupSettings.parse("on", "on", 61, 60, 0))
                .getMessage().contains("no puede superar"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WarmupSettings.parse("on", "on", 1, 60, -2))
                .getMessage().contains("SCHED_WARMUP_THREADS"));
    }

    @Test
    void theAutomaticCapIsShorterOnlyWithTheAotCache() {
        assertEquals(60, WarmupSettings.autoMaxSeconds(10, false));
        assertEquals(25, WarmupSettings.autoMaxSeconds(10, true));
        // Nunca por debajo del mínimo que pidió la persona.
        assertEquals(40, WarmupSettings.autoMaxSeconds(40, true));
        assertEquals(70, WarmupSettings.autoMaxSeconds(70, false));
        // Sin definir (0) se aplica el automático; en esta JVM de pruebas no hay caché AOT: 60 s.
        var settings = new EngineConfig().warmupSettings(Role.QUERY, "on", "off", 10, 0, 0);
        assertEquals(Duration.ofSeconds(60), settings.max());
        assertEquals(Duration.ofSeconds(15), new EngineConfig().warmupSettings(Role.QUERY, "on", "off", 10, 15, 0).max());
    }

    @Test
    void detectsTheMappedAotCacheInProcMaps(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path maps = dir.resolve("maps");
        java.nio.file.Files.writeString(maps, "7f00-7f01 r--s 00000000 08:01 42   /app/app.aot\n7f02-7f03 r-xp 0 08:01 7   /lib/libc.so\n");
        assertTrue(AotCache.mapped("/app/app.aot", maps));
        assertFalse(AotCache.mapped("/app/otra.aot", maps));
        assertFalse(AotCache.mapped("/app/app.aot", dir.resolve("no-existe")));
        // Esta JVM de pruebas no arrancó con -XX:AOTCache.
        assertFalse(AotCache.inUse());
    }

    @Test
    void theHttpWarmupHasItsOwnSwitch() {
        assertTrue(WarmupSettings.parse("on", "on", 10, 60, 0).http());
        assertFalse(WarmupSettings.parse("on", "off", 10, 60, 0).http());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> WarmupSettings.parse("on", "si", 10, 60, 0))
                .getMessage().contains("SCHED_WARMUP_HTTP inválido"));
    }

    @Test
    void theIngestRoleNeverWarmsUp() {
        EngineConfig config = new EngineConfig();
        assertFalse(config.warmupSettings(Role.INGEST, "on", "on", 10, 60, 0).enabled());
        assertTrue(config.warmupSettings(Role.QUERY, "on", "on", 10, 60, 0).enabled());
        assertTrue(config.warmupSettings(Role.ALL, "on", "on", 10, 60, 0).enabled());
        assertFalse(config.warmupSettings(Role.QUERY, "off", "on", 10, 60, 0).enabled());
        // Un valor inválido falla aunque el rol sea ingest: se detecta el error de escritura.
        assertThrows(IllegalArgumentException.class, () -> config.warmupSettings(Role.INGEST, "x", "on", 10, 60, 0));
    }
}
