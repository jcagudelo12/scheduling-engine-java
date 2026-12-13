package sched.sdk.adaptadores.metricas;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.prometheus.metrics.expositionformats.PrometheusTextFormatWriter;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sirve {@code GET /metrics} en el formato de texto de Prometheus con el servidor HTTP que ya trae el JDK (no hay
 * dependencias nuevas). Un solo hilo, de fondo: Prometheus raspa cada pocos segundos y la respuesta es pequeña. Solo
 * lectura y sin datos de estudiantes; aun así, no se publica fuera de la red interna de Docker.
 */
public final class ServidorMetricas implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ServidorMetricas.class);

    private final HttpServer servidor;
    private final ExecutorService ejecutor;
    private final PrometheusRegistry registro;
    private final PrometheusTextFormatWriter escritor = PrometheusTextFormatWriter.builder().build();

    private ServidorMetricas(HttpServer servidor, ExecutorService ejecutor, PrometheusRegistry registro) {
        this.servidor = servidor;
        this.ejecutor = ejecutor;
        this.registro = registro;
    }

    /** Abre el puerto ({@code 0} = uno libre al azar, para las pruebas) y empieza a atender. */
    public static ServidorMetricas iniciar(String direccion, int puerto, PrometheusRegistry registro) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(direccion, puerto), 4);
        ExecutorService ejecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "metricas-http");
            t.setDaemon(true);
            return t;
        });
        ServidorMetricas s = new ServidorMetricas(http, ejecutor, registro);
        http.createContext("/metrics", s::atender);
        http.setExecutor(ejecutor);
        http.start();
        log.info("Métricas en http://{}:{}/metrics", direccion, s.puerto());
        return s;
    }

    public int puerto() {
        return servidor.getAddress().getPort();
    }

    private void atender(HttpExchange intercambio) throws IOException {
        try (intercambio) {
            if (!"GET".equals(intercambio.getRequestMethod()) && !"HEAD".equals(intercambio.getRequestMethod())) {
                intercambio.getResponseHeaders().set("Allow", "GET, HEAD");
                intercambio.sendResponseHeaders(405, -1);
                return;
            }
            ByteArrayOutputStream cuerpo = new ByteArrayOutputStream(8192);
            escritor.write(cuerpo, registro.scrape());
            intercambio.getResponseHeaders().set("Content-Type", escritor.getContentType());
            if ("HEAD".equals(intercambio.getRequestMethod())) {
                intercambio.sendResponseHeaders(200, -1);
                return;
            }
            intercambio.sendResponseHeaders(200, cuerpo.size());
            cuerpo.writeTo(intercambio.getResponseBody());
        }
    }

    @Override
    public void close() {
        servidor.stop(0);
        // HttpServer.stop no cierra el ejecutor que se le dio.
        ejecutor.shutdownNow();
    }
}
