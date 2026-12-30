package sched.sdk.dominio;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * De dos fotos a eventos. Lógica pura: la parte más importante de tener bien probada (docs/sdk.md).
 *
 * <p>Por grupo: nuevo, o con horario/asignatura/cupo total/jornada/sede/fechas distintos, es un
 * {@code GrupoActualizado}; desaparecido, un {@code GrupoBorrado}; si solo cambió el cupo libre, un
 * {@code CuposCambiados}. Los créditos y el tope de créditos no viajan en los eventos: si cambian, la única
 * vía es una carga completa.
 */
public final class Diferencias {

    private Diferencias() {
    }

    /** Resultado de comparar: una recarga completa, o la lista (posiblemente vacía) de cambios. */
    public sealed interface Resultado {
    }

    /** Hay que volver a enviar todo el catálogo: cambiaron los créditos de una asignatura o las reglas. */
    public record RecargaCompleta(String motivo) implements Resultado {
    }

    /** Cambios en orden determinista: primero los borrados, luego los nuevos/modificados y al final los cupos, cada grupo por id. */
    public record Cambios(List<Cambio> lista) implements Resultado {
        public Cambios {
            lista = List.copyOf(lista);
        }
    }

    public static Resultado entre(FotoCatalogo anterior, FotoCatalogo actual) {
        if (anterior.maxCreditos() != actual.maxCreditos()) {
            return new RecargaCompleta("cambió el máximo de créditos (" + anterior.maxCreditos() + " -> " + actual.maxCreditos() + ")");
        }
        // Una asignatura que desaparece no obliga a nada (al motor le sobra un crédito inofensivo); una que aparece o
        // cambia de créditos sí: el motor cuenta 0 créditos a lo que no conoce. Por eso se mira desde "actual".
        for (Map.Entry<String, Integer> curso : new java.util.TreeMap<>(actual.creditos()).entrySet()) {
            int antes = anterior.creditos().getOrDefault(curso.getKey(), 0);
            if (antes != curso.getValue()) {
                return new RecargaCompleta("cambiaron los créditos de " + curso.getKey() + " (" + antes + " -> " + curso.getValue() + ")");
            }
        }

        List<Cambio> borrados = new ArrayList<>();
        List<Cambio> actualizados = new ArrayList<>();
        List<Cambio> cupos = new ArrayList<>();
        for (String id : new TreeSet<>(anterior.grupos().keySet())) {
            if (!actual.grupos().containsKey(id)) {
                borrados.add(new Cambio.GrupoBorrado(id));
            }
        }
        for (String id : new TreeSet<>(actual.grupos().keySet())) {
            Grupo nuevo = actual.grupos().get(id);
            Grupo viejo = anterior.grupos().get(id);
            if (viejo == null) {
                actualizados.add(new Cambio.GrupoActualizado(nuevo));
            } else if (!viejo.equals(nuevo)) {
                if (viejo.conCuposLibres(nuevo.cuposLibres()).equals(nuevo)) {
                    cupos.add(new Cambio.CuposCambiados(id, nuevo.cuposLibres()));
                } else {
                    actualizados.add(new Cambio.GrupoActualizado(nuevo));
                }
            }
        }
        List<Cambio> todos = new ArrayList<>(borrados);
        todos.addAll(actualizados);
        todos.addAll(cupos);
        return new Cambios(todos);
    }
}
