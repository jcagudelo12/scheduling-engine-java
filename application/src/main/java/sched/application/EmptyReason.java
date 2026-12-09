package sched.application;

/**
 * Por qué una respuesta sin combinaciones (o sin alternativas) está vacía aunque los cursos sí tienen grupos: algo
 * que no depende de los horarios y que el estudiante puede corregir. Es distinto de
 * {@code coursesWithoutOptions}, que señala cursos sin ningún grupo candidato.
 */
public enum EmptyReason {
    /** Los créditos de los cursos pedidos no alcanzan el mínimo que el estudiante exigió ({@code min_credits}). */
    MIN_CREDITS_NOT_MET("min_credits_not_met");

    private final String wireName;

    EmptyReason(String wireName) {
        this.wireName = wireName;
    }

    /** Nombre en la API HTTP. */
    public String wireName() {
        return wireName;
    }
}
