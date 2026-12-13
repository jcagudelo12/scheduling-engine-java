"""Dependencias de FastAPI compartidas por las rutas: conexión a la base, estudiante del token y clave de administración."""
import hmac

from fastapi import Depends, Header, HTTPException, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from . import tokens

esquema_bearer = HTTPBearer(auto_error=False, description="Pega aquí el token que devuelve POST /auth/login")


async def cupo_db(request: Request):
    async with request.app.state.cupos_db:
        yield


def conexion(request: Request, _: None = Depends(cupo_db)):
    with request.app.state.pool.connection() as con:   # confirma al salir bien, revierte si hay error
        yield con


def estudiante_actual(request: Request, cred: HTTPAuthorizationCredentials | None = Depends(esquema_bearer)) -> str:
    if cred is None:
        raise HTTPException(401, "Falta el token: inicia sesión en POST /auth/login y pégalo en Authorize.")
    config = request.app.state.config
    try:
        claims = tokens.verificar(request.app.state.llave.public_key(), cred.credentials, iss=config.jwt_iss, aud=config.jwt_aud)
    except tokens.TokenInvalido as e:
        raise HTTPException(401, f"Token no válido: {e}. Vuelve a iniciar sesión.") from e
    return claims["sub"]


def solo_admin(request: Request, x_admin_clave: str | None = Header(default=None, description="UNIVERSIDAD_CLAVE_ADMIN de university/.env")):
    esperada = request.app.state.config.clave_admin.encode()
    if not esperada or not hmac.compare_digest((x_admin_clave or "").encode(), esperada):
        raise HTTPException(401, "Falta o es incorrecta la cabecera X-Admin-Clave.")
