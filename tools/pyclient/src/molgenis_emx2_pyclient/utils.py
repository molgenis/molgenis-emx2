"""
Utility functions for the Molgenis EMX2 Pyclient package
"""

import csv
import io
import json
import logging
import math
import pathlib
from io import BytesIO

import pandas as pd
from requests import Response

from .constants import (
    BOOL,
    CHECKBOX,
    DATE,
    DATETIME,
    DECIMAL,
    INT,
    LONG,
    MULTISELECT,
    STRING,
)
from .exceptions import (
    GraphQLException,
    InvalidTokenException,
    NonExistentTemplateException,
    NoSuchColumnException,
    NoSuchSchemaException,
    PermissionDeniedException,
    PyclientException,
    ReferenceException,
    ServerNotFoundError,
    ServiceUnavailableError,
)
from .metadata import Schema, Table

log = logging.getLogger("Molgenis EMX2 Pyclient")


def read_file(file_path: str | pathlib.Path) -> str:
    """Reads and imports data from a file.

    :param file_path: path to a data file
    :type file_path: str
    :returns: data in string format
    :rtype: str
    """
    with open(file_path, mode="r", encoding="utf-8") as stream:
        data = stream.read()
        stream.close()
    return data


def parse_nested_pkeys(pkeys: list) -> str:
    """Converts a list of primary keys and nested primary keys to a string
    suitable for inclusion in a GraphQL query.
    """
    converted_pkeys = []
    for pk in pkeys:
        if isinstance(pk, str):
            converted_pkeys.append(pk)
        elif isinstance(pk, dict):
            for nested_key, nested_values in pk.items():
                converted_pkeys.append(nested_key)
                converted_pkeys.append("{")
                if isinstance(nested_values, str):
                    converted_pkeys.append(nested_values)
                else:
                    converted_pkeys.append(parse_nested_pkeys(nested_values).strip())
                converted_pkeys.append("}")
        else:
            logging.warning("Unexpected data type encountered: %s.", type(pk))

    return " ".join(converted_pkeys)


def convert_dtypes(table_meta: Table) -> dict:
    """Converts a table's column types to a dictionary of pandas dtypes"""

    type_map = {
        STRING: "string",
        INT: "Int64",
        LONG: "Int64",
        DECIMAL: "Float64",
        BOOL: "boolean",
    }

    dtypes = {}
    for col in table_meta.columns:
        dtypes[col.name] = type_map.get(col.get("columnType"), "object")

    return dtypes


def prepare_filter(expr: str | None, _table: str, schema_meta: Schema) -> dict | None:
    """Prepares a GraphQL filter based on the expression passed into `get`."""
    if expr in [None, ""]:
        return None
    statements = expr.split(" and ")
    _filter = {}
    for stmt in statements:
        if "==" in stmt:
            _filter.update(**prepare_equals_filter(stmt, _table, schema_meta))
        elif ">" in stmt:
            _filter.update(**prepare_greater_filter(stmt, _table, schema_meta))
        elif "<" in stmt:
            _filter.update(**prepare_smaller_filter(stmt, _table, schema_meta))
        elif "!=" in stmt:
            _filter.update(**prepare_not_equals_filter(stmt, _table, schema_meta))
        elif "between" in stmt:
            _filter.update(**prepare_between_filter(stmt, _table, schema_meta))
        else:
            raise ValueError(
                f"Cannot process statement {stmt!r},"
                f" ensure specifying one of the operators"
                f" '==', '>', '<', '!=', 'between' "
                f"in your statement."
            )
    return _filter


def prepare_equals_filter(stmt: str, _table: str, schema_meta: Schema) -> dict:
    """Prepares the filter part if the statement filters on equality."""
    _col = stmt.split("==")[0].strip()
    _val = stmt.split("==")[1].strip()

    col_id = "".join(_col.split("`"))

    if "." in col_id:
        return prepare_nested_filter(col_id, _val, "equals", _table, schema_meta)

    col = schema_meta.get_table(by="name", value=_table).get_column(
        by="id", value=col_id
    )
    val = convert_filter_value(_val, col.get("columnType"))

    return {col.id: {"equals": val}}


def prepare_greater_filter(stmt: str, _table: str, schema_meta: Schema) -> dict:
    """Prepares the filter part if the statement filters on greater than."""
    exclusive = "=" not in stmt
    stmt = stmt.replace("=", "")

    _col = stmt.split(">")[0].strip()
    _val = stmt.split(">")[1].strip()

    col_id = "".join(_col.split("`"))

    col = schema_meta.get_table(by="name", value=_table).get_column(
        by="id", value=col_id
    )

    val = None
    match col.get("columnType"):
        case "INT":
            val = int(_val) + 1 * exclusive
        case "LONG":
            val = int(_val) + 1 * exclusive
        case "DECIMAL":
            val = float(_val) + 0.0000001 * exclusive
        case _:
            raise NotImplementedError(
                f"Cannot perform filter '>' on column with type"
                f" {col.get('columnType')}."
            )

    return {col.id: {"between": [val, None]}}


def prepare_smaller_filter(stmt: str, _table: str, schema_meta: Schema) -> dict:
    """Prepares the filter part if the statement filters on greater than."""
    exclusive = "=" not in stmt
    stmt = stmt.replace("=", "")

    _col = stmt.split("<")[0].strip()
    _val = stmt.split("<")[1].strip()

    col_id = "".join(_col.split("`"))

    col = schema_meta.get_table(by="name", value=_table).get_column(
        by="id", value=col_id
    )

    val = None
    match col.get("columnType"):
        case "INT":
            val = int(_val) - 1 * exclusive
        case "LONG":
            val = int(_val) - 1 * exclusive
        case "DECIMAL":
            val = float(_val) - 0.0000001 * exclusive
        case _:
            raise NotImplementedError(
                f"Cannot perform filter '<' on column with type"
                f" {col.get('columnType')}."
            )

    return {col.id: {"between": [None, val]}}


def prepare_not_equals_filter(stmt: str, _table: str, schema_meta: Schema) -> dict:
    """Prepares the filter part if the statement filters on greater than."""
    _col = stmt.split("!=")[0].strip()
    _val = stmt.split("!=")[1].strip()

    col_id = "".join(_col.split("`"))

    if "." in col_id:
        return prepare_nested_filter(col_id, _val, "not_equals", _table, schema_meta)

    col = schema_meta.get_table(by="name", value=_table).get_column(
        by="id", value=col_id
    )

    col_type = col.get("columnType")
    if col_type in ("RADIO", "REF", "REF_ARRAY", "ONTOLOGY", "ONTOLOGY_ARRAY"):
        raise NotImplementedError(
            f"The filter '!=' is not implemented for columns of type"
            f" {col_type!r}."
        )
    val = convert_filter_value(_val, col_type)

    return {col.id: {"not_equals": val}}


def prepare_between_filter(stmt: str, _table: str, schema_meta: Schema) -> dict:
    """Prepares the filter part if values between a certain range are requested."""
    stmt.replace("=", "")
    _col = stmt.split("between")[0].strip()
    _val = stmt.split("between")[1].strip()

    try:
        val = json.loads(_val)
    except json.decoder.JSONDecodeError as exc:
        msg = (
            "To filter on values between a and b, supply them as a list,"
            " [a, b]. Ensure the values for a and b are numeric."
        )
        raise ValueError(msg) from exc
    col_id = "".join(_col.split("`"))

    col = schema_meta.get_table(by="name", value=_table).get_column(
        by="id", value=col_id
    )
    if (col_type := col.get("columnType")) not in [
        "LONG",
        "INT",
        "DECIMAL",
        "NON_NEGATIVE_INT",
    ]:
        raise NotImplementedError(
            f"The filter 'between' is not implemented for columns of type"
            f" {col_type!r}."
        )

    return {col.id: {"between": [convert_filter_value(v, col_type) for v in val]}}


def prepare_nested_filter(
    columns: str, value: str, comparison: str, _table: str, schema_meta: Schema
) -> dict:
    """Prepares a filter on a column referencing a column in another table."""
    segments = columns.split(".")
    col_type = nested_column_type(segments, _table, schema_meta)
    _filter = {}
    current = _filter
    for segment in segments[:-1]:
        current[segment] = {}
        current = current[segment]
    current[segments[-1]] = {comparison: convert_filter_value(value, col_type)}
    return _filter


def nested_column_type(segments: list, _table: str, schema_meta: Schema) -> str | None:
    """Follows the refTable chain of the segments, returns the type of the last column.
    Returns None if the chain leaves the schema, so the value stays a string."""
    table = schema_meta.get_table(by="name", value=_table)
    col = None
    for segment in segments:
        if table is None:
            return None
        col = table.get_column(by="id", value=segment)
        ref_tables = schema_meta.get_tables(by="id", value=col.get("refTableId"))
        table = ref_tables[0] if ref_tables else None
    return col.get("columnType")


def convert_filter_value(raw, col_type: str | None):
    """Converts a raw filter value to the JSON type of the column it filters on."""
    if isinstance(raw, str) and raw.strip().startswith("["):
        items = json.loads(raw.strip().replace("'", '"'))
        return [
            item if isinstance(item, dict) else convert_filter_value(item, col_type)
            for item in items
        ]
    text = "".join(str(raw).split("`")).strip()
    if len(text) > 1 and text[0] == text[-1] and text[0] in "'\"":
        text = text[1:-1]
    if text.startswith("{"):
        return json.loads(text.replace("'", '"'))
    base_type = (col_type or "").removesuffix("_ARRAY")
    match base_type:
        case "INT" | "NON_NEGATIVE_INT" | "LONG":
            return int(text)
        case "DECIMAL":
            return float(text)
        case "BOOL":
            return text.lower() == "true"
        case _:
            return text


def format_optional_params(**kwargs):
    """Parses optional keyword arguments to GraphQL query format."""
    args = {key: value for key, value in kwargs.items() if key not in ("self", None)}
    if "name" in args.keys():
        args["name"] = args.pop("name")
    if "include_demo_data" in args.keys():
        args["includeDemoData"] = args.pop("include_demo_data")
    if "parent_job" in args.keys():
        args["parentJob"] = args.pop("parent_job")
    return args


def prep_data_or_file(
    file_path: str | pathlib.Path | None = None, data: list | pd.DataFrame | None = None
) -> str | None:
    """
    Prepares the data from memory or loaded from disk for addition or
    deletion action.

    :param file_path: path to the file to be prepared
    :type file_path: str
    :param data: data to be prepared
    :type data: list

    :returns: prepared data in dataframe format
    :rtype: pd.DataFrame
    """

    if file_path is not None:
        return read_file(file_path=file_path)

    if data is not None:
        return data_to_csv(data)

    message = "No data to import. Specify a file location or a dataset."
    log.error(message)
    raise FileNotFoundError(message)


def data_to_csv(
    data: list[dict] | pd.DataFrame, filename: str | pathlib.Path | None = None
) -> str | None:
    """Converts DataFrame or list of dictionaries to EMX2-format CSV

    :param data: input data, in the form of a Molgenis table
    :param filename: when supplied, output to specified file rather than
    returning a string

    :returns: a string containing CSV-formatted content, or nothing when
    exporting to file
    """

    if isinstance(data, pd.DataFrame):
        data_for_csv = data.copy()  # Do not modify the original data
        object_columns = data_for_csv.select_dtypes(
            include=["object", "string"]
        ).columns
        data_for_csv[object_columns] = data[object_columns].map(array_to_csv_string)
        if filename:
            data_for_csv.to_csv(
                path_or_buf=filename, index=False, quoting=csv.QUOTE_NONNUMERIC
            )
            return None
        return data_for_csv.to_csv(index=False, quoting=csv.QUOTE_NONNUMERIC)

    if filename:
        target = open(filename, mode="w", encoding="utf-8", newline="")
    else:
        target = io.StringIO("")
    with target:
        # Get column names and write header row
        columns = {column for row in data for column in row}
        writer = csv.DictWriter(target, fieldnames=columns, dialect=csv.excel)
        writer.writeheader()
        for row in data:
            if not isinstance(row, dict):
                raise ValueError(
                    f"Cannot prepare row {row!r}." f" Supply a list of dictionaries."
                )
            cleaned_row = {}
            for k, v in row.items():
                # Replace 'nan' with 'None'
                if isinstance(v, float) and math.isnan(v):
                    cleaned_row[k] = None
                # Replace 'NaT' with 'None'
                elif isinstance(v, pd.api.typing.NaTType):
                    cleaned_row[k] = None
                # Convert lists to CSV-formatted strings
                elif isinstance(v, list):
                    cleaned_row[k] = array_to_csv_string(v)
                else:
                    cleaned_row[k] = v
            writer.writerow(cleaned_row)
        if isinstance(target, io.StringIO):
            return target.getvalue()
        return None


def check_schema(
    schema: str | None, default_schema: str | None, schema_names: list[str]
):
    """Checks whether the schema used for this action exists."""
    if schema is not None:
        if schema in schema_names:
            return schema
        raise NoSuchSchemaException(f"Schema {schema!r} not available.")
    if default_schema is None:
        raise NoSuchSchemaException("Select an existing schema for this operation.")
    return default_schema


def csv_string_to_array(csv_string: str) -> list:
    """Converts EMX2 array type strings to a list."""
    if pd.notna(csv_string):
        with io.StringIO(csv_string) as in_string:
            reader = csv.reader(in_string, dialect=csv.excel)
            return next(reader)
    else:
        return []


def array_to_csv_string(array: list | str) -> str:
    """
    Converts a list to a string suitable for output
    to an EMX2 value of type *_ARRAY, through the CSV API.
    """
    if isinstance(array, list):
        with io.StringIO() as csv_string:
            writer = csv.writer(csv_string, dialect=csv.excel)
            writer.writerow(array)
            return csv_string.getvalue().strip()
    else:
        return array


def validate_graphql_response(
    response, mutation: str | None = None, fallback_error_message: str | None = None
):
    """Validates a GraphQL response and prints the appropriate message.

    :param response: a graphql response from the server
    :type response: requests.Response
    :param mutation: the name of the graphql mutation executed, optional
    :type mutation: str
    :param fallback_error_message: a fallback error message, optional
    :type fallback_error_message: str

    :returns: a success or error message
    :rtype: string
    """

    if response.status_code == 503:
        raise ServiceUnavailableError(
            f"Server with url {response.url!r} (temporarily) unavailable."
        )
    if response.status_code == 404:
        raise ServerNotFoundError(f"Server with url {response.url!r} not found.")
    if response.status_code == 400:
        if "Invalid token or token expired" in response.text:
            raise InvalidTokenException("Invalid token or token expired.")
        if "permission denied" in response.text:
            raise PermissionDeniedException("Transaction failed:" " permission denied.")
        if "Graphql API error" in response.text:
            msg = response.json().get("errors", [])[0].get("message")
            log.error(msg)
            raise GraphQLException(msg)
        if "violates foreign key constraint" in response.text:
            msg = response.json().get("errors", [])[0].get("message", "")
            log.error(msg)
            raise ReferenceException(msg)
        if "Cannot create schema from template" in response.text:
            msg = response.json().get("errors", [])[0].get("message", "")
            log.error(msg)
            raise NonExistentTemplateException("Selected template does not exist.")
        if "Field 'members' in type 'MolgenisSchema' is undefined" in response.text:
            msg = response.json().get("errors", [])[0].get("message")
            log.error(msg)
            raise PermissionDeniedException("Cannot access members on this schema.")

        msg = response.json().get("errors", [])[0].get("message", "")
        log.error(msg)
        raise PyclientException(
            "An unknown error occurred when trying to reach" " this server."
        )

    if response.request.method == "GET":
        return

    if response.status_code == 200:
        return

    response_json = response.json()
    response_keys = response_json.keys()
    if "errors" not in response_keys and "data" not in response_keys:
        message = fallback_error_message
        log.error(message)

    elif "errors" in response_keys:
        message = response_json.get("errors")[0].get("message")
        if "permission denied" in message:
            log.error("Insufficient permissions for this operations.")
            raise PermissionDeniedException(
                "Insufficient permissions for" " this operations."
            )
        if "AvailableDataModels" in message:
            log.error("Selected template does not exist.")
            raise NonExistentTemplateException("Selected template does not exist.")
        log.error(message)
        raise GraphQLException(message)

    elif mutation is not None:
        if response_json.get("data").get(mutation).get("status") == "SUCCESS":
            message = response_json.get("data").get(mutation).get("message")
            log.info(message)
        else:
            message = f"Failed to validate response for {mutation!r}"
            log.error(message)


def response_to_dataframe(
    response: Response,
    table: Table,
    columns: list[str] | None = None,
    parse_arrays: bool = False,
) -> pd.DataFrame:
    """Parses the response of a CSV query to pandas DataFrame format."""

    response_columns = pd.read_csv(BytesIO(response.content), nrows=0).columns
    dtypes = {c: t for (c, t) in convert_dtypes(table).items() if c in response_columns}

    bool_columns = [c for (c, t) in dtypes.items() if t == "boolean"]
    date_columns = [
        c.name
        for c in table.columns
        if c.get("columnType") in (DATE, DATETIME) and c.name in response_columns
    ]
    response_data = pd.read_csv(
        BytesIO(response.content),
        keep_default_na=False,
        na_values=[""],
        dtype=dtypes,
        parse_dates=date_columns,
        dialect=csv.excel(),
    )
    response_data[bool_columns] = response_data[bool_columns].replace(
        {"true": True, "false": False}
    )
    if parse_arrays:
        array_columns = [
            c.name
            for c in table.columns
            if (
                c.get("columnType").endswith("_ARRAY")
                or c.get("columnType") in (CHECKBOX, MULTISELECT)
            )
            and c.name in response_columns
        ]
        response_data[array_columns] = response_data[array_columns].map(
            csv_string_to_array
        )
    response_data = response_data.astype(dtypes)

    if columns:
        try:
            response_data = response_data[columns]
        except KeyError as e:
            if e.args[0].startswith("None of [Index(['"):
                missing_cols = e.args[0].split("None of [Index([")[1].split("]")[0]
                msg = f"Columns {missing_cols} not found."
            elif "not in index" in e.args[0]:
                msg = f"Columns {e.args[0]}"
            else:
                msg = (
                    f"Columns {e.args[0].split('Index(')[1].split(', dtype')}"
                    f" not in index."
                )
            raise NoSuchColumnException(msg) from e
        response_data = response_data.drop_duplicates(keep="first").reset_index(
            drop=True
        )

    return response_data
