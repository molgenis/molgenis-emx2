import csv
import math
import sys
from collections import namedtuple
from pathlib import Path

EVENT_CONCEPT = {
    "measurement": "measurement_concept_id",
    "observation": "observation_concept_id",
    "condition_occurrence": "condition_concept_id",
    "drug_exposure": "drug_concept_id",
    "procedure_occurrence": "procedure_concept_id",
    "device_exposure": "device_concept_id",
}
PER_PERSON = ("person", "observation_period", "payer_plan_period", "death", "condition_era", "visit_occurrence", "visit_detail") + tuple(EVENT_CONCEPT)
SHIFTED = {"person_id", "visit_occurrence_id", "visit_detail_id", "preceding_visit_occurrence_id", "preceding_visit_detail_id", "parent_visit_detail_id"}
STRIDE = 10_000_000

Scaled = namedtuple("Scaled", "facts concepts copies")


def read(path):
    with open(path, newline="", encoding="utf-8-sig") as f:
        reader = csv.reader(f)
        return next(reader), list(reader)


def shifted_columns(table, header):
    return [i for i, name in enumerate(header) if name in SHIFTED or name == f"{table}_id"]


def write_copies(table, source, target, copies):
    header, rows = read(source)
    columns = shifted_columns(table, header)
    with open(target, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(header)
        for copy in range(copies):
            for row in rows:
                out = list(row)
                for i in columns:
                    if out[i]:
                        out[i] = str(int(out[i]) + copy * STRIDE)
                writer.writerow(out)
    return header, rows


def refuse_links(source):
    """A copy would not shift the ids that link facts, so a source with links is not scaled."""
    for path in sorted(source.glob("*.csv")):
        header, rows = read(path)
        if path.stem in ("fact_relationship", "episode_event") and rows:
            raise ValueError(f"{path.stem} holds {len(rows)} rows, and copies would not shift the ids they name")
        for i, name in enumerate(header):
            if name.endswith("_event_id") and any(row[i] for row in rows):
                raise ValueError(f"{path.stem}.{name} holds links between facts, and copies would not shift the ids they name")


def scale(source, target, target_facts):
    source, target = Path(source), Path(target)
    refuse_links(source)
    target.mkdir(parents=True, exist_ok=True)
    base = sum(len(read(source / f"{t}.csv")[1]) for t in EVENT_CONCEPT)
    copies = math.ceil(target_facts / base)
    for path in source.glob("*.csv"):
        if path.stem in PER_PERSON:
            write_copies(path.stem, path, target / path.name, copies)
        else:
            (target / path.name).write_bytes(path.read_bytes())
    concepts = set()
    for table, column in EVENT_CONCEPT.items():
        header, rows = read(source / f"{table}.csv")
        concepts.update(r[header.index(column)] for r in rows)
    return Scaled(base * copies, len(concepts), copies)


if __name__ == "__main__":
    try:
        result = scale(sys.argv[1], sys.argv[2], int(sys.argv[3]))
    except ValueError as refusal:
        sys.exit(str(refusal))
    print(f"facts={result.facts} copies={result.copies} distinct_concepts={result.concepts}")
