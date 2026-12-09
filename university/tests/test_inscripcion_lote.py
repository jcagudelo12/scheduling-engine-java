"""Inscripción de varios grupos de una vez (POST /inscripciones/lote): todo o nada, con el motivo y el grupo que falló."""
import threading

import psycopg
import pytest
from fastapi.testclient import TestClient
from psycopg.rows import dict_row

from app import reglas
from app.main import crear_app

ADMIN = {"X-Admin-Clave": "admin-de-prueba"}


@pytest.fixture
def api(mini):
    with TestClient(crear_app(mini)) as c:
        yield c


def entrar(api, codigo="E000001"):
    r = api.post("/auth/login", json={"codigo": codigo, "clave": "clave-demo-prueba"})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


def libre(cfg, grupo):
    with psycopg.connect(cfg.conninfo) as con:
        return con.execute("SELECT cupo_libre FROM grupos WHERE codigo = %s", (grupo,)).fetchone()[0]


def inscritos(cfg, estudiante="E000001"):
    with psycopg.connect(cfg.conninfo) as con:
        return sorted(f[0] for f in con.execute("SELECT grupo FROM inscripciones WHERE estudiante = %s", (estudiante,)))


def test_lote_inscribe_todo_y_baja_los_cupos(api, mini):
    r = api.post("/inscripciones/lote", json={"grupos": ["qui-a", "mat-b"]}, headers=entrar(api))
    assert r.status_code == 201, r.text
    cuerpo = r.json()
    assert [i["grupo"] for i in cuerpo["inscritas"]] == ["mat-b", "qui-a"]
    assert cuerpo["creditos"] == 6
    assert inscritos(mini) == ["mat-b", "qui-a"]
    assert (libre(mini, "mat-b"), libre(mini, "qui-a")) == (4, 4)


def test_si_un_grupo_falla_no_se_inscribe_ninguno(api, mini):
    # fis-a se inscribe bien y luego mat-a choca con él (lunes 09:00-10:00): el choque revierte también a fis-a.
    r = api.post("/inscripciones/lote", json={"grupos": ["qui-a", "mat-a", "fis-a"]}, headers=entrar(api))
    assert r.status_code == 409
    cuerpo = r.json()
    assert cuerpo["codigo"] == "choque_de_horario" and cuerpo["grupo"] == "mat-a"
    assert "No se inscribió ningún grupo" in cuerpo["detail"] and "choca" in cuerpo["detail"]
    assert inscritos(mini) == []
    assert (libre(mini, "fis-a"), libre(mini, "mat-a"), libre(mini, "qui-a")) == (5, 1, 5)


def test_cupo_agotado_entre_la_sugerencia_y_la_inscripcion(api, mini):
    h = entrar(api)
    api.put("/admin/grupos/mat-a", json={"cupo_libre": 0}, headers=ADMIN)   # alguien se llevó el último cupo
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-a", "qui-a"]}, headers=h)
    assert r.status_code == 409
    assert r.json()["codigo"] == "sin_cupo" and r.json()["grupo"] == "mat-a"
    assert inscritos(mini) == [] and libre(mini, "qui-a") == 5


def test_tope_de_creditos_y_asignatura_no_habilitada(api, mini):
    h = entrar(api)
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-b", "fis-a", "qui-a"]}, headers=h)   # 9 créditos, tope 7
    assert r.status_code == 422 and r.json()["codigo"] == "tope_de_creditos"
    assert inscritos(mini) == []
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-b", "ext-a"]}, headers=h)
    assert r.status_code == 403 and r.json()["codigo"] == "no_habilitada" and r.json()["grupo"] == "ext-a"
    assert inscritos(mini) == []


def test_ya_inscrito_y_grupo_inexistente(api, mini):
    h = entrar(api)
    assert api.post("/inscripciones", json={"grupo": "qui-a"}, headers=h).status_code == 201
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-b", "qui-a"]}, headers=h)
    assert r.status_code == 409 and r.json()["codigo"] == "ya_inscrito"
    assert inscritos(mini) == ["qui-a"], "lo que ya tenía se conserva; el lote no inscribió mat-b"
    r = api.post("/inscripciones/lote", json={"grupos": ["nada"]}, headers=h)
    assert r.status_code == 404 and r.json()["codigo"] == "grupo_no_existe"


def test_validaciones_del_cuerpo_y_del_token(api):
    h = entrar(api)
    assert api.post("/inscripciones/lote", json={"grupos": ["mat-b"]}).status_code == 401
    assert api.post("/inscripciones/lote", json={"grupos": ["mat-b"]}, headers={"Authorization": "Bearer x"}).status_code == 401
    assert api.post("/inscripciones/lote", json={"grupos": []}, headers=h).status_code == 422
    assert api.post("/inscripciones/lote", json={}, headers=h).status_code == 422
    assert api.post("/inscripciones/lote", json={"grupos": ["a"] * 13}, headers=h).status_code == 422
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-b", "mat-b"]}, headers=h)
    assert r.status_code == 422 and r.json()["codigo"] == "grupos_repetidos"
    assert api.post("/inscripciones/lote", json={"grupos": ["mal codigo"]}, headers=h).status_code == 422


def test_los_errores_de_la_inscripcion_sencilla_tambien_traen_el_motivo(api):
    h = entrar(api)
    api.put("/admin/grupos/mat-a", json={"cupo_libre": 0}, headers=ADMIN)
    r = api.post("/inscripciones", json={"grupo": "mat-a"}, headers=h)
    assert r.status_code == 409 and r.json()["codigo"] == "sin_cupo" and r.json()["detail"] == "El grupo no tiene cupo."
    assert "grupo" not in r.json(), "fuera de un lote no hace falta decir cuál"


def test_dos_lotes_por_el_ultimo_cupo_gana_uno_y_el_otro_no_deja_rastro(mini):
    """E000001 y E000002 piden mat-a (último cupo) junto con otra asignatura: uno gana, el otro queda sin nada."""
    resultados, barrera = {}, threading.Barrier(3)

    def intentar(est, otro):
        with psycopg.connect(mini.conninfo, row_factory=dict_row) as con:
            barrera.wait()
            try:
                reglas.inscribir_lote(con, est, ["mat-a", otro])
                con.commit()
                resultados[est] = "ok"
            except reglas.ErrorNegocio as e:
                con.rollback()
                resultados[est] = e.codigo

    hilos = [threading.Thread(target=intentar, args=("E000001", "qui-a")),
             threading.Thread(target=intentar, args=("E000002", "fis-a"))]
    for t in hilos:
        t.start()
    barrera.wait()
    for t in hilos:
        t.join()
    assert sorted(resultados.values()) == ["ok", "sin_cupo"] or sorted(resultados.values()) == ["choque_de_horario", "ok"]
    perdedor = next(e for e, r in resultados.items() if r != "ok")
    assert inscritos(mini, perdedor) == []
    assert libre(mini, "mat-a") == 0
