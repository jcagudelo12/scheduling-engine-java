package sched.sdk.dominio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConstructorDeFotoTest {

    static FilaGrupo fila(String grupo, int dia, int inicio, int fin) {
        return new FilaGrupo(grupo, "MAT1", 30, 12, "diurna", "Norte", dia, inicio, fin);
    }

    @Test
    void agrupaLasFilasPorGrupoYOrdenaLasFranjas() {
        ConstructorDeFoto c = new ConstructorDeFoto()
                .agregar(fila("G1", 3, 480, 600))
                .agregar(fila("G2", 1, 60, 120))
                .agregar(fila("G1", 1, 700, 800))
                .agregar(fila("G1", 1, 480, 540))
                .agregar(fila("G1", 1, 480, 540)) // repetida
                .agregarCreditos("MAT1", 3)
                .maxCreditos(18);
        FotoCatalogo foto = c.construir();

        assertEquals(2, foto.grupos().size());
        assertEquals(List.of(new Franja(1, 480, 540), new Franja(1, 700, 800), new Franja(3, 480, 600)),
                foto.grupos().get("G1").franjas());
        assertEquals(30, foto.grupos().get("G1").cupo());
        assertEquals(12, foto.grupos().get("G1").cuposLibres());
        assertEquals(Integer.valueOf(3), foto.creditos().get("MAT1"));
        assertEquals(18, foto.maxCreditos());
        assertTrue(c.descartados().isEmpty());
    }

    @Test
    void jornadaYSedeVaciasSonAusentes() {
        FotoCatalogo foto = new ConstructorDeFoto()
                .agregar(new FilaGrupo("G1", "MAT1", 30, 12, "  ", null, 1, 0, 60)).construir();
        assertNull(foto.grupos().get("G1").jornada());
        assertNull(foto.grupos().get("G1").sede());
    }

    @Test
    void descartaLosGruposQueElMotorRechazariaYLosReporta() {
        ConstructorDeFoto c = new ConstructorDeFoto()
                .agregar(fila("OK", 1, 0, 60))
                .agregar(fila("dia-malo", 8, 0, 60))
                .agregar(fila("dia-cero", 0, 0, 60))
                .agregar(fila("fin-antes", 1, 100, 100))
                .agregar(fila("tarde", 1, 0, 1441))
                .agregar(fila("id con espacio", 1, 0, 60))
                .agregar(new FilaGrupo("sin-franja", "MAT1", 30, 5, null, null, null, null, null))
                .agregar(new FilaGrupo("sin-cupo", "MAT1", null, null, null, null, 1, 0, 60))
                .agregar(new FilaGrupo("sede-larga", "MAT1", 30, 5, null, "x".repeat(65), 1, 0, 60))
                .agregar(new FilaGrupo("sede-control", "MAT1", 30, 5, null, "a\nb", 1, 0, 60))
                .agregar(new FilaGrupo("curso-malo", "MAT 1", 30, 5, null, null, 1, 0, 60))
                .agregar(new FilaGrupo("negativo", "MAT1", -1, 5, null, null, 1, 0, 60))
                .agregarCreditos("MAT 1", 3)
                .agregarCreditos("FIS1", -2)
                .maxCreditos(-1);
        FotoCatalogo foto = c.construir();

        assertEquals(List.of("OK"), List.copyOf(foto.grupos().keySet()));
        assertEquals(11 + 3, c.descartados().size(), c.descartados().toString());
        assertEquals(0, foto.maxCreditos());
    }

    @Test
    void unGrupoConFilasContradictoriasSeDescarta() {
        ConstructorDeFoto c = new ConstructorDeFoto()
                .agregar(new FilaGrupo("G1", "MAT1", 30, 5, null, null, 1, 0, 60))
                .agregar(new FilaGrupo("G1", "MAT2", 30, 5, null, null, 2, 0, 60));
        assertTrue(c.construir().grupos().isEmpty());
        assertEquals(1, c.descartados().size());
    }
}
