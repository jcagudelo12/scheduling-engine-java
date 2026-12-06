"""Prueba de humo de la página con el probador de Streamlit (sin navegador)."""

from pathlib import Path

import json

import pytest
from streamlit.testing.v1 import AppTest

import paths
import runner

APP = str(Path(__file__).resolve().parents[1] / "app.py")


@pytest.fixture
def sandbox(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "SCENARIOS", tmp_path / "scenarios")
    monkeypatch.setattr(paths, "RUNS", tmp_path / "runs")
    monkeypatch.setattr(paths, "EXPERIMENT_RUNS", tmp_path / "experiments")
    monkeypatch.setattr(paths, "DEMO_RUNS", tmp_path / "demo")
    monkeypatch.setattr(runner, "leftover_containers", lambda: [])


def test_page_renders_and_warns_about_official_numbers(sandbox):
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert any("NO son las oficiales" in w.value for w in app.warning)
    assert [t.label for t in app.tabs] == ["1. Escenario", "2. Prueba de carga", "3. Experimento", "4. Historial",
                                          "5. Demo"]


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


def test_real_plans_checkbox_generates_with_real_courses(sandbox):
    app = AppTest.from_file(APP, default_timeout=120).run()
    checkbox = app.checkbox(key="real_plans")
    assert "materias y créditos reales del ITM" in checkbox.label and not checkbox.value
    app.number_input[0].set_value(2)      # programas
    app.number_input[1].set_value(2)      # semestres
    checkbox.check()
    app = app.run()
    assert not app.exception
    next(b for b in app.button if b.label == "Generar escenario").click()
    app = app.run()
    assert not app.exception
    assert any("generado" in s.value for s in app.success)
    folder = next(paths.SCENARIOS.iterdir())
    assert json.loads((folder / "lab.json").read_text())["config"]["real_plans"] is True
    assert any("Materias y créditos reales del ITM" in i.value for i in app.info)


def test_real_plans_too_many_programs_shows_an_error(sandbox):
    app = AppTest.from_file(APP, default_timeout=120).run()
    app.checkbox(key="real_plans").check()
    app.number_input[0].set_value(60)
    app = app.run()
    assert any("programas distintos" in e.value for e in app.error)
    assert next(b for b in app.button if b.label == "Generar escenario").disabled


# --------------------------------------------------------------------------------------------- pestaña Experimento

import json  # noqa: E402

import experiments  # noqa: E402

VARIANT_TEXT = "VARIANTE — no son resultados de la tesis"


def fake_finished_run(variant, run_id="20261202-100000"):
    """Una corrida terminada de mentira, con resultados mínimos, para ver cómo la dibuja la página."""
    folder = experiments.run_folder(run_id)
    (folder / "out").mkdir(parents=True)
    rows = ["profile_id,program,semester,n_courses,window,preference,condition,t_total_s,r_traslape,r_cupo,r_total,"
            "courses_enrolled,courses_deferred,engine_calls,engine_ms_total,withdrawals,r_cupo_in_clash,near_loss"]
    for i in range(1, 9):
        sem = 1 + i % 2
        rows.append(f"P{i},X,{sem},4,1,noche,A,{100 * i},1,0,1,4,0,0,0,0,0,0")
        rows.append(f"P{i},X,{sem},4,1,noche,B,{80 * i},0,{i % 2},{i % 2},4,0,3,0.1,0,0,0")
    (folder / "out" / "results.csv").write_text("\n".join(rows) + "\n")
    (folder / "config.json").write_text("{}")
    (folder / "log.txt").write_text("listo")
    weights = [1, 1, 0, 0, 0, 0, 0, 0, 0, 0] if variant else None
    config = experiments.asdict(experiments.ExperimentRunConfig(profiles=8, analyze=False, semester_weights=weights))
    (folder / "run.json").write_text(json.dumps({
        "id": run_id, "pid": 0, "pgid": 0, "status": "finished", "started_at": "2026-12-02 10:00:00", "config": config,
        "variant": variant, "folder": str(folder), "stop_requested": False, "exit_code": 0, "design_holds": True}))


def test_experiment_tab_form_has_the_variant_off_by_default(sandbox):
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert app.toggle(key="exp_variant").value is False
    assert any(b.label == "Lanzar el experimento" for b in app.button)
    assert not any(VARIANT_TEXT in w.value for w in app.warning)
    assert app.radio[0].value == "zero"          # el laboratorio usa el modo reproducible por defecto


def test_experiment_tab_variant_toggle_shows_the_warning(sandbox):
    app = AppTest.from_file(APP, default_timeout=60).run()
    app.toggle(key="exp_variant").set_value(True)
    app = app.run()
    assert not app.exception
    assert any(VARIANT_TEXT in w.value for w in app.warning)


def test_experiment_tab_shows_results_of_a_finished_run(sandbox):
    fake_finished_run(variant=False)
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert any("Resumen por condición" in m.value for m in app.markdown)
    assert not any(VARIANT_TEXT in e.value for e in app.error)


def test_experiment_tab_marks_variant_runs(sandbox):
    fake_finished_run(variant=True)
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert any(VARIANT_TEXT in e.value for e in app.error)


# --------------------------------------------------------------------------------------------- pestañas Historial y Demo

def test_history_tab_renders_with_no_runs(sandbox):
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert any("Aún no hay corridas" in i.value for i in app.info)


def test_history_tab_lists_runs_and_compares_experiments(sandbox):
    fake_finished_run(variant=False, run_id="20261202-100000")
    fake_finished_run(variant=True, run_id="20261202-110000")
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert any("Todas las corridas" in s.value for s in app.subheader)
    app.multiselect(key="hist_cmp_exp").set_value(["20261202-100000", "20261202-110000"])
    app = app.run()
    assert not app.exception
    assert any(VARIANT_TEXT in w.value for w in app.error)


def test_history_tab_delete_needs_the_confirmation_checkbox(sandbox):
    fake_finished_run(variant=False, run_id="20261202-100000")
    app = AppTest.from_file(APP, default_timeout=60).run()
    delete = next(b for b in app.button if b.label == "Borrar la corrida")
    assert delete.disabled
    app.checkbox(key="hist_del_ok_experiment_20261202-100000").check()
    app = app.run()
    next(b for b in app.button if b.label == "Borrar la corrida").click()
    app = app.run()
    assert not app.exception
    assert not experiments.run_folder("20261202-100000").exists()


def test_demo_tab_renders_when_off(sandbox):
    app = AppTest.from_file(APP, default_timeout=60).run()
    assert not app.exception
    assert any("Estado de la demo: Apagada" in s.value for s in app.info)
    assert any(b.label == "Encender la demo" for b in app.button)
    assert any("127.0.0.1" in w.value for w in app.warning)


def test_jornada_sede_checkbox_needs_real_plans_and_passes_the_flag(sandbox):
    app = AppTest.from_file(APP, default_timeout=120).run()
    checkbox = app.checkbox(key="jornada_sede")
    assert "Con jornada y sede" in checkbox.label and not checkbox.value and checkbox.disabled
    app.number_input[0].set_value(2)      # programas
    app.number_input[1].set_value(2)      # semestres
    app.checkbox(key="real_plans").check()
    app = app.run()
    assert not app.checkbox(key="jornada_sede").disabled
    app.checkbox(key="jornada_sede").check()
    app = app.run()
    assert not app.exception
    next(b for b in app.button if b.label == "Generar escenario").click()
    app = app.run()
    assert not app.exception
    folder = next(paths.SCENARIOS.iterdir())
    data = json.loads((folder / "lab.json").read_text())
    assert data["config"]["jornada_sede"] is True and "jornada_sede" in data["summary"]
    assert any("Con jornada y sede" in i.value for i in app.info)
