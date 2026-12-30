"""Grupos sin horario (virtuales asincrónicos, ADR 0022): la API de administración, la inscripción y la migración 005
sobre una base que ya tenía datos."""
import shutil

import psycopg
import pytest
from fastapi.testclient import TestClient

from app import migrar as migrar_mod
from app.main import crear_app

ADMIN = {"X-Admin-Clave": "admin-de-prueba"}
VIRTUAL = {"codigo": "mat-v", "asignatura": "mat", "cupo_total": 20, "sin_horario": True}
FRANJA = {"dia": 6, "inicio": "07:00", "fin": "09:00"}


@pytest.fixture
def api(mini):
    with TestClient(crear_app(mini)) as c:
        yield c


def entrar(api, codigo="E000001"):
    r = api.post("/auth/login", json={"codigo": codigo, "clave": "clave-demo-prueba"})
    return {"Authorization": f"Bearer {r.json()['token']}"}


def grupo(api, codigo, asignatura="mat"):
    r = api.get(f"/asignaturas/{asignatura}/grupos", headers=entrar(api))
    return next(g for g in r.json()["grupos"] if g["codigo"] == codigo)


@pytest.mark.parametrize("extra", [{}, {"horario": []}])
def test_crear_un_grupo_sin_horario(api, extra):
    assert api.post("/admin/grupos", json={**VIRTUAL, **extra}, headers=ADMIN).status_code == 201
    g = grupo(api, "mat-v")
    assert (g["sin_horario"], g["horario"]) == (True, [])
    assert grupo(api, "mat-a")["sin_horario"] is False


@pytest.mark.parametrize("cuerpo", [
    {**VIRTUAL, "horario": [FRANJA]},                     # marcado y con franjas
    {**VIRTUAL, "sin_horario": False},                    # normal sin franjas
    {**VIRTUAL, "sin_horario": False, "horario": []},
    {**VIRTUAL, "sin_horario": None},
    {**VIRTUAL, "horario": None},
])
def test_crear_un_grupo_contradictorio_da_422(api, cuerpo):
    assert api.post("/admin/grupos", json=cuerpo, headers=ADMIN).status_code == 422
    assert api.delete("/admin/grupos/mat-v", headers=ADMIN).status_code == 404   # no quedó nada


def test_cambiar_entre_con_horario_y_sin_horario(api, mini):
    def franjas():
        with psycopg.connect(mini.conninfo) as con:
            return con.execute("SELECT count(*) FROM horarios WHERE grupo = 'mat-b'").fetchone()[0]

    def cambiar(cuerpo):
        return api.put("/admin/grupos/mat-b", json=cuerpo, headers=ADMIN).status_code

    assert cambiar({"sin_horario": False}) == 200       # ya era un grupo normal: no cambia nada
    assert cambiar({"sin_horario": True}) == 200        # se borran las franjas
    assert (franjas(), grupo(api, "mat-b")["sin_horario"]) == (0, True)
    # Cambios que no tocan el horario no quitan la marca.
    assert cambiar({"cupo_total": 40}) == 200
    assert cambiar({"sin_horario": True, "horario": []}) == 200
    assert cambiar({"horario": []}) == 200
    assert grupo(api, "mat-b")["sin_horario"] is True
    # Contradicciones: 422 y todo queda igual.
    for cuerpo in ({"sin_horario": False}, {"sin_horario": False, "horario": []}, {"sin_horario": True, "horario": [FRANJA]},
                   {"sin_horario": None}, {"horario": None}):
        assert cambiar(cuerpo) == 422, cuerpo
    assert (franjas(), grupo(api, "mat-b")["sin_horario"]) == (0, True)
    # Mandar franjas quita la marca.
    assert cambiar({"horario": [FRANJA]}) == 200
    assert (franjas(), grupo(api, "mat-b")["sin_horario"]) == (1, False)
    assert cambiar({"horario": []}) == 422
    assert cambiar({"sin_horario": True}) == 200
    assert cambiar({"sin_horario": False, "horario": [FRANJA]}) == 200
    assert (franjas(), grupo(api, "mat-b")["sin_horario"]) == (1, False)


def test_un_grupo_sin_horario_se_inscribe_sin_cruces_pero_con_cupo_y_creditos(api):
    assert api.post("/admin/grupos", json={**VIRTUAL, "cupo_total": 1}, headers=ADMIN).status_code == 201
    h = entrar(api)
    assert api.post("/inscripciones", json={"grupo": "fis-a"}, headers=h).status_code == 201
    r = api.post("/inscripciones", json={"grupo": "mat-v"}, headers=h)
    assert r.status_code == 201 and r.json()["cupo_libre"] == 0
    mias = api.get("/estudiantes/me/inscripciones", headers=h).json()
    assert mias["creditos"] == 6
    assert [(i["grupo"], i["sin_horario"], i["horario"] == []) for i in mias["inscripciones"]] == [
        ("fis-a", False, False), ("mat-v", True, True)]
    r = api.post("/inscripciones", json={"grupo": "mat-v"}, headers=entrar(api, "E000002"))
    assert r.status_code == 409 and r.json()["codigo"] == "sin_cupo"
    r = api.post("/inscripciones", json={"grupo": "qui-a"}, headers=h)     # 9 créditos con tope 7
    assert r.status_code == 422 and r.json()["codigo"] == "tope_de_creditos"


def test_la_migracion_005_conserva_los_datos_y_los_permisos(cfg, tmp_path, monkeypatch):
    with psycopg.connect(cfg.conninfo, autocommit=True) as con:
        con.execute("DROP SCHEMA public CASCADE")
        con.execute("CREATE SCHEMA public")
    for archivo in sorted(migrar_mod.DIR_SQL.glob("00[1-4]_*.sql")):
        shutil.copy(archivo, tmp_path)
    with monkeypatch.context() as m:
        m.setattr(migrar_mod, "DIR_SQL", tmp_path)
        assert len(migrar_mod.migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave)) == 4

    with psycopg.connect(cfg.conninfo) as con:
        con.execute("INSERT INTO periodos VALUES ('2027-1', true, 7)")
        con.execute("INSERT INTO asignaturas VALUES ('mat', 'Matemáticas', 3)")
        con.execute("""INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre)
                       VALUES ('mat-a', 'mat', '2027-1', 30, 7)""")
        con.execute("INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES ('mat-a', 1, '08:00', '10:00')")

    assert migrar_mod.migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave)[0] == "005_grupos_sin_horario.sql"

    lector = f"host={cfg.db_host} port={cfg.db_puerto} dbname={cfg.db_nombre} user={cfg.sdk_usuario} password={cfg.sdk_clave}"
    with psycopg.connect(lector) as con:
        esperada = [("mat-a", "mat", 30, 7, None, None, 1, 480, 600, 0, None, None)]   # 007 agrega las dos fechas
        assert con.execute("SELECT * FROM sdk_grupos").fetchall() == esperada
        cambios = con.execute("SELECT * FROM sdk_grupos_cambios")
        assert [c.name for c in cambios.description][-4:] == ["updated_at", "no_schedule", "start_date", "end_date"]
        assert len(cambios.fetchall()) == 1
        assert con.execute("SELECT group_count FROM sdk_huellas").fetchone()[0] == 1
