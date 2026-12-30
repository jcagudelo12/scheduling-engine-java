package sched.solver;

/**
 * El tope diario cuando las fechas de los grupos hacen que no todos coincidan (ADR 0025): un {@link DailyLimit} por
 * cada conjunto de vigentes, que solo ve los minutos de sus grupos en sus días. Cada uno es el tope de siempre sobre
 * ese conjunto, así que sus cotas (mínimos por día y por semana) siguen valiendo; un grupo cabe si cabe en todos.
 *
 * <p>Cada parte quita del mismo dominio lo que no le cabe: las que vienen después calculan sus mínimos sobre un dominio
 * más chico, y los de las anteriores quedan algo más bajos, que sigue siendo una cota inferior.
 */
final class SegmentDailyLimit extends DailyLimit {

    private final DailyLimit[] parts;

    SegmentDailyLimit(int limit, DailyLimit[] parts) {
        super(limit);
        this.parts = parts;
    }

    @Override
    boolean fits(int level, int g) {
        for (DailyLimit part : parts) {
            if (!part.fits(level, g)) {
                return false;
            }
        }
        return true;
    }

    @Override
    void begin() {
        for (DailyLimit part : parts) {
            part.begin();
        }
    }

    @Override
    boolean restrictAt(int loadLevel, long[] domain) {
        for (DailyLimit part : parts) {
            if (!part.restrictAt(loadLevel, domain)) {
                return false;
            }
        }
        return true;
    }

    @Override
    boolean feasibleAt(int loadLevel) {
        for (DailyLimit part : parts) {
            if (!part.feasibleAt(loadLevel)) {
                return false;
            }
        }
        return true;
    }
}
