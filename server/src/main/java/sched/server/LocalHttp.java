package sched.server;

import java.net.http.HttpClient;
import java.time.Duration;

/** Cliente HTTP a {@code localhost} para el calentamiento y el entrenamiento AOT (mismo servidor, sin red). */
final class LocalHttp {

    /** Tiempo máximo para abrir la conexión: es el mismo proceso, tarda milisegundos o no está. */
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

    private LocalHttp() {}

    static HttpClient newClient() {
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(CONNECT_TIMEOUT).build();
    }
}
