package sched.sdk.adaptadores.metricas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.management.ThreadMXBean;
import io.prometheus.metrics.expositionformats.PrometheusTextFormatWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import sched.sdk.aplicacion.Metricas.Origen;
import sched.sdk.aplicacion.Metricas.TipoCambio;

class MetricasPrometheusTest {

    private static String texto(MetricasPrometheus m) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        PrometheusTextFormatWriter.builder().build().write(salida, m.registro().scrape());
        return salida.toString();
    }

    @Test
    void exponeLosMedidoresConSusEtiquetasDesdeElPrimerMomento() throws IOException {
        String t = texto(new MetricasPrometheus());
        for (String esperado : new String[] {
                "sdk_ciclos_total{tipo=\"incremental\"} 0.0", "sdk_ciclos_total{tipo=\"completo\"} 0.0",
                "sdk_cambios_publicados_total{tipo=\"cupos\"} 0.0", "sdk_errores_total{origen=\"stream\"} 0.0",
                "sdk_reconexiones_jdbc_total 0.0", "sdk_huellas_total{estado=\"calculada\"} 0.0",
                "sdk_huellas_total{estado=\"omitida\"} 0.0", "sdk_cargas_completas_total 0.0", "sdk_ultima_sincronizacion_ok 0.0",
                "sdk_stream_abierto 0.0", "sdk_intervalo_actual_seconds 0.0", "sdk_intervalo_cambios_total{sentido=\"baja\"} 0.0",
                "sdk_intervalo_cambios_total{sentido=\"sube\"} 0.0", "sdk_intervalo_protegido_total 0.0", "sdk_retraso_publicacion_seconds_count 0",
                "sdk_lectura_duracion_seconds_count{tipo=\"completo\"} 0"}) {
            assertTrue(t.contains(esperado), "falta " + esperado + " en:\n" + t);
        }
    }

    @Test
    void exponeLaDuracionDelEnvioDeCadaCicloYCuantosCambiosConfirmo() throws IOException {
        MetricasPrometheus m = new MetricasPrometheus();
        String vacio = texto(m);
        assertTrue(vacio.contains("sdk_envio_duracion_seconds_count 0"), vacio);
        assertTrue(vacio.contains("sdk_envio_cambios_por_ciclo_count 0"), vacio);
        m.envioDeCiclo(0.012, 40);
        m.envioDeCiclo(1.5, 400);
        m.envioDeCiclo(-0.001, 1); // el reloj no retrocede, pero nunca se informa un negativo
        String t = texto(m);
        for (String esperado : new String[] {"sdk_envio_duracion_seconds_count 3", "sdk_envio_duracion_seconds_bucket{le=\"0.025\"} 2",
                "sdk_envio_duracion_seconds_bucket{le=\"2.5\"} 3", "sdk_envio_cambios_por_ciclo_count 3", "sdk_envio_cambios_por_ciclo_sum 441.0"}) {
            assertTrue(t.contains(esperado), "falta " + esperado + " en:\n" + t);
        }
    }

    @Test
    void exponeElIntervaloActualSusCambiosYLaProteccion() throws IOException {
        MetricasPrometheus m = new MetricasPrometheus();
        m.intervalo(750);
        m.cambioDeIntervalo(false);
        m.cambioDeIntervalo(true);
        m.cambioDeIntervalo(true);
        m.intervaloProtegido();
        String t = texto(m);
        for (String esperado : new String[] {"sdk_intervalo_actual_seconds 0.75", "sdk_intervalo_cambios_total{sentido=\"baja\"} 2.0",
                "sdk_intervalo_cambios_total{sentido=\"sube\"} 1.0", "sdk_intervalo_protegido_total 1.0"}) {
            assertTrue(t.contains(esperado), "falta " + esperado + " en:\n" + t);
        }
    }

    @Test
    void cuentaLecturasCambiosErroresYEstado() throws IOException {
        MetricasPrometheus m = new MetricasPrometheus();
        m.lectura(false, 4, 20);
        m.lectura(false, 6, 30);
        m.lectura(true, 1800, 250);
        m.cambioPublicado(TipoCambio.CUPOS);
        m.cambioPublicado(TipoCambio.CUPOS);
        m.cambioPublicado(TipoCambio.ACTUALIZADO);
        m.cambioPublicado(TipoCambio.BORRADO);
        m.cargaCompleta();
        m.huella(true);
        m.huella(false);
        m.huella(false);
        m.error(Origen.BASE);
        m.error(Origen.MOTOR);
        m.error(Origen.MOTOR);
        m.reconexionJdbc();
        m.retrasoPublicacion(1.5);
        m.retrasoPublicacion(-0.2); // el reloj de la base puede ir adelantado: nunca negativo
        m.streamAbierto(true);
        m.cicloTerminado(true, 42, 1_800_000_000.0);
        String t = texto(m);

        assertTrue(t.contains("sdk_ciclos_total{tipo=\"incremental\"} 2.0"), t);
        assertTrue(t.contains("sdk_ciclos_total{tipo=\"completo\"} 1.0"), t);
        assertTrue(t.contains("sdk_filas_leidas_total{tipo=\"incremental\"} 10.0"), t);
        assertTrue(t.contains("sdk_filas_leidas_total{tipo=\"completo\"} 1800.0"), t);
        assertTrue(t.contains("sdk_lectura_duracion_seconds_count{tipo=\"incremental\"} 2"), t);
        assertTrue(t.contains("sdk_lectura_duracion_seconds_sum{tipo=\"incremental\"} 0.05"), t);
        assertTrue(t.contains("sdk_cambios_publicados_total{tipo=\"cupos\"} 2.0"), t);
        assertTrue(t.contains("sdk_cambios_publicados_total{tipo=\"actualizado\"} 1.0"), t);
        assertTrue(t.contains("sdk_cambios_publicados_total{tipo=\"borrado\"} 1.0"), t);
        assertTrue(t.contains("sdk_cargas_completas_total 1.0"), t);
        assertTrue(t.contains("sdk_huellas_total{estado=\"calculada\"} 1.0"), t);
        assertTrue(t.contains("sdk_huellas_total{estado=\"omitida\"} 2.0"), t);
        assertTrue(t.contains("sdk_errores_total{origen=\"base\"} 1.0"), t);
        assertTrue(t.contains("sdk_errores_total{origen=\"motor\"} 2.0"), t);
        assertTrue(t.contains("sdk_reconexiones_jdbc_total 1.0"), t);
        assertTrue(t.contains("sdk_retraso_publicacion_seconds_count 2"), t);
        assertTrue(t.contains("sdk_retraso_publicacion_seconds_bucket{le=\"2.0\"} 2"), t);
        assertTrue(t.contains("sdk_stream_abierto 1.0"), t);
        assertTrue(t.contains("sdk_ultimo_seq 42.0"), t);
        assertTrue(t.contains("sdk_ultima_sincronizacion_ok 1.0"), t);
        assertTrue(t.contains("sdk_ultima_sincronizacion_exitosa_seconds 1.8E9"), t);
    }

    @Test
    void unCicloConErroresNoAdelantaLaHoraDeLaUltimaSincronizacionExitosa() throws IOException {
        MetricasPrometheus m = new MetricasPrometheus();
        m.cicloTerminado(true, 1, 1000);
        m.cicloTerminado(false, 1, 2000);
        String t = texto(m);
        assertTrue(t.contains("sdk_ultima_sincronizacion_ok 0.0"), t);
        assertTrue(t.contains("sdk_ultima_sincronizacion_exitosa_seconds 1000.0"), t);
    }

    /**
     * Medir es sumar números en objetos ya creados: el costo no crece con las filas leídas (se suman de una vez al final
     * de la lectura) y, por llamada, la asignación es de unos pocos bytes (el contador de la histograma), no de objetos
     * por fila ni por etiqueta.
     */
    @Test
    void medirNoAsignaMemoriaPorFilaNiBuscaEtiquetasEnElCaminoCaliente() {
        MetricasPrometheus m = new MetricasPrometheus();
        ThreadMXBean hilos = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Runnable ciclo = () -> {
            m.lectura(false, 1_000_000, 12);
            m.cambioPublicado(TipoCambio.CUPOS);
            m.retrasoPublicacion(0.8);
            m.cicloTerminado(true, 7, 1.0);
        };
        for (int i = 0; i < 50_000; i++) {
            ciclo.run();
        }
        long antes = hilos.getCurrentThreadAllocatedBytes();
        int vueltas = 200_000;
        for (int i = 0; i < vueltas; i++) {
            ciclo.run();
        }
        long bytes = hilos.getCurrentThreadAllocatedBytes() - antes;
        assertTrue(bytes / vueltas <= 64, "se asignaron " + bytes / vueltas + " bytes por ciclo de medición");
    }

    @Test
    void elServidorEntregaElFormatoDePrometheusEnMetrics() throws Exception {
        MetricasPrometheus m = new MetricasPrometheus();
        m.cambioPublicado(TipoCambio.CUPOS);
        try (ServidorMetricas servidor = ServidorMetricas.iniciar("127.0.0.1", 0, m.registro())) {
            HttpClient http = HttpClient.newHttpClient();
            URI uri = URI.create("http://127.0.0.1:" + servidor.puerto() + "/metrics");
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, r.statusCode());
            assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/plain"));
            assertTrue(r.body().contains("sdk_cambios_publicados_total{tipo=\"cupos\"} 1.0"), r.body());

            HttpResponse<String> post = http.send(HttpRequest.newBuilder(uri)
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(405, post.statusCode());
            HttpResponse<String> otra = http.send(HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + servidor.puerto() + "/otra")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(404, otra.statusCode());
        }
    }
}
