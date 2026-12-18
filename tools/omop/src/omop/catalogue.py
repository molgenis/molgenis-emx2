from __future__ import annotations

import sys
from collections import Counter

import requests

from omop import facts as fit
from omop.api import Api, counts, refusing, say
from omop.common import ConversionError
from omop.convert import check_version, csv_text, zip_bytes
from omop.job import parameters
from omop.names import ATHENA, IDENTIFIER_LIMIT, identifier

TEMPLATE = "DATA_CATALOGUE"
RESOURCE_TYPE = "Health records"
HOLDER_TYPE = "Organisation"
SOURCE_TABLES = ("cdm_source", "concept", *fit.EVENTS)
FORMAT_OF_FIELD = {"value_as_number": "decimal", "value_as_concept_id": "categorical", "value_as_string": "string", "": "boolean"}
FIELD_ORDER = tuple(FORMAT_OF_FIELD)
COLUMNS = {
    "Collections": ("id", "name", "type", "hricore", "description", "publisher.resource", "publisher.id"),
    "Organisations": ("resource", "id", "type", "name"),
    "Tables": ("resource", "name", "label"),
    "Variables": ("resource", "table", "name", "label", "format", "ontology term URI"),
}


def resource_rows(schema, cdm_source):
    """The Resource and its holder; a column without a value is left out, so a second run keeps what an editor wrote there."""
    holder = cdm_source.get("cdm_holder", "")
    resource = {"id": schema, "name": cdm_source.get("cdm_source_name", ""), "type": RESOURCE_TYPE, "hricore": "false", "description": cdm_source.get("source_description", "")}
    organisations = []
    if holder:
        resource.update({"publisher.resource": schema, "publisher.id": holder})
        organisations.append({"resource": schema, "id": holder, "type": HOLDER_TYPE, "name": holder})
    return [{k: v for k, v in resource.items() if v}], organisations


def commonest_format(group):
    counts = Counter(f.field for f in group)
    return FORMAT_OF_FIELD[max(FIELD_ORDER, key=lambda field: (counts[field], -FIELD_ORDER.index(field)))]


def variable_rows(schema, facts, concepts):
    rows = []
    for table in fit.EVENTS:
        used = set()
        by_concept = {}
        for fact in (f for f in facts if f.table == table and f.concept != "0"):
            by_concept.setdefault(fact.concept, []).append(fact)
        for concept in sorted(by_concept, key=int):
            if concept not in concepts:
                raise ConversionError(f"{table}.{fit.EVENTS[table].concept} names id {concept}, which is in no row of concept")
            name = concepts[concept]["concept_name"]
            rows.append({
                "resource": schema, "table": table, "name": identifier(name, concept, IDENTIFIER_LIMIT, used),
                "label": name, "format": commonest_format(by_concept[concept]), "ontology term URI": ATHENA + concept,
            })
    return rows


def build(schema, tables):
    check_version(tables.get("cdm_source", []))
    concepts = {r["concept_id"]: r for r in tables.get("concept", [])}
    facts = fit.facts_of(tables)
    variables = variable_rows(schema, facts, concepts)
    collections, organisations = resource_rows(schema, tables["cdm_source"][0])
    event_tables = [{"resource": schema, "name": t, "label": t} for t in fit.EVENTS if any(f.table == t for f in facts)]
    rows = {"Collections": collections, "Organisations": organisations, "Tables": event_tables, "Variables": variables}
    files = {name: csv_text([c for c in COLUMNS[name] if any(c in r for r in found)], found) for name, found in rows.items() if found}
    return zip_bytes(files), [("written", name, "rows", len(found)) for name, found in rows.items()]


def run(source, target, *, send=requests.request):
    api = Api(send)
    say(f"reading {source}")
    tables = {name: api.rows(f"{source}/api/csv/{name}") for name in SOURCE_TABLES}
    say(f"read: {counts(tables, SOURCE_TABLES)}")
    if not any(tables[t] for t in fit.EVENTS):
        raise ConversionError(f"{source} holds no facts in any event table, so there is nothing to describe")
    say("building")
    archive, report = build(source, tables)
    say("built: " + ", ".join(f"{name} {n}" for _, name, _, n in report))
    api.write_report(report)
    api.ensure_schema(target, TEMPLATE)
    api.upload(target, archive)
    say("done")


def main(argv=None, *, send=requests.request):
    args = parameters(sys.argv[1:] if argv is None else argv, prog="omop-to-catalogue")
    say(f"source: {args.source}")
    say(f"target: {args.target}")
    refusing(run, args.source, args.target, send=send)
