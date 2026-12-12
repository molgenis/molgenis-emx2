import csv
import io
import zipfile
from types import SimpleNamespace
from urllib.parse import unquote

import pytest

from omop import job
from omop.convert import ConversionError

URL = "http://emx2.test"
TOKEN = "t0ken"


def csv_text(rows):
    names = list(dict.fromkeys(k for row in rows for k in row)) or ["x"]
    out = io.StringIO()
    writer = csv.DictWriter(out, fieldnames=names, lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    return out.getvalue()


class Server:
    def __init__(self, model, tables, fail=None):
        self.calls = []
        self.model = model
        self.tables = tables
        self.fail = fail or {}

    def __call__(self, method, url, headers=None, files=None, timeout=None):
        self.calls.append(SimpleNamespace(method=method, url=url, headers=headers or {}, files=files))
        for part, status in self.fail.items():
            if part in f"{method} {url}":
                return SimpleNamespace(status_code=status, text="refused")
        if method == "POST":
            return SimpleNamespace(status_code=200, text="")
        rest = url.partition("/api/csv")[2].removeprefix("/")
        rows = self.tables.get(unquote(rest), []) if rest else self.model
        return SimpleNamespace(status_code=200, text=csv_text(rows))

    def posts(self):
        return [c for c in self.calls if c.method == "POST"]

    def uploaded(self):
        (post,) = self.posts()
        with zipfile.ZipFile(io.BytesIO(post.files["file"][1])) as archive:
            return {n: archive.read(n).decode("utf-8") for n in archive.namelist()}


@pytest.fixture(autouse=True)
def environment(monkeypatch, tmp_path):
    monkeypatch.setenv("MOLGENIS_URL", URL + "/")
    monkeypatch.setenv("MOLGENIS_TOKEN", TOKEN)
    monkeypatch.setenv("OUTPUT_FILE", str(tmp_path / "report.csv"))
    return tmp_path / "report.csv"


@pytest.mark.parametrize(
    "cdm_source, message",
    [
        ([{"cdm_version": "5.3"}], "5.3"),
        ([{"cdm_version": "v5.3.1"}], "v5.3.1"),
        ([], "exactly one row, found 0"),
        ([{"cdm_version": "v5.4"}, {"cdm_version": "v5.4"}], "exactly one row, found 2"),
    ],
)
def test_a_dataset_that_is_not_cdm_v5_4_is_refused_before_the_post(model, source, cdm_source, message):
    source["cdm_source"] = cdm_source
    server = Server(model, source)
    with pytest.raises(ConversionError, match=message):
        job.run(source="omop", target="derived", send=server)
    assert server.posts() == []
