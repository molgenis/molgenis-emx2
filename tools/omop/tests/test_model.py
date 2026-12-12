from collections import Counter, defaultdict

from conftest import Derived
from omop.convert import convert

ATHENA = "https://athena.ohdsi.org/search-terms/terms/"
VOCABULARY = {
    "concept", "vocabulary", "domain", "concept_class", "concept_relationship", "relationship",
    "concept_synonym", "concept_ancestor", "source_to_concept_map", "drug_strength",
}
SHARED = {"unit", "value_concept", "type_concept"}


def ontology_columns(derived):
    return [r for r in derived.files["molgenis"] if r["columnType"] in ("ontology", "ontology_array")]


def test_every_cdm_table_but_the_vocabulary_is_kept_with_its_key(derived, model):
    kept = {r["tableName"] for r in derived.files["molgenis"] if not r["columnName"] and r["tableType"] != "ONTOLOGIES"}
    cdm = {r["tableName"] for r in model} - VOCABULARY
    assert kept == cdm
    assert not set(derived.names) & {f"{t}.csv" for t in VOCABULARY}
    assert derived.column("person", "person_id")["key"] == "1"
    assert derived.column("fact_relationship", "id")["columnType"] == "auto_id"
    assert derived.column("person", "gender_concept_id")["required"] == "TRUE"
    assert [r["person_id"] for r in derived.table("person")] == ["1", "2", "3", "4"]
    assert len(derived.table("cdm_source")) == 1


def test_foreign_keys_become_refs_and_a_key_to_a_dropped_vocabulary_table_stays_a_string(derived):
    preceding = derived.column("visit_occurrence", "preceding_visit_occurrence_id")
    assert (preceding["columnType"], preceding["refTable"]) == ("ref", "visit_occurrence")
    assert derived.column("person", "provider_id")["refTable"] == "provider"
    domain = derived.column("cost", "cost_domain_id")
    assert (domain["columnType"], domain["refTable"]) == ("string", "")
    assert [r["cost_domain_id"] for r in derived.table("cost")] == ["Condition", "Device"]


def test_a_person_lists_its_visits_through_a_refback(derived):
    visits = derived.column("person", "visits")
    assert (visits["columnType"], visits["refTable"], visits["refBack"]) == ("refback", "visit_occurrence", "person_id")


def test_every_data_column_carries_its_omop_field(derived, model):
    for row in model:
        if row["columnName"] and row["columnType"] != "auto_id" and row["tableName"] not in VOCABULARY:
            found = derived.column(row["tableName"], row["columnName"])
            assert f"omopField:{row['tableName']}.{row['columnName']}" in found["semantics"].split(","), row
    assert derived.column("person", "gender_concept_id")["semantics"] == "omopField:person.gender_concept_id"


def test_a_concept_column_references_the_ontology_of_its_use(derived):
    assert derived.column("person", "gender_concept_id")["refTable"] == "person_gender"
    assert derived.column("person", "gender_concept_id")["columnType"] == "ontology"
    assert derived.column("visit_occurrence", "visit_type_concept_id")["refTable"] == "visit_occurrence_visit_type"
    assert derived.column("payer_plan_period", "stop_reason_source_concept_id")["refTable"] == "payer_stop_reason_source"


def test_each_use_has_its_own_ontology_within_31_characters(derived):
    users = defaultdict(list)
    for row in ontology_columns(derived):
        users[row["refTable"]].append(f"{row['tableName']}.{row['columnName']}")
    declared = {r["tableName"] for r in derived.files["molgenis"] if r["tableType"] == "ONTOLOGIES"}
    assert set(users) == declared
    assert all(len(name) <= 31 for name in declared)
    assert {name for name, uses in users.items() if len(uses) > 1} <= SHARED | {"conditions", "drugs", "procedures", "devices", "observations", "measurements"}


def test_an_ontology_holds_exactly_the_concepts_the_derived_data_references(derived):
    referenced = defaultdict(set)
    for row in ontology_columns(derived):
        for data in derived.table(row["tableName"]):
            cell = data.get(row["columnName"], "")
            referenced[row["refTable"]] |= {v for v in cell.split(",") if v} if row["columnType"] == "ontology_array" else {cell} - {""}
    declared = {r["tableName"] for r in derived.files["molgenis"] if r["tableType"] == "ONTOLOGIES"}
    for name in declared:
        terms = [r["name"] for r in derived.table(name)]
        assert len(terms) == len(set(terms)), name
        assert set(terms) == referenced[name], name


def test_an_ontology_term_holds_the_concept_with_its_athena_address(derived):
    terms = {r["name"]: r for r in derived.table("person_gender")}
    assert set(terms) == {"MALE", "FEMALE"}
    assert terms["MALE"] == {
        "name": "MALE", "label": "MALE", "code": "M", "codesystem": "Gender",
        "ontologyTermURI": ATHENA + "8507", "tags": "domain:Gender,class:Gender",
    }
    assert {r["name"] for r in derived.table("visit_occurrence_visit")} == {"Inpatient Visit", "Outpatient Visit"}
    assert "No matching concept" in {r["name"] for r in derived.table("cost_cost_type")}


def test_a_term_name_is_the_cleaned_concept_name_and_the_label_the_full_one(model, source):
    source["concept"] += [
        {"concept_id": "7001", "concept_name": "Heart rate [#/min]", "domain_id": "Gender", "vocabulary_id": "Gender", "concept_class_id": "Gender", "concept_code": "H1"},
        {"concept_id": "7002", "concept_name": "Heart rate (#/min)", "domain_id": "Gender", "vocabulary_id": "Gender", "concept_class_id": "Gender", "concept_code": "H2"},
        {"concept_id": "7003", "concept_name": "", "domain_id": "Gender", "vocabulary_id": "Gender", "concept_class_id": "Gender", "concept_code": "H3"},
        {"concept_id": "7004", "concept_name": "25 hydroxy " + "x" * 80, "domain_id": "Gender", "vocabulary_id": "Gender", "concept_class_id": "Gender", "concept_code": "H4"},
    ]
    for person, concept in zip(source["person"], ("7001", "7002", "7003", "7004")):
        person["gender_concept_id"] = concept
    result = convert(model, source, "T")
    terms = {r["label"]: r["name"] for r in Derived(*result).table("person_gender")}
    assert terms["Heart rate [#/min]"] == "Heart rate min"
    assert terms["Heart rate (#/min)"] == "Heart rate min 7002"
    assert terms[""] == "concept 7003"
    assert terms["25 hydroxy " + "x" * 80] == ("concept 25 hydroxy " + "x" * 80)[: 63 - len(" 7004")]


def test_a_verbatim_table_and_column_keep_the_label_and_description_of_the_cdm_model(model, derived):
    described = [r for r in model if r["description"] and r["tableName"] in {t["tableName"] for t in derived.files["molgenis"]}]
    assert len(described) > 300
    for row in described:
        found = [r for r in derived.files["molgenis"] if (r["tableName"], r["columnName"]) == (row["tableName"], row["columnName"])]
        assert [(r["label"], r["description"]) for r in found] == [(row["label"], row["description"])], row


def test_a_visit_column_heading_and_multiselect_label_names_the_full_concept(derived):
    assert derived.column("visit_occurrence", "Hematocrit Volume Fraction of Blood by Automated count")["label"] == "Hematocrit [Volume Fraction] of Blood by Automated count"
    assert derived.column("visit_occurrence", "CBC panel Blood")["label"] == "CBC panel [Blood]"
    assert derived.column("visit_occurrence", "Heart rate min 3027019")["label"] == "Heart rate (#/min)"
    assert derived.column("visit_occurrence", "Observations 44818701")["label"] == "Observations From physical examination"
