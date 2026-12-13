"""Inscripción de varios grupos de una vez (POST /inscripciones/lote): todo o nada, con el motivo y el grupo que falló."""
import threading

import psycopg
import pytest
from fastapi.testclient import TestClient
from psycopg.rows import dict_row

from app import reglas
from app.main import crear_app
from conftest import esperar_hasta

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


# ------------------------------------------------------------------ bloqueos: sin interbloqueo ni doble reserva
def _lote_en_hilo(cfg, estudiante, grupos, resultados):
    def correr():
        with psycopg.connect(cfg.conninfo, row_factory=dict_row) as con:
            try:
                reglas.inscribir_lote(con, estudiante, grupos)
                con.commit()
                resultados[estudiante] = "ok"
            except reglas.ErrorNegocio as e:
                con.rollback()
                resultados[estudiante] = e.codigo
            except psycopg.errors.DeadlockDetected:
                resultados[estudiante] = "INTERBLOQUEO"
    hilo = threading.Thread(target=correr)
    hilo.start()
    return hilo


def test_lotes_con_grupos_en_comun_pedidos_en_orden_contrario_no_se_interbloquean(mini, esperando_bloqueo):
    """X pide [qui-a, mat-a] y Y pide [mat-a, qui-a]. Una persona externa tiene bloqueado qui-a para que los dos lotes queden
    atascados a la vez en medio de su toma de bloqueos (el momento en que un orden distinto produciría un interbloqueo).
    Al soltarla: ninguno se interbloquea, el último cupo de mat-a lo gana uno solo (el que llegó primero) y el otro no deja rastro."""
    resultados = {}
    with psycopg.connect(mini.conninfo) as bloqueador:
        bloqueador.execute("SELECT 1 FROM grupos WHERE codigo = 'qui-a' FOR UPDATE")
        x = _lote_en_hilo(mini, "E000001", ["qui-a", "mat-a"], resultados)
        esperar_hasta(lambda: esperando_bloqueo() == 1, "X toma mat-a y queda esperando qui-a")
        y = _lote_en_hilo(mini, "E000002", ["mat-a", "qui-a"], resultados)
        esperar_hasta(lambda: esperando_bloqueo() == 2, "Y queda esperando a X (por mat-a)")
        bloqueador.rollback()
    x.join(30)
    y.join(30)
    assert resultados == {"E000001": "ok", "E000002": "sin_cupo"}, resultados
    assert inscritos(mini, "E000001") == ["mat-a", "qui-a"]
    assert inscritos(mini, "E000002") == []
    assert (libre(mini, "mat-a"), libre(mini, "qui-a")) == (0, 4), "ni doble reserva ni cupo perdido por el lote que falló"


def test_muchos_lotes_cruzados_a_la_vez_terminan_sin_interbloqueo_ni_doble_reserva(mini):
    """3 estudiantes, 6 rondas, lotes con los mismos grupos en órdenes distintos y empezando a la vez: todos terminan y los cupos cuadran."""
    for ronda in range(6):
        with psycopg.connect(mini.conninfo) as con:
            con.execute("DELETE FROM inscripciones")
            con.execute("UPDATE grupos SET cupo_libre = 5 WHERE codigo IN ('mat-b', 'qui-a')")
        resultados, barrera = {}, threading.Barrier(4)
        pedidos = {"E000001": ["mat-b", "qui-a"], "E000002": ["qui-a", "mat-b"], "E000003": ["qui-a", "mat-b"]}
        hilos = []
        for est, grupos in pedidos.items():
            def correr(est=est, grupos=grupos):
                with psycopg.connect(mini.conninfo, row_factory=dict_row) as con:
                    barrera.wait(10)
                    try:
                        reglas.inscribir_lote(con, est, grupos)
                        con.commit()
                        resultados[est] = "ok"
                    except psycopg.errors.DeadlockDetected:
                        resultados[est] = "INTERBLOQUEO"
            hilos.append(threading.Thread(target=correr))
            hilos[-1].start()
        barrera.wait(10)
        for h in hilos:
            h.join(30)
        assert set(resultados.values()) == {"ok"}, (ronda, resultados)
        assert (libre(mini, "mat-b"), libre(mini, "qui-a")) == (2, 2)


# ------------------------------------------------------------------ qué error gana
def test_gana_el_primer_grupo_en_orden_alfabetico_aunque_otro_error_sea_de_otra_clase(api, mini):
    h = entrar(api)
    # ext-a (no habilitada, 403) va antes que nada (no existe, 404) en orden alfabético: gana ext-a aunque se pida al final.
    r = api.post("/inscripciones/lote", json={"grupos": ["nada", "ext-a"]}, headers=h)
    assert (r.status_code, r.json()["codigo"], r.json()["grupo"]) == (403, "no_habilitada", "ext-a")
    # Al revés: mat-a no tiene cupo y va antes que zzz (no existe): gana el cupo, no la inexistencia.
    api.put("/admin/grupos/mat-a", json={"cupo_libre": 0}, headers=ADMIN)
    r = api.post("/inscripciones/lote", json={"grupos": ["zzz", "mat-a"]}, headers=h)
    assert (r.status_code, r.json()["codigo"], r.json()["grupo"]) == (409, "sin_cupo", "mat-a")
    assert r.json()["detail"] == "No se inscribió ningún grupo. El grupo no tiene cupo. (grupo mat-a)"


def test_dentro_de_un_grupo_gana_la_primera_regla_en_el_orden_de_siempre(api, mini):
    h = entrar(api)
    assert api.post("/inscripciones", json={"grupo": "fis-a"}, headers=h).status_code == 201   # lunes 09-11
    api.put("/admin/grupos/mat-a", json={"cupo_libre": 0}, headers=ADMIN)                       # mat-a: sin cupo Y choca con fis-a
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-a"]}, headers=h)
    assert r.json()["codigo"] == "choque_de_horario" and "fis-a" in r.json()["detail"]
    # tope antes que cupo: con tope 3 (ya lleva 3), qui-a se pasa del tope aunque además no tenga cupo.
    api.put("/admin/periodo/max-creditos", json={"max_creditos": 3}, headers=ADMIN)
    api.put("/admin/grupos/qui-a", json={"cupo_libre": 0}, headers=ADMIN)
    r = api.post("/inscripciones/lote", json={"grupos": ["qui-a"]}, headers=h)
    assert (r.status_code, r.json()["codigo"]) == (422, "tope_de_creditos")
    # no habilitada antes que ya inscrito / cupo: ext-a (otro programa) sin cupo.
    api.put("/admin/grupos/ext-a", json={"cupo_libre": 0}, headers=ADMIN)
    assert api.post("/inscripciones/lote", json={"grupos": ["ext-a"]}, headers=h).json()["codigo"] == "no_habilitada"
    # otro periodo antes que no habilitada: 'viejo' es de 2026-2.
    assert api.post("/inscripciones/lote", json={"grupos": ["viejo"]}, headers=h).json()["codigo"] == "otro_periodo"


def test_cada_grupo_del_lote_ve_a_los_anteriores_como_ya_inscritos(api, mini):
    h = entrar(api)
    # Misma asignatura dos veces: el segundo (en orden alfabético) falla por «otro grupo de la asignatura».
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-b", "mat-a"]}, headers=h)
    assert r.status_code == 409 and r.json()["codigo"] == "otro_grupo_de_la_asignatura" and r.json()["grupo"] == "mat-b"
    assert "(mat-a)" in r.json()["detail"]
    # fis-a (lunes 09-11) entra primero y mat-a (lunes 08-10) choca con ÉL, que todavía no está confirmado.
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-a", "fis-a"]}, headers=h)
    assert r.json()["codigo"] == "choque_de_horario" and r.json()["grupo"] == "mat-a" and "fis-a" in r.json()["detail"]
    # El tope cuenta lo acumulado en el lote: 3 + 3 + 3 con tope 7 falla en el tercero (qui-a) con «llevas 6».
    r = api.post("/inscripciones/lote", json={"grupos": ["qui-a", "mat-b", "fis-a"]}, headers=h)
    assert r.json()["codigo"] == "tope_de_creditos" and r.json()["grupo"] == "qui-a" and "llevas 6" in r.json()["detail"]
    assert inscritos(mini) == []


def test_sin_periodo_activo_o_estudiante_inexistente(api, mini):
    h = entrar(api)
    with psycopg.connect(mini.conninfo) as con:
        con.execute("UPDATE periodos SET activo = false")
    r = api.post("/inscripciones/lote", json={"grupos": ["qui-a", "mat-b"]}, headers=h)
    assert r.status_code == 409 and "codigo" not in r.json()
    assert r.json()["detail"] == "No se inscribió ningún grupo. No hay un periodo académico activo. (grupo mat-b)"
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-b", "aaa"]}, headers=h)   # «aaa» va primero y no existe: eso gana
    assert (r.status_code, r.json()["codigo"], r.json()["grupo"]) == (404, "grupo_no_existe", "aaa")
    with psycopg.connect(mini.conninfo) as con:
        con.execute("DELETE FROM estudiantes WHERE codigo = 'E000001'")
    r = api.post("/inscripciones/lote", json={"grupos": ["qui-a", "mat-b"]}, headers=h)
    assert (r.status_code, r.json()["codigo"], r.json()["grupo"]) == (404, "estudiante_no_existe", "mat-b")


def test_el_lote_hace_pocas_consultas_aunque_pida_muchos_grupos(mini):
    """Antes eran ~8 consultas POR GRUPO con los bloqueos tomados; ahora el total no depende del número de grupos."""
    cuenta = [0]

    class Cursor(psycopg.Cursor):
        def execute(self, *a, **k):
            cuenta[0] += 1
            return super().execute(*a, **k)

    with psycopg.connect(mini.conninfo, row_factory=dict_row, cursor_factory=Cursor) as con:
        reglas.inscribir_lote(con, "E000001", ["mat-b"])
        uno = cuenta[0]
        cuenta[0] = 0
        reglas.inscribir_lote(con, "E000002", ["mat-b", "qui-a"])
        assert cuenta[0] == uno <= 9
