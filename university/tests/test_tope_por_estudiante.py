"""Tope de créditos por estudiante (ADR 0024): el claim del token, la inscripción, la administración y la migración 006
sobre una base que ya tenía datos. En `mini` el tope del periodo es 7 y cada asignatura vale 3 créditos."""
import base64
import json
import shutil
import threading

import psycopg
import pytest
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from fastapi.testclient import TestClient
from psycopg.rows import dict_row

from app import migrar as migrar_mod
from app import reglas, tokens
from app.main import crear_app
from conftest import esperar_hasta

ADMIN = {"X-Admin-Clave": "admin-de-prueba"}
TRES = ["fis-a", "mat-b", "qui-a"]   # 9 créditos, sin choques
KW = dict(kid="dev-1", iss="institucion-dev", aud="sched-engine", sub="E1", courses=[])


@pytest.fixture
def api(mini):
    with TestClient(crear_app(mini)) as c:
        yield c


def claims(token):
    cuerpo = token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(cuerpo + "=" * (-len(cuerpo) % 4)))


def login(api, codigo="E000001"):
    r = api.post("/auth/login", json={"codigo": codigo, "clave": "clave-demo-prueba"})
    assert r.status_code == 200, r.text
    return r.json()["token"]


def entrar(api, codigo="E000001"):
    return {"Authorization": f"Bearer {login(api, codigo)}"}


def poner_tope(api, tope, codigo="E000001"):
    return api.put(f"/admin/estudiantes/{codigo}/max-creditos", json={"max_creditos": tope}, headers=ADMIN)


def tope_del_periodo(api, tope):
    assert api.put("/admin/periodo/max-creditos", json={"max_creditos": tope}, headers=ADMIN).status_code == 200


def mias(api, h):
    return api.get("/estudiantes/me/inscripciones", headers=h).json()


# ------------------------------------------------------------------ token
def test_firmar_incluye_max_credits_solo_si_se_le_pasa():
    llave = Ed25519PrivateKey.generate()
    assert "max_credits" not in claims(tokens.firmar(llave, **KW)[0])
    assert "max_credits" not in claims(tokens.firmar(llave, max_credits=None, **KW)[0])
    for tope in (1, 500):
        assert claims(tokens.firmar(llave, max_credits=tope, **KW)[0])["max_credits"] == tope


@pytest.mark.parametrize("tope", [0, -1, 501, True, 7.0, "7"])
def test_firmar_rechaza_un_max_credits_que_el_motor_no_acepta(tope):
    with pytest.raises(ValueError, match="max_credits"):
        tokens.firmar(Ed25519PrivateKey.generate(), max_credits=tope, **KW)


def test_el_login_pone_el_tope_propio_en_el_token(api):
    assert "max_credits" not in claims(login(api))
    assert poner_tope(api, 4).json() == {"estudiante": "E000001", "max_creditos": 4}
    assert claims(login(api))["max_credits"] == 4
    assert "max_credits" not in claims(login(api, "E000002"))
    assert poner_tope(api, None).json() == {"estudiante": "E000001", "max_creditos": None}
    assert "max_credits" not in claims(login(api))


# ------------------------------------------------------------------ inscripción
@pytest.mark.parametrize("del_periodo, propio, caben", [
    (7, None, 2),    # sin tope propio: manda el del periodo
    (7, 9, 3),       # propio mayor
    (7, 4, 1),       # propio menor
    (0, 4, 1),       # el periodo no tiene tope y el estudiante sí
    (0, None, 3),    # sin tope en ninguno
    (2, 500, 3),
])
def test_el_tope_propio_reemplaza_al_del_periodo(api, del_periodo, propio, caben):
    tope_del_periodo(api, del_periodo)
    assert poner_tope(api, propio).status_code == 200
    h = entrar(api)
    estados = [api.post("/inscripciones", json={"grupo": g}, headers=h).status_code for g in TRES]
    assert estados == [201] * caben + [422] * (3 - caben)
    m = mias(api, h)
    assert m["creditos"] == 3 * caben
    assert m["tope_creditos"] == (del_periodo if propio is None else propio)
    assert m["periodo"]["max_creditos"] == del_periodo      # el del periodo no cambia


@pytest.mark.parametrize("propio, frase", [(None, "el tope de créditos del periodo"), (4, "tu tope de créditos")])
def test_el_mensaje_dice_el_tope_aplicado(api, propio, frase):
    poner_tope(api, propio)
    r = api.post("/inscripciones/lote", json={"grupos": TRES}, headers=entrar(api))
    assert r.status_code == 422 and r.json()["codigo"] == "tope_de_creditos"
    assert frase in r.json()["detail"] and f"el tope es {propio or 7}." in r.json()["detail"]


def test_el_lote_con_tope_propio_es_todo_o_nada(api):
    h = entrar(api)
    poner_tope(api, 8)
    r = api.post("/inscripciones/lote", json={"grupos": TRES}, headers=h)     # el token viejo no importa: manda la base
    assert r.status_code == 422 and r.json()["grupo"] == "qui-a"
    assert mias(api, h)["inscripciones"] == []
    poner_tope(api, 9)
    r = api.post("/inscripciones/lote", json={"grupos": TRES}, headers=h)
    assert r.status_code == 201 and r.json()["creditos"] == 9


def test_bajar_el_tope_no_borra_inscripciones_solo_impide_agregar(api):
    h = entrar(api)
    assert api.post("/inscripciones/lote", json={"grupos": ["mat-b", "qui-a"]}, headers=h).status_code == 201
    assert poner_tope(api, 1).status_code == 200
    m = mias(api, h)
    assert (m["creditos"], m["tope_creditos"], len(m["inscripciones"])) == (6, 1, 2)
    assert api.post("/inscripciones", json={"grupo": "fis-a"}, headers=h).json()["codigo"] == "tope_de_creditos"
    assert api.delete("/inscripciones/qui-a", headers=h).status_code == 200


def test_sin_periodo_activo_mis_inscripciones_informa_el_tope_propio(api, mini):
    h = entrar(api)
    with psycopg.connect(mini.conninfo) as con:
        con.execute("UPDATE periodos SET activo = false")
    assert (mias(api, h)["periodo"], mias(api, h)["tope_creditos"]) == (None, 0)
    poner_tope(api, 5)
    assert (mias(api, h)["periodo"], mias(api, h)["tope_creditos"]) == (None, 5)


def test_una_inscripcion_espera_el_cambio_de_tope_que_esta_en_curso(mini, esperando_bloqueo):
    """El tope se lee con la fila del estudiante bloqueada: un cambio sin confirmar hace esperar a la inscripción, que
    después aplica el tope nuevo."""
    resultado = []

    def inscribir():
        with psycopg.connect(mini.conninfo, row_factory=dict_row) as con:
            try:
                reglas.inscribir(con, "E000001", "mat-b")
                resultado.append("inscrito")
            except reglas.ErrorNegocio as e:
                resultado.append(e.codigo)

    with psycopg.connect(mini.conninfo, row_factory=dict_row) as admin:
        reglas.poner_tope_de_estudiante(admin, "E000001", 1)
        hilo = threading.Thread(target=inscribir)
        hilo.start()
        esperar_hasta(lambda: esperando_bloqueo() == 1, "la inscripción espera al estudiante")
        assert resultado == []
    hilo.join(10)
    assert resultado == ["tope_de_creditos"]


# ------------------------------------------------------------------ administración
@pytest.mark.parametrize("cuerpo", [{}, {"max_creditos": 0}, {"max_creditos": -3}, {"max_creditos": 501},
                                    {"max_creditos": "9"}, {"max_creditos": True}, {"max_creditos": 7.5}])
def test_un_tope_invalido_da_422_y_no_cambia_nada(api, cuerpo):
    poner_tope(api, 9)
    r = api.put("/admin/estudiantes/E000001/max-creditos", json=cuerpo, headers=ADMIN)
    assert r.status_code == 422, r.text
    assert claims(login(api))["max_credits"] == 9


def test_admin_exige_clave_y_un_estudiante_que_exista(api):
    assert api.put("/admin/estudiantes/E000001/max-creditos", json={"max_creditos": 5}).status_code == 401
    for tope in (5, None):
        assert poner_tope(api, tope, "NOEXISTE").status_code == 404


# ------------------------------------------------------------------ migración
def test_la_migracion_006_conserva_los_datos(cfg, tmp_path, monkeypatch):
    with psycopg.connect(cfg.conninfo, autocommit=True) as con:
        con.execute("DROP SCHEMA public CASCADE")
        con.execute("CREATE SCHEMA public")
    for archivo in sorted(migrar_mod.DIR_SQL.glob("00[1-5]_*.sql")):
        shutil.copy(archivo, tmp_path)
    with monkeypatch.context() as m:
        m.setattr(migrar_mod, "DIR_SQL", tmp_path)
        assert len(migrar_mod.migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave)) == 5

    with psycopg.connect(cfg.conninfo) as con:
        con.execute("INSERT INTO programas (slug, nombre) VALUES ('prog', 'Programa')")
        con.execute("INSERT INTO estudiantes VALUES ('E000001', 'Ana', 'prog', 1, 'hash')")

    assert migrar_mod.migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave) == ["006_tope_por_estudiante.sql", "007_grupos_con_fechas.sql"]

    with psycopg.connect(cfg.conninfo, autocommit=True) as con:
        assert con.execute("SELECT * FROM estudiantes").fetchall() == [("E000001", "Ana", "prog", 1, "hash", None)]
        for malo in (0, 501):
            with pytest.raises(psycopg.errors.CheckViolation):
                con.execute("UPDATE estudiantes SET max_creditos = %s", (malo,))
