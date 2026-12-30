package sched.solver;

/**
 * Lleva la cuenta de si revisar el soporte entre cursos compensa en una búsqueda (ver {@link Equivalence#USEFUL_AFTER}).
 * Una instancia por búsqueda.
 */
final class SupportPayoff {

    /** Revisiones que no cortaron el nodo. */
    private int checks;
    /** Revisiones que sí lo cortaron. */
    private int cuts;

    void cut() {
        cuts++;
    }

    /** Anota una revisión que no cortó; {@code true} si con ella se ve que no compensa seguir revisando. */
    boolean passedWithoutPayingOff() {
        return ++checks == Equivalence.USEFUL_AFTER && cuts * Equivalence.USEFUL_RATIO < checks;
    }
}
