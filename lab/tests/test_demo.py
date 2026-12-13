"""Demo: comandos de Compose, ajuste de puertos, token, estado y exclusión con las pruebas (sin Docker real)."""

import json
import os
import shutil
import stat
import subprocess
import time

import pytest

import demo
import experiments
import paths
import runner

REAL_REPO = paths.REPO


@pytest.fixture
def sandbox(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "REPO", tmp_path)
    monkeypatch.setattr(paths, "SCENARIOS", tmp_path / "bench/lab-runs/scenarios")
    monkeypatch.setattr(paths, "RUNS", tmp_path / "bench/lab-runs/runs")
    monkeypatch.setattr(paths, "EXPERIMENT_RUNS", tmp_path / "bench/lab-runs/experiments")
    monkeypatch.setattr(paths, "DEMO_RUNS", tmp_path / "bench/lab-runs/demo")
    monkeypatch.setattr(runner, "cleanup_containers", lambda: None)
    monkeypatch.setattr(runner, "leftover_containers", lambda: [])
    runner._children.clear()
    experiments._children.clear()
    demo._children.clear()
    return tmp_path


def fake_script(folder, name, body):
    path = folder / name
    path.write_text("#!/usr/bin/env bash\n" + body)
    path.chmod(path.stat().st_mode | stat.S_IEXEC)
    return path


def wait_for(condition, seconds=10):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if condition():
            return True
        time.sleep(0.1)
    return False


def running_fake_run(module, folder_base, run_id="20261202-100000", script_name=None):
    """Una corrida «en marcha» de mentira: apunta a este mismo proceso, que sí está vivo."""
    me = os.path.basename(open("/proc/self/cmdline").read().split("\0")[0])
    folder = folder_base / run_id
    folder.mkdir(parents=True)
    run = {"id": run_id, "pid": os.getpid(), "pgid": os.getpid(), "script_name": script_name or me, "status": "running",
           "started_at": "2026-12-02 10:00:00", "config": runner.asdict(runner.RunConfig()) if module is runner
           else experiments.asdict(experiments.ExperimentRunConfig()), "variant": False, "folder": str(folder),
           "stop_requested": False, "exit_code": None}
    (folder / "run.json").write_text(json.dumps(run))


# --------------------------------------------------------------------------------------------- comandos

def test_compose_command_uses_deploy_and_the_loopback_override():
    cmd = demo.compose_cmd("up", "-d", "--build")
    assert cmd[:2] == ["docker", "compose"]
    files = [cmd[i + 1] for i, a in enumerate(cmd) if a == "-f"]
    assert files == [str(paths.DEPLOY_COMPOSE), str(paths.DEMO_COMPOSE)]
    assert cmd[-3:] == ["up", "-d", "--build"]
    assert all(isinstance(a, str) for a in cmd)


def test_ps_command_is_by_project_name():
    assert demo.ps_cmd() == ["docker", "compose", "-p", "sched-engine", "ps", "--format", "json"]


def test_down_command_only_deletes_volumes_when_asked():
    assert "-v" not in demo.down_command()
    assert demo.down_command(delete_volumes=True)[-2:] == ["down", "-v"]


@pytest.mark.skipif(shutil.which("docker") is None, reason="no hay docker")
def test_override_leaves_every_published_port_on_loopback():
    """`docker compose config` real: ningún puerto publicado queda abierto a toda la red."""
    env = {**os.environ, "NATS_INGEST_PASSWORD": "solo-para-la-prueba", "NATS_QUERY_PASSWORD": "solo-para-la-prueba", "GRAFANA_ADMIN_PASSWORD": "x"}
    cmd = ["docker", "compose", "-f", str(REAL_REPO / "deploy/docker-compose.yml"),
           "-f", str(REAL_REPO / "lab/docker-compose.demo.yml"), "--profile", "observability", "--profile", "tools",
           "config", "--format", "json"]
    out = subprocess.run(cmd, capture_output=True, text=True, env=env, cwd=REAL_REPO)
    if out.returncode != 0 and "unknown flag" in out.stderr + out.stdout:
        pytest.skip("este Docker Compose no entiende --format json")
    assert out.returncode == 0, out.stderr
    services = json.loads(out.stdout)["services"]
    published = {(name, p["published"], p["host_ip"]) for name, s in services.items() for p in s.get("ports", [])}
    assert ("lb", "8080", "127.0.0.1") in published and ("ingest", "50051", "127.0.0.1") in published
    assert all(ip == "127.0.0.1" for _, _, ip in published), published


def test_override_file_declares_only_ports_with_override_tag():
    text = paths.DEMO_COMPOSE.read_text()
    assert text.count("ports: !override") == 2 and "127.0.0.1:8080:80" in text and "127.0.0.1:50051:50051" in text


# --------------------------------------------------------------------------------------------- estado de Docker

PS_LINES = "\n".join(json.dumps(c) for c in [
    {"Service": "nats", "Name": "sched-engine-nats-1", "State": "running", "Health": ""},
    {"Service": "ingest", "Name": "sched-engine-ingest-1", "State": "running", "Health": "healthy"},
    {"Service": "engine", "Name": "sched-engine-engine-1", "State": "running", "Health": "starting"},
    {"Service": "lb", "Name": "sched-engine-lb-1", "State": "running", "Health": ""}])


def test_parse_ps_one_json_per_line_and_as_a_list():
    lines = demo.parse_ps(PS_LINES)
    assert [c["service"] for c in lines] == ["nats", "ingest", "engine", "lb"] and lines[1]["health"] == "healthy"
    as_list = demo.parse_ps("[" + ",".join(PS_LINES.splitlines()) + "]")
    assert as_list == lines
    assert demo.parse_ps("") == [] and demo.parse_ps("no es json\n{roto") == []


def test_classify_states():
    assert demo.classify(demo.parse_ps(PS_LINES))[0] == "up"
    assert demo.classify([])[0] == "off"
    partial = [c for c in demo.parse_ps(PS_LINES) if c["service"] != "lb"]
    assert demo.classify(partial) == ("error", ["lb"])
    stopped = [{**c, "state": "exited"} for c in demo.parse_ps(PS_LINES)]
    assert demo.classify(stopped)[0] == "off"


def test_status_off_up_error_and_failed_start(sandbox, monkeypatch):
    assert demo.status(fresh=True)["state"] == "off"
    monkeypatch.setattr(demo, "containers", lambda: demo.parse_ps(PS_LINES))
    assert demo.status(fresh=True)["state"] == "up"
    monkeypatch.setattr(demo, "containers", lambda: [c for c in demo.parse_ps(PS_LINES) if c["service"] != "engine"])
    info = demo.status(fresh=True)
    assert info["state"] == "error" and "engine" in info["detail"]
    monkeypatch.setattr(demo, "containers", lambda: [])
    folder = paths.DEMO_RUNS / "20261202-100000"
    folder.mkdir(parents=True)
    (folder / "run.json").write_text(json.dumps({"id": "20261202-100000", "pid": 0, "pgid": 0, "status": "failed",
                                                  "started_at": "x", "exit_code": 1}))
    assert demo.status(fresh=True)["state"] == "error"


# --------------------------------------------------------------------------------------------- encender y apagar

def test_start_and_stop_lifecycle(sandbox, monkeypatch):
    script = fake_script(sandbox, "run-demo.sh", 'trap "exit 130" INT TERM\necho "==> encendiendo"\nwhile :; do sleep 0.2; done\n')
    monkeypatch.setattr(demo, "down_command", lambda delete_volumes=False: ["true"])
    run = demo.start(script)
    assert wait_for(lambda: "encendiendo" in demo.tail_log(run["id"]))
    assert demo.status(fresh=True)["state"] == "starting"
    with pytest.raises(ValueError, match="ya se está encendiendo"):
        demo.start(script)
    ok, _ = demo.stop()
    assert ok
    assert demo.refresh(run["id"])["status"] == "stopped"
    assert demo.status(fresh=True)["state"] == "off"


def test_failed_start_is_reported_then_cleared_by_stop(sandbox, monkeypatch):
    script = fake_script(sandbox, "run-demo.sh", 'echo "error: puerto ocupado"\nexit 1\n')
    monkeypatch.setattr(demo, "down_command", lambda delete_volumes=False: ["true"])
    run = demo.start(script)
    assert wait_for(lambda: demo.refresh(run["id"])["status"] == "failed")
    assert "puerto ocupado" in demo.tail_log(run["id"])
    assert demo.status(fresh=True)["state"] == "error"
    demo.stop()
    assert demo.status(fresh=True)["state"] == "off"


def test_stop_passes_volumes_flag_only_when_confirmed(sandbox, monkeypatch):
    seen = []
    monkeypatch.setattr(demo, "down_command", lambda delete_volumes=False: seen.append(delete_volumes) or ["true"])
    demo.stop()
    demo.stop(delete_volumes=True)
    assert seen == [False, True]


def test_start_script_reads_run_demo_arguments():
    text = (REAL_REPO / "lab/run-demo.sh").read_text()
    assert "set -euo pipefail" in text and "setup-dev.sh" in text and "--force" not in text.replace("sin --force", "")


# --------------------------------------------------------------------------------------------- exclusión

def test_demo_up_blocks_load_tests_and_experiments(sandbox, monkeypatch):
    monkeypatch.setattr(demo, "stack_up", lambda: True)
    with pytest.raises(ValueError, match="Detén la demo en la pestaña 5. Demo"):
        runner.start(runner.RunConfig(), script=fake_script(sandbox, "run-pico.sh", "exit 0\n"))
    assert "Detén la demo en la pestaña 5. Demo" in experiments.blocking_reason()
    assert not paths.RUNS.exists() or not list(paths.RUNS.iterdir())


def test_demo_starting_also_blocks_tests(sandbox):
    running_fake_run(demo, paths.DEMO_RUNS, script_name=None)
    assert demo.blocking_for_tests() == demo.BLOCK_MESSAGE
    assert "pestaña 5. Demo" in experiments.blocking_reason()


def test_tests_run_when_demo_is_off(sandbox):
    assert demo.blocking_for_tests() is None
    assert experiments.blocking_reason() is None


def test_running_load_test_or_experiment_blocks_the_demo(sandbox, monkeypatch):
    called = []
    monkeypatch.setattr(demo.subprocess, "Popen", lambda *a, **k: called.append(a))
    running_fake_run(runner, paths.RUNS)
    with pytest.raises(ValueError, match="prueba de carga"):
        demo.start()
    shutil.rmtree(paths.RUNS)
    running_fake_run(experiments, paths.EXPERIMENT_RUNS)
    with pytest.raises(ValueError, match="experimento"):
        demo.start()
    assert called == []


def test_demo_cannot_start_twice_when_already_up(sandbox, monkeypatch):
    monkeypatch.setattr(demo, "stack_up", lambda: True)
    with pytest.raises(ValueError, match="ya está encendida"):
        demo.start()


# --------------------------------------------------------------------------------------------- token

def test_validate_token_request():
    assert demo.validate_token_request("P0001", ["MEC07-1", "CB01-2"]) == []
    assert demo.validate_token_request("P 1", ["A"])
    assert demo.validate_token_request("P0001", [])
    assert demo.validate_token_request("P0001", ["mec07"])               # minúsculas
    assert demo.validate_token_request("P0001", ["A;rm -rf /"])
    assert demo.validate_token_request("P0001", ["A" * 21])
    assert demo.validate_token_request("P0001", [f"C{i}" for i in range(demo.MAX_COURSES + 1)])
    assert demo.validate_token_request("", ["A"])
    assert demo.validate_token_request("a" * 41, ["A"])


def test_parse_courses():
    assert demo.parse_courses("mec07-1, MEC07-2  mec07-1\nCB01-1") == ["MEC07-1", "MEC07-2", "CB01-1"]
    assert demo.parse_courses("") == []


def test_token_command_is_an_argument_list_with_the_documented_flags():
    cmd = demo.token_command("P0001", ["A-1", "B-2"])
    assert cmd[:3] == ["java", "-jar", str(paths.SIMULATION_JAR)] and cmd[3] == "token"
    pairs = dict(zip(cmd[4::2], cmd[5::2]))
    assert pairs == {"--key": str(paths.DEMO_PRIVATE_KEY), "--kid": "dev-1", "--student": "P0001",
                     "--courses": "A-1,B-2", "--iss": "institucion-dev", "--aud": "sched-engine"}


def test_make_token_validates_before_running_anything(sandbox, monkeypatch):
    monkeypatch.setattr(demo.subprocess, "run", lambda *a, **k: pytest.fail("no debe ejecutar nada"))
    with pytest.raises(ValueError):
        demo.make_token("P0001", ["mal código"])


def test_make_token_runs_the_simulator_without_a_shell(sandbox, monkeypatch):
    monkeypatch.setattr(paths, "SIMULATION_JAR", sandbox / "sim.jar")
    monkeypatch.setattr(paths, "DEMO_PRIVATE_KEY", sandbox / "dev-1.key")
    (sandbox / "sim.jar").write_text("x")
    (sandbox / "dev-1.key").write_text("x")
    seen = {}

    def fake_run(cmd, **kwargs):
        seen["cmd"], seen["kwargs"] = cmd, kwargs
        return subprocess.CompletedProcess(cmd, 0, stdout="aaa.bbb.ccc\n", stderr="")

    monkeypatch.setattr(demo.subprocess, "run", fake_run)
    assert demo.make_token("P0001", ["MEC07-1"]) == "aaa.bbb.ccc"
    assert isinstance(seen["cmd"], list) and not seen["kwargs"].get("shell")


def test_make_token_reports_failures_without_leaking_garbage(sandbox, monkeypatch):
    monkeypatch.setattr(paths, "SIMULATION_JAR", sandbox / "sim.jar")
    monkeypatch.setattr(paths, "DEMO_PRIVATE_KEY", sandbox / "dev-1.key")
    (sandbox / "sim.jar").write_text("x")
    with pytest.raises(RuntimeError, match="llave"):
        demo.make_token("P0001", ["MEC07-1"])           # falta la llave
    (sandbox / "dev-1.key").write_text("x")
    monkeypatch.setattr(demo.subprocess, "run",
                        lambda cmd, **k: subprocess.CompletedProcess(cmd, 1, stdout="", stderr="boom"))
    with pytest.raises(RuntimeError, match="boom"):
        demo.make_token("P0001", ["MEC07-1"])


def test_catalog_info(sandbox, monkeypatch):
    monkeypatch.setattr(paths, "DEMO_CATALOG", sandbox / "demo.json")
    assert demo.catalog_info() is None
    (sandbox / "demo.json").write_text(json.dumps({
        "courses": [{"id": "B-1", "credits": 3}, {"id": "A-1", "credits": 3}],
        "students": [{"id": "P0001", "courses": ["A-1"]}]}))
    assert demo.catalog_info() == {"students": {"P0001": ["A-1"]}, "courses": ["A-1", "B-1"]}
    (sandbox / "demo.json").write_text("{roto")
    assert demo.catalog_info() is None
