package sched.sdk.dominio;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agrupa las filas (una por franja) en grupos con sus franjas ordenadas, y deja fuera los grupos que el motor
 * rechazaría, con el motivo en {@link #descartados()}: si no, un dato malo en la base de la universidad
 * bloquearía toda la sincronización (el motor descarta una carga completa entera por un solo grupo inválido).
 *
 * <p>Un grupo sin franjas solo se acepta si viene marcado ({@code no_schedule = 1}, ADR 0022). El motor lo admitiría
 * igual sin marca, pero aquí una fila sin franja y sin marca suele ser un dato incompleto, no un grupo virtual.
 */
public final class ConstructorDeFoto {

    private record Acumulado(String curso, Integer cupo, Integer libres, String jornada, String sede, int sinHorario,
                             LocalDate fechaInicio, LocalDate fechaFin, List<Franja> franjas, List<String> problemas) {
    }

    private final Map<String, Acumulado> porGrupo = new LinkedHashMap<>();
    private final Map<String, Integer> creditos = new HashMap<>();
    private final List<String> descartados = new ArrayList<>();
    private int maxCreditos;

    public ConstructorDeFoto agregar(FilaGrupo fila) {
        Acumulado acumulado = porGrupo.get(fila.idGrupo());
        int marca = fila.sinHorario() == null ? 0 : fila.sinHorario();
        if (acumulado == null) {
            acumulado = new Acumulado(fila.idCurso(), fila.cupo(), fila.cuposLibres(),
                    fila.jornada(), fila.sede(), marca,
                    fila.fechaInicio(), fila.fechaFin(), new ArrayList<>(), new ArrayList<>());
            porGrupo.put(fila.idGrupo(), acumulado);
        } else if (!java.util.Objects.equals(acumulado.curso(), fila.idCurso())
                || !java.util.Objects.equals(acumulado.cupo(), fila.cupo())
                || !java.util.Objects.equals(acumulado.libres(), fila.cuposLibres())
                || !java.util.Objects.equals(acumulado.jornada(), fila.jornada())
                || !java.util.Objects.equals(acumulado.sede(), fila.sede())
                || !java.util.Objects.equals(acumulado.fechaInicio(), fila.fechaInicio())
                || !java.util.Objects.equals(acumulado.fechaFin(), fila.fechaFin())) {
            acumulado.problemas().add("las filas del grupo no coinciden entre sí");
        } else if (acumulado.sinHorario() != marca) {
            acumulado.problemas().add("las filas del grupo tienen marcas no_schedule distintas");
        }
        agregarFranja(acumulado, fila, marca);
        return this;
    }

    private static void agregarFranja(Acumulado acumulado, FilaGrupo fila, int marca) {
        boolean completa = fila.dia() != null && fila.inicio() != null && fila.fin() != null;
        if (marca != 0 && marca != 1) {
            acumulado.problemas().add("no_schedule debe ser 0 o 1");
        } else if (marca == 1) {
            if (fila.dia() != null || fila.inicio() != null || fila.fin() != null) {
                acumulado.problemas().add("contradictorio: marcado sin horario (no_schedule = 1) pero trae franjas");
            }
        } else if (!completa) {
            acumulado.problemas().add("franja con valores nulos (si el grupo es virtual, sin horario, márquelo con no_schedule = 1)");
        } else {
            acumulado.franjas().add(new Franja(fila.dia(), fila.inicio(), fila.fin()));
        }
    }

    public ConstructorDeFoto agregarCreditos(String idCurso, Integer creditos) {
        if (!Grupo.identificadorValido(idCurso)) {
            descartados.add("asignatura '" + idCurso + "': identificador inválido");
        } else if (creditos == null || creditos < 0) {
            descartados.add("asignatura " + idCurso + ": créditos nulos o negativos");
        } else {
            this.creditos.put(idCurso, creditos);
        }
        return this;
    }

    public ConstructorDeFoto maxCreditos(Integer maxCreditos) {
        if (maxCreditos == null || maxCreditos < 0) {
            descartados.add("reglas: máximo de créditos nulo o negativo (se usa 0, sin tope)");
            this.maxCreditos = 0;
        } else {
            this.maxCreditos = maxCreditos;
        }
        return this;
    }

    public FotoCatalogo construir() {
        Map<String, Grupo> grupos = new HashMap<>();
        porGrupo.forEach((id, acumulado) -> {
            String problema = acumulado.problemas().isEmpty() ? null : acumulado.problemas().get(0);
            Grupo grupo = null;
            if (problema == null) {
                if (acumulado.cupo() == null || acumulado.libres() == null) {
                    problema = "cupo nulo";
                } else {
                    grupo = new Grupo(id, acumulado.curso(), acumulado.cupo(), acumulado.libres(),
                            acumulado.jornada(), acumulado.sede(), acumulado.franjas(),
                            acumulado.fechaInicio(), acumulado.fechaFin());
                    problema = grupo.problema();
                }
            }
            if (problema == null) {
                grupos.put(id, grupo);
            } else {
                descartados.add("grupo " + id + ": " + problema);
            }
        });
        return new FotoCatalogo(grupos, creditos, maxCreditos);
    }

    /** Identificadores de todos los grupos que llegaron (válidos o no): la lectura incremental los necesita para reemplazarlos. */
    public java.util.Set<String> idsLeidos() {
        return java.util.Set.copyOf(porGrupo.keySet());
    }

    /** Motivos de lo que se dejó fuera (grupos, asignaturas o reglas inválidas), en el orden en que se detectaron. */
    public List<String> descartados() {
        return List.copyOf(descartados);
    }
}
