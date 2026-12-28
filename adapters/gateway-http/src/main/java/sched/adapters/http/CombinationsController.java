package sched.adapters.http;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import sched.application.AppException;
import sched.application.Combinations;
import sched.application.EmptyReason;
import sched.application.GenerateCombinations;
import sched.application.ScoredSchedule;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.Preferences;
import sched.domain.Schedule;
import sched.domain.Section;
import sched.domain.SectionId;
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
     *
     * <p>Otros tres filtros estrictos, también opcionales: {@code freeDays} (días sin clase, con los mismos nombres de
     * día que las franjas: {@code monday} ... {@code sunday}), {@code maxDailyMinutes} (tope de minutos de clase en un
     * mismo día, de 1 a 1440) y {@code minCredits} (créditos mínimos que deben sumar los cursos pedidos). Los dos
     * números son enteros: un decimal es un 400.
     *
     * <p>{@code dropOrder} (opcional): ids de {@code eligible_courses} que se pueden quitar si no caben todas, del que
     * se sacrifica primero (menos importante) al que se sacrifica al final; las demás son obligatorias. Sin repetir.
     * Ausente, {@code null} o vacío = todas obligatorias, como siempre.
     *
     * <p>{@code maxCredits} (opcional, entero de 1 a 500): tope de créditos propio del estudiante (ADR 0024). Solo lo
     * fija el cuerpo con {@code SCHED_AUTH=none}; con token manda el del token y uno distinto es un 400.
     */
    public record StudentContextDto(
            String studentId,
            List<String> eligibleCourses,
            List<SlotDto> avoid,
            List<String> shifts,
            List<String> campuses,
            List<SlotDto> allowed,
            List<String> criteria,
            List<String> freeDays,
            Number maxDailyMinutes,
            Number minCredits,
            List<String> dropOrder,
            Number maxCredits) {

        /** Sin tope de créditos propio en el cuerpo. */
        public StudentContextDto(
                String studentId,
                List<String> eligibleCourses,
                List<SlotDto> avoid,
                List<String> shifts,
                List<String> campuses,
                List<SlotDto> allowed,
                List<String> criteria,
                List<String> freeDays,
                Number maxDailyMinutes,
                Number minCredits,
                List<String> dropOrder) {
            this(studentId, eligibleCourses, avoid, shifts, campuses, allowed, criteria, freeDays, maxDailyMinutes,
                    minCredits, dropOrder, null);
        }

        /** Sin prioridad por materia: todas las materias son obligatorias. */
        public StudentContextDto(
                String studentId,
                List<String> eligibleCourses,
                List<SlotDto> avoid,
                List<String> shifts,
                List<String> campuses,
                List<SlotDto> allowed,
                List<String> criteria,
                List<String> freeDays,
                Number maxDailyMinutes,
                Number minCredits) {
            this(studentId, eligibleCourses, avoid, shifts, campuses, allowed, criteria, freeDays, maxDailyMinutes,
                    minCredits, null);
        }

        /** Sin días libres, tope diario ni mínimo de créditos. */
        public StudentContextDto(
                String studentId,
                List<String> eligibleCourses,
                List<SlotDto> avoid,
                List<String> shifts,
                List<String> campuses,
                List<SlotDto> allowed,
                List<String> criteria) {
            this(studentId, eligibleCourses, avoid, shifts, campuses, allowed, criteria, null, null, null);
        }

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
     * {@code maxCredits} es el tope aplicado (el propio del estudiante o el del periodo); 0 si no hay. {@code complete} es
     * {@code false} si la búsqueda se cortó por el tiempo máximo. {@code coursesWithoutOptions}:
     * cursos pedidos que se quedaron sin ningún grupo (por cupo o por los filtros); vacía si no hay.
     * {@code emptyReason} solo aparece cuando la respuesta está vacía por algo que no son los grupos
     * ({@code "min_credits_not_met"}: los cursos pedidos no suman el mínimo de créditos); sin él, el JSON es el de siempre.
     * {@code droppedCourses}: cursos que se quitaron por la prioridad del estudiante; solo aparece cuando no está vacía.
     */
    public record CombinationsResponse(
            long catalogSeq,
            boolean stale,
            int totalCredits,
            int maxCredits,
            List<ScheduleDto> schedules,
            boolean complete,
            List<String> coursesWithoutOptions,
            @JsonInclude(JsonInclude.Include.NON_NULL) String emptyReason,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> droppedCourses) {

        /** Sin cursos quitados. */
        public CombinationsResponse(
                long catalogSeq,
                boolean stale,
                int totalCredits,
                int maxCredits,
                List<ScheduleDto> schedules,
                boolean complete,
                List<String> coursesWithoutOptions,
                String emptyReason) {
            this(catalogSeq, stale, totalCredits, maxCredits, schedules, complete, coursesWithoutOptions, emptyReason,
                    List.of());
        }

        /** Sin motivo de respuesta vacía. */
        public CombinationsResponse(
                long catalogSeq,
                boolean stale,
                int totalCredits,
                int maxCredits,
                List<ScheduleDto> schedules,
                boolean complete,
                List<String> coursesWithoutOptions) {
            this(catalogSeq, stale, totalCredits, maxCredits, schedules, complete, coursesWithoutOptions, null);
        }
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

    /**
     * {@code shift} y {@code campus} son nulos cuando la institución no informó jornada o sede. {@code seatsLeft}
     * (cupo que le quedaba al grupo en el catálogo de la consulta) y {@code almostFull} (quedan
     * {@link QueryDefaults#almostFullSeats()} o menos) se omiten cuando no se conocen, por ejemplo en un grupo que el
     * estudiante ya tiene inscrito.
     */
    public record SectionDto(
            String sectionId,
            String courseId,
            List<SlotDto> slots,
            String shift,
            String campus,
            @JsonInclude(JsonInclude.Include.NON_NULL) Integer seatsLeft,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean almostFull) {

        /** Sin cupo. */
        public SectionDto(String sectionId, String courseId, List<SlotDto> slots, String shift, String campus) {
            this(sectionId, courseId, slots, shift, campus, null, null);
        }

        /** Sin jornada, sede ni cupo. */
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
        private static final long serialVersionUID = 1L;

        InvalidRequestException(String message) {
            super(message);
        }
    }

    private final GenerateCombinations generate;
    private final RequestLimits limits;
    private final QueryDefaults defaults;

    /** Con los límites por defecto de {@link RequestLimits#DEFAULTS}. */
    public CombinationsController(GenerateCombinations generate) {
        this(generate, RequestLimits.DEFAULTS);
    }

    /** Sin criterios de orden por defecto ({@link QueryDefaults#NO_DEFAULT_CRITERIA}). */
    public CombinationsController(GenerateCombinations generate, RequestLimits limits) {
        this(generate, limits, QueryDefaults.NO_DEFAULT_CRITERIA);
    }

    public CombinationsController(GenerateCombinations generate, RequestLimits limits, QueryDefaults defaults) {
        this.generate = generate;
        this.limits = limits;
        this.defaults = defaults;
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
        List<TimeSlot> avoid = parseAvoid(request.avoid(), limits);
        List<String> eligible = RequestIdentity.eligibleCourses(request.eligibleCourses(), verified, limits);
        StudentContext student = new StudentContext(
                new StudentId(RequestIdentity.studentId(request.studentId(), verified, limits)),
                eligible.stream().map(CourseId::new).toList(),
                new Preferences(avoid),
                parseFilters(request.shifts(), request.campuses(), request.allowed(), request.freeDays(),
                        request.maxDailyMinutes(), request.minCredits(), limits),
                effectiveCriteria(request.criteria(), !avoid.isEmpty(), defaults),
                RequestIdentity.maxCredits(request.maxCredits(), verified));
        List<CourseId> dropOrder = parseDropOrder(request.dropOrder(), eligible, limits);
        Combinations result = generate.execute(student, dropOrder);
        boolean showScores = request.criteria() != null;
        return new CombinationsResponse(
                result.catalogSeq(),
                result.stale(),
                result.totalCredits(),
                result.maxCredits(),
                result.schedules().stream().map(scored -> toDto(scored, showScores, result.seatsLeft(), defaults)).toList(),
                result.complete(),
                result.coursesWithoutOptions().stream().map(CourseId::value).toList(),
                emptyReasonDto(result.emptyReason()),
                result.droppedCourses().stream().map(CourseId::value).toList());
    }

    /**
     * Materias que se pueden quitar, de la menos a la más importante: ids válidos, sin repetir y presentes en las
     * materias de la solicitud ({@code eligible}, las del cuerpo o las del token). Ausente o vacío = ninguna.
     */
    static List<CourseId> parseDropOrder(List<String> dropOrder, List<String> eligible, RequestLimits limits) {
        List<String> ids = RequestValidation.optionalIdList("drop_order", dropOrder, eligible.size(), limits);
        Set<String> known = new HashSet<>(eligible);
        Set<String> seen = new HashSet<>();
        for (String id : ids) {
            if (!known.contains(id)) {
                throw new InvalidRequestException(
                        "drop_order: '" + id + "' no está en eligible_courses");
            }
            if (!seen.add(id)) {
                throw new InvalidRequestException("drop_order: '" + id + "' está repetido");
            }
        }
        return ids.stream().map(CourseId::new).toList();
    }

    /** Nombre en la API del motivo de respuesta vacía; {@code null} si no hay (el campo se omite). */
    static String emptyReasonDto(EmptyReason reason) {
        return reason == null ? null : reason.wireName();
    }

    /**
     * Filtros estrictos del estudiante. Jornada y franjas permitidas son excluyentes (una a la
     * vez): pedir las dos es un 400. La sede se puede combinar con cualquiera.
     */
    static StudentFilters parseFilters(
            List<String> shifts, List<String> campuses, List<SlotDto> allowed, RequestLimits limits) {
        return parseFilters(shifts, campuses, allowed, null, null, null, limits);
    }

    /**
     * Como el anterior, más {@code free_days} (nombres de día sin repetir), {@code max_daily_minutes} (entero de 1 a
     * 1440) y {@code min_credits} (entero de 1 a {@value #MAX_MIN_CREDITS}); ausentes = sin ese filtro.
     */
    static StudentFilters parseFilters(
            List<String> shifts,
            List<String> campuses,
            List<SlotDto> allowed,
            List<String> freeDays,
            Number maxDailyMinutes,
            Number minCredits,
            RequestLimits limits) {
        Set<String> parsedShifts = new LinkedHashSet<>(RequestValidation.optionalTextList(
                "shifts", shifts, limits.maxShifts(), limits.maxFilterTextLength()));
        Set<String> parsedCampuses = new LinkedHashSet<>(RequestValidation.optionalTextList(
                "campuses", campuses, limits.maxCampuses(), limits.maxFilterTextLength()));
        List<TimeSlot> windows = parseWindows("allowed", allowed, limits);
        if (!parsedShifts.isEmpty() && !windows.isEmpty()) {
            throw new InvalidRequestException("shifts y allowed no se pueden usar a la vez: "
                    + "filtre por jornada o por franjas permitidas, no por las dos");
        }
        return new StudentFilters(parsedShifts, parsedCampuses, windows, parseFreeDays(freeDays),
                RequestValidation.optionalInt("max_daily_minutes", maxDailyMinutes, 1, 24 * 60),
                RequestValidation.optionalInt("min_credits", minCredits, 1, MAX_MIN_CREDITS));
    }

    /** Tope razonable de {@code min_credits}: ningún periodo real se acerca. */
    static final int MAX_MIN_CREDITS = 500;

    /** Días libres: nombres de día ({@code monday} ... {@code sunday}, sin distinguir mayúsculas) sin repetir. */
    static Set<Weekday> parseFreeDays(List<String> freeDays) {
        Set<Weekday> parsed = new LinkedHashSet<>();
        if (freeDays == null) {
            return parsed;
        }
        RequestValidation.checkSize("free_days", freeDays.size(), Weekday.values().length);
        for (int i = 0; i < freeDays.size(); i++) {
            String name = freeDays.get(i);
            if (name == null || name.isBlank()) {
                throw new InvalidRequestException("free_days[" + i + "]: falta el día");
            }
            Weekday day;
            try {
                day = Weekday.valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new InvalidRequestException(
                        "free_days[" + i + "]: día inválido '" + name + "' (monday ... sunday)");
            }
            if (!parsed.add(day)) {
                throw new InvalidRequestException("free_days: '" + name + "' está repetido");
            }
        }
        return parsed;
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

    /**
     * Los criterios con que se ordena la solicitud: los pedidos ({@code criteria}, incluida la lista vacía, que es
     * "ninguno" explícito) o, si el campo no vino, los por defecto de {@link QueryDefaults}.
     */
    static List<Criterion> effectiveCriteria(List<String> requested, boolean hasAvoid, QueryDefaults defaults) {
        return requested == null ? defaults.criteriaWhenAbsent(hasAvoid) : parseCriteria(requested);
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

    /**
     * {@code showScores} es falso cuando el orden vino de los criterios por defecto y no de lo que pidió el estudiante:
     * entonces no se agrega {@code scores}, y la respuesta tiene la forma de siempre.
     */
    private static ScheduleDto toDto(
            ScoredSchedule scored, boolean showScores, Map<SectionId, Integer> seatsLeft, QueryDefaults defaults) {
        Schedule schedule = scored.schedule();
        return new ScheduleDto(scored.penalty(), showScores ? scoresDto(scored.scores()) : null,
                schedule.sections().stream().map(s -> toDto(s, seatsLeft, defaults)).toList());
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

    /** El grupo con sus franjas y su cupo ({@code seatsLeft}, si se conoce); jornada y sede van nulas si no se informaron. */
    static SectionDto toDto(Section s, Map<SectionId, Integer> seatsLeft, QueryDefaults defaults) {
        Integer left = seatsLeft.get(s.id());
        return new SectionDto(
                s.id().value(),
                s.course().value(),
                s.slots().stream()
                        .map(slot -> new SlotDto(slot.day().name().toLowerCase(), slot.start(), slot.end()))
                        .toList(),
                s.shift().isEmpty() ? null : s.shift(),
                s.campus().isEmpty() ? null : s.campus(),
                left,
                left == null ? null : defaults.isAlmostFull(left));
    }
}
