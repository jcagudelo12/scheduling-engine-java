package sched.sdk.adaptadores.archivo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.OptionalLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EstadoArchivoTest {

    @TempDir
    Path carpeta;

    @Test
    void sinArchivoNoHayEstado() {
        assertEquals(OptionalLong.empty(), new EstadoArchivo(carpeta.resolve("estado.json")).ultimoSeq());
    }

    @Test
    void guardarYLeerDevuelveElMismoSeq() {
        Path archivo = carpeta.resolve("sub/estado.json");
        new EstadoArchivo(archivo).guardar(12345678901L);
        assertEquals(OptionalLong.of(12345678901L), new EstadoArchivo(archivo).ultimoSeq());
    }

    @Test
    void guardarReemplazaYNoDejaTemporales() throws IOException {
        Path archivo = carpeta.resolve("estado.json");
        EstadoArchivo estado = new EstadoArchivo(archivo);
        estado.guardar(1);
        estado.guardar(2);
        assertEquals(OptionalLong.of(2), estado.ultimoSeq());
        try (Stream<Path> archivos = Files.list(carpeta)) {
            assertEquals(1, archivos.count(), "solo debe quedar el archivo final, sin .tmp");
        }
        assertTrue(Files.readString(archivo).contains("ultimo_seq"));
    }

    @Test
    void unArchivoRotoSeIgnora() throws IOException {
        Path archivo = carpeta.resolve("estado.json");
        Files.writeString(archivo, "{\"ultimo_seq\": ");
        assertEquals(OptionalLong.empty(), new EstadoArchivo(archivo).ultimoSeq());
    }
}
