package sched.adapters.http;

import java.util.List;
import sched.adapters.http.CombinationsController.SlotDto;
import sched.domain.CourseId;
import sched.domain.Preferences;
import sched.domain.StudentContext;
import sched.domain.StudentId;
import sched.domain.TimeSlot;

/**
 * Los campos del cuerpo que describen al estudiante, comunes a {@code /combinations} y {@code /alternatives}, y cómo
 * se convierten en el {@link StudentContext} del dominio.
 */
interface StudentFields {

    String studentId();

    List<String> shifts();

    List<String> campuses();

    List<SlotDto> allowed();

    List<String> criteria();

    List<String> freeDays();

    Number maxDailyMinutes();

    Number minCredits();

    Number maxCredits();

    /**
     * @param avoid las ventanas de {@code avoid}, ya validadas
     * @param eligible los cursos pedidos, ya validados (ver {@link RequestIdentity#eligibleCourses})
     */
    static StudentContext context(StudentFields request, List<TimeSlot> avoid, List<String> eligible,
            VerifiedStudent verified, RequestLimits limits, QueryDefaults defaults) {
        return new StudentContext(
                new StudentId(RequestIdentity.studentId(request.studentId(), verified, limits)),
                eligible.stream().map(CourseId::new).toList(),
                new Preferences(avoid),
                CombinationsController.parseFilters(request.shifts(), request.campuses(), request.allowed(),
                        request.freeDays(), request.maxDailyMinutes(), request.minCredits(), limits),
                CombinationsController.effectiveCriteria(request.criteria(), !avoid.isEmpty(), defaults),
                RequestIdentity.maxCredits(request.maxCredits(), verified));
    }
}
