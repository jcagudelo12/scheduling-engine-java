import json

import results


def k6_summary(p99=50.0, fails=0, dropped=0):
    reqs = {"values": {"count": 6000}}
    return {"metrics": {
        "http_reqs{phase:hold,endpoint:combinations}": reqs,
        "http_reqs{phase:hold,endpoint:alternatives}": {"values": {"count": 3000}},
        "http_req_failed{phase:hold}": {"values": {"passes": fails}},
        "http_req_duration{phase:hold}": {"values": {"med": 4.5, "p(95)": 20.0, "p(99)": p99}},
        "dropped_iterations": {"values": {"count": dropped}},
    }}


def test_step_results_reads_k6_and_docker_stats(tmp_path):
    (tmp_path / "lab_r1_t100.json").write_text(json.dumps(k6_summary()))
    (tmp_path / "lab_r1_t100_hold_start_ms.txt").write_text("1000000")
    (tmp_path / "lab_r1_t100_stats.txt").write_text(
        "1000 bench-pico-engine1-1 100.0% 1MiB / 1GiB\n1001 bench-pico-engine1-1 50.0% 1MiB / 1GiB\n"
        "1001 bench-pico-k6 30.0% 1MiB / 1GiB\n5000 bench-pico-engine1-1 999.0% 1MiB / 1GiB\n")
    (tmp_path / "lab_r1_t100_k6_dashboard.html").write_text("<html>")
    [row] = results.step_results(tmp_path, "lab", 60)
    assert row["Solicitudes"] == 9000 and row["Logradas (sol/s)"] == 150
    assert row["p50 (ms)"] == 4.5 and row["p99 (ms)"] == 50.0
    assert row["CPU por motor (%)"] == 75 and row["CPU k6 (%)"] == 30    # fuera de la meseta no cuenta
    assert row["Cumple E2"] is True and row["reporte_k6"].endswith("_k6_dashboard.html")


def test_e2_fails_with_slow_p99_errors_or_dropped(tmp_path):
    for name, kwargs in (("a", dict(p99=300.0)), ("b", dict(fails=100)), ("c", dict(dropped=5))):
        (tmp_path / name).mkdir()
        (tmp_path / name / "lab_r1_t10.json").write_text(json.dumps(k6_summary(**kwargs)))
        assert results.step_results(tmp_path / name, "lab", 60)[0]["Cumple E2"] is False


def test_steps_sorted_and_missing_files_tolerated(tmp_path):
    for rate in (200, 100):
        (tmp_path / f"lab_r1_t{rate}.json").write_text(json.dumps(k6_summary()))
    (tmp_path / "lab_r3_t50.json").write_text("{roto")
    rows = results.step_results(tmp_path, "lab", 60)
    assert [r["Tasa pico (sol/s)"] for r in rows] == [100, 200]
    assert rows[0]["CPU por motor (%)"] is None
    assert results.step_results(tmp_path / "vacio", "lab", 60) == []
