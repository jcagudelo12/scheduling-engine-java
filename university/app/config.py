"""Configuración leída de variables de entorno (las deja university/.env; ver docker-compose.yml)."""
import os
from dataclasses import dataclass

from psycopg.conninfo import make_conninfo


@dataclass(frozen=True)
class Config:
    db_host: str
    db_puerto: int
    db_nombre: str
    db_usuario: str
    db_clave: str
    sdk_usuario: str
    sdk_clave: str
    clave_demo: str
    clave_admin: str
    jwt_llave: str      # ruta de la llave privada Ed25519 (PKCS#8 PEM)
    jwt_kid: str
    jwt_iss: str
    jwt_aud: str
    jwt_ttl: int = 600  # el motor acepta como máximo 900 s
    db_pool_max: int = 10        # conexiones del pool de cada proceso (y solicitudes que usan la base a la vez)
    db_pool_timeout: float = 30  # segundos que se espera una conexión antes de fallar
    login_simultaneos: int = 0   # verificaciones de clave (bcrypt) a la vez; 0 = los núcleos que el proceso puede usar
    login_fallos_max: int = 5    # claves erróneas seguidas de un mismo código tras las cuales se frena (0 = sin freno); ver app/freno.py
    login_bloqueo_base: float = 30  # segundos del primer bloqueo; se duplica con cada fallo más, hasta 15 minutos

    @property
    def conninfo(self) -> str:
        # make_conninfo entrecomilla y escapa los valores: una clave con espacios, comillas o `=` no rompe la cadena.
        return make_conninfo(host=self.db_host, port=self.db_puerto, dbname=self.db_nombre, user=self.db_usuario,
                             password=self.db_clave)


def desde_entorno() -> Config:
    env = os.environ
    return Config(
        db_host=env.get("UNIVERSIDAD_DB_HOST", "127.0.0.1"),
        db_puerto=int(env.get("UNIVERSIDAD_DB_PUERTO", "5432")),
        db_nombre=env.get("UNIVERSIDAD_DB_NOMBRE", "universidad"),
        db_usuario=env.get("UNIVERSIDAD_DB_USUARIO", "universidad"),
        db_clave=env.get("UNIVERSIDAD_DB_CLAVE", ""),
        sdk_usuario="sdk_lector",
        sdk_clave=env.get("UNIVERSIDAD_SDK_CLAVE", ""),
        clave_demo=env.get("UNIVERSIDAD_CLAVE_DEMO", ""),
        clave_admin=env.get("UNIVERSIDAD_CLAVE_ADMIN", ""),
        jwt_llave=env.get("UNIVERSIDAD_JWT_LLAVE", "/run/secrets/jwt.key"),
        jwt_kid=env.get("UNIVERSIDAD_JWT_KID", "dev-1"),
        jwt_iss=env.get("UNIVERSIDAD_JWT_ISS", "institucion-dev"),
        jwt_aud=env.get("UNIVERSIDAD_JWT_AUD", "sched-engine"),
        db_pool_max=int(env.get("UNIVERSIDAD_DB_POOL", "10")),
        db_pool_timeout=float(env.get("UNIVERSIDAD_DB_POOL_TIMEOUT", "30")),
        login_simultaneos=int(env.get("UNIVERSIDAD_LOGIN_SIMULTANEOS", "0")),
        login_fallos_max=int(env.get("UNIVERSIDAD_LOGIN_FALLOS_MAX", "5")),
        login_bloqueo_base=float(env.get("UNIVERSIDAD_LOGIN_BLOQUEO_BASE", "30")),
    )
