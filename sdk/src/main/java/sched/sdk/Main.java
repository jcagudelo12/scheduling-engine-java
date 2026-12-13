package sched.sdk;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.adaptadores.archivo.EstadoArchivo;
import sched.sdk.adaptadores.grpc.MotorGrpc;
import sched.sdk.adaptadores.metricas.MetricasPrometheus;
import sched.sdk.adaptadores.metricas.ServidorMetricas;
import sched.sdk.adaptadores.jdbc.FuenteJdbc;
import sched.sdk.aplicacion.FuenteAcademica;
import sched.sdk.aplicacion.LectorIncremental;
import sched.sdk.aplicacion.Metricas;
import sched.sdk.aplicacion.RelojReal;
import sched.sdk.aplicacion.Sincronizador;

/**
 * Punto de entrada del agente: lee la configuración del entorno, arma los adaptadores y corre el ciclo hasta que
 * llegue SIGTERM/SIGINT. Se compone a mano (sin framework): son cuatro piezas.
 */
public final class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);
    /** Cuánto espera la señal de apagado a que el hilo principal termine el cambio en curso y cierre. */
    private static final java.time.Duration ESPERA_APAGADO = java.time.Duration.ofSeconds(20);

    private Main() {
    }

    /** MySQL, MariaDB y Oracle no van dentro del jar (ADR 0018): si su controlador no está en el classpath, se avisa al arrancar. */
    static boolean hayControlador(String url) {
        try {
            java.sql.DriverManager.getDriver(url);
            return true;
        } catch (java.sql.SQLException e) {
            return false;
        }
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
        if (!hayControlador(config.dbUrl())) {
            System.err.println("error de configuración: no hay controlador JDBC para la base de SDK_DB_URL (" + config.dialecto().name().toLowerCase(java.util.Locale.ROOT) + ")"
                    + ". PostgreSQL y SQL Server vienen en sched-sdk.jar; MySQL, MariaDB y Oracle van aparte: ponga su jar de la carpeta"
                    + " drivers/ en el classpath, por ejemplo  java --enable-native-access=ALL-UNNAMED -cp \"sched-sdk.jar:drivers/*\""
                    + " sched.sdk.Main  (ver sdk/README.md, \"El jar y los controladores\")");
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
        Metricas metricas = Metricas.NINGUNA;
        ServidorMetricas servidorMetricas = null;
        if (config.metricasPuerto() > 0) {
            MetricasPrometheus prometheus = new MetricasPrometheus();
            try {
                servidorMetricas = ServidorMetricas.iniciar(config.metricasDireccion(), config.metricasPuerto(),
                        prometheus.registro());
                metricas = prometheus;
            } catch (IOException e) {
                // Las métricas no son críticas: sin ellas el agente sigue sincronizando.
                log.warn("No se pudo abrir el puerto de métricas {}:{} ({}); el SDK sigue sin métricas",
                        config.metricasDireccion(), config.metricasPuerto(), e.getMessage());
            }
        }
        RelojReal reloj = new RelojReal(parada);
        FuenteJdbc origen = new FuenteJdbc(config.dbUrl(), config.dbUsuario(), config.dbClave(), config.dialecto(),
                config.zonaDb(), config.sqlGrupos(), config.sqlAsignaturas(), config.sqlReglas(), config.sqlCambios(),
                config.sqlHuellas(), config.sqlAhora(), config.tiempoConsultaMs()).conMetricas(metricas);
        FuenteAcademica fuente = origen;
        if (config.deteccion() == Configuracion.Deteccion.INCREMENTAL) {
            if (config.incrementalPosible()) {
                fuente = new LectorIncremental(origen, reloj, config.solape(), config.lecturaCompletaCada(),
                        config.huellaCada()).conMetricas(metricas);
            } else {
                log.warn("SDK_DETECCION=incremental, pero hay consultas propias (SDK_SQL_GRUPOS, SDK_SQL_ASIGNATURAS o "
                        + "SDK_SQL_REGLAS) sin SDK_SQL_CAMBIOS y SDK_SQL_HUELLAS: se usa la lectura completa");
            }
        }
        Sincronizador sincronizador = new Sincronizador(
                fuente,
                motor,
                new EstadoArchivo(config.estado()),
                reloj,
                new Sincronizador.Parametros(config.intervalo(), config.esperaRespuesta(), Sincronizador.Parametros.TOPE_RETROCESO,
                        config.enviosEnVuelo()),
                () -> parada.getCount() == 0,
                metricas);

        Thread principal = Thread.currentThread();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Señal de apagado: se termina el cambio en curso y se cierra");
            parada.countDown();
            try {
                principal.join(ESPERA_APAGADO);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "apagado"));

        try {
            sincronizador.ejecutar();
        } finally {
            if (servidorMetricas != null) {
                servidorMetricas.close();
            }
        }
    }
}
