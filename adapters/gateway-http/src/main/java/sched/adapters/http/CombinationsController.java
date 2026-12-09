package sched.adapters.http;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import sched.application.AppException;
import sched.application.Combinations;
import sched.application.GenerateCombinations;
import sched.application.ScoredSchedule;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Preferences;
import sched.domain.Schedule;
import sched.domain.Section;
import sched.domain.StudentFilters;
import sched.domain.StudentContext;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;

/**
 * {@code POST /combinations}, con el contexto del estudiante en el cuerpo.
 *
 * <p>En modo {@code jwt} el estudiante y sus cursos habilitados salen del token firmado por la
 * institución (ADR 0004), que verifica {@link JwtAuthFilter}; el cuerpo aporta solo las preferencias.
 * En modo {@code none} (solo desarrollo) llegan en el cuerpo, sin firmar.
 *
 * <p>Los nombres JSON van en snake_case (configurado en el servidor).
 */
@RestController
public class CombinationsController {

    /**
     * {@code avoid} es opcional: ventanas que el estudiante prefiere evitar (restricción suave).
     * Los filtros estrictos también lo son: {@code shifts} (jornadas aceptadas), {@code campuses}
     * (sedes aceptadas) y {@code allowed} (ventanas en que puede asistir); {@code shifts} y
     * {@code allowed} no se pueden pedir a la vez. {@code criteria} (opcional) ordena las combinaciones por
     * lo que el estudiante prioriza: nombres de {@link Criterion#wireName()} sin repetir, del más al menos
     * importante; ausente o vacío = solo la penalización de {@code avoid}, como siempre.
     */
    public record StudentContextDto(
            String studentId,
            List<String> eligibleCourses,
            List<SlotDto> avoid,
            List<String> shifts,
            List<String> campuses,
            List<SlotDto> allowed,
            List<String> criteria) {

        /** Sin criterios de orden. */
        public StudentContextDto(
                String studentId,
                List<String> eligibleCourses,
                List<SlotDto> avoid,
                List<String> shifts,
                List<String> campuses,
                List<SlotDto> allowed) {
            this(studentId, eligibleCourses, avoid, shifts, campuses, allowed, null);
        }

        /** Sin filtros estrictos ni criterios de orden. */
        public StudentContextDto(String studentId, List<String> eligibleCourses, List<SlotDto> avoid) {
            this(studentId, eligibleCourses, avoid, null, null, null, null);
        }
    }

    /**
     * {@code maxCredits} es 0 cuando el periodo no tiene tope de créditos. {@code complete} es
     * {@code false} si la búsqueda se cortó por el tiempo máximo. {@code coursesWithoutOptions}:
     * cursos pedidos que se quedaron sin ningún grupo (por cupo o por los filtros); vacía si no hay.
     */
    public record CombinationsResponse(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            List<ScheduleDto> schedules,
            boolean complete,
            List<String> coursesWithoutOptions) {
    }

    /** Cuerpo del 422 cuando los cursos pedidos superan el tope de créditos. */
    public record CreditLimitErrorDto(String error, int totalCredits, int maxCredits) {
    }

    /**
     * {@code scores}: el valor de cada criterio pedido en {@code criteria}, por nombre y en ese orden; se omite
     * cuando el estudiante no pidió criterios, así la respuesta es idéntica a la de siempre.
     */
    public record ScheduleDto(
            long penalty,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Long> scores,
            List<SectionDto> sections) {

        /** Sin puntajes por criterio. */
        public ScheduleDto(long penalty, List<SectionDto> sections) {
            this(penalty, null, sections);
        }
    }

    /** {@code shift} y {@code campus} son nulos cuando la institución no informó jornada o sede. */
    public record SectionDto(String sectionId, String courseId, List<SlotDto> slots, String shift, String campus) {

        /** Sin jornada ni sede. */
        public SectionDto(String sectionId, String courseId, List<SlotDto> slots) {
            this(sectionId, courseId, slots, null, null);
        }
    }

    public record SlotDto(String day, int startMinute, int endMinute) {
    }

    /** Cuerpo del 400 cuando una ventana de {@code avoid} no es válida. */
    public record InvalidRequestDto(String error, String message) {
    }

    /** Solicitud con datos inválidos; se responde 400. */
    static final class InvalidRequestException extends RuntimeException {
        InvalidRequestException(String message) {
            super(message);
        }
    }

    private final GenerateCombinations generate;
    private final RequestLimits limits;

    /** Con los límites por defecto de {@link RequestLimits#DEFAULTS}. */
    public CombinationsController(GenerateCombinations generate) {
        this(generate, RequestLimits.DEFAULTS);
    }

    public CombinationsController(GenerateCombinations generate, RequestLimits limits) {
        this.generate = generate;
        this.limits = limits;
    }

    /** Sin token verificado: el contexto sale del cuerpo. */
    public CombinationsResponse combinations(StudentContextDto request) throws AppException {
        return combinations(request, null);
    }

    @PostMapping("/combinations")
    public CombinationsResponse combinations(
            @RequestBody StudentContextDto request,
            @RequestAttribute(name = VerifiedStudent.ATTRIBUTE, required = false) VerifiedStudent verified)
            throws AppException {
        if (request == null) {
            throw new InvalidRequestException("falta el cuerpo de la solicitud");
        }
        StudentContext student = new StudentContext(
                new StudentId(RequestIdentity.studentId(request.studentId(), verified, limits)),
                RequestIdentity.eligibleCourses(request.eligibleCourses(), verified, limits)
                        .stream().map(CourseId::new).toList(),
                new Preferences(parseAvoid(request.avoid(), limits)),
                parseFilters(request.shifts(), request.campuses(), request.allowed(), limits),
                parseCriteria(request.criteria()));
        Combinations result = generate.execute(student);
        return new CombinationsResponse(
                result.catalogSeq(),
                result.stale(),
                result.totalCredits(),
                result.maxCredits(),
                result.schedules().stream().map(CombinationsController::toDto).toList(),
                result.complete(),
                result.coursesWithoutOptions().stream().map(CourseId::value).toList());
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<InvalidRequestDto> handleInvalidRequest(InvalidRequestException error) {
        return HttpErrors.invalidRequest(error.getMessage());
    }

    /** Más específico que el manejador general: Spring elige este para el tope de créditos. */
    @ExceptionHandler(AppException.CreditLimitExceeded.class)
    public ResponseEntity<CreditLimitErrorDto> handleCreditLimit(AppException.CreditLimitExceeded error) {
        return HttpErrors.creditLimit(error);
    }

    @ExceptionHandler(AppException.class)
    public ResponseEntity<String> handle(AppException error) {
        return HttpErrors.general(error);
    }

    /**
     * Filtros estrictos del estudiante. Jornada y franjas permitidas son excluyentes (una a la
     * vez): pedir las dos es un 400. La sede se puede combinar con cualquiera.
     */
    static StudentFilters parseFilters(
            List<String> shifts, List<String> campuses, List<SlotDto> allowed, RequestLimits limits) {
        Set<String> parsedShifts = new LinkedHashSet<>(RequestValidation.optionalTextList(
                "shifts", shifts, limits.maxShifts(), limits.maxFilterTextLength()));
        Set<String> parsedCampuses = new LinkedHashSet<>(RequestValidation.optionalTextList(
                "campuses", campuses, limits.maxCampuses(), limits.maxFilterTextLength()));
        List<TimeSlot> windows = parseWindows("allowed", allowed, limits);
        if (!parsedShifts.isEmpty() && !windows.isEmpty()) {
            throw new InvalidRequestException("shifts y allowed no se pueden usar a la vez: "
                    + "filtre por jornada o por franjas permitidas, no por las dos");
        }
        return new StudentFilters(parsedShifts, parsedCampuses, windows);
    }

    /**
     * Criterios de orden del estudiante: nombres conocidos ({@link Criterion#wireName()}), sin repetir y, a lo
     * sumo, tantos como criterios existen. Ausente o vacío = ninguno. Cualquier otra cosa es un 400.
     */
    static List<Criterion> parseCriteria(List<String> criteria) {
        if (criteria == null) {
            return List.of();
        }
        RequestValidation.checkSize("criteria", criteria.size(), Criterion.values().length);
        List<Criterion> parsed = new ArrayList<>();
        for (int i = 0; i < criteria.size(); i++) {
            String name = criteria.get(i);
            Criterion criterion = Criterion.fromWireName(name).orElseThrow(() -> new InvalidRequestException(
                    "criteria: criterio desconocido '" + name + "' (use "
                            + Arrays.stream(Criterion.values()).map(Criterion::wireName)
                                    .collect(Collectors.joining(", ")) + ")"));
            if (parsed.contains(criterion)) {
                throw new InvalidRequestException("criteria: '" + name + "' está repetido");
            }
            parsed.add(criterion);
        }
        return parsed;
    }

    static List<TimeSlot> parseAvoid(List<SlotDto> avoid, RequestLimits limits) {
        return parseWindows("avoid", avoid, limits);
    }

    /** Ventanas {@code [start_minute, end_minute)} de un campo ({@code avoid} o {@code allowed}). */
    static List<TimeSlot> parseWindows(String field, List<SlotDto> avoid, RequestLimits limits) {
        if (avoid == null) {
            return List.of();
        }
        RequestValidation.checkSize(field, avoid.size(), limits.maxAvoid());
        List<TimeSlot> windows = new ArrayList<>();
        for (int i = 0; i < avoid.size(); i++) {
            SlotDto window = avoid.get(i);
            if (window == null || window.day() == null) {
                throw new InvalidRequestException(field + "[" + i + "]: falta el día");
            }
            Weekday day;
            try {
                day = Weekday.valueOf(window.day().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new InvalidRequestException(
                        field + "[" + i + "]: día inválido '" + window.day() + "' (monday ... sunday)");
            }
            windows.add(TimeSlot.of(day, window.startMinute(), window.endMinute())
                    .orElseThrow(() -> new InvalidRequestException(
                            field + "[" + windows.size() + "]: se requiere 0 <= start_minute < end_minute <= 1440")));
        }
        return windows;
    }

    private static ScheduleDto toDto(ScoredSchedule scored) {
        Schedule schedule = scored.schedule();
        return new ScheduleDto(scored.penalty(), scoresDto(scored.scores()), schedule.sections().stream()
                .map(CombinationsController::toDto)
                .toList());
    }

    /** Puntajes por nombre de criterio, en el orden pedido; {@code null} si no hay. */
    static Map<String, Long> scoresDto(Map<Criterion, Long> scores) {
        if (scores.isEmpty()) {
            return null;
        }
        Map<String, Long> dto = new LinkedHashMap<>();
        scores.forEach((criterion, value) -> dto.put(criterion.wireName(), value));
        return dto;
    }

    /** El grupo con sus franjas; jornada y sede van nulas si la institución no las informó. */
    static SectionDto toDto(Section s) {
        return new SectionDto(
                s.id().value(),
                s.course().value(),
                s.slots().stream()
                        .map(slot -> new SlotDto(slot.day().name().toLowerCase(), slot.start(), slot.end()))
                        .toList(),
                s.shift().isEmpty() ? null : s.shift(),
                s.campus().isEmpty() ? null : s.campus());
    }
}
