import copy
import csv
import io
from pathlib import Path

import pytest

from intercept.model import ConversionError, build_model, to_csv

FIXTURE = Path(__file__).resolve().parent / "fixtures" / "source"


def load_fixture():
    tables = {}
    for path in sorted(FIXTURE.glob("*.csv")):
        with open(path, newline="", encoding="utf-8") as f:
            tables[path.stem] = list(csv.DictReader(f))
    return tables


@pytest.fixture
def staging():
    return load_fixture()


@pytest.fixture
def model(staging):
    return build_model(staging)


def table_rows(model, table):
    return [r for r in model.rows if r["tableName"] == table and r["columnName"]]


def column(model, table, name):
    (row,) = [r for r in table_rows(model, table) if r["columnName"] == name]
    return row


def test_one_table_per_questionnaire_with_headings_and_questions_in_source_order(model):
    names = [r["columnName"] for r in table_rows(model, "Q_FX")]
    headings = [r["columnName"] for r in table_rows(model, "Q_FX") if r["columnType"] == "heading"]
    assert headings == ["Basics", "Follow-up"]
    basics = names.index("Basics")
    followup = names.index("Follow-up")
    assert names[basics + 1 : basics + 10] == [
        "BIRTH", "YEAR", "TIME", "INT", "CHOICE", "EVENT", "CHOICE2", "MULTI", "DEC"
    ]
    assert names[followup + 1] == "COND_EQ"
    assert [r["columnName"] for r in table_rows(model, "Q_FY")][-3:] == ["Only group", "Y_INT", "Second group"]


def test_column_label_is_the_english_title(model):
    assert column(model, "Q_FX", "BIRTH")["label"] == "Birth month"
    assert column(model, "Q_FX", "BIRTH")["description"] == "Month and year of birth"


RULE_CASES = [
    ("INT", "int", "Count", "iNT >= 0 && iNT <= 120 || 'Enter a whole number from 0 to 120'"),
    ("DEC", "decimal", "Weight", "dEC >= 10 && dEC <= 180 || 'Enter a number from 10 to 180'"),
    (
        "BIRTH",
        "date",
        "Birth month",
        "bIRTH >= '1990-01-01' && bIRTH <= '2030-12-01' && bIRTH.endsWith('-01')"
        " || 'Enter the first day of a month from 1990-01 to 2030-12'",
    ),
    ("YEAR", "int", "Year of event", "yEAR >= 1990 && yEAR <= 2030 || 'Enter a year from 1990 to 2030'"),
    ("TIME", "int", "Time spent (minutes)", ""),
    ("MULTI", "ontology_array", "Colours liked", "!mULTI?.length || mULTI.length >= 2 || 'Pick at least 2 options'"),
]


@pytest.mark.parametrize("code,column_type,label,validation", RULE_CASES)
def test_rule_becomes_column_type_and_validation(model, code, column_type, label, validation):
    col = column(model, "Q_FX", code)
    assert (col["columnType"], col["label"], col["validation"]) == (column_type, label, validation)


def option_tables(model):
    return [t for t in model.terms if t.endswith(" options")]


def test_questions_with_the_same_ordered_option_list_share_one_ontology(model):
    first, second, multi = (column(model, "Q_FX", c) for c in ("CHOICE", "CHOICE2", "MULTI"))
    assert first["columnType"] == second["columnType"] == "ontology"
    assert first["refTable"] == second["refTable"] == "FX CHOICE options"
    assert multi["columnType"] == "ontology_array"
    assert multi["refTable"] == "FX MULTI options"
    assert sorted(option_tables(model)) == ["FX CHOICE options", "FX MULTI options"]
    ontology_rows = [r for r in model.rows if r["tableName"] in option_tables(model)]
    assert {r["tableType"] for r in ontology_rows} == {"ONTOLOGIES"}


def test_ontology_terms_follow_the_source_order_with_english_labels(model):
    assert model.terms["FX CHOICE options"] == [
        {"order": 1, "name": "Yes", "code": "Q_FX_YES"},
        {"order": 2, "name": "No", "code": "Q_FX_NO"},
        {"order": 3, "name": "Don't know", "code": "Q_FX_DONT_KNOW"},
    ]
    assert [t["name"] for t in model.terms["FX MULTI options"]] == ["Red", "Green", "Blue"]


def test_a_reordered_list_is_a_different_ontology(staging):
    for link in staging["questionnaire_resp_option_qst"]:
        if link["question_id"] == "00000000-0000-4000-8000-000000000807":
            link["ordering"] = str(4 - int(link["ordering"]))
    model = build_model(staging)
    assert column(model, "Q_FX", "CHOICE")["refTable"] != column(model, "Q_FX", "CHOICE2")["refTable"]
    assert len(option_tables(model)) == 3


APOS = "cHOICE?.name === 'Don' + String.fromCharCode(39) + 't know'"
CONDITION_CASES = [
    ("COND_EQ", "cHOICE?.name === 'Yes'"),
    ("COND_NE", "cHOICE?.name !== 'Yes'"),
    ("COND_MULTI_EQ", "mULTI?.some(o => o.name === 'Red')"),
    ("COND_MULTI_NE", "!mULTI?.some(o => o.name === 'Red')"),
    ("COND_OR", "cHOICE?.name === 'No' || mULTI?.some(o => o.name === 'Blue')"),
    ("COND_NUM", "iNT != 0"),
]


@pytest.mark.parametrize("code,expression", CONDITION_CASES)
def test_condition_is_both_the_visible_and_the_required_expression(model, code, expression):
    col = column(model, "Q_FX", code)
    assert col["visible"] == expression
    assert col["required"] == expression


def test_a_condition_on_an_optional_question_only_sets_visible(model):
    col = column(model, "Q_FX", "COND_APOS")
    assert col["visible"] == APOS
    assert col["required"] == ""


def test_unconditional_required_question_is_required(model):
    assert column(model, "Q_FX", "CHOICE2")["required"] == "true"
    assert column(model, "Q_FX", "CHOICE2")["visible"] == ""
    assert column(model, "Q_FX", "CHOICE")["required"] == ""


def mutated(staging, code, **changes):
    broken = copy.deepcopy(staging)
    (question,) = [q for q in broken["questionnaire_question"] if q["code"] == code]
    question.update(changes)
    return broken


FAILURE_CASES = [
    ("Q_FX_INT", {"rule": '{"min":0,"max":120,"type":"WEIRD"}'}),
    ("Q_FX_INT", {"rule": '{"min":0.5,"max":120,"type":"INTEGER"}'}),
    ("Q_FX_INT", {"rule": '{"min":0,"max":120,"step":5,"type":"INTEGER"}'}),
    ("Q_FX_INT", {"rule": '{"min":0,"type":"INTEGER"}'}),
    ("Q_FX_INT", {"rule": ""}),
    ("Q_FX_TIME", {"rule": '{"min":1,"type":"TIME"}'}),
    ("Q_FX_BIRTH", {"rule": '{"min":"1990","max":"12/2030","type":"MONTH_YEAR"}'}),
    ("Q_FX_MULTI", {"rule": '{"min":2,"max":3,"type":"SCALE"}'}),
    ("Q_FX_MULTI", {"rule": '{"min":0,"max":3,"type":"INTEGER"}'}),
    ("Q_FX_CHOICE", {"rule": '{"min":1,"type":"SCALE"}'}),
    ("Q_FX_INT", {"type": "TEXT"}),
    ("Q_FX_INT", {"required": "maybe"}),
    ("Q_FX_COND_EQ", {"condition": "Q_FX_CHOICE>Q_FX_YES"}),
    ("Q_FX_COND_EQ", {"condition": "Q_FX_CHOICE"}),
    ("Q_FX_COND_EQ", {"condition": "Q_FX_CHOICE=Q_FX_YES |"}),
    ("Q_FX_COND_EQ", {"condition": "Q_FX_NOPE=Q_FX_YES"}),
    ("Q_FX_COND_EQ", {"condition": "Q_FX_CHOICE=Q_FX_RED"}),
    ("Q_FX_COND_EQ", {"condition": "Q_FX_BIRTH=06/2005"}),
    ("Q_FX_COND_EQ", {"condition": "Q_FX_INT=abc"}),
]


@pytest.mark.parametrize("code,changes", FAILURE_CASES)
def test_an_unknown_rule_or_condition_fails_with_the_question_code(staging, code, changes):
    with pytest.raises(ConversionError, match=code):
        build_model(mutated(staging, code, **changes))


def test_a_question_without_an_english_title_fails_with_its_code(staging):
    staging["questionnaire_translation"] = [
        t for t in staging["questionnaire_translation"]
        if not (t["entity_code"] == "Q_FX_INT" and t["field"] == "title")
    ]
    with pytest.raises(ConversionError, match="Q_FX_INT"):
        build_model(staging)


def spec(model, table):
    return [
        (r["columnName"], r["columnType"], r["refTable"], r["refBack"], r["key"])
        for r in table_rows(model, table)
    ]


def test_questionnaire_table_starts_with_the_assignment_and_session_columns(model):
    assert spec(model, "Q_FX")[:9] == [
        ("participant", "ref", "Participants", "", "1"),
        ("country", "string", "", "", ""),
        ("status", "string", "", "", ""),
        ("availability date", "date", "", "", ""),
        ("due date", "date", "", "", ""),
        ("entered by", "ref", "Participants", "", ""),
        ("start date", "date", "", "", ""),
        ("end date", "date", "", "", ""),
        ("current group", "string", "", "", ""),
    ]


def test_participants_carry_role_center_language_and_lead_to_their_rows(model):
    assert spec(model, "Participants") == [
        ("username", "string", "", "", "1"),
        ("status", "string", "", "", ""),
        ("role", "ontology", "Roles", "", ""),
        ("center", "ontology", "Clinical centers", "", ""),
        ("country", "string", "", "", ""),
        ("preferred language", "string", "", "", ""),
        ("samples", "refback", "Samples", "participant", ""),
        ("relatives", "refback", "Relatives", "participant", ""),
        ("Q_FX answers", "refback", "Q_FX", "participant", ""),
        ("Q_FY answers", "refback", "Q_FY", "participant", ""),
    ]


def test_samples_and_relatives(model):
    assert spec(model, "Samples") == [
        ("participant", "ref", "Participants", "", "1"),
        ("ordering", "int", "", "", "1"),
        ("code", "string", "", "", ""),
        ("status", "string", "", "", ""),
        ("registration date", "date", "", "", ""),
    ]
    assert spec(model, "Relatives") == [
        ("participant", "ref", "Participants", "", "1"),
        ("relative", "ref", "Participants", "", "1"),
        ("kinship", "string", "", "", ""),
    ]


def test_role_and_clinical_center_are_ontologies(model):
    assert model.terms["Roles"] == [
        {"order": 1, "name": "PROBAND", "code": "PROBAND"},
        {"order": 2, "name": "HCP", "code": "HCP"},
    ]
    assert model.terms["Clinical centers"] == [{"order": 1, "name": "CC_FX_01", "code": "CC_FX_01"}]
    kinds = {r["tableName"]: r["tableType"] for r in model.rows if not r["columnName"]}
    assert kinds["Roles"] == kinds["Clinical centers"] == "ONTOLOGIES"


def test_molgenis_csv_text_reads_back_as_the_model_rows(model):
    text = to_csv(model.rows)
    assert text.splitlines()[0].split(",")[:3] == ["tableName", "tableType", "columnName"]
    assert list(csv.DictReader(io.StringIO(text))) == model.rows


def test_model_looks_up_the_column_of_every_question(model):
    cols = model.columns
    assert len(cols) == 17
    assert (cols["Q_FX_BIRTH"].table, cols["Q_FX_BIRTH"].name, cols["Q_FX_BIRTH"].kind) == ("Q_FX", "BIRTH", "MONTH_YEAR")
    assert cols["Q_FX_CHOICE"].kind == "SINGLE_CHOICE"
    assert cols["Q_FX_MULTI"].ontology == "FX MULTI options"
    assert cols["Q_FX_INT"].ontology == ""
    assert cols["Q_FX_CHOICE2"].required and not cols["Q_FX_CHOICE"].required
    assert cols["Q_FX_CHOICE"].condition == ()
    assert [(p.ref_code, p.equal, p.value) for p in cols["Q_FX_COND_OR"].condition] == [
        ("Q_FX_CHOICE", True, "Q_FX_NO"),
        ("Q_FX_MULTI", True, "Q_FX_BLUE"),
    ]
    assert [(p.ref_code, p.equal, p.value) for p in cols["Q_FX_COND_NUM"].condition] == [("Q_FX_INT", False, "0")]


def test_a_reference_to_a_participant_shows_the_username(model):
    labelled = {
        (t, r["columnName"])
        for t in ("Q_FX", "Q_FY", "Samples", "Relatives")
        for r in table_rows(model, t)
        if r["refLabel"] == "${username}"
    }
    assert labelled == {
        ("Q_FX", "participant"), ("Q_FX", "entered by"), ("Q_FY", "participant"), ("Q_FY", "entered by"),
        ("Samples", "participant"), ("Relatives", "participant"), ("Relatives", "relative"),
    }
    assert {r["refLabel"] for r in model.rows if r["refTable"] != "Participants"} == {""}
