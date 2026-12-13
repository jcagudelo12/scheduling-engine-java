package sched.sdk.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FotoCatalogoTest {

    private static Grupo grupo(String id, int libres) {
        return new Grupo(id, "MAT1", 30, libres, null, null, List.of(new Franja(1, 480, 600)));
    }

    private static final FotoCatalogo FOTO = new FotoCatalogo(
            Map.of("A", grupo("A", 5), "B", grupo("B", 5), "C", grupo("C", 5)), Map.of("MAT1", 3), 20);

    @Test
    void aplicarTodosEsLoMismoQueAplicarUnoPorUnoYEnOrden() {
        List<Cambio> cambios = List.of(
                new Cambio.CuposCambiados("A", 4),
                new Cambio.GrupoBorrado("B"),
                new Cambio.GrupoActualizado(grupo("D", 9)),
                new Cambio.CuposCambiados("A", 3),
                new Cambio.CuposCambiados("D", 8));
        FotoCatalogo unoPorUno = FOTO;
        for (Cambio c : cambios) {
            unoPorUno = unoPorUno.aplicar(c);
        }
        assertEquals(unoPorUno, FOTO.aplicarTodos(cambios));
        assertEquals(3, FOTO.aplicarTodos(cambios).grupos().get("A").cuposLibres(), "gana el último cambio del mismo grupo");
        assertEquals(8, FOTO.aplicarTodos(cambios).grupos().get("D").cuposLibres());
        assertEquals(Map.of("MAT1", 3), FOTO.aplicarTodos(cambios).creditos(), "los créditos no cambian");
    }

    @Test
    void sinCambiosDevuelveLaMismaFotoYNoSeModificaLaOriginal() {
        assertSame(FOTO, FOTO.aplicarTodos(List.of()));
        FOTO.aplicarTodos(List.of(new Cambio.GrupoBorrado("A")));
        assertEquals(3, FOTO.grupos().size(), "la foto es inmutable");
    }
}
