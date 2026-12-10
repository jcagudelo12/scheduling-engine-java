package sched.sdk.aplicacion;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sched.sdk.aplicacion.OrigenIncremental.Huellas;
import sched.sdk.aplicacion.OrigenIncremental.LecturaCambios;
import sched.sdk.aplicacion.OrigenIncremental.LecturaCompleta;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Grupo;

/**
 * Lectura incremental (ADR 0010, opción B) con tres redes de seguridad. Mantiene la última foto que leyó de la base y,
 * en cada ciclo, solo le pide a la base lo que cambió:
 * <ul>
 *   <li><b>Solape:</b> pide los grupos modificados desde {@code marca - solape}, no desde la marca. La marca de la
 *       base es la hora en que EMPEZÓ la transacción que cambió el grupo, no la de su confirmación: una transacción
 *       lenta puede confirmarse después de que tomamos la marca, con una hora anterior a ella. Releer unos segundos de
 *       más no duplica nada: {@code Diferencias} compara contra lo que el motor confirmó y un grupo igual no da evento.</li>
 *   <li><b>Huellas:</b> en la misma transacción se leen las huellas de grupos y créditos. Si cambió el conjunto de
 *       grupos (un borrado no deja fila que leer) o los créditos o el tope de créditos (no tienen marca), se hace una
 *       lectura completa. Calcularlas es lo más caro de un ciclo incremental, así que solo se calculan si pasó al menos
 *       {@code huellaCada} <b>de tiempo</b> desde la última vez (cero = en todos los ciclos). Es por tiempo y no por número de
 *       ciclos porque con el intervalo adaptable los ciclos duran entre 0,25 y varios segundos: contar ciclos haría
 *       que el retraso de un borrado dependiera de lo ocupado que esté el catálogo. El peor retraso para un cambio que
 *       solo ven las huellas es {@code huellaCada} más un ciclo, y nunca más que {@code completaCada} (ver ADR 0014 y
 *       sdk/README.md).</li>
 *   <li><b>Lectura completa periódica</b> (cada {@code completaCada}; cero = nunca): por si la marca falló (alguien
 *       cambió una fila sin actualizarla, un reloj atrasado...). Solo compara: el motor solo recibe lo que de verdad cambió.</li>
 * </ul>
 * La foto que devuelve {@link #leer()} es siempre la foto completa, así {@code Diferencias} y el resto del ciclo no saben
 * si la lectura fue incremental. No es seguro para varios hilos.
 */
public final class LectorIncremental implements FuenteAcademica {

    private static final Logger log = LoggerFactory.getLogger(LectorIncremental.class);

    private final OrigenIncremental origen;
    private final Reloj reloj;
    private final Duration solape;
    private final Duration completaCada;
    private final Duration huellaCada;
    private Metricas metricas = Metricas.NINGUNA;

    /** Cuándo se calcularon las huellas por última vez (una lectura completa también las calcula). */
    private Instant ultimaHuella;
    private FotoCatalogo foto;
    private Instant marca;
    private Huellas huellas;
    private Instant ultimaCompleta;
    private InfoLectura info;
    private boolean ultimaFueIncremental;

    public LectorIncremental(OrigenIncremental origen, Reloj reloj, Duration solape, Duration completaCada) {
        this(origen, reloj, solape, completaCada, Duration.ZERO);
    }

    /**
     * {@code huellaCada}: calcula las huellas en un ciclo incremental solo si pasó al menos ese tiempo desde las últimas
     * (cero = en todos los ciclos).
     */
    public LectorIncremental(OrigenIncremental origen, Reloj reloj, Duration solape, Duration completaCada, Duration huellaCada) {
        this.origen = origen;
        this.reloj = reloj;
        this.solape = solape;
        this.completaCada = completaCada;
        this.huellaCada = huellaCada.isNegative() ? Duration.ZERO : huellaCada;
    }

    /** Cuenta las huellas calculadas y omitidas. */
    public LectorIncremental conMetricas(Metricas metricas) {
        this.metricas = metricas;
        return this;
    }

    @Override
    public FotoCatalogo leer() throws FuenteNoDisponible {
        if (foto == null) {
            return completa("primera lectura");
        }
        if (!completaCada.isZero() && Duration.between(ultimaCompleta, reloj.ahora()).compareTo(completaCada) >= 0) {
            return completa("lectura completa periódica");
        }
        boolean conHuellas = Duration.between(ultimaHuella, reloj.ahora()).compareTo(huellaCada) >= 0;
        long inicio = System.nanoTime();
        LecturaCambios cambios = origen.leerCambios(marca.minus(solape), conHuellas);
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        Huellas nuevas = cambios.huellas();
        metricas.huella(nuevas != null);
        if (nuevas != null) {
            ultimaHuella = reloj.ahora();
            if (!nuevas.mismasReglas(huellas)) {
                return completa("cambiaron los créditos o el tope de créditos");
            }
            if (!nuevas.mismosGrupos(huellas)) {
                return completa("cambió el conjunto de grupos (alta o baja)");
            }
            huellas = nuevas;
        }
        Map<String, Grupo> grupos = new HashMap<>(foto.grupos());
        grupos.keySet().removeAll(cambios.idsLeidos());
        grupos.putAll(cambios.grupos());
        foto = new FotoCatalogo(grupos, foto.creditos(), foto.maxCreditos());
        marca = cambios.marca();
        info = new InfoLectura("incremental", cambios.filas(), ms, null);
        ultimaFueIncremental = true;
        return foto;
    }

    @Override
    public FotoCatalogo leerCompleto() throws FuenteNoDisponible {
        return completa("carga completa pedida");
    }

    @Override
    public InfoLectura infoUltimaLectura() {
        return info;
    }

    /** Solo tras una lectura incremental: una completa no trae marcas por grupo. */
    @Override
    public Instant modificadoEn(String idGrupo) {
        return ultimaFueIncremental ? origen.modificadoEn(idGrupo) : null;
    }

    private FotoCatalogo completa(String motivo) throws FuenteNoDisponible {
        long inicio = System.nanoTime();
        LecturaCompleta lectura = origen.leerCompleta();
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        foto = lectura.foto();
        marca = lectura.marca();
        huellas = lectura.huellas();
        ultimaHuella = reloj.ahora();
        if (huellas != null) {
            metricas.huella(true);
        }
        ultimaCompleta = reloj.ahora();
        info = new InfoLectura("completa", lectura.filas(), ms, motivo);
        ultimaFueIncremental = false;
        log.debug("Lectura completa: {}", motivo);
        return foto;
    }

    @Override
    public void cerrar() {
        if (origen instanceof AutoCloseable c) {
            try {
                c.close();
            } catch (Exception e) {
                log.debug("Error al cerrar el origen: {}", e.getMessage());
            }
        }
    }
}
