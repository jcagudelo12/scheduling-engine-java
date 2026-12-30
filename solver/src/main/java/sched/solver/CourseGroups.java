package sched.solver;

import java.util.Arrays;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.WeekSpans;

/**
 * Lo que las dos búsquedas ({@link ForwardCheckingSolver} y {@link RankedSearch}) arman igual a partir de los grupos
 * candidatos, una vez por solicitud: los grupos de cada curso, sus franjas, su rango por id y los dominios iniciales.
 */
final class CourseGroups {

    private final int[] courseOf;
    /** Palabras de 64 bits que ocupa un dominio. */
    final int words;
    /** Franjas de cada grupo. */
    final WeekSpans[] spans;
    /** Si el rango es la posición del grupo en su curso: se declaró {@link Problem#idOrdered()} y se cumple. */
    final boolean idOrdered;
    /** Posición de cada grupo en el orden natural de {@code SectionId} (ids iguales, mismo rango). */
    final int[] rank;
    /** Grupos de cada curso, en el orden de los candidatos; cada búsqueda los reordena como los va a probar. */
    final int[][] byCourse;

    CourseGroups(Problem problem, Section[] sections, int[] courseOf, ForwardCheckingSolver.Stats stats) {
        int n = problem.courses().size();
        int m = sections.length;
        this.courseOf = courseOf;
        this.words = Math.max((m + 63) >>> 6, 1);

        spans = new WeekSpans[m];
        for (int g = 0; g < m; g++) {
            spans[g] = sections[g].weekSpans();
        }

        int[] positions = problem.idOrdered() ? positionsInCourse(n, sections, courseOf) : null;
        if (problem.idOrdered() && positions == null) {
            stats.idOrderFallbacks++;
        }
        // Sin promesa de orden (o incumplida): la ordenación general, que no supone nada.
        idOrdered = positions != null;
        rank = positions != null ? positions : ranks(sections);

        int[] perCourse = new int[n];
        for (int g = 0; g < m; g++) {
            perCourse[courseOf[g]]++;
        }
        byCourse = new int[n][];
        for (int c = 0; c < n; c++) {
            byCourse[c] = new int[perCourse[c]];
            perCourse[c] = 0;
        }
        for (int g = 0; g < m; g++) {
            byCourse[courseOf[g]][perCourse[courseOf[g]]++] = g;
        }
    }

    /** Dominios por nivel y curso; el nivel 0 trae todos los grupos de cada curso. */
    long[][][] domains() {
        int n = byCourse.length;
        long[][][] domains = new long[n + 1][n][words];
        for (int g = 0; g < courseOf.length; g++) {
            domains[0][courseOf[g]][g >>> 6] |= 1L << g;
        }
        return domains;
    }

    /**
     * Rango de cada grupo cuando los candidatos de cada curso vienen ordenados (estrictamente) por id: su
     * posición entre los candidatos de su curso. Solo se comparan grupos del mismo curso, así que es el
     * mismo orden que {@link #ranks} sin ordenar textos. La promesa de {@link Problem#idOrdered()} se
     * verifica aquí (una pasada, una comparación de ids por candidato): si no se cumple se devuelve
     * {@code null} y se usa {@link #ranks}.
     */
    private static int[] positionsInCourse(int courses, Section[] sections, int[] courseOf) {
        int[] next = new int[courses];
        SectionId[] last = new SectionId[courses];
        int[] rank = new int[sections.length];
        for (int g = 0; g < rank.length; g++) {
            int c = courseOf[g];
            SectionId id = sections[g].id();
            if (last[c] != null && last[c].compareTo(id) >= 0) {
                return null;
            }
            last[c] = id;
            rank[g] = next[c]++;
        }
        return rank;
    }

    /** Rango de cada grupo según el orden natural de su id; ids iguales comparten rango. */
    private static int[] ranks(Section[] sections) {
        int m = sections.length;
        SectionId[] sorted = new SectionId[m];
        for (int g = 0; g < m; g++) {
            sorted[g] = sections[g].id();
        }
        Arrays.sort(sorted);
        int unique = 0;
        for (int g = 0; g < m; g++) {
            if (unique == 0 || sorted[g].compareTo(sorted[unique - 1]) != 0) {
                sorted[unique++] = sorted[g];
            }
        }
        int[] rank = new int[m];
        for (int g = 0; g < m; g++) {
            rank[g] = Arrays.binarySearch(sorted, 0, unique, sections[g].id());
        }
        return rank;
    }
}
