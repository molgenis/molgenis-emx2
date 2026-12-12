from __future__ import annotations

from collections import namedtuple

HEADER = ("tableName", "tableType", "columnName", "columnType", "key", "required", "refTable", "refBack", "semantics", "computed", "label", "description")

Term = namedtuple("Term", "ontology concept")


class ConversionError(Exception):
    pass


def model_row(**values):
    return {h: values.get(h, "") for h in HEADER}


def array_cell(values):
    return ",".join(f'"{v}"' if "," in v else v for v in values)
