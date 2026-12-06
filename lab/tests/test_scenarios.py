import json

import pytest

import scenarios


def small_config(**changes):
    values = dict(name="Mi prueba", programs=2, semesters=3, students_per_semester={1: 120, 2: 60, 3: 20},
                  capacities="20,25", full_share=0.2)
    values.update(changes)
    return scenarios.ScenarioConfig(**values)


def test_generate_saves_data_config_and_summary(tmp_path):
    info = scenarios.generate(small_config(), base=tmp_path)
    assert info.id.endswith("-mi-prueba")
    for name in ("scenario.json", "students.json", "alternatives.json", "worst.json", "drain.txt", "scenario.txt", "lab.json"):
        assert (tmp_path / info.id / name).exists(), name
    assert info.summary["students"] == 200
    assert info.summary["students_per_semester"] == {1: 120, 2: 60, 3: 20}


def test_load_and_list_round_trip_with_integer_keys(tmp_path):
    info = scenarios.generate(small_config(), base=tmp_path)
    again = scenarios.load(info.id, base=tmp_path)
    assert again.summary["students_per_semester"] == {1: 120, 2: 60, 3: 20}
    assert again.config["students_per_semester"] == {1: 120, 2: 60, 3: 20}
    assert [s.id for s in scenarios.list_scenarios(tmp_path)] == [info.id]
    assert scenarios.list_scenarios(tmp_path / "nada") == []


def test_ids_never_collide(tmp_path):
    ids = {scenarios.generate(small_config(), base=tmp_path).id for _ in range(2)}
    assert len(ids) == 2


def test_same_config_gives_same_data(tmp_path):
    a = scenarios.generate(small_config(name="a"), base=tmp_path)
    b = scenarios.generate(small_config(name="b"), base=tmp_path)
    assert (a.path / "students.json").read_bytes() == (b.path / "students.json").read_bytes()


@pytest.mark.parametrize("changes", [
    dict(programs=0), dict(semesters=99), dict(students_per_semester={}), dict(students_per_semester={9: 5}),
    dict(students_per_semester={1: -1}), dict(students_per_semester={1: 10**7}), dict(avoid_share=2),
    dict(capacities="a,b"), dict(max_credits=0)])
def test_validate_rejects(changes):
    assert scenarios.validate(small_config(**changes))


def test_generate_refuses_invalid(tmp_path):
    with pytest.raises(ValueError):
        scenarios.generate(small_config(programs=0), base=tmp_path)
    assert list(tmp_path.iterdir()) == []


def test_default_semester_counts_total_and_trend():
    counts = scenarios.default_semester_counts(9)
    assert sum(counts.values()) == scenarios.DEFAULT_STUDENTS
    assert counts[1] > counts[9]
    assert sum(scenarios.default_semester_counts(4, 1000).values()) == 1000


def test_real_plans_scenario_saves_source_in_summary(tmp_path):
    info = scenarios.generate(small_config(real_plans=True, programs=3, semesters=3), base=tmp_path)
    real = info.summary["real_plans"]
    assert real["source"] == "planes.json" and real["validated"] == 36 and real["total"] == 37
    assert info.config["real_plans"] is True
    assert scenarios.load(info.id, base=tmp_path).summary["real_plans"] == real
    assert info.summary["over_credit_cap"] == 0
    assert "materias reales del ITM" in (info.path / "scenario.txt").read_text()


def test_real_plans_validation_and_default_unchanged(tmp_path):
    assert scenarios.validate(small_config(real_plans=True, programs=50))          # más de los que hay
    assert scenarios.validate(small_config(real_plans=True, semesters=11))
    assert not scenarios.validate(small_config(real_plans=True))
    assert "real_plans" not in scenarios.generate(small_config(), base=tmp_path).summary


def test_jornada_sede_scenario_has_shift_campus_and_summary(tmp_path):
    info = scenarios.generate(small_config(real_plans=True, jornada_sede=True, programs=3, semesters=3), base=tmp_path)
    assert info.config["jornada_sede"] is True
    js = scenarios.load(info.id, base=tmp_path).summary["jornada_sede"]
    assert js["candidates"]["mean"] <= js["candidates"]["mean_unfiltered"] and js["filtered_requests"] > 0
    sections = json.loads((info.path / "scenario.json").read_text())["sections"]
    assert any(s.get("shift") and s.get("campus") for s in sections)
    assert "jornada y sede" in (info.path / "scenario.txt").read_text()
    plain = scenarios.generate(small_config(real_plans=True, programs=3, semesters=3), base=tmp_path)
    assert "jornada_sede" not in plain.summary


def test_jornada_sede_needs_real_plans():
    assert scenarios.validate(small_config(jornada_sede=True))
    assert not scenarios.validate(small_config(jornada_sede=True, real_plans=True))
