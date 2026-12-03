package sched.sdk;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.adaptadores.archivo.EstadoArchivo;
import sched.sdk.adaptadores.grpc.MotorGrpc;
import sched.sdk.adaptadores.postgres.FuentePostgres;
import sched.sdk.aplicacion.RelojReal;
import sched.sdk.aplicacion.Sincronizador;

/**
 * Punto de entrada del agente: lee la configuración del entorno, arma los adaptadores y corre el ciclo hasta que
 * llegue SIGTERM/SIGINT. Se compone a mano (sin framework): son cuatro piezas.
 */
public final class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        Configuracion config;
        try {
            config = Configuracion.desde(System.getenv());
        } catch (Configuracion.ConfiguracionInvalida e) {
            System.err.println("error de configuración: " + e.getMessage() + " (ver sdk/README.md)");
            System.exit(2);
            return;
        }
        log.info("Iniciando el SDK: {}", config);

        CountDownLatch parada = new CountDownLatch(1);
        MotorGrpc motor;
        try {
            motor = MotorGrpc.crear(config.motor(),
                    config.tls() ? MotorGrpc.tlsMutuo(config.tlsCert(), config.tlsLlave(), config.tlsCa()) : MotorGrpc.sinTls(),
                    config.gruposPorBloque(), config.esperaCarga());
        } catch (IOException e) {
            System.err.println("error de configuración: no se pueden leer los certificados TLS: " + e.getMessage());
            System.exit(2);
            return;
        }
        Sincronizador sincronizador = new Sincronizador(
                new FuentePostgres(config.dbUrl(), config.dbUsuario(), config.dbClave(),
                        config.sqlGrupos(), config.sqlAsignaturas(), config.sqlReglas()),
                motor,
                new EstadoArchivo(config.estado()),
                new RelojReal(parada),
                new Sincronizador.Parametros(config.intervalo(), config.esperaRespuesta(), java.time.Duration.ofSeconds(30)),
                () -> parada.getCount() == 0);

        Thread principal = Thread.currentThread();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Señal de apagado: se termina el cambio en curso y se cierra");
            parada.countDown();
            try {
                principal.join(20_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "apagado"));

        sincronizador.ejecutar();
    }
}
