"""Fixtures: una base PostgreSQL desechable en Docker. Sin Docker, las pruebas que la necesitan se OMITEN con el motivo...
salvo que `CI=true`: en integración continua faltar Docker es un error, no un permiso para no probar nada."""
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

import psycopg
import pytest
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, NoEncryption, PrivateFormat

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app import config as cfg_mod  # noqa: E402
from app.migrar import migrar  # noqa: E402

IMAGEN = "postgres:17.12-alpine"
CLAVE_BD = "clave-de-prueba"


def _sin_base(motivo: str):
    """Omite la prueba (desarrollo) o la hace fallar (CI=true): que no corran no puede pasar desapercibido en CI."""
    if os.environ.get("CI", "").strip().lower() == "true":
        pytest.fail(f"{motivo} (CI=true: aquí no se omite)", pytrace=False)
    pytest.skip(motivo)


def esperar_hasta(condicion, motivo: str, tiempo: float = 15.0, paso: float = 0.01):
    """Espera a que `condicion()` sea cierta; falla con `motivo` si no ocurre en `tiempo` segundos. Sustituye a los `sleep` que
    «esperaban lo suficiente»: sigue en cuanto pasa lo esperado y solo agota el plazo si algo de verdad se rompió."""
    limite = time.monotonic() + tiempo
    while not condicion():
        if time.monotonic() > limite:
            pytest.fail(f"no ocurrió a tiempo: {motivo}")
        time.sleep(paso)


def _docker(*args, **kw):
    return subprocess.run(["docker", *args], capture_output=True, text=True, **kw)


@pytest.fixture(scope="session")
def pg_conninfo():
    if not shutil.which("docker") or _docker("info").returncode != 0:
        _sin_base("Docker no está disponible: estas pruebas necesitan un PostgreSQL real (se lanza uno desechable)")
    r = _docker("run", "--rm", "-d", "-e", f"POSTGRES_PASSWORD={CLAVE_BD}", "-p", "127.0.0.1:0:5432", IMAGEN)
    if r.returncode != 0:
        _sin_base(f"No pude arrancar {IMAGEN}: {r.stderr.strip()[:200]}")
    cid = r.stdout.strip()
    try:
        puerto = _docker("port", cid, "5432/tcp").stdout.strip().splitlines()[0].rsplit(":", 1)[1]
        conninfo = f"host=127.0.0.1 port={puerto} dbname=postgres user=postgres password={CLAVE_BD}"
        for _ in range(60):
            try:
                psycopg.connect(conninfo, connect_timeout=2).close()
                break
            except psycopg.OperationalError:
                time.sleep(0.5)
        else:
            _sin_base("PostgreSQL desechable no respondió a tiempo")
        yield {"host": "127.0.0.1", "puerto": int(puerto)}
    finally:
        _docker("stop", "-t", "1", cid)


@pytest.fixture(scope="session")
def llave_pem(tmp_path_factory):
    ruta = tmp_path_factory.mktemp("llaves") / "prueba.key"
    llave = Ed25519PrivateKey.generate()
    ruta.write_bytes(llave.private_bytes(Encoding.PEM, PrivateFormat.PKCS8, NoEncryption()))
    return ruta


@pytest.fixture
def cfg(pg_conninfo, llave_pem):
    return cfg_mod.Config(
        db_host=pg_conninfo["host"], db_puerto=pg_conninfo["puerto"], db_nombre="postgres", db_usuario="postgres",
        db_clave=CLAVE_BD, sdk_usuario="sdk_lector", sdk_clave="clave-sdk-de-prueba", clave_demo="clave-demo-prueba",
        clave_admin="admin-de-prueba", jwt_llave=str(llave_pem), jwt_kid="dev-1", jwt_iss="institucion-dev",
        jwt_aud="sched-engine")


@pytest.fixture
def base(cfg):
    """Base vacía con el esquema recién migrado."""
    with psycopg.connect(cfg.conninfo, autocommit=True) as con:
        con.execute("DROP SCHEMA public CASCADE")
        con.execute("CREATE SCHEMA public")
    migrar(cfg.conninfo, cfg.sdk_usuario, cfg.sdk_clave)
    return cfg


@pytest.fixture
def mini(base):
    """Datos mínimos escritos a mano: 1 programa, 4 asignaturas de nivel 1, grupos con horarios y 3 estudiantes."""
    import bcrypt
    h = bcrypt.hashpw(base.clave_demo.encode(), bcrypt.gensalt(4)).decode()
    with psycopg.connect(base.conninfo) as con:
        con.execute("INSERT INTO periodos VALUES ('2027-1', true, 7), ('2026-2', false, 0)")
        con.execute("INSERT INTO programas (slug, nombre) VALUES ('prog', 'Programa'), ('otro', 'Otro')")
        con.execute("INSERT INTO asignaturas VALUES ('mat', 'Matemáticas', 3), ('fis', 'Física', 3), ('qui', 'Química', 3), ('ext', 'Extra', 2)")
        con.execute("INSERT INTO plan_estudios VALUES ('prog', 1, 'mat'), ('prog', 1, 'fis'), ('prog', 1, 'qui'), ('otro', 1, 'ext')")
        # mat-a lunes 08-10; mat-b martes 08-10; fis-a lunes 09-11 (choca con mat-a); qui-a miércoles 08-10; ext-a jueves
        con.execute("""INSERT INTO grupos (codigo, asignatura, periodo, cupo_total, cupo_libre, jornada, sede) VALUES
            ('mat-a', 'mat', '2027-1', 30, 1, 'mañana', 'Norte'), ('mat-b', 'mat', '2027-1', 30, 5, NULL, NULL),
            ('fis-a', 'fis', '2027-1', 30, 5, 'mañana', NULL), ('qui-a', 'qui', '2027-1', 30, 5, 'mañana', NULL),
            ('ext-a', 'ext', '2027-1', 30, 5, NULL, NULL), ('viejo', 'mat', '2026-2', 30, 5, NULL, NULL)""")
        con.execute("""INSERT INTO horarios (grupo, dia, hora_inicio, hora_fin) VALUES
            ('mat-a', 1, '08:00', '10:00'), ('mat-b', 2, '08:00', '10:00'), ('fis-a', 1, '09:00', '11:00'),
            ('qui-a', 3, '08:00', '10:00'), ('ext-a', 4, '08:00', '10:00'), ('viejo', 5, '08:00', '10:00')""")
        for c in ("E000001", "E000002", "E000003"):
            con.execute("INSERT INTO estudiantes VALUES (%s, 'Estudiante de prueba', 'prog', 1, %s)", (c, h))
        con.execute("INSERT INTO estudiantes VALUES ('E000009', 'Otro programa', 'otro', 1, %s)", (h,))
    return base


@pytest.fixture
def esperando_bloqueo(cfg):
    """Función que dice cuántas conexiones de la base están esperando un bloqueo de fila ahora mismo."""
    def cuantas() -> int:
        with psycopg.connect(cfg.conninfo, autocommit=True) as con:
            return con.execute("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                               "AND datname = current_database()").fetchone()[0]
    return cuantas
