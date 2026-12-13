"""Con CI=true, faltar Docker FALLA (no se omite); sin CI, se omite. Se prueba en un pytest aparte sin `docker` en el PATH."""
import os
import subprocess
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[1]


def _correr(ci: str | None):
    env = {"PATH": "/nonexistent", "HOME": os.environ.get("HOME", "/tmp")}
    if ci is not None:
        env["CI"] = ci
    return subprocess.run([sys.executable, "-m", "pytest", "tests/test_actualizado_en.py", "-x", "-q", "-p", "no:cacheprovider"],
                          cwd=RAIZ, env=env, capture_output=True, text=True, timeout=120)


def test_en_ci_la_falta_de_docker_hace_fallar():
    r = _correr("true")
    assert r.returncode != 0 and "CI=true" in r.stdout + r.stderr


def test_sin_ci_la_falta_de_docker_omite():
    r = _correr(None)
    assert r.returncode == 0 and "skipped" in r.stdout
