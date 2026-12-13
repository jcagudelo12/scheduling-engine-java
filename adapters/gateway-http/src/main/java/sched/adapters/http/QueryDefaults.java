package sched.adapters.http;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import sched.domain.Criterion;

/**
 * Lo que la institución que despliega el motor decide para las consultas de {@code /combinations} y
 * {@code /alternatives} cuando la solicitud no lo dice (ADR 0019).
 *
 * <p><b>Criterios por defecto.</b> Si la solicitud no trae {@code criteria}, se ordena por estos
 * ({@code SCHED_DEFAULT_CRITERIA}; por defecto {@code seats}: "más cupo primero"). Una lista vacía los desactiva: sin
 * {@code criteria} se ordena solo por la penalización de {@code avoid}, como antes del ADR 0019. Un {@code criteria}
 * explícito siempre gana, y {@code "criteria": []} es la forma explícita de pedir "ninguno".
 *
 * <p><b>Casi lleno.</b> Un grupo con {@code almostFullSeats} cupos o menos se marca {@code almost_full} en la respuesta
 * ({@code SCHED_ALMOST_FULL_SEATS}; por defecto 2: en la medición del 2026-12-13, el 88 % de las sugerencias viejas
 * eran de combinaciones cuyo menor cupo era 2 o menos).
 *
 * @param criteria criterios por defecto, sin repetir; vacía = ninguno
 * @param almostFullSeats umbral de "casi lleno" (cupos); 0 = nunca se marca
 */
public record QueryDefaults(List<Criterion> criteria, int almostFullSeats) {

    /** Umbral de "casi lleno" por defecto. */
    public static final int DEFAULT_ALMOST_FULL_SEATS = 2;

    /**
     * Sin criterios por defecto (el orden de siempre) y con el umbral de "casi lleno" por defecto. Es lo que usan los
     * constructores de los controladores que no reciben {@code QueryDefaults}; el servidor pasa los de su configuración.
     */
    public static final QueryDefaults NO_DEFAULT_CRITERIA = new QueryDefaults(List.of(), DEFAULT_ALMOST_FULL_SEATS);

    public QueryDefaults {
        criteria = List.copyOf(criteria);
        if (criteria.stream().distinct().count() != criteria.size()) {
            throw new IllegalArgumentException("los criterios por defecto no pueden repetirse: " + criteria);
        }
        if (almostFullSeats < 0) {
            throw new IllegalArgumentException("SCHED_ALMOST_FULL_SEATS no puede ser negativo: " + almostFullSeats);
        }
    }

    /**
     * De los valores de configuración: {@code criteria} son nombres de la API separados por coma ({@code seats},
     * {@code days,gaps}); vacío = ninguno. Un nombre desconocido o repetido es un error (el servidor no arranca).
     */
    public static QueryDefaults parse(String criteria, int almostFullSeats) {
        List<Criterion> parsed = new ArrayList<>();
        if (criteria != null) {
            for (String raw : criteria.split(",")) {
                String name = raw.strip();
                if (name.isEmpty()) {
                    continue;
                }
                Criterion criterion = Criterion.fromWireName(name).orElseThrow(() -> new IllegalArgumentException(
                        "SCHED_DEFAULT_CRITERIA: criterio desconocido '" + name + "' (use "
                                + Arrays.stream(Criterion.values()).map(Criterion::wireName)
                                        .collect(Collectors.joining(", ")) + ", o déjelo vacío)"));
                if (parsed.contains(criterion)) {
                    throw new IllegalArgumentException("SCHED_DEFAULT_CRITERIA: '" + name + "' está repetido");
                }
                parsed.add(criterion);
            }
        }
        return new QueryDefaults(parsed, almostFullSeats);
    }

    /** Los criterios con que se ordena una solicitud sin {@code criteria}; ver {@link Criterion#whenAbsent}. */
    List<Criterion> criteriaWhenAbsent(boolean hasAvoid) {
        return Criterion.whenAbsent(criteria, hasAvoid);
    }

    /** ¿Un grupo con ese cupo está casi lleno? */
    boolean isAlmostFull(int seatsLeft) {
        return seatsLeft <= almostFullSeats;
    }
}
