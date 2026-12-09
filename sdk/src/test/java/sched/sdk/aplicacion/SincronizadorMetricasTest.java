package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.sdk.aplicacion.Metricas.Origen;
import sched.sdk.aplicacion.Metricas.TipoCambio;
import sched.sdk.aplicacion.SincronizadorTest.EstadoFalso;
import sched.sdk.aplicacion.SincronizadorTest.FuenteFalsa;
import sched.sdk.aplicacion.SincronizadorTest.MotorFalso;
import sched.sdk.aplicacion.SincronizadorTest.RelojFalso;
import sched.sdk.dominio.FotoCatalogo;

/** El ciclo informa lo que mide: lecturas, cambios, errores, retraso y estado de la última sincronización. */
class SincronizadorMetricasTest {

    /** Anota todo lo que se mide. */
    static final class Registro implements Metricas {
        final List<String> lecturas = new ArrayList<>();
        final Map<TipoCambio, Integer> cambios = new EnumMap<>(TipoCambio.class);
        final Map<Origen, Integer> errores = new EnumMap<>(Origen.class);
        final List<Double> retrasos = new ArrayList<>();
        final List<Boolean> ciclosOk = new ArrayList<>();
        final List<Boolean> streams = new ArrayList<>();
        int cargas;
        long ultimoSeq;
        double ultimaHora;

        @Override
        public void lectura(boolean completa, long filas, long milisegundos) {
            lecturas.add((completa ? "completa" : "incremental") + ":" + filas + ":" + milisegundos);
        }

        @Override
        public void cambioPublicado(TipoCambio tipo) {
            cambios.merge(tipo, 1, Integer::sum);
        }

        @Override
        public void retrasoPublicacion(double segundos) {
            retrasos.add(segundos);
        }

        @Override
        public void cargaCompleta() {
            cargas++;
        }

        @Override
        public void error(Origen origen) {
            errores.merge(origen, 1, Integer::sum);
        }

        @Override
        public void cicloTerminado(boolean ok, long seq, double ahoraSegundos) {
            ciclosOk.add(ok);
            ultimoSeq = seq;
            ultimaHora = ahoraSegundos;
        }

        @Override
        public void streamAbierto(boolean abierto) {
            streams.add(abierto);
        }
    }

    /** Una fuente que informa cómo fue la lectura y cuándo se modificó cada grupo. */
    static final class FuenteConInfo extends FuenteFalsa {
        InfoLectura info;
        Instant modificado;

        @Override
        public InfoLectura infoUltimaLectura() {
            return info;
        }

        @Override
        public Instant modificadoEn(String idGrupo) {
            return modificado;
        }
    }

    FuenteConInfo fuente;
    MotorFalso motor;
    RelojFalso reloj;
    Registro registro;
    Sincronizador sync;

    @BeforeEach
    void preparar() {
        fuente = new FuenteConInfo();
        motor = new MotorFalso();
        reloj = new RelojFalso();
        registro = new Registro();
        sync = new Sincronizador(fuente, motor, new EstadoFalso(), reloj, Sincronizador.Parametros.porDefecto(),
                new AtomicBoolean()::get, registro);
    }

    private static FotoCatalogo foto(int libresA) {
        return SincronizadorTest.foto(SincronizadorTest.grupo("A", libresA));
    }

    @Test
    void elArranqueCuentaLaCargaCompletaYAbreElStream() {
        fuente.actual = foto(5);
        sync.iniciar();
        assertEquals(1, registro.cargas);
        assertEquals(List.of(true), registro.streams);
        assertEquals(List.of(true), registro.ciclosOk);
        assertEquals(1L, registro.ultimoSeq);
    }

    @Test
    void cuentaLaLecturaYLosCambiosPublicadosPorTipo() {
        fuente.actual = foto(5);
        sync.iniciar();
        fuente.info = new FuenteAcademica.InfoLectura("incremental", 7, 12, null);
        fuente.actual = foto(4);
        sync.ciclo();
        fuente.actual = SincronizadorTest.foto();
        sync.ciclo();

        assertEquals(List.of("incremental:7:12", "incremental:7:12"), registro.lecturas);
        assertEquals(1, registro.cambios.get(TipoCambio.CUPOS));
        assertEquals(1, registro.cambios.get(TipoCambio.BORRADO));
        assertEquals(List.of(true, true, true), registro.ciclosOk);
        assertEquals(3L, registro.ultimoSeq);
    }

    @Test
    void unaLecturaCompletaSeCuentaComoCompleta() {
        fuente.actual = foto(5);
        sync.iniciar();
        fuente.info = new FuenteAcademica.InfoLectura("completa", 1800, 80, "lectura completa periódica");
        sync.ciclo();
        assertEquals(List.of("completa:1800:80"), registro.lecturas);
    }

    @Test
    void midePorCuantoTiempoSeRetrasoLaPublicacion() {
        fuente.actual = foto(5);
        sync.iniciar();
        fuente.modificado = reloj.ahora().minusMillis(2500);
        fuente.actual = foto(4);
        sync.ciclo();
        assertEquals(1, registro.retrasos.size());
        assertEquals(2.5, registro.retrasos.get(0), 1e-9);
    }

    @Test
    void sinMarcaDeModificacionNoHayRetraso() {
        fuente.actual = foto(5);
        sync.iniciar();
        fuente.actual = foto(4);
        sync.ciclo();
        assertTrue(registro.retrasos.isEmpty());
    }

    @Test
    void siLaBaseFallaSeCuentaElErrorYElCicloNoEsOk() {
        fuente.actual = foto(5);
        sync.iniciar();
        fuente.fallos = 1;
        sync.ciclo();
        assertEquals(1, registro.errores.get(Origen.BASE));
        assertEquals(false, registro.ciclosOk.get(registro.ciclosOk.size() - 1));
        sync.ciclo();
        assertEquals(true, registro.ciclosOk.get(registro.ciclosOk.size() - 1), "se recupera en el siguiente ciclo");
    }

    @Test
    void siSeCaeElStreamSeCuentaElErrorYElStreamSeMarcaCerrado() {
        fuente.actual = foto(5);
        motor.guiones.add((seq, c) -> {
            throw new CanalDeCambios.CanalCaido("se cortó", null);
        });
        sync.iniciar();
        fuente.actual = foto(4);
        sync.ciclo();
        assertEquals(1, registro.errores.get(Origen.STREAM));
        assertEquals(List.of(true, false, true), registro.streams, "abierto, caído, reabierto");
        assertEquals(1, registro.cambios.get(TipoCambio.CUPOS), "el cambio se reenvía y se confirma");
    }

    @Test
    void siElMotorNoRespondeAlCargarSeCuentaCadaIntento() {
        fuente.actual = foto(5);
        motor.fallosDeCarga = 2;
        assertTrue(sync.iniciar());
        assertEquals(2, registro.errores.get(Origen.MOTOR));
        assertEquals(1, registro.cargas);
        assertFalse(registro.ciclosOk.isEmpty());
        assertEquals(true, registro.ciclosOk.get(0), "los reintentos del arranque no dejan el estado en error");
        assertEquals(Duration.ofSeconds(3), Duration.ofSeconds(reloj.esperas.stream().mapToLong(Duration::toSeconds).sum()));
    }
}
