"""Token del estudiante: JWS compacto firmado con Ed25519, el formato que acepta el motor (ADR 0004).

Referencia: simulation/src/main/java/sched/simulation/DevAuth.java. El mismo token sirve para llamar a esta API."""
import base64
import json
import time
from pathlib import Path

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey, Ed25519PublicKey
from cryptography.hazmat.primitives.serialization import load_pem_private_key

MAX_ASIGNATURAS = 12   # tope de `courses` que acepta el motor
MAX_CREDITOS = 500     # mayor `max_credits` que acepta el motor (ADR 0024); el menor es 1


class TokenInvalido(Exception):
    pass


def _b64(datos: bytes) -> str:
    return base64.urlsafe_b64encode(datos).rstrip(b"=").decode()


def _desb64(texto: str) -> bytes:
    return base64.urlsafe_b64decode(texto + "=" * (-len(texto) % 4))


def _json(obj) -> bytes:
    return json.dumps(obj, separators=(",", ":"), ensure_ascii=False).encode()


def cargar_llave(ruta) -> Ed25519PrivateKey:
    llave = load_pem_private_key(Path(ruta).read_bytes(), password=None)
    if not isinstance(llave, Ed25519PrivateKey):
        raise ValueError(f"{ruta}: no es una llave Ed25519")
    return llave


def firmar(llave: Ed25519PrivateKey, *, kid: str, iss: str, aud: str, sub: str, courses: list[str],
           max_credits: int | None = None, ttl: int = 600, ahora: int | None = None) -> tuple[str, int]:
    """Devuelve (token, exp). El motor exige exp - iat <= 900 s y como máximo 12 asignaturas.

    `max_credits` es el tope de créditos propio del estudiante: si es None, el claim no se incluye y el motor usa el del periodo."""
    if not 0 < ttl <= 900:
        raise ValueError("ttl debe estar entre 1 y 900 segundos")
    if len(courses) > MAX_ASIGNATURAS:
        raise ValueError(f"el token admite como máximo {MAX_ASIGNATURAS} asignaturas")
    # El motor responde 401 a un valor fuera de rango o que no sea un entero (True no lo es, aunque Python diga que sí).
    if max_credits is not None and (type(max_credits) is not int or not 1 <= max_credits <= MAX_CREDITOS):
        raise ValueError(f"max_credits debe ser un entero entre 1 y {MAX_CREDITOS}")
    iat = int(time.time()) if ahora is None else ahora
    exp = iat + ttl
    cabecera = _json({"alg": "EdDSA", "typ": "JWT", "kid": kid})
    claims = {"iss": iss, "aud": aud, "sub": sub, "courses": courses, "iat": iat, "exp": exp}
    if max_credits is not None:
        claims["max_credits"] = max_credits
    cuerpo = _json(claims)
    firmado = f"{_b64(cabecera)}.{_b64(cuerpo)}"
    return f"{firmado}.{_b64(llave.sign(firmado.encode()))}", exp


def verificar(publica: Ed25519PublicKey, token: str, *, iss: str, aud: str, ahora: int | None = None) -> dict:
    """Devuelve los claims o lanza TokenInvalido."""
    try:
        cab, cuerpo, firma = token.split(".")
        cabecera = json.loads(_desb64(cab))
        # Un JSON válido que no es un objeto (una lista, un número...) no tiene `.get`: también es un token inválido.
        if not isinstance(cabecera, dict) or cabecera.get("alg") != "EdDSA":
            raise TokenInvalido("algoritmo no permitido")
        publica.verify(_desb64(firma), f"{cab}.{cuerpo}".encode())
        claims = json.loads(_desb64(cuerpo))
        if not isinstance(claims, dict):
            raise TokenInvalido("token inválido")
    except TokenInvalido:
        raise
    except (ValueError, InvalidSignature, RecursionError) as e:   # UnicodeDecodeError y JSONDecodeError son ValueError
        raise TokenInvalido("token inválido") from e
    ahora = int(time.time()) if ahora is None else ahora
    if claims.get("iss") != iss or claims.get("aud") != aud:
        raise TokenInvalido("emisor o audiencia incorrectos")
    if not isinstance(claims.get("exp"), int) or claims["exp"] <= ahora:
        raise TokenInvalido("token vencido")
    if not isinstance(claims.get("sub"), str):
        raise TokenInvalido("token sin estudiante")
    return claims
