package sched.sdk.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import sched.sdk.dominio.Diferencias.Cambios;
import sched.sdk.dominio.Diferencias.RecargaCompleta;

class DiferenciasTest {

    static Grupo grupo(String id, int libres) {
        return new Grupo(id, "MAT1", 30, libres, "diurna", "Norte", List.of(new Franja(1, 480, 600)));
    }

    static FotoCatalogo foto(int maxCreditos, Map<String, Integer> creditos, Grupo... grupos) {
        Map<String, Grupo> m = new HashMap<>();
        for (Grupo g : grupos) {
            m.put(g.id(), g);
        }
        return new FotoCatalogo(m, creditos, maxCreditos);
    }

    static List<Cambio> cambios(FotoCatalogo antes, FotoCatalogo despues) {
        return assertInstanceOf(Cambios.class, Diferencias.entre(antes, despues)).lista();
    }

    @Test
    void fotosIgualesNoGeneranNada() {
        FotoCatalogo f = foto(20, Map.of("MAT1", 3), grupo("A", 5), grupo("B", 6));
        assertTrue(cambios(f, f).isEmpty());
    }

    @Test
    void grupoNuevoEsUpsert() {
        FotoCatalogo antes = foto(0, Map.of(), grupo("A", 5));
        FotoCatalogo despues = foto(0, Map.of(), grupo("A", 5), grupo("B", 7));
        assertEquals(List.of(new Cambio.GrupoActualizado(grupo("B", 7))), cambios(antes, despues));
    }

    @Test
    void grupoDesaparecidoEsRemocion() {
        FotoCatalogo antes = foto(0, Map.of(), grupo("A", 5), grupo("B", 7));
        FotoCatalogo despues = foto(0, Map.of(), grupo("A", 5));
        assertEquals(List.of(new Cambio.GrupoBorrado("B")), cambios(antes, despues));
    }

    @Test
    void soloElCupoLibreEsCuposCambiados() {
        assertEquals(List.of(new Cambio.CuposCambiados("A", 4)),
                cambios(foto(0, Map.of(), grupo("A", 5)), foto(0, Map.of(), grupo("A", 4))));
    }

    @Test
    void cualquierOtroCampoEsUpsert() {
        Grupo base = grupo("A", 5);
        List<Grupo> variantes = List.of(
                new Grupo("A", "MAT2", 30, 5, "diurna", "Norte", base.franjas()),
                new Grupo("A", "MAT1", 31, 5, "diurna", "Norte", base.franjas()),
                new Grupo("A", "MAT1", 30, 5, "nocturna", "Norte", base.franjas()),
                new Grupo("A", "MAT1", 30, 5, "diurna", "Sur", base.franjas()),
                new Grupo("A", "MAT1", 30, 5, null, "Norte", base.franjas()),
                new Grupo("A", "MAT1", 30, 5, "diurna", "Norte", List.of(new Franja(2, 480, 600))),
                new Grupo("A", "MAT1", 30, 5, "diurna", "Norte", List.of(new Franja(1, 480, 600), new Franja(3, 60, 120))));
        for (Grupo variante : variantes) {
            assertEquals(List.of(new Cambio.GrupoActualizado(variante)),
                    cambios(foto(0, Map.of(), base), foto(0, Map.of(), variante)), variante.toString());
        }
    }

    @Test
    void cupoTotalYLibreJuntosEsUpsert() {
        Grupo nuevo = new Grupo("A", "MAT1", 40, 9, "diurna", "Norte", grupo("A", 0).franjas());
        assertEquals(List.of(new Cambio.GrupoActualizado(nuevo)),
                cambios(foto(0, Map.of(), grupo("A", 5)), foto(0, Map.of(), nuevo)));
    }

    @Test
    void ordenDeterministaBorradosLuegoUpsertsLuegoCupos() {
        FotoCatalogo antes = foto(0, Map.of(), grupo("A", 5), grupo("C", 5), grupo("E", 5), grupo("F", 5), grupo("G", 5));
        FotoCatalogo despues = foto(0, Map.of(), grupo("A", 1), grupo("B", 2), grupo("D", 2), grupo("E", 4),
                new Grupo("F", "OTRO", 30, 5, null, null, grupo("F", 0).franjas()));
        assertEquals(List.of(
                new Cambio.GrupoBorrado("C"),
                new Cambio.GrupoBorrado("G"),
                new Cambio.GrupoActualizado(grupo("B", 2)),
                new Cambio.GrupoActualizado(grupo("D", 2)),
                new Cambio.GrupoActualizado(new Grupo("F", "OTRO", 30, 5, null, null, grupo("F", 0).franjas())),
                new Cambio.CuposCambiados("A", 1),
                new Cambio.CuposCambiados("E", 4)), cambios(antes, despues));
    }

    @Test
    void cambioDeCreditosOReglasEsRecargaCompleta() {
        FotoCatalogo base = foto(20, Map.of("MAT1", 3), grupo("A", 5));
        assertInstanceOf(RecargaCompleta.class, Diferencias.entre(base, foto(20, Map.of("MAT1", 4), grupo("A", 5))));
        assertInstanceOf(RecargaCompleta.class, Diferencias.entre(base, foto(18, Map.of("MAT1", 3), grupo("A", 5))));
    }

    @Test
    void asignaturaNuevaConCreditosEsRecargaPeroConCeroNo() {
        FotoCatalogo base = foto(20, Map.of("MAT1", 3), grupo("A", 5));
        assertInstanceOf(RecargaCompleta.class,
                Diferencias.entre(base, foto(20, Map.of("MAT1", 3, "FIS1", 4), grupo("A", 5))));
        assertTrue(cambios(base, foto(20, Map.of("MAT1", 3, "FIS1", 0), grupo("A", 5))).isEmpty());
    }

    @Test
    void asignaturaQueDesapareceNoObligaARecargar() {
        FotoCatalogo base = foto(20, Map.of("MAT1", 3, "FIS1", 4), grupo("A", 5));
        assertTrue(cambios(base, foto(20, Map.of("MAT1", 3), grupo("A", 5))).isEmpty());
    }

    @Test
    void aplicarTodosLosCambiosDejaLaFotoIgualALaActual() {
        FotoCatalogo antes = foto(0, Map.of(), grupo("A", 5), grupo("C", 5), grupo("E", 5));
        FotoCatalogo despues = foto(0, Map.of(), grupo("A", 1), grupo("B", 2), grupo("E", 4));
        FotoCatalogo resultado = antes;
        for (Cambio c : cambios(antes, despues)) {
            resultado = resultado.aplicar(c);
        }
        assertEquals(despues, resultado);
    }

    @Test
    void cambiarSoloLasFechasEsUnaActualizacionYElCupoSigueSiendoUnCambioDeCupos() {
        Grupo todo = grupo("A", 5);
        Grupo mitad = new Grupo("A", "MAT1", 30, 5, "diurna", "Norte", todo.franjas(),
                LocalDate.of(2027, 1, 18), LocalDate.of(2027, 3, 14));
        assertEquals(List.of(new Cambio.GrupoActualizado(mitad)), cambios(foto(0, Map.of(), todo), foto(0, Map.of(), mitad)));
        assertEquals(List.of(new Cambio.GrupoActualizado(todo)), cambios(foto(0, Map.of(), mitad), foto(0, Map.of(), todo)));
        assertEquals(List.of(new Cambio.CuposCambiados("A", 4)),
                cambios(foto(0, Map.of(), mitad), foto(0, Map.of(), mitad.conCuposLibres(4))));
    }

    @Test
    void pasarDeConHorarioASinHorarioYAlRevesEsUnaActualizacion() {
        Grupo conHorario = grupo("A", 5);
        Grupo virtual = new Grupo("A", "MAT1", 30, 5, "diurna", "Norte", List.of());
        assertEquals(List.of(new Cambio.GrupoActualizado(virtual)),
                cambios(foto(0, Map.of(), conHorario), foto(0, Map.of(), virtual)));
        assertEquals(List.of(new Cambio.GrupoActualizado(conHorario)),
                cambios(foto(0, Map.of(), virtual), foto(0, Map.of(), conHorario)));
    }
}
