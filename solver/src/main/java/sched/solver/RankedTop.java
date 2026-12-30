package sched.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import sched.domain.Schedule;
import sched.domain.Section;

/**
 * Las {@code k} mejores combinaciones de {@link RankedSearch}: se ordenan por su vector de costos (lexicográfico, menor es
 * mejor) y los empates, por el rango de los ids en el orden de los cursos de la solicitud. Al final se convierten en la
 * respuesta.
 */
final class RankedTop {

    /** Una combinación guardada: su vector de costos y el grupo elegido de cada curso. */
    static final class Entry {
        final long[] vector;
        final int[] chosen;

        private Entry(long[] vector, int[] chosen) {
            this.vector = vector;
            this.chosen = chosen;
        }
    }

    private final int k;
    private final int[] rank;
    private final Comparator<Entry> output;
    /** La peor arriba. */
    private final PriorityQueue<Entry> top;

    RankedTop(int k, int[] rank) {
        this.k = k;
        this.rank = rank;
        this.output = this::compare;
        this.top = new PriorityQueue<>(output.reversed());
    }

    boolean full() {
        return top.size() >= k;
    }

    /** La peor de las guardadas; solo se pide con la lista llena. */
    Entry worst() {
        return top.peek();
    }

    boolean contains(int[] chosen) {
        for (Entry e : top) {
            if (Arrays.equals(e.chosen, chosen)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Guarda una copia de la combinación si hay sitio o si es mejor que la peor (que entonces sale).
     *
     * @return {@code true} si la guardó
     */
    boolean offer(long[] vector, int[] chosen) {
        Entry entry = new Entry(vector.clone(), chosen.clone());
        if (!full()) {
            top.add(entry);
            return true;
        }
        if (compare(entry, top.peek()) < 0) {
            top.poll();
            top.add(entry);
            return true;
        }
        return false;
    }

    private int compare(Entry a, Entry b) {
        for (int i = 0; i < a.vector.length; i++) {
            if (a.vector[i] != b.vector[i]) {
                return a.vector[i] < b.vector[i] ? -1 : 1;
            }
        }
        for (int c = 0; c < a.chosen.length; c++) {
            int x = rank[a.chosen[c]];
            int y = rank[b.chosen[c]];
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return 0;
    }

    /** La respuesta de la búsqueda: las combinaciones en orden, cada una con los valores de los criterios. */
    SearchResult result(Ranking ranking, Section[] sections, long[] avoidOf, boolean complete, long nodes) {
        List<Entry> entries = new ArrayList<>(top);
        entries.sort(output);
        int lead = ranking.lead() == null ? 0 : 1;
        List<Scored> result = new ArrayList<>(entries.size());
        List<List<Long>> allScores = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            int n = e.chosen.length;
            List<Section> picked = new ArrayList<>(n);
            long avoid = 0;
            for (int c = 0; c < n; c++) {
                picked.add(sections[e.chosen[c]]);
                avoid += avoidOf[e.chosen[c]];
            }
            List<Long> scores = new ArrayList<>(ranking.order().size());
            for (int i = 0; i < ranking.order().size(); i++) {
                long v = e.vector[lead + i];
                scores.add(Metrics.signed(ranking.order().get(i), v));
            }
            result.add(new Scored(new Schedule(picked), avoid));
            allScores.add(scores);
        }
        return new SearchResult(result, complete, nodes, allScores);
    }
}
