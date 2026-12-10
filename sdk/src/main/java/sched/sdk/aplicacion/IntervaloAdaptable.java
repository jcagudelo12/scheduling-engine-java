package sched.sdk.aplicacion;

import java.time.Duration;

/**
 * Decide cuánto esperar entre una lectura de la base y la siguiente. No sabe nada de bases de datos ni de relojes: recibe
 * "¿hubo cambios en este ciclo?" y "¿cuánto tardó la lectura?", y devuelve el intervalo. Por eso se prueba sin esperas
 * reales y sirve con cualquier base SQL.
 *
 * <p>La política (por qué estos números: {@code bench/results/sdk-intervalo-adaptable.md}):
 * <ul>
 *   <li><b>Baja de golpe:</b> en cuanto un ciclo trae un cambio, el intervalo pasa al mínimo. Los cambios llegan en
 *       ráfagas (una matrícula, un cierre de cupos): si acaba de haber uno, lo más probable es que llegue otro pronto,
 *       y esperar poco es justo lo que reduce las "sugerencias viejas".</li>
 *   <li><b>Sube despacio:</b> tras {@code ciclosVaciosParaSubir} ciclos seguidos sin cambios, el intervalo se multiplica por
 *       {@code factorSubida} (sin pasar del máximo). Así una pausa corta dentro de una ráfaga no manda el intervalo al
 *       máximo, y un catálogo quieto termina leyéndose solo cada {@code max}.</li>
 *   <li><b>Protección:</b> el intervalo nunca baja de {@code factorLectura} veces lo que tardó la última lectura. Si la base
 *       está lenta o cargada, el SDK la deja respirar en vez de sumarle más trabajo (con factor 5, el SDK ocupa a la base
 *       como mucho 1/6 del tiempo). En ese caso el intervalo puede superar al máximo. {@code factorLectura = 0} la desactiva.</li>
 * </ul>
 * Con {@code min == max} es un intervalo fijo (el comportamiento de siempre). No es seguro para varios hilos.
 */
public final class IntervaloAdaptable {

    /** Los parámetros de la política. */
    public record Politica(Duration min, Duration max, int ciclosVaciosParaSubir, double factorSubida, double factorLectura) {

        public static final int CICLOS_VACIOS_POR_DEFECTO = 3;
        public static final double FACTOR_SUBIDA_POR_DEFECTO = 1.5;
        public static final double FACTOR_LECTURA_POR_DEFECTO = 5;

        public Politica {
            if (min.isNegative() || min.isZero()) {
                throw new IllegalArgumentException("el intervalo mínimo debe ser positivo");
            }
            if (max.compareTo(min) < 0) {
                throw new IllegalArgumentException("el intervalo máximo no puede ser menor que el mínimo");
            }
            if (ciclosVaciosParaSubir < 1) {
                throw new IllegalArgumentException("ciclosVaciosParaSubir debe ser al menos 1");
            }
            if (factorSubida <= 1.0) {
                throw new IllegalArgumentException("factorSubida debe ser mayor que 1");
            }
            if (factorLectura < 0) {
                throw new IllegalArgumentException("factorLectura no puede ser negativo");
            }
        }

        /** Intervalo fijo: mínimo = máximo. */
        public static Politica fija(Duration intervalo) {
            return new Politica(intervalo, intervalo, CICLOS_VACIOS_POR_DEFECTO, FACTOR_SUBIDA_POR_DEFECTO, FACTOR_LECTURA_POR_DEFECTO);
        }

        public static Politica entre(Duration min, Duration max) {
            return new Politica(min, max, CICLOS_VACIOS_POR_DEFECTO, FACTOR_SUBIDA_POR_DEFECTO, FACTOR_LECTURA_POR_DEFECTO);
        }

        public boolean esFija() {
            return min.equals(max);
        }
    }

    /** Lo que decidió la política para la próxima espera. */
    public record Decision(Duration intervalo, boolean protegido) {
    }

    private final Politica politica;
    private Duration base;
    private int ciclosVacios;

    public IntervaloAdaptable(Politica politica) {
        this.politica = politica;
        this.base = politica.min(); // al arrancar no se sabe nada: se empieza atento y se sube si no pasa nada
    }

    /**
     * Informa cómo terminó un ciclo y devuelve cuánto esperar antes del siguiente.
     *
     * @param huboCambios       el ciclo envió cambios al motor o hizo una carga completa
     * @param duracionLectura   lo que tardó la lectura de la base de este ciclo (cero o {@code null} si no se sabe)
     */
    public Decision siguiente(boolean huboCambios, Duration duracionLectura) {
        if (huboCambios) {
            base = politica.min();
            ciclosVacios = 0;
        } else if (++ciclosVacios >= politica.ciclosVaciosParaSubir()) {
            ciclosVacios = 0;
            long subido = Math.round(base.toMillis() * politica.factorSubida());
            // Siempre sube al menos 1 ms, para no quedarse pegado por el redondeo con intervalos diminutos.
            base = min(politica.max(), Duration.ofMillis(Math.max(subido, base.toMillis() + 1)));
        }
        Duration piso = duracionLectura == null ? Duration.ZERO
                : Duration.ofNanos(Math.round(duracionLectura.toNanos() * politica.factorLectura()));
        boolean protegido = piso.compareTo(base) > 0;
        return new Decision(protegido ? piso : base, protegido);
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /** El intervalo que la política daría sin la protección (el actual, para pruebas y registros). */
    public Duration base() {
        return base;
    }
}
