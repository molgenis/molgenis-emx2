from __future__ import annotations

import csv
import io
import json
import re
from dataclasses import dataclass

HEADER = (
    "tableName", "tableType", "columnName", "columnType", "key", "required",
    "refTable", "refBack", "refLabel", "validation", "visible", "label", "description", "profiles",
)
CHOICES = ("SINGLE_CHOICE", "MULTI_CHOICE")
REF_LABEL = "${username}"
PART = re.compile(r"^(\S+?)(!=|=)(\S.*)$")


ASSIGNMENT_COLUMNS = (
    ("participant", "ref", "Participants", "1"),
    ("country", "string", "", ""),
    ("status", "string", "", ""),
    ("availability date", "date", "", ""),
    ("due date", "date", "", ""),
    ("entered by", "ref", "Participants", ""),
    ("start date", "date", "", ""),
    ("end date", "date", "", ""),
    ("current group", "string", "", ""),
)
PARTICIPANT_COLUMNS = (
    ("username", "string", "", "", "1"),
    ("status", "string", "", "", ""),
    ("role", "ontology", "Roles", "", ""),
    ("center", "ontology", "Clinical centers", "", ""),
    ("country", "string", "", "", ""),
    ("preferred language", "string", "", "", ""),
    ("samples", "refback", "Samples", "participant", ""),
    ("relatives", "refback", "Relatives", "participant", ""),
)
SAMPLE_COLUMNS = (
    ("participant", "ref", "Participants", "", "1"),
    ("ordering", "int", "", "", "1"),
    ("code", "string", "", "", ""),
    ("status", "string", "", "", ""),
    ("registration date", "date", "", "", ""),
)
RELATIVE_COLUMNS = (
    ("participant", "ref", "Participants", "", "1"),
    ("relative", "ref", "Participants", "", "1"),
    ("kinship", "string", "", "", ""),
)


class ConversionError(Exception):
    pass


class Titles(dict):
    def __missing__(self, key):
        kind, code, field = key
        raise ConversionError(f"{code}: no English {field} for the {kind}")


@dataclass(frozen=True)
class Column:
    table: str
    name: str
    kind: str
    ontology: str
    required: bool
    condition: tuple


@dataclass(frozen=True)
class Model:
    rows: list
    terms: dict
    columns: dict


def row(**values):
    return {h: values.get(h, "") for h in HEADER}


def identifier(name):
    return name[:1].lower() + name[1:]


def num(value):
    return str(int(float(value))) if float(value).is_integer() else str(float(value))


def month_year(value):
    month, year = value.split("/")
    return year, month


RULES = {
    "INTEGER": ("NUMERIC", {"min", "max"}, set()),
    "DECIMAL": ("NUMERIC", {"min", "max"}, {"maxDecimals"}),
    "YEAR": ("DATETIME", {"min", "max"}, set()),
    "MONTH_YEAR": ("DATETIME", {"min", "max"}, set()),
    "TIME": ("DATETIME", set(), set()),
    "SCALE": ("MULTI_CHOICE", {"min"}, set()),
}


def parse_rule(question):
    code = question["code"]
    try:
        rule = json.loads(question["rule"])
        kind = rule.pop("type")
        question_type, required, optional = RULES[kind]
    except (ValueError, KeyError, AttributeError):
        raise ConversionError(f"{code}: unknown rule {question['rule']!r}")
    keys = set(rule)
    if question["type"] != question_type or not required <= keys <= required | optional:
        raise ConversionError(f"{code}: rule {kind} does not fit a {question['type']} question with {sorted(keys)}")
    bounds = [rule[k] for k in ("min", "max") if k in rule]
    if kind in ("INTEGER", "SCALE") and not all(float(b).is_integer() for b in bounds):
        raise ConversionError(f"{code}: rule {kind} needs whole bounds, got {bounds}")
    pattern = {"MONTH_YEAR": r"\d{2}/\d{4}", "YEAR": r"\d{4}"}.get(kind)
    if pattern and not all(re.fullmatch(pattern, b) for b in bounds):
        raise ConversionError(f"{code}: rule {kind} has bounds {bounds} in an unknown format")
    return kind, rule


def translate_rule(question, name):
    kind, rule = parse_rule(question)
    var = identifier(name)
    if kind in ("INTEGER", "DECIMAL"):
        low, high = num(rule["min"]), num(rule["max"])
        column_type, noun = ("int", "a whole number") if kind == "INTEGER" else ("decimal", "a number")
        return column_type, "", f"{var} >= {low} && {var} <= {high} || 'Enter {noun} from {low} to {high}'"
    if kind == "YEAR":
        low, high = rule["min"], rule["max"]
        return "int", "", f"{var} >= {low} && {var} <= {high} || 'Enter a year from {low} to {high}'"
    if kind == "MONTH_YEAR":
        (low_y, low_m), (high_y, high_m) = month_year(rule["min"]), month_year(rule["max"])
        return (
            "date",
            "",
            f"{var} >= '{low_y}-{low_m}-01' && {var} <= '{high_y}-{high_m}-01' && {var}.endsWith('-01')"
            f" || 'Enter the first day of a month from {low_y}-{low_m} to {high_y}-{high_m}'",
        )
    return "int", " (minutes)", ""


def translate_choice(question, name):
    column_type = "ontology" if question["type"] == "SINGLE_CHOICE" else "ontology_array"
    if not question["rule"]:
        return column_type, ""
    kind, rule = parse_rule(question)
    var = identifier(name)
    low = num(rule["min"])
    return column_type, f"!{var}?.length || {var}.length >= {low} || 'Pick at least {low} options'"


def js_string(text, code):
    if re.search(r'[\\"`]|\$\{', text):
        raise ConversionError(f"{code}: label {text!r} cannot be written into an expression")
    return " + String.fromCharCode(39) + ".join(f"'{piece}'" for piece in text.split("'"))


@dataclass(frozen=True)
class Part:
    ref_code: str
    ref_type: str
    equal: bool
    value: str


def parse_part(code, part, by_code, options):
    match = PART.match(part)
    if not match:
        raise ConversionError(f"{code}: unknown condition shape {part!r}")
    ref_code, operator, value = match.groups()
    ref = by_code.get(ref_code)
    if ref is None:
        raise ConversionError(f"{code}: condition on unknown question {ref_code!r}")
    if ref["type"] in CHOICES:
        if value not in options[ref["id"]]:
            raise ConversionError(f"{code}: condition on unknown option {value!r}")
    elif ref["type"] == "NUMERIC":
        try:
            value = num(value)
        except ValueError:
            raise ConversionError(f"{code}: condition compares a number with {value!r}")
    else:
        raise ConversionError(f"{code}: condition on a {ref['type']} question")
    return Part(ref_code, ref["type"], operator == "=", value)


def render_part(code, table, part, titles):
    var = identifier(part.ref_code[len(table) + 1 :])
    if part.ref_type == "NUMERIC":
        return f"{var} {'==' if part.equal else '!='} {part.value}"
    literal = js_string(titles[("response_option", part.value, "title")], code)
    if part.ref_type == "SINGLE_CHOICE":
        return f"{var}?.name {'===' if part.equal else '!=='} {literal}"
    return f"{'' if part.equal else '!'}{var}?.some(o => o.name === {literal})"


def parse_condition(question, by_code, options):
    if not question["condition"]:
        return ()
    return tuple(
        parse_part(question["code"], part.strip(), by_code, options)
        for part in question["condition"].split("|")
    )


def render_condition(question, table, parts, titles):
    return " || ".join(render_part(question["code"], table, p, titles) for p in parts)


def ordered_questions(staging):
    groups = staging["questionnaire_groups"]
    questions = staging["questionnaire_question"]
    for questionnaire in sorted(staging["questionnaire"], key=lambda q: q["code"]):
        for group in sorted(
            (g for g in groups if g["questionnaire_id"] == questionnaire["id"]),
            key=lambda g: int(g["ordering"]),
        ):
            yield questionnaire, group, sorted(
                (q for q in questions if q["group_id"] == group["id"]),
                key=lambda q: int(q["ordering"]),
            )


def option_codes_by_question(staging):
    code_of = {o["id"]: o["code"] for o in staging["questionnaire_response_option"]}
    links = sorted(staging["questionnaire_resp_option_qst"], key=lambda l: int(l["ordering"]))
    codes = {}
    for link in links:
        codes.setdefault(link["question_id"], []).append(code_of[link["response_option_id"]])
    return {question_id: tuple(c) for question_id, c in codes.items()}


def build_model(staging):
    titles = Titles(
        {
            (r["entity_type"], r["entity_code"], r["field"]): r["text"]
            for r in staging["questionnaire_translation"]
            if r["language"] == "en"
        }
    )
    options = option_codes_by_question(staging)
    by_code = {q["code"]: q for q in staging["questionnaire_question"]}
    table_of_list = {}
    columns = {}
    terms = {}
    ontology_rows = []
    rows = []
    previous_table = None
    for questionnaire, group, questions in ordered_questions(staging):
        table = questionnaire["code"]
        if table != previous_table:
            rows.append(row(tableName=table))
            rows.extend(
                row(tableName=table, columnName=n, columnType=t, refTable=r, key=k, refLabel=REF_LABEL if t == "ref" else "")
                for n, t, r, k in ASSIGNMENT_COLUMNS
            )
            previous_table = table
        rows.append(
            row(
                tableName=table,
                columnName=titles[("group", group["code"], "title")],
                columnType="heading",
            )
        )
        for question in questions:
            code = question["code"]
            name = code[len(table) + 1 :]
            ref_table = ""
            if question["type"] in CHOICES:
                column_type, validation = translate_choice(question, name)
                label_suffix = ""
                codes = options[question["id"]]
                if codes not in table_of_list:
                    ref = f"{table.rsplit('_', 1)[-1]} {name} options"
                    table_of_list[codes] = ref
                    terms[ref] = [
                        {"order": n, "name": titles[("response_option", c, "title")], "code": c}
                        for n, c in enumerate(codes, 1)
                    ]
                    ontology_rows.append(row(tableName=ref, tableType="ONTOLOGIES"))
                ref_table = table_of_list[codes]
            else:
                column_type, label_suffix, validation = translate_rule(question, name)
            condition = parse_condition(question, by_code, options)
            visible = render_condition(question, table, condition, titles) if condition else ""
            if question["required"] not in ("true", "false"):
                raise ConversionError(f"{code}: required is {question['required']!r}")
            required = (visible or "true") if question["required"] == "true" else ""
            columns[code] = Column(
                table,
                name,
                question["type"] if question["type"] in CHOICES else parse_rule(question)[0],
                ref_table,
                question["required"] == "true",
                condition,
            )
            rows.append(
                row(
                    tableName=table,
                    columnName=name,
                    columnType=column_type,
                    required=required,
                    refTable=ref_table,
                    validation=validation,
                    visible=visible,
                    label=titles[("question", code, "title")] + label_suffix,
                    description=titles.get(("question", code, "description"), ""),
                )
            )
    questionnaires = sorted(q["code"] for q in staging["questionnaire"])
    terms["Roles"] = [
        {"order": n, "name": r["name"], "code": r["name"]} for n, r in enumerate(staging["roles"], 1)
    ]
    terms["Clinical centers"] = [
        {"order": n, "name": c["code"], "code": c["code"]}
        for n, c in enumerate(staging["clinical_center"], 1)
    ]
    fixed = [row(tableName=t, tableType="ONTOLOGIES") for t in ("Roles", "Clinical centers")]
    for table, spec in (("Participants", PARTICIPANT_COLUMNS), ("Samples", SAMPLE_COLUMNS), ("Relatives", RELATIVE_COLUMNS)):
        fixed.append(row(tableName=table))
        fixed.extend(
            row(tableName=table, columnName=n, columnType=t, refTable=r, refBack=b, key=k, refLabel=REF_LABEL if t == "ref" else "")
            for n, t, r, b, k in spec
        )
        if table == "Participants":
            fixed.extend(
                row(tableName=table, columnName=f"{q} answers", columnType="refback", refTable=q, refBack="participant")
                for q in questionnaires
            )
    return Model(fixed + ontology_rows + rows, terms, columns)


def to_csv(rows):
    out = io.StringIO()
    writer = csv.DictWriter(out, fieldnames=HEADER, lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    return out.getvalue()
