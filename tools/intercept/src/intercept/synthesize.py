from __future__ import annotations

import argparse
import csv
import datetime
import json
import random
import string
import sys
import uuid
from pathlib import Path

from intercept.data import holds
from intercept.model import CHOICES, ConversionError, build_model, option_codes_by_question

PARTICIPANT_TABLES = (
    "users", "users_roles", "users_relatives", "sample", "questionnaire_assignment",
    "questionnaire_response_session", "questionnaire_response",
)
FIELDS = {
    "users": ["id", "status", "username", "creation_date", "deactivation_date", "last_login_date", "center_id", "preferred_language"],
    "users_roles": ["user_id", "roles_id"],
    "users_relatives": ["id", "proband_id", "relative_id", "kinship", "creation_date", "update_date"],
    "sample": ["id", "user_id", "code", "ordering", "status", "registration_date", "creation_date", "update_date"],
    "questionnaire_assignment": ["id", "user_id", "questionnaire_id", "status", "availability_date", "due_date", "creation_date", "update_date", "ordering"],
    "questionnaire_response_session": ["id", "questionnaire_assignment_id", "insert_by_user_id", "current_group_id", "start_date", "end_date", "creation_date", "update_date"],
    "questionnaire_response": ["id", "response_session_id", "question_id", "response_option_id", "value", "creation_date", "update_date"],
}
KINSHIP = (("SON", "PARENT"), ("DAUGHTER", "PARENT"), ("SIBLING", "SIBLING"), ("SISTER", "SISTER"), ("BROTHER", "BROTHER"))


def read_tables(directory):
    tables = {}
    for path in sorted(Path(directory).glob("*.csv")):
        if path.stem not in PARTICIPANT_TABLES:
            with open(path, newline="", encoding="utf-8") as f:
                reader = csv.DictReader(f)
                tables[path.stem] = (reader.fieldnames, list(reader))
    return tables


def write_tables(directory, tables):
    for name, (fields, rows) in tables.items():
        with open(Path(directory) / f"{name}.csv", "w", newline="", encoding="utf-8") as f:
            writer = csv.DictWriter(f, fieldnames=fields, lineterminator="\n")
            writer.writeheader()
            writer.writerows(rows)


class Maker:
    def __init__(self, seed):
        self.rng = random.Random(seed)

    def uuid(self):
        return str(uuid.UUID(int=self.rng.getrandbits(128), version=4))

    def date(self, low, high):
        start = datetime.date(2025, 8, 1)
        return start + datetime.timedelta(days=self.rng.randint(low, high))

    def stamp(self, day):
        return f"{day} {self.rng.randint(7, 18):02d}:{self.rng.randint(0, 59):02d}:{self.rng.randint(0, 59):02d}.{self.rng.randint(0, 999999):06d}"

    def sample_code(self):
        if self.rng.random() < 0.2:
            return ""
        if self.rng.random() < 0.5:
            return "".join(self.rng.choice(string.digits) for _ in range(10))
        letters = lambda n: "".join(self.rng.choice(string.ascii_uppercase) for _ in range(n))
        return f"{letters(2)}-{letters(4)}-{self.rng.randint(10, 99)}"


def row(fields, **values):
    return {f: values.get(f, "") for f in fields}


def synthesize(directory, *, seed, families, lone_probands, staff, questionnaire_of_role):
    tables = read_tables(directory)
    staging = {name: rows for name, (_, rows) in tables.items()}
    maker = Maker(seed)
    rng = maker.rng
    model = build_model(staging)
    fields = FIELDS

    role_id = {r["name"]: r["id"] for r in staging["roles"]}
    questionnaires = {q["code"]: q for q in staging["questionnaire"]}
    centers = sorted(staging["clinical_center"], key=lambda c: c["code"])
    shuffled = rng.sample(centers, len(centers))

    users, roles, links, samples = [], [], [], []
    counter = [0]

    def new_user(role, prefix, center):
        counter[0] += 1
        iso = center["code"].split("_")[1]
        name = f"{prefix.format(iso)}S{counter[0]:03d}"
        user = row(
            fields["users"], id=maker.uuid(), status="0", username=name,
            creation_date=maker.stamp(maker.date(0, 20)), center_id=center["id"],
            preferred_language=rng.choice(["", "", "en"]),
        )
        users.append((user, role))
        roles.append(row(fields["users_roles"], user_id=user["id"], roles_id=role_id[role]))
        return user

    for index in range(families + lone_probands):
        center = shuffled[index % len(shuffled)]
        proband = new_user("PROBAND", "{}_P_", center)
        if index < families:
            for _ in range(2 if index % 3 == 0 else 1):
                relative = new_user("PATIENT", "{}_F_", center)
                kind, inverse = rng.choice(KINSHIP)
                for a, b, k in ((proband, relative, kind), (relative, proband, inverse)):
                    links.append(row(fields["users_relatives"], id=maker.uuid(), proband_id=a["id"], relative_id=b["id"], kinship=k, creation_date=maker.stamp(maker.date(20, 40))))
    for _ in range(staff):
        new_user("HCP", "STAFF_", centers[0])
    staff_ids = [u["id"] for u, role in users if role == "HCP"]

    for user, role in users:
        if role == "HCP":
            continue
        for order in range(1, rng.randint(2, 8) + 1):
            day = maker.date(30, 80)
            samples.append(row(fields["sample"], id=maker.uuid(), user_id=user["id"], code=maker.sample_code(), ordering=str(order), registration_date=str(day), creation_date=maker.stamp(day)))

    respondents = [(u, r) for u, r in users if r != "HCP"]
    order = rng.sample(range(len(respondents)), len(respondents))
    n = len(respondents)
    active = set(order[: round(n * 0.15)])
    ready = set(order[round(n * 0.15) : round(n * 0.15) + max(2, round(n * 0.05))])
    incomplete = set(order[len(active) + len(ready) : len(active) + len(ready) + max(1, round(n * 0.07))])

    by_code = {q["code"]: q for q in staging["questionnaire_question"]}
    options = option_codes_by_question(staging)
    referenced = {p.ref_code for c in model.columns.values() for p in c.condition}
    groups = {}
    for g in staging["questionnaire_groups"]:
        groups.setdefault(g["questionnaire_id"], []).append(g)
    group_of_question = {q["id"]: q["group_id"] for q in staging["questionnaire_question"]}

    assignments, sessions, responses = [], [], []
    ranks = {}
    for position, (user, role) in enumerate(respondents):
        table = questionnaire_of_role[role]
        questionnaire = questionnaires[table]
        status = "ACTIVE" if position in active else "READY" if position in ready else "COMPLETED"
        available = maker.date(0, 60)
        assignment = row(
            fields["questionnaire_assignment"], id=maker.uuid(), user_id=user["id"], questionnaire_id=questionnaire["id"],
            status=status, availability_date=str(available), due_date=str(available + datetime.timedelta(days=60)),
            creation_date=maker.stamp(available), ordering="0",
        )
        assignments.append(assignment)
        if status == "READY":
            continue
        skip = None
        if position in incomplete:
            skip = rng.choice([c for c, col in model.columns.items() if col.table == table and col.required and not col.condition and c not in referenced])
        columns = [(c, col) for c, col in model.columns.items() if col.table == table]
        limit = len(columns) if status == "COMPLETED" else rng.randint(1, len(columns))
        ordered_groups = sorted(groups[questionnaire["id"]], key=lambda g: int(g["ordering"]))
        answers = {}
        for code, col in columns[:limit]:
            if code == skip or (col.condition and not holds(col.condition, answers)):
                continue
            if not col.required and rng.random() < 0.15:
                continue
            answers[code] = generate(rng, col, by_code[code], options, ranks)
        start = available + datetime.timedelta(days=rng.randint(1, 20))
        last_group = group_of_question[by_code[columns[limit - 1][0]]["id"]]
        session = row(
            fields["questionnaire_response_session"], id=maker.uuid(), questionnaire_assignment_id=assignment["id"],
            insert_by_user_id=user["id"] if rng.random() < 0.6 else rng.choice(staff_ids),
            current_group_id=ordered_groups[-1]["id"] if status == "COMPLETED" else last_group,
            start_date=str(start), end_date=str(start) if status == "COMPLETED" else "",
            creation_date=maker.stamp(start), update_date=maker.stamp(start),
        )
        sessions.append(session)
        for code, raw in answers.items():
            for value in raw:
                is_option = by_code[code]["type"] in CHOICES
                responses.append(row(
                    fields["questionnaire_response"], id=maker.uuid(), response_session_id=session["id"],
                    question_id=by_code[code]["id"],
                    response_option_id=option_id(staging, value) if is_option else "",
                    value="" if is_option else value, creation_date=session["creation_date"], update_date=session["update_date"],
                ))

    tables.update(
        {
            "users": (fields["users"], [u for u, _ in users]),
            "users_roles": (fields["users_roles"], roles),
            "users_relatives": (fields["users_relatives"], links),
            "sample": (fields["sample"], samples),
            "questionnaire_assignment": (fields["questionnaire_assignment"], assignments),
            "questionnaire_response_session": (fields["questionnaire_response_session"], sessions),
            "questionnaire_response": (fields["questionnaire_response"], responses),
        }
    )
    write_tables(directory, tables)


def option_id(staging, code):
    return next(o["id"] for o in staging["questionnaire_response_option"] if o["code"] == code)


MANY_OPTIONS = 8


def ranked(rng, ranks, question, pool):
    if question["id"] not in ranks:
        ranks[question["id"]] = rng.sample(pool, len(pool))
    return ranks[question["id"]]


def pick(rng, ordered, count):
    keys = {option: rng.random() ** (1 / (1 / (rank + 1) ** 2)) for rank, option in enumerate(ordered)}
    return sorted(keys, key=keys.get, reverse=True)[:count]


def generate(rng, column, question, options, ranks):
    rule = json.loads(question["rule"]) if question["rule"] else {}
    kind = column.kind
    if kind in CHOICES:
        pool = options[question["id"]]
        many = len(pool) >= MANY_OPTIONS
        ordered = ranked(rng, ranks, question, pool) if many else pool
        if kind == "SINGLE_CHOICE":
            return pick(rng, ordered, 1) if many else [rng.choice(pool)]
        low = int(rule.get("min", 1))
        count = rng.randint(min(low, len(pool)), min(max(low, 3), len(pool)))
        return pick(rng, ordered, count) if many else rng.sample(pool, count)
    if kind == "INTEGER":
        return [f"{rng.randint(int(rule['min']), int(rule['max']))}.0"]
    if kind == "DECIMAL":
        return [str(round(rng.uniform(rule["min"], rule["max"]), 1))]
    if kind == "YEAR":
        return [str(rng.randint(int(rule["min"]), int(rule["max"])))]
    if kind == "MONTH_YEAR":
        index = lambda s: int(s[3:]) * 12 + int(s[:2]) - 1
        chosen = rng.randint(index(rule["min"]), index(rule["max"]))
        return [f"{chosen % 12 + 1:02d}/{chosen // 12:04d}"]
    if kind == "TIME":
        return [f"{rng.randint(0, 23):02d}:{rng.randint(0, 59):02d}"]
    raise ConversionError(f"{question['code']}: cannot invent an answer of kind {kind}")


def main(argv=None):
    parser = argparse.ArgumentParser(prog="intercept.synthesize")
    parser.add_argument("directory", help="folder with the definition tables; the participant tables are written beside them")
    parser.add_argument("--seed", type=int, required=True)
    parser.add_argument("--families", type=int, required=True)
    parser.add_argument("--lone-probands", type=int, required=True)
    parser.add_argument("--staff", type=int, required=True)
    parser.add_argument("--questionnaire", action="append", required=True, metavar="ROLE=CODE")
    args = parser.parse_args(argv)
    synthesize(
        args.directory, seed=args.seed, families=args.families, lone_probands=args.lone_probands,
        staff=args.staff, questionnaire_of_role=dict(item.split("=", 1) for item in args.questionnaire),
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
