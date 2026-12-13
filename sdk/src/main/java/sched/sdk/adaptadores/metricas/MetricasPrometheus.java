package sched.sdk.adaptadores.metricas;

import io.prometheus.metrics.core.datapoints.CounterDataPoint;
import io.prometheus.metrics.core.datapoints.DistributionDataPoint;
import io.prometheus.metrics.core.metrics.Counter;
import io.prometheus.metrics.core.metrics.Gauge;
import io.prometheus.metrics.core.metrics.Histogram;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.Unit;
import sched.sdk.aplicacion.Metricas;

/**
 * Las métricas del SDK en el formato de Prometheus (cliente oficial). Todos los medidores, y cada combinación de
 * etiquetas, se crean una vez al construir: en el camino caliente solo se suma o se escribe un número (sin buscar por
 * etiqueta ni crear objetos). Nombres, en español como el resto del SDK, con prefijo {@code sdk_}:
 *
 * <ul>
 *   <li>{@code sdk_ciclos_total{tipo}} y {@code sdk_lectura_duracion_segundos{tipo}}: lecturas de la base, por tipo
 *       {@code incremental} o {@code completo}, y cuánto tarda cada una;</li>
 *   <li>{@code sdk_filas_leidas_total{tipo}}: filas que devolvió la base;</li>
 *   <li>{@code sdk_huellas_total{estado}}: huellas del catálogo {@code calculada} u {@code omitida} (ver
 *       {@code SDK_HUELLA_CADA_MS}); cuenta las de las lecturas completas y las de los ciclos incrementales;</li>
 *   <li>{@code sdk_cambios_publicados_total{tipo}}: cambios confirmados por el motor ({@code cupos},
 *       {@code actualizado}, {@code borrado}) y {@code sdk_cargas_completas_total};</li>
 *   <li>{@code sdk_envio_duracion_seconds}: cuánto tarda el envío de los cambios de un ciclo (del primero escrito a la
 *       confirmación del último), solo en los ciclos que confirmaron cambios; y {@code sdk_envio_cambios_por_ciclo};</li>
 *   <li>{@code sdk_retraso_publicacion_segundos}: del cambio en la base a su confirmación por el motor;</li>
 *   <li>{@code sdk_errores_total{origen}} ({@code base}, {@code motor}, {@code stream}) y
 *       {@code sdk_reconexiones_jdbc_total};</li>
 *   <li>intervalo de lectura: {@code sdk_intervalo_actual_seconds} (lo que se espera entre lecturas),
 *       {@code sdk_intervalo_cambios_total{sentido}} ({@code baja} o {@code sube}) y
 *       {@code sdk_intervalo_protegido_total} (ciclos en que la lectura lenta mantuvo el intervalo alto);</li>
 *   <li>estado: {@code sdk_ultima_sincronizacion_ok} (1 o 0), {@code sdk_ultima_sincronizacion_exitosa_segundos}
 *       (hora de la última sincronización sin errores), {@code sdk_ultimo_seq} y {@code sdk_stream_abierto}.</li>
 * </ul>
 */
public final class MetricasPrometheus implements Metricas {

    private static final double[] SEGUNDOS_LECTURA = {0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5};
    private static final double[] SEGUNDOS_ENVIO = {0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5, 10, 30};
    private static final double[] SEGUNDOS_RETRASO = {0.1, 0.25, 0.5, 1, 2, 3, 5, 10, 20, 30, 60, 120};

    private final PrometheusRegistry registro;

    private final CounterDataPoint ciclosIncremental;
    private final CounterDataPoint ciclosCompleto;
    private final DistributionDataPoint duracionIncremental;
    private final DistributionDataPoint duracionCompleto;
    private final CounterDataPoint filasIncremental;
    private final CounterDataPoint filasCompleto;
    private final CounterDataPoint huellasCalculadas;
    private final CounterDataPoint huellasOmitidas;
    private final CounterDataPoint cambiosCupos;
    private final CounterDataPoint cambiosActualizado;
    private final CounterDataPoint cambiosBorrado;
    private final CounterDataPoint cargasCompletas;
    private final Histogram envioDuracion;
    private final Histogram envioCambios;
    private final Histogram retraso;
    private final CounterDataPoint errorBase;
    private final CounterDataPoint errorMotor;
    private final CounterDataPoint errorStream;
    private final CounterDataPoint reconexiones;
    private final Gauge intervaloActual;
    private final CounterDataPoint intervaloBaja;
    private final CounterDataPoint intervaloSube;
    private final CounterDataPoint intervaloProtegido;
    private final Gauge ultimaOk;
    private final Gauge ultimaExitosa;
    private final Gauge ultimoSeq;
    private final Gauge streamAbierto;

    public MetricasPrometheus() {
        this(new PrometheusRegistry());
    }

    /**
     * Sin "exemplars" (enlaces a trazas): el SDK no tiene trazas, y así cada medición es solo sumar un número, sin
     * muestreo ni dependencia de OpenTelemetry.
     */
    public MetricasPrometheus(PrometheusRegistry registro) {
        this.registro = registro;

        Counter ciclos = Counter.builder().withoutExemplars().name("sdk_ciclos_total")
                .help("Lecturas de la base de la universidad, por tipo (incremental o completo).")
                .labelNames("tipo").register(registro);
        ciclosIncremental = ciclos.labelValues("incremental");
        ciclosCompleto = ciclos.labelValues("completo");

        Histogram duracion = Histogram.builder().withoutExemplars().name("sdk_lectura_duracion_seconds").unit(Unit.SECONDS)
                .help("Cuánto tarda cada lectura de la base, por tipo (incremental o completo).")
                .classicUpperBounds(SEGUNDOS_LECTURA).labelNames("tipo").register(registro);
        duracionIncremental = duracion.labelValues("incremental");
        duracionCompleto = duracion.labelValues("completo");

        Counter filas = Counter.builder().withoutExemplars().name("sdk_filas_leidas_total")
                .help("Filas que devolvió la base de la universidad, por tipo de lectura.")
                .labelNames("tipo").register(registro);
        filasIncremental = filas.labelValues("incremental");
        filasCompleto = filas.labelValues("completo");

        Counter huellas = Counter.builder().withoutExemplars().name("sdk_huellas_total")
                .help("Huellas del catálogo (conjunto de grupos y créditos), por estado: calculada u omitida (SDK_HUELLA_CADA_MS).")
                .labelNames("estado").register(registro);
        huellasCalculadas = huellas.labelValues("calculada");
        huellasOmitidas = huellas.labelValues("omitida");

        Counter cambios = Counter.builder().withoutExemplars().name("sdk_cambios_publicados_total")
                .help("Cambios que el motor confirmó, por tipo (cupos, actualizado o borrado).")
                .labelNames("tipo").register(registro);
        cambiosCupos = cambios.labelValues("cupos");
        cambiosActualizado = cambios.labelValues("actualizado");
        cambiosBorrado = cambios.labelValues("borrado");
        cargasCompletas = Counter.builder().withoutExemplars().name("sdk_cargas_completas_total")
                .help("Cargas completas del catálogo al motor.").register(registro).labelValues();

        envioDuracion = Histogram.builder().withoutExemplars().name("sdk_envio_duracion_seconds").unit(Unit.SECONDS)
                .help("Segundos que tarda el envío de los cambios de un ciclo, del primero escrito a la confirmación del último "
                        + "(solo ciclos que confirmaron cambios).")
                .classicUpperBounds(SEGUNDOS_ENVIO).register(registro);
        envioCambios = Histogram.builder().withoutExemplars().name("sdk_envio_cambios_por_ciclo")
                .help("Cambios confirmados en un ciclo que envió cambios.")
                .classicUpperBounds(1, 2, 5, 10, 25, 50, 100, 250, 500, 1000, 2500).register(registro);

        retraso = Histogram.builder().withoutExemplars().name("sdk_retraso_publicacion_seconds").unit(Unit.SECONDS)
                .help("Segundos entre el cambio en la base (updated_at) y su confirmación por el motor. Solo lectura incremental.")
                .classicUpperBounds(SEGUNDOS_RETRASO).register(registro);

        Counter errores = Counter.builder().withoutExemplars().name("sdk_errores_total")
                .help("Errores recuperables, por origen (base, motor o stream).")
                .labelNames("origen").register(registro);
        errorBase = errores.labelValues("base");
        errorMotor = errores.labelValues("motor");
        errorStream = errores.labelValues("stream");
        reconexiones = Counter.builder().withoutExemplars().name("sdk_reconexiones_jdbc_total")
                .help("Veces que se reabrió la conexión JDBC a la base porque se había caído.")
                .register(registro).labelValues();

        intervaloActual = Gauge.builder().withoutExemplars().name("sdk_intervalo_actual_seconds").unit(Unit.SECONDS)
                .help("Segundos que el SDK espera entre una lectura de la base y la siguiente (varía si el intervalo es adaptable).")
                .register(registro);
        Counter intervaloCambios = Counter.builder().withoutExemplars().name("sdk_intervalo_cambios_total")
                .help("Veces que cambió el intervalo de lectura, por sentido (baja o sube).")
                .labelNames("sentido").register(registro);
        intervaloBaja = intervaloCambios.labelValues("baja");
        intervaloSube = intervaloCambios.labelValues("sube");
        intervaloProtegido = Counter.builder().withoutExemplars().name("sdk_intervalo_protegido_total")
                .help("Ciclos en que la lectura de la base tardó tanto que el intervalo no pudo bajar a lo que pedía la política.")
                .register(registro).labelValues();

        ultimaOk = Gauge.builder().withoutExemplars().name("sdk_ultima_sincronizacion_ok")
                .help("1 si el último ciclo terminó sin errores de la base ni del motor, 0 si no.").register(registro);
        ultimaExitosa = Gauge.builder().withoutExemplars().name("sdk_ultima_sincronizacion_exitosa_seconds").unit(Unit.SECONDS)
                .help("Hora (segundos desde 1970) del último ciclo sin errores.").register(registro);
        ultimoSeq = Gauge.builder().withoutExemplars().name("sdk_ultimo_seq")
                .help("Último seq confirmado por el motor.").register(registro);
        streamAbierto = Gauge.builder().withoutExemplars().name("sdk_stream_abierto")
                .help("1 si el stream de cambios hacia el motor está abierto.").register(registro);
    }

    public PrometheusRegistry registro() {
        return registro;
    }

    @Override
    public void lectura(boolean completa, long filas, long milisegundos) {
        double segundos = milisegundos / 1000.0;
        if (completa) {
            ciclosCompleto.inc();
            duracionCompleto.observe(segundos);
            filasCompleto.inc((double) filas);
        } else {
            ciclosIncremental.inc();
            duracionIncremental.observe(segundos);
            filasIncremental.inc((double) filas);
        }
    }

    @Override
    public void huella(boolean calculada) {
        (calculada ? huellasCalculadas : huellasOmitidas).inc();
    }

    @Override
    public void cambioPublicado(TipoCambio tipo) {
        switch (tipo) {
            case CUPOS -> cambiosCupos.inc();
            case ACTUALIZADO -> cambiosActualizado.inc();
            case BORRADO -> cambiosBorrado.inc();
        }
    }

    @Override
    public void envioDeCiclo(double segundos, int cambios) {
        envioDuracion.observe(Math.max(0, segundos));
        envioCambios.observe(cambios);
    }

    @Override
    public void retrasoPublicacion(double segundos) {
        retraso.observe(Math.max(0, segundos));
    }

    @Override
    public void cargaCompleta() {
        cargasCompletas.inc();
    }

    @Override
    public void error(Origen origen) {
        switch (origen) {
            case BASE -> errorBase.inc();
            case MOTOR -> errorMotor.inc();
            case STREAM -> errorStream.inc();
        }
    }

    @Override
    public void reconexionJdbc() {
        reconexiones.inc();
    }

    @Override
    public void cicloTerminado(boolean ok, long seq, double ahoraSegundos) {
        ultimaOk.set(ok ? 1 : 0);
        ultimoSeq.set(seq);
        if (ok) {
            ultimaExitosa.set(ahoraSegundos);
        }
    }

    @Override
    public void intervalo(long milisegundos) {
        intervaloActual.set(milisegundos / 1000.0);
    }

    @Override
    public void cambioDeIntervalo(boolean baja) {
        (baja ? intervaloBaja : intervaloSube).inc();
    }

    @Override
    public void intervaloProtegido() {
        intervaloProtegido.inc();
    }

    @Override
    public void streamAbierto(boolean abierto) {
        streamAbierto.set(abierto ? 1 : 0);
    }
}
