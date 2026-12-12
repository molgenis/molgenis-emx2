from __future__ import annotations

from collections import Counter, defaultdict, namedtuple

from omop.common import ConversionError, model_row
from omop.facts import EVENTS
from omop.names import IDENTIFIER_LIMIT, identifier

VISIT = "visit_occurrence"
OTHER = "Other"
WITHOUT_VALUE = "Facts without value"
SYSTEM_COLUMNS = 6
POSTGRES_COLUMNS = 1600
VALUE_TYPES = {"value_as_number": "decimal", "value_as_concept_id": "ontology", "value_as_string": "string"}
PANEL = "Panel contains"
MAX_INDEX_NAME = 62

Multi = namedtuple("Multi", "name table type concepts ontology")


def panel_of(tables, concepts, used):
    """The panel each used concept sits under: the one holding most used concepts, then the lowest concept id."""
    panels_of = defaultdict(set)
    for row in tables.get("concept_relationship", []):
        if row.get("relationship_id") == PANEL and row.get("concept_id_1") in concepts:
            panels_of[row["concept_id_2"]].add(row["concept_id_1"])
    held = Counter(panel for concept in used for panel in panels_of[concept])
    return {c: min(panels_of[c], key=lambda p: (-held[p], int(p))) for c in used if panels_of[c]}


def value_limit(field):
    """The longest column name that keeps the foreign key and index names of a ref column within 63 bytes."""
    if field == "value_as_concept_id":
        return min(50 - len(VISIT) - len("value_concept"), 54 - len(VISIT), IDENTIFIER_LIMIT)
    return IDENTIFIER_LIMIT


def multiselect_limit(ontology, target):
    """The longest column name that keeps the update trigger, delete trigger and index names of a ref_array column within 63 bytes."""
    return min(49 - len(ontology) - len(VISIT), 57 - len(target) - len(VISIT), MAX_INDEX_NAME - len(VISIT))


class VisitColumns:
    """The columns the facts add to the visit table: named, ordered and typed, and what each visit holds in them."""

    def __init__(self, run, plan, verbatim_names):
        self.run, self.plan = run, plan
        concepts = run.concepts
        used = {name.lower() for name in verbatim_names} | {OTHER.lower(), WITHOUT_VALUE.lower()}
        self.multis = self.name_multiselects(used)
        self.valued = sorted((c for c, s in plan.shapes.items() if s.field), key=int)
        panels = panel_of(run.tables, concepts, self.valued)
        headings = {p: identifier(concepts[p]["concept_name"], p, IDENTIFIER_LIMIT, used) for p in sorted(set(panels.values()), key=int)}
        self.names = {c: identifier(concepts[c]["concept_name"], c, value_limit(plan.shapes[c].field), used) for c in self.valued}
        by_heading = defaultdict(list)
        for concept in self.valued:
            by_heading[headings[panels[concept]] if concept in panels else OTHER].append(concept)
        self.rows = []
        for heading in [headings[p] for p in sorted(headings, key=int)] + [OTHER]:
            if by_heading[heading]:
                self.rows.append(model_row(tableName=VISIT, columnName=heading, columnType="heading"))
                self.rows += [self.value_row(c) for c in by_heading[heading]]
        if self.multis:
            self.rows.append(model_row(tableName=VISIT, columnName=WITHOUT_VALUE, columnType="heading"))
            self.rows += [self.multiselect_row(m) for m in self.multis]
        self.check_column_limit(len(verbatim_names))

    def name_multiselects(self, used):
        groups = defaultdict(list)
        for concept, shape in self.plan.shapes.items():
            if not shape.field:
                groups[(shape.table, shape.type)].append(concept)
        typed = Counter(table for table, _ in groups)
        multis = []
        for table, event in EVENTS.items():
            for group in sorted(g for g in groups if g[0] == table):
                ontology = f"visit_{event.plural.lower()}"
                name = self.multiselect_name(event.plural, group[1], typed[table] > 1, multiselect_limit(ontology, self.run.target), used)
                multis.append(Multi(name, table, group[1], sorted(groups[group], key=int), ontology))
        return multis

    def multiselect_name(self, plural, type_concept, typed, limit, used):
        if typed:
            name = identifier(f"{plural} {self.run.concepts[type_concept]['concept_name']}", type_concept, limit, used)
        else:
            name = plural
            used.add(name.lower())
        if not name.startswith(plural) or len(name) > limit:
            raise ConversionError(f"the name of the target schema '{self.run.target}' leaves no room for the multiselect {plural}")
        return name

    def value_row(self, concept):
        shape = self.plan.shapes[concept]
        kind = VALUE_TYPES[shape.field]
        ref = "value_concept" if kind == "ontology" else ""
        if ref:
            self.run.ontologies.add(ref)
        unit = f",omopUnit:{shape.unit}" if shape.unit else ""
        semantics = f"athena:{concept}{unit},omopType:{shape.type},omopField:{shape.table}.{shape.field}"
        return model_row(tableName=VISIT, columnName=self.names[concept], columnType=kind, refTable=ref, semantics=semantics)

    def multiselect_row(self, multi):
        self.run.ontologies.add(multi.ontology)
        semantics = f"omopType:{multi.type},omopField:{multi.table}.{EVENTS[multi.table].concept}"
        return model_row(tableName=VISIT, columnName=multi.name, columnType="ontology_array", refTable=multi.ontology, semantics=semantics)

    def check_column_limit(self, verbatim):
        physical = verbatim + sum(1 for r in self.rows if r["columnType"] != "heading") + SYSTEM_COLUMNS
        if physical > POSTGRES_COLUMNS:
            raise ConversionError(f"known limitation: {VISIT} would have {physical} columns, and Postgres allows {POSTGRES_COLUMNS}")

    def cells(self, facts):
        """Per visit its cell values in these columns."""
        cells = defaultdict(dict)
        members = defaultdict(list)
        multi_of = {(m.table, m.type): m.name for m in self.multis}
        ontology_of = {m.name: m.ontology for m in self.multis}
        for fact in facts:
            concept = self.plan.placed.get(fact.key)
            if concept is None:
                continue
            shape = self.plan.shapes[concept]
            if shape.field:
                cells[fact.visit][self.names[concept]] = self.value_cell(fact, self.names[concept])
            else:
                members[(fact.visit, multi_of[(shape.table, shape.type)])].append(concept)
        for (visit, name), found in members.items():
            cells[visit][name] = [self.run.term(ontology_of[name], c) for c in sorted(found, key=int)]
        return cells

    def value_cell(self, fact, name):
        if self.plan.shapes[fact.concept].field != "value_as_concept_id":
            return fact.value
        value = self.run.reference(VISIT, {"columnName": name}, "concept", fact.value)
        return self.run.term("value_concept", value) if value else ""
