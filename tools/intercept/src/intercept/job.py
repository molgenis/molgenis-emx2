from __future__ import annotations

import argparse
import csv
import io
import json
import os
import shlex
import sys
import zipfile
from urllib.parse import quote

import requests

from intercept.catalogue import KEYS as CATALOGUE_KEYS
from intercept.catalogue import build_catalogue, split_by_tableclass
from intercept.data import build_data, cell_text, check_no_loss, report_csv, split_array
from intercept.model import ConversionError, build_model, to_csv

SOURCE_TABLES = (
    "questionnaire", "questionnaire_groups", "questionnaire_question", "questionnaire_response_option",
    "questionnaire_resp_option_qst", "questionnaire_translation", "questionnaire_assignment",
    "questionnaire_response_session", "questionnaire_response", "users", "users_roles", "roles",
    "clinical_center", "sample", "users_relatives",
)
RESOURCE_SUBTABLES = ("Collections", "Networks")
TOKEN_HEADER = "x-molgenis-token"
TIMEOUT_SECONDS = 3600


def environment(name):
    try:
        return os.environ[name]
    except KeyError:
        raise ConversionError(f"environment variable {name} is not set") from None


def rows_csv(rows):
    out = io.StringIO()
    writer = csv.DictWriter(out, fieldnames=list(rows[0]), lineterminator="\n")
    writer.writeheader()
    for row in rows:
        writer.writerow({k: cell_text(v) for k, v in row.items()})
    return out.getvalue()


def keys_of(model):
    keys = {}
    for row in model.rows:
        if row["columnName"] and row["key"]:
            keys.setdefault(row["tableName"], []).append(row["columnName"])
        elif row["tableType"] == "ONTOLOGIES":
            keys[row["tableName"]] = ["name"]
    return keys


def catalogue_tables(staging, model):
    tables = {}
    for table, rows in build_catalogue(staging, model).items():
        tables.update({name: part for name, part in split_by_tableclass(table, rows).items() if part})
    keys = {name: CATALOGUE_KEYS["Resources" if name in RESOURCE_SUBTABLES else name] for name in tables}
    return tables, keys


def build_target(staging):
    model = build_model(staging)
    data = build_data(staging, model)
    return model, data, {**model.terms, **data.rows}


def build_zip(texts):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, text in texts.items():
            archive.writestr(f"{name}.csv", text)
    return out.getvalue()


def check_answers(staging, model, archive):
    arrays = {(c.table, c.name) for c in model.columns.values() if c.kind == "MULTI_CHOICE"}
    rows = {}
    with zipfile.ZipFile(io.BytesIO(archive)) as zipped:
        for table in {c.table for c in model.columns.values()} & {n.removesuffix(".csv") for n in zipped.namelist()}:
            text = zipped.read(f"{table}.csv").decode("utf-8")
            rows[table] = [
                {k: split_array(v) if (table, k) in arrays else v for k, v in row.items()}
                for row in csv.DictReader(io.StringIO(text))
            ]
    missing, _ = check_no_loss(staging, model, rows)
    if missing:
        lost = sorted(answer[:3] for answer in missing)[:5]
        raise ConversionError(f"answers lost in the converted data: {len(missing)} missing, first {lost}")


def key_of(row, key_columns):
    return "/".join(cell_text(row.get(column, "")) for column in key_columns)


def rows_left_in_target(read, schema, tables, keys, ours):
    in_target = {row["tableName"] for row in read(f"{schema}/api/csv")}
    lines = []
    for table, rows in tables.items():
        if table in in_target:
            built = {key_of(row, keys[table]) for row in rows}
            present = {key_of(row, keys[table]) for row in read(f"{schema}/api/csv/{quote(table)}") if ours(row)}
            kept = sorted(present - built)
            lines.extend({"kind": "extra", "table": table, "key": key, "reason": "not in staging", "rows": ""} for key in kept)
    return lines


def run(source, target=None, catalogue=None, *, send=requests.request):
    if (target is None) == (catalogue is None):
        raise ConversionError("run needs exactly one of target and catalogue")
    url, output = environment("MOLGENIS_URL"), environment("OUTPUT_FILE")
    token = os.environ.get("MOLGENIS_TOKEN", "")

    def call(method, path, **kwargs):
        headers = {TOKEN_HEADER: token} if token else {}
        response = send(method, f"{url}/{path}", headers=headers, timeout=TIMEOUT_SECONDS, **kwargs)
        if response.status_code != 200:
            raise ConversionError(f"{method} {url}/{path}: {response.status_code} {response.text[:500]}")
        return response.text

    def read(path):
        return list(csv.DictReader(io.StringIO(call("GET", path))))

    def graphql(query, variables=None):
        body = json.loads(call("POST", "api/graphql", json={"query": query, "variables": variables or {}}))
        if body.get("errors"):
            raise ConversionError(f"POST {url}/api/graphql: {body['errors']}")
        return body["data"]

    def ensure_schema(name):
        if name in {s["name"] for s in graphql("{_schemas{name}}")["_schemas"]}:
            return
        try:
            graphql("mutation($name:String){createSchema(name:$name){message}}", {"name": name})
        except ConversionError as error:
            raise ConversionError(
                f"schema {name} does not exist and this user may not create it. "
                f"Ask an admin to create it, or name another --target. ({error})"
            ) from None
        print(f"created schema {name}")

    staging = {table: read(f"{source}/api/csv/{table}") for table in SOURCE_TABLES}
    if target:
        schema = target
        model, data, tables = build_target(staging)
        keys = keys_of(model)
        texts = {"molgenis": to_csv(model.rows), **{name: rows_csv(rows) for name, rows in tables.items() if rows}}
        archive = build_zip(texts)
        check_answers(staging, model, archive)
        report = data.report
        ensure_schema(target)

        def ours(row):
            return True
    else:
        schema = catalogue
        model = build_model(staging)
        tables, keys = catalogue_tables(staging, model)
        archive = build_zip({name: rows_csv(rows) for name, rows in tables.items()})
        report = [{"kind": "count", "table": n, "key": "", "reason": "", "rows": len(r)} for n, r in tables.items()]
        resources = {row["id"] for name in RESOURCE_SUBTABLES for row in tables.get(name, [])}

        def ours(row):
            return row.get("resource", row.get("id")) in resources

    report = report + rows_left_in_target(read, schema, tables, keys, ours)
    call("POST", f"{schema}/api/zip", files={"file": (f"{schema}.zip", archive, "application/zip")})
    with open(output, "w", encoding="utf-8", newline="") as f:
        f.write(report_csv(report))
    print(summary(schema, report))


def summary(schema, report):
    lines = [f"uploaded to {schema}:"]
    lines += [f"  {r['table']}: {r['rows']} rows" for r in report if r["kind"] == "count"]
    for kind in sorted({r["kind"] for r in report} - {"count"}):
        lines.append(f"  {kind}: {sum(r['kind'] == kind for r in report)}, listed in the output file")
    return "\n".join(lines)


def main(argv=None, *, send=requests.request, **defaults):
    parser = argparse.ArgumentParser(
        prog="intercept.job",
        description="Refresh an INTERCEPT schema, or its catalogue entry, from the staging schema.",
    )
    parser.add_argument("--source", default="intercept_staging", help="staging schema to read (default: %(default)s)")
    parser.add_argument("--target", help="schema to fill with the converted model and data")
    parser.add_argument("--catalogue", help="catalogue schema to fill with the INTERCEPT entry")
    parser.set_defaults(**defaults)
    argv = sys.argv[1:] if argv is None else argv
    # the server passes the whole parameter field as one argument
    args = parser.parse_args(shlex.split(argv[0], comments=True) if len(argv) == 1 else argv)
    print(f"source: {args.source}, target: {args.target or args.catalogue}")
    run(args.source, args.target, args.catalogue, send=send)
