package sched.server;

import com.sun.management.HotSpotDiagnosticMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Detecta si esta JVM arrancó con la caché AOT (ADR 0015) y la pudo usar.
 *
 * <p>Si el archivo falta o no corresponde (otra JVM, otro classpath, otras opciones), la JVM lo ignora y sigue sin él.
 * Como el JDK no expone si la caché quedó cargada, se mira lo que sí se puede ver: que se pidió
 * ({@code -XX:AOTCache=...}), que no está apagada ({@code -XX:AOTMode=off}) y que el sistema operativo tiene el archivo
 * <b>mapeado en la memoria del proceso</b> ({@code /proc/self/maps}, solo Linux; en otro sistema, "no usada"). Si no se
 * puede afirmar que se usa, cuenta como sin caché y el calentamiento conserva su tope de siempre.
 */
final class AotCache {

    private AotCache() {
    }

    /** {@code true} si se pidió una caché AOT, no está apagada y su archivo está mapeado en este proceso. */
    static boolean inUse() {
        try {
            HotSpotDiagnosticMXBean jvm = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            String cache = jvm.getVMOption("AOTCache").getValue();
            String mode = jvm.getVMOption("AOTMode").getValue();
            if (cache == null || cache.isBlank() || "off".equals(mode)) {
                return false;
            }
            return mapped(Path.of(cache).toAbsolutePath().normalize().toString(), Path.of("/proc/self/maps"));
        } catch (RuntimeException | LinkageError _) {
            // Otra JVM que no tiene estas opciones: sin caché AOT.
            return false;
        }
    }

    /** {@code true} si alguna línea del archivo de mapas (formato de {@code /proc/<pid>/maps}) termina en la ruta dada. */
    static boolean mapped(String file, Path maps) {
        Predicate<String> endsWithFile = line -> line.endsWith(" " + file);
        try (Stream<String> lines = Files.lines(maps)) {
            return lines.anyMatch(endsWithFile);
        } catch (IOException | RuntimeException _) {
            return false;
        }
    }
}
