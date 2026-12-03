import json
import os
import shutil
import stat
import subprocess
import time

import pandas as pd
import pytest

import experiments
import paths
import runner

REAL_CONFIGS = paths.EXPERIMENT_CONFIGS
REAL_OFFICIAL = paths.EXPERIMENT_OFFICIAL


@pytest.fixture
def sandbox(tmp_path, monkeypatch):
    """Las corridas van a tmp_path; las configuraciones base y los resultados oficiales son los reales del repositorio."""
    monkeypatch.setattr(paths, "EXPERIMENT_RUNS", tmp_path / "experiments")
    monkeypatch.setattr(paths, "RUNS", tmp_path / "runs")
    monkeypatch.setattr(runner, "leftover_containers", lambda: [])
    experiments._children.clear()
    runner._children.clear()
    return tmp_path


def fake_script(folder, body):
    path = folder / "run-experiment.sh"
    path.write_text("#!/usr/bin/env bash\nRUN_DIR=$1\nmkdir -p \"$RUN_DIR/out\"\n" + body)
    path.chmod(path.stat().st_mode | stat.S_IEXEC)
    return path


def wait_for(condition, seconds=10):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if condition():
            return True
        time.sleep(0.1)
    return False


def small(**changes):
    return experiments.ExperimentRunConfig(**{"profiles": 30, **changes})


# --------------------------------------------------------------------------------------------- configuración

def test_lists_only_real_experiment_configs():
    names = experiments.list_base_configs()
    assert "calibrated.json" in names and "base.json" in names
    assert "calibration.json" not in names      # es el informe de la calibración: el simulador lo rechazaría


def test_calibrated_semesters_match_the_survey():
    weights = experiments.calibrated_semester_weights()
    assert len(weights) == 10 and sum(weights) == pytest.approx(100)
    assert weights[0] == weights[1] == pytest.approx(10.75)       # 1-2: 21,5 %
    assert weights[2] == weights[3] == pytest.approx(6.65)        # 3-4: 13,3 %
    assert weights[6:] == [pytest.approx(12.6)] * 4               # 7-10: 50,4 %


def test_build_config_changes_only_what_the_form_sets():
    base = json.loads((REAL_CONFIGS / "calibrated.json").read_text())
    built = experiments.build_config(small(seed=7, time_mode="zero"))
    assert built["seed"] == 7 and built["profiles"] == 30 and built["engine"]["timeMode"] == "zero"
    assert "semesterWeights" not in built["population"]
    for key in ("offer", "times", "behavior", "arrivals", "platform"):
        assert built[key] == base[key]
    assert {**built["engine"], "timeMode": "measured"} == base["engine"]


def test_build_config_adds_the_variant_only_when_asked():
    weights = [1, 1, 0, 0, 0, 0, 0, 0, 0, 0]
    built = experiments.build_config(small(semester_weights=weights))
    assert built["population"]["semesterWeights"] == weights
    assert built["population"]["preference"] == json.loads((REAL_CONFIGS / "calibrated.json").read_text())["population"]["preference"]
    assert experiments.is_variant(small(semester_weights=weights)) and not experiments.is_variant(small())


@pytest.mark.parametrize("changes, fragment", [
    ({"profiles": 0}, "Perfiles"), ({"profiles": 10**9}, "Perfiles"), ({"seed": -1}, "Semilla"),
    ({"time_mode": "fast"}, "Modo de tiempo"), ({"base": "calibration.json"}, "no existe"),
    ({"semester_weights": [1, 2, 3]}, "10 pesos"), ({"semester_weights": [0] * 10}, "mayor que 0"),
    ({"semester_weights": [1] * 9 + [-1]}, "negativos"), ({"semester_weights": [1] * 9 + [None]}, "negativos"),
])
def test_validate_rejects_bad_values(changes, fragment):
    assert any(fragment in e for e in experiments.validate(small(**changes)))


def test_validate_accepts_the_defaults_and_a_variant():
    assert experiments.validate(experiments.ExperimentRunConfig()) == []
    assert experiments.validate(small(semester_weights=[0, 3, 0, 0, 0, 0, 0, 0, 0, 1])) == []


# --------------------------------------------------------------------------------------------- lanzar, progreso, detener

PROGRESS_SCRIPT = '''
echo "LAB_JAVA_START $(date +%s)"
echo "PROGRESS A 10/10" >&2
echo "PROGRESS B 5/10" >&2
printf 'profile_id,semester,condition,t_total_s,r_total\\nP1,1,A,10,1\\nP1,1,B,8,0\\n' > "$RUN_DIR/out/results.csv"
{END}
'''


def test_start_writes_config_and_finishes(sandbox):
    run = experiments.start(small(), script=fake_script(sandbox, PROGRESS_SCRIPT.replace("{END}", "exit 0")))
    assert run["status"] == "running" and not run["variant"]
    assert wait_for(lambda: experiments.refresh(run["id"])["status"] != "running")
    done = experiments.refresh(run["id"])
    assert done["status"] == "finished" and done["design_holds"] is True
    saved = json.loads((experiments.run_folder(run["id"]) / "config.json").read_text())
    assert saved["profiles"] == 30 and saved["engine"]["timeMode"] == "zero"
    p = experiments.progress(run["id"])
    assert (p["done"], p["total"], p["condition"]) == (15, 20, "B") and p["fraction"] == pytest.approx(0.75)


def test_exit_code_3_still_has_results_but_flags_the_design(sandbox):
    run = experiments.start(small(), script=fake_script(sandbox, PROGRESS_SCRIPT.replace("{END}", "exit 3")))
    assert wait_for(lambda: experiments.refresh(run["id"])["status"] != "running")
    done = experiments.refresh(run["id"])
    assert done["status"] == "finished" and done["design_holds"] is False


def test_failure_without_results_is_failed(sandbox):
    run = experiments.start(small(), script=fake_script(sandbox, "echo boom\nexit 1\n"))
    assert wait_for(lambda: experiments.refresh(run["id"])["status"] != "running")
    assert experiments.refresh(run["id"])["status"] == "failed"


def test_variant_run_is_marked_in_run_json_and_in_the_list(sandbox):
    run = experiments.start(small(semester_weights=[1, 1, 0, 0, 0, 0, 0, 0, 0, 0]), script=fake_script(sandbox, "exit 1\n"))
    assert run["variant"] is True
    assert wait_for(lambda: experiments.refresh(run["id"])["status"] != "running")
    assert [r["variant"] for r in experiments.list_runs()] == [True]


def test_progress_phases_and_eta(sandbox):
    folder = experiments.run_folder("x")
    folder.mkdir(parents=True)
    log = folder / "log.txt"
    assert experiments.progress("x")["phase"] == "compilando"
    log.write_text("LAB_JAVA_START 1000\n")
    assert experiments.progress("x")["phase"] == "preparando"
    log.write_text("LAB_JAVA_START 1000\nPROGRESS A 50/100\n")
    p = experiments.progress("x", now=1010)
    assert p["fraction"] == pytest.approx(0.25) and p["eta_seconds"] == pytest.approx(30)
    log.write_text("LAB_JAVA_START 1000\nPROGRESS B 100/100\nresultados: x\n")
    assert experiments.progress("x", now=1010)["phase"] == "analizando"


def test_only_one_run_and_not_with_a_load_test(sandbox, monkeypatch):
    slow = fake_script(sandbox, "sleep 30\n")
    run = experiments.start(small(), script=slow)
    try:
        with pytest.raises(ValueError, match="experimento en marcha"):
            experiments.start(small(), script=slow)
        with pytest.raises(ValueError, match="experimento en marcha"):
            runner.start(runner.RunConfig(), script=slow)      # la prueba de carga tampoco arranca
    finally:
        experiments.stop(run["id"])
    monkeypatch.setattr(runner, "active_run", lambda: {"id": "carga"})
    with pytest.raises(ValueError, match="prueba de carga"):
        experiments.start(small(), script=slow)
    assert "prueba de carga" in experiments.blocking_reason()


def test_stop_leaves_no_orphans_and_cleans_partial_output(sandbox):
    # El script lanza un hijo que ignora Ctrl+C, como un Maven o un Java colgado.
    body = ('( trap "" INT; while :; do sleep 0.2; done ) &\n'
            'echo partial > "$RUN_DIR/out/results.csv"\nwhile :; do sleep 0.2; done\n')
    run = experiments.start(small(), script=fake_script(sandbox, body))
    assert wait_for(lambda: len(experiments.group_processes(run["pgid"])) >= 2)
    stopped, left = experiments.stop(run["id"], grace=1)
    assert stopped["status"] == "stopped" and left == []
    assert experiments.group_processes(run["pgid"]) == []
    assert not experiments.out_folder(run["id"]).exists()
    assert (experiments.run_folder(run["id"]) / "log.txt").exists() and (experiments.run_folder(run["id"]) / "config.json").exists()


# --------------------------------------------------------------------------------------------- resultados

def results_frame():
    rows = []
    for i in range(1, 7):
        rows.append({"semester": 1 + i % 2, "condition": "A", "t_total_s": 100.0 * i, "r_traslape": i % 3,
                     "r_cupo": 0, "r_total": i % 3, "courses_enrolled": 4})
        rows.append({"semester": 1 + i % 2, "condition": "B", "t_total_s": 80.0 * i, "r_traslape": 0,
                     "r_cupo": i % 2, "r_total": i % 2, "courses_enrolled": 5})
    return pd.DataFrame(rows)


def test_summary_and_differences():
    frame = results_frame()
    summary = experiments.summarize(frame)
    assert summary["A"]["t_total_s"]["mean"] == pytest.approx(350) and summary["B"]["t_total_s"]["mean"] == pytest.approx(280)
    assert summary["A"]["pct_r_total_positive"] == pytest.approx(100 * 4 / 6)
    rows = {r["Métrica"]: r for r in experiments.summary_table(summary)}
    assert rows["T_total (s)"]["A − B (media)"] == pytest.approx(70)
    assert rows["% con R_total > 0"]["Media B"] == pytest.approx(50)


def test_charts_data():
    frame = results_frame()
    hist = experiments.histogram(frame, "t_total_s", bins=5)
    assert list(hist.columns) == ["A", "B"] and hist["A"].sum() == 6 and hist["B"].sum() == 6
    counts = experiments.count_distribution(frame, "r_total", cap=2)
    assert list(counts.index) == ["0", "1", "2+"] and counts["A"].sum() == 6
    assert list(experiments.by_semester(frame, "t_total_s").index) == ["1", "2"]
    assert experiments.semester_counts(frame) == [50.0, 50.0] + [0.0] * 8


def test_official_summary_and_comparison():
    official = experiments.official_summary()
    assert official["seed"] == 42 and official["profiles"] == 500
    assert official["summary"]["A"]["t_total_s"]["mean"] == pytest.approx(2304.426268)
    rows = experiments.comparison_table(official["summary"], official["summary"])
    assert all(r["A (esta corrida)"] == r["A (oficial)"] for r in rows)
    same = {"variant": False, "config": {"seed": 42, "profiles": 500, "time_mode": official["timeMode"]}}
    assert experiments.same_setup_as_official(same, official)
    assert not experiments.same_setup_as_official({**same, "variant": True}, official)


def test_analysis_summary_reads_the_official_analysis():
    analysis = experiments.load_analysis(REAL_OFFICIAL)
    items = experiments.analysis_summary(analysis)
    assert len(items) == 5
    assert "no se rechaza H0" in items[0]["texto"] and items[0]["ok"] is False      # tesis: no se supera el 20 %
    assert items[1]["ok"] is True and "Wilcoxon" in items[1]["texto"]
    assert items[2]["ok"] is True       # R_traslape en B = 0


# --------------------------------------------------------------------------------------------- con el simulador de verdad

needs_simulator = pytest.mark.skipif(not paths.SIMULATION_JAR.exists() or shutil.which("java") is None,
                                     reason="falta el jar del simulador o Java")


def run_for_real(sandbox, config):
    run = experiments.start(config)
    assert wait_for(lambda: experiments.refresh(run["id"])["status"] != "running", 300)
    return experiments.refresh(run["id"])


@needs_simulator
def test_real_run_without_variant(sandbox):
    run = run_for_real(sandbox, small(profiles=30, time_mode="zero"))
    assert run["status"] == "finished", experiments.read_log(run["id"])
    out = experiments.out_folder(run["id"])
    frame = experiments.load_results(out)
    assert len(frame) == 60 and set(frame["condition"]) == {"A", "B"}
    assert experiments.load_analysis(out)["profiles"] == 30
    assert experiments.metadata(out)["variant"] is None
    assert experiments.progress(run["id"])["fraction"] == 1.0


@needs_simulator
def test_real_run_with_variant_only_in_first_semesters(sandbox):
    run = run_for_real(sandbox, small(profiles=30, time_mode="zero", analyze=False,
                                      semester_weights=[1, 1, 0, 0, 0, 0, 0, 0, 0, 0]))
    assert run["status"] == "finished", experiments.read_log(run["id"])
    out = experiments.out_folder(run["id"])
    assert set(experiments.load_results(out)["semester"]) <= {1, 2}
    assert experiments.metadata(out)["variant"] == {"semesterWeights": [1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]}
    assert experiments.load_analysis(out) is None
