from __future__ import annotations

import csv
import io
import zipfile
from collections import Counter, defaultdict, namedtuple

from omop.names import ATHENA, IDENTIFIER_LIMIT, identifier, ontology_name
from omop.prefixes import semantic_prefixes

VOCABULARY_TABLES = (
    "concept", "vocabulary", "domain", "concept_class", "concept_relationship", "relationship",
    "concept_synonym", "concept_ancestor", "source_to_concept_map", "drug_strength",
)
NEEDED_VOCABULARY = ("concept", "concept_relationship")
CDM_VERSIONS = ("5.4", "v5.4")
HEADER = ("tableName", "tableType", "columnName", "columnType", "key", "required", "refTable", "refBack", "semantics", "computed")
TERM_HEADER = ("name", "label", "code", "codesystem", "ontologyTermURI", "tags")
SETTINGS_HEADER = ("table", "key", "value")
EVENT_TABLES = ()

Term = namedtuple("Term", "ontology concept")


class ConversionError(Exception):
    pass


def tables_to_read(model):
    names = list(dict.fromkeys(row["tableName"] for row in model))
    return [n for n in names if n not in VOCABULARY_TABLES or n in NEEDED_VOCABULARY]


def check_version(cdm_source):
    if len(cdm_source) != 1:
        raise ConversionError(f"cdm_source must hold exactly one row, found {len(cdm_source)}")
    version = cdm_source[0].get("cdm_version", "")
    if not version.startswith(CDM_VERSIONS):
        raise ConversionError(f"not CDM v5.4: cdm_source.cdm_version is '{version}'")


def model_row(**values):
    return {h: values.get(h, "") for h in HEADER}


def csv_text(header, rows):
    out = io.StringIO()
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(header)
    writer.writerows([row.get(h, "") for h in header] for row in rows)
    return out.getvalue()


def array_cell(values):
    return ",".join(f'"{v}"' if "," in v else v for v in values)


class Run:
    def __init__(self, model, tables, target):
        self.target = target
        self.tables = tables
        self.concepts = {r["concept_id"]: r for r in tables.get("concept", [])}
        self.columns = defaultdict(list)
        for row in model:
            if row["columnName"]:
                self.columns[row["tableName"]].append(row)
        self.kept = [t for t in dict.fromkeys(r["tableName"] for r in model) if t not in VOCABULARY_TABLES]
        self.uses = defaultdict(set)
        self.ontologies = set()
        self.nulled = Counter()
        self.key_cache = {}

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
        """The model rows and data rows of one kept table, every cell either text or a Term."""
        model_rows = [model_row(tableName=table)]
        plans = []
        for column in self.columns[table]:
            name, ref = column["columnName"], column.get("refTable", "")
            kind = column["columnType"].lower()
            if kind == "ref" and ref == "concept":
                ontology = ontology_name(table, name, EVENT_TABLES)
                self.ontologies.add(ontology)
                plans.append((column, "ontology", ontology))
                model_rows.append(self.column_row(table, column, "ontology", ontology))
            elif kind == "ref" and ref in self.kept:
                plans.append((column, "ref", ref))
                model_rows.append(self.column_row(table, column, "ref", ref))
            elif kind == "ref":
                plans.append((column, "plain", ""))
                model_rows.append(self.column_row(table, column, "string", ""))
            else:
                plans.append((column, "plain", ""))
                model_rows.append(self.column_row(table, column, kind, ""))
        data = [self.data_row(table, plans, row) for row in self.tables.get(table, [])]
        return model_rows, data

    def column_row(self, table, column, kind, ref):
        name = column["columnName"]
        semantics = "" if kind == "auto_id" else f"omopField:{table}.{name}"
        return model_row(
            tableName=table, columnName=name, columnType=kind, key=column.get("key", ""),
            required=column.get("required", ""), refTable=ref, semantics=semantics, computed=column.get("computed", ""),
        )

    def data_row(self, table, plans, row):
        out = {}
        for column, kind, ref in plans:
            value = row.get(column["columnName"], "")
            if kind == "ontology":
                value = self.reference(table, column, "concept", value)
                if value:
                    self.uses[ref].add(value)
                    value = Term(ref, value)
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
    return names[value] if isinstance(value, Term) else value


def convert(model, tables, target):
    check_version(tables.get("cdm_source", []))
    run = Run(model, tables, target)
    model_rows, data = [], {}
    for table in run.kept:
        rows, data[table] = run.table(table)
        model_rows += rows
        if table == "person":
            model_rows.append(model_row(tableName="person", columnName="visits", columnType="refback", refTable="visit_occurrence", refBack="person_id"))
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
    return zip_bytes(files), report(run)


def zip_bytes(files):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, text in files.items():
            archive.writestr(f"{name}.csv", text)
    return out.getvalue()


def report(run):
    return [("nulled", table, column, n) for (table, column), n in sorted(run.nulled.items())]
