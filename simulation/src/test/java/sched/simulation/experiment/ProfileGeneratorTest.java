package sched.simulation.experiment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Pruebas de la distribución de semestres de los perfiles: la de la consulta (por defecto, la de la tesis) y la
 * variante opcional {@code population.semesterWeights}.
 */
class ProfileGeneratorTest {

    private static ExperimentConfig config(long seed, int profiles) {
        return ExperimentConfig.defaults().withSeed(seed).withProfiles(profiles);
    }

    private static String sha256(String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static Map<Integer, Long> bySemester(List<Profile> profiles) {
        Map<Integer, Long> counts = new TreeMap<>();
        profiles.forEach(p -> counts.merge(p.semester(), 1L, Long::sum));
        return counts;
    }

    /**
     * IDENTIDAD: sin {@code semesterWeights}, los perfiles son bit a bit los que generaba el código anterior al
     * campo de variante. La huella se calculó con el código previo al cambio (semilla 7, 100 perfiles).
     */
    @Test
    void withoutTheVariantTheProfilesAreTheOnesFromBeforeTheChange() throws Exception {
        List<Profile> profiles = Experiment.prepare(config(7, 100)).profiles();
        assertEquals("6dcaf7735a7d1f00bdf6a3a0d9dc2bb1bae41b2b371e0a2c90fe2220e8ac694b", sha256(profiles.toString()));
    }

    /** Por defecto los semestres salen de la consulta: 1-2 un 21,5 %, 3-4 un 13,3 %, 5-6 un 14,8 % y 7-10 un 50,4 %. */
    @Test
    void defaultSemestersFollowTheSurvey() {
        Map<Integer, Long> counts = bySemester(Experiment.prepare(config(3, 4000)).profiles());
        double lowest = counts.getOrDefault(1, 0L) + counts.getOrDefault(2, 0L);
        double highest = 0;
        for (int s = 7; s <= 10; s++) {
            highest += counts.getOrDefault(s, 0L);
        }
        assertEquals(0.215, lowest / 4000, 0.03);
        assertEquals(0.504, highest / 4000, 0.03);
    }

    private static ExperimentConfig withWeights(long seed, int profiles, Double... weights) {
        ExperimentConfig base = config(seed, profiles);
        return new ExperimentConfig(base.seed(), base.profiles(), base.calibrationFile(), base.offer(),
                new ExperimentConfig.PopulationParams(base.population().preference(), List.of(weights)),
                base.arrivals(), base.platform(), base.engine(), base.times(), base.behavior()).validated();
    }

    @Test
    void variantWeightsDriveTheObservedSemesters() {
        // Todo en los semestres 1 y 2, el doble en el 2.
        Map<Integer, Long> counts = bySemester(Experiment.prepare(
                withWeights(5, 3000, 1.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)).profiles());
        assertEquals(List.of(1, 2), List.copyOf(counts.keySet()));
        assertEquals(1.0 / 3, counts.get(1) / 3000.0, 0.03);
        assertEquals(2.0 / 3, counts.get(2) / 3000.0, 0.03);
    }

    @Test
    void variantWeightsAreRelativeNotPercentages() {
        // Los pesos no tienen que sumar 100: 10 iguales = uniforme sobre 10 semestres.
        Map<Integer, Long> counts = bySemester(Experiment.prepare(
                withWeights(9, 5000, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0)).profiles());
        assertEquals(10, counts.size());
        counts.values().forEach(n -> assertEquals(0.1, n / 5000.0, 0.03));
    }

    @Test
    void validatesVariantWeights(@TempDir Path dir) throws Exception {
        assertInvalid(dir, "[1,2,3]", "debe tener 10 pesos");
        assertInvalid(dir, "[1,1,1,1,1,1,1,1,1,-1]", "semestre 10");
        assertInvalid(dir, "[0,0,0,0,0,0,0,0,0,0]", "al menos un peso");
        assertInvalid(dir, "[1,1,1,1,1,1,1,1,1,null]", "semestre 10");
    }

    private static void assertInvalid(Path dir, String weights, String message) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{\"population\": {\"semesterWeights\": " + weights + "}}");
        Throwable error = assertThrows(RuntimeException.class, () -> ExperimentConfig.load(file));
        Throwable root = error;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        assertTrue(error.getMessage().contains(message) || root.getMessage().contains(message),
                () -> "se esperaba «" + message + "» pero fue: " + error.getMessage());
    }

    @Test
    void variantLoadsFromJsonAndTheDefaultConfigStaysWithoutTheField(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{\"population\": {\"semesterWeights\": [1,1,0,0,0,0,0,0,0,0]}}");
        assertEquals(10, ExperimentConfig.load(file).population().semesterWeights().size());
        // Sin el campo, la configuración serializada es la de siempre (sin "semesterWeights").
        String json = ExperimentConfig.mapper().writeValueAsString(ExperimentConfig.defaults());
        assertTrue(!json.contains("semesterWeights"));
    }

    @Test
    void progressIsReportedWithoutChangingTheResults() {
        ExperimentConfig.EngineParams e = config(7, 40).engine();
        ExperimentConfig zero = config(7, 40).withEngine(new ExperimentConfig.EngineParams(
                e.solver(), e.maxResults(), e.maxAlternatives(), "zero", e.pickBestProbability(), e.pickTop(), e.usePreferences()));
        List<String> seen = new java.util.ArrayList<>();
        Experiment.Result withProgress = Experiment.run(zero, Experiment.prepare(zero),
                (condition, started, total) -> seen.add(condition.code() + started + "/" + total));
        assertEquals(80, seen.size());
        assertEquals("A1/40", seen.getFirst());
        assertEquals("B40/40", seen.getLast());
        assertEquals(ResultsCsv.format(Experiment.run(zero).reactive(), Experiment.run(zero).assisted()),
                ResultsCsv.format(withProgress.reactive(), withProgress.assisted()));
    }
}
