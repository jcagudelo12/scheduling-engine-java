"""Cada camino de escritura de la API que cambia lo que el SDK lee debe actualizar `grupos.actualizado_en`
(es la marca de la lectura incremental del SDK, ADR 0010) o, si no toca grupos (créditos, tope, borrados), debe verse
en la huella `sdk_huellas`."""
import psycopg
import pytest
from fastapi.testclient import TestClient

from app.main import crear_app

ADMIN = {"X-Admin-Clave": "admin-de-prueba"}
ANTIGUA = "2000-01-01T00:00:00+00"


@pytest.fixture
def api(mini):
    with TestClient(crear_app(mini)) as c:
        yield c


@pytest.fixture
def envejecer(mini):
    """Pone la marca de TODOS los grupos en el año 2000 y devuelve una función que dice cuáles se tocaron después."""
    def poner():
        with psycopg.connect(mini.conninfo) as con:
            con.execute("UPDATE grupos SET actualizado_en = %s", (ANTIGUA,))

    def tocados() -> set[str]:
        with psycopg.connect(mini.conninfo) as con:
            return {f[0] for f in con.execute(
                "SELECT codigo FROM grupos WHERE actualizado_en > '2001-01-01'").fetchall()}

    poner()
    tocados.reiniciar = poner
    return tocados


def entrar(api, codigo="E000001"):
    r = api.post("/auth/login", json={"codigo": codigo, "clave": "clave-demo-prueba"})
    return {"Authorization": f"Bearer {r.json()['token']}"}


def huellas(cfg):
    with psycopg.connect(cfg.conninfo) as con:
        return con.execute("SELECT group_count, group_id_hash, credits_hash, max_credits FROM sdk_huellas").fetchone()


def test_inscribir_y_cancelar_marcan_el_grupo(api, envejecer):
    h = entrar(api)
    assert api.post("/inscripciones", json={"grupo": "mat-b"}, headers=h).status_code == 201
    assert envejecer() == {"mat-b"}
    envejecer.reiniciar()
    assert api.delete("/inscripciones/mat-b", headers=h).status_code == 200
    assert envejecer() == {"mat-b"}


@pytest.mark.parametrize("cambio", [
    {"cupo_total": 40},
    {"cupo_libre": 2},
    {"jornada": "noche"},
    {"sede": "Sur"},
    {"jornada": None},
    {"horario": [{"dia": 6, "inicio": "07:00", "fin": "09:00"}]},   # solo el horario: el caso fácil de olvidar
])
def test_cada_cambio_administrativo_de_un_grupo_lo_marca(api, envejecer, cambio):
    assert api.put("/admin/grupos/mat-b", json=cambio, headers=ADMIN).status_code == 200
    assert envejecer() == {"mat-b"}


def test_crear_un_grupo_lo_marca_y_cambia_la_huella(api, mini, envejecer):
    antes = huellas(mini)
    nuevo = {"codigo": "mat-c", "asignatura": "mat", "cupo_total": 20, "horario": [{"dia": 5, "inicio": "18:00", "fin": "20:00"}]}
    assert api.post("/admin/grupos", json=nuevo, headers=ADMIN).status_code == 201
    assert envejecer() == {"mat-c"}
    despues = huellas(mini)
    assert despues[0] == antes[0] + 1 and despues[1] != antes[1]


def test_quitar_y_poner_el_horario_marca_el_grupo_y_no_lo_saca_de_la_huella(api, mini, envejecer):
    antes = huellas(mini)
    assert api.put("/admin/grupos/mat-b", json={"sin_horario": True}, headers=ADMIN).status_code == 200
    assert envejecer() == {"mat-b"}
    assert huellas(mini) == antes   # sigue siendo un grupo del catálogo
    with psycopg.connect(mini.conninfo) as con:
        fila = "SELECT day, start_minute, end_minute, no_schedule FROM {} WHERE section_id = 'mat-b'"
        assert con.execute(fila.format("sdk_grupos")).fetchall() == [(None, None, None, 1)]
        assert con.execute(fila.format("sdk_grupos_cambios")).fetchall() == [(None, None, None, 1)]
    envejecer.reiniciar()
    cambio = {"horario": [{"dia": 6, "inicio": "07:00", "fin": "09:00"}]}
    assert api.put("/admin/grupos/mat-b", json=cambio, headers=ADMIN).status_code == 200
    assert envejecer() == {"mat-b"}
    with psycopg.connect(mini.conninfo) as con:
        assert con.execute("SELECT day, start_minute, end_minute, no_schedule FROM sdk_grupos WHERE section_id = 'mat-b'"
                           ).fetchall() == [(6, 420, 540, 0)]


def test_un_grupo_sin_franjas_y_sin_marca_no_sale_ni_cuenta(api, mini):
    antes = huellas(mini)
    with psycopg.connect(mini.conninfo) as con:
        con.execute("DELETE FROM horarios WHERE grupo = 'mat-b'")
    assert huellas(mini)[0] == antes[0] - 1
    with psycopg.connect(mini.conninfo) as con:
        assert con.execute("SELECT count(*) FROM sdk_grupos WHERE section_id = 'mat-b'").fetchone()[0] == 0


def test_el_cambio_de_horario_se_ve_en_la_vista_de_cambios(api, mini, envejecer):
    api.put("/admin/grupos/mat-b", json={"horario": [{"dia": 6, "inicio": "07:00", "fin": "09:00"}]}, headers=ADMIN)
    with psycopg.connect(mini.conninfo) as con:
        filas = con.execute("SELECT section_id, day, start_minute FROM sdk_grupos_cambios WHERE updated_at > '2001-01-01'").fetchall()
    assert filas == [("mat-b", 6, 420)]


def test_borrar_un_grupo_no_deja_marca_pero_cambia_la_huella(api, mini, envejecer):
    antes = huellas(mini)
    assert api.delete("/admin/grupos/mat-b", headers=ADMIN).status_code == 200
    assert envejecer() == set()
    despues = huellas(mini)
    assert despues[0] == antes[0] - 1 and despues[1] != antes[1]


def test_creditos_y_tope_no_tocan_grupos_pero_cambian_la_huella(api, mini, envejecer):
    antes = huellas(mini)
    assert api.put("/admin/asignaturas/mat/creditos", json={"creditos": 4}, headers=ADMIN).status_code == 200
    assert envejecer() == set()
    medio = huellas(mini)
    assert medio[2] != antes[2] and medio[:2] == antes[:2] and medio[3] == antes[3]
    assert api.put("/admin/periodo/max-creditos", json={"max_creditos": 9}, headers=ADMIN).status_code == 200
    assert envejecer() == set()
    final = huellas(mini)
    assert final[3] == 9 and final[2] == medio[2]


def test_una_inscripcion_no_cambia_la_huella(api, mini):
    antes = huellas(mini)
    api.post("/inscripciones", json={"grupo": "mat-b"}, headers=entrar(api))
    assert huellas(mini) == antes
