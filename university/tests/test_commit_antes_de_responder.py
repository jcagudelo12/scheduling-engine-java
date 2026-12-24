"""La transacción se confirma ANTES de responder: quien recibe un 201/200 ya puede leer lo que se hizo.

No se mide con tiempos: el `TestClient` espera a que termine toda la aplicación y ocultaría un commit tardío. Por eso se mira la
base desde OTRA conexión en el momento exacto en que la aplicación envía el estado de la respuesta (`http.response.start`)."""
import psycopg
from fastapi.routing import iter_route_contexts
from fastapi.testclient import TestClient

from app.deps import conexion, cupo_db
from app.main import crear_app


def entrar(api):
    r = api.post("/auth/login", json={"codigo": "E000001", "clave": "clave-demo-prueba"})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


def inscritos(cfg):
    with psycopg.connect(cfg.conninfo) as con:
        return sorted(f[0] for f in con.execute("SELECT grupo FROM inscripciones WHERE estudiante = 'E000001'"))


def al_empezar_a_responder(app, mirar):
    """Envuelve la aplicación ASGI: llama a `mirar(estado)` justo antes de que salga el estado de cada respuesta."""
    async def envuelta(scope, receive, send):
        async def enviar(mensaje):
            if mensaje["type"] == "http.response.start":
                mirar(mensaje["status"])
            await send(mensaje)

        await app(scope, receive, enviar)

    return envuelta


def libres(app):
    """(conexiones prestadas por el pool, cupos de `cupo_db` tomados) en este momento."""
    st = app.state.pool.get_stats()
    return st["pool_size"] - st["pool_available"], app.state.config.db_pool_max - app.state.cupos_db._value


def test_al_responder_la_inscripcion_y_la_cancelacion_ya_estan_confirmadas(mini):
    app = crear_app(mini)
    visto = []
    with TestClient(al_empezar_a_responder(app, lambda estado: visto.append((estado, inscritos(mini), libres(app))))) as api:
        h = entrar(api)
        visto.clear()
        assert api.post("/inscripciones/lote", json={"grupos": ["mat-b", "qui-a"]}, headers=h).status_code == 201
        assert api.delete("/inscripciones/qui-a", headers=h).status_code == 200
    # Además, la conexión ya volvió al pool y el cupo ya se liberó.
    assert visto == [(201, ["mat-b", "qui-a"], (0, 0)), (200, ["mat-b"], (0, 0))]


def test_si_falla_el_commit_responde_500_y_no_201(mini):
    # Una restricción diferida solo se comprueba al confirmar: las consultas van bien y lo que falla es el COMMIT.
    with psycopg.connect(mini.conninfo) as con:
        con.execute("""CREATE FUNCTION fallar_al_confirmar() RETURNS trigger LANGUAGE plpgsql AS
                       $$ BEGIN RAISE EXCEPTION 'fallo provocado al confirmar'; END $$""")
        con.execute("""CREATE CONSTRAINT TRIGGER fallo_al_confirmar AFTER INSERT ON inscripciones
                       DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION fallar_al_confirmar()""")
    app = crear_app(mini)
    with TestClient(app, raise_server_exceptions=False) as api:
        r = api.post("/inscripciones/lote", json={"grupos": ["mat-b"]}, headers=entrar(api))
        assert r.status_code == 500, r.text
        assert libres(app) == (0, 0)
    assert inscritos(mini) == []


def _dependencias(dependant):
    for d in dependant.dependencies:
        yield d
        yield from _dependencias(d)


def test_todas_las_rutas_usan_la_conexion_que_confirma_antes_de_responder(cfg):
    """Sin base de datos: revisa cómo declaró cada ruta sus dependencias. Ver `CONEXION` en app/deps.py."""
    usan, mal = 0, []
    for ruta in iter_route_contexts(crear_app(cfg).routes):
        if not getattr(ruta, "dependant", None):
            continue   # /docs y /openapi.json
        for d in _dependencias(ruta.dependant):
            if d.call in (conexion, cupo_db):
                usan += d.call is conexion
                if d.scope != "function":
                    mal.append((ruta.path, d.call.__name__, d.scope))
    assert usan >= 13 and not mal, (usan, mal)
