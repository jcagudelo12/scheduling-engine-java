package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.sdk.aplicacion.OrigenIncremental.Huellas;
import sched.sdk.aplicacion.OrigenIncremental.LecturaCambios;
import sched.sdk.aplicacion.OrigenIncremental.LecturaCompleta;
import sched.sdk.dominio.Cambio;
import sched.sdk.dominio.Diferencias;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Franja;
import sched.sdk.dominio.Grupo;

/** El lector incremental con una "base" falsa en memoria que lleva la cuenta de qué lecturas se le pidieron. */
class LectorIncrementalTest {

    static Grupo grupo(String id, int libres) {
        return new Grupo(id, "MAT", 30, libres, null, null, List.of(new Franja(1, 480, 600)));
    }

    /** Una base falsa: cada grupo con su marca de modificación; las huellas se calculan a la vista. */
    static final class BaseFalsa implements OrigenIncremental {
        final Map<String, Grupo> grupos = new HashMap<>();
        final Map<String, Instant> marcas = new HashMap<>();
        Map<String, Integer> creditos = new HashMap<>(Map.of("MAT", 3));
        int maxCreditos = 20;
        Instant ahora = Instant.parse("2027-01-01T10:00:00Z");
        final List<String> lecturas = new ArrayList<>();
        final List<Instant> desdePedidos = new ArrayList<>();
        /** Por cada lectura de cambios, si se pidieron las huellas. */
        final List<Boolean> huellasPedidas = new ArrayList<>();

        void poner(Grupo g) {
            grupos.put(g.id(), g);
            marcas.put(g.id(), ahora);
        }

        void borrar(String id) {
            grupos.remove(id);
            marcas.remove(id);
        }

        Huellas huellas() {
            long hashIds = grupos.keySet().stream().mapToLong(String::hashCode).reduce(0, (a, b) -> a ^ b);
            long hashCreditos = creditos.entrySet().stream().mapToLong(e -> (e.getKey() + ":" + e.getValue()).hashCode()).reduce(0, (a, b) -> a ^ b);
            return new Huellas(grupos.size(), hashIds, hashCreditos, maxCreditos);
        }

        @Override
        public Instant modificadoEn(String idGrupo) {
            return marcas.get(idGrupo);
        }

        @Override
        public LecturaCompleta leerCompleta() {
            lecturas.add("completa");
            return new LecturaCompleta(new FotoCatalogo(grupos, creditos, maxCreditos), ahora, huellas(), grupos.size() + 2);
        }

        @Override
        public LecturaCambios leerCambios(Instant desde, boolean conHuellas) {
            LecturaCambios l = leerCambios(desde);
            huellasPedidas.add(conHuellas);
            return conHuellas ? l : new LecturaCambios(l.idsLeidos(), l.grupos(), l.marca(), null, l.filas() - 1);
        }

        @Override
        public LecturaCambios leerCambios(Instant desde) {
            lecturas.add("cambios");
            desdePedidos.add(desde);
            Map<String, Grupo> cambiados = new HashMap<>();
            grupos.forEach((id, g) -> {
                if (marcas.get(id).isAfter(desde)) {
                    cambiados.put(id, g);
                }
            });
            return new LecturaCambios(Set.copyOf(cambiados.keySet()), cambiados, ahora, huellas(), cambiados.size() + 1);
        }
    }

    BaseFalsa base;
    Instant reloj;
    LectorIncremental lector;

    @BeforeEach
    void preparar() {
        base = new BaseFalsa();
        base.poner(grupo("A", 10));
        base.poner(grupo("B", 10));
        reloj = Instant.parse("2027-01-01T10:00:00Z");
        lector = nuevo(Duration.ofSeconds(10), Duration.ofSeconds(60));
    }

    LectorIncremental nuevo(Duration solape, Duration completaCada) {
        Reloj relojFalso = new Reloj() {
            @Override
            public Instant ahora() {
                return reloj;
            }

            @Override
            public void dormir(Duration d) {
            }
        };
        return new LectorIncremental(base, relojFalso, solape, completaCada);
    }

    LectorIncremental nuevoConHuellaCada(Duration huellaCada, Metricas metricas) {
        Reloj relojFalso = new Reloj() {
            @Override
            public Instant ahora() {
                return reloj;
            }

            @Override
            public void dormir(Duration d) {
            }
        };
        return new LectorIncremental(base, relojFalso, Duration.ofSeconds(10), Duration.ZERO, huellaCada).conMetricas(metricas);
    }

    /** Cuenta las huellas calculadas y omitidas que informa el lector. */
    static final class ContadorDeHuellas implements Metricas {
        int calculadas;
        int omitidas;

        @Override
        public void huella(boolean calculada) {
            if (calculada) {
                calculadas++;
            } else {
                omitidas++;
            }
        }
    }

    void avanzar(long segundos) {
        reloj = reloj.plusSeconds(segundos);
        base.ahora = base.ahora.plusSeconds(segundos);
    }

    @Test
    void laPrimeraLecturaEsCompletaYLasSiguientesIncrementales() throws Exception {
        assertEquals(2, lector.leer().grupos().size());
        assertEquals("completa", lector.infoUltimaLectura().modo());
        avanzar(2);
        lector.leer();
        assertEquals(List.of("completa", "cambios"), base.lecturas);
        assertEquals("incremental", lector.infoUltimaLectura().modo());
    }

    @Test
    void laMarcaDeModificacionSoloSeOfreceTrasUnaLecturaIncremental() throws Exception {
        lector.leer();
        assertNull(lector.modificadoEn("A"), "la lectura completa no trae marcas por grupo");
        avanzar(2);
        base.poner(grupo("A", 9));
        lector.leer();
        assertEquals(base.marcas.get("A"), lector.modificadoEn("A"));
        avanzar(100);
        lector.leer(); // pasó el minuto: lectura completa periódica
        assertEquals("completa", lector.infoUltimaLectura().modo());
        assertNull(lector.modificadoEn("A"));
    }

    @Test
    void unCambioDeCupoSeFundeEnLaFotoYDaElMismoEventoQueUnaLecturaCompleta() throws Exception {
        FotoCatalogo antes = lector.leer();
        avanzar(2);
        base.poner(grupo("A", 9));
        FotoCatalogo despues = lector.leer();
        assertEquals(9, despues.grupos().get("A").cuposLibres());
        assertEquals(10, despues.grupos().get("B").cuposLibres());
        assertEquals(new Diferencias.Cambios(List.of(new Cambio.CuposCambiados("A", 9))), Diferencias.entre(antes, despues));
        assertEquals(base.leerCompleta().foto(), despues, "la foto fundida es igual a leerlo todo");
    }

    @Test
    void releerEnElSolapeUnGrupoSinCambiosNoProduceEventos() throws Exception {
        base.poner(grupo("A", 9));
        FotoCatalogo primera = lector.leer();
        avanzar(2);
        FotoCatalogo segunda = lector.leer();   // A sigue dentro del solape de 10 s: se vuelve a leer
        assertTrue(base.desdePedidos.get(0).isBefore(base.marcas.get("A")), "A cae dentro de la ventana releída");
        assertEquals(new Diferencias.Cambios(List.of()), Diferencias.entre(primera, segunda));
        assertEquals(3, lector.infoUltimaLectura().filas(), "se releyeron A y B (más la fila de huellas)");
    }

    @Test
    void sinCambiosFueraDelSolapeNoSeLeeNingunGrupo() throws Exception {
        lector = nuevo(Duration.ofSeconds(10), Duration.ZERO);
        lector.leer();
        avanzar(30);
        lector.leer();                       // aún relee A y B: estaban dentro de la ventana de la marca anterior
        avanzar(30);
        lector.leer();
        assertEquals(1, lector.infoUltimaLectura().filas(), "solo la fila de huellas");
    }

    @Test
    void laVentanaEsLaMarcaMenosElSolape() throws Exception {
        lector.leer();                       // marca = 10:00:00
        avanzar(4);
        lector.leer();
        assertEquals(Instant.parse("2027-01-01T09:59:50Z"), base.desdePedidos.get(0));
        avanzar(4);
        lector.leer();                       // la marca nueva es la de la lectura anterior: 10:00:04
        assertEquals(Instant.parse("2027-01-01T09:59:54Z"), base.desdePedidos.get(1));
    }

    @Test
    void unGrupoQueSeConfirmoTardeConHoraAnteriorALaMarcaSeRecogeGraciasAlSolape() throws Exception {
        lector.leer();
        avanzar(5);
        // Una transacción que empezó hace 3 s (marca = ahora - 3 s) se confirma recién ahora, tras la lectura anterior.
        base.grupos.put("A", grupo("A", 7));
        base.marcas.put("A", base.ahora.minusSeconds(8));
        assertEquals(7, lector.leer().grupos().get("A").cuposLibres());
    }

    @Test
    void unGrupoNuevoOBorradoCambiaLaHuellaYHaceLecturaCompleta() throws Exception {
        lector.leer();
        avanzar(2);
        base.poner(grupo("C", 5));
        assertEquals(3, lector.leer().grupos().size());
        assertEquals("completa", lector.infoUltimaLectura().modo());
        assertTrue(lector.infoUltimaLectura().motivo().contains("grupos"));

        avanzar(2);
        base.borrar("B");
        FotoCatalogo foto = lector.leer();
        assertEquals(Set.of("A", "C"), foto.grupos().keySet());
        assertEquals("completa", lector.infoUltimaLectura().modo());

        avanzar(2);
        lector.leer();
        assertEquals("incremental", lector.infoUltimaLectura().modo(), "con la huella al día vuelve a lo incremental");
    }

    @Test
    void cambiarLosCreditosOElTopeHaceLecturaCompletaYSeVeEnLaFoto() throws Exception {
        lector.leer();
        avanzar(2);
        base.creditos.put("MAT", 4);
        FotoCatalogo foto = lector.leer();
        assertEquals(4, foto.creditos().get("MAT"));
        assertEquals("completa", lector.infoUltimaLectura().modo());
        assertTrue(lector.infoUltimaLectura().motivo().contains("créditos"));

        avanzar(2);
        base.maxCreditos = 25;
        assertEquals(25, lector.leer().maxCreditos());
        assertEquals("completa", lector.infoUltimaLectura().modo());
    }

    @Test
    void laLecturaCompletaPeriodicaAtrapaUnCambioSinMarca() throws Exception {
        lector.leer();
        avanzar(25);
        lector.leer();
        avanzar(10);
        // Alguien cambia el cupo sin actualizar la marca: la lectura incremental no lo ve...
        base.grupos.put("A", grupo("A", 1));
        assertEquals(10, lector.leer().grupos().get("A").cuposLibres());
        assertEquals("incremental", lector.infoUltimaLectura().modo());
        // ... pero al cumplirse el minuto, la lectura completa lo recoge.
        avanzar(30);
        assertEquals(1, lector.leer().grupos().get("A").cuposLibres());
        assertEquals("completa", lector.infoUltimaLectura().modo());
        assertEquals("lectura completa periódica", lector.infoUltimaLectura().motivo());
    }

    @Test
    void conCeroLaLecturaCompletaPeriodicaNuncaOcurre() throws Exception {
        lector = nuevo(Duration.ofSeconds(10), Duration.ZERO);
        lector.leer();
        for (int i = 0; i < 5; i++) {
            avanzar(3600);
            lector.leer();
            assertEquals("incremental", lector.infoUltimaLectura().modo());
        }
        assertEquals(1, base.lecturas.stream().filter("completa"::equals).count());
    }

    @Test
    void unGrupoQueSeVuelveInvalidoSaleDeLaFoto() throws Exception {
        lector.leer();
        avanzar(2);
        // El constructor de la fuente lo deja fuera de "grupos" pero sí en "idsLeidos": se simula con una lectura así.
        OrigenIncremental origen = new OrigenIncremental() {
            @Override
            public LecturaCompleta leerCompleta() {
                return base.leerCompleta();
            }

            @Override
            public LecturaCambios leerCambios(Instant desde) {
                return new LecturaCambios(Set.of("A"), Map.of(), base.ahora, base.huellas(), 2);
            }
        };
        LectorIncremental otro = new LectorIncremental(origen, new Reloj() {
            public Instant ahora() { return reloj; }
            public void dormir(Duration d) { }
        }, Duration.ofSeconds(10), Duration.ZERO);
        otro.leer();
        assertEquals(Set.of("B"), otro.leer().grupos().keySet());
    }

    @Test
    void conHuellaCadaSeisSegundosYCiclosDeDosSoloSeCalculaUnaDeCadaTres() throws Exception {
        ContadorDeHuellas contador = new ContadorDeHuellas();
        lector = nuevoConHuellaCada(Duration.ofSeconds(6), contador);
        lector.leer();                                    // primera lectura: completa, trae huellas
        for (int i = 0; i < 7; i++) {
            avanzar(2);
            lector.leer();
        }
        assertEquals(List.of(false, false, true, false, false, true, false), base.huellasPedidas);
        assertEquals(1 + 2, contador.calculadas, "la lectura completa y dos ciclos incrementales");
        assertEquals(5, contador.omitidas);
    }

    @Test
    void conHuellaCadaCeroSeCalculaEnTodosLosCiclos() throws Exception {
        ContadorDeHuellas contador = new ContadorDeHuellas();
        lector = nuevoConHuellaCada(Duration.ZERO, contador);
        lector.leer();
        for (int i = 0; i < 4; i++) {
            avanzar(2);
            lector.leer();
        }
        assertEquals(List.of(true, true, true, true), base.huellasPedidas);
        assertEquals(5, contador.calculadas);
        assertEquals(0, contador.omitidas);
    }

    @Test
    void laHuellaDependeDelTiempoNoDelNumeroDeCiclos() throws Exception {
        // Huella cada 10 s con ciclos de 0,5 s: se calcula cada 10 s (cada 20 ciclos), no cada 5 ciclos.
        ContadorDeHuellas contador = new ContadorDeHuellas();
        lector = nuevoConHuellaCada(Duration.ofSeconds(10), contador);
        lector.leer();
        for (int i = 0; i < 40; i++) {
            reloj = reloj.plusMillis(500);
            lector.leer();
        }
        assertEquals(2, contador.calculadas - 1, "a los 10 s y a los 20 s");
        assertEquals(38, contador.omitidas);
        // Con ciclos de 4 s (más largos que antes): se calcula en cada ciclo que ya pasó de 10 s (a los 12 s).
        contador = new ContadorDeHuellas();
        lector = nuevoConHuellaCada(Duration.ofSeconds(10), contador);
        lector.leer();
        for (int i = 0; i < 3; i++) {
            avanzar(4);
            lector.leer();
        }
        assertEquals(List.of(false, false, true), base.huellasPedidas.subList(base.huellasPedidas.size() - 3, base.huellasPedidas.size()));
    }

    @Test
    void unBorradoSoloSeVeAlTocarLaHuellaPeroUnCambioDeCupoSeVeEnElActo() throws Exception {
        lector = nuevoConHuellaCada(Duration.ofSeconds(6), Metricas.NINGUNA);
        lector.leer();
        avanzar(2);
        base.borrar("B");
        base.poner(grupo("A", 9));
        FotoCatalogo ciclo1 = lector.leer();              // sin huella: el cupo de A se ve, el borrado de B todavía no
        assertEquals(9, ciclo1.grupos().get("A").cuposLibres());
        assertTrue(ciclo1.grupos().containsKey("B"));
        assertEquals("incremental", lector.infoUltimaLectura().modo());
        avanzar(2);
        assertTrue(lector.leer().grupos().containsKey("B"));      // ciclo 2: tampoco
        avanzar(2);
        FotoCatalogo ciclo3 = lector.leer();              // ciclo 3: toca la huella, ve el borrado y lee todo
        assertEquals(Set.of("A"), ciclo3.grupos().keySet());
        assertEquals("completa", lector.infoUltimaLectura().modo());
    }

    @Test
    void laLecturaCompletaPeriodicaTopaElRetrasoDeLosCambiosQueSoloVeLaHuella() throws Exception {
        // Con una huella cada 1000 ciclos, el borrado igual se ve en la lectura completa de respaldo (cada 60 s).
        Reloj relojFalso = new Reloj() {
            public Instant ahora() { return reloj; }
            public void dormir(Duration d) { }
        };
        lector = new LectorIncremental(base, relojFalso, Duration.ofSeconds(10), Duration.ofSeconds(60), Duration.ofSeconds(2000));
        lector.leer();
        avanzar(2);
        base.borrar("B");
        assertTrue(lector.leer().grupos().containsKey("B"));
        avanzar(30);
        assertTrue(lector.leer().grupos().containsKey("B"));
        avanzar(30);
        assertEquals(Set.of("A"), lector.leer().grupos().keySet(), "a los 62 s entra la lectura completa de respaldo");
        assertEquals("lectura completa periódica", lector.infoUltimaLectura().motivo());
    }

    @Test
    void leerCompletoFuerzaLecturaCompletaYReiniciaLaMarca() throws Exception {
        lector.leer();
        avanzar(2);
        lector.leerCompleto();
        assertEquals("completa", lector.infoUltimaLectura().modo());
        assertEquals(List.of("completa", "completa"), base.lecturas);
    }
}
