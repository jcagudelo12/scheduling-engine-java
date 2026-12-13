package sched.sdk.dominio;

import java.util.Map;
import java.util.TreeMap;

/**
 * Lo que la universidad tiene en un instante: grupos por identificador, créditos por asignatura y el
 * máximo de créditos del periodo (0 = sin tope). Es inmutable.
 */
public record FotoCatalogo(Map<String, Grupo> grupos, Map<String, Integer> creditos, int maxCreditos) {

    public FotoCatalogo {
        grupos = Map.copyOf(grupos);
        creditos = Map.copyOf(creditos);
    }

    public static FotoCatalogo vacia() {
        return new FotoCatalogo(Map.of(), Map.of(), 0);
    }

    /** Los grupos ordenados por identificador (el orden en que se envían). */
    public Map<String, Grupo> gruposOrdenados() {
        return new TreeMap<>(grupos);
    }

    /**
     * La foto resultante de que el motor aplique un cambio. Los créditos y las reglas no cambian:
     * solo una carga completa puede cambiarlos.
     */
    public FotoCatalogo aplicar(Cambio cambio) {
        return aplicarTodos(java.util.List.of(cambio));
    }

    /**
     * Lo mismo con varios cambios, en orden y con una sola copia de los grupos (copiar cientos de grupos por cada cambio
     * pesa más que el envío cuando hay cientos de cambios en un ciclo).
     */
    public FotoCatalogo aplicarTodos(java.util.List<Cambio> cambios) {
        if (cambios.isEmpty()) {
            return this;
        }
        Map<String, Grupo> nuevos = new java.util.HashMap<>(grupos);
        for (Cambio cambio : cambios) {
            switch (cambio) {
                case Cambio.CuposCambiados c -> nuevos.computeIfPresent(c.id(), (id, g) -> g.conCuposLibres(c.cuposLibres()));
                case Cambio.GrupoActualizado c -> nuevos.put(c.grupo().id(), c.grupo());
                case Cambio.GrupoBorrado c -> nuevos.remove(c.id());
            }
        }
        return new FotoCatalogo(nuevos, creditos, maxCreditos);
    }
}
