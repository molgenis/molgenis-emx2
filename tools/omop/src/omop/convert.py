from __future__ import annotations

import csv
import io
import zipfile
from collections import Counter, defaultdict

from omop import facts as fit
from omop.common import ConversionError, Term, array_cell, model_row, HEADER
from omop.names import ATHENA, IDENTIFIER_LIMIT, identifier, ontology_name
from omop.prefixes import semantic_prefixes
from omop.visit import VISIT, VisitColumns

VOCABULARY_TABLES = (
    "concept", "vocabulary", "domain", "concept_class", "concept_relationship", "relationship",
    "concept_synonym", "concept_ancestor", "source_to_concept_map", "drug_strength",
)
NEEDED_VOCABULARY = ("concept", "concept_relationship")
CDM_VERSIONS = ("5.4", "v5.4")
TERM_HEADER = ("name", "label", "code", "codesystem", "ontologyTermURI", "tags")
SETTINGS_HEADER = ("table", "key", "value")

__all__ = ["ConversionError", "convert", "tables_to_read"]


def tables_to_read(model):
    names = list(dict.fromkeys(row["tableName"] for row in model))
    return [n for n in names if n not in VOCABULARY_TABLES or n in NEEDED_VOCABULARY]


def check_version(cdm_source):
    if len(cdm_source) != 1:
        raise ConversionError(f"cdm_source must hold exactly one row, found {len(cdm_source)}")
    version = cdm_source[0].get("cdm_version", "")
    if not version.startswith(CDM_VERSIONS):
        raise ConversionError(f"not CDM v5.4: cdm_source.cdm_version is '{version}'")


def check_concepts_exist(run, plan):
    for (table, _), concept in sorted(plan.placed.items(), key=lambda item: (item[0][0], int(item[1]))):
        if concept not in run.concepts:
            raise ConversionError(f"{table}.{fit.EVENTS[table].concept} names id {concept}, which is in no row of concept")


def csv_text(header, rows):
    out = io.StringIO()
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(header)
    writer.writerows([row.get(h, "") for h in header] for row in rows)
    return out.getvalue()


class Run:
    def __init__(self, model, tables, target):
        self.target = target
        self.tables = tables
        self.rows = dict(tables)
        self.concepts = {r["concept_id"]: r for r in tables.get("concept", [])}
        self.columns = defaultdict(list)
        self.described = {}
        for row in model:
            if row["columnName"]:
                self.columns[row["tableName"]].append(row)
            else:
                self.described[row["tableName"]] = row
        self.kept = [t for t in dict.fromkeys(r["tableName"] for r in model) if t not in VOCABULARY_TABLES]
        self.uses = defaultdict(set)
        self.ontologies = set()
        self.nulled = Counter()
        self.key_cache = {}

    def term(self, ontology, concept):
        self.uses[ontology].add(concept)
        return Term(ontology, concept)

    def key_values(self, table):
        if table not in self.key_cache:
            if table == "concept":
                self.key_cache[table] = set(self.concepts)
            else:
                keys = [c["columnName"] for c in self.columns[table] if c.get("key") == "1"]
                rows = self.tables.get(table, [])
                self.key_cache[table] = {r.get(keys[0], "") for r in rows} if len(keys) == 1 else None
        return self.key_cache[table]

    def reference(self, table, column, ref_table, value):
        known = self.key_values(ref_table)
        if value == "" or known is None or value in known:
            return value
        if column.get("required", "").lower() == "true":
            raise ConversionError(f"{table}.{column['columnName']} names id {value}, which is in no row of {ref_table}")
        self.nulled[(table, column["columnName"])] += 1
        return ""

    def table(self, table):
        """The model rows and data rows of one kept table, every cell either text, a Term or a list of Terms."""
        model_rows = [model_row(tableName=table, description=self.described.get(table, {}).get("description", ""))]
        plans = []
        for column in self.columns[table]:
            name, ref = column["columnName"], column.get("refTable", "")
            kind = column["columnType"].lower()
            if kind == "ref" and ref == "concept":
                ontology = ontology_name(table, name, tuple(fit.EVENTS))
                self.ontologies.add(ontology)
                plans.append((column, "ontology", ontology))
                model_rows.append(self.column_row(table, column, "ontology", ontology))
            elif kind == "ref" and ref in self.kept:
                plans.append((column, "ref", ref))
                model_rows.append(self.column_row(table, column, "ref", ref))
            else:
                plans.append((column, "plain", ""))
                model_rows.append(self.column_row(table, column, "string" if kind == "ref" else kind, ""))
        return model_rows, [self.data_row(table, plans, row) for row in self.rows.get(table, [])]

    def column_row(self, table, column, kind, ref):
        name = column["columnName"]
        semantics = "" if kind == "auto_id" else f"omopField:{table}.{name}"
        return model_row(
            tableName=table, columnName=name, columnType=kind, key=column.get("key", ""),
            required=column.get("required", ""), refTable=ref, semantics=semantics, computed=column.get("computed", ""),
            label=column.get("label", ""), description=column.get("description", ""),
        )

    def data_row(self, table, plans, row):
        out = {}
        for column, kind, ref in plans:
            value = row.get(column["columnName"], "")
            if kind == "ontology":
                value = self.reference(table, column, "concept", value)
                value = self.term(ref, value) if value else ""
            elif kind == "ref":
                value = self.reference(table, column, ref, value)
            out[column["columnName"]] = value
        return out

    def term_names(self):
        names = {}
        for ontology, ids in self.uses.items():
            used = set()
            for concept in sorted(ids, key=int):
                names[Term(ontology, concept)] = identifier(self.concepts[concept]["concept_name"], concept, IDENTIFIER_LIMIT, used)
        return names

    def term_rows(self, names):
        rows = {}
        for ontology in sorted(self.ontologies):
            rows[ontology] = []
            for concept in sorted(self.uses[ontology], key=int):
                source = self.concepts[concept]
                rows[ontology].append({
                    "name": names[Term(ontology, concept)],
                    "label": source["concept_name"],
                    "code": source["concept_code"],
                    "codesystem": source["vocabulary_id"],
                    "ontologyTermURI": ATHENA + concept,
                    "tags": array_cell([f"domain:{source['domain_id']}", f"class:{source['concept_class_id']}"]),
                })
        return rows


def render(value, names):
    if isinstance(value, Term):
        return names[value]
    if isinstance(value, list):
        return array_cell([names[v] for v in value])
    return value


def dropped_values(run, facts, plan):
    """Per (table, field) the values of fitting facts that no column keeps."""
    dropped = Counter()
    for fact in facts:
        if fact.key not in plan.placed:
            continue
        event = fit.EVENTS[fact.table]
        kept = {event.id, "person_id", "visit_occurrence_id", event.concept, event.date, event.type}
        if fact.field:
            kept |= {fact.field, event.unit}
        for column in run.columns[fact.table]:
            name, value = column["columnName"], fact.row.get(column["columnName"], "")
            if name not in kept and value != "" and not (column.get("refTable") == "concept" and value == "0"):
                dropped[(fact.table, name)] += 1
    return dropped


def report(run, facts, plan, columns, dropped):
    lines = []
    for table in fit.EVENTS:
        total = sum(1 for f in facts if f.table == table)
        valued = sum(1 for f in facts if f.key in plan.placed and f.table == table and plan.shapes[f.concept].field)
        presence = sum(1 for f in facts if f.key in plan.placed and f.table == table) - valued
        lines += [("kept", table, "column", valued), ("kept", table, "multiselect", presence), ("kept", table, "subtable", total - valued - presence)]
    unfit_of = Counter()
    for (table, concept, reason), n in plan.unfit.items():
        unfit_of[concept] += n
    for concept in columns.valued:
        if unfit_of[concept]:
            lines.append(("partial", columns.names[concept], plan.shapes[concept].table, unfit_of[concept]))
    for multi in columns.multis:
        if sum(unfit_of[c] for c in multi.concepts):
            lines.append(("partial", multi.name, multi.table, sum(unfit_of[c] for c in multi.concepts)))
    lines += [("unfit", f"{table}.{concept}", reason, n) for (table, concept, reason), n in sorted(plan.unfit.items())]
    lines += [("dropped", table, field, n) for (table, field), n in sorted(dropped.items())]
    lines += [("nulled", table, column, n) for (table, column), n in sorted(run.nulled.items())]
    return lines


def convert(model, tables, target):
    check_version(tables.get("cdm_source", []))
    run = Run(model, tables, target)
    facts = fit.facts_of(tables)
    visits = {r["visit_occurrence_id"]: (r["person_id"], r.get("visit_start_date", "")[:10]) for r in tables.get("visit_occurrence", [])}
    plan = fit.plan(facts, visits, fit.referenced_by_id(tables, run.concepts))
    check_concepts_exist(run, plan)
    for table in fit.EVENTS:
        run.rows[table] = [f.row for f in facts if f.table == table and f.key not in plan.placed]
    columns = VisitColumns(run, plan, [c["columnName"] for c in run.columns[VISIT]])
    cells = columns.cells(facts)
    extra = [r["columnName"] for r in columns.rows if r["columnType"] != "heading"]
    model_rows, data = [], {}
    for table in run.kept:
        rows, data[table] = run.table(table)
        model_rows += rows
        if table == "person":
            model_rows.append(model_row(tableName="person", columnName="visits", columnType="refback", refTable=VISIT, refBack="person_id"))
        if table == VISIT:
            model_rows += columns.rows
            for row in data[table]:
                row.update({name: cells[row["visit_occurrence_id"]].get(name, "") for name in extra})
    names = run.term_names()
    terms = run.term_rows(names)
    model_rows = [model_row(tableName=o, tableType="ONTOLOGIES") for o in sorted(run.ontologies)] + model_rows
    files = {"molgenis": csv_text(HEADER, model_rows)}
    for table, rows in data.items():
        if rows:
            files[table] = csv_text(list(rows[0]), [{k: render(v, names) for k, v in row.items()} for row in rows])
    for ontology, rows in terms.items():
        if rows:
            files[ontology] = csv_text(TERM_HEADER, rows)
    files["molgenis_settings"] = csv_text(SETTINGS_HEADER, [{"table": "", "key": "semantic_prefixes", "value": semantic_prefixes()}])
    return zip_bytes(files), report(run, facts, plan, columns, dropped_values(run, facts, plan))


def zip_bytes(files):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, text in files.items():
            archive.writestr(f"{name}.csv", text)
    return out.getvalue()
