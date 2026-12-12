package sched.sdk.aplicacion;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.aplicacion.CanalDeCambios.CanalCaido;
import sched.sdk.aplicacion.FuenteAcademica.FuenteNoDisponible;
import sched.sdk.aplicacion.Motor.CargaRechazada;
import sched.sdk.aplicacion.Motor.MotorNoDisponible;
import sched.sdk.dominio.Cambio;
import sched.sdk.dominio.Diferencias;
import sched.sdk.dominio.FotoCatalogo;

/**
 * El ciclo de sincronización (docs/sdk.md):
 * <ol>
 *   <li>Al arrancar, carga completa con {@code seq = último + 1} y abre UN stream de cambios que se mantiene.</li>
 *   <li>Cada intervalo (fijo o adaptable, ver {@link IntervaloAdaptable}) lee la fuente, compara con lo último que el motor confirmó y envía los cambios de uno en uno,
 *       esperando el {@code Ack} de cada uno antes del siguiente.</li>
 *   <li>Ante {@code ResyncRequerido} o {@code Rechazado}: carga completa (el seq del rechazado no se consumió; la carga
 *       usa uno nuevo, que reinicia la secuencia del motor).</li>
 *   <li>Si el stream falla: reconecta con espera creciente y reenvía el último cambio sin confirmar con el MISMO seq
 *       (un repetido se confirma sin efecto); si el motor pide resincronizar, carga completa.</li>
 * </ol>
 * {@code previous} se actualiza por cada cambio confirmado, así un ciclo interrumpido no pierde ni duplica cambios:
 * el siguiente compara contra lo que de verdad aceptó el motor.
 *
 * <p>No es seguro para varios hilos: lo usa un único hilo (el principal).
 */
public final class Sincronizador {

    private static final Logger log = LoggerFactory.getLogger(Sincronizador.class);
    private static final Duration LATIDO = Duration.ofMinutes(1);

    /** Tiempos del ciclo. {@code intervalo} es la política de espera entre lecturas (fija si mínimo = máximo). */
    public record Parametros(IntervaloAdaptable.Politica intervalo, Duration esperaRespuesta, Duration topeRetroceso) {
        /** Intervalo fijo. */
        public Parametros(Duration intervalo, Duration esperaRespuesta, Duration topeRetroceso) {
            this(IntervaloAdaptable.Politica.fija(intervalo), esperaRespuesta, topeRetroceso);
        }

        public static Parametros porDefecto() {
            return new Parametros(Duration.ofSeconds(2), Duration.ofSeconds(10), Duration.ofSeconds(30));
        }
    }

    private final FuenteAcademica fuente;
    private final Motor motor;
    private final EstadoLocal estado;
    private final Reloj reloj;
    private final Parametros parametros;
    private final BooleanSupplier detenido;
    private final Metricas metricas;
    private final IntervaloAdaptable intervalo;

    private long ultimoSeq;
    private FotoCatalogo anterior = FotoCatalogo.vacia();
    private CanalDeCambios canal;
    private final Retroceso retrocesoCanal;
    private Instant ultimoLatido;
    private FuenteAcademica.InfoLectura infoLectura;
    /** Lo que tardó la lectura del ciclo en curso (reloj del Sincronizador, también si falló) y el intervalo que se usó antes. */
    private Duration duracionLectura = Duration.ZERO;
    private Duration intervaloAnterior;

    // Contadores del ciclo en curso.
    private int enviados;
    private int cupos;
    private int actualizados;
    private int borrados;
    private int recargas;
    /** Hubo un error de la base, del motor o del stream en el ciclo en curso (para la métrica de estado). */
    private boolean conErrores;

    public Sincronizador(FuenteAcademica fuente, Motor motor, EstadoLocal estado, Reloj reloj, Parametros parametros,
                         BooleanSupplier detenido) {
        this(fuente, motor, estado, reloj, parametros, detenido, Metricas.NINGUNA);
    }

    public Sincronizador(FuenteAcademica fuente, Motor motor, EstadoLocal estado, Reloj reloj, Parametros parametros,
                         BooleanSupplier detenido, Metricas metricas) {
        this.metricas = metricas;
        this.fuente = fuente;
        this.motor = motor;
        this.estado = estado;
        this.reloj = reloj;
        this.parametros = parametros;
        this.detenido = detenido;
        this.retrocesoCanal = new Retroceso(parametros.topeRetroceso());
        this.ultimoLatido = reloj.ahora();
        this.intervalo = new IntervaloAdaptable(parametros.intervalo());
    }

    /** Arranca, repite ciclos hasta que se pida detener y cierra. Bloquea al hilo que lo llama. */
    public void ejecutar() {
        try {
            if (!iniciar()) {
                return;
            }
            while (!detenido.getAsBoolean()) {
                Resumen resumen = ciclo();
                registrar(resumen);
                if (!detenido.getAsBoolean()) {
                    reloj.dormir(siguienteIntervalo(resumen));
                }
            }
        } finally {
            cerrar();
        }
    }

    /**
     * Cuánto esperar antes del próximo ciclo (política en {@link IntervaloAdaptable}) y lo que eso deja en las métricas:
     * el intervalo, cuántas veces cambia y cuándo la protección por lectura lenta lo mantiene alto.
     */
    private Duration siguienteIntervalo(Resumen resumen) {
        IntervaloAdaptable.Decision decision = intervalo.siguiente(resumen.huboActividad(), duracionLectura);
        Duration actual = decision.intervalo();
        metricas.intervalo(actual.toMillis());
        if (decision.protegido()) {
            metricas.intervaloProtegido();
            log.debug("La lectura tardó {} ms: el intervalo se mantiene en {} ms (la política pedía {} ms)",
                    duracionLectura.toMillis(), actual.toMillis(), intervalo.base().toMillis());
        }
        if (intervaloAnterior != null && !actual.equals(intervaloAnterior)) {
            metricas.cambioDeIntervalo(actual.compareTo(intervaloAnterior) < 0);
            log.debug("Intervalo de lectura: {} ms -> {} ms", intervaloAnterior.toMillis(), actual.toMillis());
        }
        intervaloAnterior = actual;
        return actual;
    }

    /** Carga completa inicial y apertura del stream. {@code false} si se pidió detener antes de lograrla. */
    public boolean iniciar() {
        ultimoSeq = estado.ultimoSeq().orElse(0);
        log.info("Arranque: último seq confirmado antes = {}", ultimoSeq);
        if (!recargar("arranque")) {
            return false;
        }
        abrirCanalUnaVez();
        conErrores = false; // los reintentos del arranque ya quedaron contados en sdk_errores_total
        terminarCiclo();
        return true;
    }

    /** Un ciclo: leer, comparar y enviar. Nunca lanza por errores de la fuente o del motor: los registra y sigue. */
    public Resumen ciclo() {
        enviados = cupos = actualizados = borrados = recargas = 0;
        conErrores = false;
        duracionLectura = Duration.ZERO;
        if (canal != null && !canal.vivo()) {
            log.warn("El stream de cambios se cerró; se reabrirá");
            descartarCanal();
        }
        if (canal == null) {
            abrirCanalUnaVez();
        }
        FotoCatalogo actual;
        Instant inicioLectura = reloj.ahora();
        try {
            actual = fuente.leer();
            duracionLectura = Duration.between(inicioLectura, reloj.ahora());
            infoLectura = fuente.infoUltimaLectura();
            medirLectura(infoLectura);
        } catch (FuenteNoDisponible e) {
            duracionLectura = Duration.between(inicioLectura, reloj.ahora());
            log.warn("No se pudo leer la base de la universidad (se reintenta en el próximo ciclo): {}", e.getMessage());
            error(Metricas.Origen.BASE);
            terminarCiclo();
            return resumen();
        }
        switch (Diferencias.entre(anterior, actual)) {
            case Diferencias.RecargaCompleta r -> recargar(r.motivo());
            case Diferencias.Cambios c -> enviar(c.lista());
        }
        terminarCiclo();
        return resumen();
    }

    // ---- Métricas ----

    private void medirLectura(FuenteAcademica.InfoLectura info) {
        if (info != null) {
            metricas.lectura("completa".equals(info.modo()), info.filas(), info.milisegundos());
        }
    }

    private void error(Metricas.Origen origen) {
        conErrores = true;
        metricas.error(origen);
    }

    private void terminarCiclo() {
        metricas.cicloTerminado(!conErrores, ultimoSeq, reloj.ahora().toEpochMilli() / 1000.0);
    }

    /** Cierra el stream (las réplicas del motor quedan desactualizadas hasta el siguiente cambio) y el motor. */
    public void cerrar() {
        try {
            descartarCanal();
            motor.close();
        } finally {
            // Aunque el motor falle al cerrar, la fuente se libera y el último seq se guarda.
            try {
                fuente.cerrar();
            } finally {
                if (ultimoSeq > 0) {
                    estado.guardar(ultimoSeq);
                }
                log.info("SDK detenido. Último seq confirmado = {}", ultimoSeq);
            }
        }
    }

    public long ultimoSeq() {
        return ultimoSeq;
    }

    // ---- Cambios ----

    private void enviar(List<Cambio> cambios) {
        for (Cambio cambio : cambios) {
            if (detenido.getAsBoolean()) {
                return;
            }
            RespuestaMotor.Ack ack = enviarUno(cambio);
            if (ack == null) {
                return; // Se recargó (o se detuvo): el resto ya no corresponde a la foto anterior.
            }
        }
    }

    /**
     * Envía un cambio hasta que el motor lo confirme. Devuelve el Ack, o {@code null} si hubo que hacer una carga
     * completa (resincronización o rechazo) o se pidió detener.
     */
    private RespuestaMotor.Ack enviarUno(Cambio cambio) {
        while (!detenido.getAsBoolean()) {
            if (!asegurarCanal()) {
                return null;
            }
            long seq = ultimoSeq + 1;
            RespuestaMotor respuesta;
            try {
                respuesta = canal.enviar(seq, cambio, parametros.esperaRespuesta());
            } catch (CanalCaido e) {
                log.warn("Se cayó el stream de cambios enviando seq {} ({}); se reconecta y se reenvía con el mismo seq", seq, e.getMessage());
                error(Metricas.Origen.STREAM);
                descartarCanal();
                reloj.dormir(retrocesoCanal.siguiente());
                continue;
            }
            switch (respuesta) {
                case RespuestaMotor.Ack ack -> {
                    retrocesoCanal.reiniciar();
                    confirmar(seq, cambio);
                    return ack;
                }
                case RespuestaMotor.ResyncRequerido r -> {
                    log.warn("El motor pide resincronizar (esperaba seq {}, recibió {}): carga completa", r.esperado(), r.recibido());
                    recargar("resincronización pedida por el motor");
                    return null;
                }
                case RespuestaMotor.Rechazado r -> {
                    log.warn("El motor rechazó el cambio seq {} del grupo {}: {}. Se hace una carga completa", r.seq(), cambio.id(), r.motivo());
                    recargar("cambio rechazado por el motor");
                    return null;
                }
            }
        }
        return null;
    }

    private void confirmar(long seq, Cambio cambio) {
        ultimoSeq = seq;
        anterior = anterior.aplicar(cambio);
        estado.guardar(ultimoSeq);
        enviados++;
        switch (cambio) {
            case Cambio.CuposCambiados c -> {
                cupos++;
                metricas.cambioPublicado(Metricas.TipoCambio.CUPOS);
            }
            case Cambio.GrupoActualizado c -> {
                actualizados++;
                metricas.cambioPublicado(Metricas.TipoCambio.ACTUALIZADO);
            }
            case Cambio.GrupoBorrado c -> {
                borrados++;
                metricas.cambioPublicado(Metricas.TipoCambio.BORRADO);
            }
        }
        Instant modificado = fuente.modificadoEn(cambio.id());
        if (modificado != null) {
            metricas.retrasoPublicacion(Duration.between(modificado, reloj.ahora()).toNanos() / 1e9);
        }
    }

    // ---- Carga completa ----

    /**
     * Lee la fuente y la carga completa, reintentando con espera creciente hasta lograrlo. Cada intento lee de
     * nuevo la fuente (si el dato malo se corrige, se recoge). {@code false} si se pidió detener antes.
     */
    private boolean recargar(String motivo) {
        Retroceso retroceso = new Retroceso(parametros.topeRetroceso());
        while (!detenido.getAsBoolean()) {
            try {
                FotoCatalogo foto = fuente.leerCompleto();
                long seq = ultimoSeq + 1;
                motor.cargar(seq, foto);
                ultimoSeq = seq;
                anterior = foto;
                estado.guardar(seq);
                recargas++;
                metricas.cargaCompleta();
                infoLectura = fuente.infoUltimaLectura();
                medirLectura(infoLectura);
                log.info("Carga completa ({}): seq {}, {} grupos, {} asignaturas, máximo de créditos {}",
                        motivo, seq, foto.grupos().size(), foto.creditos().size(), foto.maxCreditos());
                return true;
            } catch (FuenteNoDisponible e) {
                log.warn("Carga completa ({}): no se pudo leer la base: {}", motivo, e.getMessage());
                error(Metricas.Origen.BASE);
            } catch (MotorNoDisponible e) {
                log.warn("Carga completa ({}): el motor no responde: {}", motivo, e.getMessage());
                error(Metricas.Origen.MOTOR);
            } catch (CargaRechazada e) {
                log.error("Carga completa ({}): el motor rechazó el catálogo: {}", motivo, e.getMessage());
                error(Metricas.Origen.MOTOR);
            }
            reloj.dormir(retroceso.siguiente());
        }
        return false;
    }

    // ---- Stream ----

    /** Abre el stream si falta, reintentando con espera creciente. {@code false} si se pidió detener. */
    private boolean asegurarCanal() {
        while (canal == null) {
            if (detenido.getAsBoolean()) {
                return false;
            }
            if (!abrirCanalUnaVez()) {
                reloj.dormir(retrocesoCanal.siguiente());
            }
        }
        return true;
    }

    private boolean abrirCanalUnaVez() {
        try {
            canal = motor.abrirCambios();
            metricas.streamAbierto(true);
            log.info("Stream de cambios abierto");
            return true;
        } catch (MotorNoDisponible e) {
            log.warn("No se pudo abrir el stream de cambios: {}", e.getMessage());
            error(Metricas.Origen.MOTOR);
            return false;
        }
    }

    private void descartarCanal() {
        if (canal != null) {
            canal.close();
            canal = null;
            metricas.streamAbierto(false);
        }
    }

    // ---- Registro ----

    private Resumen resumen() {
        return new Resumen(enviados, cupos, actualizados, borrados, recargas, ultimoSeq);
    }

    private static String describir(FuenteAcademica.InfoLectura info) {
        if (info == null) {
            return "lectura sin datos";
        }
        return "lectura " + info.modo() + (info.motivo() == null ? "" : " (" + info.motivo() + ")") + ": "
                + info.filas() + " filas en " + info.milisegundos() + " ms";
    }

    private void registrar(Resumen r) {
        if (r.huboActividad()) {
            log.info("Ciclo: {} cambios enviados (cupos {}, actualizados {}, borrados {}), {} cargas completas, seq {}; {}",
                    r.enviados(), r.cupos(), r.actualizados(), r.borrados(), r.recargas(), r.ultimoSeq(), describir(infoLectura));
            ultimoLatido = reloj.ahora();
        } else if (Duration.between(ultimoLatido, reloj.ahora()).compareTo(LATIDO) >= 0) {
            log.info("Sin cambios en el último minuto; seq {}", r.ultimoSeq());
            ultimoLatido = reloj.ahora();
        } else {
            log.debug("Ciclo sin cambios; seq {}; {}", r.ultimoSeq(), describir(infoLectura));
        }
    }
}
