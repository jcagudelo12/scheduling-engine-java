package sched.sdk.adaptadores.jdbc;

/**
 * La huella que el SDK calcula en Java (ADR 0016), igual para las cuatro bases: ninguna tiene la misma función de hash
 * ({@code hashtextextended}, {@code STANDARD_HASH}, {@code HASHBYTES}, {@code MD5}…), pero todas saben dar la lista de
 * identificadores. Cada fila aporta un hash de 64 bits y la huella es la SUMA de todos (con desbordamiento): no depende
 * del orden de las filas, no asigna objetos por fila (el hash recorre los caracteres de la cadena que el controlador ya
 * entregó) y quitar o agregar una fila siempre cambia la suma. Un choque exige que dos conjuntos distintos, con el mismo
 * número de elementos, sumen lo mismo: 1 entre 2^64; y el SDK hace además una lectura completa periódica.
 */
final class Huella {

    private Huella() {
    }

    /** Hash de 64 bits de un identificador (FNV-1a y el mezclador final de SplitMix64, para repartir bien los bits). */
    static long de(String texto) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0, n = texto.length(); i < n; i++) {
            h = (h ^ texto.charAt(i)) * 0x100000001b3L;
        }
        return mezclar(h);
    }

    /** Hash de un par (identificador, número), p. ej. (asignatura, créditos). */
    static long de(String texto, long numero) {
        return mezclar(de(texto) ^ (numero * 0x9E3779B97F4A7C15L));
    }

    private static long mezclar(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
