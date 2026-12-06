package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.sdk.aplicacion.LectorIncrementalTest.BaseFalsa;
import sched.sdk.aplicacion.SincronizadorTest.EstadoFalso;
import sched.sdk.aplicacion.SincronizadorTest.MotorFalso;
import sched.sdk.dominio.Cambio;

/** El ciclo completo con la lectura incremental: los eventos son los mismos y no se duplican al releer el solape. */
class SincronizadorIncrementalTest {

    BaseFalsa base;
    MotorFalso motor;
    Sincronizador sync;
    SincronizadorTest.RelojFalso reloj;

    @BeforeEach
    void preparar() {
        base = new BaseFalsa();
        base.poner(LectorIncrementalTest.grupo("A", 10));
        base.poner(LectorIncrementalTest.grupo("B", 10));
        motor = new MotorFalso();
        reloj = new SincronizadorTest.RelojFalso();
        LectorIncremental lector = new LectorIncremental(base, reloj, Duration.ofSeconds(10), Duration.ofSeconds(60));
        sync = new Sincronizador(lector, motor, new EstadoFalso(), reloj, Sincronizador.Parametros.porDefecto(),
                new AtomicBoolean()::get);
    }

    @Test
    void unCambioSeEnviaUnaVezAunqueSeVuelvaALeerEnElSolape() {
        sync.iniciar();
        base.poner(LectorIncrementalTest.grupo("A", 9));
        assertEquals(1, sync.ciclo().cupos());
        for (int i = 0; i < 3; i++) {
            assertFalse(sync.ciclo().huboActividad(), "releer A dentro del solape no produce eventos");
        }
        assertEquals(1, motor.envios.size());
        assertEquals(new Cambio.CuposCambiados("A", 9), motor.envios.get(0).cambio());
    }

    @Test
    void unBorradoHaceLecturaCompletaYSeEnviaElEvento() {
        sync.iniciar();
        base.borrar("B");
        Resumen r = sync.ciclo();
        assertEquals(1, r.borrados());
        assertEquals(new Cambio.GrupoBorrado("B"), motor.envios.get(0).cambio());
    }

    @Test
    void cambiarLosCreditosHaceCargaCompletaAlMotor() {
        sync.iniciar();
        base.creditos.put("MAT", 5);
        Resumen r = sync.ciclo();
        assertEquals(1, r.recargas());
        assertEquals(2, motor.cargas.size());
        assertEquals(5, motor.fotosCargadas.get(1).creditos().get("MAT"));
        assertTrue(motor.envios.isEmpty());
        assertEquals(List.of(1L, 2L), motor.cargas);
    }
}
