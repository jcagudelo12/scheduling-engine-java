import re

import psycopg
import pytest

from app import semilla

ID = re.compile(r"^[A-Za-z0-9._-]{1,64}$")


def test_misma_semilla_mismos_datos():
    a, b = semilla.generar(7, 300), semilla.generar(7, 300)
    assert semilla.huella(a) == semilla.huella(b)
    assert semilla.huella(a) != semilla.huella(semilla.generar(8, 300))


def test_datos_validos_para_el_motor():
    d = semilla.generar(1, 200)
    assert len(d["programas"]) > 20 and len(d["estudiantes"]) == 200
    assert all(ID.match(g["codigo"]) and ID.match(g["asignatura"]) for g in d["grupos"])
    assert all(ID.match(e[0]) for e in d["estudiantes"])
    creditos = {a[0]: a[2] for a in d["asignaturas"]}
    niveles = {}
    for prog, nivel, c in d["plan"]:
        niveles[(prog, nivel)] = niveles.get((prog, nivel), 0) + creditos[c]
    assert max(niveles.values()) <= d["max_creditos"]
    assert all(g["jornada"] in ("mañana", "tarde", "noche") and 0 <= g["cupo_libre"] <= g["cupo_total"] for g in d["grupos"])


def test_carga_vistas_y_rol_de_solo_lectura(base):
    datos = semilla.generar(3, 100)
    with psycopg.connect(base.conninfo) as con:
        assert semilla.esta_vacia(con)
        semilla.cargar(con, datos, "hash")
        assert not semilla.esta_vacia(con)
    con_sdk = psycopg.connect(f"host={base.db_host} port={base.db_puerto} dbname={base.db_nombre} "
                              f"user=sdk_lector password={base.sdk_clave}")
    cur = con_sdk.execute("SELECT * FROM sdk_grupos LIMIT 1")
    assert [c.name for c in cur.description] == ["section_id", "course_id", "capacity", "available_seats", "shift",
                                                 "campus", "day", "start_minute", "end_minute"]
    assert con_sdk.execute("SELECT count(*) FROM sdk_grupos").fetchone()[0] == sum(len(g["horario"]) for g in datos["grupos"])
    assert [c.name for c in con_sdk.execute("SELECT * FROM sdk_asignaturas").description] == ["course_id", "credits"]
    assert con_sdk.execute("SELECT max_credits FROM sdk_reglas").fetchall() == [(datos["max_creditos"],)]
    fila = con_sdk.execute("SELECT start_minute, end_minute FROM sdk_grupos LIMIT 1").fetchone()
    assert 0 <= fila[0] < fila[1] <= 1440
    con_sdk.rollback()
    for sentencia in ("SELECT * FROM estudiantes", "SELECT * FROM grupos", "SELECT * FROM inscripciones",
                      "UPDATE sdk_reglas SET max_credits = 1", "DELETE FROM sdk_grupos",
                      "INSERT INTO periodos VALUES ('x', false, 0)", "CREATE TABLE t (a int)"):
        with pytest.raises((psycopg.errors.InsufficientPrivilege, psycopg.errors.ObjectNotInPrerequisiteState)):
            con_sdk.execute(sentencia)
        con_sdk.rollback()
    con_sdk.close()
