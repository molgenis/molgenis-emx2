"""
Tests that the JSON type of a filter value follows the type of the filtered column.
"""

import pytest

from src.molgenis_emx2_pyclient.exceptions import NoSuchColumnException
from src.molgenis_emx2_pyclient.metadata import Schema
from src.molgenis_emx2_pyclient.utils import prepare_filter

SCHEMA = Schema(
    name="pet store",
    tables=[
        {
            "id": "Pet",
            "name": "Pet",
            "columns": [
                {"id": "subjectId", "name": "subjectId", "columnType": "STRING"},
                {"id": "weight", "name": "weight", "columnType": "DECIMAL"},
                {"id": "age", "name": "age", "columnType": "INT"},
                {"id": "vaccinated", "name": "vaccinated", "columnType": "BOOL"},
                {"id": "tags", "name": "tags", "columnType": "ONTOLOGY_ARRAY",
                 "refTableId": "Category"},
                {
                    "id": "category",
                    "name": "category",
                    "columnType": "REF",
                    "refTableId": "Category",
                },
            ],
        },
        {
            "id": "Category",
            "name": "Category",
            "columns": [
                {"id": "name", "name": "name", "columnType": "STRING"},
                {"id": "rank", "name": "rank", "columnType": "INT"},
                {"id": "score", "name": "score", "columnType": "DECIMAL"},
                {"id": "active", "name": "active", "columnType": "BOOL"},
                {"id": "ranks", "name": "ranks", "columnType": "INT_ARRAY"},
            ],
        },
    ],
)


@pytest.mark.parametrize(
    "expr, expected",
    [
        ("subjectId == 12345", {"subjectId": {"equals": "12345"}}),
        ("subjectId == 'abc'", {"subjectId": {"equals": "abc"}}),
        ("subjectId != 12345", {"subjectId": {"not_equals": "12345"}}),
        ("age == 7", {"age": {"equals": 7}}),
        ("weight == 5", {"weight": {"equals": 5.0}}),
        ("vaccinated == true", {"vaccinated": {"equals": True}}),
        ("age > 5", {"age": {"between": [6, None]}}),
        ("weight < 5", {"weight": {"between": [None, 5 - 0.0000001]}}),
        ("age between [2, 4]", {"age": {"between": [2, 4]}}),
        ("weight between [2, 4]", {"weight": {"between": [2.0, 4.0]}}),
        ("category == {'name': 'cat'}", {"category": {"equals": {"name": "cat"}}}),
        ("tags == [{'name': 'red'}, {'name': 'blue'}]",
         {"tags": {"equals": [{"name": "red"}, {"name": "blue"}]}}),
        ("category.name == 12345", {"category": {"name": {"equals": "12345"}}}),
        ("category.name != cat", {"category": {"name": {"not_equals": "cat"}}}),
        ("category.rank == 5", {"category": {"rank": {"equals": 5}}}),
        ("category.score == 5", {"category": {"score": {"equals": 5.0}}}),
        ("category.active == true", {"category": {"active": {"equals": True}}}),
        ("category.ranks == [1, 2]", {"category": {"ranks": {"equals": [1, 2]}}}),
    ],
)
def test_filter_value_type_follows_column_type(expr, expected):
    result = prepare_filter(expr, "Pet", SCHEMA)
    assert result == expected
    assert _types(result) == _types(expected)


def test_not_equals_on_ref_is_not_implemented():
    with pytest.raises(NotImplementedError):
        prepare_filter("category != cat", "Pet", SCHEMA)


def test_nested_filter_on_missing_column_raises():
    with pytest.raises(NoSuchColumnException):
        prepare_filter("category.nothing == 5", "Pet", SCHEMA)


def _types(value):
    if isinstance(value, dict):
        return {k: _types(v) for k, v in value.items()}
    if isinstance(value, list):
        return [_types(v) for v in value]
    return type(value)
