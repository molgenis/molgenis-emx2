from __future__ import annotations

import csv
from collections import Counter
from pathlib import Path

from intercept.countries import NAMES as COUNTRY_NAMES
from intercept.data import country_of
from intercept.model import ordered_questions

HAND = Path(__file__).resolve().parent / "catalogue_rows"
KEYS = {
    "Resources": ("id",),
    "Collection events": ("resource", "name"),
    "Subpopulations": ("resource", "name"),
    "Tables": ("resource", "name"),
    "Variables": ("resource", "table", "name"),
    "Variable values": ("resource", "table", "variable", "value"),
}
PARTICIPANT_ROLES = {"PROBAND", "PATIENT"}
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
        "Subpopulations": subpopulations(staging, resource),
        "Collection events": events,
        "Tables": tables,
        "Variables": variables,
        "Variable values": values,
    }


def subpopulations(staging, resource):
    roles = {r["id"]: r["name"] for r in staging["roles"]}
    role_of = {link["user_id"]: roles[link["roles_id"]] for link in staging["users_roles"]}
    country = {c["id"]: country_of(c["code"]) for c in staging["clinical_center"]}
    counts = Counter(
        country[u["center_id"]]
        for u in staging["users"]
        if u["center_id"] and role_of.get(u["id"]) in PARTICIPANT_ROLES
    )
    return [
        {
            "resource": resource,
            "name": COUNTRY_NAMES.get(code, code),
            "countries": COUNTRY_NAMES.get(code, ""),
            "number of participants": str(n),
        }
        for code, n in sorted(counts.items(), key=lambda item: COUNTRY_NAMES.get(item[0], item[0]))
    ]


def split_by_tableclass(table, rows):
    if table != "Resources":
        return {table: rows}
    parts = {}
    for row in rows:
        kept = {k: v for k, v in row.items() if k != "mg_tableclass"}
        parts.setdefault(row["mg_tableclass"].rsplit(".", 1)[1], []).append(kept)
    return parts
