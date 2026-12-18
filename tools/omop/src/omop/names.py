from __future__ import annotations

import re

ATHENA = "https://athena.ohdsi.org/search-terms/terms/"
IDENTIFIER_LIMIT = 63
ONTOLOGY_NAME_LIMIT = 31
UNSAFE = re.compile(r"[^a-zA-Z0-9 ]+")
SPACES = re.compile(r" +")
SHARED_COLUMNS = {"unit_concept_id": "unit", "value_as_concept_id": "value_concept"}


def clean(name, concept_id):
    text = SPACES.sub(" ", UNSAFE.sub(" ", name or "")).strip()
    if not text:
        return f"concept {concept_id}"
    return text if text[0].isalpha() else f"concept {text}"


def slug(name):
    """What the server compares: the identifier of a name, ignoring case (SqlTableMetadata.validateColumnIdentifierIsFree)."""
    return name.replace(" ", "").lower()


def identifier(name, concept_id, limit, used):
    """Cut the name so that a ' <id>' suffix still fits in limit, and add the suffix on a clash."""
    room = max(0, limit - 1 - len(str(concept_id)))
    base = clean(name, concept_id)[:room].rstrip()
    chosen = base if slug(base) not in used else f"{base} {concept_id}"
    used.add(slug(chosen))
    return chosen


def ontology_name(table, column, event_tables):
    if table in event_tables and column.endswith("_type_concept_id"):
        return "type_concept"
    if table in event_tables and column in SHARED_COLUMNS:
        return SHARED_COLUMNS[column]
    stem = column.replace("_concept_id", "")
    name = f"{table}_{stem}"
    if len(name) > ONTOLOGY_NAME_LIMIT:
        name = f"{table}_{without_repeated_words(table, stem)}"
    if len(name) > ONTOLOGY_NAME_LIMIT:
        name = f"{table.split('_')[0]}_{without_repeated_words(table, stem)}"
    return name


def without_repeated_words(table, stem):
    words = table.split("_")
    for count in range(len(words), 0, -1):
        prefix = "_".join(words[:count]) + "_"
        if stem.startswith(prefix) and len(stem) > len(prefix):
            return stem[len(prefix):]
    return stem
