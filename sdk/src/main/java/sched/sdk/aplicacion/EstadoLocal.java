package sched.sdk.aplicacion;

import java.util.OptionalLong;

/**
 * Puerto de salida: lo que sobrevive a un reinicio del agente. Solo el último {@code seq} confirmado: así la
 * numeración sigue creciendo entre reinicios y el diagnóstico es más fácil. Las cargas completas reemplazan
 * todo, por lo que la foto anterior no hace falta guardarla.
 */
public interface EstadoLocal {

    OptionalLong ultimoSeq();

    void guardar(long ultimoSeq);
}
