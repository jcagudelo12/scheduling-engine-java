"""Historial: juntar corridas, alinear pasos, diferencias de configuración, notas y borrado (sin la página, sin Docker)."""

import json
import os

import pytest

import experiments
import history
import paths
import runner

ME = os.path.basename(open("/proc/self/cmdline").read().split("\0")[0])   # un nombre que sí aparece en nuestro proceso


@pytest.fixture
def sandbox(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "REPO", tmp_path)
    monkeypatch.setattr(paths, "BENCH", tmp_path / "bench")
    monkeypatch.setattr(paths, "RUNS", tmp_path / "bench/lab-runs/runs")
    monkeypatch.setattr(paths, "EXPERIMENT_RUNS", tmp_path / "bench/lab-runs/experiments")
    monkeypatch.setattr(paths, "EXPERIMENT_OFFICIAL", tmp_path / "official")
    runner._children.clear()
    experiments._children.clear()
    return tmp_path


def k6_json(p50=1.0, p95=2.0, p99=3.0, reqs=1000, fails=0, dropped=0):
    return {"metrics": {
        "http_reqs{phase:hold,endpoint:combinations}": {"values": {"count": reqs}},
        "http_reqs{phase:hold,endpoint:alternatives}": {"values": {"count": 0}},
        "http_req_failed{phase:hold}": {"values": {"passes": fails}},
        "dropped_iterations": {"values": {"count": dropped}},
        "http_req_duration{phase:hold}": {"values": {"med": p50, "p(95)": p95, "p(99)": p99}}}}


def fake_load(run_id, steps, status="finished", started="2026-12-02 10:00:00", p99=3.0, scenario_id="", observe=False,
              hold=10, pid=0, script_name="run-pico.sh", p99_by_step=None):
    folder = runner.run_folder(run_id)
    folder.mkdir(parents=True)
    for replicas, rate in steps:
        value = (p99_by_step or {}).get((replicas, rate), p99)
        (folder / f"lab_r{replicas}_t{rate}.json").write_text(json.dumps(k6_json(p99=value)))
    config = runner.asdict(runner.RunConfig(scenario_id=scenario_id, steps=steps, hold=hold, observe=observe,
                                            k6_dashboard=False))
    (folder / "run.json").write_text(json.dumps({
        "id": run_id, "pid": pid, "pgid": pid, "script_name": script_name, "status": status, "started_at": started,
        "config": config, "folder": str(folder), "stop_requested": False, "exit_code": 0}))
    return folder


def csv_text(a_total, b_total):
    rows = ["profile_id,program,semester,n_courses,window,preference,condition,t_total_s,r_traslape,r_cupo,r_total,"
            "courses_enrolled,courses_deferred,engine_calls,engine_ms_total,withdrawals,r_cupo_in_clash,near_loss"]
    for i in range(4):
        rows.append(f"P{i},X,1,4,1,noche,A,{a_total},1,0,1,4,0,0,0,0,0,0")
        rows.append(f"P{i},X,1,4,1,noche,B,{b_total},0,0,0,4,0,3,0.1,0,0,0")
    return "\n".join(rows) + "\n"


def fake_experiment(run_id, a=100, b=60, variant=False, time_mode="zero", seed=42, started="2026-12-02 11:00:00",
                    status="finished"):
    folder = experiments.run_folder(run_id)
    (folder / "out").mkdir(parents=True)
    (folder / "out" / "results.csv").write_text(csv_text(a, b))
    config = experiments.asdict(experiments.ExperimentRunConfig(
        profiles=4, seed=seed, time_mode=time_mode, analyze=False,
        semester_weights=[1] * 10 if variant else None))
    (folder / "run.json").write_text(json.dumps({
        "id": run_id, "pid": 0, "pgid": 0, "status": status, "started_at": started, "config": config,
        "variant": variant, "folder": str(folder), "stop_requested": False, "exit_code": 0, "design_holds": True}))
    return folder


# --------------------------------------------------------------------------------------------- tabla

def test_all_runs_newest_first_with_both_kinds(sandbox):
    fake_load("20261202-100000", [(1, 1000)], started="2026-12-02 10:00:00")
    fake_experiment("20261202-110000", started="2026-12-02 11:00:00")
    fake_load("20261201-090000", [(1, 500)], started="2026-12-01 09:00:00")
    entries = history.all_runs()
    assert [e["id"] for e in entries] == ["20261202-110000", "20261202-100000", "20261201-090000"]
    assert [e["kind"] for e in entries] == ["experiment", "load", "load"]


def test_history_table_summarizes_each_run(sandbox):
    fake_load("20261202-100000", [(1, 1000), (3, 8000)], p99=250.0)
    fake_experiment("20261202-110000", a=100, b=60, variant=True)
    table = history.history_table(history.all_runs()).set_index("Id")
    load = table.loc["20261202-100000"]
    assert load["Tipo"] == "Prueba de carga" and load["Estado"] == "Terminada"
    assert load["Configuración"] == "1×1000, 3×8000; meseta 10 s"
    assert "peor p99 250,0 ms" in load["Resultado"] and "no todos cumplen E2" in load["Resultado"]
    exp = table.loc["20261202-110000"]
    assert exp["Marca"] == "VARIANTE" and exp["Tipo"] == "Experimento"
    assert exp["Configuración"] == "4 perfiles, semilla 42, tiempo zero"
    assert "T_total A 100 s, B 60 s, A−B 40 s (−40,0 %)" in exp["Resultado"]


def test_load_headline_all_meet_e2(sandbox):
    fake_load("20261202-100000", [(1, 1000)], p99=5.0)
    (entry,) = history.all_runs()
    assert history.load_headline(entry["run"]).endswith("todos cumplen E2")


def test_filters(sandbox):
    fake_load("20261202-100000", [(1, 1000)])
    fake_load("20261202-100001", [(1, 1000)], status="failed")
    fake_experiment("20261202-110000")
    entries = history.all_runs()
    assert len(history.filter_entries(entries, ["load"], ["finished"])) == 1
    assert len(history.filter_entries(entries, ["load", "experiment"], ["finished"])) == 2
    assert len(history.filter_entries(entries, ["load", "experiment"], None)) == 3


# --------------------------------------------------------------------------------------------- comparar cargas

def test_steps_are_aligned_and_missing_steps_stay_empty(sandbox):
    fake_load("20261202-100000", [(1, 1000), (3, 8000)], p99_by_step={(1, 1000): 4.0, (3, 8000): 30.0})
    fake_load("20261202-100100", [(1, 1000)], p99=9.0)
    rows = {e["id"]: history.load_rows(e["run"]) for e in history.all_runs()}
    table = history.aligned_load_table(rows)
    assert list(table["Paso"]) == ["1×1000", "1×1000", "3×8000", "3×8000"]
    one = table[(table["Paso"] == "3×8000") & (table["Corrida"] == "20261202-100100")].iloc[0]
    assert one["p99 (ms)"] is None or one["p99 (ms)"] != one["p99 (ms)"]    # vacío (None o NaN)
    both = table[table["Paso"] == "1×1000"].set_index("Corrida")["p99 (ms)"]
    assert both["20261202-100000"] == 4.0 and both["20261202-100100"] == 9.0
    chart = history.p99_chart_frame(rows)
    assert list(chart.index) == ["1×1000", "3×8000"]           # en orden de los datos, no alfabético
    assert chart.loc["3×8000", "20261202-100100"] != chart.loc["3×8000", "20261202-100100"]


def test_chart_keeps_numeric_order_of_steps(sandbox):
    fake_load("20261202-100000", [(1, 9000), (1, 1000), (3, 8000), (1, 10000)])
    rows = {"x": history.load_rows(history.all_runs()[0]["run"])}
    assert list(history.p99_chart_frame(rows).index) == ["1×1000", "1×9000", "1×10000", "3×8000"]


def test_config_diff_only_shows_differences(sandbox):
    fake_load("20261202-100000", [(1, 1000)], hold=10)
    fake_load("20261202-100100", [(1, 1000), (3, 4000)], hold=20, scenario_id="mio")
    a, b = [history.load_config_flat(e["run"]) for e in history.all_runs()][::-1]
    diff = history.config_diff({"A": a, "B": b})
    assert set(diff["Campo"]) == {"Escenario", "Pasos (réplicas × tasa)", "Meseta (s)"}
    row = diff.set_index("Campo").loc["Escenario"]
    assert row["A"] == "ITM por defecto" and row["B"] == "mio"
    assert history.config_diff({"A": a, "B": dict(a)}).empty


def test_load_notes_flag_scenarios_and_observers(sandbox):
    fake_load("20261202-100000", [(1, 1000)], scenario_id="uno", observe=True)
    fake_load("20261202-100100", [(1, 1000)], scenario_id="dos", hold=20)
    notes = " ".join(history.load_notes([e["run"] for e in history.all_runs()]))
    assert "escenarios distintos" in notes and "no son oficiales" in notes and "mesetas" in notes
    fake_load("20261202-100200", [(1, 1000)])
    clean = history.load_notes([history.all_runs()[0]["run"]])
    assert clean == []


def test_official_baseline_is_skipped_when_it_does_not_match_the_report(sandbox):
    folder = paths.BENCH / "results"
    folder.mkdir(parents=True)
    (folder / "pico_environment.md").write_text("| Forma | rampa 25 s, meseta 45 s, descenso 5 s |\n")
    (folder / "report-pico.md").write_text("| Traefik | 1 | 4.000 | 4.000 | 0,53 |\n")
    (folder / "pico_r1_t4000.json").write_text(json.dumps(k6_json(reqs=180000)))
    (folder / "pico_r1_t1000.json").write_text(json.dumps(k6_json(reqs=90000)))     # no está en el informe
    assert history.official_load_baseline() is None
    (folder / "pico_r1_t1000.json").unlink()
    rows = history.official_load_baseline()
    assert rows and rows[0]["Logradas (sol/s)"] == 4000


def test_official_baseline_missing_folder(sandbox):
    assert history.official_load_baseline() is None


# --------------------------------------------------------------------------------------------- comparar experimentos

def test_compare_experiments_table_chart_and_diff(sandbox):
    fake_experiment("20261202-110000", a=100, b=60)
    fake_experiment("20261202-120000", a=200, b=50, seed=7)
    runs = [e["run"] for e in history.all_runs()]
    table, chart, flats, notes = history.compare_experiments(runs)
    assert notes == []
    t = table[(table["Corrida"] == "20261202-110000") & (table["Métrica"] == "T_total (s)")].iloc[0]
    assert (t["Media A"], t["Media B"], t["A − B (media)"]) == (100, 60, 40)
    assert t["Perfiles"] == 4 and t["Semilla"] == 42 and t["Variante"] == "no"
    assert list(chart.index) == ["20261202-120000", "20261202-110000"]
    assert history.config_diff(flats)["Campo"].tolist() == ["Semilla"]
    assert history.to_csv(table).startswith(b"Corrida,")


def test_compare_experiments_warns_about_variants_and_time_modes(sandbox):
    fake_experiment("20261202-110000", variant=True)
    fake_experiment("20261202-120000", time_mode="measured")
    _, _, _, notes = history.compare_experiments([e["run"] for e in history.all_runs()])
    text = " ".join(notes)
    assert "VARIANTE — no son resultados de la tesis" in text and "zero y measured" in text


def test_compare_experiments_with_official(sandbox):
    paths.EXPERIMENT_OFFICIAL.mkdir(parents=True)
    (paths.EXPERIMENT_OFFICIAL / "results.csv").write_text(csv_text(300, 150))
    (paths.EXPERIMENT_OFFICIAL / "metadata.json").write_text(json.dumps(
        {"seed": 42, "profiles": 4, "config": {"engine": {"timeMode": "measured"}}}))
    fake_experiment("20261202-110000", a=100, b=60)
    runs = [e["run"] for e in history.all_runs()]
    table, chart, flats, notes = history.compare_experiments(runs, include_official=True)
    assert history.OFFICIAL_LABEL in set(table["Corrida"]) and history.OFFICIAL_LABEL in chart.index
    assert any("zero y measured" in n for n in notes)
    assert "Modo de tiempo" in set(history.config_diff(flats)["Campo"])


# --------------------------------------------------------------------------------------------- notas

def test_note_roundtrip_and_cleaning(sandbox):
    folder = fake_load("20261202-100000", [(1, 1000)])
    before = (folder / "run.json").read_text()
    assert history.load_note("load", "20261202-100000") == ""
    assert history.save_note("load", "20261202-100000", "  sin   Grafana\n3 réplicas\x00 ") == "sin Grafana 3 réplicas"
    assert (folder / "note.txt").read_text() == "sin Grafana 3 réplicas"
    assert history.load_note("load", "20261202-100000") == "sin Grafana 3 réplicas"
    assert history.all_runs()[0]["note"] == "sin Grafana 3 réplicas"
    assert (folder / "run.json").read_text() == before                  # run.json no se reescribe
    history.save_note("load", "20261202-100000", "   ")
    assert not (folder / "note.txt").exists()


def test_note_length_limit(sandbox):
    fake_load("20261202-100000", [(1, 1000)])
    assert len(history.save_note("load", "20261202-100000", "x" * 200)) == 200
    with pytest.raises(ValueError):
        history.save_note("load", "20261202-100000", "x" * 201)


def test_note_rejects_bad_ids(sandbox):
    fake_load("20261202-100000", [(1, 1000)])
    for bad in ("../runs", "..", "20261202-100000/../x", "", "abc"):
        with pytest.raises(ValueError):
            history.save_note("load", bad, "hola")
    with pytest.raises(ValueError):
        history.save_note("otro", "20261202-100000", "hola")


# --------------------------------------------------------------------------------------------- borrado

def test_delete_removes_only_that_run(sandbox):
    keep = fake_load("20261202-100000", [(1, 1000)])
    gone = fake_load("20261202-100100", [(1, 1000)], status="failed")
    exp = fake_experiment("20261202-110000")
    history.delete_run("load", "20261202-100100")
    assert not gone.exists() and keep.exists() and exp.exists()
    history.delete_run("experiment", "20261202-110000")
    assert not exp.exists() and keep.exists()


def test_delete_rejects_running_runs(sandbox):
    folder = fake_load("20261202-100000", [(1, 1000)], status="running", pid=os.getpid(), script_name=ME)
    with pytest.raises(ValueError, match="en marcha"):
        history.delete_run("load", "20261202-100000")
    assert folder.exists()


def test_delete_rejects_traversal_and_unknown_ids(sandbox):
    outside = sandbox / "bench/lab-runs/scenarios"
    outside.mkdir(parents=True)
    fake_load("20261202-100000", [(1, 1000)])
    for bad in ("..", "../scenarios", "20261202-100000/../../scenarios", "/etc", "20261202-100000;rm", "20261202-999999-x"):
        with pytest.raises(ValueError):
            history.delete_run("load", bad)
    with pytest.raises(ValueError):
        history.delete_run("load", "20261202-111111")       # bien formado pero no existe
    assert outside.exists()


def test_delete_rejects_symlinks_and_never_follows_them(sandbox):
    target = sandbox / "precious"
    target.mkdir()
    (target / "keep.txt").write_text("x")
    paths.RUNS.mkdir(parents=True)
    (paths.RUNS / "20261202-100000").symlink_to(target, target_is_directory=True)
    with pytest.raises(ValueError, match="enlace"):
        history.delete_run("load", "20261202-100000")
    assert (target / "keep.txt").exists()
    # un enlace DENTRO de la carpeta de la corrida se borra como enlace, sin tocar su destino
    folder = fake_load("20261202-100100", [(1, 1000)], status="failed")
    (folder / "link").symlink_to(target, target_is_directory=True)
    history.delete_run("load", "20261202-100100")
    assert not folder.exists() and (target / "keep.txt").exists()
