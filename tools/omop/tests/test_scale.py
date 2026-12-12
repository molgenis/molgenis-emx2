import csv
import importlib.util
from pathlib import Path

from conftest import ROOT, read_rows

SOURCE = ROOT / "data" / "_demodata" / "applications" / "omop_synthea"
EVENTS = ("measurement", "observation", "condition_occurrence", "drug_exposure", "procedure_occurrence", "device_exposure")
CONCEPT_COLUMN = {"measurement": "measurement_concept_id", "observation": "observation_concept_id", "condition_occurrence": "condition_concept_id", "drug_exposure": "drug_concept_id", "procedure_occurrence": "procedure_concept_id", "device_exposure": "device_concept_id"}

spec = importlib.util.spec_from_file_location("scale_synthea", Path(__file__).parents[1] / "scale" / "scale_synthea.py")
scale_synthea = importlib.util.module_from_spec(spec)
spec.loader.exec_module(scale_synthea)


def table(directory, name):
    return read_rows(directory / f"{name}.csv")


def concepts(directory):
    return {r[CONCEPT_COLUMN[t]] for t in EVENTS for r in table(directory, t)}


def test_scaling_reaches_the_target_keeps_the_concepts_and_keeps_every_key_unique_and_resolving(tmp_path):
    result = scale_synthea.scale(SOURCE, tmp_path, 100000)
    facts = {t: table(tmp_path, t) for t in EVENTS}
    assert sum(len(rows) for rows in facts.values()) == result.facts >= 100000
    assert result.facts < 100000 + 21142
    assert concepts(tmp_path) == concepts(SOURCE)
    assert result.concepts == len(concepts(SOURCE))
    for name in EVENTS + ("person", "visit_occurrence", "visit_detail"):
        ids = [r[f"{name}_id"] for r in table(tmp_path, name)]
        assert len(ids) == len(set(ids)), name
    persons = {r["person_id"] for r in table(tmp_path, "person")}
    visits = {r["visit_occurrence_id"]: r["person_id"] for r in table(tmp_path, "visit_occurrence")}
    details = {r["visit_detail_id"]: r["visit_occurrence_id"] for r in table(tmp_path, "visit_detail")}
    for name, rows in facts.items():
        for r in rows:
            assert r["person_id"] in persons
            assert not r["visit_occurrence_id"] or visits[r["visit_occurrence_id"]] == r["person_id"]
            if r["visit_detail_id"]:
                assert details[r["visit_detail_id"]] == r["visit_occurrence_id"]
    for r in table(tmp_path, "visit_occurrence"):
        assert not r["preceding_visit_occurrence_id"] or visits[r["preceding_visit_occurrence_id"]] == r["person_id"]


def test_the_vocabulary_and_the_other_tables_are_copied_unchanged(tmp_path):
    scale_synthea.scale(SOURCE, tmp_path, 30000)
    for name in ("concept", "concept_relationship", "cdm_source", "provider"):
        assert (tmp_path / f"{name}.csv").read_bytes() == (SOURCE / f"{name}.csv").read_bytes()
