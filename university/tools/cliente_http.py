"""Cliente HTTP mínimo (solo biblioteca estándar) que comparten las herramientas de university/tools/.

No necesita instalar nada: basta `python3`. Una conexión por hilo (keep-alive)."""
import http.client
import json
import os
import threading
from pathlib import Path
from urllib.parse import urlsplit

RAIZ = Path(__file__).resolve().parent.parent


def leer_env(nombre: str) -> str | None:
    """Una variable del entorno o, si no está, de university/.env. Nunca se imprime."""
    if os.environ.get(nombre):
        return os.environ[nombre]
    archivo = RAIZ / ".env"
    if archivo.exists():
        for linea in archivo.read_text().splitlines():
            if linea.startswith(nombre + "="):
                return linea.split("=", 1)[1].strip()
    return None


class Cliente:
    def __init__(self, base: str, timeout: float = 15.0):
        partes = urlsplit(base)
        self.host, self.puerto, self.timeout = partes.hostname, partes.port or 80, timeout
        self._local = threading.local()

    def _conexion(self) -> http.client.HTTPConnection:
        if getattr(self._local, "con", None) is None:
            self._local.con = http.client.HTTPConnection(self.host, self.puerto, timeout=self.timeout)
        return self._local.con

    def pedir(self, metodo: str, ruta: str, cuerpo=None, token: str | None = None, cabeceras: dict | None = None):
        """Devuelve (estado, json o None). Reintenta una vez si la conexión keep-alive se había cerrado."""
        h = {"Content-Type": "application/json", **(cabeceras or {})}
        if token:
            h["Authorization"] = f"Bearer {token}"
        datos = None if cuerpo is None else json.dumps(cuerpo)
        for intento in (1, 2):
            con = self._conexion()
            try:
                con.request(metodo, ruta, body=datos, headers=h)
                r = con.getresponse()
                bruto = r.read()
                try:
                    return r.status, (json.loads(bruto) if bruto else None)
                except ValueError:
                    return r.status, None
            except (http.client.HTTPException, OSError):
                con.close()
                self._local.con = None
                if intento == 2:
                    raise
