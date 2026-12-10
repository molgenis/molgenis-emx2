from __future__ import annotations

import csv
import io
import re
from collections import defaultdict
from dataclasses import dataclass

from intercept.model import ConversionError


@dataclass(frozen=True)
class Data:
    rows: dict
    report: list


def table_header(model, table):
    return [
        r["columnName"]
        for r in model.rows
        if r["tableName"] == table and r["columnName"] and r["columnType"] != "heading"
    ]


def holds(condition, answers):
    def part_holds(part):
        given = answers.get(part.ref_code, [])
        if part.ref_type == "NUMERIC":
            hit = any(float(g) == float(part.value) for g in given)
        else:
            hit = part.value in given
        return hit == part.equal

    return any(part_holds(p) for p in condition)


def to_number(code, kind, value):
    try:
        return float(value)
    except ValueError:
        raise ConversionError(f"{code}: {kind} answer {value!r} is not a number")


def convert_answer(code, column, raw, names):
    kind = column.kind
    if kind in ("MULTI_CHOICE", "SCALE"):
        return [name for option, name in names[column.ontology].items() if option in raw]
    if len(raw) != 1:
        raise ConversionError(f"{code}: {len(raw)} answers for a single-answer question")
    (value,) = raw
    if kind == "SINGLE_CHOICE":
        return names[column.ontology][value]
    if kind in ("INTEGER", "DECIMAL"):
        number = to_number(code, kind, value)
        if kind == "INTEGER" and not number.is_integer():
            raise ConversionError(f"{code}: INTEGER answer {value!r} is not integral")
        return int(number) if kind == "INTEGER" else value.strip()
    pattern = {"YEAR": r"(\d{4})", "MONTH_YEAR": r"(\d{2})/(\d{4})", "TIME": r"(\d{1,2}):(\d{2})"}[kind]
    match = re.fullmatch(pattern, value)
    if not match:
        raise ConversionError(f"{code}: {kind} answer {value!r} does not fit its format")
    if kind == "YEAR":
        return int(value)
    if kind == "MONTH_YEAR":
        return f"{match.group(2)}-{match.group(1)}-01"
    return int(match.group(1)) * 60 + int(match.group(2))


def draft_reason(assignment, model, table, answers):
    if assignment["status"] != "COMPLETED":
        return f"assignment status {assignment['status']}"
    missing = [
        c.name
        for code, c in model.columns.items()
        if c.table == table
        and c.required
        and (not c.condition or holds(c.condition, answers))
        and code not in answers
    ]
    return f"missing required: {', '.join(missing)}" if missing else ""


CENTER = re.compile(r"CC_([A-Z]{2})_\d{2}")


def country_of(code):
    match = CENTER.fullmatch(code)
    if not match:
        raise ConversionError(f"{code}: center code is not CC_<ISO>_NN")
    return match.group(1)


def build_data(staging, model):
    users = {u["id"]: u["username"] for u in staging["users"]}
    country = {c["id"]: country_of(c["code"]) for c in staging["clinical_center"]}
    user_country = {u["id"]: country[u["center_id"]] if u["center_id"] else "" for u in staging["users"]}
    question_code = {q["id"]: q["code"] for q in staging["questionnaire_question"]}
    option_code = {o["id"]: o["code"] for o in staging["questionnaire_response_option"]}
    questionnaire_code = {q["id"]: q["code"] for q in staging["questionnaire"]}
    group_code = {g["id"]: g["code"] for g in staging["questionnaire_groups"]}
    group_title = {
        t["entity_code"]: t["text"]
        for t in staging["questionnaire_translation"]
        if t["entity_type"] == "group" and t["field"] == "title" and t["language"] == "en"
    }
    names = {ontology: {t["code"]: t["name"] for t in terms} for ontology, terms in model.terms.items()}
    sessions = defaultdict(list)
    for session in staging["questionnaire_response_session"]:
        sessions[session["questionnaire_assignment_id"]].append(session)
    raw_answers = defaultdict(lambda: defaultdict(list))
    for response in staging["questionnaire_response"]:
        raw_answers[response["response_session_id"]][question_code[response["question_id"]]].append(
            option_code[response["response_option_id"]] if response["response_option_id"] else response["value"]
        )

    rows = {}
    report = []
    for assignment in sorted(staging["questionnaire_assignment"], key=lambda a: users[a["user_id"]]):
        table = questionnaire_code[assignment["questionnaire_id"]]
        found = sessions.get(assignment["id"], [])
        if len(found) > 1:
            raise ConversionError(f"assignment {assignment['id']}: {len(found)} sessions")
        row = {c: "" for c in table_header(model, table)}
        row.update(
            {
                "participant": users[assignment["user_id"]],
                "country": user_country[assignment["user_id"]],
                "status": assignment["status"],
                "availability date": assignment["availability_date"],
                "due date": assignment["due_date"],
            }
        )
        answers = {}
        if found:
            (session,) = found
            row.update(
                {
                    "entered by": users[session["insert_by_user_id"]],
                    "start date": session["start_date"],
                    "end date": session["end_date"],
                    "current group": group_title[group_code[session["current_group_id"]]]
                    if session["current_group_id"]
                    else "",
                }
            )
            answers = raw_answers[session["id"]]
        for code, raw in answers.items():
            column = model.columns[code]
            if column.condition and not holds(column.condition, answers):
                raise ConversionError(f"{code}: answered, but its condition is false")
            row[column.name] = convert_answer(code, column, raw, names)
        reason = draft_reason(assignment, model, table, answers)
        row["mg_draft"] = bool(reason)
        if reason:
            report.append({"kind": "draft", "table": table, "participant": row["participant"], "reason": reason, "rows": ""})
        rows.setdefault(table, []).append(row)

    rows.update(fixed_tables(staging, users, user_country))
    for table in sorted(rows):
        report.append({"kind": "count", "table": table, "participant": "", "reason": "", "rows": len(rows[table])})
    return Data(rows, report)


def fixed_tables(staging, users, user_country):
    roles = {r["id"]: r["name"] for r in staging["roles"]}
    centers = {c["id"]: c["code"] for c in staging["clinical_center"]}
    role_of = {}
    for link in staging["users_roles"]:
        if link["user_id"] in role_of:
            raise ConversionError(f"user {users[link['user_id']]}: more than one role")
        role_of[link["user_id"]] = roles[link["roles_id"]]
    return {
        "Participants": [
            {
                "username": u["username"],
                "status": u["status"],
                "role": role_of.get(u["id"], ""),
                "center": centers[u["center_id"]] if u["center_id"] else "",
                "country": user_country[u["id"]],
                "preferred language": u["preferred_language"],
            }
            for u in sorted(staging["users"], key=lambda u: u["username"])
        ],
        "Samples": sorted(
            (
                {
                    "participant": users[s["user_id"]],
                    "ordering": int(s["ordering"]),
                    "code": s["code"],
                    "status": s["status"],
                    "registration date": s["registration_date"],
                }
                for s in staging["sample"]
            ),
            key=lambda s: (s["participant"], s["ordering"]),
        ),
        "Relatives": sorted(
            (
                {"participant": users[r["proband_id"]], "relative": users[r["relative_id"]], "kinship": r["kinship"]}
                for r in staging["users_relatives"]
            ),
            key=lambda r: (r["participant"], r["relative"]),
        ),
    }


REPORT_HEADER = ("kind", "table", "participant", "reason", "rows")


def cell_text(value):
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, list):
        if any('"' in v for v in value):
            raise ConversionError(f"array element with a double quote: {value!r}")
        return ",".join(f'"{v}"' if "," in v else v for v in value)
    return str(value)


def split_array(text):
    parts, current, quoted = [], "", False
    for char in text:
        if char == '"':
            quoted = not quoted
        elif char == "," and not quoted:
            parts.append(current)
            current = ""
        else:
            current += char
    parts.append(current)
    return [p.strip() for p in parts if p.strip()]


def report_csv(report):
    out = io.StringIO()
    writer = csv.DictWriter(out, fieldnames=REPORT_HEADER, lineterminator="\n")
    writer.writeheader()
    writer.writerows(report)
    return out.getvalue()


def source_answers(staging, model):
    users = {u["id"]: u["username"] for u in staging["users"]}
    code_of = {q["id"]: q["code"] for q in staging["questionnaire_question"]}
    option_of = {o["id"]: o["code"] for o in staging["questionnaire_response_option"]}
    assignment_of = {s["id"]: s["questionnaire_assignment_id"] for s in staging["questionnaire_response_session"]}
    assignments = {a["id"]: a for a in staging["questionnaire_assignment"]}
    found = set()
    for response in staging["questionnaire_response"]:
        code = code_of[response["question_id"]]
        assignment = assignments[assignment_of[response["response_session_id"]]]
        raw = option_of[response["response_option_id"]] if response["response_option_id"] else response["value"]
        found.add((model.columns[code].table, users[assignment["user_id"]], code, normalise_source(model.columns[code].kind, raw)))
    return found


def normalise_source(kind, raw):
    if kind in ("INTEGER", "DECIMAL"):
        return repr(float(raw))
    if kind == "TIME":
        hours, minutes = raw.split(":")
        return f"{int(hours):02d}:{minutes}"
    return raw.strip()


def converted_answers(rows, model):
    code_of_name = {
        ontology: {name: option for option, name in names.items()}
        for ontology, names in (
            (o, {t["code"]: t["name"] for t in terms}) for o, terms in model.terms.items()
        )
    }
    found = set()
    for code, column in model.columns.items():
        for row in rows.get(column.table, []):
            value = row[column.name]
            if value == "" or value == []:
                continue
            for item in value if isinstance(value, list) else [value]:
                found.add((column.table, row["participant"], code, normalise_converted(column, item, code_of_name)))
    return found


def normalise_converted(column, value, code_of_name):
    if column.kind in ("SINGLE_CHOICE", "MULTI_CHOICE", "SCALE"):
        return code_of_name[column.ontology][value]
    if column.kind in ("INTEGER", "DECIMAL"):
        return repr(float(value))
    if column.kind == "MONTH_YEAR":
        year, month, _ = str(value).split("-")
        return f"{month}/{year}"
    if column.kind == "TIME":
        return f"{int(value) // 60:02d}:{int(value) % 60:02d}"
    return str(value)


def check_no_loss(staging, model, rows):
    source = source_answers(staging, model)
    converted = converted_answers(rows, model)
    return source - converted, converted - source
