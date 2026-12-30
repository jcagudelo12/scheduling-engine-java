package sched.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import sched.domain.CourseId;
import sched.domain.DateRange;
import sched.domain.Schedule;
import sched.domain.Section;
import sched.domain.WeekSpans;

/**
 * Enumeración exhaustiva con poda por cruce de horario.
 *
 * <p>Sirve como línea base contra la cual comparar estrategias más elaboradas. Sin costo se
 * detiene en cuanto reúne {@code maxResults}; con costo enumera todas las combinaciones, las
 * ordena por costo total (y luego por ids de grupo en el orden de cursos) y corta. Es
 * deliberadamente simple: no hace ramificación y poda, y sirve de oráculo del top-K.
 *
 * <p>Con criterios del estudiante ({@link Problem#ranking()}) enumera todo, puntúa cada combinación con
 * {@link Metrics} y ordena por el vector lexicográfico y luego por ids de grupo: es el oráculo de {@link RankedSearch}.
 *
 * <p>Con {@link Problem#maxDayMinutes()} descarta las combinaciones en que algún día suma más minutos de clase que el tope.
 *
 * <p>Si {@link Problem#timeLimit()} vence, corta y devuelve lo enumerado hasta ese momento con
 * {@code complete = false}; con costo, entonces, no es un top-K garantizado.
 */
public final class BacktrackingSolver implements Solver {

    @Override
    public SearchResult search(Problem problem) {
        List<List<Section>> options = new ArrayList<>(problem.courses().size());
        for (CourseId course : problem.courses()) {
            List<Section> sections = new ArrayList<>();
            for (Section section : problem.candidates()) {
                if (section.course().equals(course)) {
                    sections.add(section);
                }
            }
            // Un curso sin grupos disponibles hace imposible cualquier combinación completa.
            if (sections.isEmpty()) {
                return new SearchResult(List.of(), true);
            }
            options.add(sections);
        }

        if (problem.hasRanking()) {
            return ranked(problem, options);
        }
        int limit = problem.hasCost() ? Integer.MAX_VALUE : problem.maxResults();
        List<Schedule> found = new ArrayList<>();
        Budget budget = Budget.of(problem);
        search(options, 0, new ArrayList<>(options.size()), found, limit, budget, problem.maxDayMinutes());

        List<Scored> scored = new ArrayList<>(found.size());
        for (Schedule schedule : found) {
            long total = 0;
            for (Section s : schedule.sections()) {
                total += problem.cost().of(s);
            }
            scored.add(new Scored(schedule, total));
        }
        boolean complete = !budget.cut();
        if (!problem.hasCost()) {
            return new SearchResult(scored, complete);
        }
        scored.sort(Comparator.comparingLong(Scored::cost).thenComparing(BacktrackingSolver::compareIds));
        return new SearchResult(scored.subList(0, Math.min(problem.maxResults(), scored.size())), complete);
    }

    /**
     * Con criterios del estudiante: enumera todas las combinaciones, calcula cada criterio con
     * {@link Metrics} (la definición directa) y ordena por el vector lexicográfico y luego por ids de grupo.
     */
    private static SearchResult ranked(Problem problem, List<List<Section>> options) {
        Ranking ranking = problem.ranking();
        List<Schedule> found = new ArrayList<>();
        Budget budget = Budget.of(problem);
        search(options, 0, new ArrayList<>(options.size()), found, Integer.MAX_VALUE, budget, problem.maxDayMinutes());

        DateRange period = datedPeriod(problem);
        record Ranked(Scored scored, List<Long> scores, long[] vector) {
        }
        List<Ranked> all = new ArrayList<>(found.size());
        for (Schedule schedule : found) {
            long[] natural = Metrics.natural(schedule.sections(), ranking, period);
            long avoid = 0;
            for (Section s : schedule.sections()) {
                avoid += ranking.avoid().of(s);
            }
            List<Long> scores = new ArrayList<>(natural.length);
            for (long value : natural) {
                scores.add(value);
            }
            all.add(new Ranked(new Scored(schedule, avoid), scores,
                    Metrics.vector(schedule.sections(), ranking, natural)));
        }
        all.sort((a, b) -> {
            int c = Metrics.compare(a.vector(), b.vector());
            return c != 0 ? c : compareIds(a.scored(), b.scored());
        });
        List<Scored> top = new ArrayList<>();
        List<List<Long>> topScores = new ArrayList<>();
        for (int i = 0; i < Math.min(problem.maxResults(), all.size()); i++) {
            top.add(all.get(i).scored());
            topScores.add(all.get(i).scores());
        }
        return new SearchResult(top, !budget.cut(), -1, topScores);
    }

    private static int compareIds(Scored a, Scored b) {
        List<Section> x = a.schedule().sections();
        List<Section> y = b.schedule().sections();
        for (int i = 0; i < x.size(); i++) {
            int c = x.get(i).id().compareTo(y.get(i).id());
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    private static void search(
            List<List<Section>> options,
            int depth,
            List<Section> current,
            List<Schedule> results,
            int maxResults,
            Budget budget,
            int dayLimit) {
        if (results.size() >= maxResults || budget.expired()) {
            return;
        }
        if (depth == options.size()) {
            results.add(new Schedule(current));
            return;
        }
        for (Section section : options.get(depth)) {
            if (clashesWithAny(current, section)) {
                continue;
            }
            current.add(section);
            if (dayLimit > 0 && exceedsDayLimit(current, dayLimit)) {
                current.removeLast();
                continue;
            }
            search(options, depth + 1, current, results, maxResults, budget, dayLimit);
            current.removeLast();
        }
    }

    /**
     * El periodo en que se miden huecos y cambios de sede: las fechas de los candidatos, ampliadas con las del periodo del
     * problema; {@code null} (la semana completa) si ningún candidato tiene fechas.
     */
    private static DateRange datedPeriod(Problem problem) {
        DateRange covered = null;
        for (Section section : problem.candidates()) {
            DateRange dates = section.dates().orElse(null);
            if (dates != null) {
                covered = covered == null ? dates : cover(covered, dates);
            }
        }
        return covered == null || problem.period() == null ? covered : cover(covered, problem.period());
    }

    private static DateRange cover(DateRange a, DateRange b) {
        return new DateRange(
                a.start().isBefore(b.start()) ? a.start() : b.start(), a.end().isAfter(b.end()) ? a.end() : b.end());
    }

    /**
     * Definición directa del tope diario: en cada fecha, los minutos de clase de los grupos elegidos que están vigentes
     * ese día. Fuera de las fechas de los grupos con fechas solo están los demás, en cualquier día de la semana.
     */
    private static boolean exceedsDayLimit(List<Section> chosen, int limit) {
        List<Section> wholePeriod = chosen.stream().filter(s -> s.dates().isEmpty()).toList();
        for (int day = 0; day < 7; day++) {
            if (minutesOn(wholePeriod, day) > limit) {
                return true;
            }
        }
        for (Section section : chosen) {
            DateRange dates = section.dates().orElse(null);
            if (dates == null) {
                continue;
            }
            for (LocalDate date = dates.start(); !date.isAfter(dates.end()); date = date.plusDays(1)) {
                LocalDate day = date;
                List<Section> active =
                        chosen.stream().filter(s -> s.dates().map(d -> d.contains(day)).orElse(true)).toList();
                if (minutesOn(active, date.getDayOfWeek().getValue() - 1) > limit) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int minutesOn(List<Section> sections, int day) {
        int minutes = 0;
        for (Section section : sections) {
            WeekSpans spans = section.weekSpans();
            for (int i = 0; i < spans.count(); i++) {
                if (WeekSpans.dayOf(spans.start(i)) == day) {
                    minutes += spans.end(i) - spans.start(i);
                }
            }
        }
        return minutes;
    }

    private static boolean clashesWithAny(List<Section> chosen, Section section) {
        for (Section other : chosen) {
            if (other.clashesWith(section)) {
                return true;
            }
        }
        return false;
    }
}
