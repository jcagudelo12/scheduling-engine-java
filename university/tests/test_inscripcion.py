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


def entrar(api, codigo="E000001", clave="clave-demo-prueba"):
    r = api.post("/auth/login", json={"codigo": codigo, "clave": clave})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


def libre(cfg, grupo):
    with psycopg.connect(cfg.conninfo) as con:
        return con.execute("SELECT cupo_libre FROM grupos WHERE codigo = %s", (grupo,)).fetchone()[0]


def test_login_token_y_claves(api):
    r = api.post("/auth/login", json={"codigo": "E000001", "clave": "clave-demo-prueba"}).json()
    assert r["estudiante"]["codigo"] == "E000001"
    from app import tokens
    claims = tokens.verificar(api.app.state.llave.public_key(), r["token"], iss="institucion-dev", aud="sched-engine")
    assert claims["courses"] == ["fis", "mat", "qui"] and claims["exp"] - claims["iat"] == 600
    assert api.post("/auth/login", json={"codigo": "E000001", "clave": "mala"}).status_code == 401
    assert api.post("/auth/login", json={"codigo": "NOEXISTE", "clave": "x"}).status_code == 401
    assert api.get("/estudiantes/me").status_code == 401
    assert api.get("/estudiantes/me", headers={"Authorization": "Bearer basura"}).status_code == 401
    assert api.get("/salud").json() == {"estado": "ok"}


def test_login_no_retiene_una_conexion_mientras_verifica_la_clave(mini, monkeypatch):
    """Antes el inicio de sesión mantenía una conexión del pool durante bcrypt (~0,25 s): 10 inicios a la vez lo agotaban."""
    from app import main as principal
    real = principal.bcrypt.checkpw
    en_uso = []

    with TestClient(crear_app(mini)) as api:
        def espia(clave, hash_):
            st = api.app.state.pool.get_stats()
            en_uso.append(st["pool_size"] - st["pool_available"])
            return real(clave, hash_)

        monkeypatch.setattr(principal.bcrypt, "checkpw", espia)
        assert api.post("/auth/login", json={"codigo": "E000001", "clave": "clave-demo-prueba"}).status_code == 200
    assert en_uso == [0]


def test_una_avalancha_de_inicios_de_sesion_no_bloquea_el_resto(mini, monkeypatch):
    """Con bcrypt lento y más inicios de sesión que conexiones (pool de 10), la API sigue contestando lo demás y no hay más
    verificaciones simultáneas que el límite configurado."""
    import dataclasses
    import time as reloj
    from app import main as principal
    real = principal.bcrypt.checkpw
    candado, ahora, maximo = threading.Lock(), [0], [0]

    def lento(clave, hash_):
        with candado:
            ahora[0] += 1
            maximo[0] = max(maximo[0], ahora[0])
        reloj.sleep(0.6)
        with candado:
            ahora[0] -= 1
        return real(clave, hash_)

    monkeypatch.setattr(principal.bcrypt, "checkpw", lento)
    estados = []
    with TestClient(crear_app(dataclasses.replace(mini, login_simultaneos=3))) as api:
        hilos = [threading.Thread(target=lambda: estados.append(
            api.post("/auth/login", json={"codigo": "E000001", "clave": "clave-demo-prueba"}).status_code)) for _ in range(14)]
        for h in hilos:
            h.start()
        reloj.sleep(0.3)
        inicio = reloj.monotonic()
        assert api.get("/salud").status_code == 200   # necesita una conexión del pool y un hilo: no deben estar ocupados
        assert reloj.monotonic() - inicio < 0.5
        for h in hilos:
            h.join()
    assert estados == [200] * 14
    assert maximo[0] <= 3


def test_muchas_solicitudes_a_la_vez_no_bloquean_el_pool_de_conexiones(mini, monkeypatch):
    """Con más solicitudes simultáneas (70) que hilos (40) y que conexiones (2), todas terminan. Antes, los hilos se quedaban
    esperando conexión dentro de la dependencia y los que ya la tenían no conseguían un hilo: todo esperaba hasta `PoolTimeout`."""
    import dataclasses
    import time as reloj
    real = reglas.asignaturas_habilitadas

    def lenta(con, estudiante):
        reloj.sleep(0.05)
        return real(con, estudiante)

    monkeypatch.setattr(reglas, "asignaturas_habilitadas", lenta)
    with TestClient(crear_app(dataclasses.replace(mini, db_pool_max=2, db_pool_timeout=8))) as api:
        h = entrar(api)
        estados = []
        hilos = [threading.Thread(target=lambda: estados.append(api.get("/estudiantes/me/asignaturas", headers=h).status_code))
                 for _ in range(70)]
        inicio = reloj.monotonic()
        for t in hilos:
            t.start()
        for t in hilos:
            t.join()
        duracion = reloj.monotonic() - inicio
    assert estados == [200] * 70
    assert duracion < 6, f"tardó {duracion:.1f} s: las solicitudes se bloquearon entre sí"


def test_consultas_del_estudiante(api):
    h = entrar(api)
    assert api.get("/estudiantes/me", headers=h).json()["programa"] == "prog"
    assert [a["codigo"] for a in api.get("/estudiantes/me/asignaturas", headers=h).json()] == ["fis", "mat", "qui"]
    g = api.get("/asignaturas/mat/grupos", headers=h).json()
    assert [x["codigo"] for x in g["grupos"]] == ["mat-a", "mat-b"]   # 'viejo' es de otro periodo
    assert g["grupos"][0]["horario"] == [{"dia": 1, "inicio": "08:00", "fin": "10:00"}]


def test_inscribir_cancelar_y_cupo(api, mini):
    h = entrar(api)
    assert api.post("/inscripciones", json={"grupo": "mat-b"}, headers=h).status_code == 201
    assert libre(mini, "mat-b") == 4
    mis = api.get("/estudiantes/me/inscripciones", headers=h).json()
    assert mis["creditos"] == 3 and mis["inscripciones"][0]["grupo"] == "mat-b"
    assert api.delete("/inscripciones/mat-b", headers=h).status_code == 200
    assert libre(mini, "mat-b") == 5
    assert api.delete("/inscripciones/mat-b", headers=h).status_code == 404


def test_reglas_de_inscripcion(api):
    h = entrar(api)
    assert api.post("/inscripciones", json={"grupo": "ext-a"}, headers=h).status_code == 403      # no habilitada
    assert api.post("/inscripciones", json={"grupo": "viejo"}, headers=h).status_code == 409       # otro periodo
    assert api.post("/inscripciones", json={"grupo": "nada"}, headers=h).status_code == 404
    assert api.post("/inscripciones", json={"grupo": "mat-a"}, headers=h).status_code == 201
    assert api.post("/inscripciones", json={"grupo": "mat-a"}, headers=h).status_code == 409       # ya inscrito
    assert "otro grupo" in api.post("/inscripciones", json={"grupo": "mat-b"}, headers=h).json()["detail"]
    r = api.post("/inscripciones", json={"grupo": "fis-a"}, headers=h)                              # choca con mat-a
    assert r.status_code == 409 and "choca" in r.json()["detail"]
    assert api.post("/inscripciones", json={"grupo": "qui-a"}, headers=h).status_code == 201       # 6 de 7 créditos
    api.put("/admin/periodo/max-creditos", json={"max_creditos": 5}, headers=ADMIN)
    h2 = entrar(api, "E000002")
    assert api.post("/inscripciones", json={"grupo": "qui-a"}, headers=h2).status_code == 201
    r = api.post("/inscripciones", json={"grupo": "fis-a"}, headers=h2)                             # 3 + 3 > 5
    assert r.status_code == 422 and "tope" in r.json()["detail"]


def test_sin_cupo(api):
    assert api.post("/inscripciones", json={"grupo": "mat-a"}, headers=entrar(api)).status_code == 201
    r = api.post("/inscripciones", json={"grupo": "mat-a"}, headers=entrar(api, "E000002"))
    assert r.status_code == 409 and "cupo" in r.json()["detail"]


def test_ultimo_cupo_con_concurrencia(mini):
    """Dos pedidos a la vez por el último cupo de mat-a: exactamente uno gana."""
    resultados, barrera = [], threading.Barrier(4)   # 3 hilos + la prueba

    def intentar(est):
        with psycopg.connect(mini.conninfo, row_factory=dict_row) as con:
            barrera.wait()
            try:
                reglas.inscribir(con, est, "mat-a")
                resultados.append("ok")
            except reglas.ErrorNegocio as e:
                resultados.append(e.estado)

    hilos = [threading.Thread(target=intentar, args=(e,)) for e in ("E000001", "E000002", "E000003")]
    for t in hilos:
        t.start()
    barrera.wait()
    for t in hilos:
        t.join()
    assert sorted(map(str, resultados)) == ["409", "409", "ok"]
    assert libre(mini, "mat-a") == 0
    with psycopg.connect(mini.conninfo) as con:
        assert con.execute("SELECT count(*) FROM inscripciones WHERE grupo = 'mat-a'").fetchone()[0] == 1


def test_mismo_estudiante_en_paralelo_no_rompe_choques(mini):
    """Dos pedidos del mismo estudiante a grupos que chocan: solo uno entra."""
    resultados, barrera = [], threading.Barrier(3)

    def intentar(grupo):
        with psycopg.connect(mini.conninfo, row_factory=dict_row) as con:
            barrera.wait()
            try:
                reglas.inscribir(con, "E000001", grupo)
                resultados.append("ok")
            except reglas.ErrorNegocio as e:
                resultados.append(e.estado)

    hilos = [threading.Thread(target=intentar, args=(g,)) for g in ("mat-a", "fis-a")]
    for t in hilos:
        t.start()
    barrera.wait()
    for t in hilos:
        t.join()
    assert sorted(map(str, resultados)) == ["409", "ok"]


def test_administracion(api, mini):
    assert api.put("/admin/periodo/max-creditos", json={"max_creditos": 9}).status_code == 401
    assert api.put("/admin/periodo/max-creditos", json={"max_creditos": 9}, headers={"X-Admin-Clave": "mala"}).status_code == 401
    nuevo = {"codigo": "mat-c", "asignatura": "mat", "cupo_total": 20, "jornada": "noche", "sede": "Sur",
             "horario": [{"dia": 5, "inicio": "18:00", "fin": "20:00"}]}
    assert api.post("/admin/grupos", json=nuevo, headers=ADMIN).status_code == 201
    assert api.post("/admin/grupos", json=nuevo, headers=ADMIN).status_code == 409
    assert api.post("/admin/grupos", json={**nuevo, "codigo": "x", "horario": [{"dia": 5, "inicio": "20:00", "fin": "18:00"}]},
                    headers=ADMIN).status_code == 422
    assert api.post("/admin/grupos", json={**nuevo, "codigo": "mal codigo"}, headers=ADMIN).status_code == 422
    assert libre(mini, "mat-c") == 20
    # cupo_total sube 20 -> 25: cupo_libre sube lo mismo; luego baja más de lo posible
    assert api.put("/admin/grupos/mat-c", json={"cupo_total": 25}, headers=ADMIN).status_code == 200
    assert libre(mini, "mat-c") == 25
    api.put("/admin/grupos/mat-c", json={"cupo_libre": 3}, headers=ADMIN)
    assert api.put("/admin/grupos/mat-c", json={"cupo_total": 10}, headers=ADMIN).status_code == 409   # libre = -12
    assert api.put("/admin/grupos/mat-c", json={"cupo_total": 30, "sede": None,
                                                "horario": [{"dia": 6, "inicio": "07:00", "fin": "09:00"}]}, headers=ADMIN).status_code == 200
    with psycopg.connect(mini.conninfo) as con:
        assert con.execute("SELECT cupo_total, cupo_libre, jornada, sede FROM grupos WHERE codigo='mat-c'").fetchone() == (30, 8, "noche", None)
        assert con.execute("SELECT day, start_minute FROM sdk_grupos WHERE section_id='mat-c'").fetchall() == [(6, 420)]
    assert api.put("/admin/asignaturas/mat/creditos", json={"creditos": 4}, headers=ADMIN).status_code == 200
    with psycopg.connect(mini.conninfo) as con:
        assert con.execute("SELECT credits FROM sdk_asignaturas WHERE course_id='mat'").fetchone()[0] == 4
    assert api.put("/admin/asignaturas/nada/creditos", json={"creditos": 4}, headers=ADMIN).status_code == 404
    # borrar: con inscripciones se rechaza salvo ?forzar=true
    h = entrar(api)
    api.post("/inscripciones", json={"grupo": "mat-b"}, headers=h)
    assert api.delete("/admin/grupos/mat-b", headers=ADMIN).status_code == 409
    r = api.delete("/admin/grupos/mat-b?forzar=true", headers=ADMIN)
    assert r.status_code == 200 and r.json()["inscripciones_borradas"] == 1
    assert api.delete("/admin/grupos/mat-b", headers=ADMIN).status_code == 404
