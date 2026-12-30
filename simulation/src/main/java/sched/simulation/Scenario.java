package sched.simulation;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import sched.domain.Course;
import sched.domain.CourseId;
import sched.domain.Criterion;
import sched.domain.DateRange;
import sched.domain.EnrollmentRules;
import sched.domain.Preferences;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.StudentContext;
import sched.domain.StudentFilters;
import sched.domain.StudentId;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Escenario de prueba en JSON: catálogo con cupos y estudiantes.
 *
 * <pre>{@code
 * {
 *   "max_results": 200, "catalog_seq": 1, "max_credits": 18,
 *   "courses": [{ "id": "MAT101", "credits": 4 }],
 *   "students": [{ "id": "est-001", "courses": ["MAT101"] }],
 *   "sections": [{ "id": "MAT101-01", "course": "MAT101", "capacity": 35, "available": 10,
 *                  "slots": [{ "day": "monday", "start": "06:00", "end": "08:00" }] }]
 * }
 * }</pre>
 *
 * <p>{@code available} es opcional: si falta, el grupo arranca con todo su cupo. {@code courses}
 * (créditos por curso) y {@code max_credits} (tope del periodo, 0 o ausente = sin tope) también
 * son opcionales, igual que {@code shift} (jornada) y {@code campus} (sede) de cada grupo, en texto
 * libre. {@code start_date} y {@code end_date} (AAAA-MM-DD, las dos o ninguna) son las fechas de un grupo que no dura
 * todo el periodo.
 */
public record Scenario(
        int maxResults,
        long catalogSeq,
        List<SectionSeats> sections,
        List<Course> courses,
        EnrollmentRules rules,
        List<StudentContext> students) {

    public static Scenario load(Path path) {
        JsonNode root = JsonMapper.builder().build().readTree(path);

        List<StudentContext> students = new ArrayList<>();
        for (JsonNode student : root.path("students")) {
            List<CourseId> courses = new ArrayList<>();
            for (JsonNode course : student.path("courses")) {
                courses.add(new CourseId(course.asString()));
            }
            students.add(new StudentContext(new StudentId(student.get("id").asString()), courses));
        }

        List<SectionSeats> sections = new ArrayList<>();
        for (JsonNode node : root.path("sections")) {
            String id = node.get("id").asString();
            List<TimeSlot> slots = new ArrayList<>();
            for (JsonNode slot : node.path("slots")) {
                slots.add(parseSlot(slot, id));
            }
            int capacity = node.get("capacity").asInt();
            // "shift" (jornada) y "campus" (sede) son opcionales: texto libre que usan los filtros del estudiante.
            Section section = new Section(new SectionId(id), new CourseId(node.get("course").asString()), slots, capacity,
                    node.has("shift") ? node.get("shift").asString() : "",
                    node.has("campus") ? node.get("campus").asString() : "",
                    dates(node, id));
            sections.add(new SectionSeats(section, node.has("available") ? node.get("available").asInt() : capacity));
        }

        List<Course> courses = new ArrayList<>();
        for (JsonNode node : root.path("courses")) {
            courses.add(new Course(new CourseId(node.get("id").asString()), node.get("credits").asInt()));
        }
        EnrollmentRules rules = new EnrollmentRules(root.has("max_credits") ? root.get("max_credits").asInt() : 0);

        int maxResults = root.has("max_results") ? root.get("max_results").asInt() : 200;
        long catalogSeq = root.has("catalog_seq") ? root.get("catalog_seq").asLong() : 0;
        return new Scenario(maxResults, catalogSeq, sections, courses, rules, students);
    }

    /**
     * Una solicitud de {@code students.json} o {@code alternatives.json} del banco: el cuerpo que recibiría la API
     * ({@code student_id}, {@code eligible_courses}, {@code avoid} y, si los trae, {@code shifts}, {@code campuses} y
     * {@code allowed}; las horas van en minutos). Lo que la solicitud no dice lo pone quien mide.
     *
     * @param criteria criterios de orden de la solicitud; vacía = los de por defecto
     * @param defaultCriteria los de por defecto, con {@code avoid} antes si la solicitud la trae
     */
    public static StudentContext request(JsonNode body, List<Criterion> criteria, List<Criterion> defaultCriteria,
            Set<Weekday> freeDays, int maxDailyMinutes, int minCredits) {
        List<CourseId> courses = new ArrayList<>();
        body.path("eligible_courses").forEach(c -> courses.add(new CourseId(c.asString())));
        List<TimeSlot> avoid = windows(body.path("avoid"));
        // Filtros estrictos (ADR 0013), si la solicitud los trae (escenario con --jornada-sede).
        Set<String> shifts = new HashSet<>();
        body.path("shifts").forEach(n -> shifts.add(n.asString()));
        Set<String> campuses = new HashSet<>();
        body.path("campuses").forEach(n -> campuses.add(n.asString()));
        return new StudentContext(new StudentId(body.get("student_id").asString()), courses, new Preferences(avoid),
                new StudentFilters(shifts, campuses, windows(body.path("allowed")), freeDays, maxDailyMinutes,
                        minCredits),
                criteria.isEmpty() ? Criterion.whenAbsent(defaultCriteria, !avoid.isEmpty()) : criteria);
    }

    private static List<TimeSlot> windows(JsonNode nodes) {
        List<TimeSlot> windows = new ArrayList<>();
        nodes.forEach(w -> windows.add(TimeSlot.of(Weekday.valueOf(w.get("day").asString().toUpperCase(Locale.ROOT)),
                w.get("start_minute").asInt(), w.get("end_minute").asInt()).orElseThrow()));
        return windows;
    }

    /** {@code start_date} y {@code end_date} del grupo; {@code null} si no trae ninguna. */
    private static DateRange dates(JsonNode node, String sectionId) {
        if (!node.has("start_date") && !node.has("end_date")) {
            return null;
        }
        if (!node.has("start_date") || !node.has("end_date")) {
            throw new IllegalArgumentException("van start_date y end_date, o ninguna, en " + sectionId);
        }
        return new DateRange(LocalDate.parse(node.get("start_date").asString()),
                LocalDate.parse(node.get("end_date").asString()));
    }

    private static TimeSlot parseSlot(JsonNode slot, String sectionId) {
        Weekday day = Weekday.valueOf(slot.get("day").asString().toUpperCase(Locale.ROOT));
        return TimeSlot.of(day, minutes(slot.get("start").asString()), minutes(slot.get("end").asString()))
                .orElseThrow(() -> new IllegalArgumentException("franja inválida en " + sectionId));
    }

    /** "07:30" → 450. */
    private static int minutes(String hhmm) {
        String[] parts = hhmm.split(":");
        if (parts.length != 2) {
            throw new IllegalArgumentException("hora inválida: " + hhmm);
        }
        int hours = Integer.parseInt(parts[0]);
        int minutes = Integer.parseInt(parts[1]);
        if (hours > 23 || minutes > 59) {
            throw new IllegalArgumentException("hora inválida: " + hhmm);
        }
        return hours * 60 + minutes;
    }
}
