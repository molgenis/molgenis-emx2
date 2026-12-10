import copy
import csv
from pathlib import Path

import pytest

from intercept.data import build_data, cell_text, check_no_loss, report_csv, split_array
from intercept.model import ConversionError, build_model

FIXTURE = Path(__file__).resolve().parent / "fixtures" / "source"
U = lambda n: "00000000-0000-4000-8000-%012x" % n
SESSION_1 = U(0x1001)
QUESTION = {
    "BIRTH": 0x801, "YEAR": 0x802, "TIME": 0x803, "INT": 0x804, "CHOICE": 0x805, "EVENT": 0x806,
    "CHOICE2": 0x807, "MULTI": 0x808, "DEC": 0x809, "COND_EQ": 0x80A, "COND_NE": 0x80B,
    "COND_MULTI_EQ": 0x80C, "COND_MULTI_NE": 0x80D, "COND_OR": 0x80E, "COND_NUM": 0x80F,
    "COND_APOS": 0x810, "Y_INT": 0x811,
}


def load_fixture():
    tables = {}
    for path in sorted(FIXTURE.glob("*.csv")):
        with open(path, newline="", encoding="utf-8") as f:
            tables[path.stem] = list(csv.DictReader(f))
    return tables


@pytest.fixture
def staging():
    return load_fixture()


def convert(staging):
    return build_data(staging, build_model(staging))


def by_participant(data, table, username):
    (found,) = [r for r in data.rows[table] if r["participant"] == username]
    return found


def test_one_row_per_assignment_with_the_session_folded_in(staging):
    data = convert(staging)
    assert len(data.rows["Q_FX"]) == 5
    assert len(data.rows["Q_FY"]) == 2
    row = by_participant(data, "Q_FX", "XX_P_0001")
    assert {k: row[k] for k in ("status", "availability date", "due date", "entered by", "start date", "end date", "current group")} == {
        "status": "COMPLETED",
        "availability date": "2024-01-10",
        "due date": "2024-03-10",
        "entered by": "XX_P_0001",
        "start date": "2024-01-15",
        "end date": "2024-01-16",
        "current group": "Basics",
    }


def test_an_assignment_without_a_session_has_empty_session_fields(staging):
    row = by_participant(convert(staging), "Q_FY", "XX_P_0001")
    assert row["status"] == "READY"
    assert [row[k] for k in ("entered by", "start date", "end date", "current group")] == ["", "", "", ""]


ANSWER_CASES = [
    ("BIRTH", "2005-06-01"),
    ("YEAR", 1999),
    ("TIME", 570),
    ("INT", 42),
    ("CHOICE", "Yes"),
    ("CHOICE2", "No"),
    ("MULTI", ["Red", "Blue"]),
    ("DEC", "17.25"),
    ("COND_EQ", 5),
    ("EVENT", "2010-07-01"),
]


@pytest.mark.parametrize("name,expected", ANSWER_CASES)
def test_answer_follows_the_column_type(staging, name, expected):
    assert by_participant(convert(staging), "Q_FX", "XX_P_0001")[name] == expected


def test_an_answer_integral_as_a_float_becomes_an_int(staging):
    assert by_participant(convert(staging), "Q_FY", "XX_P_0002")["Y_INT"] == 3


def add_answer(staging, session, question, value="", option=None):
    staging["questionnaire_response"].append(
        {
            "id": U(0x9000 + len(staging["questionnaire_response"])),
            "response_session_id": session,
            "question_id": U(QUESTION[question]),
            "response_option_id": U(option) if option else "",
            "value": value,
        }
    )


def set_value(staging, session, question, value):
    (found,) = [
        r for r in staging["questionnaire_response"]
        if r["response_session_id"] == session and r["question_id"] == U(QUESTION[question])
    ]
    found["value"] = value


def remove_answer(staging, session, question):
    staging["questionnaire_response"] = [
        r for r in staging["questionnaire_response"]
        if not (r["response_session_id"] == session and r["question_id"] == U(QUESTION[question]))
    ]


def bad_value(question, value):
    def apply(staging):
        set_value(staging, SESSION_1, question, value)
    return apply


def second_option(staging):
    add_answer(staging, SESSION_1, "CHOICE", option=0x902)


def second_session(staging):
    extra = dict(staging["questionnaire_response_session"][0], id=U(0x1999))
    staging["questionnaire_response_session"].append(extra)


def hidden_answer(staging):
    add_answer(staging, SESSION_1, "COND_NE", value="4")


FAILURES = [
    (bad_value("INT", "42.5"), "Q_FX_INT"),
    (bad_value("DEC", "abc"), "Q_FX_DEC"),
    (bad_value("BIRTH", "2005-06"), "Q_FX_BIRTH"),
    (bad_value("YEAR", "nineteen"), "Q_FX_YEAR"),
    (bad_value("TIME", "9h"), "Q_FX_TIME"),
    (second_option, "Q_FX_CHOICE"),
    (hidden_answer, "Q_FX_COND_NE"),
    (second_session, "00000000-0000-4000-8000-000000000501"),
]


@pytest.mark.parametrize("mutate,expected", FAILURES)
def test_an_answer_or_session_that_cannot_be_converted_fails_with_its_code(staging, mutate, expected):
    mutate(staging)
    with pytest.raises(ConversionError, match=expected):
        convert(staging)


def drafts(data):
    return {(r["table"], r["key"]): r["reason"] for r in data.report if r["kind"] == "draft"}


def test_a_row_is_a_draft_when_its_assignment_is_not_completed(staging):
    data = convert(staging)
    assert by_participant(data, "Q_FX", "XX_P_0001")["mg_draft"] is False
    assert by_participant(data, "Q_FX", "XX_P_0002")["mg_draft"] is True
    assert by_participant(data, "Q_FY", "XX_P_0001")["mg_draft"] is True
    assert drafts(data)[("Q_FX", "XX_P_0002")] == "assignment status ACTIVE"
    assert drafts(data)[("Q_FY", "XX_P_0001")] == "assignment status READY"


def test_a_completed_row_that_misses_a_required_answer_is_a_draft_with_the_reason(staging):
    data = convert(staging)
    assert by_participant(data, "Q_FX", "XX_P_0004")["mg_draft"] is True
    assert drafts(data)[("Q_FX", "XX_P_0004")] == (
        "missing required: CHOICE2, MULTI, DEC, COND_NE, COND_MULTI_NE, COND_NUM"
    )
    assert by_participant(data, "Q_FY", "XX_P_0002")["mg_draft"] is False


def test_a_missing_conditional_answer_counts_only_while_its_condition_holds(staging):
    remove_answer(staging, SESSION_1, "COND_EQ")
    assert drafts(convert(staging))[("Q_FX", "XX_P_0001")] == "missing required: COND_EQ"


def test_report_counts_rows_per_table(staging):
    counts = {r["table"]: r["rows"] for r in convert(staging).report if r["kind"] == "count"}
    assert counts == {"Participants": 5, "Samples": 3, "Relatives": 3, "Q_FX": 5, "Q_FY": 2}


def test_participants_samples_and_relatives(staging):
    data = convert(staging)
    first = data.rows["Participants"][0]
    assert first == {
        "username": "XX_P_0001", "status": "ACTIVE", "role": "PROBAND",
        "center": "CC_FX_01", "country": "FX", "preferred language": "en",
    }
    staff = [r for r in data.rows["Participants"] if r["username"] == "staff.member@example.org"]
    assert staff[0]["role"] == "HCP"
    assert data.rows["Samples"][0] == {
        "participant": "XX_P_0001", "ordering": 1, "code": "XX-ABCD-01",
        "status": "REGISTERED", "registration date": "2024-02-01",
    }
    assert {"participant": "XX_P_0002", "relative": "staff.member@example.org", "kinship": "SIBLING"} in data.rows["Relatives"]


def test_a_user_with_two_roles_fails(staging):
    staging["users_roles"].append({"user_id": U(1), "roles_id": U(0x402), "mg_draft": "false"})
    with pytest.raises(ConversionError, match="XX_P_0001"):
        convert(staging)


def test_a_second_run_on_unchanged_staging_gives_identical_output(staging):
    assert convert(staging) == convert(load_fixture())


def test_array_cells_quote_an_element_that_holds_a_comma():
    assert cell_text(["Yes, twin", "No"]) == '"Yes, twin",No'
    assert split_array(cell_text(["Yes, twin", "No"])) == ["Yes, twin", "No"]
    assert cell_text(True) == "true"
    assert cell_text(570) == "570"
    assert cell_text("") == ""
    with pytest.raises(ConversionError, match='"'):
        cell_text(['say "hi"'])


def test_the_run_report_is_csv_with_drafts_and_counts(staging):
    text = report_csv(convert(staging).report)
    lines = list(csv.DictReader(text.splitlines()))
    assert lines[0].keys() == {"kind": 0, "table": 0, "key": 0, "reason": 0, "rows": 0}.keys()
    assert {"kind": "draft", "table": "Q_FX", "key": "XX_P_0002", "reason": "assignment status ACTIVE", "rows": ""} in lines
    assert {"kind": "count", "table": "Q_FX", "key": "", "reason": "", "rows": "5"} in lines


def test_no_loss_holds_on_the_converted_fixture(staging):
    data = convert(staging)
    assert check_no_loss(staging, build_model(staging), data.rows) == (set(), set())


def lose(rows, mutate):
    changed = copy.deepcopy(rows)
    mutate(changed["Q_FX"][0])
    return changed


NO_LOSS_MUTANTS = [
    lambda row: row.update(INT=""),
    lambda row: row.update(INT=43),
    lambda row: row.update(MULTI=["Red"]),
    lambda row: row.update(CHOICE="No"),
    lambda row: row.update(BIRTH="2005-07-01"),
    lambda row: row.update(TIME=571),
    lambda row: row.update(DEC="17.5"),
    lambda row: row.update(YEAR=2000),
]


@pytest.mark.parametrize("mutate", NO_LOSS_MUTANTS)
def test_no_loss_reports_an_answer_that_changed_or_vanished(staging, mutate):
    data = convert(staging)
    missing, extra = check_no_loss(staging, build_model(staging), lose(data.rows, mutate))
    assert missing and "XX_P_0001" in {m[1] for m in missing}


def test_country_comes_from_the_center_code_on_participants_and_questionnaire_rows(staging):
    data = convert(staging)
    assert {p["country"] for p in data.rows["Participants"]} == {"FX"}
    assert by_participant(data, "Q_FX", "XX_P_0001")["country"] == "FX"
    assert by_participant(data, "Q_FY", "XX_P_0002")["country"] == "FX"


@pytest.mark.parametrize("code", ["CC_FX", "CC_FXX_01", "XX_FX_01", "CC_fx_01", "CC_FX_1"])
def test_a_center_code_of_another_shape_fails_with_that_code(staging, code):
    staging["clinical_center"][0]["code"] = code
    with pytest.raises(ConversionError, match=code):
        convert(staging)
