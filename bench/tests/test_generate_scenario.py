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


# ---------------------------------------------------------------------------------------------
# Materias reales del ITM (`--plans`)
# ---------------------------------------------------------------------------------------------

import re  # noqa: E402
from pathlib import Path  # noqa: E402

REAL_PLANS = Path(gen.__file__).parent / "itm" / "planes.json"


def subject(name, credits):
    return {"nombre": name, "nombre_normalizado": name.lower(), "creditos": credits,
            "horas_presenciales": 3, "horas_independientes": 6}


def program(slug, levels, valid=True, shares=None):
    p = {"slug": slug, "nombre": slug, "validado": valid,
         "niveles": [{"nivel": i + 1, "materias": ms} for i, ms in enumerate(levels)]}
    if shares:
        p["comparte_malla_con"] = shares
    return p


def fixture(tmp_path):
    """3 programas utiles (a, b, ing), 1 duplicado de malla (tec), 1 no validado (bad)."""
    math, phys = subject("Matematicas Basicas p", 3), subject("Fisica", 4)
    plans = {"generado": "2026-01-01", "programas": [
        program("a", [[math, subject("Electiva I", 2), subject("Sin creditos", 0)],
                      [subject("Calculo", 3), subject("Ingles II", 2)]]),
        program("b", [[subject("Matematicas Basicas", 3), phys], [subject("Calculo", 4), subject("Electiva I", 2)]]),
        program("bad", [[math]], valid=False),
        program("ing", [[phys, subject("Algebra", 3)], [subject("Ingles II", 2)]], shares=["tec"]),
        program("tec", [[phys, subject("Algebra", 3)], [subject("Ingles II", 2)]], shares=["ing"]),
    ]}
    path = tmp_path / "planes.json"
    path.write_text(json.dumps(plans))
    return path


def plans_run(tmp_path, plans, name="out", students_n=300, **extra):
    out = tmp_path / name
    summary = gen.itm(students_n, **{**SMALL, "programs": None, "semesters": None, **extra}, out=out, plans=plans)
    return out, summary


def load_scenario(out):
    return json.loads((out / "scenario.json").read_text())


def test_plans_catalog_dedups_and_shares(tmp_path):
    cat = gen.real_catalog(fixture(tmp_path), None, None)
    assert cat["program_slugs"] == ["a", "b", "ing"]                  # sin «bad» (no validado) ni «tec» (misma malla que ing)
    assert cat["semesters"] == 2 and cat["programs"] == 3
    ids = {}
    for (p, level), course_ids in cat["plan"].items():
        for cid in course_ids:
            ids.setdefault(cid, set()).add(p)
    assert all(re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", c) for c in cat["courses"])
    # «Matematicas Basicas p» (a) y «Matematicas Basicas» (b) son la misma asignatura; Fisica la comparten b e ing
    assert len(cat["plan"][(0, 1)]) == 2 and cat["plan"][(0, 1)][0] == cat["plan"][(1, 1)][0]
    assert cat["plan"][(1, 1)][1] == cat["plan"][(2, 1)][0]
    # Calculo: 3 créditos en a y 4 en b → asignaturas distintas; las electivas no se comparten; Ingles II sí
    assert cat["plan"][(0, 2)][0] != cat["plan"][(1, 2)][0]
    assert cat["credit_conflicts"] == 1
    assert cat["plan"][(0, 1)][1] != cat["plan"][(1, 2)][1]
    assert cat["plan"][(0, 2)][1] == cat["plan"][(2, 2)][0]
    assert cat["max_level_credits"] == 7                              # b nivel 1: 3 + 4
    assert cat["shared"] + cat["specific"] == len(cat["courses"])


def test_plans_output_is_deterministic_valid_and_within_credits(tmp_path):
    plans = fixture(tmp_path)
    a, summary = plans_run(tmp_path, plans, "a")
    b, _ = plans_run(tmp_path, plans, "b")
    assert [sha(a / n) for n in FILES] == [sha(b / n) for n in FILES]
    scenario = load_scenario(a)
    credits = {c["id"]: c["credits"] for c in scenario["courses"] if not c["id"].startswith("W")}
    assert len(credits) == len({c["id"] for c in scenario["courses"]}) - 7
    sec_ids = [s["id"] for s in scenario["sections"]]
    assert len(sec_ids) == len(set(sec_ids)) and all(re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", i) for i in sec_ids)
    for name in ("students.json", "alternatives.json", "worst.json", "worst-hot.json"):
        for st in json.loads((a / name).read_text()):
            courses = st["eligible_courses"]
            assert courses and len(set(courses)) == len(courses)
            known = {c["id"]: c["credits"] for c in scenario["courses"]}
            assert set(courses) <= set(known)
            assert sum(known[c] for c in courses) <= scenario["max_credits"]
    assert summary["over_credit_cap"] == 0
    assert summary["real_plans"]["validated"] == 4 and summary["real_plans"]["total"] == 5


def test_plans_max_credits_is_raised_to_what_the_requests_need(tmp_path):
    plans = fixture(tmp_path)
    _, summary = plans_run(tmp_path, plans, "a", max_credits=1)
    assert summary["real_plans"]["max_level_credits"] == 7
    assert summary["real_plans"]["max_credits"] == 21                 # el peor caso sintético (7 x 3 créditos) lo exige
    _, summary = plans_run(tmp_path, plans, "b", max_credits=40)
    assert summary["real_plans"]["max_credits"] == 40                 # uno mayor se respeta


def test_plans_shared_demand_scales_groups(tmp_path):
    plans = fixture(tmp_path)
    out, _ = plans_run(tmp_path, plans, "a", students_n=6000, semester_counts={1: 6000})
    scenario = load_scenario(out)
    per_course = Counter(s["course"] for s in scenario["sections"])
    students = [c for st in json.loads((out / "students.json").read_text()) if st["student_id"].startswith("est")
                for c in st["eligible_courses"]]
    total = Counter(students)
    biggest = max(total, key=total.get)
    assert per_course[biggest] >= min(gen.MAX_REAL_GROUPS, round(total[biggest] / 38)) - 2   # crece con la demanda
    assert max(per_course.values()) > 6


def test_plans_programs_and_semesters_options(tmp_path):
    plans = fixture(tmp_path)
    cat = gen.real_catalog(plans, 2, 1)
    assert cat["program_slugs"] == ["a", "b"] and cat["semesters"] == 1
    assert all(level == 1 for _, level in cat["plan"])
    out, summary = plans_run(tmp_path, plans, "a", programs=2, semesters=1, semester_counts={1: 50})
    assert summary["programs"] == 2 and summary["students_per_semester"] == {1: 50}


@pytest.mark.parametrize("kwargs", [
    dict(programs=4),                       # solo hay 3 distintos y validados
    dict(semesters=3),                      # ningún programa tiene 3 niveles
    dict(semester_counts={3: 10}),
])
def test_plans_invalid_combinations_are_rejected(tmp_path, kwargs):
    with pytest.raises(ValueError):
        plans_run(tmp_path, fixture(tmp_path), "a", **kwargs)


def test_plans_students_only_in_levels_that_exist(tmp_path):
    plans = fixture(tmp_path)
    out, summary = plans_run(tmp_path, plans, "a", semester_counts={1: 40, 2: 40})
    assert summary["students_per_semester"] == {1: 40, 2: 40}


def test_plans_cli(tmp_path):
    plans = fixture(tmp_path)
    run = lambda *args: subprocess.run([sys.executable, gen.__file__, "--profile", "itm", "--out-dir", str(tmp_path / "o"),
                                        *args], capture_output=True, text=True)
    ok = run("--plans", str(plans), "100")
    assert ok.returncode == 0 and "3 programas" in ok.stdout
    bad = run("--plans", str(plans), "--programs", "9", "100")
    assert bad.returncode == 2 and "solo hay 3" in bad.stderr
    uniform = subprocess.run([sys.executable, gen.__file__, "--plans", str(plans), "--out-dir", str(tmp_path / "u")],
                             capture_output=True, text=True)
    assert uniform.returncode == 2 and "--profile itm" in uniform.stderr


def test_plans_default_flags_do_not_change_the_default_output(tmp_path):
    """Sin --plans el CLI (con los nuevos valores por defecto None) genera lo mismo que antes."""
    subprocess.run([sys.executable, gen.__file__, "--profile", "itm", "--out-dir", str(tmp_path)], check=True,
                   capture_output=True)
    assert {name: sha(tmp_path / name) for name in FILES} == DEFAULT_SHA256


def test_real_itm_plans(tmp_path):
    info = gen.plans_info(REAL_PLANS)
    assert info["validated"] == 36 and info["total"] == 37 and info["duplicates_skipped"] == 5
    out, summary = plans_run(tmp_path, REAL_PLANS, "a", students_n=3000)
    again, _ = plans_run(tmp_path, REAL_PLANS, "b", students_n=3000)
    assert [sha(out / n) for n in FILES] == [sha(again / n) for n in FILES]
    assert summary["programs"] == info["programs_available"] == 31
    assert summary["over_credit_cap"] == 0
    assert summary["real_plans"]["shared_courses"] > 100 and summary["real_plans"]["credit_conflicts"] > 0
    scenario = load_scenario(out)
    assert set(scenario) == {"catalog_seq", "max_credits", "courses", "students", "sections"}
    ids = [c["id"] for c in scenario["courses"]]
    assert len(ids) == len(set(ids)) and all(re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", i) for i in ids)
    known = {c["id"]: c["credits"] for c in scenario["courses"]}
    for st in json.loads((out / "students.json").read_text()):
        assert set(st["eligible_courses"]) <= set(known)
        assert sum(known[c] for c in st["eligible_courses"]) <= scenario["max_credits"]


# ---------------------------------------------------------------------------------------------
# --jornada-sede: el escenario realista (grupos con jornada y sede, estudiantes que filtran)
# ---------------------------------------------------------------------------------------------

REAL_FILES = FILES + ["worst-hot.json"]


def realistic(tmp_path, name="a", students_n=3000, **extra):
    return plans_run(tmp_path, REAL_PLANS, name, students_n=students_n, jornada_sede=True, **extra)


def test_jornada_sede_is_deterministic_and_plain_plans_output_is_untouched(tmp_path):
    a, summary = realistic(tmp_path, "a")
    b, _ = realistic(tmp_path, "b")
    assert [sha(a / n) for n in REAL_FILES] == [sha(b / n) for n in REAL_FILES]
    plain, plain_summary = plans_run(tmp_path, REAL_PLANS, "plain", students_n=3000)
    assert "jornada_sede" not in plain_summary and "jornada_sede" in summary
    assert not any("shift" in s or "campus" in s for s in load_scenario(plain)["sections"])
    assert sha(plain / "scenario.json") != sha(a / "scenario.json")


def test_jornada_sede_sections_are_valid_and_inside_their_shift(tmp_path):
    out, _ = realistic(tmp_path)
    sections = [s for s in load_scenario(out)["sections"] if not s["course"].startswith("W")]
    assert sections
    for s in sections:
        for text in (s["shift"], s["campus"]):
            assert 0 < len(text) <= 64 and not any(ord(ch) < 32 or ord(ch) == 127 for ch in text)
        assert s["shift"] in gen.JORNADAS and s["campus"] in gen.SEDES
        lo, hi = gen.JORNADAS[s["shift"]]
        for slot in s["slots"]:
            assert lo <= gen.hhmm_minutes(slot["start"]) and gen.hhmm_minutes(slot["end"]) <= hi
    assert {s["shift"] for s in sections} == set(gen.JORNADAS)       # hay grupos de las tres jornadas


def test_jornada_sede_requests_have_options_and_respect_mutual_exclusion(tmp_path):
    out, summary = realistic(tmp_path)
    scenario = load_scenario(out)
    by_course = {}
    for s in scenario["sections"]:
        by_course.setdefault(s["course"], []).append(s)
    index = gen.FilterIndex(by_course)
    kinds = Counter()
    for name in ("students.json", "alternatives.json"):
        for body in json.loads((out / name).read_text()):
            assert not (body.get("shifts") and body.get("allowed"))   # excluyentes (ADR 0013)
            f = gen.filters_of(body)
            kinds["shifts" if f.get("shifts") else "allowed" if f.get("allowed") else "none"] += 1
            if f and not body["student_id"].startswith("wc-"):
                assert index.covers(body["eligible_courses"], f), body
                if "selection" in body:   # las elegidas cumplen los filtros (o están inscritas)
                    for course, group in body["selection"].items():
                        section = next(s for s in by_course[course] if s["id"] == group)
                        assert gen.section_matches(section, f) or group in body["enrolled"]
    assert kinds["shifts"] > kinds["allowed"] > 0 and kinds["none"] > 0
    js = summary["jornada_sede"]
    assert js["requests_without_options"] == 0
    assert js["candidates"]["mean"] < js["candidates"]["mean_unfiltered"]
    assert sum(js["groups"].values()) == sum(1 for s in scenario["sections"] if "shift" in s)
    assert abs(sum(js["requests"].values()) - 1) < 1e-9


def test_jornada_sede_no_options_share_leaves_requests_without_options(tmp_path):
    _, summary = realistic(tmp_path, no_options_share=0.5, shift_filter_share=0.9, allowed_filter_share=0.0)
    assert summary["jornada_sede"]["requests_without_options"] > 0


def test_jornada_sede_options_are_validated(tmp_path):
    with pytest.raises(ValueError):
        gen.itm(100, **SMALL, programs=3, semesters=3, out=tmp_path, jornada_sede=True)   # sin plans
    for bad in (dict(shift_filter_share=0.8, allowed_filter_share=0.4), dict(no_options_share=2),
                dict(shift_mix="madrugada:1"), dict(campus_mix="Fraternidad:-1")):
        with pytest.raises(ValueError):
            realistic(tmp_path, **bad)
    assert gen.parse_mix("mañana:45,tarde:25,noche:30", list(gen.JORNADAS), "x")["mañana"] == pytest.approx(0.45)


def test_jornada_sede_cli(tmp_path):
    run = lambda *args: subprocess.run([sys.executable, gen.__file__, "--profile", "itm", "--out-dir", str(tmp_path / "o"),
                                        *args], capture_output=True, text=True)
    ok = run("--plans", str(REAL_PLANS), "--jornada-sede", "--shift-mix", "mañana:1,tarde:1,noche:2", "300")
    assert ok.returncode == 0 and "candidatos por solicitud" in ok.stdout
    assert "shift" in (tmp_path / "o" / "scenario.json").read_text()
    assert run("--jornada-sede", "100").returncode == 2
