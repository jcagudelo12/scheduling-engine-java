"""Pruebas del generador de escenarios (perfil itm). Se corren con: python3 -m pytest bench/tests"""

import hashlib
import json
import subprocess
import sys
from collections import Counter

import pytest

import generate_scenario as gen

FILES = ["scenario.json", "students.json", "alternatives.json", "worst.json", "drain.txt"]

# sha256 de los 5 archivos de `--profile itm` SIN opciones nuevas, medidos antes de añadir las opciones por semestre.
# Las cifras publicadas (bench/results/report-pico.md) dependen de estos datos: si esta prueba falla, el cambio al
# generador alteró el escenario por defecto y habría que volver a medir todo.
DEFAULT_SHA256 = {
    "scenario.json": "3adfc4334838d1ea06b4f9efceb8e86e13784fdba2e97252d691724f0f16165a",
    "students.json": "1a62d2c376cee40eed93787db660f4440579977dc6022c5808a2c8a3a05953d6",
    "alternatives.json": "330d8d56dcfea3827e28b53d71c536d16253a0bf0584ec7f1d5812d2ad62173a",
    "worst.json": "190b732e5bca308375ccbb4e1569e57757bca65a80640c399dfb7bc2c95cb689",
    "drain.txt": "b34d6589b6612c659ba6d7f44c72486c5fa3e015193b99a1c13d2234b25f59df",
}

SMALL = dict(max_credits=28, seed=2026, worst_share=0.005, avoid_share=0.35, regular_share=0.74)


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def small(out, students_n=400, **extra):
    return gen.itm(students_n, **{**SMALL, "programs": 3, "semesters": 5, **extra}, out=out)


def test_default_output_is_byte_identical(tmp_path):
    gen.itm(29_755, **SMALL, out=tmp_path)
    assert {name: sha(tmp_path / name) for name in FILES} == DEFAULT_SHA256


def test_semester_students_are_exact(tmp_path):
    counts = {1: 120, 2: 80, 3: 50, 4: 30, 5: 10}
    summary = small(tmp_path, semester_counts=counts)
    assert summary["students"] == 290
    assert summary["students_per_semester"] == counts
    assert len(json.loads((tmp_path / "scenario.json").read_text())["courses"]) == summary["courses"]
    # 1 solicitud de /combinations por estudiante (el peor caso reemplaza algunas, no añade)
    assert len(json.loads((tmp_path / "students.json").read_text())) == 290


def test_missing_semesters_have_no_students(tmp_path):
    summary = small(tmp_path, semester_counts={2: 100})
    assert summary["students_per_semester"] == {1: 0, 2: 100, 3: 0, 4: 0, 5: 0}


def test_semester_weights_add_up_to_the_total(tmp_path):
    summary = small(tmp_path, students_n=1001, semester_weights={1: 5, 2: 3, 3: 1, 4: 1, 5: 1})
    per_semester = summary["students_per_semester"]
    assert sum(per_semester.values()) == 1001
    assert per_semester[1] > per_semester[2] > per_semester[3]
    assert abs(per_semester[1] - 1001 * 5 / 11) <= 1


def test_apportion_is_exact_and_deterministic():
    plan = gen.semester_plan(10, 3, weights={1: 1, 2: 1, 3: 1})
    assert plan == {1: 4, 2: 3, 3: 3} and sum(plan.values()) == 10


def test_same_seed_same_files_and_other_seed_differs(tmp_path):
    a, b, c = tmp_path / "a", tmp_path / "b", tmp_path / "c"
    small(a, semester_counts={1: 100, 2: 60})
    small(b, semester_counts={1: 100, 2: 60})
    gen.itm(160, **{**SMALL, "seed": 7, "programs": 3, "semesters": 5}, out=c, semester_counts={1: 100, 2: 60})
    assert [sha(a / n) for n in FILES] == [sha(b / n) for n in FILES]
    assert sha(a / "students.json") != sha(c / "students.json")


def test_programs_and_semesters_shape_the_catalog(tmp_path):
    small_summary = gen.itm(300, **{**SMALL, "programs": 2, "semesters": 3}, out=tmp_path / "s")
    big_summary = gen.itm(300, **{**SMALL, "programs": 6, "semesters": 3}, out=tmp_path / "b")
    assert big_summary["courses"] > small_summary["courses"]
    assert set(small_summary["students_per_semester"]) == {1, 2, 3}


def test_capacities_and_full_share(tmp_path):
    small(tmp_path, capacities=[10, 12], full_share=0.5)
    sections = json.loads((tmp_path / "scenario.json").read_text())["sections"]
    normal = [s for s in sections if not s["course"].startswith("W")]
    assert {s["capacity"] for s in normal} <= {10, 12}
    full = sum(1 for s in normal if s["available"] == 0) / len(normal)
    assert 0.4 < full < 0.6
    none_full = small(tmp_path / "x", full_share=0.0)
    assert none_full["full_sections"] == 0


def test_students_only_reference_existing_courses(tmp_path):
    small(tmp_path, semester_counts={1: 80, 2: 40})
    ids = {c["id"] for c in json.loads((tmp_path / "scenario.json").read_text())["courses"]}
    for st in json.loads((tmp_path / "students.json").read_text()):
        assert set(st["eligible_courses"]) <= ids
    assert (tmp_path / "drain.txt").read_text().strip()


def test_courses_per_student_are_reported(tmp_path):
    summary = small(tmp_path)
    assert sum(summary["courses_per_student"].values()) == summary["students"]


def test_cli_parsers():
    assert gen.parse_pairs("1:5000, 2:4500", "x") == {1: 5000.0, 2: 4500.0}
    assert gen.parse_capacities("30, 35") == [30, 35]
    for bad in ("1-5000", "a:2", "1:2,1:3", ""):
        with pytest.raises(ValueError):
            gen.parse_pairs(bad, "x")
    with pytest.raises(ValueError):
        gen.parse_capacities("0,5")


@pytest.mark.parametrize("kwargs", [
    dict(semester_counts={6: 10}),                       # el semestre 6 no existe (hay 5)
    dict(semester_counts={1: -5}),
    dict(semester_counts={1: 1.5}),
    dict(semester_counts={1: 5}, semester_weights={1: 1}),
    dict(semester_weights={1: 0}),
    dict(full_share=1.5),
    dict(avoid_share=-0.1),
])
def test_invalid_inputs_are_rejected(tmp_path, kwargs):
    with pytest.raises(ValueError):
        small(tmp_path, **kwargs)


def test_cli_rejects_inconsistent_total(tmp_path):
    result = subprocess.run(
        [sys.executable, gen.__file__, "--profile", "itm", "--out-dir", str(tmp_path), "--programs", "2",
         "--semesters", "2", "--semester-students", "1:50,2:50", "1000", "999"],
        capture_output=True, text=True)
    assert result.returncode == 2 and "no coincide" in result.stderr
