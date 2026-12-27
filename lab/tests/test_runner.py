import os
import signal
import stat
import time

import pytest

import paths
import runner


@pytest.fixture
def sandbox(tmp_path, monkeypatch):
    """Un repositorio de mentira: las corridas y escenarios van a tmp_path, y Docker no se toca."""
    monkeypatch.setattr(paths, "REPO", tmp_path)
    monkeypatch.setattr(paths, "SCENARIOS", tmp_path / "bench/lab-runs/scenarios")
    monkeypatch.setattr(paths, "RUNS", tmp_path / "bench/lab-runs/runs")
    monkeypatch.setattr(paths, "EXPERIMENT_RUNS", tmp_path / "bench/lab-runs/experiments")
    monkeypatch.setattr(runner, "cleanup_containers", lambda: None)
    monkeypatch.setattr(runner, "leftover_containers", lambda: [])
    runner._children.clear()
    return tmp_path


def fake_script(folder, body):
    path = folder / "run-pico.sh"
    path.write_text("#!/usr/bin/env bash\n" + body)
    path.chmod(path.stat().st_mode | stat.S_IEXEC)
    return path


def is_dead(pid):
    """¿Ya murió el proceso? Lee /proc/<pid>/stat de una sola vez: el proceso puede desaparecer en cualquier momento.

    Un zombi (estado Z: terminó, pero su padre aún no lo ha recogido) también cuenta como muerto.
    """
    try:
        with open(f"/proc/{pid}/stat") as f:
            data = f.read()
    except (FileNotFoundError, ProcessLookupError):   # no existe, o desapareció entre abrirlo y leerlo
        return True
    return data.rsplit(")", 1)[1].split()[0] == "Z"


def wait_for(condition, seconds=10):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if condition():
            return True
        time.sleep(0.1)
    return False


# El script de mentira imita a run-pico.sh: un trap de Ctrl+C que "limpia" y un muestreador en segundo plano que
# ignora Ctrl+C (como el `sample &` real).
SLOW = '''
trap 'echo "==> Interrumpido"; touch "$OUT/trap-ran"; exit 130' INT TERM
mkdir -p "$OUT"
echo "==> 1 réplica(s), pico de 100 solicitudes/s"
( trap '' INT; while :; do sleep 0.2; done ) &
echo $! > "$OUT/sampler.pid"
while :; do sleep 0.2; done
'''


def test_parse_steps():
    assert runner.parse_steps("1:1000 3:4000, 1:50\n3:7") == [(1, 1000), (3, 4000), (1, 50), (3, 7)]
    assert runner.parse_steps("") == []
    for bad in ("1-1000", "x:1", "1:", "1:2:3"):
        with pytest.raises(ValueError):
            runner.parse_steps(bad)


@pytest.mark.parametrize("changes", [
    dict(steps=[]), dict(steps=[(2, 1000)]), dict(steps=[(1, 0)]), dict(steps=[(1, 10**7)]), dict(steps=[(1, 5)] * 11),
    dict(ramp=0), dict(hold=1), dict(down=-1), dict(alt_share=1.5), dict(advanced={"PATH": "/x"}),
    dict(advanced={"ENGINE1_CPUS": "4;rm -rf"}), dict(scenario_id="no-existe")])
def test_validate_rejects(sandbox, changes):
    assert runner.validate(runner.RunConfig(**changes))


def test_validate_accepts_defaults(sandbox):
    assert runner.validate(runner.RunConfig()) == []


def test_build_env_maps_the_form_to_run_pico_variables(sandbox):
    folder = paths.SCENARIOS / "esc1"
    folder.mkdir(parents=True)
    (folder / "students.json").write_text("[]")
    config = runner.RunConfig(scenario_id="esc1", steps=[(1, 500), (3, 4000)], ramp=5, hold=10, down=2, alt_share=0.25,
                              storm=False, observe=False, k6_dashboard=True, advanced={"ENGINE1_CPUS": "4,6"})
    env = runner.build_env(config, "bench/lab-runs/runs/x")
    assert env == {"STEPS": "1:500 3:4000", "RAMP": "5", "HOLD": "10", "DOWN": "2", "ALT_SHARE": "0.25",
                   "STORM_RATE": "0", "OBSERVE": "0", "K6_DASHBOARD": "1", "PREFIX": "lab",
                   "OUT": "bench/lab-runs/runs/x", "SCENARIO_DIR": "bench/lab-runs/scenarios/esc1",
                   "ENGINE1_CPUS": "4,6"}
    assert "SCENARIO_DIR" not in runner.build_env(runner.RunConfig(), "x")


def test_run_that_finishes_is_marked_finished(sandbox):
    script = fake_script(sandbox, 'mkdir -p "$OUT"; echo "==> 1 réplica(s), pico de 100 solicitudes/s"; echo \'\033[31mhola\033[0m\'\n')
    run = runner.start(runner.RunConfig(), script=script)
    assert wait_for(lambda: runner.refresh(run["id"])["status"] != "running")
    done = runner.refresh(run["id"])
    assert done["status"] == "finished" and done["exit_code"] == 0
    assert "hola" in runner.tail_log(run["id"]) and "\x1b" not in runner.tail_log(run["id"])
    assert runner.current_step(run["id"]) == (1, 100, 1)


def test_run_that_fails_is_marked_failed(sandbox):
    run = runner.start(runner.RunConfig(), script=fake_script(sandbox, "exit 3\n"))
    assert wait_for(lambda: runner.refresh(run["id"])["status"] != "running")
    assert runner.refresh(run["id"])["status"] == "failed"


def test_only_one_run_at_a_time_and_stop_cleans_the_whole_group(sandbox):
    script = fake_script(sandbox, SLOW)
    run = runner.start(runner.RunConfig(), script=script)
    assert runner.active_run()["id"] == run["id"]
    with pytest.raises(ValueError, match="Ya hay una prueba"):
        runner.start(runner.RunConfig(), script=script)
    out = sandbox / "bench/lab-runs/runs" / run["id"]
    assert wait_for(lambda: (out / "sampler.pid").exists())
    sampler = int((out / "sampler.pid").read_text())

    stopped, left = runner.stop(run["id"], grace=20)

    assert stopped["status"] == "stopped" and left == []
    assert (out / "trap-ran").exists(), "el trap de INT del script debe ejecutarse (así se apagan los contenedores)"
    assert wait_for(lambda: is_dead(sampler)), \
        "el muestreador en segundo plano también debe morir"
    assert runner.active_run() is None
    runner.start(runner.RunConfig(), script=fake_script(sandbox, "exit 0\n"))   # ya se puede lanzar otra


def test_stop_escalates_when_the_script_ignores_ctrl_c(sandbox):
    script = fake_script(sandbox, 'trap "" INT\nmkdir -p "$OUT"\nwhile :; do sleep 0.2; done\n')
    run = runner.start(runner.RunConfig(), script=script)
    time.sleep(0.5)
    stopped, _ = runner.stop(run["id"], grace=1)
    assert stopped["status"] == "stopped"


def test_run_whose_process_vanished_is_interrupted(sandbox):
    run = runner.start(runner.RunConfig(), script=fake_script(sandbox, SLOW))
    os.killpg(run["pgid"], signal.SIGKILL)
    runner._children.clear()    # como si el laboratorio se hubiera reiniciado
    assert wait_for(lambda: runner.refresh(run["id"])["status"] == "interrupted")


def test_busy_ports_detects_a_listener():
    import socket
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        s.listen()
        port = s.getsockname()[1]
        assert runner.busy_ports({"prueba": port}) == {"prueba": port}
    assert runner.busy_ports({"prueba": port}) == {}


def test_grafana_url_uses_dashboard_uid(sandbox):
    assert "/d/motor-de-horarios" in runner.grafana_url() and runner.grafana_url().endswith("&kiosk")
    assert not runner.grafana_url(kiosk=False).endswith("kiosk")
