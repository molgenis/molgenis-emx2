import csv
import io
import zipfile
from pathlib import Path

import pytest

from omop.convert import convert

ROOT = Path(__file__).resolve().parents[3]
MODEL_FILE = ROOT / "data" / "_models" / "specific" / "omop_cdm.csv"
FIXTURE = Path(__file__).parent / "fixtures" / "source"


def read_rows(path):
    with open(path, newline="", encoding="utf-8-sig") as f:
        return list(csv.DictReader(f))


class Derived:
    def __init__(self, archive, report):
        self.report = report
        with zipfile.ZipFile(io.BytesIO(archive)) as zipped:
            self.names = zipped.namelist()
            self.files = {n[: -len(".csv")]: list(csv.DictReader(io.StringIO(zipped.read(n).decode("utf-8")))) for n in self.names}

    def table(self, name):
        return self.files.get(name, [])

    def columns(self, table):
        return [r for r in self.files["molgenis"] if r["tableName"] == table and r["columnName"]]

    def column(self, table, name):
        (found,) = [r for r in self.columns(table) if r["columnName"] == name]
        return found

    def count(self, kind, where, detail):
        return [n for k, w, d, n in self.report if (k, w, d) == (kind, where, detail)]


@pytest.fixture(scope="session")
def model():
    return read_rows(MODEL_FILE)


@pytest.fixture
def source():
    return {p.stem: read_rows(p) for p in FIXTURE.glob("*.csv")}


@pytest.fixture(scope="session")
def derived(model):
    tables = {p.stem: read_rows(p) for p in FIXTURE.glob("*.csv")}
    return Derived(*convert(model, tables))


URL = "http://emx2.test"
TOKEN = "t0ken"


@pytest.fixture(autouse=True)
def environment(monkeypatch, tmp_path):
    monkeypatch.setenv("MOLGENIS_URL", URL + "/")
    monkeypatch.setenv("MOLGENIS_TOKEN", TOKEN)
    monkeypatch.setenv("OUTPUT_FILE", str(tmp_path / "report.csv"))
    return tmp_path / "report.csv"
