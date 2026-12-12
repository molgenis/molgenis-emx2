import io
import os
import zipfile
from pathlib import Path

from conftest import ROOT, Derived, read_rows
from omop.convert import convert

APPLICATIONS = ROOT / "data" / "_demodata" / "applications"
SOURCE = APPLICATIONS / "omop_synthea"
COMMITTED = APPLICATIONS / "omop_synthea_derived"
TARGET = "OMOP_DEMO"
FACTS = 21142
REGENERATE = f"regenerate {COMMITTED.name} with: OMOP_DEMO_REGENERATE=1 python -m pytest tools/omop/tests/test_demo.py"


def derive(model):
    tables = {p.stem: read_rows(p) for p in SOURCE.glob("*.csv")}
    return convert(model, tables, TARGET)


def test_the_committed_demo_equals_what_the_core_makes_of_synthea(model):
    archive, _ = derive(model)
    with zipfile.ZipFile(io.BytesIO(archive)) as zipped:
        generated = {n: zipped.read(n) for n in zipped.namelist()}
    if os.environ.get("OMOP_DEMO_REGENERATE"):
        COMMITTED.mkdir(exist_ok=True)
        for stale in COMMITTED.glob("*.csv"):
            stale.unlink()
        for name, content in generated.items():
            (COMMITTED / name).write_bytes(content)
    committed = {p.name: p.read_bytes() for p in COMMITTED.glob("*.csv")}
    assert sorted(committed) == sorted(generated), REGENERATE
    assert [n for n in generated if committed[n] != generated[n]] == [], REGENERATE


def test_visit_columns_and_multiselects_hold_at_least_19000_of_the_21142_synthea_facts(model):
    result = Derived(*derive(model))
    subtable = sum(len(result.table(t)) for t in ("measurement", "observation", "condition_occurrence", "drug_exposure", "procedure_occurrence", "device_exposure"))
    assert len(result.table("person")) == 28
    assert FACTS - subtable >= 19000
    assert len([r for r in result.files["molgenis"] if r["tableType"] == "ONTOLOGIES"]) == 99


def test_the_create_schema_dialog_lists_the_demo_that_the_profile_list_loads():
    dialog = (ROOT / "apps" / "central" / "src" / "components" / "SchemaCreateModal.vue").read_text()
    models = (ROOT / "backend" / "molgenis-emx2-datamodels" / "src" / "main" / "java" / "org" / "molgenis" / "emx2" / "datamodels" / "DataModels.java").read_text()
    assert f'"{TARGET}",' in dialog
    assert f"{TARGET}(" in models
