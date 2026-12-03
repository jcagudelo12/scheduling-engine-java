"""Prueba de humo de la página con el probador de Streamlit (sin navegador)."""

from pathlib import Path

import pytest
from streamlit.testing.v1 import AppTest

import paths
import runner

APP = str(Path(__file__).resolve().parents[1] / "app.py")


@pytest.fixture
def sandbox(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "SCENARIOS", tmp_path / "scenarios")
    monkeypatch.setattr(paths, "RUNS", tmp_path / "runs")
    monkeypatch.setattr(runner, "leftover_containers", lambda: [])


def test_page_renders_and_warns_about_official_numbers(sandbox):
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert any("NO son las oficiales" in w.value for w in app.warning)
    assert [t.label for t in app.tabs] == ["1. Escenario", "2. Prueba de carga"]


def test_generate_button_creates_a_scenario(sandbox):
    app = AppTest.from_file(APP, default_timeout=120).run()
    # un escenario pequeño: 1 programa y 2 semestres con la tabla por defecto sería grande; se baja el semestre
    app.number_input[0].set_value(2)      # programas
    app.number_input[1].set_value(2)      # semestres
    app = app.run()
    assert not app.exception
    next(b for b in app.button if b.label == "Generar escenario").click()
    app = app.run()
    assert not app.exception
    assert any("generado" in s.value for s in app.success)
    assert len(list((paths.SCENARIOS).iterdir())) == 1
