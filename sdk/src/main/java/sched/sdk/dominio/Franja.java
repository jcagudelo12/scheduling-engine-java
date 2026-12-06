package sched.sdk.dominio;

import java.util.Comparator;

/**
 * Una franja semanal de un grupo: día (1 = lunes ... 7 = domingo) y minutos desde la medianoche,
 * en el intervalo [inicio, fin). Es el mismo significado que tiene en el contrato con el motor.
 */
public record Franja(int dia, int inicio, int fin) implements Comparable<Franja> {

    private static final Comparator<Franja> ORDEN =
            Comparator.comparingInt(Franja::dia).thenComparingInt(Franja::inicio).thenComparingInt(Franja::fin);

    /** Motivo por el que el motor rechazaría la franja, o {@code null} si es válida. */
    public String problema() {
        if (dia < 1 || dia > 7) {
            return "día " + dia + " fuera de 1..7";
        }
        if (inicio < 0 || inicio >= fin || fin > 1440) {
            return "franja " + inicio + "-" + fin + " fuera de 0 <= inicio < fin <= 1440";
        }
        return null;
    }

    @Override
    public int compareTo(Franja otra) {
        return ORDEN.compare(this, otra);
    }
}
