"""Conexión con claves raras, carrera al crear un grupo, token mal formado por la API y reglas de forma en OpenAPI."""
import base64
import dataclasses
import json
import threading

import psycopg
import pytest
from fastapi.testclient import TestClient
from psycopg import sql
from psycopg.conninfo import conninfo_to_dict
from psycopg.rows import dict_row

from app import reglas
from app.main import crear_app
from conftest import esperar_hasta

ADMIN = {"X-Admin-Clave": "admin-de-prueba"}
CLAVES_RARAS = ["con espacio", "a=b", "comilla'simple", 'doble"comilla', "barra\\invertida", "  todo = ' \\ junto  "]


@pytest.mark.parametrize("clave", CLAVES_RARAS)
def test_conninfo_aguanta_claves_con_espacios_comillas_e_igual(cfg, clave):
    c = dataclasses.replace(cfg, db_clave=clave)
    assert conninfo_to_dict(c.conninfo)["password"] == clave
    assert conninfo_to_dict(c.conninfo)["host"] == cfg.db_host


def test_se_conecta_de_verdad_con_una_clave_rara(cfg):
    clave = "con espacio = 'y' \\ más"
    with psycopg.connect(cfg.conninfo, autocommit=True) as con:
        con.execute(sql.SQL("DROP ROLE IF EXISTS rol_raro"))
        con.execute(sql.SQL("CREATE ROLE rol_raro LOGIN PASSWORD {}").format(sql.Literal(clave)))
    try:
        c = dataclasses.replace(cfg, db_usuario="rol_raro", db_clave=clave)
        with psycopg.connect(c.conninfo) as con:
            assert con.execute("SELECT current_user").fetchone()[0] == "rol_raro"
    finally:
        with psycopg.connect(cfg.conninfo, autocommit=True) as con:
            con.execute("DROP ROLE rol_raro")


def test_crear_el_mismo_grupo_a_la_vez_da_409_y_no_error_de_base(mini, esperando_bloqueo):
    """Entre el SELECT «¿existe?» y el INSERT otra solicitud puede crearlo: antes salía UniqueViolation (500); ahora, el mismo 409.
    Se fuerza la carrera: A inserta sin confirmar, B pasa el SELECT, se queda esperando en el INSERT y A confirma."""
    horario = [(1, __import__("datetime").time(8), __import__("datetime").time(10))]
    resultado = {}
    a = psycopg.connect(mini.conninfo, row_factory=dict_row)
    reglas.crear_grupo(a, "carrera", "mat", 10, None, None, None, horario)

    def b():
        with psycopg.connect(mini.conninfo, row_factory=dict_row) as con:
            try:
                reglas.crear_grupo(con, "carrera", "mat", 10, None, None, None, horario)
                resultado["b"] = "creado"
            except reglas.ErrorNegocio as e:
                resultado["b"] = (e.motivo, e.detalle)

    hilo = threading.Thread(target=b)
    hilo.start()
    esperar_hasta(lambda: esperando_bloqueo() == 1, "B queda esperando en el INSERT")
    a.commit()
    a.close()
    hilo.join(30)
    assert resultado["b"] == (reglas.Motivo.CONFLICTO, "Ya existe el grupo carrera.")


def test_la_api_responde_409_si_el_grupo_ya_existe(mini):
    with TestClient(crear_app(mini)) as api:
        nuevo = {"codigo": "mat-z", "asignatura": "mat", "cupo_total": 5, "horario": [{"dia": 1, "inicio": "08:00", "fin": "09:00"}]}
        assert api.post("/admin/grupos", json=nuevo, headers=ADMIN).status_code == 201
        r = api.post("/admin/grupos", json=nuevo, headers=ADMIN)
        assert r.status_code == 409 and r.json() == {"detail": "Ya existe el grupo mat-z."}


@pytest.mark.parametrize("cabecera,cuerpo", [(b"[]", b"{}"), (b'{"alg":"EdDSA"}', b"[]"), (b'"x"', b"1")])
def test_token_con_json_que_no_es_objeto_da_401_y_no_500(mini, cabecera, cuerpo):
    def b64(x):
        return base64.urlsafe_b64encode(x).rstrip(b"=").decode()
    with TestClient(crear_app(mini), raise_server_exceptions=False) as api:
        token = f"{b64(cabecera)}.{b64(cuerpo)}.{b64(b'f' * 64)}"
        r = api.get("/estudiantes/me", headers={"Authorization": f"Bearer {token}"})
        assert r.status_code == 401, r.text


def test_las_reglas_de_forma_estan_en_openapi_y_el_dia_fuera_de_rango_es_422(mini):
    with TestClient(crear_app(mini)) as api:
        esquemas = api.get("/openapi.json").json()["components"]["schemas"]
        assert esquemas["InscribirLote"]["properties"]["grupos"]["items"]["pattern"] == r"^[A-Za-z0-9._-]{1,64}$"
        assert esquemas["InscribirLote"]["properties"]["grupos"]["maxItems"] == reglas.MAX_LOTE
        assert esquemas["Inscribir"]["properties"]["grupo"]["pattern"] == r"^[A-Za-z0-9._-]{1,64}$"
        assert esquemas["Credenciales"]["properties"]["clave"]["maxLength"] == 128
        assert (esquemas["Franja"]["properties"]["dia"]["minimum"], esquemas["Franja"]["properties"]["dia"]["maximum"]) == (1, 7)
        base = {"codigo": "x1", "asignatura": "mat", "cupo_total": 5}
        for dia in (0, 8):
            r = api.post("/admin/grupos", json={**base, "horario": [{"dia": dia, "inicio": "08:00", "fin": "09:00"}]}, headers=ADMIN)
            assert r.status_code == 422
        # la hora de fin al revés sigue siendo una regla de negocio (422 con mensaje), no de forma
        r = api.post("/admin/grupos", json={**base, "horario": [{"dia": 1, "inicio": "09:00", "fin": "08:00"}]}, headers=ADMIN)
        assert r.status_code == 422 and r.json() == {"detail": "La hora de fin debe ser posterior a la de inicio."}
        h = {"Authorization": "Bearer " + api.post("/auth/login", json={"codigo": "E000001", "clave": "clave-demo-prueba"}).json()["token"]}
        r = api.post("/inscripciones/lote", json={"grupos": ["mat-b", "mal codigo"]}, headers=h)
        assert r.status_code == 422 and r.json()["detail"][0]["loc"] == ["body", "grupos", 1]


def test_inscribirme_sigue_igual_con_el_estudiante_que_ya_no_existe(mini):
    with TestClient(crear_app(mini)) as api:
        tok = api.post("/auth/login", json={"codigo": "E000001", "clave": "clave-demo-prueba"}).json()["token"]
        with psycopg.connect(mini.conninfo) as con:
            con.execute("DELETE FROM estudiantes WHERE codigo = 'E000001'")
        r = api.post("/inscripciones", json={"grupo": "mat-b"}, headers={"Authorization": f"Bearer {tok}"})
        assert r.status_code == 404 and r.json() == {"detail": "El estudiante no existe.", "codigo": "estudiante_no_existe"}
