package sched.simulation.experiment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Catálogo de demostración con las <b>materias reales del ITM</b>: nombres y créditos salen de
 * {@code bench/itm/planes.json} (los planes de estudio públicos, ver {@code bench/itm/README.md}); los
 * grupos, horarios, jornadas, sedes y cupos son <b>sintéticos</b> y se sortean con una semilla, así que la
 * misma semilla da siempre el mismo archivo. El formato es el de {@code Scenario} (más un campo
 * {@code name} informativo en cada curso, que el simulador ignora).
 *
 * <p>Reglas (las mismas del generador de escenarios de {@code bench/}, simplificadas): solo programas
 * validados, sin repetir los que comparten malla; una materia es una por nombre y créditos, compartida
 * entre programas; las casillas genéricas (electivas, prácticas, trabajo de grado...) son de un solo
 * programa y nivel; se omiten las materias de 0 créditos. El id de cada curso es el nombre en mayúsculas
 * con guiones y a lo sumo 20 caracteres (lo que acepta el laboratorio al firmar tokens).
 */
public final class RealDemoCatalog {

    /** Ruta por defecto de los planes, relativa a la raíz del repositorio. */
    public static final String DEFAULT_PLANS = "bench/itm/planes.json";

    public static final int STUDENTS = 8;
    static final int MAX_CREDITS = 20;
    /** Cursos que se piden en cada estudiante de ejemplo (el motor acepta hasta 12; con pocos el resultado es legible). */
    static final int STUDENT_COURSES = 6;
    static final int MAX_ID_LENGTH = 20;

    private static final List<String> SHIFTS = List.of("mañana", "tarde", "noche");
    private static final double[] SHIFT_WEIGHTS = {0.45, 0.25, 0.30};
    /** Inicios (en horas) de bloques de 2 h que caen dentro de cada jornada. */
    private static final int[][] SHIFT_STARTS = {{6, 8, 10}, {12, 14, 16}, {18, 20}};
    private static final List<String> CAMPUSES = List.of("Fraternidad", "Robledo", "Castilla", "Prado");
    private static final List<String> DAYS = List.of("monday", "tuesday", "wednesday", "thursday", "friday");
    private static final Pattern PLACEHOLDER =
            Pattern.compile("electiv|optativ|trabajo de grado|practica|seminario de investigacion");
    private static final Pattern LEADING_NUMBER = Pattern.compile("[0-9-]+");
    private static final Pattern TYPE_MARK = Pattern.compile("[TtPp]-[TtPp]");
    private static final Set<String> KEEP_LETTERS = Set.of("i", "v");
    private static final Set<String> STOPWORDS = Set.of("de", "la", "el", "los", "las", "y", "e", "a", "en", "del", "para");

    private RealDemoCatalog() {
    }

    /** Un curso real: id, nombre, créditos y cuántos programas lo comparten. */
    record CourseInfo(String id, String name, int credits, Set<String> programs) {
    }

    /** Escribe el escenario y devuelve un resumen para mostrar. */
    public static String write(Path out, long seed, Path plans) throws IOException {
        JsonNode data;
        try {
            data = JsonMapper.builder().build().readTree(plans);
        } catch (RuntimeException e) {
            throw new IOException("no se pudo leer " + plans + ": " + e.getMessage()
                    + " (use --plans <planes.json> o --catalogo sintetico)", e);
        }
        if (!data.has("programas")) {
            throw new IOException(plans + " no parece un planes.json (falta «programas»)");
        }

        Map<String, CourseInfo> courses = new TreeMap<>();
        Map<String, List<List<String>>> levelsByProgram = new LinkedHashMap<>();
        loadCourses(data, courses, levelsByProgram);
        if (courses.isEmpty()) {
            throw new IOException(plans + " no tiene materias con créditos de programas validados");
        }

        Random rng = new Random(seed);
        List<Map<String, Object>> sections = new ArrayList<>();
        for (CourseInfo course : courses.values()) {
            addSections(rng, course, sections);
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("max_results", 200);
        root.put("catalog_seq", 1);
        root.put("max_credits", MAX_CREDITS);
        List<Map<String, Object>> courseList = new ArrayList<>();
        for (CourseInfo course : courses.values()) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", course.id());
            node.put("name", course.name());
            node.put("credits", course.credits());
            courseList.add(node);
        }
        root.put("courses", courseList);
        root.put("students", students(rng, levelsByProgram, courses));
        root.put("sections", sections);

        Path parent = out.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build().writeValue(out, root);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> students = (List<Map<String, Object>>) root.get("students");
        String summary = String.format(
                "catálogo de demostración (materias reales del ITM): semilla=%d programas=%d asignaturas=%d grupos=%d "
                        + "estudiantes=%d max_credits=%d -> %s", seed, levelsByProgram.size(), courseList.size(),
                sections.size(), students.size(), MAX_CREDITS, out);
        if (!students.isEmpty()) {
            Map<String, Object> first = students.getFirst();
            summary += String.format("%nejemplo para el cliente web: estudiante %s, asignaturas %s", first.get("id"),
                    String.join(", ", ((List<?>) first.get("courses")).stream().map(Object::toString).toList()));
        }
        return summary;
    }

    private static void loadCourses(JsonNode data, Map<String, CourseInfo> courses,
            Map<String, List<List<String>>> levelsByProgram) {
        // Programas validados; de los que comparten malla se queda uno (la ingeniería, si la hay).
        Map<String, JsonNode> valid = new TreeMap<>();
        for (JsonNode p : data.get("programas")) {
            if (p.path("validado").asBoolean(false)) {
                valid.put(p.get("slug").asString(), p);
            }
        }
        Set<String> skipped = new HashSet<>();
        List<JsonNode> selected = new ArrayList<>();
        for (String slug : valid.keySet()) {
            if (skipped.contains(slug)) {
                continue;
            }
            List<String> family = new ArrayList<>(List.of(slug));
            for (JsonNode other : valid.get(slug).path("comparte_malla_con")) {
                if (valid.containsKey(other.asString()) && !family.contains(other.asString())) {
                    family.add(other.asString());
                }
            }
            family.sort((a, b) -> a.startsWith("ingenieria") != b.startsWith("ingenieria")
                    ? (a.startsWith("ingenieria") ? -1 : 1) : a.compareTo(b));
            skipped.addAll(family);
            selected.add(valid.get(family.getFirst()));
        }

        // Nombres con créditos distintos entre programas: se separan en cursos distintos.
        Map<String, Set<Integer>> creditsByName = new TreeMap<>();
        for (JsonNode p : selected) {
            for (JsonNode level : p.path("niveles")) {
                for (JsonNode m : level.path("materias")) {
                    String name = canonicalName(m.path("nombre_normalizado").asString(""));
                    if (m.path("creditos").asInt(0) > 0 && !name.isEmpty() && !PLACEHOLDER.matcher(name).find()) {
                        creditsByName.computeIfAbsent(name, k -> new HashSet<>()).add(m.get("creditos").asInt());
                    }
                }
            }
        }

        Set<String> usedIds = new HashSet<>();
        Map<String, CourseInfo> byKey = new LinkedHashMap<>();
        for (JsonNode p : selected) {
            String slug = p.get("slug").asString();
            List<List<String>> levels = new ArrayList<>();
            for (JsonNode level : p.path("niveles")) {
                List<String> ids = new ArrayList<>();
                for (JsonNode m : level.path("materias")) {
                    int credits = m.path("creditos").asInt(0);
                    String name = canonicalName(m.path("nombre_normalizado").asString(""));
                    if (credits <= 0 || name.isEmpty()) {   // sin créditos, o un recuadro sin nombre legible
                        continue;
                    }
                    boolean placeholder = PLACEHOLDER.matcher(name).find();
                    boolean conflict = creditsByName.getOrDefault(name, Set.of()).size() > 1;
                    String key = placeholder ? slug + "|" + level.path("nivel").asInt() + "|" + name
                            : name + "|" + (conflict ? credits : "");
                    CourseInfo info = byKey.get(key);
                    if (info == null) {
                        String id = courseId(name, key, placeholder || conflict, usedIds);
                        info = new CourseInfo(id, displayName(m.path("nombre").asString(name)), credits, new HashSet<>());
                        byKey.put(key, info);
                        courses.put(id, info);
                    }
                    info.programs().add(slug);
                    if (!ids.contains(info.id())) {
                        ids.add(info.id());
                    }
                }
                levels.add(ids);
            }
            levelsByProgram.put(slug, levels);
        }
    }

    /** Quita las marcas que el PDF pega al nombre (letras sueltas, códigos) para que la misma materia coincida entre programas. */
    static String canonicalName(String normalized) {
        return clean(normalized);
    }

    /**
     * Nombre para mostrar: el del PDF sin las marcas (números al inicio, "(33) T-P", códigos como CDX24, letras sueltas
     * al final). Si no queda nada, el texto original.
     */
    static String displayName(String original) {
        String cleaned = clean(original);
        return cleaned.isEmpty() ? original.strip() : cleaned;
    }

    private static String clean(String text) {
        List<String> tokens = new ArrayList<>(List.of(text.strip().split("\\s+")));
        tokens.removeIf(String::isEmpty);
        while (!tokens.isEmpty() && LEADING_NUMBER.matcher(tokens.getFirst()).matches()) {
            tokens.removeFirst();
        }
        while (tokens.size() > 1) {
            String last = tokens.getLast();
            String lower = last.toLowerCase(Locale.ROOT);
            boolean mark = last.chars().anyMatch(Character::isDigit)
                    || Set.of("codigo", "código", "creditos", "créditos", "prerrequisito").contains(lower)
                    || TYPE_MARK.matcher(last).matches()
                    || (last.length() == 1 && !KEEP_LETTERS.contains(lower));
            if (!mark) {
                break;
            }
            tokens.removeLast();
        }
        return String.join(" ", tokens);
    }

    /** Id legible: MAYÚSCULAS con guiones y, si no cabe en 20 caracteres, cada palabra recortada (ADMINI-BASES-DATOS). Con
     *  un choque o una casilla genérica o un nombre con créditos distintos, se agregan 4 hex de una huella. */
    static String courseId(String name, String key, boolean forceHash, Set<String> used) {
        String ascii = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        List<String> words = new ArrayList<>();
        for (String w : ascii.toUpperCase(Locale.ROOT).split("[^A-Z0-9]+")) {
            if (!w.isEmpty() && !STOPWORDS.contains(w.toLowerCase(Locale.ROOT))) {
                words.add(w);
            }
        }
        if (words.isEmpty()) {
            words.add("X");
        }
        String digest = sha1(key);
        for (int hexSize = forceHash ? 4 : 0; hexSize <= 12; hexSize += hexSize == 0 ? 4 : 2) {
            String suffix = hexSize == 0 ? "" : "-" + digest.substring(0, hexSize).toUpperCase(Locale.ROOT);
            String id = shorten(words, MAX_ID_LENGTH - suffix.length()) + suffix;
            if (!used.contains(id)) {
                used.add(id);
                return id;
            }
        }
        throw new IllegalStateException("no se pudo generar un id único para " + name);
    }

    /** Une las palabras con guiones; si no caben en {@code limit}, las recorta todas a la misma longitud, la mayor que quepa. */
    private static String shorten(List<String> words, int limit) {
        for (int length = 20; length >= 1; length--) {
            final int cut = length;
            String joined = String.join("-", words.stream().map(w -> w.substring(0, Math.min(w.length(), cut))).toList());
            if (joined.length() <= limit) {
                return joined;
            }
        }
        return String.join("-", words).substring(0, limit).replaceAll("-+$", "");
    }

    private static String sha1(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Grupos de un curso: 2 a 3 (4 a 6 si lo comparten varios programas), cada uno con jornada, sede, horario y cupo. */
    private static void addSections(Random rng, CourseInfo course, List<Map<String, Object>> sections) {
        int groups = 2 + rng.nextInt(2) + (course.programs().size() > 1 ? 2 : 0) + (course.programs().size() > 4 ? 1 : 0);
        for (int g = 1; g <= groups; g++) {
            int shiftIndex = weighted(rng);
            int[] starts = SHIFT_STARTS[shiftIndex];
            int sessions = course.credits() <= 2 ? 1 : 2;
            int firstDay = rng.nextInt(DAYS.size());
            List<Map<String, String>> slots = new ArrayList<>();
            for (int s = 0; s < sessions; s++) {
                String day = DAYS.get((firstDay + s * 2) % DAYS.size());
                int start = starts[rng.nextInt(starts.length)] * 60;
                slots.add(Map.of("day", day, "start", DemoCatalog.hhmm(start), "end", DemoCatalog.hhmm(start + 120)));
            }
            int capacity = 20 + 5 * rng.nextInt(6);                      // 20..45
            double fill = rng.nextDouble();
            int available = fill < 0.08 ? 0 : (int) Math.round(capacity * (0.1 + 0.9 * rng.nextDouble()));
            Map<String, Object> section = new LinkedHashMap<>();
            section.put("id", course.id() + "-" + g);
            section.put("course", course.id());
            section.put("capacity", capacity);
            section.put("available", Math.min(available, capacity));
            section.put("slots", slots);
            section.put("shift", SHIFTS.get(shiftIndex));
            section.put("campus", CAMPUSES.get(rng.nextInt(CAMPUSES.size())));
            sections.add(section);
        }
    }

    private static int weighted(Random rng) {
        double x = rng.nextDouble();
        double acc = 0;
        for (int i = 0; i < SHIFT_WEIGHTS.length; i++) {
            acc += SHIFT_WEIGHTS[i];
            if (x < acc) {
                return i;
            }
        }
        return SHIFT_WEIGHTS.length - 1;
    }

    /** Estudiantes de ejemplo: cada uno de un programa y un nivel distintos, con los cursos de ese nivel. */
    private static List<Map<String, Object>> students(Random rng, Map<String, List<List<String>>> levelsByProgram,
            Map<String, CourseInfo> courses) {
        List<String> slugs = new ArrayList<>(levelsByProgram.keySet());
        java.util.Collections.shuffle(slugs, rng);
        List<Map<String, Object>> students = new ArrayList<>();
        for (String slug : slugs) {
            if (students.size() >= STUDENTS) {
                break;
            }
            List<List<String>> levels = levelsByProgram.get(slug);
            List<String> level = levels.get(rng.nextInt(levels.size()));
            List<String> chosen = new ArrayList<>();
            int credits = 0;
            for (String id : level) {
                int c = courses.get(id).credits();
                if (chosen.size() < STUDENT_COURSES && credits + c <= MAX_CREDITS) {
                    chosen.add(id);
                    credits += c;
                }
            }
            if (chosen.isEmpty()) {
                continue;
            }
            Map<String, Object> student = new LinkedHashMap<>();
            student.put("id", String.format("P%04d", students.size() + 1));
            student.put("program", slug);
            student.put("courses", chosen);
            students.add(student);
        }
        return students;
    }
}
