from __future__ import annotations

import csv
import io
import os
from urllib.parse import quote

import requests

from omop.convert import ConversionError, convert, tables_to_read

TOKEN_HEADER = "x-molgenis-token"
TIMEOUT_SECONDS = 3600


def environment(name):
    try:
        return os.environ[name]
    except KeyError:
        raise ConversionError(f"environment variable {name} is not set") from None


def run(source, target, *, send=requests.request):
    url = environment("MOLGENIS_URL").rstrip("/")
    output = environment("OUTPUT_FILE")
    token = os.environ.get("MOLGENIS_TOKEN", "")

    def call(method, path, **kwargs):
        headers = {TOKEN_HEADER: token} if token else {}
        response = send(method, f"{url}/{path}", headers=headers, timeout=TIMEOUT_SECONDS, **kwargs)
        if response.status_code != 200:
            raise ConversionError(f"{method} {url}/{path}: {response.status_code} {response.text[:500]}")
        return response.text

    def read(path):
        return list(csv.DictReader(io.StringIO(call("GET", path))))

    model = read(f"{source}/api/csv")
    tables = {name: read(f"{source}/api/csv/{quote(name)}") for name in tables_to_read(model)}
    archive, report = convert(model, tables, target)
    with open(output, "w", encoding="utf-8", newline="") as f:
        csv.writer(f, lineterminator="\n").writerows(report)
    call("POST", f"{target}/api/zip", files={"file": (f"{target}.zip", archive, "application/zip")})
