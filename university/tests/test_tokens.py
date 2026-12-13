import base64
import json
from pathlib import Path

import pytest
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import load_pem_public_key

from app import tokens

KW = dict(kid="dev-1", iss="institucion-dev", aud="sched-engine")
PUBLICA_DEV = Path(__file__).resolve().parents[2] / "deploy" / "keys" / "public" / "dev-1.pem"


def _trozo(token, i):
    t = token.split(".")[i]
    return json.loads(base64.urlsafe_b64decode(t + "=" * (-len(t) % 4)))


def test_formato_y_claims():
    llave = Ed25519PrivateKey.generate()
    token, exp = tokens.firmar(llave, sub="E000001", courses=["a", "b"], ahora=1000, **KW)
    assert _trozo(token, 0) == {"alg": "EdDSA", "typ": "JWT", "kid": "dev-1"}
    assert "=" not in token
    assert _trozo(token, 1) == {"iss": "institucion-dev", "aud": "sched-engine", "sub": "E000001",
                                "courses": ["a", "b"], "iat": 1000, "exp": 1600}
    assert exp == 1600


def test_firma_verificable_con_la_publica():
    llave = Ed25519PrivateKey.generate()
    token, _ = tokens.firmar(llave, sub="E1", courses=[], **KW)
    claims = tokens.verificar(llave.public_key(), token, iss="institucion-dev", aud="sched-engine")
    assert claims["sub"] == "E1"


def test_firma_con_la_llave_de_desarrollo_si_existe():
    ruta = PUBLICA_DEV.parent.parent / "private" / "dev-1.key"
    if not PUBLICA_DEV.exists() or not ruta.exists():
        pytest.skip("no hay llaves de desarrollo (deploy/setup-dev.sh las crea)")
    token, _ = tokens.firmar(tokens.cargar_llave(ruta), sub="E1", courses=["x"], **KW)
    publica = load_pem_public_key(PUBLICA_DEV.read_bytes())
    assert tokens.verificar(publica, token, iss="institucion-dev", aud="sched-engine")["courses"] == ["x"]


def test_rechaza_firma_ajena_manipulado_vencido_y_audiencia():
    llave, otra = Ed25519PrivateKey.generate(), Ed25519PrivateKey.generate()
    token, _ = tokens.firmar(llave, sub="E1", courses=[], ahora=1000, **KW)
    ok = dict(iss="institucion-dev", aud="sched-engine")
    with pytest.raises(tokens.TokenInvalido):
        tokens.verificar(otra.public_key(), token, ahora=1100, **ok)
    cab, cuerpo, firma = token.split(".")
    falso = base64.urlsafe_b64encode(json.dumps({**_trozo(token, 1), "sub": "E2"}).encode()).rstrip(b"=").decode()
    with pytest.raises(tokens.TokenInvalido):
        tokens.verificar(llave.public_key(), f"{cab}.{falso}.{firma}", ahora=1100, **ok)
    with pytest.raises(tokens.TokenInvalido, match="vencido"):
        tokens.verificar(llave.public_key(), token, ahora=1601, **ok)
    with pytest.raises(tokens.TokenInvalido):
        tokens.verificar(llave.public_key(), token, ahora=1100, iss="institucion-dev", aud="otra")
    with pytest.raises(tokens.TokenInvalido):
        tokens.verificar(llave.public_key(), "basura", ahora=1100, **ok)


def test_limites_del_motor():
    llave = Ed25519PrivateKey.generate()
    with pytest.raises(ValueError):
        tokens.firmar(llave, sub="E1", courses=[str(i) for i in range(13)], **KW)
    with pytest.raises(ValueError):
        tokens.firmar(llave, sub="E1", courses=[], ttl=901, **KW)


def _b64(datos: bytes) -> str:
    return base64.urlsafe_b64encode(datos).rstrip(b"=").decode()


@pytest.mark.parametrize("cabecera", [b"[]", b"1", b'"EdDSA"', b"null", b"{no es json", b"\xff\xfe"])
def test_cabecera_que_no_es_un_objeto_json_es_token_invalido(cabecera):
    """Antes: AttributeError (`list` no tiene `.get`) y, por la API, un 500."""
    llave = Ed25519PrivateKey.generate()
    ok = dict(iss="institucion-dev", aud="sched-engine")
    with pytest.raises(tokens.TokenInvalido):
        tokens.verificar(llave.public_key(), f"{_b64(cabecera)}.{_b64(b'{}')}.{_b64(b'x' * 64)}", **ok)


@pytest.mark.parametrize("cuerpo", [b"[]", b"7", b'"texto"', b"null", b"[" * 100000])
def test_payload_firmado_que_no_es_un_objeto_json_es_token_invalido(cuerpo):
    llave = Ed25519PrivateKey.generate()
    cab = _b64(json.dumps({"alg": "EdDSA", "typ": "JWT", "kid": "dev-1"}).encode())
    firmado = f"{cab}.{_b64(cuerpo)}"
    token = f"{firmado}.{_b64(llave.sign(firmado.encode()))}"
    with pytest.raises(tokens.TokenInvalido):
        tokens.verificar(llave.public_key(), token, iss="institucion-dev", aud="sched-engine")
