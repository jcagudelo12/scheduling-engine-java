#!/usr/bin/env python3
"""Prototipo: importa los planes de estudio (materias, creditos, nivel) de los programas del ITM.

Fuente: informacion publica de https://www.itm.edu.co (cada programa publica su "malla curricular" en PDF).
Lee la guia en bench/itm/README.md. Resumen de los pasos:

  1. sitemap -> URL de cada programa           2. pagina del programa -> enlace "Descargar Malla Curricular"
  3. descarga del PDF (cache local)            4. lectura del PDF por coordenadas (pdfplumber)
  5. validacion contra los totales del pie     6. escritura de bench/itm/planes.json

Uso rapido (desde la raiz del repo, con el entorno virtual del README activado):
    python bench/itm/import_planes.py --programs ingenieria-de-sistemas,ciencias-ambientales
"""

import argparse
import datetime
import itertools
import json
import re
import statistics
import sys
import time
import unicodedata
from pathlib import Path

AQUI = Path(__file__).resolve().parent
CACHE = AQUI / "cache"
SALIDA = AQUI / "planes.json"
INTERMEDIO = AQUI / "digicert-global-g2-tls-rsa-sha256-2020-ca1.pem"

BASE = "https://www.itm.edu.co"
SITEMAP = BASE + "/page-sitemap.xml"
USER_AGENT = "sched-engine-research/0.1"
PAUSA_SEGUNDOS = 2.0
TIMEOUT = (10, 60)  # (conexion, lectura)

# Programas del prototipo (se decidio probar con pocos; ver README).
PROGRAMAS_PROTOTIPO = ["ingenieria-de-sistemas", "ciencias-ambientales", "tecnologia-en-sistemas-de-produccion"]

ROMANOS = {"I": 1, "II": 2, "III": 3, "IV": 4, "V": 5, "VI": 6, "VII": 7, "VIII": 8, "IX": 9, "X": 10,
           "XI": 11, "XII": 12}
ICONOS = {"X", "A"}  # marcas (requisito/tipo) que el PDF dibuja con letras normales
RE_ENTERO = re.compile(r"^\d+$")
RE_ICONO_FMX = re.compile(r"^FMX\d+$")


# ---------------------------------------------------------------------------------------------------------
# Utilidades de texto
# ---------------------------------------------------------------------------------------------------------

def normalizar(texto):
    """Minusculas, sin tildes ni signos, espacios colapsados: sirve para comparar nombres."""
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto) if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", sin_tildes.lower()).strip()


def limpiar(texto):
    return re.sub(r"\s+", " ", texto).strip()


# ---------------------------------------------------------------------------------------------------------
# Lectura del PDF: logica pura sobre palabras con coordenadas (diccionarios como los de pdfplumber)
# Cada palabra: {"text", "x0", "x1", "top", "bottom", "fontname"}
# ---------------------------------------------------------------------------------------------------------

def es_entero(p):
    return bool(RE_ENTERO.match(p["text"])) and "wingdings" not in p.get("fontname", "").lower()


def es_icono(p):
    """Marcas de prerrequisito/tipo. Ojo: 'A' en negrita es la palabra 'A' de un nombre ('INTRODUCCION A LA ...')."""
    t = p["text"]
    fuente = p.get("fontname", "").lower()
    return "wingdings" in fuente or (t in ICONOS and "bold" not in fuente) or bool(RE_ICONO_FMX.match(t)) \
        or not t.strip()


def agrupar(valores, tol):
    """Agrupa numeros ordenados en cadena: un valor entra al grupo si esta a <= tol del anterior."""
    grupos = []
    for v in sorted(valores):
        if grupos and v - grupos[-1][-1] <= tol:
            grupos[-1].append(v)
        else:
            grupos.append([v])
    return grupos


def ordenar_por_filas(palabras, tol=1.0):
    """Ordena por fila (tops cercanos = misma fila) y dentro de la fila de izquierda a derecha."""
    if not palabras:
        return []
    filas = []
    for p in sorted(palabras, key=lambda p: p["top"]):
        if filas and p["top"] - filas[-1][-1]["top"] <= tol:
            filas[-1].append(p)
        else:
            filas.append([p])
    return [p for fila in filas for p in sorted(fila, key=lambda p: p["x0"])]


def encontrar_encabezados(palabras):
    """Busca 'Nivel I', 'NIVEL II'... y devuelve [{'nivel', 'xc', 'top', 'bottom'}] ordenado por x."""
    res = []
    for p in palabras:
        if p["text"].lower() != "nivel":
            continue
        sig = [q for q in palabras if abs(q["top"] - p["top"]) < 1.5 and 0 <= q["x0"] - p["x1"] < 4
               and q["text"].upper() in ROMANOS]
        if not sig:
            continue
        q = min(sig, key=lambda q: q["x0"])
        res.append({"nivel": ROMANOS[q["text"].upper()], "xc": (p["x0"] + q["x1"]) / 2,
                    "top": p["top"], "bottom": max(p["bottom"], q["bottom"])})
    return sorted(res, key=lambda h: h["xc"])


def limites_columnas(encabezados):
    """Un rango [izq, der) por nivel: el punto medio entre encabezados vecinos."""
    centros = [h["xc"] for h in encabezados]
    paso = statistics.median([b - a for a, b in zip(centros, centros[1:])]) if len(centros) > 1 else 100
    lim = []
    for i, c in enumerate(centros):
        izq = (centros[i - 1] + c) / 2 if i > 0 else c - paso / 2
        der = (c + centros[i + 1]) / 2 if i < len(centros) - 1 else c + paso / 2
        lim.append((izq, der))
    return lim


def columna_de(p, limites):
    xc = (p["x0"] + p["x1"]) / 2
    for i, (izq, der) in enumerate(limites):
        if izq <= xc < der:
            return i
    return None


def ordenar_enteros(enteros):
    """Orden de lectura de los numeros de un recuadro: por fila (tolerancia 1 pt) y de izquierda a derecha.
    En el PDF los creditos a veces quedan unos puntos mas abajo que las horas, pero siempre entre ellas y los totales."""
    return ordenar_por_filas(enteros, tol=1.0)


def encontrar_pie(enteros_por_col):
    """Fila 'Horas / Creditos / Totales' del pie: la fila de numeros mas baja que aparece en TODAS las columnas.
    Devuelve (top de la fila de arriba, top de la fila de abajo) o None."""
    n = len(enteros_por_col)
    candidatos = []
    for tops in (agrupar([e["top"] for e in col], 1.0) for col in enteros_por_col):
        candidatos.append([g for g in tops if len(g) >= 2])
    # una fila es "comun" si todas las columnas tienen un grupo (>=2 numeros) en el mismo top (+-1.5)
    comunes = []
    for g0 in (candidatos[0] if candidatos else []):
        t0 = statistics.mean(g0)
        if all(any(abs(statistics.mean(g) - t0) <= 1.5 for g in cand) for cand in candidatos[1:]):
            comunes.append(t0)
    if not comunes or not n:
        return None
    # el pie tiene dos filas con >= 2 numeros por columna (horas arriba, totales abajo): arrancamos en la de arriba
    comunes.sort()
    abajo = top = comunes[-1]
    for t in reversed(comunes[:-1]):
        if top - t <= 12:
            top = t
    return top, abajo


def es_coherente(v):
    """5 numeros coherentes: totales = 16 semanas x horas semanales, y horas semanales = 3 x creditos."""
    return v[3] == 16 * v[0] and v[4] == 16 * v[1] and v[0] + v[1] == 3 * v[2]


def leer_caja(enteros):
    """De los 5 numeros de un recuadro (h. presenciales, h. independientes, creditos, total pres., total indep.)
    devuelve (dict, error|None, aviso|None). Si sobran numeros (glifos sueltos del PDF) se queda con los 5
    que cumplen la aritmetica de arriba."""
    vals = [int(e["text"]) for e in ordenar_enteros(enteros)]
    aviso = None
    if len(vals) > 5:
        for idx in itertools.combinations(range(len(vals)), 5):
            if es_coherente([vals[i] for i in idx]):
                aviso = f"se ignoraron numeros sueltos del PDF: {vals}"
                vals = [vals[i] for i in idx]
                break
    if len(vals) != 5:
        return None, f"se esperaban 5 numeros (horas, creditos, totales) y hay {len(vals)}: {vals}", None
    return {"horas_presenciales": vals[0], "horas_independientes": vals[1], "creditos": vals[2]}, None, aviso


def parsear_columna(palabras_col, tope_inferior):
    """Agrupa las palabras de una columna en recuadros: primero el nombre (1-3 lineas) y despues sus numeros.
    Devuelve (materias, sin_creditos, problemas, avisos). 'sin_creditos' son recuadros solo con texto (Requisitos de Grado)."""
    # el rotulo "Horas / Creditos" del pie queda unos pt encima de sus numeros: se descarta
    util = [p for p in palabras_col if p["top"] < tope_inferior - 3 and not es_icono(p)
            and not (p["text"] in ("Horas", "Créditos") and p["top"] > tope_inferior - 15)]
    recuadros = []  # cada uno: {"nombre": [palabras], "enteros": [palabras]}
    actual = None
    for p in sorted(util, key=lambda p: (round(p["top"], 1), p["x0"])):
        if es_entero(p):
            if actual is None:
                continue  # numero suelto sin nombre encima: no es de una materia
            actual["enteros"].append(p)
        else:
            if actual is None or actual["enteros"]:
                actual = {"nombre": [], "enteros": []}
                recuadros.append(actual)
            actual["nombre"].append(p)
    materias, sin_creditos, problemas, avisos = [], [], [], []
    for r in recuadros:
        nombre = nombre_de(r["nombre"])
        if not r["enteros"]:
            sin_creditos.append(nombre)
            continue
        datos, err, aviso = leer_caja(r["enteros"])
        if aviso:
            avisos.append(f"'{nombre}': {aviso}")
        if err:
            problemas.append(f"'{nombre}': {err}")
            continue
        materias.append({"nombre": nombre, "nombre_normalizado": normalizar(nombre), **datos})
    return materias, sin_creditos, problemas, avisos


def nombre_de(palabras):
    """Une las lineas del nombre (por fila, de izquierda a derecha) en una sola cadena."""
    return limpiar(" ".join(p["text"] for p in ordenar_por_filas(palabras, tol=1.5)))


def leer_cabecera(palabras):
    """Filas 'Nombre del Programa X  Pensum N  Fecha F'. Devuelve (nombre, pensum, fecha, propedeutico|None)."""
    filas = []
    for p in palabras:
        if p["text"] == "Nombre":
            fila = sorted((q for q in palabras if abs(q["top"] - p["top"]) < 3), key=lambda q: q["x0"])
            textos = [q["text"].rstrip(":") for q in fila]
            if "Programa" not in textos or "Pensum" not in textos:
                continue
            i_prog, i_pen = textos.index("Programa"), textos.index("Pensum")
            nombre = limpiar(" ".join(textos[i_prog + 1:i_pen]))
            pensum = textos[i_pen + 1] if i_pen + 1 < len(textos) else None
            fecha = limpiar(" ".join(textos[textos.index("Fecha") + 1:])) if "Fecha" in textos else None
            filas.append((p["top"], nombre, pensum, fecha))
    filas.sort()
    principal, propedeutico = None, None
    for _, nombre, pensum, fecha in filas:
        if normalizar(nombre).startswith("propedeutico"):
            propedeutico = limpiar(re.sub(r"^\S+\s*:?\s*", "", nombre))
        elif principal is None:
            principal = (nombre, pensum, fecha)
    if principal is None:
        return None, None, None, propedeutico
    return principal[0], principal[1], principal[2], propedeutico


def parsear_palabras(palabras):
    """Lee una pagina de malla ya convertida en palabras con coordenadas y valida contra el pie."""
    nombre, pensum, fecha, propedeutico = leer_cabecera(palabras)
    resultado = {"nombre_en_pdf": nombre, "pensum": pensum, "fecha_pensum": fecha or None,
                 "propedeutico": propedeutico, "niveles": [], "problemas": [], "avisos": []}
    enc = encontrar_encabezados(palabras)
    if not enc:
        resultado["problemas"].append("no se encontraron encabezados 'Nivel ...' en el PDF")
        return resultado
    limites = limites_columnas(enc)
    base = max(h["bottom"] for h in enc)
    por_col = [[] for _ in enc]
    for p in palabras:
        if p["top"] > base - 0.5:
            c = columna_de(p, limites)
            if c is not None:
                por_col[c].append(p)
    enteros_col = [[p for p in col if es_entero(p)] for col in por_col]
    pie_filas = encontrar_pie(enteros_col)
    if pie_filas is None:
        resultado["problemas"].append("no se encontro la fila de totales del pie (Horas/Creditos)")
        return resultado
    top_pie, fondo_pie = pie_filas

    for h, col, enteros in zip(enc, por_col, enteros_col):
        materias, sin_creditos, problemas, avisos = parsear_columna(col, top_pie)
        pie = [e for e in enteros if top_pie - 0.8 <= e["top"] <= fondo_pie + 1]
        creditos_pie = None
        if len(pie) == 5:
            creditos_pie = int(ordenar_enteros(pie)[2]["text"])
        else:
            problemas.append(f"el pie del nivel tiene {len(pie)} numeros (se esperaban 5)")
        suma = sum(m["creditos"] for m in materias)
        nivel = {"nivel": h["nivel"], "creditos_pie": creditos_pie, "creditos_materias": suma,
                 "materias": materias}
        if sin_creditos:
            nivel["sin_creditos"] = sin_creditos
        resultado["niveles"].append(nivel)
        if creditos_pie is not None and suma != creditos_pie:
            problemas.append(f"suma de creditos de las materias = {suma} y el pie dice {creditos_pie}")
        resultado["problemas"] += [f"Nivel {h['nivel']}: {t}" for t in problemas]
        resultado["avisos"] += [f"Nivel {h['nivel']}: {t}" for t in avisos]
        for m in materias:  # chequeo extra: 1 credito = 48 horas en el semestre de 16 semanas
            if (m["horas_presenciales"] + m["horas_independientes"]) != 3 * m["creditos"]:
                resultado["avisos"].append(
                    f"Nivel {h['nivel']}: '{m['nombre']}' tiene {m['horas_presenciales']}+"
                    f"{m['horas_independientes']} horas/semana y {m['creditos']} creditos (no cumple horas = 3 x creditos)")
    niveles_pie = [n["creditos_pie"] for n in resultado["niveles"] if n["creditos_pie"] is not None]
    resultado["creditos_totales_pie"] = sum(niveles_pie)
    resultado["creditos_totales_materias"] = sum(n["creditos_materias"] for n in resultado["niveles"])
    resultado["numero_materias"] = sum(len(n["materias"]) for n in resultado["niveles"])
    return resultado


def parsear_pdf(ruta):
    import pdfplumber  # import perezoso: las pruebas de logica pura no lo necesitan
    with pdfplumber.open(str(ruta)) as pdf:
        pagina = pdf.pages[0]
        # y_tolerance bajo: las lineas de un nombre multilinea estan muy juntas y no deben mezclarse
        palabras = pagina.extract_words(extra_attrs=["fontname", "size"], y_tolerance=1.5)
        paginas = len(pdf.pages)
    res = parsear_palabras(palabras)
    if paginas > 1:
        res["avisos"].append(f"el PDF tiene {paginas} paginas; solo se leyo la primera")
    return res


# ---------------------------------------------------------------------------------------------------------
# Red: descarga cortes, con cache y certificado intermedio
# ---------------------------------------------------------------------------------------------------------

class Cliente:
    """Descarga con cache en disco, 1 peticion a la vez y >= 2 s entre peticiones. Nunca desactiva la verificacion TLS."""

    def __init__(self, refrescar=False):
        import requests
        self.refrescar = refrescar
        self.peticiones = 0
        self._ultima = 0.0
        self.sesion = requests.Session()
        self.sesion.headers["User-Agent"] = USER_AGENT
        self.sesion.verify = str(self._bundle())

    @staticmethod
    def _bundle():
        """Raices de certifi + el intermedio que el servidor del ITM no envia."""
        import certifi
        CACHE.mkdir(parents=True, exist_ok=True)
        ruta = CACHE / "ca-bundle.pem"
        ruta.write_text(Path(certifi.where()).read_text() + "\n" + INTERMEDIO.read_text())
        return ruta

    def obtener(self, url, destino, binario=False):
        """Devuelve el contenido de `url`, usando el archivo `destino` como cache."""
        if destino.exists() and not self.refrescar:
            return destino.read_bytes() if binario else destino.read_text(encoding="utf-8")
        espera = PAUSA_SEGUNDOS - (time.monotonic() - self._ultima)
        if espera > 0:
            time.sleep(espera)
        self.peticiones += 1
        print(f"  GET {url}", file=sys.stderr)
        resp = self.sesion.get(url, timeout=TIMEOUT)
        self._ultima = time.monotonic()
        resp.raise_for_status()
        destino.parent.mkdir(parents=True, exist_ok=True)
        destino.write_bytes(resp.content)
        return resp.content if binario else resp.text


def urls_de_programas(xml):
    patron = r"<loc>(https://www\.itm\.edu\.co/aspirante-pregrado/(?:programas-profesionales|tecnologias)/([^/<]+)/)</loc>"
    return {slug: url for url, slug in re.findall(patron, xml)}


def encontrar_enlace_malla(html):
    """URL del PDF de la malla en la pagina de un programa, o None."""
    for m in re.finditer(r'<a\b[^>]*href="([^"]+\.pdf)"[^>]*>(.*?)</a>', html, re.S | re.I):
        texto = re.sub(r"<[^>]+>", "", m.group(2))
        if "malla" in texto.lower() or "malla" in m.group(1).lower():
            return re.sub(r"(?<!:)/{2,}", "/", m.group(1))
    return None


def titulo_de_pagina(html):
    m = re.search(r"<title>(.*?)</title>", html, re.S)
    if not m:
        return None
    import html as h
    return limpiar(h.unescape(m.group(1)).split("–")[0])


def procesar_programa(cliente, slug, url_pagina):
    pagina = cliente.obtener(url_pagina, CACHE / "paginas" / f"{slug}.html")
    pdf_url = encontrar_enlace_malla(pagina)
    base = {"slug": slug, "nombre": titulo_de_pagina(pagina), "pagina_url": url_pagina, "pdf_url": pdf_url}
    if not pdf_url:
        return {**base, "validado": False, "problemas": ["la pagina no tiene enlace de malla curricular"],
                "niveles": []}
    ruta_pdf = CACHE / "pdf" / pdf_url.rsplit("/", 1)[-1]
    cliente.obtener(pdf_url, ruta_pdf, binario=True)
    r = parsear_pdf(ruta_pdf)
    problemas = r["problemas"]
    avisos = r["avisos"]
    if not r["nombre_en_pdf"] or not r["pensum"]:
        avisos.append("no se pudo leer el nombre o el numero de pensum de la cabecera del PDF")
    if not r["fecha_pensum"]:
        avisos.append("el PDF no trae legible la fecha del pensum")
    if base["nombre"] and r["nombre_en_pdf"] and normalizar(base["nombre"]) != normalizar(r["nombre_en_pdf"]):
        avisos.append(f"el PDF es la malla de '{r['nombre_en_pdf']}' (la pagina es '{base['nombre']}'): "
                      "los programas propedeuticos comparten la malla de su ingenieria")
    return {**base, "nombre_en_pdf": r["nombre_en_pdf"], "pensum": r["pensum"], "fecha_pensum": r["fecha_pensum"],
            "propedeutico": r["propedeutico"], "validado": not problemas and bool(r["niveles"]),
            "problemas": problemas, "avisos": avisos,
            "numero_materias": r.get("numero_materias", 0),
            "creditos_totales_pie": r.get("creditos_totales_pie"),
            "creditos_totales_materias": r.get("creditos_totales_materias"), "niveles": r["niveles"]}


def main(argv=None):
    ap = argparse.ArgumentParser(description="Prototipo: importa mallas curriculares publicas del ITM.")
    ap.add_argument("--programs", default=",".join(PROGRAMAS_PROTOTIPO),
                    help="slugs separados por coma (el final de la URL de cada programa)")
    ap.add_argument("--all", action="store_true", help="todos los programas del sitemap (necesita --yes-all)")
    ap.add_argument("--yes-all", action="store_true", help="confirma que de verdad quieres recorrer todos")
    ap.add_argument("--refresh", action="store_true", help="vuelve a descargar aunque este en cache")
    ap.add_argument("--out", default=str(SALIDA), help="archivo de salida (por defecto bench/itm/planes.json)")
    args = ap.parse_args(argv)

    if args.all:
        print("AVISO: --all recorre unos 37 programas (>= 74 peticiones al sitio publico del ITM).", file=sys.stderr)
        if not args.yes_all:
            print("Es solo un prototipo. Si de verdad quieres hacerlo, agrega --yes-all.", file=sys.stderr)
            return 2

    cliente = Cliente(refrescar=args.refresh)
    todos = urls_de_programas(cliente.obtener(SITEMAP, CACHE / "page-sitemap.xml"))
    slugs = sorted(todos) if args.all else [s.strip() for s in args.programs.split(",") if s.strip()]
    faltan = [s for s in slugs if s not in todos]
    if faltan:
        print(f"Programas que no estan en el sitemap: {', '.join(faltan)}", file=sys.stderr)
        return 1

    programas = []
    for slug in slugs:
        print(f"* {slug}", file=sys.stderr)
        p = procesar_programa(cliente, slug, todos[slug])
        programas.append(p)
        estado = "OK" if p["validado"] else "CON PROBLEMAS"
        print(f"  {estado}: {p.get('numero_materias', 0)} materias, creditos {p.get('creditos_totales_materias')} "
              f"(pie {p.get('creditos_totales_pie')})", file=sys.stderr)
        for t in p["problemas"]:
            print(f"    - {t}", file=sys.stderr)

    salida = {"fuente": f"{BASE}/aspirante-pregrado/ (paginas de programa y PDF 'Descargar Malla Curricular'); informacion publica",
              "generado": datetime.date.today().isoformat(), "programas": programas}
    Path(args.out).write_text(json.dumps(salida, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Escrito {args.out} ({cliente.peticiones} peticiones HTTP)", file=sys.stderr)
    return 0 if all(p["validado"] for p in programas) else 3


if __name__ == "__main__":
    sys.exit(main())
