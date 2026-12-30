"""Grupos que duran solo parte del periodo (ADR 0025): la regla de cruce, la API de administración, la inscripción y la
migración 007 sobre una base que ya tenía datos."""
import shutil
from datetime import date, time, timedelta

import psycopg
import pytest
from fastapi.testclient import TestClient

from app import migrar as migrar_mod
from app.main import crear_app
from app.reglas import _chocan, _hay_fecha_comun_en

ADMIN = {"X-Admin-Clave": "admin-de-prueba"}
# 2027-01-18 es lunes; 2027-03-14 y 2027-05-23 son domingos.
PRIMERA = {"fecha_inicio": "2027-01-18", "fecha_fin": "2027-03-14"}
SEGUNDA = {"fecha_inicio": "2027-03-15", "fecha_fin": "2027-05-23"}
SIN_FECHAS = {"fecha_inicio": None, "fecha_fin": None}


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


def cambiar(api, codigo, cuerpo):
    return api.put(f"/admin/grupos/{codigo}", json=cuerpo, headers=ADMIN)


def rango(inicio, fin):
    return date.fromisoformat(inicio), date.fromisoformat(fin)


# ------------------------------------------------------------------ la regla, sin base de datos

@pytest.mark.parametrize("dia,a,b,esperado", [
    (1, None, None, True),
    (1, rango("2027-01-18", "2027-03-14"), None, True),
    (1, rango("2027-01-18", "2027-03-14"), rango("2027-03-15", "2027-05-23"), False),
    # Frontera compartida: el lunes 15 de marzo es de los dos, así que los lunes chocan y los demás días no.
    (1, rango("2027-01-18", "2027-03-15"), rango("2027-03-15", "2027-05-23"), True),
    (2, rango("2027-01-18", "2027-03-15"), rango("2027-03-15", "2027-05-23"), False),
    (7, rango("2027-01-18", "2027-03-15"), rango("2027-03-15", "2027-05-23"), False),
    # Un grupo de tres días (lunes a miércoles) no choca con una clase del viernes de todo el periodo.
    (3, rango("2027-01-18", "2027-01-20"), None, True),
    (5, rango("2027-01-18", "2027-01-20"), None, False),
    (5, None, rango("2027-01-18", "2027-01-20"), False),
    # Rango común que va de sábado a lunes: tiene sábado, domingo y lunes.
    (7, rango("2027-01-23", "2027-01-25"), rango("2027-01-01", "2027-02-01"), True),
    (1, rango("2027-01-23", "2027-01-25"), None, True),
    (2, rango("2027-01-23", "2027-01-25"), None, False),
])
def test_fecha_comun_en_un_dia_de_la_semana(dia, a, b, esperado):
    assert _hay_fecha_comun_en(dia, a, b) is esperado
    assert _hay_fecha_comun_en(dia, b, a) is esperado


def test_la_regla_coincide_con_recorrer_las_fechas_una_por_una():
    base = date(2027, 1, 18)
    rangos = [(base + timedelta(i), base + timedelta(i + largo)) for i in range(0, 9) for largo in range(0, 9)]
    for a in rangos:
        for b in rangos:
            comunes = {base + timedelta(n) for n in range(20)
                       if a[0] <= base + timedelta(n) <= a[1] and b[0] <= base + timedelta(n) <= b[1]}
            for dia in range(1, 8):
                assert _hay_fecha_comun_en(dia, a, b) == any(f.isoweekday() == dia for f in comunes), (dia, a, b)


def test_las_fechas_no_crean_cruces_entre_franjas_que_no_se_solapan():
    lunes_8, lunes_10 = [(1, time(8), time(10))], [(1, time(10), time(12))]
    assert _chocan(lunes_8, lunes_8)
    assert not _chocan(lunes_8, lunes_10)
    assert not _chocan(lunes_8, lunes_8, rango("2027-01-18", "2027-03-14"), rango("2027-03-15", "2027-05-23"))


# ------------------------------------------------------------------ administración

def test_crear_cambiar_y_quitar_las_fechas(api, mini):
    nuevo = {"codigo": "mat-m", "asignatura": "mat", "cupo_total": 20, **PRIMERA,
             "horario": [{"dia": 1, "inicio": "08:00", "fin": "10:00"}]}
    assert api.post("/admin/grupos", json=nuevo, headers=ADMIN).status_code == 201
    g = grupo(api, "mat-m")
    assert (g["fecha_inicio"], g["fecha_fin"]) == ("2027-01-18", "2027-03-14")
    assert "fecha_inicio" not in grupo(api, "mat-a") and "fecha_fin" not in grupo(api, "mat-a")   # como siempre

    assert cambiar(api, "mat-m", SEGUNDA).status_code == 200
    assert cambiar(api, "mat-m", {"fecha_fin": "2027-05-30"}).status_code == 200   # una sola, si ya había las dos
    assert cambiar(api, "mat-m", {"cupo_total": 25}).status_code == 200            # otros cambios no las tocan
    g = grupo(api, "mat-m")
    assert (g["fecha_inicio"], g["fecha_fin"]) == ("2027-03-15", "2027-05-30")
    assert cambiar(api, "mat-m", SIN_FECHAS).status_code == 200
    assert "fecha_inicio" not in grupo(api, "mat-m") and "fecha_fin" not in grupo(api, "mat-m")


@pytest.mark.parametrize("fechas", [
    {"fecha_inicio": "2027-01-18"},
    {"fecha_fin": "2027-03-14"},
    {"fecha_inicio": "2027-03-14", "fecha_fin": "2027-01-18"},
    {"fecha_inicio": "2027-02-30", "fecha_fin": "2027-03-14"},
    {"fecha_inicio": "18/01/2027", "fecha_fin": "2027-03-14"},
])
def test_fechas_invalidas_dan_422_y_no_cambian_nada(api, fechas):
    nuevo = {"codigo": "mat-m", "asignatura": "mat", "cupo_total": 20,
             "horario": [{"dia": 1, "inicio": "08:00", "fin": "10:00"}], **fechas}
    assert api.post("/admin/grupos", json=nuevo, headers=ADMIN).status_code == 422
    assert api.delete("/admin/grupos/mat-m", headers=ADMIN).status_code == 404
    assert cambiar(api, "mat-b", {"cupo_total": 40, **fechas}).status_code == 422
    g = grupo(api, "mat-b")
    assert g["cupo_total"] == 30 and "fecha_inicio" not in g and "fecha_fin" not in g


def test_quitar_o_dejar_una_sola_fecha_da_422(api):
    assert cambiar(api, "mat-b", PRIMERA).status_code == 200
    for cuerpo in ({"fecha_inicio": None}, {"fecha_fin": None}, {"fecha_fin": "2027-01-01"}):
        assert cambiar(api, "mat-b", cuerpo).status_code == 422, cuerpo
    assert grupo(api, "mat-b")["fecha_fin"] == "2027-03-14"


def test_la_base_tambien_exige_las_dos_fechas_en_orden(mini):
    for inicio, fin in (("2027-01-18", None), (None, "2027-01-18"), ("2027-01-19", "2027-01-18")):
        with psycopg.connect(mini.conninfo) as con, pytest.raises(psycopg.errors.CheckViolation):
            con.execute("UPDATE grupos SET fecha_inicio = %s, fecha_fin = %s WHERE codigo = 'mat-a'", (inicio, fin))


def test_cambiar_las_fechas_marca_el_grupo_y_sale_en_las_vistas(api, mini):
    def fila():
        with psycopg.connect(mini.conninfo) as con:
            return con.execute("SELECT updated_at, start_date, end_date FROM sdk_grupos_cambios "
                               "WHERE section_id = 'mat-b'").fetchone()

    antes = fila()
    assert antes[1:] == (None, None)
    assert cambiar(api, "mat-b", PRIMERA).status_code == 200
    despues = fila()
    assert despues[0] > antes[0] and despues[1:] == rango("2027-01-18", "2027-03-14")
    assert cambiar(api, "mat-b", SIN_FECHAS).status_code == 200
    assert fila()[0] > despues[0] and fila()[1:] == (None, None)


# ------------------------------------------------------------------ inscripción

def misma_hora_que_mat_a(api):
    """fis-a queda el lunes a la misma hora que mat-a."""
    assert cambiar(api, "fis-a", {"horario": [{"dia": 1, "inicio": "08:00", "fin": "10:00"}]}).status_code == 200


def test_dos_mitades_a_la_misma_hora_se_inscriben_juntas_y_suman_creditos(api):
    misma_hora_que_mat_a(api)
    assert cambiar(api, "mat-a", PRIMERA).status_code == 200
    assert cambiar(api, "fis-a", SEGUNDA).status_code == 200
    h = entrar(api)
    r = api.post("/inscripciones/lote", json={"grupos": ["mat-a", "fis-a"]}, headers=h)
    assert r.status_code == 201, r.json()
    mias = api.get("/estudiantes/me/inscripciones", headers=h).json()
    assert mias["creditos"] == 6
    assert [(i["grupo"], i["fecha_inicio"], i["fecha_fin"]) for i in mias["inscripciones"]] == [
        ("fis-a", "2027-03-15", "2027-05-23"), ("mat-a", "2027-01-18", "2027-03-14")]


@pytest.mark.parametrize("fechas_mat,fechas_fis,estado", [
    (SIN_FECHAS, SIN_FECHAS, 409),
    (PRIMERA, SIN_FECHAS, 409),                                                  # sin fechas = todo el periodo
    ({**PRIMERA, "fecha_fin": "2027-03-15"}, SEGUNDA, 409),                      # comparten un lunes, el día de la clase
    (PRIMERA, {**SEGUNDA, "fecha_inicio": "2027-03-14"}, 201),                   # comparten un domingo, sin clase
])
def test_cruce_al_inscribir_uno_por_uno(api, fechas_mat, fechas_fis, estado):
    misma_hora_que_mat_a(api)
    assert cambiar(api, "mat-a", fechas_mat).status_code == 200
    assert cambiar(api, "fis-a", fechas_fis).status_code == 200
    h = entrar(api)
    assert api.post("/inscripciones", json={"grupo": "mat-a"}, headers=h).status_code == 201
    r = api.post("/inscripciones", json={"grupo": "fis-a"}, headers=h)
    assert r.status_code == estado, r.json()
    if estado == 409:
        assert r.json()["codigo"] == "choque_de_horario"
    else:
        assert "fecha_inicio" not in api.get("/asignaturas/qui/grupos", headers=h).json()["grupos"][0]


def test_la_migracion_007_conserva_los_datos_y_los_permisos(cfg, tmp_path, monkeypatch):
    with psycopg.connect(cfg.conninfo, autocommit=True) as con:
        con.execute("DROP SCHEMA public CASCADE")
        con.execute("CREATE SCHEMA public")
    for archivo in sorted(migrar_mod.DIR_SQL.glob("00[1-6]_*.sql")):
        shutil.copy(archivo, tmp_path)
    with monkeypatch.context() as m:
        m.setattr(migrar_mod, "DIR_SQL", tmp_path)
        assert len(migrar_mod.migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave)) == 6

    with psycopg.connect(cfg.conninfo) as con:
        con.execute("INSERT INTO periodos VALUES ('2027-1', true, 7)")
        con.execute("INSERT INTO asignaturas VALUES ('mat', 'Matemáticas', 3)")
        con.execute("""INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, sin_horario)
                       VALUES ('mat-v', 'mat', '2027-1', 30, 7, true)""")

    assert migrar_mod.migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave) == ["007_grupos_con_fechas.sql"]

    lector = f"host={cfg.db_host} port={cfg.db_puerto} dbname={cfg.db_nombre} user={cfg.sdk_usuario} password={cfg.sdk_clave}"
    with psycopg.connect(lector) as con:
        esperada = [("mat-v", "mat", 30, 7, None, None, None, None, None, 1, None, None)]
        assert con.execute("SELECT * FROM sdk_grupos").fetchall() == esperada
        cambios = con.execute("SELECT * FROM sdk_grupos_cambios")
        assert [c.name for c in cambios.description][-2:] == ["start_date", "end_date"]
        assert len(cambios.fetchall()) == 1
        assert con.execute("SELECT group_count FROM sdk_huellas").fetchone()[0] == 1
