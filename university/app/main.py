"""API de la universidad simulada. La documentación interactiva está en /docs (ver university/README.md)."""
import asyncio
import hmac
import os
import re
from contextlib import asynccontextmanager
from datetime import time

import bcrypt
from anyio import CapacityLimiter, to_thread
from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request
from fastapi.responses import JSONResponse
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool
from pydantic import BaseModel, Field
from starlette.concurrency import run_in_threadpool

from . import config as cfg_mod
from . import reglas, tokens
from .migrar import migrar

esquema_bearer = HTTPBearer(auto_error=False, description="Pega aquí el token que devuelve POST /auth/login")
HASH_FALSO = bcrypt.hashpw(b"no-existe", bcrypt.gensalt()).decode()
ID = r"^[A-Za-z0-9._-]{1,64}$"
TEXTO = r"^[^\x00-\x1f\x7f]{1,64}$"   # jornada y sede: libre, hasta 64 caracteres, sin caracteres de control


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

    @app.exception_handler(reglas.ErrorNegocio)
    async def _error_negocio(_: Request, e: reglas.ErrorNegocio):
        contenido = {"detail": e.detalle}
        if e.codigo:
            contenido["codigo"] = e.codigo
        if e.grupo:
            contenido["grupo"] = e.grupo
        return JSONResponse(status_code=e.estado, content=contenido)

    async def cupo_db(request: Request):
        async with request.app.state.cupos_db:
            yield

    def conexion(request: Request, _: None = Depends(cupo_db)):
        with request.app.state.pool.connection() as con:   # confirma al salir bien, revierte si hay error
            yield con

    def estudiante_actual(request: Request, cred: HTTPAuthorizationCredentials | None = Depends(esquema_bearer)) -> str:
        if cred is None:
            raise HTTPException(401, "Falta el token: inicia sesión en POST /auth/login y pégalo en Authorize.")
        try:
            claims = tokens.verificar(request.app.state.llave.public_key(), cred.credentials,
                                      iss=config.jwt_iss, aud=config.jwt_aud)
        except tokens.TokenInvalido as e:
            raise HTTPException(401, f"Token no válido: {e}. Vuelve a iniciar sesión.") from e
        return claims["sub"]

    def solo_admin(x_admin_clave: str | None = Header(default=None, description="UNIVERSIDAD_CLAVE_ADMIN de university/.env")):
        esperada = config.clave_admin.encode()
        if not esperada or not hmac.compare_digest((x_admin_clave or "").encode(), esperada):
            raise HTTPException(401, "Falta o es incorrecta la cabecera X-Admin-Clave.")

    # ---------------------------------------------------------------- general
    @app.get("/salud", tags=["general"], summary="Estado del servicio")
    def salud(con=Depends(conexion)):
        con.execute("SELECT 1")
        return {"estado": "ok"}

    # ---------------------------------------------------------------- sesión
    class Credenciales(BaseModel):
        codigo: str = Field(examples=["E000001"])
        clave: str

    @app.post("/auth/login", tags=["sesión"], summary="Iniciar sesión y recibir el token")
    async def login(c: Credenciales, request: Request):
        """Devuelve un token firmado (válido 600 s). Es el mismo token que el motor de horarios acepta: su campo
        `courses` trae TODAS las asignaturas habilitadas del nivel del estudiante que tienen grupos (hasta 12).

        La conexión a la base se usa SOLO para leer al estudiante y, después, para sus asignaturas: NO se mantiene mientras bcrypt
        verifica la clave (0,25 s de CPU). Antes se mantenía: 10 inicios de sesión a la vez agotaban el pool de conexiones y la
        inscripción y todo lo demás esperaban 30 s hasta un `PoolTimeout` (error 500) con la base casi ociosa."""
        pool = request.app.state.pool

        def leer():
            with pool.connection() as con:
                return con.execute("SELECT codigo, nombre, programa, semestre, clave_hash FROM estudiantes WHERE codigo = %s",
                                   (c.codigo,)).fetchone()

        async with request.app.state.cupos_db:
            est = await run_in_threadpool(leer)
        # Se compara siempre contra un hash para que tardar lo mismo no delate si el código existe.
        hash_ = (est["clave_hash"] if est else HASH_FALSO).encode()

        def comprobar():
            try:
                return bcrypt.checkpw(c.clave.encode()[:72], hash_)
            except ValueError:
                return False

        ok = await to_thread.run_sync(comprobar, limiter=request.app.state.limite_login)
        if not est or not ok:
            raise HTTPException(401, "Código o clave incorrectos.")

        def firmar():
            with pool.connection() as con:
                cursos = [a["codigo"] for a in reglas.asignaturas_habilitadas(con, est["codigo"])][:tokens.MAX_ASIGNATURAS]
            return tokens.firmar(request.app.state.llave, kid=config.jwt_kid, iss=config.jwt_iss, aud=config.jwt_aud,
                                 sub=est["codigo"], courses=cursos, ttl=config.jwt_ttl)

        async with request.app.state.cupos_db:
            token, exp = await run_in_threadpool(firmar)
        return {"token": token, "expira_en": exp, "estudiante": {k: est[k] for k in ("codigo", "nombre", "programa", "semestre")}}

    # ---------------------------------------------------------------- estudiante
    @app.get("/estudiantes/me", tags=["estudiante"], summary="Mis datos")
    def yo(codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
        est = con.execute("""SELECT e.codigo, e.nombre, e.programa, p.nombre AS programa_nombre, e.semestre
                             FROM estudiantes e JOIN programas p ON p.slug = e.programa WHERE e.codigo = %s""", (codigo,)).fetchone()
        if not est:
            raise HTTPException(404, "El estudiante no existe.")
        return est

    @app.get("/estudiantes/me/asignaturas", tags=["estudiante"], summary="Asignaturas que puedo inscribir")
    def mis_asignaturas(codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
        return reglas.asignaturas_habilitadas(con, codigo)

    @app.get("/estudiantes/me/inscripciones", tags=["estudiante"], summary="Mis inscripciones")
    def mis_inscripciones(codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
        filas = con.execute(
            """SELECT i.grupo, g.asignatura, a.nombre AS asignatura_nombre, a.creditos, g.jornada, g.sede, i.creada_en
               FROM inscripciones i JOIN grupos g ON g.codigo = i.grupo JOIN asignaturas a ON a.codigo = g.asignatura
               WHERE i.estudiante = %s ORDER BY g.asignatura""", (codigo,)).fetchall()
        for f in filas:
            f["horario"] = _horario(con, f["grupo"])
        activo = con.execute("SELECT codigo, max_creditos FROM periodos WHERE activo").fetchone()
        return {"periodo": activo, "creditos": sum(f["creditos"] for f in filas), "inscripciones": filas}

    # ---------------------------------------------------------------- catálogo
    def _horario(con, grupo: str) -> list[dict]:
        return [{"dia": h["dia"], "inicio": h["hora_inicio"].strftime("%H:%M"), "fin": h["hora_fin"].strftime("%H:%M")}
                for h in con.execute("SELECT dia, hora_inicio, hora_fin FROM horarios WHERE grupo = %s ORDER BY dia, hora_inicio",
                                     (grupo,)).fetchall()]

    @app.get("/asignaturas/{codigo}/grupos", tags=["catálogo"], summary="Grupos de una asignatura (periodo activo)")
    def grupos_de(codigo: str, _: str = Depends(estudiante_actual), con=Depends(conexion)):
        a = con.execute("SELECT codigo, nombre, creditos FROM asignaturas WHERE codigo = %s", (codigo,)).fetchone()
        if not a:
            raise HTTPException(404, f"La asignatura {codigo} no existe.")
        grupos = con.execute(
            """SELECT g.codigo, g.cupo_total, g.cupo_libre, g.jornada, g.sede FROM grupos g
               JOIN periodos p ON p.codigo = g.periodo AND p.activo WHERE g.asignatura = %s ORDER BY g.codigo""", (codigo,)).fetchall()
        for g in grupos:
            g["horario"] = _horario(con, g["codigo"])
        return {**a, "grupos": grupos}

    # ---------------------------------------------------------------- inscripción
    class Inscribir(BaseModel):
        grupo: str = Field(pattern=ID, examples=["algebra-lineal-3cr-1a2b3c4d-00"])

    @app.post("/inscripciones", status_code=201, tags=["inscripción"], summary="Inscribirme en un grupo")
    def inscribirme(cuerpo: Inscribir, codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
        """Errores: 403 asignatura no habilitada; 409 sin cupo, choque de horario o ya inscrito; 422 tope de créditos."""
        return reglas.inscribir(con, codigo, cuerpo.grupo)

    class InscribirLote(BaseModel):
        grupos: list[str] = Field(min_length=1, max_length=reglas.MAX_LOTE,
                                  description="Códigos de grupo (uno por asignatura), por ejemplo los de una combinación del motor")

    @app.post("/inscripciones/lote", status_code=201, tags=["inscripción"], summary="Inscribirme en varios grupos a la vez")
    def inscribirme_en_lote(cuerpo: InscribirLote, codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
        """Todo o nada: si un grupo falla (sin cupo, choque de horario, tope de créditos...) no se inscribe ninguno. El error
        trae `codigo` (el motivo, por ejemplo `sin_cupo`) y `grupo` (cuál falló). Lo usa la página /app/ con la combinación
        que eligió el estudiante."""
        for g in cuerpo.grupos:
            if not re.fullmatch(ID, g):
                raise HTTPException(422, f"Código de grupo no válido: {g[:70]!r}.")
        return reglas.inscribir_lote(con, codigo, cuerpo.grupos)

    @app.delete("/inscripciones/{grupo}", tags=["inscripción"], summary="Cancelar mi inscripción (devuelve el cupo)")
    def cancelar(grupo: str, codigo: str = Depends(estudiante_actual), con=Depends(conexion)):
        return reglas.cancelar(con, codigo, grupo)

    # ---------------------------------------------------------------- administración
    class Franja(BaseModel):
        dia: int = Field(ge=1, le=7, description="1 = lunes ... 7 = domingo")
        inicio: time = Field(examples=["08:00"])
        fin: time = Field(examples=["10:00"])

    def _horario_tuplas(horario: list[Franja]):
        return [(f.dia, f.inicio, f.fin) for f in horario]

    class GrupoNuevo(BaseModel):
        codigo: str = Field(pattern=ID)
        asignatura: str = Field(pattern=ID)
        cupo_total: int = Field(ge=0)
        cupo_libre: int | None = Field(default=None, ge=0, description="Si no se indica, es igual a cupo_total")
        jornada: str | None = Field(default=None, pattern=TEXTO)
        sede: str | None = Field(default=None, pattern=TEXTO)
        horario: list[Franja] = Field(min_length=1)

    class GrupoCambios(BaseModel):
        cupo_total: int | None = Field(default=None, ge=0)
        cupo_libre: int | None = Field(default=None, ge=0)
        jornada: str | None = Field(default=None, pattern=TEXTO)
        sede: str | None = Field(default=None, pattern=TEXTO)
        horario: list[Franja] | None = Field(default=None, min_length=1)

    admin = [Depends(solo_admin)]

    @app.post("/admin/grupos", status_code=201, tags=["administración"], dependencies=admin, summary="Crear un grupo")
    def admin_crear(g: GrupoNuevo, con=Depends(conexion)):
        reglas.crear_grupo(con, g.codigo, g.asignatura, g.cupo_total, g.cupo_libre, g.jornada, g.sede, _horario_tuplas(g.horario))
        return {"grupo": g.codigo}

    @app.put("/admin/grupos/{codigo}", tags=["administración"], dependencies=admin,
             summary="Cambiar cupo, jornada, sede u horario de un grupo")
    def admin_cambiar(codigo: str, g: GrupoCambios, con=Depends(conexion)):
        """Solo se cambia lo que se envía (un campo en null borra jornada o sede). Al cambiar `cupo_total`, `cupo_libre`
        se mueve lo mismo, así los cupos ya ocupados se conservan."""
        cambios = {k: getattr(g, k) for k in g.model_fields_set}
        if "horario" in cambios:
            if g.horario is None:
                raise HTTPException(422, "horario no puede ser null.")
            cambios["horario"] = _horario_tuplas(g.horario)
        for k in ("cupo_total", "cupo_libre"):
            if k in cambios and cambios[k] is None:
                raise HTTPException(422, f"{k} no puede ser null.")
        reglas.actualizar_grupo(con, codigo, cambios)
        return {"grupo": codigo}

    @app.delete("/admin/grupos/{codigo}", tags=["administración"], dependencies=admin, summary="Borrar un grupo")
    def admin_borrar(codigo: str, forzar: bool = Query(False, description="Borra también las inscripciones del grupo"),
                     con=Depends(conexion)):
        return {"grupo": codigo, "inscripciones_borradas": reglas.borrar_grupo(con, codigo, forzar)}

    class Creditos(BaseModel):
        creditos: int = Field(ge=1, le=20)

    @app.put("/admin/asignaturas/{codigo}/creditos", tags=["administración"], dependencies=admin,
             summary="Cambiar los créditos de una asignatura")
    def admin_creditos(codigo: str, c: Creditos, con=Depends(conexion)):
        reglas.poner_creditos(con, codigo, c.creditos)
        return {"asignatura": codigo, "creditos": c.creditos}

    class Tope(BaseModel):
        max_creditos: int = Field(ge=0, description="0 = sin tope")

    @app.put("/admin/periodo/max-creditos", tags=["administración"], dependencies=admin,
             summary="Cambiar el tope de créditos del periodo activo")
    def admin_tope(t: Tope, con=Depends(conexion)):
        return {"periodo": reglas.poner_tope_creditos(con, t.max_creditos), "max_creditos": t.max_creditos}

    return app


app = crear_app()   # lo que arranca uvicorn (app.main:app)
