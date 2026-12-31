from __future__ import annotations

from collections import Counter, defaultdict, namedtuple

Event = namedtuple("Event", "id concept date type unit values link field plural")
Shape = namedtuple("Shape", "table field type unit")

EVENTS = {
    "condition_occurrence": Event("condition_occurrence_id", "condition_concept_id", "condition_start_date", "condition_type_concept_id", "", (), "", "", "Conditions"),
    "drug_exposure": Event("drug_exposure_id", "drug_concept_id", "drug_exposure_start_date", "drug_type_concept_id", "", (), "", "", "Drugs"),
    "procedure_occurrence": Event("procedure_occurrence_id", "procedure_concept_id", "procedure_date", "procedure_type_concept_id", "", (), "", "", "Procedures"),
    "device_exposure": Event("device_exposure_id", "device_concept_id", "device_exposure_start_date", "device_type_concept_id", "unit_concept_id", (), "", "", "Devices"),
    "observation": Event(
        "observation_id", "observation_concept_id", "observation_date", "observation_type_concept_id", "unit_concept_id",
        ("value_as_number", "value_as_concept_id", "value_as_string"), "observation_event_id", "obs_event_field_concept_id", "Observations",
    ),
    "measurement": Event(
        "measurement_id", "measurement_concept_id", "measurement_date", "measurement_type_concept_id", "unit_concept_id",
        ("value_as_number", "value_as_concept_id"), "measurement_event_id", "meas_event_field_concept_id", "Measurements",
    ),
}
BY_DOMAIN_ID = {"21": "measurement", "27": "observation", "19": "condition_occurrence", "13": "drug_exposure", "10": "procedure_occurrence", "17": "device_exposure"}
BY_DOMAIN_NAME = {"Measurement": "measurement", "Observation": "observation", "Condition": "condition_occurrence", "Drug": "drug_exposure", "Procedure": "procedure_occurrence", "Device": "device_exposure"}
REFERENCING = (
    ("episode_event", "event_id", "episode_event_field_concept_id"),
    ("note", "note_event_id", "note_event_field_concept_id"),
    ("measurement", "measurement_event_id", "meas_event_field_concept_id"),
    ("observation", "observation_event_id", "obs_event_field_concept_id"),
)
NONE = ("", "0")

CONCEPT_ZERO = "concept 0"
REFERENCED = "referenced by id"
LINKED = "has its own event id"
NO_VISIT = "no visit"
OTHER_PERSON = "person differs from visit"
OTHER_DATE = "date differs from visit start"
NOT_ALONE = "not the only fact of its concept in the visit"
OTHER_SHAPE = "type, unit or value field differs from the column"
BELOW_HALF = "fewer than half of the concept's facts fit"


class Fact:
    def __init__(self, table, row):
        event = EVENTS[table]
        self.table, self.row = table, row
        self.id = row.get(event.id, "")
        self.concept = row.get(event.concept, "")
        self.person = row.get("person_id", "")
        self.visit = row.get("visit_occurrence_id", "")
        self.date = row.get(event.date, "")[:10]
        self.type = row.get(event.type, "")
        unit = row.get(event.unit, "") if event.unit else ""
        self.unit = "" if unit in NONE else unit
        self.field, self.value = value_of(row, event)
        self.linked = bool(event.link) and row.get(event.link, "") not in NONE

    @property
    def key(self):
        return (self.table, self.id)

    @property
    def shape(self):
        return Shape(self.table, self.field, self.type, self.unit)


def value_of(row, event):
    for field in event.values:
        value = row.get(field, "")
        if value != "" and not (field.endswith("concept_id") and value == "0"):
            return field, value
    return "", ""


def facts_of(tables):
    return [Fact(table, row) for table in EVENTS for row in tables.get(table, [])]


def field_table(concepts, concept_id):
    return concepts.get(concept_id, {}).get("concept_name", "").split(".")[0].lower()


def referenced_by_id(tables, concepts):
    found = set()
    for row in tables.get("fact_relationship", []):
        for side in ("1", "2"):
            found.add((BY_DOMAIN_ID.get(row.get(f"domain_concept_id_{side}", ""), ""), row.get(f"fact_id_{side}", "")))
    for row in tables.get("cost", []):
        found.add((BY_DOMAIN_NAME.get(row.get("cost_domain_id", ""), ""), row.get("cost_event_id", "")))
    for table, id_column, field_column in REFERENCING:
        for row in tables.get(table, []):
            found.add((field_table(concepts, row.get(field_column, "")), row.get(id_column, "")))
    return found


def dominant(facts):
    counts = Counter(f.shape for f in facts)
    lowest = {}
    for f in facts:
        lowest[f.shape] = min(lowest.get(f.shape, int(f.id)), int(f.id))
    return min(counts, key=lambda shape: (-counts[shape], lowest[shape]))


def misfit(fact, visits, referenced, in_visit, shape):
    visit = visits.get(fact.visit)
    if fact.concept == "0":
        return CONCEPT_ZERO
    if fact.key in referenced:
        return REFERENCED
    if fact.linked:
        return LINKED
    if visit is None:
        return NO_VISIT
    if visit[0] != fact.person:
        return OTHER_PERSON
    if visit[1] != fact.date:
        return OTHER_DATE
    if in_visit[(fact.visit, fact.concept)] > 1:
        return NOT_ALONE
    if fact.shape != shape:
        return OTHER_SHAPE
    return None


Plan = namedtuple("Plan", "shapes placed unfit")


def plan(facts, visits, referenced):
    """shapes: concept to its column shape; placed: fact key to concept; unfit: (table, concept, reason) to count."""
    by_concept = defaultdict(list)
    for fact in facts:
        by_concept[fact.concept].append(fact)
    in_visit = Counter((f.visit, f.concept) for f in facts if f.visit)
    shapes, placed, unfit = {}, {}, Counter()
    for concept, group in by_concept.items():
        shape = dominant(group) if concept != "0" else None
        reasons = {f.key: misfit(f, visits, referenced, in_visit, shape) for f in group}
        fitting = [f for f in group if reasons[f.key] is None]
        becomes_column = 2 * len(fitting) >= len(group) and bool(fitting)
        if becomes_column:
            shapes[concept] = shape
        for f in group:
            if reasons[f.key]:
                unfit[(f.table, concept, reasons[f.key])] += 1
            elif becomes_column:
                placed[f.key] = concept
            else:
                unfit[(f.table, concept, BELOW_HALF)] += 1
    return Plan(shapes, placed, unfit)
