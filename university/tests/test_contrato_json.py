"""Contrato HTTP: estado y JSON de cada ruta, comparados con `golden_contrato.json` (generado con la API ANTES de reorganizar
el código). Si un cambio altera una ruta, el SDK, el e2e o la página /app/ podrían romperse: esta prueba lo delata.

Para regenerar el archivo a propósito: `GENERAR_GOLDEN=1 pytest tests/test_contrato_json.py`."""
import json
import os
import re
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.main import crear_app

GOLDEN = Path(__file__).with_name("golden_contrato.json")
ADMIN = {"X-Admin-Clave": "admin-de-prueba"}


def _normalizar(x):
    """Quita lo que cambia en cada corrida (token, expiración, instante de la inscripción) pero deja el formato de la zona
    horaria de la fecha (`+00:00` o `Z`), porque también forma parte del contrato."""
    if isinstance(x, dict):
        return {k: (re.sub(r"^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d+)?", "<fecha>", v) if k == "creada_en"
                    else "<token>" if k == "token" else "<n>" if k == "expira_en" else _normalizar(v))
                for k, v in x.items()}
    if isinstance(x, list):
        return [_normalizar(v) for v in x]
    return x


def _escenario(api):
    visto = []

    def paso(nombre, r):
        try:
            cuerpo = r.json()
        except ValueError:
            cuerpo = r.text
        visto.append({"paso": nombre, "estado": r.status_code, "cuerpo": _normalizar(cuerpo)})
        return r

    login = paso("login", api.post("/auth/login", json={"codigo": "E000001", "clave": "clave-demo-prueba"}))
    h = {"Authorization": f"Bearer {login.json()['token']}"}
    paso("login mala clave", api.post("/auth/login", json={"codigo": "E000001", "clave": "mala"}))
    paso("login sin usuario", api.post("/auth/login", json={"codigo": "NOEXISTE", "clave": "x"}))
    paso("login cuerpo vacío", api.post("/auth/login", json={}))
    paso("salud", api.get("/salud"))
    paso("yo", api.get("/estudiantes/me", headers=h))
    paso("sin token", api.get("/estudiantes/me"))
    paso("token basura", api.get("/estudiantes/me", headers={"Authorization": "Bearer basura"}))
    paso("mis asignaturas", api.get("/estudiantes/me/asignaturas", headers=h))
    paso("mis inscripciones vacías", api.get("/estudiantes/me/inscripciones", headers=h))
    paso("grupos mat", api.get("/asignaturas/mat/grupos", headers=h))
    paso("grupos nada", api.get("/asignaturas/nada/grupos", headers=h))
    paso("inscribir", api.post("/inscripciones", json={"grupo": "mat-a"}, headers=h))
    for nombre, grupo in (("ya inscrito", "mat-a"), ("otro grupo", "mat-b"), ("choque", "fis-a"), ("no habilitada", "ext-a"),
                          ("otro periodo", "viejo"), ("no existe", "nada")):
        paso(f"inscribir {nombre}", api.post("/inscripciones", json={"grupo": grupo}, headers=h))
    paso("inscribir id malo", api.post("/inscripciones", json={"grupo": "mal codigo"}, headers=h))
    paso("lote ok", api.post("/inscripciones/lote", json={"grupos": ["qui-a"]}, headers=h))
    paso("lote tope", api.post("/inscripciones/lote", json={"grupos": ["mat-b", "fis-a"]}, headers=h))
    paso("lote vacío", api.post("/inscripciones/lote", json={"grupos": []}, headers=h))
    paso("lote repetido", api.post("/inscripciones/lote", json={"grupos": ["mat-b", "mat-b"]}, headers=h))
    paso("lote id malo", api.post("/inscripciones/lote", json={"grupos": ["mal codigo"]}, headers=h))
    paso("lote 13", api.post("/inscripciones/lote", json={"grupos": ["a"] * 13}, headers=h))
    paso("mis inscripciones", api.get("/estudiantes/me/inscripciones", headers=h))
    paso("cancelar", api.delete("/inscripciones/qui-a", headers=h))
    paso("cancelar otra vez", api.delete("/inscripciones/qui-a", headers=h))
    paso("cancelar nada", api.delete("/inscripciones/nada", headers=h))
    nuevo = {"codigo": "mat-c", "asignatura": "mat", "cupo_total": 20, "jornada": "noche", "sede": "Sur",
             "horario": [{"dia": 5, "inicio": "18:00", "fin": "20:00"}, {"dia": 2, "inicio": "07:00", "fin": "08:30"}]}
    paso("admin sin clave", api.post("/admin/grupos", json=nuevo))
    paso("admin crear", api.post("/admin/grupos", json=nuevo, headers=ADMIN))
    paso("admin crear repetido", api.post("/admin/grupos", json=nuevo, headers=ADMIN))
    paso("admin crear asignatura nada", api.post("/admin/grupos", json={**nuevo, "codigo": "z", "asignatura": "nada"}, headers=ADMIN))
    paso("admin crear horario al revés", api.post("/admin/grupos", json={**nuevo, "codigo": "z", "horario": [{"dia": 5, "inicio": "20:00", "fin": "18:00"}]}, headers=ADMIN))
    paso("admin crear día 8", api.post("/admin/grupos", json={**nuevo, "codigo": "z", "horario": [{"dia": 8, "inicio": "18:00", "fin": "20:00"}]}, headers=ADMIN))
    paso("admin crear cupo_libre > total", api.post("/admin/grupos", json={**nuevo, "codigo": "z", "cupo_libre": 99}, headers=ADMIN))
    paso("admin crear id malo", api.post("/admin/grupos", json={**nuevo, "codigo": "mal codigo"}, headers=ADMIN))
    paso("grupos mat con nuevo", api.get("/asignaturas/mat/grupos", headers=h))
    paso("admin cambiar", api.put("/admin/grupos/mat-c", json={"cupo_total": 25, "sede": None}, headers=ADMIN))
    paso("admin cambiar cupo imposible", api.put("/admin/grupos/mat-c", json={"cupo_total": 1, "cupo_libre": 0}, headers=ADMIN))
    paso("admin cambiar null", api.put("/admin/grupos/mat-c", json={"cupo_total": None}, headers=ADMIN))
    paso("admin cambiar horario null", api.put("/admin/grupos/mat-c", json={"horario": None}, headers=ADMIN))
    paso("admin cambiar nada", api.put("/admin/grupos/nada", json={"cupo_total": 3}, headers=ADMIN))
    paso("admin creditos", api.put("/admin/asignaturas/mat/creditos", json={"creditos": 4}, headers=ADMIN))
    paso("admin creditos 0", api.put("/admin/asignaturas/mat/creditos", json={"creditos": 0}, headers=ADMIN))
    paso("admin creditos nada", api.put("/admin/asignaturas/nada/creditos", json={"creditos": 4}, headers=ADMIN))
    paso("admin tope", api.put("/admin/periodo/max-creditos", json={"max_creditos": 9}, headers=ADMIN))
    paso("admin tope negativo", api.put("/admin/periodo/max-creditos", json={"max_creditos": -1}, headers=ADMIN))
    paso("admin tope estudiante", api.put("/admin/estudiantes/E000001/max-creditos", json={"max_creditos": 12}, headers=ADMIN))
    paso("mis inscripciones con tope propio", api.get("/estudiantes/me/inscripciones", headers=h))
    paso("admin tope estudiante quitar", api.put("/admin/estudiantes/E000001/max-creditos", json={"max_creditos": None}, headers=ADMIN))
    paso("admin tope estudiante 0", api.put("/admin/estudiantes/E000001/max-creditos", json={"max_creditos": 0}, headers=ADMIN))
    paso("admin tope estudiante nada", api.put("/admin/estudiantes/NOEXISTE/max-creditos", json={"max_creditos": 5}, headers=ADMIN))
    paso("admin borrar con inscritos", api.delete("/admin/grupos/mat-a", headers=ADMIN))
    paso("admin borrar forzar", api.delete("/admin/grupos/mat-a?forzar=true", headers=ADMIN))
    paso("admin borrar nada", api.delete("/admin/grupos/nada", headers=ADMIN))
    paso("mis inscripciones final", api.get("/estudiantes/me/inscripciones", headers=h))
    paso("openapi rutas", type("R", (), {"status_code": 200, "json": lambda s: sorted(api.get("/openapi.json").json()["paths"])})())
    return visto


def test_el_contrato_http_no_cambia(mini):
    with TestClient(crear_app(mini)) as api:
        visto = _escenario(api)
    if os.environ.get("GENERAR_GOLDEN"):
        GOLDEN.write_text(json.dumps(visto, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        pytest.skip("golden regenerado")
    esperado = json.loads(GOLDEN.read_text(encoding="utf-8"))
    assert len(visto) == len(esperado)
    for v, e in zip(visto, esperado):
        assert v == e, f"cambió el contrato en «{v['paso']}»"
        assert json.dumps(v) == json.dumps(e), f"cambió el orden de las claves en «{v['paso']}»"
