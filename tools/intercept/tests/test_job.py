import csv
import io
import json
import zipfile
from pathlib import Path
from types import SimpleNamespace
from urllib.parse import unquote

import pytest

from intercept import job
from intercept.data import build_data as real_build_data
from intercept.model import ConversionError

DEMO = Path(__file__).resolve().parents[3] / "data" / "_demodata" / "applications" / "intercept_staging"
URL = "http://emx2.test"
TOKEN = "t0ken"
CATALOGUE_FILES = {
    "Collections.csv", "Networks.csv", "Subpopulations.csv", "Collection events.csv", "Tables.csv", "Variables.csv", "Variable values.csv"
}


to_json = json.dumps


class Server:
    def __init__(self, target_model=None, target_tables=None, fail=None, schemas=("intercept", "other"), may_create=True):
        self.calls = []
        self.schemas = list(schemas)
        self.may_create = may_create
        self.target_model = target_model or "tableName\n"
        self.target_tables = target_tables or {}
        self.fail = fail or {}

    def __call__(self, method, url, headers=None, files=None, json=None, timeout=None):
        self.calls.append(SimpleNamespace(method=method, url=url, headers=headers or {}, files=files, json=json))
        for part, status in self.fail.items():
            if part in f"{method} {url}":
                return SimpleNamespace(status_code=status, text="refused")
        if url == f"{URL}/api/graphql":
            return self.graphql(json)
        schema, _, rest = url.removeprefix(URL + "/").partition("/api/")
        if method == "POST":
            return SimpleNamespace(status_code=200, text="")
        if schema == "intercept_staging":
            return SimpleNamespace(status_code=200, text=(DEMO / f"{unquote(rest.removeprefix('csv/'))}.csv").read_text())
        if rest == "csv":
            return SimpleNamespace(status_code=200, text=self.target_model)
        return SimpleNamespace(status_code=200, text=self.target_tables[unquote(rest.removeprefix("csv/"))])

    def graphql(self, request):
        if "createSchema" not in request["query"]:
            return SimpleNamespace(status_code=200, text=to_json({"data": {"_schemas": [{"name": n} for n in self.schemas]}}))
        if not self.may_create:
            return SimpleNamespace(status_code=200, text=to_json({"errors": [{"message": "FieldUndefined: createSchema"}]}))
        self.schemas.append(request["variables"]["name"])
        return SimpleNamespace(status_code=200, text=to_json({"data": {"createSchema": {"message": "created"}}}))

    def posts(self):
        return [c for c in self.calls if c.method == "POST" and not c.url.endswith("/api/graphql")]

    def uploaded(self):
        (post,) = self.posts()
        name, content = post.files["file"][:2]
        assert name.endswith(".zip")
        with zipfile.ZipFile(io.BytesIO(content)) as archive:
            return {n: archive.read(n).decode("utf-8") for n in archive.namelist()}


@pytest.fixture(autouse=True)
def environment(monkeypatch, tmp_path):
    monkeypatch.setenv("MOLGENIS_URL", URL)
    monkeypatch.setenv("MOLGENIS_TOKEN", TOKEN)
    monkeypatch.setenv("OUTPUT_FILE", str(tmp_path / "report.csv"))
    return tmp_path / "report.csv"


def report_rows(path):
    with open(path, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def run_target(server, **kwargs):
    job.run(source="intercept_staging", target="intercept", send=server, **kwargs)


def test_the_target_run_posts_one_zip_of_the_model_and_one_csv_per_table(environment):
    server = Server()
    run_target(server)
    assert [p.url for p in server.posts()] == [f"{URL}/intercept/api/zip"]
    names = set(server.uploaded())
    assert names >= {"molgenis.csv", "Participants.csv", "Samples.csv", "Relatives.csv", "Roles.csv", "Clinical centers.csv"}
    assert {"Q_DEMO_PROBAND.csv", "Q_DEMO_RELATIVE.csv"} <= names
    assert not names & CATALOGUE_FILES
    assert {c.headers.get("x-molgenis-token") for c in server.calls} == {TOKEN}
    assert not [c for c in server.calls if "tenant" in c.url or "questionnaire_roles" in c.url]
    assert report_rows(environment)[0].keys() == {"kind": 0, "table": 0, "key": 0, "reason": 0, "rows": 0}.keys()


def test_the_catalogue_run_posts_only_catalogue_tables_to_the_catalogue_schema():
    server = Server()
    job.run(source="intercept_staging", catalogue="catalogue", send=server)
    assert [p.url for p in server.posts()] == [f"{URL}/catalogue/api/zip"]
    assert set(server.uploaded()) == CATALOGUE_FILES
    assert not [c for c in server.calls if "/intercept/" in c.url]


def test_a_run_without_a_token_sends_none(monkeypatch):
    monkeypatch.delenv("MOLGENIS_TOKEN")
    server = Server()
    run_target(server)
    assert all("x-molgenis-token" not in c.headers for c in server.calls)


def lose_an_answer(staging, model):
    data = real_build_data(staging, model)
    row = next(r for r in data.rows["Q_DEMO_PROBAND"] if r["GARDEN_TYPE"])
    row["GARDEN_TYPE"] = ""
    return data


def test_a_lost_answer_stops_the_run_before_the_upload(monkeypatch):
    monkeypatch.setattr(job, "build_data", lose_an_answer)
    server = Server()
    with pytest.raises(ConversionError, match="lost"):
        run_target(server)
    assert server.posts() == []


@pytest.mark.parametrize(
    "refused, status, uploads",
    [
        ("GET http://emx2.test/intercept_staging/api/csv/users", 401, 0),
        ("GET http://emx2.test/intercept/api/csv", 403, 0),
        ("POST http://emx2.test/intercept/api/zip", 401, 1),
    ],
)
def test_an_http_error_on_a_read_or_on_the_upload_raises(refused, status, uploads):
    server = Server(fail={refused: status})
    with pytest.raises(ConversionError, match=str(status)):
        run_target(server)
    assert len(server.posts()) == uploads


def test_a_target_row_that_left_staging_is_listed_and_does_not_fail(environment):
    server = Server(
        target_model="tableName\nParticipants\n",
        target_tables={"Participants": "username\nGONE\nXB_P_S001\n"},
    )
    run_target(server)
    extra = [r for r in report_rows(environment) if r["kind"] == "extra"]
    assert [(r["table"], r["key"]) for r in extra] == [("Participants", "GONE")]
    assert len(server.posts()) == 1


def test_the_catalogue_report_lists_only_rows_of_the_intercept_resources(environment):
    server = Server(
        target_model="tableName\nCollections\nTables\n",
        target_tables={
            "Collections": "id\nINTERCEPT registry\nOTHER cohort\n",
            "Tables": "resource,name\nINTERCEPT registry,Q_GONE\nOTHER cohort,Q_THEIRS\n",
        },
    )
    job.run(source="intercept_staging", catalogue="catalogue", send=server)
    extra = [r for r in report_rows(environment) if r["kind"] == "extra"]
    assert [(r["table"], r["key"]) for r in extra] == [("Tables", "INTERCEPT registry/Q_GONE")]


@pytest.mark.parametrize("schemas", [{}, {"target": "a", "catalogue": "b"}])
def test_a_run_names_exactly_one_of_target_and_catalogue(schemas):
    server = Server()
    with pytest.raises(ConversionError, match="exactly one"):
        job.run(source="intercept_staging", send=server, **schemas)
    assert server.calls == []


@pytest.mark.parametrize("name", ["MOLGENIS_URL", "OUTPUT_FILE"])
def test_a_missing_environment_variable_is_named(monkeypatch, name):
    monkeypatch.delenv(name)
    with pytest.raises(ConversionError, match=name):
        run_target(Server())


def test_main_takes_the_parameter_field_as_one_argument_or_as_separate_arguments():
    server = Server()
    job.main(["--source intercept_staging --target intercept"], send=server)
    job.main(["--target", "other"], send=server)
    assert [p.url for p in server.posts()] == [f"{URL}/intercept/api/zip", f"{URL}/other/api/zip"]


def test_main_without_parameters_names_what_is_missing_and_calls_nothing():
    server = Server()
    with pytest.raises(ConversionError, match="exactly one"):
        job.main([""], send=server)
    assert server.calls == []


def test_main_help_lists_every_parameter_and_uploads_nothing(capsys):
    server = Server()
    with pytest.raises(SystemExit) as stop:
        job.main(["--help"], send=server)
    assert stop.value.code == 0
    usage = capsys.readouterr().out
    assert all(name in usage for name in ("--source", "--target", "--catalogue"))
    assert server.posts() == []


def test_a_missing_target_is_created_before_the_upload():
    server = Server(schemas=())
    run_target(server)
    assert server.schemas == ["intercept"]
    assert [p.url for p in server.posts()] == [f"{URL}/intercept/api/zip"]


def test_a_missing_target_that_the_user_may_not_create_stops_the_run_before_the_upload():
    server = Server(schemas=(), may_create=False)
    with pytest.raises(ConversionError, match="may not create it"):
        run_target(server)
    assert server.posts() == []


def test_a_lost_answer_creates_no_target(monkeypatch):
    monkeypatch.setattr(job, "build_data", lose_an_answer)
    server = Server(schemas=())
    with pytest.raises(ConversionError):
        run_target(server)
    assert server.schemas == []


def test_the_log_ends_with_the_row_count_of_each_uploaded_table(environment, capsys):
    run_target(Server())
    log = capsys.readouterr().out
    counts = [r for r in report_rows(environment) if r["kind"] == "count"]
    assert counts
    for r in counts:
        assert f"  {r['table']}: {r['rows']} rows" in log
    assert "uploaded to intercept:" in log


def test_main_ignores_a_comment_after_the_parameters():
    server = Server()
    job.main(["--source intercept_staging --target other  # a note for the runner"], send=server)
    assert [p.url for p in server.posts()] == [f"{URL}/other/api/zip"]
