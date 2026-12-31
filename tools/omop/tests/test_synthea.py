from conftest import ROOT, Derived, read_rows
from omop.convert import convert

SOURCE = ROOT / "data" / "_demodata" / "applications" / "omop_synthea"
FACTS = 21142


def test_visit_columns_and_multiselects_hold_at_least_19000_of_the_21142_synthea_facts(model):
    result = Derived(*convert(model, {p.stem: read_rows(p) for p in SOURCE.glob("*.csv")}))
    subtable = sum(len(result.table(t)) for t in ("measurement", "observation", "condition_occurrence", "drug_exposure", "procedure_occurrence", "device_exposure"))
    assert len(result.table("person")) == 28
    assert FACTS - subtable >= 19000
    assert len([r for r in result.files["molgenis"] if r["tableType"] == "ONTOLOGIES"]) == 99
