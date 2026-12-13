import csv
import io
import json
import zipfile
from types import SimpleNamespace
from urllib.parse import unquote

import pytest

from omop import job
from omop.convert import ConversionError

from conftest import TOKEN, URL


def csv_text(rows):
    names = list(dict.fromkeys(k for row in rows for k in row)) or ["x"]
    out = io.StringIO()
    writer = csv.DictWriter(out, fieldnames=names, lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    return out.getvalue()


class Server:
    def __init__(self, model, tables, fail=None, schemas=("derived",)):
        self.calls = []
        self.schemas = list(schemas)
        self.created = []
        self.model = model
        self.tables = tables
        self.fail = fail or {}

    def __call__(self, method, url, headers=None, files=None, json=None, timeout=None):
        self.calls.append(SimpleNamespace(method=method, url=url, headers=headers or {}, files=files, json=json))
        for part, status in self.fail.items():
            if part in f"{method} {url}":
                return SimpleNamespace(status_code=status, text="refused")
        if url.endswith("/api/graphql"):
            return self.graphql(json)
        if method == "POST":
            return SimpleNamespace(status_code=200, text="")
        rest = url.partition("/api/csv")[2].removeprefix("/")
        rows = self.tables.get(unquote(rest), []) if rest else self.model
        return SimpleNamespace(status_code=200, text=csv_text(rows))

    def graphql(self, request):
        if "createSchema" in request["query"]:
            self.created.append(request["variables"])
            self.schemas.append(request["variables"]["name"])
            return SimpleNamespace(status_code=200, text=json.dumps({"data": {"createSchema": {"status": "SUCCESS", "taskId": None}}}))
        return SimpleNamespace(status_code=200, text=json.dumps({"data": {"_schemas": [{"name": n} for n in self.schemas]}}))

    def posts(self):
        return [c for c in self.calls if c.method == "POST" and c.url.endswith("/api/zip")]

    def uploaded(self):
        (post,) = self.posts()
        with zipfile.ZipFile(io.BytesIO(post.files["file"][1])) as archive:
            return {n: archive.read(n).decode("utf-8") for n in archive.namelist()}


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


def test_a_run_reads_the_source_posts_one_zip_to_the_target_and_writes_the_report(model, source, environment):
    server = Server(model, source)
    job.run(source="omop", target="derived", send=server)
    assert [p.url for p in server.posts()] == [f"{URL}/derived/api/zip"]
    assert {c.url for c in server.calls if c.method == "GET"} >= {f"{URL}/omop/api/csv", f"{URL}/omop/api/csv/person", f"{URL}/omop/api/csv/concept"}
    assert not [c for c in server.calls if c.url.endswith("/api/csv/vocabulary")]
    assert {c.headers.get("x-molgenis-token") for c in server.calls} == {TOKEN}
    assert {"molgenis.csv", "person.csv", "visit_occurrence.csv", "molgenis_settings.csv"} <= set(server.uploaded())
    report = list(csv.reader(io.StringIO(environment.read_text(encoding="utf-8"))))
    assert ["kept", "measurement", "subtable", "15"] in report


@pytest.mark.parametrize("refused, status, uploads", [("GET http://emx2.test/omop/api/csv/person", 401, 0), ("POST http://emx2.test/derived/api/zip", 403, 1)])
def test_an_http_error_on_a_read_or_on_the_upload_raises(model, source, refused, status, uploads):
    server = Server(model, source, fail={refused: status})
    with pytest.raises(ConversionError, match=str(status)):
        job.run(source="omop", target="derived", send=server)
    assert len(server.posts()) == uploads


def test_a_missing_environment_variable_is_named(monkeypatch, model, source):
    monkeypatch.delenv("MOLGENIS_URL")
    with pytest.raises(ConversionError, match="MOLGENIS_URL"):
        job.run(source="omop", target="derived", send=Server(model, source))


def test_a_missing_target_is_created_empty_before_the_upload_and_an_existing_one_is_not(model, source):
    server = Server(model, source, schemas=())
    job.run(source="omop", target="derived", send=server)
    assert server.created == [{"name": "derived", "template": None}]
    assert [c.url for c in server.calls if c.method == "POST"][-1] == f"{URL}/derived/api/zip"
    existing = Server(model, source)
    job.run(source="omop", target="derived", send=existing)
    assert existing.created == []


def test_a_refusal_happens_before_the_target_is_created(model, source):
    source["cdm_source"] = [{"cdm_version": "5.3"}]
    server = Server(model, source, schemas=())
    with pytest.raises(ConversionError):
        job.run(source="omop", target="derived", send=server)
    assert server.created == [] and server.posts() == []


@pytest.mark.parametrize("argv", [["--source", "omop", "--target", "derived"], ["--source omop --target derived"], ["--target=derived", "--source=omop"]])
def test_the_script_parameters_name_the_source_and_the_target_whether_the_server_passes_one_argument_or_many(model, source, argv):
    server = Server(model, source)
    job.main(argv, send=server)
    assert [p.url for p in server.posts()] == [f"{URL}/derived/api/zip"]


def test_a_missing_script_parameter_stops_the_run(model, source):
    with pytest.raises(SystemExit):
        job.main(["--source", "omop"], send=Server(model, source))


def lines_of(capsys):
    return capsys.readouterr().out.splitlines()


def test_the_log_names_the_parameters_then_each_step_in_order_and_ends_with_done(model, source, capsys):
    job.main(["--source", "omop", "--target", "derived"], send=Server(model, source))
    lines = lines_of(capsys)
    steps = ["source: omop", "target: derived", "reading omop", "read: person 4, ", "converting", "converted: ", "target derived exists, skipping creation", "uploading ", "done"]
    positions = [next(i for i, line in enumerate(lines) if line.startswith(step)) for step in steps]
    assert positions == sorted(positions)
    assert "measurement 29" in lines[positions[3]]


def test_the_log_says_when_it_creates_the_target(model, source, capsys):
    job.main(["--source", "omop", "--target", "derived"], send=Server(model, source, schemas=()))
    assert "creating target derived" in lines_of(capsys)


def test_a_source_without_persons_is_refused_before_anything_is_created_or_uploaded(model, source, capsys):
    source["person"] = []
    server = Server(model, source, schemas=())
    with pytest.raises(SystemExit) as stop:
        job.main(["--source", "my omop", "--target", "derived"], send=server)
    assert stop.value.code == "my omop holds no person rows, so there is nothing to convert"
    assert server.created == [] and server.posts() == []
    assert "done" not in lines_of(capsys)


def test_a_refusal_ends_the_script_with_a_message_and_a_non_zero_status(model, source):
    source["cdm_source"] = []
    with pytest.raises(SystemExit) as stop:
        job.main(["--source", "omop", "--target", "derived"], send=Server(model, source))
    assert isinstance(stop.value.code, str) and "exactly one row" in stop.value.code
