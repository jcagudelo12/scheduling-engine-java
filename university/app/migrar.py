"""Aplica db/*.sql en orden y deja listo el rol de solo lectura `sdk_lector`."""
from pathlib import Path

import psycopg
from psycopg import sql

DIR_SQL = Path(__file__).resolve().parent.parent / "db"
BLOQUEO = 727001  # candado para que dos arranques simultáneos no migren a la vez


def crear_rol_lector(con, usuario: str, clave: str) -> None:
    if not clave:
        raise RuntimeError("falta UNIVERSIDAD_SDK_CLAVE (la deja university/start.sh en university/.env)")
    existe = con.execute("SELECT 1 FROM pg_roles WHERE rolname = %s", (usuario,)).fetchone()
    verbo = "ALTER" if existe else "CREATE"
    con.execute(sql.SQL(verbo + " ROLE {} LOGIN PASSWORD {}").format(sql.Identifier(usuario), sql.Literal(clave)))


def migrar(conninfo: str, sdk_usuario: str, sdk_clave: str) -> list[str]:
    """Devuelve los archivos aplicados en esta llamada."""
    aplicadas = []
    with psycopg.connect(conninfo, autocommit=False) as con:
        con.execute("SELECT pg_advisory_xact_lock(%s)", (BLOQUEO,))
        con.execute("CREATE TABLE IF NOT EXISTS migraciones (archivo text PRIMARY KEY, aplicada_en timestamptz NOT NULL DEFAULT now())")
        hechas = {f[0] for f in con.execute("SELECT archivo FROM migraciones").fetchall()}
        crear_rol_lector(con, sdk_usuario, sdk_clave)
        for archivo in sorted(DIR_SQL.glob("*.sql")):
            if archivo.name in hechas:
                continue
            con.execute(archivo.read_text(encoding="utf-8"))
            con.execute("INSERT INTO migraciones (archivo) VALUES (%s)", (archivo.name,))
            aplicadas.append(archivo.name)
        con.commit()
    return aplicadas
