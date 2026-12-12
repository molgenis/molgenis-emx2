from __future__ import annotations

import csv
from pathlib import Path

from intercept.model import ordered_questions

HAND = Path(__file__).resolve().parent / "catalogue_rows"
KEYS = {
    "Resources": ("id",),
    "Collection events": ("resource", "name"),
    "Tables": ("resource", "name"),
    "Variables": ("resource", "table", "name"),
    "Variable values": ("resource", "table", "variable", "value"),
}
FORMATS = {"int": "integer", "decimal": "decimal", "date": "date", "ontology": "categorical", "ontology_array": "categorical"}


def read_hand(table):
    with open(HAND / f"{table}.csv", newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def build_catalogue(staging, model):
    resources = read_hand("Resources")
    titles = {
        r["entity_code"]: r["text"]
        for r in staging["questionnaire_translation"]
        if (r["entity_type"], r["field"], r["language"]) == ("questionnaire", "title", "en")
    }
    (resource,) = [r["id"] for r in resources if r["mg_tableclass"].endswith(".Collections")]
    columns = {(r["tableName"], r["columnName"]): r for r in model.rows if r["columnName"]}
    events, tables, variables, values = [], [], [], []
    for questionnaire, _, group_questions in ordered_questions(staging):
        table = questionnaire["code"]
        if not tables or tables[-1]["name"] != table:
            tables.append({"resource": resource, "name": table, "label": table})
            events.append({"resource": resource, "name": table, "description": titles.get(table, "")})
        for question in group_questions:
            name = question["code"][len(table) + 1 :]
            column = columns[(table, name)]
            variables.append(
                {
                    "resource": resource,
                    "table": table,
                    "name": name,
                    "label": column["label"],
                    "description": column["description"],
                    "format": FORMATS[column["columnType"]],
                    "collection event": table,
                }
            )
            values.extend(
                {
                    "resource": resource,
                    "table": table,
                    "variable": name,
                    "value": term["code"],
                    "label": term["name"],
                    "order": str(term["order"]),
                }
                for term in model.terms.get(column["refTable"], [])
            )
    return {
        "Resources": resources,
        "Collection events": events,
        "Tables": tables,
        "Variables": variables,
        "Variable values": values,
    }


def split_by_tableclass(table, rows):
    if table != "Resources":
        return {table: rows}
    parts = {}
    for row in rows:
        kept = {k: v for k, v in row.items() if k != "mg_tableclass"}
        parts.setdefault(row["mg_tableclass"].rsplit(".", 1)[1], []).append(kept)
    return parts
