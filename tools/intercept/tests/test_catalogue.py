from pathlib import Path

import pytest

from intercept.catalogue import build_catalogue
from intercept.model import build_model
from test_model import load_fixture

HAND = Path(__file__).resolve().parents[1] / "src" / "intercept" / "catalogue_rows"


@pytest.fixture
def staging():
    return load_fixture()


@pytest.fixture
def catalogue(staging):
    return build_catalogue(staging, build_model(staging))


def test_each_questionnaire_gets_its_own_collection_event(staging, catalogue):
    codes = sorted(q["code"] for q in staging["questionnaire"])
    assert sorted(e["name"] for e in catalogue["Collection events"]) == codes


def test_a_collection_event_is_described_by_the_english_questionnaire_title(staging):
    code = staging["questionnaire"][0]["code"]
    staging["questionnaire_translation"].append(
        {"entity_type": "questionnaire", "entity_code": code, "field": "title", "language": "en", "text": "First visit"}
    )
    events = build_catalogue(staging, build_model(staging))["Collection events"]
    assert [e["description"] for e in events if e["name"] == code] == ["First visit"]


def test_every_variable_has_a_collection_event(catalogue):
    event_names = {(e["resource"], e["name"]) for e in catalogue["Collection events"]}
    assert catalogue["Variables"]
    for v in catalogue["Variables"]:
        assert v["collection event"], v["table"] + "." + v["name"]
        for event in v["collection event"].split(","):
            assert (v["resource"], event) in event_names


def test_one_variable_per_question_and_one_table_per_questionnaire(staging, catalogue):
    codes = sorted(q["code"] for q in staging["questionnaire"])
    assert sorted(t["name"] for t in catalogue["Tables"]) == codes
    for code in codes:
        names = [v["name"] for v in catalogue["Variables"] if v["table"] == code]
        expected = [q["code"][len(code) + 1 :] for q in staging["questionnaire_question"] if q["code"].startswith(code + "_")]
        assert names and sorted(names) == sorted(expected)
    assert {v["resource"] for v in catalogue["Variables"]} == {t["resource"] for t in catalogue["Tables"]}


def test_variable_values_follow_the_option_order(staging, catalogue):
    model = build_model(staging)
    choice = [r for r in model.rows if r["columnType"] in ("ontology", "ontology_array") and r["tableName"].startswith("Q_")]
    assert choice
    for r in choice:
        values = [v for v in catalogue["Variable values"] if (v["table"], v["variable"]) == (r["tableName"], r["columnName"])]
        terms = model.terms[r["refTable"]]
        assert [(v["value"], v["label"], v["order"]) for v in values] == [(t["code"], t["name"], str(t["order"])) for t in terms]
    assert {v["variable"] for v in catalogue["Variable values"]} <= {v["name"] for v in catalogue["Variables"]}


def test_hand_written_rows_are_included(catalogue):
    import csv

    with open(HAND / "Resources.csv", newline="", encoding="utf-8") as f:
        hand = list(csv.DictReader(f))
    assert hand and all(r in catalogue["Resources"] for r in hand)


def test_keys_are_unique(catalogue):
    keys = {
        "Resources": ("id",),
        "Collection events": ("resource", "name"),
        "Tables": ("resource", "name"),
        "Variables": ("resource", "table", "name"),
        "Variable values": ("resource", "table", "variable", "value"),
    }
    for table, key in keys.items():
        seen = [tuple(r[k] for k in key) for r in catalogue[table]]
        assert len(seen) == len(set(seen)), table
