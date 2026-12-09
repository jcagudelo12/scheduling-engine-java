package sched.application;

import java.util.Map;
import sched.domain.Criterion;
import sched.domain.Schedule;

/**
 * Combinación con su penalización por las preferencias del estudiante (0 si no tiene o no se
 * incumple ninguna).
 *
 * @param scores valor de cada criterio de orden que pidió el estudiante, en el orden en que lo pidió: días con
 *     clase, minutos de huecos, penalización, cupo mínimo disponible y cambios de sede. Vacío si no pidió
 *     criterios
 */
public record ScoredSchedule(Schedule schedule, long penalty, Map<Criterion, Long> scores) {

    public ScoredSchedule {
        scores = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(scores));
    }

    /** Sin criterios de orden del estudiante. */
    public ScoredSchedule(Schedule schedule, long penalty) {
        this(schedule, penalty, Map.of());
    }
}
