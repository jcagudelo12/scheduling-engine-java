"""API de la universidad simulada. La documentación interactiva está en /docs (ver university/README.md).

Capas: `rutas/` (HTTP: una pieza por área), `esquemas.py` (forma de peticiones y respuestas), `deps.py` (dependencias),
`reglas.py` (negocio, sin HTTP) y `freno.py` (freno del inicio de sesión). Este archivo arma la aplicación."""
import asyncio
import os
from contextlib import asynccontextmanager

from anyio import CapacityLimiter
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

from . import config as cfg_mod
from . import reglas, tokens
from .freno import FrenoLogin
from .migrar import migrar
from .rutas import admin, auth, catalogo, estudiante, general

# El ÚNICO lugar donde un motivo de negocio se vuelve estado HTTP.
ESTADO_HTTP = {
    reglas.Motivo.NO_EXISTE: 404,
    reglas.Motivo.CONFLICTO: 409,
    reglas.Motivo.PROHIBIDO: 403,
    reglas.Motivo.INVALIDO: 422,
}


async def _error_negocio(_: Request, e: reglas.ErrorNegocio):
    contenido = {"detail": e.detalle}
    if e.codigo:
        contenido["codigo"] = e.codigo
    if e.grupo:
        contenido["grupo"] = e.grupo
    return JSONResponse(status_code=ESTADO_HTTP[e.motivo], content=contenido)


def crear_app(config: cfg_mod.Config | None = None) -> FastAPI:
    config = config or cfg_mod.desde_entorno()

    @asynccontextmanager
    async def vida(app: FastAPI):
        migrar(config.conninfo, config.sdk_usuario, config.sdk_clave)
        pool = ConnectionPool(config.conninfo, min_size=1, max_size=config.db_pool_max, timeout=config.db_pool_timeout, open=False,
                              kwargs={"row_factory": dict_row})
        pool.open(wait=True)
        app.state.pool = pool
        # A la base entran, a la vez, tantas solicitudes como conexiones tiene el pool; las demás esperan AQUÍ (sin ocupar un hilo).
        # Sin esto, con más de 40 solicitudes simultáneas (el tamaño del grupo de hilos) todos los hilos quedaban esperando una
        # conexión en la dependencia, y las solicitudes que YA tenían conexión no conseguían un hilo para terminar: un bloqueo mutuo
        # que solo se soltaba a los 30 s con `PoolTimeout` (error 500), con la base casi ociosa.
        app.state.cupos_db = asyncio.Semaphore(config.db_pool_max)
        # Verificar una clave con bcrypt cuesta ~0,25 s de CPU: se limita cuántas se hacen a la vez (por defecto, los núcleos que el
        # proceso puede usar) para que una avalancha de inicios de sesión no se coma todos los hilos que también atienden la inscripción.
        app.state.limite_login = CapacityLimiter(config.login_simultaneos or len(os.sched_getaffinity(0)))
        app.state.llave = tokens.cargar_llave(config.jwt_llave)
        app.state.freno = FrenoLogin(config.login_fallos_max, config.login_bloqueo_base)
        yield
        pool.close()

    app = FastAPI(
        title="Universidad simulada",
        version="1.0",
        description="Sistema académico FALSO para desarrollo: inscripción simulada, login con token y administración del "
                    "catálogo. Los datos de personas son inventados. Ver university/README.md.",
        lifespan=vida,
    )
    app.state.config = config

    app.add_exception_handler(reglas.ErrorNegocio, _error_negocio)
    for router in (general.router, auth.router, estudiante.router, catalogo.router, admin.router):
        app.include_router(router)
    return app


app = crear_app()   # lo que arranca uvicorn (app.main:app)
