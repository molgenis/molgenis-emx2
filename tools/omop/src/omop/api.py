from __future__ import annotations

import csv
import io
import json
import os
import sys
import time
import zipfile
from urllib.parse import quote

import requests

from omop.common import ConversionError

TOKEN_HEADER = "x-molgenis-token"
TIMEOUT_SECONDS = 3600
POLL_SECONDS = 1
FAILED = ("ERROR", "CANCELLED")
SCHEMAS = "{_schemas{name}}"
CREATE = "mutation($name:String,$template:String){createSchema(name:$name,template:$template,includeDemoData:false){status message taskId}}"


def environment(name):
    try:
        return os.environ[name]
    except KeyError:
        raise ConversionError(f"environment variable {name} is not set") from None


def say(message):
    print(message, flush=True)


def counts(rows_by_table, names):
    return ", ".join(f"{name} {len(rows_by_table.get(name, []))}" for name in names)


def describe_zip(archive):
    """Tables and rows in the zip, counted as csv records."""
    with zipfile.ZipFile(io.BytesIO(archive)) as zipped:
        names = [n for n in zipped.namelist() if n.endswith(".csv")]
        rows = sum(max(0, len(list(csv.reader(io.StringIO(zipped.read(n).decode("utf-8")))) ) - 1) for n in names)
    return len(names), rows


def refusing(function, *args, **kwargs):
    """Turn a refusal into a message and a non-zero exit, so the task ends in ERROR."""
    try:
        function(*args, **kwargs)
    except ConversionError as refusal:
        sys.exit(str(refusal))


class Api:
    """The server the script runs against, as the user whose token it got."""

    def __init__(self, send=requests.request):
        self.send = send
        self.url = environment("MOLGENIS_URL").rstrip("/")
        self.output = environment("OUTPUT_FILE")
        token = os.environ.get("MOLGENIS_TOKEN", "")
        self.headers = {TOKEN_HEADER: token} if token else {}

    def call(self, method, path, **kwargs):
        response = self.send(method, f"{self.url}/{path}", headers=self.headers, timeout=TIMEOUT_SECONDS, **kwargs)
        if response.status_code != 200:
            raise ConversionError(f"{method} {self.url}/{path}: {response.status_code} {response.text[:500]}")
        return response.text

    def rows(self, path):
        return list(csv.DictReader(io.StringIO(self.call("GET", path))))

    def read_source(self, source, tables_to_read):
        model = self.rows(f"{source}/api/csv")
        return model, {name: self.rows(f"{source}/api/csv/{quote(name)}") for name in tables_to_read(model)}

    def graphql(self, query, variables=None):
        answer = json.loads(self.call("POST", "api/graphql", json={"query": query, "variables": variables or {}}))
        if answer.get("errors"):
            raise ConversionError(f"graphql refused: {answer['errors'][0].get('message', answer['errors'])}")
        return answer["data"]

    def ensure_schema(self, name, template=None):
        """Create the schema when it does not exist, and wait for the template to load."""
        if name in {s["name"] for s in self.graphql(SCHEMAS)["_schemas"]}:
            say(f"target {name} exists, skipping creation")
            return
        say(f"creating target {name}" + (f" from {template}" if template else ""))
        created = self.graphql(CREATE, {"name": name, "template": template})["createSchema"]
        if created.get("taskId"):
            self.wait_for(created["taskId"])

    def wait_for(self, task_id):
        while True:
            task = json.loads(self.call("GET", f"api/tasks/{task_id}"))
            if task["status"] == "COMPLETED":
                return
            if task["status"] in FAILED:
                raise ConversionError(f"creating the target failed: {task.get('description', task['status'])}")
            time.sleep(POLL_SECONDS)

    def upload(self, target, archive):
        tables, rows = describe_zip(archive)
        say(f"uploading {tables} tables, {rows} rows, to {target}")
        self.call("POST", f"{target}/api/zip", files={"file": (f"{target}.zip", archive, "application/zip")})

    def write_report(self, report):
        with open(self.output, "w", encoding="utf-8", newline="") as f:
            csv.writer(f, lineterminator="\n").writerows(report)
