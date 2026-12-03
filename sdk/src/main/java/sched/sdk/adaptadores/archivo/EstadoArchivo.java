package sched.sdk.adaptadores.archivo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.aplicacion.EstadoLocal;

/**
 * El estado en un archivo JSON diminuto: {@code {"ultimo_seq": 42}}. Se escribe en un archivo temporal de la misma
 * carpeta y se renombra, así un corte a mitad de escritura nunca deja un archivo roto. Un archivo ilegible se
 * ignora (la carga completa del arranque acepta cualquier seq, no se pierde nada).
 */
public final class EstadoArchivo implements EstadoLocal {

    private static final Logger log = LoggerFactory.getLogger(EstadoArchivo.class);
    private static final Pattern SEQ = Pattern.compile("\"ultimo_seq\"\\s*:\\s*(\\d+)");

    private final Path archivo;

    public EstadoArchivo(Path archivo) {
        this.archivo = archivo.toAbsolutePath();
    }

    @Override
    public OptionalLong ultimoSeq() {
        if (!Files.isRegularFile(archivo)) {
            return OptionalLong.empty();
        }
        try {
            Matcher m = SEQ.matcher(Files.readString(archivo, StandardCharsets.UTF_8));
            if (m.find()) {
                return OptionalLong.of(Long.parseLong(m.group(1)));
            }
            log.warn("El archivo de estado {} no tiene ultimo_seq; se ignora", archivo);
        } catch (IOException | NumberFormatException e) {
            log.warn("No se pudo leer el archivo de estado {} ({}); se ignora", archivo, e.getMessage());
        }
        return OptionalLong.empty();
    }

    @Override
    public void guardar(long ultimoSeq) {
        try {
            Path carpeta = archivo.getParent();
            Files.createDirectories(carpeta);
            Path temporal = Files.createTempFile(carpeta, archivo.getFileName() + ".", ".tmp");
            try {
                Files.writeString(temporal, "{\"ultimo_seq\": " + ultimoSeq + "}\n", StandardCharsets.UTF_8);
                Files.move(temporal, archivo, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporal);
            }
        } catch (IOException e) {
            // Perder el estado no es grave (ver arriba): se avisa y se sigue sincronizando.
            log.warn("No se pudo guardar el estado en {}: {}", archivo, e.getMessage());
        }
    }
}
