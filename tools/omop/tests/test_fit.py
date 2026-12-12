from collections import defaultdict

import pytest
from conftest import Derived
from omop.convert import ConversionError, convert

NO_FIT = "not the only fact of its concept in the visit"
HALF = "fewer than half of the concept's facts fit"
VALUE = "type, unit or value field differs from the column"
GUARANTEED_TARGET_LENGTH = 20
FACT_COLUMNS = {
    "measurement": ("measurement_id", "measurement_concept_id"),
    "observation": ("observation_id", "observation_concept_id"),
    "condition_occurrence": ("condition_occurrence_id", "condition_concept_id"),
    "device_exposure": ("device_exposure_id", "device_concept_id"),
}


def layout(derived):
    """The visit_occurrence columns after the verbatim ones, as {heading: [column]}."""
    groups, heading = defaultdict(list), None
    for row in derived.columns("visit_occurrence"):
        if row["columnType"] == "heading":
            heading = row["columnName"]
        elif heading:
            groups[heading].append(row["columnName"])
    return dict(groups)


def visit(derived, visit_id):
    return {r["visit_occurrence_id"]: r for r in derived.table("visit_occurrence")}[visit_id]


def test_the_event_tables_share_one_ontology_for_units_types_and_value_concepts(derived):
    assert derived.column("measurement", "unit_concept_id")["refTable"] == "unit"
    assert derived.column("observation", "unit_concept_id")["refTable"] == "unit"
    assert derived.column("drug_exposure", "drug_type_concept_id")["refTable"] == "type_concept"
    assert derived.column("observation", "value_as_concept_id")["refTable"] == "value_concept"
    names = lambda ontology: {r["name"] for r in derived.table(ontology)}
    assert names("unit") == {"millimeter mercury column", "pound US", "degree Celsius", "percent", "per minute", "gram per deciliter"}
    assert names("type_concept") == {"EHR"}
    assert names("value_concept") == {"Never smoker", "Current smoker"}


def test_a_fact_that_fits_fills_its_visit_column_and_a_valued_column_has_its_value_type(derived):
    row = visit(derived, "101")
    assert row["Systolic blood pressure"] == "120"
    assert row["Hematocrit Volume Fraction of Blood by Automated count"] == "41.5"
    assert row["Smoking"] == "Never smoker"
    assert visit(derived, "201")["Smoking"] == "Current smoker"
    assert visit(derived, "301")["Occupation"] == "teacher"
    types = {c["columnName"]: (c["columnType"], c["refTable"]) for c in derived.columns("visit_occurrence")}
    assert types["Systolic blood pressure"] == ("decimal", "")
    assert types["Smoking"] == ("ontology", "value_concept")
    assert types["Occupation"] == ("string", "")


@pytest.mark.parametrize(
    "table, concept, reason, count",
    [
        ("measurement", "3004249", "date differs from visit start", 1),
        ("measurement", "3012888", "date differs from visit start", 1),
        ("measurement", "3044444", "date differs from visit start", 2),
        ("measurement", "3027018", "person differs from visit", 1),
        ("measurement", "3016502", NO_FIT, 2),
        ("measurement", "3033333", VALUE, 1),
        ("measurement", "0", "concept 0", 1),
        ("measurement", "3000963", "has its own event id", 1),
        ("measurement", "3004249", "referenced by id", 1),
        ("measurement", "3024171", "referenced by id", 2),
        ("observation", "4144444", "referenced by id", 1),
        ("condition_occurrence", "320128", "referenced by id", 1),
        ("device_exposure", "4222222", "referenced by id", 1),
    ],
)
def test_a_fact_that_breaks_a_fit_condition_is_counted_with_its_reason(derived, table, concept, reason, count):
    assert derived.count("unfit", f"{table}.{concept}", reason) == [count]


def test_a_fact_with_no_visit_does_not_fit(model, source):
    source["measurement"].append({"measurement_id": "90", "person_id": "1", "measurement_concept_id": "3004249", "measurement_date": "2020-01-10", "measurement_type_concept_id": "32817", "value_as_number": "99", "unit_concept_id": "8876"})
    result = Derived(*convert(model, source, "T"))
    assert result.count("unfit", "measurement.3004249", "no visit") == [1]
    assert "90" in {r["measurement_id"] for r in result.table("measurement")}


def test_a_concept_becomes_a_column_when_half_of_its_facts_fit_and_not_when_fewer_do(derived):
    columns = {c["columnName"] for c in derived.columns("visit_occurrence")}
    assert {"Diastolic blood pressure", "Respiratory rate", "Hemoglobin Mass volume in Blood"} <= columns
    assert not columns & {"Body temperature", "Oxygen saturation in Arterial blood by Pulse oximetry"}
    assert derived.count("unfit", "measurement.3044444", HALF) == [1]
    assert derived.count("unfit", "measurement.3016502", HALF) == [1]
    subtable = {r["measurement_id"] for r in derived.table("measurement")}
    assert {"14", "15", "16", "17", "18", "19"} <= subtable


def test_a_partial_column_counts_the_facts_that_went_to_its_subtable(derived):
    assert derived.count("partial", "Systolic blood pressure", "measurement") == [2]
    assert derived.count("partial", "Diastolic blood pressure", "measurement") == [1]
    assert derived.count("partial", "Smoking", "observation") == [1]
    assert derived.count("partial", "Hematocrit Volume Fraction of Blood by Automated count", "measurement") == []


def test_the_column_takes_the_most_frequent_shape_and_on_a_tie_the_lowest_fact_id(model, source, derived):
    assert "omopUnit:9529" in derived.column("visit_occurrence", "Body weight")["semantics"]
    source["measurement"].append({"measurement_id": "90", "person_id": "3", "measurement_concept_id": "3033333", "measurement_date": "2020-02-01", "measurement_type_concept_id": "32817", "value_as_number": "150", "unit_concept_id": "8739", "visit_occurrence_id": "301"})
    result = Derived(*convert(model, source, "T"))
    assert "omopUnit:8739" in result.column("visit_occurrence", "Body weight")["semantics"]
    assert {r["measurement_id"] for r in result.table("measurement")} >= {"12"}
    assert visit(result, "301")["Body weight"] == "150"


def test_a_value_field_follows_the_first_present_value_and_the_others_are_dropped(derived):
    assert visit(derived, "101")["Smoking"] == "Never smoker"
    assert derived.count("dropped", "observation", "value_as_string") == [1]


def test_a_presence_only_fact_becomes_a_member_of_the_multiselect_of_its_table_and_type(derived):
    assert visit(derived, "101")["Conditions"] == "Type 2 diabetes mellitus"
    assert visit(derived, "201")["Conditions"] == "Type 2 diabetes mellitus,Essential hypertension"
    assert visit(derived, "101")["Procedures"] == "Colonoscopy"
    assert visit(derived, "101")["Observations 32817"] == "Family history of diabetes mellitus"
    assert visit(derived, "201")["Observations 44818701"] == "Family history of hypertension"
    assert visit(derived, "101")["Measurements"] == "Dipstick done"
    assert derived.column("visit_occurrence", "Conditions")["columnType"] == "ontology_array"
    assert derived.column("visit_occurrence", "Conditions")["refTable"] == "conditions"
    assert [c["columnName"] for c in derived.columns("visit_occurrence") if c["columnName"] == "Devices"] == []
    assert {r["name"] for r in derived.table("conditions")} == {"Type 2 diabetes mellitus", "Essential hypertension", "Acute viral pharyngitis"}
    assert "Metformin" in {r["name"] for r in derived.table("drugs")}


def test_the_multiselects_sit_under_one_heading_and_two_types_of_a_table_give_two_multiselects(derived):
    multiselects = layout(derived)["Facts without value"]
    assert multiselects[0] == "Conditions"
    assert [m for m in multiselects if m.startswith("Drugs ")] == ["Drugs 32818", "Drugs 32819"]
    assert multiselects[-3:] == ["Observations 32817", "Observations 44818701", "Measurements"]
    assert visit(derived, "101")["Drugs 32818"] == "Metformin"
    assert visit(derived, "301")["Drugs 32819"] == "Lisinopril"
    assert derived.column("visit_occurrence", "Drugs 32819")["refTable"] == "drugs"
    assert derived.column("visit_occurrence", "Observations 44818701")["refTable"] == "observations"


def test_a_column_sits_under_the_panel_that_holds_most_used_concepts_then_the_lowest_id_and_other_otherwise(derived):
    groups = layout(derived)
    assert set(groups) == {"Blood pressure panel", "CBC panel Blood", "Heart and hematocrit panel Blood", "Metabolic panel Blood", "Other", "Facts without value"}
    assert groups["Blood pressure panel"] == ["Systolic blood pressure"]
    assert groups["Metabolic panel Blood"] == ["Diastolic blood pressure", "Respiratory rate", "Glucose Moles volume in Blood"]
    assert groups["CBC panel Blood"] == ["Hemoglobin Mass volume in Blood", "Hematocrit Volume Fraction of Blood by Automated count"]
    assert groups["Heart and hematocrit panel Blood"] == ["Heart rate min 3027019"]
    assert set(groups["Other"]) == {"Body weight", "Smoking", "Occupation", "Heart rate min", "Alcohol drink"}


def test_a_visit_column_carries_athena_unit_type_and_value_field_in_that_order(derived):
    assert derived.column("visit_occurrence", "Systolic blood pressure")["semantics"] == "athena:3004249,omopUnit:8876,omopType:32817,omopField:measurement.value_as_number"
    assert derived.column("visit_occurrence", "Glucose Moles volume in Blood")["semantics"] == "athena:3055555,omopType:32817,omopField:measurement.value_as_number"
    assert derived.column("visit_occurrence", "Smoking")["semantics"] == "athena:4144444,omopType:32817,omopField:observation.value_as_concept_id"
    assert derived.column("visit_occurrence", "Conditions")["semantics"] == "omopType:32817,omopField:condition_occurrence.condition_concept_id"
    assert derived.column("visit_occurrence", "visit_start_date")["semantics"] == "omopField:visit_occurrence.visit_start_date"


def test_a_subtable_keeps_its_event_tables_name_and_key_and_the_facts_that_did_not_fit(derived):
    assert derived.column("measurement", "measurement_id")["key"] == "1"
    assert {r["measurement_id"] for r in derived.table("measurement")} == {"4", "6", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "25", "26"}
    assert {r["observation_id"] for r in derived.table("observation")} == {"4"}
    assert {r["condition_occurrence_id"] for r in derived.table("condition_occurrence")} == {"5", "6"}
    assert derived.table("drug_exposure") == [] and derived.table("procedure_occurrence") == []
    assert [r["device_exposure_id"] for r in derived.table("device_exposure")] == ["1"]
    row = {r["measurement_id"]: r for r in derived.table("measurement")}["4"]
    assert (row["person_id"], row["measurement_date"], row["value_as_number"], row["visit_occurrence_id"]) == ("1", "2020-03-05", "130", "102")
    assert derived.column("measurement", "visit_occurrence_id")["refTable"] == "visit_occurrence"
    assert derived.column("measurement", "range_low")["semantics"] == "omopField:measurement.range_low"


def test_a_visit_column_name_is_the_cleaned_concept_name_and_a_clash_appends_the_concept_id(derived):
    names = {c["columnName"] for c in derived.columns("visit_occurrence")}
    assert {"Heart rate min", "Heart rate min 3027019", "Systolic blood pressure"} <= names


def constraint_names(derived, target):
    """Every identifier the server derives from a visit_occurrence column, from SqlColumnRefExecutor and SqlColumnRefArrayExecutor."""
    table = "visit_occurrence"
    added = derived.columns(table)
    added = added[[c["columnType"] for c in added].index("heading"):]
    for c in added:
        name, ref = c["columnName"], c["refTable"]
        if c["columnType"] in ("ontology", "ref"):
            yield f"{table}.{name} REFERENCES {ref}"
            yield f"{table}_{name}_FKINDEX"
        if c["columnType"] == "ontology_array":
            yield f"UPD_{ref}_CASCADE_{table}_{name}"
            yield f"DEL_{target}_{table}_{name}"
            yield f"C_{target}_{table}_{name}"
            yield f"{table}/{name}"
        yield name


@pytest.mark.parametrize("target", ["OMOP_DERIVED", "s" * GUARANTEED_TARGET_LENGTH])
def test_every_identifier_derived_from_a_visit_column_stays_within_63_bytes_whatever_the_target(model, source, target):
    for name, concept in (("Heart rate [#/min] " + "x" * 80, "3027018"),):
        next(c for c in source["concept"] if c["concept_id"] == concept)["concept_name"] = name
    next(c for c in source["concept"] if c["concept_id"] == "32819")["concept_name"] = "Prescription written [Pharmacy dispensing record, with batch (2020)] for outpatient use"
    result = Derived(*convert(model, source, target))
    longest = max(len(n.encode()) for n in constraint_names(result, target))
    assert longest <= 63
    drugs = [c["columnName"] for c in result.columns("visit_occurrence") if c["columnName"].startswith("Drugs")]
    assert len(drugs) == 2 and len(set(drugs)) == 2
    assert {"Conditions", "Measurements", "Observations 32817", "Observations 44818701"} <= {c["columnName"] for c in result.columns("visit_occurrence")}


def test_a_target_name_too_long_for_the_multiselect_names_is_refused(model, source):
    with pytest.raises(ConversionError, match="Conditions"):
        convert(model, source, "t" * 40)


def test_a_target_of_21_characters_is_refused_because_an_8_digit_type_id_no_longer_fits(model, source):
    with pytest.raises(ConversionError, match="Observations"):
        convert(model, source, "t" * (GUARANTEED_TARGET_LENGTH + 1))


def test_a_value_concept_column_name_is_cut_so_that_its_foreign_key_names_fit(derived):
    assert derived.column("visit_occurrence", "Alcohol drink")["refTable"] == "value_concept"


def fact_row(table, row_id, concept, **values):
    base = {"person_id": "3", "visit_occurrence_id": "301", "measurement_date": "2020-02-01", "measurement_type_concept_id": "32817", "value_as_number": "1", "unit_concept_id": "8876"}
    return {"measurement_id": row_id, "measurement_concept_id": concept, **base, **values}


def test_columns_whose_names_differ_only_in_case_or_spaces_get_the_concept_id_appended(model, source):
    source["concept"] += [
        {"concept_id": "3099001", "concept_name": "Heartrate", "domain_id": "Measurement", "vocabulary_id": "LOINC", "concept_class_id": "Lab Test", "concept_code": "1"},
        {"concept_id": "3099002", "concept_name": "Heart Rate", "domain_id": "Measurement", "vocabulary_id": "LOINC", "concept_class_id": "Lab Test", "concept_code": "2"},
    ]
    source["measurement"] += [fact_row("measurement", "91", "3099001"), fact_row("measurement", "92", "3099002")]
    result = Derived(*convert(model, source, "T"))
    names = [c["columnName"] for c in result.columns("visit_occurrence")]
    assert names.count("Heartrate") + names.count("Heart Rate") == 1
    assert {"Heartrate", "Heart Rate 3099002"} <= set(names) or {"Heart Rate", "Heartrate 3099001"} <= set(names)
    identifiers = [n.replace(" ", "").lower() for n in names]
    assert len(identifiers) == len(set(identifiers))


def test_a_fitting_fact_whose_concept_is_in_no_row_of_concept_refuses_the_run(model, source):
    source["concept"] = [c for c in source["concept"] if c["concept_id"] != "4249893"]
    with pytest.raises(ConversionError, match=r"procedure_occurrence\.procedure_concept_id names id 4249893, which is in no row of concept"):
        convert(model, source, "T")


def test_a_fact_named_by_an_observation_event_id_is_referenced_by_id(model, source):
    source["observation"].append({"observation_id": "90", "person_id": "1", "observation_concept_id": "4155555", "observation_date": "2020-03-05", "observation_type_concept_id": "32817", "value_as_string": "x", "visit_occurrence_id": "102", "observation_event_id": "9", "obs_event_field_concept_id": "1147138"})
    result = Derived(*convert(model, source, "T"))
    assert result.count("unfit", "measurement.3000963", "referenced by id") == [1]
    assert "9" in {r["measurement_id"] for r in result.table("measurement")}


def test_a_fact_named_on_the_second_side_of_fact_relationship_is_referenced_by_id(model, source):
    source["fact_relationship"].append({"domain_concept_id_1": "19", "fact_id_1": "1", "domain_concept_id_2": "21", "fact_id_2": "24", "relationship_concept_id": "0"})
    result = Derived(*convert(model, source, "T"))
    assert result.count("unfit", "measurement.3024171", "referenced by id") == [3]
    assert "24" in {r["measurement_id"] for r in result.table("measurement")}


def test_a_visit_table_over_the_postgres_column_limit_is_refused_with_its_count(model, source):
    source["concept"] += [{"concept_id": str(10000 + i), "concept_name": f"Wide {i}", "domain_id": "Measurement", "vocabulary_id": "LOINC", "concept_class_id": "Lab Test", "concept_code": str(i)} for i in range(1600)]
    source["measurement"] += [
        {"measurement_id": str(1000 + i), "person_id": "1", "measurement_concept_id": str(10000 + i), "measurement_date": "2020-01-10", "measurement_type_concept_id": "32817", "value_as_number": "1", "visit_occurrence_id": "101"}
        for i in range(1600)
    ]
    with pytest.raises(ConversionError, match=r"known limitation.*visit_occurrence.*1[67]\d\d columns"):
        convert(model, source, "T")
