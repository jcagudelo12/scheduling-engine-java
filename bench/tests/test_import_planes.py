"""Pruebas del importador de planes del ITM (bench/itm/import_planes.py).

La logica de recuadros/columnas se prueba con palabras sinteticas (diccionarios como los de pdfplumber), sin PDFs.
Las pruebas con PDFs reales se saltan si el PDF no esta en bench/itm/cache/pdf (no se versionan los PDFs del ITM).
Se corren con: python3 -m pytest bench/tests
"""

import sys
from pathlib import Path

import pytest

ITM = Path(__file__).resolve().parents[1] / "itm"
sys.path.insert(0, str(ITM))

import import_planes as ip  # noqa: E402

COLUMNAS = [60, 160, 260]  # centro (x) de cada nivel


def w(texto, x, top, fuente="Calibri"):
    return {"text": texto, "x0": x, "x1": x + 3 * len(texto), "top": top, "bottom": top + 4, "fontname": fuente}


def encabezados():
    out = []
    for i, xc in enumerate(COLUMNAS):
        out += [w("NIVEL", xc - 10, 10, "Calibri-Bold"), w(["I", "II", "III"][i], xc + 6, 10, "Calibri-Bold")]
    return out


def caja(x, top, nombre, h, hi, cred, extra=()):
    """Un recuadro: nombre (lineas), fila de horas, creditos (un poco mas abajo), fila de totales."""
    pal = [w(t, x, top + 5 * i, "Calibri-Bold") for i, t in enumerate(nombre)]
    y = top + 5 * len(nombre) + 2
    pal += [w(str(h), x, y), w(str(hi), x + 15, y), w(str(cred), x + 31, y + 2),
            w(str(h * 16), x, y + 5), w(str(hi * 16), x + 15, y + 5)]
    return pal + list(extra)


def pie(x, top, h, hi, cred):
    return [w(str(h), x, top), w(str(hi), x + 15, top), w(str(cred), x + 31, top + 2),
            w(str(h * 16), x, top + 5), w(str(hi * 16), x + 15, top + 5)]


def plano(creditos_pie=(6, 3, 5)):
    """3 niveles: el 1 con 2 materias de 3 creditos; el 2 con una de 3; el 3 con una de 3 y una de 2."""
    pal = encabezados()
    pal += caja(40, 30, ["MATEMÁTICAS", "BÁSICAS"], 4, 5, 3)
    pal += caja(40, 80, ["INTRODUCCIÓN", "A", "LA", "INFORMÁTICA"], 4, 5, 3)
    pal += caja(140, 30, ["CÁLCULO"], 4, 5, 3, extra=[w("p", 170, 26, "Wingdings 3"), w("X", 160, 26)])
    pal += caja(240, 30, ["FÍSICA"], 4, 5, 3)
    pal += caja(240, 80, ["INGLÉS", "I"], 4, 2, 2)
    # pie: rotulo "Horas Creditos" unos puntos encima de los numeros
    for x, (h, hi, c) in zip([40, 140, 240], [(8, 10, creditos_pie[0]), (4, 5, creditos_pie[1]),
                                              (8, 7, creditos_pie[2])]):
        pal += [w("Horas", x, 140), w("Créditos", x + 20, 140)] + pie(x, 146, h, hi, c)
    return pal


# --- utilidades --------------------------------------------------------------------------------------

def test_normalizar_quita_tildes_y_signos():
    assert ip.normalizar("  Cálculo   Diferencial  ") == "calculo diferencial"
    assert ip.normalizar("Trabajo de Grado - Ingeniería") == "trabajo de grado ingenieria"


def test_agrupar_en_cadena():
    assert ip.agrupar([1.0, 1.5, 9.0, 9.4, 20], 1.0) == [[1.0, 1.5], [9.0, 9.4], [20]]


def test_enlace_de_malla_toma_el_pdf_de_la_malla_y_corrige_dobles_barras():
    html = ('<a href="https://www.itm.edu.co//wp-content/uploads/legales/terminos.pdf">Términos</a>'
            '<a style="x" href="https://www.itm.edu.co//wp-content/uploads/2026/Malla-X.pdf" target="_blank">'
            '<span>Descargar Malla Curricular</span></a>')
    assert ip.encontrar_enlace_malla(html) == "https://www.itm.edu.co/wp-content/uploads/2026/Malla-X.pdf"
    assert ip.encontrar_enlace_malla("<a href='a.pdf'>x</a>") is None


def test_urls_de_programas_del_sitemap():
    xml = ("<loc>https://www.itm.edu.co/aspirante-pregrado/programas-profesionales/biologia/</loc>"
           "<loc>https://www.itm.edu.co/aspirante-pregrado/tecnologias/tecnologia-en-x/</loc>"
           "<loc>https://www.itm.edu.co/otra-cosa/</loc>")
    assert set(ip.urls_de_programas(xml)) == {"biologia", "tecnologia-en-x"}


# --- columnas y recuadros ----------------------------------------------------------------------------

def test_encabezados_y_limites_de_columnas():
    enc = ip.encontrar_encabezados(encabezados())
    assert [h["nivel"] for h in enc] == [1, 2, 3]
    lim = ip.limites_columnas(enc)
    assert ip.columna_de(w("x", 45, 50), lim) == 0
    assert ip.columna_de(w("x", 150, 50), lim) == 1
    assert ip.columna_de(w("x", 250, 50), lim) == 2


def test_leer_caja_cinco_numeros():
    nums = [w(str(n), 10 + 10 * i, 50 + (2 if i == 2 else 0) + (5 if i > 2 else 0)) for i, n in enumerate([4, 5, 3, 64, 80])]
    datos, err, aviso = ip.leer_caja(nums)
    assert err is None and aviso is None
    assert datos == {"horas_presenciales": 4, "horas_independientes": 5, "creditos": 3}


def test_leer_caja_descarta_numero_suelto_si_hay_coherencia():
    nums = [w(str(n), 10 + 10 * i, 50 + i) for i, n in enumerate([4, 5, 3, 64, 80, 6])]
    datos, err, aviso = ip.leer_caja(nums)
    assert err is None and datos["creditos"] == 3 and "sueltos" in aviso


def test_leer_caja_error_si_faltan_numeros():
    datos, err, _ = ip.leer_caja([w("4", 1, 1), w("5", 5, 1)])
    assert datos is None and "5 numeros" in err


def test_nombre_multilinea_con_a_en_negrita_no_es_icono():
    resultado = ip.parsear_palabras(plano())
    nombres = [m["nombre"] for n in resultado["niveles"] for m in n["materias"]]
    assert "MATEMÁTICAS BÁSICAS" in nombres
    assert "INTRODUCCIÓN A LA INFORMÁTICA" in nombres  # la "A" en negrita es palabra, no icono
    assert "INGLÉS I" in nombres


def test_iconos_no_se_confunden_con_creditos():
    resultado = ip.parsear_palabras(plano())
    calculo = resultado["niveles"][1]["materias"]
    assert [m["nombre"] for m in calculo] == ["CÁLCULO"] and calculo[0]["creditos"] == 3


def test_caja_sin_numeros_va_a_sin_creditos():
    pal = plano() + [w("Requisitos", 140, 90, "Calibri-Bold"), w("de", 160, 90, "Calibri-Bold"),
                     w("Grado", 170, 95, "Calibri-Bold")]
    nivel2 = ip.parsear_palabras(pal)["niveles"][1]
    assert nivel2["sin_creditos"] == ["Requisitos de Grado"] and len(nivel2["materias"]) == 1


# --- validacion contra el pie ------------------------------------------------------------------------

def test_plan_valido_cuando_la_suma_coincide_con_el_pie():
    r = ip.parsear_palabras(plano())
    assert r["problemas"] == []
    assert [n["creditos_pie"] for n in r["niveles"]] == [6, 3, 5]
    assert [n["creditos_materias"] for n in r["niveles"]] == [6, 3, 5]
    assert r["creditos_totales_materias"] == r["creditos_totales_pie"] == 14
    assert r["numero_materias"] == 5


def test_descuadre_con_el_pie_se_reporta():
    r = ip.parsear_palabras(plano(creditos_pie=(6, 4, 5)))
    assert len(r["problemas"]) == 1
    assert "Nivel 2" in r["problemas"][0] and "pie dice 4" in r["problemas"][0]


def test_sin_encabezados_es_un_problema():
    assert ip.parsear_palabras([w("hola", 1, 1)])["problemas"]


# --- reglas nuevas: encabezados, recuadros raros, pie, resumen --------------------------------------

def test_encabezados_semestre_con_numeros_arabigos():
    pal = []
    for i, xc in enumerate(COLUMNAS):
        pal += [w("Semestre", xc - 12, 10), w(str(i + 1), xc + 14, 10)]
    pal += [w("Semestre", 400, 300), w("2", 428, 300)]  # un 'Semestre 2' suelto en otra fila no cuenta
    resto = [p for p in plano() if p["top"] != 10]  # el plano sin sus encabezados 'NIVEL ...'
    r = ip.parsear_palabras(pal + resto)
    assert [n["nivel"] for n in r["niveles"]] == [1, 2, 3] and r["problemas"] == []


def test_caja_de_cero_creditos_o_con_pocos_numeros_no_es_problema():
    pal = plano()
    pal += [w("Deporte", 140, 100, "Calibri-Bold"), w("0", 140, 108), w("0", 155, 108), w("0", 170, 110)]
    pal += [w("Nota", 240, 110, "Calibri-Bold"), w("54%", 240, 117), w("16", 260, 117)]  # leyenda: 1 numero + texto
    r = ip.parsear_palabras(pal)
    assert r["problemas"] == []
    assert r["niveles"][1]["sin_creditos"] == ["Deporte"]
    assert r["niveles"][2]["ignorados"] == ["Nota 54% [16]"]
    assert r["creditos_totales_materias"] == 14


def test_leer_caja_deduce_creditos_si_el_pdf_no_los_trae():
    nums = [w(str(n), 10 + 10 * i, 50 + (5 if i > 1 else 0)) for i, n in enumerate([2, 4, 32, 64])]
    datos, err, aviso = ip.leer_caja(nums)
    assert err is None and datos["creditos"] == 2 and "dedujeron" in aviso
    # cuatro numeros que no cuadran (32 != 16 x 3): no se adivina
    malos = [w(str(n), 10 + 10 * i, 50) for i, n in enumerate([3, 4, 32, 64])]
    assert ip.leer_caja(malos)[0] is None


def test_leer_caja_ignora_codigos_largos_y_reordena_si_hay_una_sola_lectura():
    nums = [w(str(n), 10 + 10 * i, 50) for i, n in enumerate([670304032, 4, 5, 64, 80, 3])]
    datos, err, aviso = ip.leer_caja(nums)
    assert err is None and datos == {"horas_presenciales": 4, "horas_independientes": 5, "creditos": 3}
    assert "reordenaron" in aviso


def test_leer_caja_tolera_total_independiente_mal_digitado():
    nums = [w(str(n), 10 + 10 * i, 50) for i, n in enumerate([8, 4, 5, 3, 64, 32])]  # 8 = glifo suelto
    datos, err, _ = ip.leer_caja(nums)
    assert err is None and datos["creditos"] == 3


def _pie(c, h=20, hi=28, t=None):
    t = t if t is not None else c
    return [w(str(v), 10 + 10 * i, 50) for i, v in enumerate([h, hi, t, 16 * h, 16 * hi])]


def test_leer_pie_corrige_solo_digito_sobrante():
    assert ip.leer_pie(_pie(16, t=169))[0] == 16          # 20+28 = 48 = 3 x 16 y 16 es prefijo de 169
    assert "prefijo" in ip.leer_pie(_pie(16, t=169))[2]
    assert ip.leer_pie(_pie(16, t=18))[0] == 18           # numero valido que discrepa: NO se corrige
    assert ip.leer_pie(_pie(16))[2] is None


def test_leer_pie_corto_de_tres_numeros():
    corto = [w(str(v), 10 + 10 * i, 50) for i, v in enumerate([20, 28, 16])]
    assert ip.leer_pie(corto)[0] == 16
    assert ip.leer_pie([w("20", 1, 1), w("28", 11, 1), w("15", 21, 1)])[0] is None


def test_total_del_programa_solo_con_numeros_pegados_a_total():
    pal = [w("TOTAL", 400, 500), w("2752", 440, 500), w("4096", 470, 500), w("144", 500, 500), w("100.00%", 520, 500)]
    assert ip.encontrar_total_programa(pal) == 144
    assert ip.encontrar_total_programa([w("Total", 1, 1), w("130", 40, 1), w("100%", 60, 1)]) == 130
    assert ip.encontrar_total_programa([w("Total", 1, 1), w("horas", 30, 1), w("semanales", 60, 1), w("36", 90, 1)]) is None


def test_normalizar_escala_de_un_lienzo_gigante():
    grandes = [{**p, "size": 4.6 * 3.6, "x0": p["x0"] * 3.6, "x1": p["x1"] * 3.6, "top": p["top"] * 3.6,
                "bottom": p["bottom"] * 3.6} for p in plano()]
    normales = ip.normalizar_escala(grandes)
    assert abs(normales[0]["top"] - plano()[0]["top"]) < 0.01
    assert ip.normalizar_escala([{**p, "size": 4.6} for p in plano()])[0]["top"] == plano()[0]["top"]  # ya normal
    assert ip.parsear_palabras(grandes)["problemas"] == []


def test_texto_vertical_no_parte_los_recuadros():
    letras = [w(c, 180, 40 + 2 * i) for i, c in enumerate("ABCDE")]
    assert ip.quitar_texto_vertical(letras) == []
    iconos = [w("X", 180, 40), w("X", 180, 90), w("X", 180, 140), w("X", 180, 190)]  # una por recuadro: se conservan
    assert len(ip.quitar_texto_vertical(iconos)) == 4
    r = ip.parsear_palabras(plano() + letras)
    assert r["problemas"] == [] and r["numero_materias"] == 5


def test_propedeuticas_no_cuentan_en_el_pie_del_nivel():
    pal = plano()
    pal += [w("COMPONENTE", 140, 112, "Calibri-Bold"), w("PROPÉDEUTICO", 190, 112, "Calibri-Bold")]
    pal += caja(140, 118, ["Propedéutica 1"], 4, 5, 3)
    r = ip.parsear_palabras(pal)
    assert r["problemas"] == []
    nivel2 = r["niveles"][1]
    assert [m["creditos"] for m in nivel2["materias"]] == [3] and nivel2["creditos_materias"] == 3
    assert [m["nombre"] for m in nivel2["propedeuticas"]] == ["Propedéutica 1"]
    assert r["creditos_totales_propedeuticas"] == 3 and r["validacion"] == "pie_por_nivel"


def test_validacion_indica_el_chequeo_usado():
    assert ip.parsear_palabras(plano())["validacion"] == "pie_por_nivel"
    assert ip.parsear_palabras(plano(creditos_pie=(6, 4, 5)))["validacion"] == "ninguna"


def test_mallas_compartidas_por_hash_y_resumen():
    progs = [{"slug": "a", "pdf_sha256": "x", "validado": True}, {"slug": "b", "pdf_sha256": "x", "validado": True},
             {"slug": "c", "pdf_sha256": "y", "validado": False},
             {"slug": "d", "validado": False, "sin_malla": "no hay enlace"}]
    ip.marcar_mallas_compartidas(progs)
    assert progs[0]["comparte_malla_con"] == ["b"] and progs[1]["comparte_malla_con"] == ["a"]
    assert "comparte_malla_con" not in progs[2] and "comparte_malla_con" not in progs[3]
    progs[0]["validacion"], progs[1]["validacion"] = "pie_por_nivel", "total_programa"
    assert ip.resumen(progs) == {"programas": 4, "validados": 2, "sin_validar": 1, "sin_malla": 1,
                                 "por_metodo": {"pie_por_nivel": 1, "total_programa": 1}}


def _con_total(total, creditos_pie=(6, 4, 5)):
    return plano(creditos_pie) + [w("TOTAL", 400, 500), w("2752", 440, 500), w("4096", 470, 500),
                                  w(str(total), 500, 500), w("100.00%", 520, 500)]


def test_pie_falla_pero_total_del_programa_coincide_valida_por_total():
    r = ip.parsear_palabras(_con_total(14))   # las materias suman 14; el pie del nivel 2 dice 4 (mal)
    assert r["validacion"] == "total_programa" and r["problemas"] == []
    assert any("El pie del nivel 2 dice 4 y las materias suman 3" in a and "total del programa (14)" in a
               for a in r["avisos"])


def test_pie_falla_y_total_del_programa_no_coincide_no_valida():
    r = ip.parsear_palabras(_con_total(13))
    assert r["validacion"] == "ninguna" and len(r["problemas"]) == 1


def test_pie_falla_sin_total_impreso_no_valida():
    r = ip.parsear_palabras(plano(creditos_pie=(6, 4, 5)))
    assert r["creditos_total_programa_pdf"] is None and r["validacion"] == "ninguna" and r["problemas"]


def test_offline_falla_si_algo_no_esta_en_la_cache(tmp_path):
    cliente = ip.Cliente(sin_red=True)
    assert cliente.sesion is None  # nunca se crea una sesion de red
    with pytest.raises(FileNotFoundError, match="offline"):
        cliente.obtener("https://example.invalid/x.pdf", tmp_path / "no-existe.pdf", binario=True)
    (tmp_path / "si.txt").write_text("hola", encoding="utf-8")
    assert cliente.obtener("https://example.invalid/si", tmp_path / "si.txt") == "hola"
    assert cliente.peticiones == 0


# --- PDFs reales (solo si estan en la cache local) ---------------------------------------------------

def _pdf(nombre):
    ruta = ITM / "cache" / "pdf" / nombre
    if not ruta.exists():
        pytest.skip(f"falta {ruta.name} en bench/itm/cache/pdf (corre bench/itm/import_planes.py)")
    pytest.importorskip("pdfplumber")
    return ruta


@pytest.mark.parametrize("pdf,niveles,creditos,materias", [
    ("Malla-Ingenieria-de-Sistemas-Pensum-52026.pdf", 10, 156, 55),
    ("Malla-Ciencias-Ambientales.pdf", 9, 119, 44),
    ("Malla-curricular-Tecnologia-en-Sistemas-de-Produccion.pdf", 5, 92, 35),
])
def test_pdf_real_valida_contra_el_pie(pdf, niveles, creditos, materias):
    r = ip.parsear_pdf(_pdf(pdf))
    assert r["problemas"] == []
    assert len(r["niveles"]) == niveles
    assert r["creditos_totales_pie"] == r["creditos_totales_materias"] == creditos
    assert r["numero_materias"] == materias


@pytest.mark.parametrize("pdf,creditos,materias", [
    ("Malla-Cine.pdf", 144, 59),                                   # pie '169' con digito sobrante; creditos deducidos
    ("Malla-Ingenieria-de-la-Calidad-Pensum-2_compressed.pdf", 151, 50),  # total indep. mal digitado
    ("Plan-de-Estudios-diseno__2026-2.pdf", 130, 52),              # lienzo gigante, pie con fila de creditos aparte
    ("Plan-Estudios-DisenoComunicacion-Interactiva.pdf", 130, 52), # pie corto + texto vertical
    ("Malla-Interpretacion-y-Traduccion-Lengua-de-Senas-Colombiana-espanol-Pensum-1_2025.pdf", 120, 40),  # 'Semestre N'
    ("Malla-Ing-Financiera-Pensum-1-y-Tecn-Analisis-Costos-pensum-12.pdf", 155, 52),  # propedeuticas aparte
])
def test_pdf_real_con_reglas_nuevas(pdf, creditos, materias):
    r = ip.parsear_pdf(_pdf(pdf))
    assert r["problemas"] == [] and r["validacion"] == "pie_por_nivel"
    assert r["creditos_totales_pie"] == r["creditos_totales_materias"] == creditos
    assert r["numero_materias"] == materias


def test_pdf_real_financiera_separa_las_propedeuticas():
    r = ip.parsear_pdf(_pdf("Malla-Ing-Financiera-Pensum-1-y-Tecn-Analisis-Costos-pensum-12.pdf"))
    assert r["creditos_totales_propedeuticas"] == 14 and r["creditos_total_programa_pdf"] == 169


@pytest.mark.parametrize("pdf,fragmento", [
    ("Malla-Artes-de-la-Grabacion-y-Produccion-Musical.pdf", "Nivel 10"),  # el pie (12) no cuadra con sus propias cajas (16)
])
def test_pdf_real_inconsistente_no_se_valida(pdf, fragmento):
    r = ip.parsear_pdf(_pdf(pdf))
    assert r["validacion"] == "ninguna" and any(fragmento in t for t in r["problemas"])


def test_pdf_real_fisica_se_valida_con_el_total_del_programa():
    # los pies de los niveles 2 a 5 omiten Ingles I-IV, pero el total impreso (144) coincide con las materias
    r = ip.parsear_pdf(_pdf("Malla_Fisica-2025.pdf"))
    assert r["validacion"] == "total_programa" and r["problemas"] == []
    assert r["creditos_totales_materias"] == r["creditos_total_programa_pdf"] == 144
    assert sum("se valido con el total del programa (144)" in a for a in r["avisos"]) == 4


# ---------------------------------------------------------------------------------------------------------
# Limpieza de los nombres de materia (ruido del PDF). Los ejemplos son nombres reales de los 37 PDFs.
# ---------------------------------------------------------------------------------------------------------

@pytest.mark.parametrize("crudo,esperado", [
    # prerrequisitos pegados delante y numero de caja + tipo detras
    ("28-29-32 Biotecnología de Alimentos (41) T-P", "Biotecnología de Alimentos"),
    ("13-16 -18 Fundamentos de Fisicoquímica para la CTA (27) T-P", "Fundamentos de Fisicoquímica para la CTA"),
    ("-23 Análisis Instrumental (29)", "Análisis Instrumental"),
    ("8,15 Bioquímica de Alimentos (22) T-P", "Bioquímica de Alimentos"),
    ("- Física Mecánica", "Física Mecánica"),
    ("Ciencia Tecnología y Sociedad (65) T", "Ciencia Tecnología y Sociedad"),
    ("Diplomado I (Empresarismo) (54)", "Diplomado I (Empresarismo)"),
    # codigos de la materia, marcas de nivel y letras sueltas de iconos
    ("Algoritmos y Programacion APR53", "Algoritmos y Programacion"),
    ("Cálculo Integral XRCI03 p", "Cálculo Integral"),
    ("Optativa III PC0P393", "Optativa III"),
    ("Electiva III X6", "Electiva III"),
    ("Electiva I ICEL132 n", "Electiva I"),
    ("Economía II l", "Economía II"),
    ("Ciencia, Tecnología y Sociedad X", "Ciencia, Tecnología y Sociedad"),
    ("ANIMACIÓN 3D N3", "ANIMACIÓN 3D"),
    ("Electiva I Código Créditos", "Electiva I"),
    ("Ética del contador X2 Prerrequisito", "Ética del contador"),
    ("Procedimiento y planeación tributaria I - X4 Prerrequisito", "Procedimiento y planeación tributaria I"),
    # iconos y simbolos
    ("Biofísica y Laboratorio ϖ", "Biofísica y Laboratorio"),
    ("Lingüística I - Fonética y Fonología ●", "Lingüística I - Fonética y Fonología"),
    ("Macroeconomía *", "Macroeconomía"),
    ("Matemáticas Básicas (cid:9)11", "Matemáticas Básicas"),
    # ligaduras rotas ("ti" perdida por la fuente)
    ("Elec va I N3", "Electiva I"),
    ("Opta va de fundamentación I N1", "Optativa de fundamentación I"),
    ("Ges ón del proyecto de diseño N2", "Gestión del proyecto de diseño"),
    ("Herramientas para el diseño de objetos grá fi cos N3", "Herramientas para el diseño de objetos gráficos"),
    ("Introducción a la informá ca N4", "Introducción a la informática"),
    # guiones y espacios
    ("Fotografía- Teoría de la Imagen PCFTI23", "Fotografía - Teoría de la Imagen"),
    ("Métodos y Técnicas de Investigación -Creación MICG82", "Métodos y Técnicas de Investigación - Creación"),
    ("Trabajo de grado –Profesional u", "Trabajo de grado - Profesional"),
    ("  Cálculo   Diferencial \n", "Cálculo Diferencial"),
    # nota al pie pegada a la caja
    ("*Las Optativas para la Línea Creación Artística se habilitan **Las Optativas para la Línea Historia y "
     "Teoría del Arte ***Las Optativas para la Línea Gestión Cultural se habilitan Optativa I", "Optativa I"),
])
def test_limpiar_nombre(crudo, esperado):
    assert ip.limpiar_nombre(crudo) == esperado


@pytest.mark.parametrize("legitimo", [
    "Inglés I", "Inglés VIII", "Optativa IV", "Electiva V", "Ciencia, Tecnología y Sociedad", "Representación CAD 2D",
    "Diseño y Desarrollo de Producto (PLM)", "Internet de las Cosas (IoT)", "CEPA-LAB III", "Introducción a la GTI+C",
    "Cinematografía I: Composición de la Imagen", "Trabajo de Grado - Ingeniería", "INTRODUCCIÓN A LA INFORMÁTICA",
])
def test_limpiar_nombre_no_toca_nombres_limpios(legitimo):
    assert ip.limpiar_nombre(legitimo) == legitimo
    assert ip.limpiar_nombre(ip.limpiar_nombre(legitimo)) == legitimo


@pytest.mark.parametrize("sin_nombre", ["N1", "T-P", "ϕ", "l"])
def test_limpiar_nombre_sin_nada_legible_devuelve_el_original(sin_nombre):
    assert ip.limpiar_nombre(sin_nombre) == sin_nombre


def test_limpiar_nombre_es_idempotente_sobre_los_nombres_versionados():
    import json
    datos = json.loads((ITM / "planes.json").read_text(encoding="utf-8"))
    nombres = {m["nombre"] for p in datos["programas"] for n in p["niveles"] for m in n["materias"]}
    assert nombres
    assert {n for n in nombres if ip.limpiar_nombre(n) != n} == set()


def test_parsear_columna_limpia_el_nombre_pero_no_los_numeros():
    palabras = caja(50, 30, ["Calculo", "Integral", "XRCI03", "p"], 3, 6, 3)
    materias, *_ = ip.parsear_columna(palabras, tope_inferior=500)
    assert [(m["nombre"], m["nombre_normalizado"], m["creditos"], m["horas_presenciales"]) for m in materias] == [
        ("Calculo Integral", "calculo integral", 3, 3)]
