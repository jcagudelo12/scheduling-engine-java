package sched.sdk.aplicacion;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
 *   <li>Cada intervalo (fijo o adaptable, ver {@link IntervaloAdaptable}) lee la fuente, compara con lo último que el motor confirmó y envía los cambios
 *       con {@code seq} consecutivos por el MISMO stream. Con una ventana de {@link Parametros#enviosEnVuelo()} mayor que 1 (y un canal que lo
 *       admita) mantiene hasta ese número de cambios enviados sin confirmar; con 1, de uno en uno esperando el {@code Ack} de cada uno.
 *       El motor responde una vez por evento y en orden: los {@code Ack} confirman en orden y el último {@code seq} confirmado (y guardado)
 *       solo avanza sobre cambios confirmados de forma contigua.</li>
 *   <li>Ante {@code ResyncRequerido} o {@code Rechazado}: se leen (y descartan) las respuestas de lo que seguía en vuelo y se hace carga
 *       completa (el seq del rechazado no se consumió; la carga usa uno nuevo, que reinicia la secuencia del motor).</li>
 *   <li>Si el stream falla: reconecta con espera creciente y reenvía TODO lo que quedó sin confirmar, en el mismo orden y con los MISMOS seq
 *       (el motor confirma un seq repetido sin efecto: la ingesta es idempotente por seq); si el motor pide resincronizar, carga completa.</li>
 *   <li>Al detenerse: no se envía nada nuevo, pero se espera (con el tiempo máximo de respuesta) la confirmación de lo que ya iba en vuelo.</li>
 * </ol>
 * {@code previous} se actualiza por cada cambio confirmado, así un ciclo interrumpido no pierde ni duplica cambios:
 * el siguiente compara contra lo que de verdad aceptó el motor.
 *
 * <p>No es seguro para varios hilos: lo usa un único hilo (el principal).
 */
public final class Sincronizador {

    private static final Logger log = LoggerFactory.getLogger(Sincronizador.class);
    private static final Duration LATIDO = Duration.ofMinutes(1);

    /**
     * Tiempos del ciclo. {@code intervalo} es la política de espera entre lecturas (fija si mínimo = máximo).
     * {@code enviosEnVuelo}: cuántos cambios puede haber enviados sin confirmar a la vez (1 = de uno en uno).
     */
    public record Parametros(IntervaloAdaptable.Politica intervalo, Duration esperaRespuesta, Duration topeRetroceso,
                             int enviosEnVuelo) {
        public Parametros {
            if (enviosEnVuelo < 1) {
                throw new IllegalArgumentException("enviosEnVuelo debe ser al menos 1");
            }
        }

        /** Envío de uno en uno (sin ventana). */
        public Parametros(IntervaloAdaptable.Politica intervalo, Duration esperaRespuesta, Duration topeRetroceso) {
            this(intervalo, esperaRespuesta, topeRetroceso, 1);
        }

        /** Intervalo fijo. */
        public Parametros(Duration intervalo, Duration esperaRespuesta, Duration topeRetroceso) {
            this(IntervaloAdaptable.Politica.fija(intervalo), esperaRespuesta, topeRetroceso);
        }

        /** Tope de la espera creciente entre reintentos (ver {@link Retroceso}). */
        public static final Duration TOPE_RETROCESO = Duration.ofSeconds(30);

        public static Parametros porDefecto() {
            return new Parametros(Duration.ofSeconds(2), Duration.ofSeconds(10), TOPE_RETROCESO);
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
    private final GestorDeCanal canales;
    private Instant ultimoLatido;
    private FuenteAcademica.InfoLectura infoLectura;
    /** Lo que tardó la lectura del ciclo en curso (reloj del Sincronizador, también si falló) y el intervalo que se usó antes. */
    private Duration duracionLectura = Duration.ZERO;
    private Duration intervaloAnterior;

    /**
     * Lo confirmado por el motor, en orden, cuyo efecto en `anterior` y en el estado todavía no se vuelca (solo el envío en
     * ventana; ver {@link #volcarConfirmados}). {@code ultimoSeq} ya avanzó: solo avanza sobre confirmaciones contiguas.
     */
    private final List<Cambio> confirmadosSinVolcar = new ArrayList<>();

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
        this.canales = new GestorDeCanal(motor, metricas, reloj, detenido, new Retroceso(parametros.topeRetroceso()),
                () -> error(Metricas.Origen.MOTOR));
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
        canales.abrirUnaVez();
        conErrores = false; // los reintentos del arranque ya quedaron contados en sdk_errores_total
        terminarCiclo();
        return true;
    }

    /** Un ciclo: leer, comparar y enviar. Nunca lanza por errores de la fuente o del motor: los registra y sigue. */
    public Resumen ciclo() {
        enviados = cupos = actualizados = borrados = recargas = 0;
        conErrores = false;
        duracionLectura = Duration.ZERO;
        canales.descartarSiMurio();
        if (canales.actual() == null) {
            canales.abrirUnaVez();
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
            canales.descartar();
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

    /**
     * Envía los cambios del ciclo y mide cuánto tarda (métrica {@code sdk_envio_duracion_seconds}). Con ventana mayor que 1
     * y un canal que sepa enviar sin esperar, usa {@link #enviarEnVentana}; si no, de uno en uno ({@link #enviarEnSerie}).
     */
    private void enviar(List<Cambio> cambios) {
        Instant inicio = reloj.ahora();
        int antes = enviados;
        try {
            if (parametros.enviosEnVuelo() > 1 && cambios.size() > 1 && canales.asegurar()
                    && canales.actual().admiteEnVuelo()) {
                enviarEnVentana(cambios);
            } else {
                enviarEnSerie(cambios);
            }
        } finally {
            if (enviados > antes) {
                metricas.envioDeCiclo(Duration.between(inicio, reloj.ahora()).toNanos() / 1e9, enviados - antes);
            }
        }
    }

    private void enviarEnSerie(List<Cambio> cambios) {
        for (Cambio cambio : cambios) {
            if (detenido.getAsBoolean()) {
                return;
            }
            if (!(enviarUno(cambio) instanceof Envio.Confirmado)) {
                return; // Se recargó (o se detuvo): el resto ya no corresponde a la foto anterior.
            }
        }
    }

    /** Un cambio escrito en el stream que el motor todavía no confirmó. */
    private record EnVuelo(long seq, Cambio cambio) {
    }

    /**
     * Envía con una ventana de hasta {@link Parametros#enviosEnVuelo()} cambios sin confirmar, por el mismo stream y en orden de
     * {@code seq}. Invariante: lo que está en vuelo son los seq {@code ultimoSeq + 1 ... ultimoSeq + n}, en ese orden, y el motor
     * responde una vez por evento escrito y en el mismo orden; por eso cada respuesta corresponde al primero de la lista y
     * {@code ultimoSeq} (y el estado guardado) solo avanza sobre confirmaciones contiguas.
     *
     * <ul>
     *   <li><b>Stream caído</b> (al escribir, al esperar, o respuesta fuera de orden): se descarta el canal, se espera el
     *       retroceso, se reabre y se reenvía TODO lo que seguía sin confirmar, en orden y con los mismos seq. Lo que el motor
     *       ya había aplicado se confirma como repetido sin efecto (la ingesta es idempotente por seq); lo demás se aplica en orden.</li>
     *   <li><b>{@code ResyncRequerido} o {@code Rechazado}</b>: se leen y descartan las respuestas de lo que seguía en vuelo (el motor
     *       contesta todas: tras el hueco, cada evento pide resincronizar) y se hace la carga completa, que descarta el resto del ciclo.</li>
     *   <li><b>Detener</b>: no se escribe nada nuevo; se espera la confirmación de lo que ya está en vuelo.</li>
     * </ul>
     */
    private void enviarEnVentana(List<Cambio> cambios) {
        try {
            enviarEnVentanaSinVolcar(cambios);
        } finally {
            volcarConfirmados(); // pase lo que pase (apagado, error, ciclo completo), lo confirmado queda en `anterior` y en el estado
        }
    }

    private void enviarEnVentanaSinVolcar(List<Cambio> cambios) {
        List<EnVuelo> enVuelo = new ArrayList<>(parametros.enviosEnVuelo());
        int proximo = 0;  // índice del siguiente cambio que nunca se escribió
        int escritos = 0; // cuántos de enVuelo ya se escribieron en el canal actual (tras reconectar se vuelve a escribir desde 0)
        while (proximo < cambios.size() || !enVuelo.isEmpty()) {
            boolean detener = detenido.getAsBoolean();
            if (detener && enVuelo.isEmpty()) {
                return;
            }
            if (!canales.asegurar()) {
                return; // Se pidió detener mientras se reabría el stream; lo sin confirmar se recalcula en el próximo arranque.
            }
            CanalDeCambios canal = canales.actual();
            try {
                // Llena la ventana (y reescribe lo que quedó sin confirmar si el canal es nuevo).
                while (true) {
                    if (escritos < enVuelo.size()) {
                        EnVuelo e = enVuelo.get(escritos);
                        canal.enviarSinEsperar(e.seq(), e.cambio());
                        escritos++;
                    } else if (!detener && proximo < cambios.size() && enVuelo.size() < parametros.enviosEnVuelo()) {
                        enVuelo.add(new EnVuelo(ultimoSeq + enVuelo.size() + 1, cambios.get(proximo++)));
                    } else {
                        break;
                    }
                }
                RespuestaMotor respuesta = canal.esperarRespuesta(parametros.esperaRespuesta());
                EnVuelo primero = enVuelo.get(0);
                switch (respuesta) {
                    case RespuestaMotor.Ack ack when ack.seq() == primero.seq() -> {
                        canales.reiniciarEspera();
                        enVuelo.remove(0);
                        escritos--;
                        registrarConfirmado(primero.seq(), primero.cambio());
                        confirmadosSinVolcar.add(primero.cambio());
                        // Se vuelca al vaciarse la ventana o cada `enviosEnVuelo` confirmaciones: copiar la foto y reescribir el
                        // estado por cada Ack costaba más que la ida y vuelta (ver bench/results/dia-de-matricula.md, 2026-12-13).
                        if (enVuelo.isEmpty() || confirmadosSinVolcar.size() >= parametros.enviosEnVuelo()) {
                            volcarConfirmados();
                        }
                    }
                    case RespuestaMotor.Ack ack -> throw new CanalCaido(
                            "el motor confirmó el seq " + ack.seq() + " cuando tocaba el " + primero.seq(), null);
                    case RespuestaMotor.ResyncRequerido r -> {
                        log.warn("El motor pide resincronizar (esperaba seq {}, recibió {}): carga completa", r.esperado(), r.recibido());
                        descartarRespuestas(canal, escritos - 1);
                        confirmadosSinVolcar.clear(); // la carga reemplaza `anterior` y guarda el seq
                        recargar("resincronización pedida por el motor");
                        return;
                    }
                    case RespuestaMotor.Rechazado r -> {
                        log.warn("El motor rechazó el cambio seq {} del grupo {}: {}. Se hace una carga completa", r.seq(), primero.cambio().id(), r.motivo());
                        descartarRespuestas(canal, escritos - 1);
                        confirmadosSinVolcar.clear();
                        recargar("cambio rechazado por el motor");
                        return;
                    }
                }
            } catch (CanalCaido e) {
                log.warn("Se cayó el stream de cambios con {} cambios sin confirmar ({}); se reconecta y se reenvían con los mismos seq",
                        enVuelo.size(), e.getMessage());
                error(Metricas.Origen.STREAM);
                canales.descartar();
                volcarConfirmados(); // lo ya confirmado queda guardado antes de esperar la reconexión
                escritos = 0;
                if (detenido.getAsBoolean()) {
                    return;
                }
                canales.esperar();
            }
        }
    }

    /**
     * Tras un {@code ResyncRequerido} o {@code Rechazado}, lee las respuestas pendientes de lo que se escribió después (una por
     * evento) para dejar el stream limpio antes de la carga completa. Si el stream falla, se descarta y se reabrirá.
     */
    private void descartarRespuestas(CanalDeCambios canal, int cuantas) {
        try {
            for (int i = 0; i < cuantas; i++) {
                canal.esperarRespuesta(parametros.esperaRespuesta());
            }
        } catch (CanalCaido e) {
            log.warn("Se cayó el stream de cambios al descartar las respuestas pendientes ({}); se reabrirá", e.getMessage());
            error(Metricas.Origen.STREAM);
            canales.descartar();
        }
    }

    /** Cómo terminó el envío de un cambio: los tres desenlaces son distintos para quien llama. */
    private sealed interface Envio {
        /** El motor confirmó el cambio. */
        record Confirmado(RespuestaMotor.Ack ack) implements Envio {
        }

        /** Hubo que hacer una carga completa (resincronización o rechazo): el cambio ya no se envía. */
        record Recargado() implements Envio {
        }

        /** Se pidió detener (o no se pudo recargar por eso) antes de lograr el envío. */
        record Detenido() implements Envio {
        }
    }

    /** Envía un cambio hasta que el motor lo confirme, haya que recargar o se pida detener. */
    private Envio enviarUno(Cambio cambio) {
        while (!detenido.getAsBoolean()) {
            if (!canales.asegurar()) {
                return new Envio.Detenido();
            }
            long seq = ultimoSeq + 1;
            RespuestaMotor respuesta;
            try {
                respuesta = canales.actual().enviar(seq, cambio, parametros.esperaRespuesta());
            } catch (CanalCaido e) {
                log.warn("Se cayó el stream de cambios enviando seq {} ({}); se reconecta y se reenvía con el mismo seq", seq, e.getMessage());
                error(Metricas.Origen.STREAM);
                canales.descartar();
                canales.esperar();
                continue;
            }
            switch (respuesta) {
                case RespuestaMotor.Ack ack -> {
                    canales.reiniciarEspera();
                    confirmar(seq, cambio);
                    return new Envio.Confirmado(ack);
                }
                case RespuestaMotor.ResyncRequerido r -> {
                    log.warn("El motor pide resincronizar (esperaba seq {}, recibió {}): carga completa", r.esperado(), r.recibido());
                    return recargar("resincronización pedida por el motor") ? new Envio.Recargado() : new Envio.Detenido();
                }
                case RespuestaMotor.Rechazado r -> {
                    log.warn("El motor rechazó el cambio seq {} del grupo {}: {}. Se hace una carga completa", r.seq(), cambio.id(), r.motivo());
                    return recargar("cambio rechazado por el motor") ? new Envio.Recargado() : new Envio.Detenido();
                }
            }
        }
        return new Envio.Detenido();
    }

    /** Confirmación de un cambio enviado de uno en uno: cuenta, y actualiza `anterior` y el estado en el acto. */
    private void confirmar(long seq, Cambio cambio) {
        anterior = anterior.aplicar(cambio);
        registrarConfirmado(seq, cambio);
        estado.guardar(ultimoSeq);
    }

    /** Aplica a `anterior` lo confirmado desde el último volcado y guarda el último seq confirmado. */
    private void volcarConfirmados() {
        if (confirmadosSinVolcar.isEmpty()) {
            return;
        }
        anterior = anterior.aplicarTodos(confirmadosSinVolcar);
        confirmadosSinVolcar.clear();
        estado.guardar(ultimoSeq);
    }

    private void registrarConfirmado(long seq, Cambio cambio) {
        ultimoSeq = seq;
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
