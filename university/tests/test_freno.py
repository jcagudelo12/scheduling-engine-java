"""Freno progresivo del inicio de sesión (app/freno.py): por código, en memoria, con respuesta 429 + Retry-After."""
import dataclasses

import bcrypt
import pytest
from fastapi.testclient import TestClient

from app.freno import FrenoLogin
from app.main import crear_app


class Reloj:
    def __init__(self):
        self.t = 1000.0

    def __call__(self):
        return self.t


def test_bloqueo_progresivo_y_olvido():
    reloj = Reloj()
    f = FrenoLogin(fallos_max=3, base=30, tope=100, olvido=3600, reloj=reloj)
    for _ in range(2):
        f.fallo("E1")
    assert f.espera("E1") == 0, "antes del 3.er fallo no se frena"
    f.fallo("E1")
    assert f.espera("E1") == 30
    reloj.t += 10
    assert f.espera("E1") == 20
    reloj.t += 20
    assert f.espera("E1") == 0
    f.fallo("E1")                       # 4.º fallo: el doble
    assert f.espera("E1") == 60
    reloj.t += 60
    f.fallo("E1")                       # 5.º: 120, pero el tope es 100
    assert f.espera("E1") == 100
    assert f.espera("E2") == 0, "los demás códigos no se ven afectados"
    reloj.t += 3601                     # una hora sin fallos: se olvida todo
    f.fallo("E1")
    assert f.espera("E1") == 0


def test_un_exito_borra_el_historial_y_fallos_max_cero_lo_apaga():
    f = FrenoLogin(fallos_max=2, base=30, reloj=Reloj())
    f.fallo("E1")
    f.exito("E1")
    f.fallo("E1")
    assert f.espera("E1") == 0
    sin = FrenoLogin(fallos_max=0, reloj=Reloj())
    for _ in range(50):
        sin.fallo("E1")
    assert sin.espera("E1") == 0


def test_la_memoria_esta_acotada():
    reloj = Reloj()
    f = FrenoLogin(fallos_max=5, max_codigos=100, reloj=reloj)
    for i in range(1000):
        f.fallo(f"X{i}")
    assert len(f._por_codigo) <= 100


@pytest.fixture
def api(mini):
    reloj = Reloj()
    with TestClient(crear_app(dataclasses.replace(mini, login_fallos_max=3, login_bloqueo_base=30))) as c:
        c.app.state.freno.reloj = reloj
        c.reloj = reloj
        yield c


def entrar(api, codigo="E000001", clave="clave-demo-prueba"):
    return api.post("/auth/login", json={"codigo": codigo, "clave": clave})


def test_tras_los_fallos_se_responde_429_con_el_mismo_mensaje_y_sin_ni_verificar_la_clave(api, monkeypatch):
    for _ in range(3):
        r = entrar(api, clave="mala")
        assert r.status_code == 401 and r.json() == {"detail": "Código o clave incorrectos."}
    verificadas = []
    real = bcrypt.checkpw
    monkeypatch.setattr(bcrypt, "checkpw", lambda *a: verificadas.append(1) or real(*a))
    r = entrar(api)   # clave CORRECTA, pero el código está bloqueado
    assert r.status_code == 429 and r.json() == {"detail": "Código o clave incorrectos."}
    assert r.headers["Retry-After"] == "30"
    assert verificadas == [], "bloqueado: no se gasta CPU en bcrypt"
    assert entrar(api, "E000002").status_code == 200, "otra cuenta no se ve afectada"
    api.reloj.t += 31
    assert entrar(api).status_code == 200
    assert verificadas == [1, 1]
    # un éxito reinicia la cuenta: otros 2 fallos no bloquean
    entrar(api, clave="mala")
    entrar(api, clave="mala")
    assert entrar(api).status_code == 200


def test_el_bloqueo_crece_y_tambien_frena_codigos_inexistentes(api):
    for _ in range(3):
        entrar(api, "NOEXISTE", "x")
    r = entrar(api, "NOEXISTE", "x")
    assert r.status_code == 429 and r.headers["Retry-After"] == "30", "igual que un código real: no delata cuáles existen"
    api.reloj.t += 31
    assert entrar(api, "NOEXISTE", "x").status_code == 401    # 4.º fallo
    r = entrar(api, "NOEXISTE", "x")
    assert r.status_code == 429 and r.headers["Retry-After"] == "60"


def test_clave_demasiado_larga_es_422(api):
    assert entrar(api, clave="a" * 129).status_code == 422
    assert entrar(api, "E" * 65, "x").status_code == 422
    assert entrar(api, clave="a" * 128).status_code == 401
