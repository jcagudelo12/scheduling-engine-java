package sched.sdk.aplicacion;

/**
 * Puerto de salida: lo que el SDK mide de sí mismo (se expone a Prometheus, ver sdk/README.md). Todos los métodos son
 * baratos y no lanzan: se llaman una vez por ciclo, por cambio publicado o por error, nunca por fila leída (las filas
 * se cuentan sumando el total de la lectura). {@link #NINGUNA} no hace nada, para las pruebas y para cuando las
 * métricas están desactivadas.
 */
public interface Metricas {

    /** No mide nada. */
    Metricas NINGUNA = new Metricas() {
    };

    /** Qué tipo de cambio se publicó al motor. */
    enum TipoCambio { CUPOS, ACTUALIZADO, BORRADO }

    /** De dónde vino un error. */
    enum Origen { BASE, MOTOR, STREAM }

    /** Una lectura de la base terminó: completa o incremental, cuántas filas leyó y cuánto tardó. */
    default void lectura(boolean completa, long filas, long milisegundos) {
    }

    /**
     * Las huellas (conjunto de grupos y créditos) se calcularon ({@code true}, en una lectura completa o en un ciclo
     * incremental que tocaba) o se omitieron en un ciclo incremental ({@code false}, ver {@code SDK_HUELLA_CADA}).
     */
    default void huella(boolean calculada) {
    }

    /** El motor confirmó un cambio. */
    default void cambioPublicado(TipoCambio tipo) {
    }

    /** Segundos entre el cambio en la base (marca {@code updated_at}) y su confirmación por el motor. */
    default void retrasoPublicacion(double segundos) {
    }

    /** Se hizo una carga completa al motor. */
    default void cargaCompleta() {
    }

    /** Un error recuperable: se reintenta, pero conviene verlo. */
    default void error(Origen origen) {
    }

    /** La conexión JDBC se tuvo que abrir de nuevo (se había caído). */
    default void reconexionJdbc() {
    }

    /** Un ciclo terminó. {@code ok} es {@code false} si la base o el motor fallaron; {@code ahoraSegundos} es la hora (época). */
    default void cicloTerminado(boolean ok, long ultimoSeq, double ahoraSegundos) {
    }

    /** El stream de cambios al motor se abrió o se cerró. */
    default void streamAbierto(boolean abierto) {
    }
}
