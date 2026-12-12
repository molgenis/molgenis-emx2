from collections import Counter

import pytest
from conftest import Derived
from omop.convert import ConversionError, convert
from omop import job
from test_job import Server

EVENT_TABLES = ("measurement", "observation", "condition_occurrence", "drug_exposure", "procedure_occurrence", "device_exposure")


def test_every_fact_is_kept_in_a_column_a_multiselect_or_the_subtable(derived, source):
    totals = Counter()
    for kind, table, how, n in derived.report:
        if kind == "kept":
            totals[table] += n
    assert {t: totals[t] for t in EVENT_TABLES} == {t: len(source[t]) for t in EVENT_TABLES}
    assert derived.count("kept", "measurement", "subtable") == [len(derived.table("measurement"))]
    assert derived.count("kept", "measurement", "column") == [13]
    assert derived.count("kept", "measurement", "multiselect") == [1]


def test_a_fitting_fact_drops_what_its_column_does_not_hold_and_the_run_counts_it(derived):
    dropped = {(table, field): n for kind, table, field, n in derived.report if kind == "dropped"}
    assert dropped == {
        ("measurement", "provider_id"): 1,
        ("measurement", "range_low"): 1,
        ("measurement", "range_high"): 1,
        ("measurement", "measurement_source_value"): 1,
        ("measurement", "measurement_source_concept_id"): 1,
        ("measurement", "measurement_datetime"): 1,
        ("observation", "value_as_string"): 1,
        ("condition_occurrence", "condition_end_date"): 1,
        ("condition_occurrence", "stop_reason"): 1,
        ("drug_exposure", "drug_exposure_end_date"): 3,
        ("drug_exposure", "quantity"): 1,
        ("drug_exposure", "days_supply"): 1,
    }


def test_a_foreign_key_that_names_no_row_is_nulled_in_a_nullable_column_and_counted(model, source):
    source["person"][1]["provider_id"] = "99"
    source["person"][2]["gender_source_concept_id"] = "999"
    source["measurement"][3]["visit_occurrence_id"] = "999"
    result = Derived(*convert(model, source, "T"))
    assert {r["person_id"]: r["provider_id"] for r in result.table("person")} == {"1": "1", "2": "", "3": "", "4": ""}
    assert {r["person_id"]: r["gender_source_concept_id"] for r in result.table("person")}["3"] == ""
    assert {r["measurement_id"]: r["visit_occurrence_id"] for r in result.table("measurement")}["4"] == ""
    assert result.count("nulled", "person", "provider_id") == [1]
    assert result.count("nulled", "person", "gender_source_concept_id") == [1]
    assert result.count("nulled", "measurement", "visit_occurrence_id") == [1]
    assert result.count("unfit", "measurement.3004249", "no visit") == [1]


def test_a_foreign_key_that_names_no_row_in_a_required_column_refuses_the_run_before_the_post(model, source, monkeypatch, tmp_path):
    monkeypatch.setenv("MOLGENIS_URL", "http://emx2.test")
    monkeypatch.setenv("OUTPUT_FILE", str(tmp_path / "report.csv"))
    source["visit_occurrence"][0]["person_id"] = "99"
    server = Server(model, source)
    with pytest.raises(ConversionError, match=r"visit_occurrence\.person_id.*99"):
        job.run(source="omop", target="derived", send=server)
    assert server.posts() == []
