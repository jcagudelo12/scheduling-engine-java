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
import hashlib
import itertools
import json
import re
import statistics
import sys
import time
import unicodedata
from collections import Counter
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
ROTULOS_NIVEL = {"nivel", "semestre"}  # el encabezado de cada columna: "Nivel IV" o "Semestre 4"
ICONOS = {"X", "A"}  # marcas (requisito/tipo) que el PDF dibuja con letras normales
TAMANO_NUMERO = 4.6  # pt: tamano tipico de los numeros de un recuadro
MAX_DIGITOS_NUMERO = 4  # un numero de recuadro tiene <= 4 cifras (3072 horas); mas cifras es un codigo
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


# Ruido que el PDF deja pegado a los nombres de materia. Cada regla sale de nombres reales de los 37 PDFs
# (ver bench/itm/README.md, "Limpieza de los nombres").
RE_CID = re.compile(r"\(cid:\d+\)\d*")                      # glifo sin texto: "Matematicas Basicas (cid:9)11"
RE_PREFIJO = re.compile(r"^(?:[-?]\s*|\d+(?:\s*[-,]\s*-?\d+)*\s+)")  # prerrequisitos pegados: "28-29 Legislacion"
RE_SUFIJO_PAGINA = re.compile(r"\s*\(\d+\)(?:\s+(?:T-P|T|P))?$")      # numero de caja y tipo: "(33) T-P"
RE_SUFIJO_NIVEL = re.compile(r"\s+N[1-9]$")                        # marca de nivel (Diseno): "ANIMACION 3D N3"
RE_SUFIJO_PRERREQUISITO = re.compile(r"\s+(?:X\d+\s+)?Prerrequisito$|\s+C[oó]digo(?:\s+Cr[eé]ditos)?$")
RE_SUFIJO_CODIGO = re.compile(r"\s+[A-Z][A-Z0-9]*\d$")             # codigo de la materia: "APR93", "XRCI03", "X6"
RE_SUFIJO_SIMBOLO = re.compile(r"\s*[●▪ϖϕσΔΣ*?]+$")  # iconos: ● ▪ ϖ ϕ σ Δ Σ * ?
RE_SUFIJO_LETRA = re.compile(r"\s+[a-z]$")                         # icono suelto: "Calculo Integral p", "Electiva I n"
RE_SUFIJO_X = re.compile(r"\s+X$")                                  # icono "X" (no es el numero romano si no sigue a uno)
RE_SUFIJO_GUION = re.compile(r"\s+[-\u2013]$")                      # guion que quedo colgando al quitar el prerrequisito
RE_PREFIJO_SIMBOLO = re.compile(r"^[●▪ϖϕσΔΣ*?]+\s*")
RE_NOTA_AL_PIE = re.compile(r"(?:\*|\bse habilitan\b|\bluego de aprobar\b).*?\s((?:Optativa|Electiva) [IVX]+)$")
# El PDF pierde la ligadura "ti" (y "fi") de algunas fuentes y deja un espacio en su lugar.
LIGADURAS_ROTAS = (
    ("Elec va", "Electiva"), ("Opta va", "Optativa"), ("Opta vo", "Optativo"), ("opta vo", "optativo"),
    ("Ges on", "Gestión"), ("Ges ón", "Gestión"), ("Disposi vos", "Dispositivos"),
    ("informá ca", "informática"), ("Inves gación", "Investigación"), ("comunica vas", "comunicativas"),
    ("Prác ca", "Práctica"), ("grá fi cos", "gráficos"),
)
RE_ROMANO = re.compile(r"^[IVX]+$")


def limpiar_nombre(texto):
    """Quita el ruido que el PDF pega al nombre de una materia: espacios dobles, prerrequisitos y numeros de caja
    delante o detras, codigos (`APR93`), iconos, marcas de nivel, ligaduras rotas, guiones mal espaciados.
    Si no queda nada que parezca un nombre, devuelve el texto original (solo con espacios colapsados)."""
    original = limpiar(texto)
    nombre = RE_CID.sub("", original)
    for roto, bueno in LIGADURAS_ROTAS:
        nombre = nombre.replace(roto, bueno)
    nota = RE_NOTA_AL_PIE.search(nombre)  # nota al pie pegada a la caja: "*Las Optativas ... Optativa I"
    if nota:
        nombre = nota.group(1)
    nombre = limpiar(nombre)
    anterior = None
    while anterior != nombre:  # cada regla puede dejar al descubierto otra marca
        anterior = nombre
        nombre = RE_PREFIJO.sub("", nombre)
        nombre = RE_PREFIJO_SIMBOLO.sub("", nombre)
        for regla in (RE_SUFIJO_PAGINA, RE_SUFIJO_NIVEL, RE_SUFIJO_PRERREQUISITO, RE_SUFIJO_SIMBOLO, RE_SUFIJO_GUION):
            nombre = regla.sub("", nombre)
        partes = nombre.split(" ")
        if len(partes) > 1 and RE_SUFIJO_CODIGO.search(nombre) and not RE_ROMANO.match(partes[-1]):
            nombre = RE_SUFIJO_CODIGO.sub("", nombre)
        elif len(partes) > 1 and RE_SUFIJO_LETRA.search(nombre):
            nombre = RE_SUFIJO_LETRA.sub("", nombre)
        elif len(partes) > 1 and RE_SUFIJO_X.search(nombre) and not RE_ROMANO.match(partes[-2]):
            nombre = RE_SUFIJO_X.sub("", nombre)
        nombre = limpiar(nombre)
    nombre = re.sub(r"\s+\)", ")", re.sub(r"\(\s+", "(", nombre))
    nombre = limpiar(re.sub(r"\s*[-\u2013]\s*", lambda m: " - " if " " in m.group(0) else "-", nombre))
    return nombre if re.search(r"[^\W\d_]{2}", nombre) else original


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


def numero_de_nivel(texto):
    """'IV' -> 4, '4' -> 4 (las mallas usan romanos o arabigos); None si no es un numero de nivel."""
    t = texto.upper()
    if t in ROMANOS:
        return ROMANOS[t]
    if RE_ENTERO.match(t) and 1 <= int(t) <= 14:
        return int(t)
    return None


def encontrar_encabezados(palabras):
    """Busca 'Nivel I', 'NIVEL II', 'Semestre 3'... y devuelve [{'nivel', 'xc', 'top', 'bottom'}] ordenado por x."""
    res = []
    for p in palabras:
        if p["text"].lower() not in ROTULOS_NIVEL:
            continue
        sig = [q for q in palabras if abs(q["top"] - p["top"]) < 1.5 and 0 <= q["x0"] - p["x1"] < 4
               and numero_de_nivel(q["text"]) is not None]
        if not sig:
            continue
        q = min(sig, key=lambda q: q["x0"])
        res.append({"nivel": numero_de_nivel(q["text"]), "xc": (p["x0"] + q["x1"]) / 2,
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


def normalizar_escala(palabras):
    """Algunas mallas se exportaron a un lienzo gigante (p. ej. 2346 x 3092 pt) y todas las tolerancias en puntos se
    quedan cortas. Si el numero tipico mide mas del doble de lo normal (~4-6 pt), se reescalan las coordenadas."""
    tamanos = [p["size"] for p in palabras if RE_ENTERO.match(p["text"]) and "size" in p]
    if not tamanos:
        return palabras
    mediana = statistics.median(tamanos)
    if mediana <= 2 * TAMANO_NUMERO:
        return palabras
    f = TAMANO_NUMERO / mediana
    return [{**p, "x0": p["x0"] * f, "x1": p["x1"] * f, "top": p["top"] * f, "bottom": p["bottom"] * f,
             "size": p["size"] * f} for p in palabras]


def quitar_texto_vertical(palabras):
    """Quita rotulos verticales ('UMBRAL DE VERIFICACION' escrito letra sobre letra): 4 o mas letras sueltas pegadas
    en vertical (misma x, separacion minima). Partian el recuadro de la materia por la mitad."""
    sueltas = [p for p in palabras if len(p["text"]) == 1 and not p["text"].isdigit()]
    fuera = set()
    for g in agrupar([p["x0"] for p in sueltas], 0.4):
        lo, hi = min(g), max(g)
        col = sorted((p for p in sueltas if lo <= p["x0"] <= hi), key=lambda p: p["top"])
        racha = [col[0]] if col else []
        for p in col[1:] + [None]:
            if p is not None and p["top"] - racha[-1]["top"] <= 3 * max(racha[-1].get("size", 4), 1):
                racha.append(p)
                continue
            if len(racha) >= 4:
                fuera.update(id(q) for q in racha)
            racha = [p] if p is not None else []
    return [p for p in palabras if id(p) not in fuera]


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
    # el pie tiene dos filas con >= 2 numeros por columna (horas arriba, totales abajo) y, en medio, la de creditos:
    # arrancamos en la fila 'comun' mas cercana a la de abajo cuya ventana deja exactamente 5 numeros en cada columna
    comunes.sort()
    abajo = comunes[-1]
    for t in reversed(comunes[:-1]):
        if abajo - t > 30:
            break
        if all(sum(1 for e in col if t - 0.8 <= e["top"] <= abajo + 1) == 5 for col in enteros_por_col):
            return t, abajo
    top = abajo
    for t in reversed(comunes[:-1]):
        if top - t <= 12:
            top = t
    return top, abajo


def es_coherente(v):
    """5 numeros coherentes: totales = 16 semanas x horas semanales, y horas semanales = 3 x creditos."""
    return v[3] == 16 * v[0] and v[4] == 16 * v[1] and v[0] + v[1] == 3 * v[2]


def es_coherente_basico(v):
    """Version tolerante: solo exige horas = 3 x creditos y total presencial = 16 x horas (el PDF a veces trae un
    total independiente mal digitado, p. ej. 32 en vez de 80)."""
    return v[3] == 16 * v[0] and v[0] + v[1] == 3 * v[2]


def leer_caja(enteros):
    """De los numeros de un recuadro (h. presenciales, h. independientes, creditos, total pres., total indep.)
    devuelve (dict, error|None, aviso|None).
    - Sobran numeros (glifos sueltos del PDF): se queda con los 5 que cumplen la aritmetica de arriba.
    - Faltan los creditos (4 numeros que cuadran): se deducen de las horas (creditos = (h. pres. + h. indep.) / 3)
      y se avisa; el pie del nivel confirma o desmiente despues la deduccion."""
    vals = [int(e["text"]) for e in ordenar_enteros(enteros) if len(e["text"]) <= MAX_DIGITOS_NUMERO]  # sin codigos
    aviso = None
    if len(vals) > 5:
        for coherente in (es_coherente, es_coherente_basico):
            for idx in itertools.combinations(range(len(vals)), 5):
                if coherente([vals[i] for i in idx]):
                    aviso = f"se ignoraron numeros sueltos del PDF: {vals}"
                    if coherente is es_coherente_basico and not es_coherente([vals[i] for i in idx]):
                        aviso += " (los totales del recuadro no cuadran con 16 x horas; se usan las horas y creditos)"
                    vals = [vals[i] for i in idx]
                    break
            if len(vals) == 5:
                break
    if len(vals) in (5, 6) and not (len(vals) == 5 and es_coherente_basico(vals)):
        # el orden de lectura puede venir cambiado (creditos debajo de los totales): se prueba cualquier orden y se
        # acepta solo si todas las asignaciones coherentes dan los mismos creditos (se queda la que menos mueve)
        sols = [(idx, [vals[i] for i in idx]) for idx in itertools.permutations(range(len(vals)), 5)
                if es_coherente([vals[i] for i in idx])]
        if sols and len({v[2] for _, v in sols}) == 1:
            sol = min(sols)[1]
            if len(vals) == 6 or sol != vals:
                aviso = f"se reordenaron los numeros del recuadro {vals} -> {sol}"
            vals = sol
    if len(vals) == 4 and vals[2] == 16 * vals[0] and vals[3] == 16 * vals[1] and (vals[0] + vals[1]) % 3 == 0:
        creditos = (vals[0] + vals[1]) // 3
        aviso = f"el PDF no trae los creditos del recuadro {vals}; se dedujeron de las horas: {creditos}"
        vals = [vals[0], vals[1], creditos, vals[2], vals[3]]
    if len(vals) != 5:
        return None, f"se esperaban 5 numeros (horas, creditos, totales) y hay {len(vals)}: {vals}", None
    return {"horas_presenciales": vals[0], "horas_independientes": vals[1], "creditos": vals[2]}, None, aviso


def parsear_columna(palabras_col, tope_inferior):
    """Agrupa las palabras de una columna en recuadros: primero el nombre (1-3 lineas) y despues sus numeros.
    Devuelve (materias, sin_creditos, ignorados, problemas, avisos).
    - 'sin_creditos': recuadros que valen 0 creditos (requisitos de grado, catedras): solo texto, o con todos sus numeros en 0.
    - 'ignorados': textos con 1-3 numeros sueltos que no son un recuadro de materia (notas al pie, porcentajes,
      leyendas). Si fueran una materia, el chequeo contra el pie del nivel lo delataria."""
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
    materias, sin_creditos, ignorados, problemas, avisos = [], [], [], [], []
    for r in recuadros:
        nombre = nombre_de(r["nombre"])
        valores = [int(e["text"]) for e in r["enteros"]]
        if not valores or not any(valores):
            sin_creditos.append(limpiar_nombre(nombre))
            continue
        if len(valores) < 4:
            ignorados.append(f"{nombre} {valores}")
            continue
        datos, err, aviso = leer_caja(r["enteros"])
        if aviso:
            avisos.append(f"'{nombre}': {aviso}")
        if err:
            problemas.append(f"'{nombre}': {err}")
            continue
        limpio = limpiar_nombre(nombre)
        materias.append({"nombre": limpio, "nombre_normalizado": normalizar(limpio), **datos})
    return materias, sin_creditos, ignorados, problemas, avisos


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


def leer_pie(pie):
    """Los 5 numeros del pie de un nivel (horas pres., horas indep., creditos, total pres., total indep.).
    Devuelve (creditos, (h_pres, h_indep), aviso|None). Acepta tambien el pie corto de 3 numeros (horas pres.,
    horas indep., creditos).
    Si el numero de creditos es basura pegada a un valor correcto (p. ej. '169' en vez de '16': las horas del propio
    pie dan 20+28 = 48 = 3 x 16 y '16' es un prefijo de '169'), se usa el valor que dan las horas y se avisa.
    Un numero que cuadra con otro valor NO se corrige: eso seria adivinar."""
    v = [int(e["text"]) for e in ordenar_enteros(pie)]
    horas = (v[0], v[1])
    aviso = None
    creditos = v[2]
    if len(v) == 3:  # pie corto (sin fila de totales de 16 semanas): solo vale si las horas cuadran con los creditos
        return (creditos, horas, None) if v[0] + v[1] == 3 * v[2] else (None, horas, f"pie corto incoherente: {v}")
    if (v[0] + v[1]) % 3 == 0 and v[3] == 16 * v[0] and v[4] == 16 * v[1]:
        derivado = (v[0] + v[1]) // 3
        texto = str(v[2])
        if v[2] != derivado and texto.startswith(str(derivado)) and len(texto) > len(str(derivado)):
            aviso = (f"el pie dice {v[2]} creditos pero sus horas ({v[0]}+{v[1]}) dan {derivado} y '{derivado}' es "
                     f"un prefijo de '{v[2]}' (digito sobrante en el PDF): se uso {derivado}")
            creditos = derivado
    return creditos, horas, aviso


def encontrar_total_programa(palabras):
    """Creditos del cuadro resumen del programa ('Total 3296 3648 144', 'TOTALES ... 169 100%', 'TOTAL 180 243 2880 3888 141'),
    o None.
    Solo cuenta una fila cuya palabra 'Total/Totales' va seguida de numeros ('Total horas semanales' no cuenta)."""
    candidatos = set()
    for p in palabras:
        if normalizar(p["text"]) not in ("total", "totales"):
            continue
        if any(abs(q["top"] - p["top"]) < 1.5 and 0 < p["x0"] - q["x1"] < 15 for q in palabras):
            continue  # 'Trabajo independiente total 64 80': la palabra cierra una frase, no abre una fila de totales
        fila = sorted((q for q in palabras if abs(q["top"] - p["top"]) < 1.5 and q["x0"] > p["x1"]),
                      key=lambda q: q["x0"])
        enteros, con_porcentaje, prev = [], False, None
        for q in fila:  # solo los numeros pegados a la palabra Total (se corta en texto o en un hueco grande)
            if prev is not None and q["x0"] - prev > 40:
                break
            prev = q["x1"]
            if es_entero(q):
                enteros.append(int(q["text"]))
            elif re.match(r"^[\d.,]+%$", q["text"]):
                con_porcentaje = True
            else:
                break
        if len(enteros) >= 4 and enteros[-1] == 100:  # columna de porcentaje escrita sin el signo
            enteros.pop()
            con_porcentaje = True
        if len(enteros) >= 3:  # horas..., creditos: los creditos son el ultimo numero de la fila
            candidatos.add(enteros[-1])
        elif len(enteros) == 1 and con_porcentaje:  # 'Total 130 100%': solo creditos y porcentaje
            candidatos.add(enteros[0])
    return candidatos.pop() if len(candidatos) == 1 else None


def encontrar_inicio_propedeutico(palabras, top_pie):
    """Top del rotulo 'COMPONENTE PROPEDEUTICO' que queda encima del pie, o None. Las materias propedeuticas de una
    ingenieria con ciclo propedeutico se dibujan debajo de ese rotulo, pero el pie de cada nivel NO las suma."""
    for p in palabras:
        if normalizar(p["text"]) == "componente" and p["top"] < top_pie:
            fila = [q for q in palabras if abs(q["top"] - p["top"]) < 1.5 and q["x0"] > p["x0"]
                    and normalizar(q["text"]) == "propedeutico"]
            if fila:
                return p["top"]
    return None


def parsear_palabras(palabras):
    """Lee una pagina de malla ya convertida en palabras con coordenadas y valida contra el pie."""
    palabras = quitar_texto_vertical(normalizar_escala(palabras))
    nombre, pensum, fecha, propedeutico = leer_cabecera(palabras)
    resultado = {"nombre_en_pdf": nombre, "pensum": pensum, "fecha_pensum": fecha or None,
                 "propedeutico": propedeutico, "niveles": [], "problemas": [], "avisos": [],
                 "validacion": "ninguna", "creditos_total_programa_pdf": encontrar_total_programa(palabras)}
    enc = encontrar_encabezados(palabras)
    if enc:  # los encabezados de nivel van todos en la misma fila: se descarta lo que no este en la fila mas poblada
        filas = agrupar([h["top"] for h in enc], 2.0)
        fila = max(filas, key=len)
        enc = [h for h in enc if min(fila) - 2.0 <= h["top"] <= max(fila) + 2.0]
    if not enc:
        resultado["problemas"].append("no se encontraron encabezados 'Nivel ...' ni 'Semestre ...' en el PDF")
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
    top_prop = encontrar_inicio_propedeutico(palabras, top_pie)
    descuadres = []  # (texto del problema, nivel, pie, suma) de los niveles cuya suma no coincide con su pie

    for h, col, enteros in zip(enc, por_col, enteros_col):
        col_prop = []
        if top_prop is not None:
            col_prop = [p for p in col if p["top"] > top_prop + 1.5 and p["top"] < top_pie]
            col = [p for p in col if p["top"] < top_prop - 0.5 or p["top"] >= top_pie]
        materias, sin_creditos, ignorados, problemas, avisos = parsear_columna(col, top_pie)
        propedeuticas = parsear_columna(col_prop, top_pie)[0] if col_prop else []
        pie = [e for e in enteros if top_pie - 0.8 <= e["top"] <= fondo_pie + 1]
        creditos_pie, horas_pie = None, None
        if len(pie) in (3, 5):
            creditos_pie, horas_pie, aviso = leer_pie(pie)
            if aviso:
                avisos.append(aviso)
            if creditos_pie is None:
                problemas.append(aviso)
        else:
            problemas.append(f"el pie del nivel tiene {len(pie)} numeros (se esperaban 5, o 3 en el pie corto)")
        suma = sum(m["creditos"] for m in materias)
        nivel = {"nivel": h["nivel"], "creditos_pie": creditos_pie, "creditos_materias": suma,
                 "materias": materias}
        if propedeuticas:
            nivel["propedeuticas"] = propedeuticas
        if sin_creditos:
            nivel["sin_creditos"] = sin_creditos
        if ignorados:
            nivel["ignorados"] = ignorados
        resultado["niveles"].append(nivel)
        if creditos_pie is not None and suma != creditos_pie:
            msg = f"suma de creditos de las materias = {suma} y el pie dice {creditos_pie}"
            if horas_pie:
                hp = sum(m["horas_presenciales"] for m in materias)
                hi = sum(m["horas_independientes"] for m in materias)
                msg += f" (horas semanales: materias {hp}+{hi}, pie {horas_pie[0]}+{horas_pie[1]})"
            problemas.append(msg)
            descuadres.append((f"Nivel {h['nivel']}: {msg}", h["nivel"], creditos_pie, suma))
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
    resultado["creditos_totales_propedeuticas"] = sum(m["creditos"] for n in resultado["niveles"]
                                                      for m in n.get("propedeuticas", []))
    resultado["numero_materias"] = sum(len(n["materias"]) for n in resultado["niveles"])
    if not resultado["problemas"] and all(n["creditos_pie"] is not None for n in resultado["niveles"]):
        resultado["validacion"] = "pie_por_nivel"
    total = resultado["creditos_total_programa_pdf"]
    con_prop = resultado["creditos_totales_materias"] + resultado["creditos_totales_propedeuticas"]
    if resultado["validacion"] == "ninguna" and descuadres and total is not None and con_prop == total:
        # Plan B: los pies por nivel no cuadran, pero el total impreso del programa coincide exactamente con las materias.
        textos = {d[0] for d in descuadres}
        if all(t in textos for t in resultado["problemas"]):
            resultado["problemas"] = []
            resultado["avisos"] += [f"El pie del nivel {n} dice {pie} y las materias suman {suma}; "
                                    f"se valido con el total del programa ({total})" for _, n, pie, suma in descuadres]
            resultado["validacion"] = "total_programa"
    if resultado["validacion"] == "pie_por_nivel" and total is not None:
        con_prop = resultado["creditos_totales_materias"] + resultado["creditos_totales_propedeuticas"]
        if con_prop != total:
            resultado["avisos"].append(
                f"el cuadro resumen del PDF dice {total} creditos en total y las materias suman {con_prop}")
    return resultado


def parsear_pdf(ruta):
    import pdfplumber  # import perezoso: las pruebas de logica pura no lo necesitan
    with pdfplumber.open(str(ruta)) as pdf:
        # y_tolerance bajo: las lineas de un nombre multilinea estan muy juntas y no deben mezclarse
        paginas = [p.extract_words(extra_attrs=["fontname", "size"], y_tolerance=1.5) for p in pdf.pages]
    if not any(paginas):
        return {"sin_texto": True, "problemas": ["el PDF no tiene capa de texto (imagen escaneada)"], "avisos": [],
                "niveles": []}
    res = parsear_palabras(paginas[0])
    if len(paginas) > 1:
        con_malla = [i + 1 for i, pal in enumerate(paginas[1:], start=1) if encontrar_encabezados(pal)]
        if con_malla:
            res["problemas"].append(f"el PDF trae encabezados de nivel tambien en la(s) pagina(s) {con_malla}: "
                                    "el importador solo lee la primera")
        else:
            res["avisos"].append(f"el PDF tiene {len(paginas)} paginas; las demas no tienen encabezados de nivel "
                                 "(oferta de optativas, leyendas) y no se leyeron")
    return res


# ---------------------------------------------------------------------------------------------------------
# Red: descarga cortes, con cache y certificado intermedio
# ---------------------------------------------------------------------------------------------------------

class Cliente:
    """Descarga con cache en disco, 1 peticion a la vez y >= 2 s entre peticiones. Nunca desactiva la verificacion TLS."""

    def __init__(self, refrescar=False, sin_red=False):
        self.refrescar = refrescar
        self.sin_red = sin_red  # --offline: solo cache; si falta algo, falla (nunca abre una conexion)
        self.peticiones = 0
        self._ultima = 0.0
        self.sesion = None
        if not sin_red:
            import requests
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
        if self.sin_red:
            raise FileNotFoundError(f"--offline: no esta en la cache {destino} (se pediria {url})")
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


def sha256_de(ruta):
    return hashlib.sha256(Path(ruta).read_bytes()).hexdigest()


def procesar_programa(cliente, slug, url_pagina):
    pagina = cliente.obtener(url_pagina, CACHE / "paginas" / f"{slug}.html")
    pdf_url = encontrar_enlace_malla(pagina)
    base = {"slug": slug, "nombre": titulo_de_pagina(pagina), "pagina_url": url_pagina, "pdf_url": pdf_url}
    if not pdf_url:
        motivo = "la pagina del programa no tiene enlace de malla curricular"
        return {**base, "validado": False, "validacion": "ninguna", "sin_malla": motivo, "problemas": [motivo],
                "niveles": []}
    ruta_pdf = CACHE / "pdf" / pdf_url.rsplit("/", 1)[-1]
    cliente.obtener(pdf_url, ruta_pdf, binario=True)
    base["pdf_sha256"] = sha256_de(ruta_pdf)
    r = parsear_pdf(ruta_pdf)
    if r.get("sin_texto"):
        return {**base, "validado": False, "validacion": "ninguna", "sin_malla": r["problemas"][0],
                "problemas": r["problemas"], "avisos": r["avisos"], "niveles": []}
    problemas = r["problemas"]
    avisos = r["avisos"]
    if not r["nombre_en_pdf"] or not r["pensum"]:
        avisos.append("no se pudo leer el nombre o el numero de pensum de la cabecera del PDF")
    if not r["fecha_pensum"]:
        avisos.append("el PDF no trae legible la fecha del pensum")
    if base["nombre"] and r["nombre_en_pdf"] and normalizar(base["nombre"]) != normalizar(r["nombre_en_pdf"]):
        avisos.append(f"el PDF es la malla de '{r['nombre_en_pdf']}' (la pagina es '{base['nombre']}'): "
                      "los programas propedeuticos comparten la malla de su ingenieria")
    validado = not problemas and bool(r["niveles"]) and r["validacion"] != "ninguna"
    salida = {**base, "nombre_en_pdf": r["nombre_en_pdf"], "pensum": r["pensum"], "fecha_pensum": r["fecha_pensum"],
              "propedeutico": r["propedeutico"], "validado": validado,
              "validacion": r["validacion"] if validado else "ninguna",
              "problemas": problemas, "avisos": avisos,
              "numero_materias": r.get("numero_materias", 0),
              "creditos_totales_pie": r.get("creditos_totales_pie"),
              "creditos_totales_materias": r.get("creditos_totales_materias"),
              "creditos_total_programa_pdf": r.get("creditos_total_programa_pdf"), "niveles": r["niveles"]}
    if r.get("creditos_totales_propedeuticas"):
        salida["creditos_totales_propedeuticas"] = r["creditos_totales_propedeuticas"]
    total = r.get("creditos_total_programa_pdf")
    if total is not None and r["niveles"] and r.get("creditos_totales_materias") is not None \
            and (not validado or salida["validacion"] == "total_programa"):
        coincide = r["creditos_totales_materias"] + r.get("creditos_totales_propedeuticas", 0) == total
        salida["suma_materias_coincide_con_total_programa_pdf"] = coincide
    if not validado and "suma_materias_coincide_con_total_programa_pdf" in salida:
        coincide = salida["suma_materias_coincide_con_total_programa_pdf"]
        problemas.append(
            f"el PDF no cuadra consigo mismo: su cuadro resumen dice {total} creditos, las materias suman "
            f"{r['creditos_totales_materias']} y los pies de nivel suman {r.get('creditos_totales_pie')}"
            + (" (el resumen coincide con las materias, pero eso no valida los pies por nivel)" if coincide else "")
            + "; no se marca validado porque no se sabe cual cifra es la correcta")
    return salida


def marcar_mallas_compartidas(programas):
    """Programas cuyo PDF es el mismo archivo (mismo hash): 'comparte_malla_con' lista los demas slugs."""
    por_hash = {}
    for p in programas:
        if p.get("pdf_sha256"):
            por_hash.setdefault(p["pdf_sha256"], []).append(p["slug"])
    for p in programas:
        otros = [s for s in por_hash.get(p.get("pdf_sha256"), []) if s != p["slug"]]
        if otros:
            p["comparte_malla_con"] = otros


def resumen(programas):
    """Conteos para el README: cada programa cae en exactamente un grupo."""
    return {"programas": len(programas),
            "validados": sum(1 for p in programas if p["validado"]),
            "sin_validar": sum(1 for p in programas if not p["validado"] and not p.get("sin_malla")),
            "sin_malla": sum(1 for p in programas if p.get("sin_malla")),
            "por_metodo": dict(sorted(Counter(p.get("validacion") for p in programas if p["validado"]).items()))}


def main(argv=None):
    ap = argparse.ArgumentParser(description="Prototipo: importa mallas curriculares publicas del ITM.")
    ap.add_argument("--programs", default=",".join(PROGRAMAS_PROTOTIPO),
                    help="slugs separados por coma (el final de la URL de cada programa)")
    ap.add_argument("--all", action="store_true", help="todos los programas del sitemap (necesita --yes-all)")
    ap.add_argument("--yes-all", action="store_true", help="confirma que de verdad quieres recorrer todos")
    ap.add_argument("--refresh", action="store_true", help="vuelve a descargar aunque este en cache")
    ap.add_argument("--offline", action="store_true",
                    help="no usa la red: lee solo la cache y falla si falta algo (incompatible con --refresh)")
    ap.add_argument("--out", default=str(SALIDA), help="archivo de salida (por defecto bench/itm/planes.json)")
    args = ap.parse_args(argv)

    if args.all:
        print("AVISO: --all recorre unos 37 programas (>= 74 peticiones al sitio publico del ITM).", file=sys.stderr)
        if not args.yes_all:
            print("Es solo un prototipo. Si de verdad quieres hacerlo, agrega --yes-all.", file=sys.stderr)
            return 2

    if args.offline and args.refresh:
        print("--offline y --refresh se contradicen.", file=sys.stderr)
        return 2
    cliente = Cliente(refrescar=args.refresh, sin_red=args.offline)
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
        estado = "OK" if p["validado"] else ("SIN MALLA" if p.get("sin_malla") else "CON PROBLEMAS")
        print(f"  {estado} ({p.get('validacion')}): {p.get('numero_materias', 0)} materias, creditos {p.get('creditos_totales_materias')} "
              f"(pie {p.get('creditos_totales_pie')})", file=sys.stderr)
        for t in p["problemas"]:
            print(f"    - {t}", file=sys.stderr)

    marcar_mallas_compartidas(programas)
    salida = {"fuente": f"{BASE}/aspirante-pregrado/ (paginas de programa y PDF 'Descargar Malla Curricular'); informacion publica",
              "generado": datetime.date.today().isoformat(), "resumen": resumen(programas), "programas": programas}
    Path(args.out).write_text(json.dumps(salida, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Escrito {args.out} ({cliente.peticiones} peticiones HTTP)", file=sys.stderr)
    return 0 if all(p["validado"] for p in programas) else 3


if __name__ == "__main__":
    sys.exit(main())
