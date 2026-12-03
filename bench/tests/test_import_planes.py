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
