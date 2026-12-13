package sched.solver;

import java.util.Arrays;

/** Las estrategias de búsqueda disponibles, con el nombre que se usa en la configuración. */
public enum SolverKind {
    FORWARD_CHECKING("forward-checking"),
    BACKTRACKING("backtracking");

    private final String configName;

    SolverKind(String configName) {
        this.configName = configName;
    }

    /** El nombre de configuración: {@code forward-checking} o {@code backtracking}. */
    public String configName() {
        return configName;
    }

    /** Una instancia nueva del solver. */
    public Solver create() {
        return switch (this) {
            case FORWARD_CHECKING -> new ForwardCheckingSolver();
            case BACKTRACKING -> new BacktrackingSolver();
        };
    }

    /** Resuelve un nombre de configuración (sensible a mayúsculas); lanza {@link IllegalArgumentException} si no existe. */
    public static SolverKind parse(String name) {
        for (SolverKind kind : values()) {
            if (kind.configName.equals(name)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("solver desconocido: '" + name + "' (use "
                + String.join(" o ", Arrays.stream(values()).map(SolverKind::configName).toList()) + ")");
    }
}
