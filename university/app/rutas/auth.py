"""Inicio de sesión."""
import bcrypt
from anyio import to_thread
from fastapi import APIRouter, HTTPException, Request
from starlette.concurrency import run_in_threadpool

from .. import esquemas, reglas, tokens

router = APIRouter()
HASH_FALSO = bcrypt.hashpw(b"no-existe", bcrypt.gensalt()).decode()
MENSAJE = "Código o clave incorrectos."


@router.post("/auth/login", tags=["sesión"], summary="Iniciar sesión y recibir el token", response_model=esquemas.Sesion,
             responses={401: {"description": MENSAJE}, 429: {"description": "Demasiados intentos fallidos con ese código: ver Retry-After."}})
async def login(c: esquemas.Credenciales, request: Request):
    """Devuelve un token firmado (válido 600 s). Es el mismo token que el motor de horarios acepta: su campo
    `courses` trae TODAS las asignaturas habilitadas del nivel del estudiante que tienen grupos (hasta 12). Si el estudiante tiene un tope de créditos propio, el token lo lleva
    además en `max_credits`, y el motor lo usa en lugar del tope del periodo.

    **Freno contra adivinación (429):** tras 5 claves erróneas seguidas con el mismo código, ese código queda bloqueado 30 s, y el
    bloqueo se duplica con cada fallo más (hasta 15 min). Mientras dura, se responde `429` con la cabecera `Retry-After` (segundos)
    y el MISMO mensaje genérico de siempre, sin verificar la clave, ni siquiera la correcta. Ver app/freno.py.

    La clave se compara con bcrypt, que solo usa los primeros 72 BYTES (UTF-8): dos claves que coinciden en esos 72 bytes son
    equivalentes. Por eso la clave admite como máximo 128 caracteres.

    La conexión a la base se usa SOLO para leer al estudiante y, después, para sus asignaturas: NO se mantiene mientras bcrypt
    verifica la clave (0,25 s de CPU). Antes se mantenía: 10 inicios de sesión a la vez agotaban el pool de conexiones y la
    inscripción y todo lo demás esperaban 30 s hasta un `PoolTimeout` (error 500) con la base casi ociosa."""
    state = request.app.state
    pool, freno, config = state.pool, state.freno, state.config
    espera = freno.espera(c.codigo)
    if espera:
        raise HTTPException(429, MENSAJE, headers={"Retry-After": str(espera)})

    def leer():
        with pool.connection() as con:
            return con.execute("SELECT codigo, nombre, programa, semestre, clave_hash, max_creditos FROM estudiantes WHERE codigo = %s",
                               (c.codigo,)).fetchone()

    async with state.cupos_db:
        est = await run_in_threadpool(leer)
    # Se compara siempre contra un hash para que tardar lo mismo no delate si el código existe.
    hash_ = (est["clave_hash"] if est else HASH_FALSO).encode()

    def comprobar():
        try:
            return bcrypt.checkpw(c.clave.encode()[:72], hash_)   # bcrypt solo mira 72 bytes
        except ValueError:
            return False

    ok = await to_thread.run_sync(comprobar, limiter=state.limite_login)
    if not est or not ok:
        freno.fallo(c.codigo)
        raise HTTPException(401, MENSAJE)
    freno.exito(c.codigo)

    def firmar():
        with pool.connection() as con:
            cursos = [a["codigo"] for a in reglas.asignaturas_habilitadas(con, est["codigo"])][:tokens.MAX_ASIGNATURAS]
        return tokens.firmar(state.llave, kid=config.jwt_kid, iss=config.jwt_iss, aud=config.jwt_aud,
                             sub=est["codigo"], courses=cursos, max_credits=est["max_creditos"], ttl=config.jwt_ttl)

    async with state.cupos_db:
        token, exp = await run_in_threadpool(firmar)
    return {"token": token, "expira_en": exp, "estudiante": {k: est[k] for k in ("codigo", "nombre", "programa", "semestre")}}
