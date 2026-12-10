import csv
import json
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from intercept.data import build_data  # noqa: E402
from intercept.model import CHOICES, RULES, build_model  # noqa: E402

DEMO = ROOT / "data" / "_demodata" / "applications" / "intercept_staging"
MODEL = ROOT / "data" / "_models" / "specific" / "InterceptStaging.csv"


def read(path):
    with open(path, newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


@pytest.fixture(scope="module")
def staging():
    return {path.stem: read(path) for path in sorted(DEMO.glob("*.csv"))}


def test_every_table_of_the_model_holds_a_row(staging):
    tables = {r["tableName"] for r in read(MODEL)}
    assert len(tables) == 17
    assert {t: len(staging.get(t, [])) for t in tables if not staging.get(t)} == {}


def kinds_of(question):
    if question["rule"]:
        return {json.loads(question["rule"])["type"], question["type"]}
    return {question["type"]}


def test_questionnaire_has_30ish_questions_of_every_kind_and_a_condition(staging):
    questions = staging["questionnaire_question"]
    assert 25 <= len(questions) <= 35
    covered = set().union(*(kinds_of(q) for q in questions))
    assert covered >= set(RULES) | set(CHOICES)
    assert any(q["condition"] for q in questions)


def test_participants_sit_in_three_centers_and_one_assignment_is_a_draft(staging):
    users = staging["users"]
    assert 8 <= len(users) <= 12
    assert len({u["center_id"] for u in users}) >= 3
    report = build_data(staging, build_model(staging)).report
    assert [r for r in report if r["kind"] == "draft"]


def test_no_real_questionnaire_code_in_tools_or_data():
    real = "Q_WP" + "3"
    sources = [*ROOT.glob("tools/intercept/**/*.py"), *DEMO.glob("*.csv"), MODEL]
    assert [str(p) for p in sources if real in p.read_text(encoding="utf-8")] == []
