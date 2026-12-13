package sched.application;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import sched.domain.CourseId;

/**
 * Decide qué cursos conservar cuando no caben todos, según la prioridad del estudiante ({@code drop_order}).
 *
 * <p>Se quiere el conjunto conservado lexicográficamente máximo por importancia: primero lo más importante posible,
 * y entre empates, lo siguiente. Como la factibilidad es monótona (si un conjunto de cursos cabe, cualquier
 * subconjunto suyo también), basta una pasada voraz: partiendo de las obligatorias, se recorre {@code dropOrder} de
 * el curso más importante (el final de la lista) a la menos importante y cada curso se agrega si el conjunto
 * resultante todavía cabe. Son a lo sumo {@code n + 1} comprobaciones, no las {@code 2^n} de probar subconjuntos.
 *
 * <p>No sabe qué es "caber": se lo pregunta a un {@link Probe}. Una comprobación que no pudo concluir (se acabó el
 * tiempo) cuenta como "no se pudo probar": el curso no se agrega y el plan queda marcado como no exacto.
 */
final class PriorityDrop {

    private PriorityDrop() {
    }

    /** Respuesta de una comprobación de factibilidad. */
    enum Verdict {
        /** Existe al menos una combinación sin cruces con esos cursos. */
        FITS,
        /** Se probó que no existe. */
        DOES_NOT_FIT,
        /** No se pudo concluir (tiempo agotado): ni se sabe que quepa ni que no. */
        UNKNOWN
    }

    /** Pregunta si un conjunto de cursos cabe. */
    @FunctionalInterface
    interface Probe {
        Verdict fits(Set<CourseId> courses);
    }

    /** Cómo terminó la planificación. */
    enum Outcome {
        /** Hay plan: {@code kept} y {@code dropped}. */
        PLANNED,
        /** Las obligatorias no caben ni solas: no se quita nada. */
        MANDATORY_DO_NOT_FIT,
        /** No se pudo probar si las obligatorias caben: no se quita nada. */
        MANDATORY_UNKNOWN
    }

    /**
     * @param kept obligatorias más los cursos que se pudieron agregar
     * @param dropped cursos de {@code dropOrder} que no se conservaron, en el orden de {@code dropOrder}
     * @param exact {@code false} si alguna comprobación no pudo concluir: un curso quitado podría haber cabido
     */
    record Plan(Outcome outcome, Set<CourseId> kept, List<CourseId> dropped, boolean exact) {
    }

    /**
     * @param mandatory los cursos que no se pueden quitar
     * @param dropOrder los quitables, del que se sacrifica primero (menos importante) al último (más importante)
     */
    static Plan plan(List<CourseId> mandatory, List<CourseId> dropOrder, Probe probe) {
        Set<CourseId> kept = new LinkedHashSet<>(mandatory);
        // Sin obligatorias no hay nada que probar: el conjunto vacío siempre cabe.
        if (!kept.isEmpty()) {
            Verdict base = probe.fits(Set.copyOf(kept));
            if (base != Verdict.FITS) {
                return new Plan(base == Verdict.UNKNOWN ? Outcome.MANDATORY_UNKNOWN : Outcome.MANDATORY_DO_NOT_FIT,
                        Set.of(), List.of(), base != Verdict.UNKNOWN);
            }
        }
        Set<CourseId> droppedSet = new LinkedHashSet<>();
        boolean exact = true;
        for (int i = dropOrder.size() - 1; i >= 0; i--) {
            CourseId course = dropOrder.get(i);
            kept.add(course);
            Verdict verdict = probe.fits(Set.copyOf(kept));
            if (verdict != Verdict.FITS) {
                kept.remove(course);
                droppedSet.add(course);
                exact &= verdict == Verdict.DOES_NOT_FIT;
            }
        }
        List<CourseId> dropped = new ArrayList<>();
        for (CourseId course : dropOrder) {
            if (droppedSet.contains(course)) {
                dropped.add(course);
            }
        }
        return new Plan(Outcome.PLANNED, kept, dropped, exact);
    }
}
