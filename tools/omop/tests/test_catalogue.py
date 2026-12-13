import pytest
from conftest import Derived
from omop import catalogue
from omop.convert import ConversionError
from conftest import URL
from test_job import Server

EVENT_CONCEPTS = {
    "measurement": "measurement_concept_id",
    "observation": "observation_concept_id",
    "condition_occurrence": "condition_concept_id",
    "drug_exposure": "drug_concept_id",
    "procedure_occurrence": "procedure_concept_id",
    "device_exposure": "device_concept_id",
}


def build(source, schema="omop"):
    return Derived(*catalogue.build(schema, source))


def variables_of(result, table):
    return {r["name"]: r for r in result.table("Variables") if r["table"] == table}


def test_the_resource_is_a_collection_named_after_the_schema_with_the_cdm_source_name_type_and_hricore_false(source):
    result = build(source)
    assert result.table("Collections") == [{"id": "omop", "name": "Hand-built fixture", "type": "Health records", "hricore": "false", "publisher.resource": "omop", "publisher.id": "MOLGENIS"}]
    assert result.table("Organisations") == [{"resource": "omop", "id": "MOLGENIS", "type": "Organisation", "name": "MOLGENIS"}]


def test_the_description_is_the_source_description_when_there_is_one(source):
    source["cdm_source"][0]["source_description"] = "Synthetic persons"
    assert build(source).table("Collections")[0]["description"] == "Synthetic persons"


def test_a_cdm_source_without_a_holder_gives_no_organisation_and_no_publisher(source):
    source["cdm_source"][0]["cdm_holder"] = ""
    result = build(source)
    assert result.table("Organisations") == []
    assert not [k for k in result.table("Collections")[0] if k.startswith("publisher")]


def test_each_event_table_that_holds_facts_is_a_table_and_a_table_without_facts_is_not(source):
    assert {r["name"] for r in build(source).table("Tables")} == set(EVENT_CONCEPTS)
    source["device_exposure"] = []
    result = build(source)
    assert {r["name"] for r in result.table("Tables")} == set(EVENT_CONCEPTS) - {"device_exposure"}
    assert {r["resource"] for r in result.table("Tables")} == {"omop"}
    assert "device_exposure" not in {r["table"] for r in result.table("Variables")}


def test_there_is_one_variable_per_non_zero_concept_the_facts_use_in_the_table_of_its_event(source):
    result = build(source)
    used = {(table, row[column]) for table, column in EVENT_CONCEPTS.items() for row in source[table] if row[column] != "0"}
    assert len(result.table("Variables")) == len(used) > 20
    for table, concept in used:
        assert concept in {r["ontology term URI"].rsplit("/", 1)[1] for r in variables_of(result, table).values()}


def test_a_variable_has_the_column_name_the_full_concept_name_the_athena_address_and_the_commonest_value_format(source):
    measurement, observation, condition = (variables_of(build(source), t) for t in ("measurement", "observation", "condition_occurrence"))
    hematocrit = measurement["Hematocrit Volume Fraction of Blood by Automated count"]
    assert hematocrit["label"] == "Hematocrit [Volume Fraction] of Blood by Automated count"
    assert hematocrit["ontology term URI"] == "https://athena.ohdsi.org/search-terms/terms/3009542"
    assert (hematocrit["resource"], hematocrit["format"]) == ("omop", "decimal")
    assert observation["Smoking"]["format"] == "categorical"
    assert observation["Occupation"]["format"] == "string"
    assert condition["Type 2 diabetes mellitus"]["format"] == "boolean"


def test_two_concepts_with_the_same_cleaned_name_get_the_concept_id_appended(source):
    names = variables_of(build(source), "measurement")
    assert {"Heart rate min", "Heart rate min 3027019"} <= set(names)


def test_a_dataset_that_is_not_cdm_v5_4_is_refused(source):
    source["cdm_source"][0]["cdm_version"] = "5.3"
    with pytest.raises(ConversionError, match="5.3"):
        catalogue.build("omop", source)


def test_a_fact_whose_concept_is_in_no_row_of_concept_refuses_the_run(source):
    source["concept"] = [c for c in source["concept"] if c["concept_id"] != "4249893"]
    with pytest.raises(ConversionError, match=r"procedure_occurrence\.procedure_concept_id names id 4249893"):
        catalogue.build("omop", source)


def test_the_script_creates_a_missing_target_from_the_data_catalogue_template_and_uploads_the_zip(model, source):
    server = Server(model, source, schemas=())
    catalogue.main(["--source", "omop", "--target", "cat"], send=server)
    assert server.created == [{"name": "cat", "template": "DATA_CATALOGUE"}]
    assert [p.url for p in server.posts()] == [f"{URL}/cat/api/zip"]
    assert {"Collections.csv", "Tables.csv", "Variables.csv", "Organisations.csv"} <= set(server.uploaded())


def test_a_source_without_facts_is_refused_before_anything_is_created(model, source, capsys):
    for table in EVENT_CONCEPTS:
        source[table] = []
    server = Server(model, source, schemas=())
    with pytest.raises(SystemExit) as stop:
        catalogue.main(["--source", "my omop", "--target", "cat"], send=server)
    assert stop.value.code == "my omop holds no facts in any event table, so there is nothing to describe"
    assert server.created == [] and server.posts() == []


def test_the_log_names_the_parameters_the_counts_and_the_target_step(model, source, capsys):
    catalogue.main(["--source", "omop", "--target", "cat"], send=Server(model, source, schemas=()))
    lines = capsys.readouterr().out.splitlines()
    steps = ["source: omop", "target: cat", "reading omop", "read: ", "building", "built: Collections 1, Organisations 1, Tables 6, Variables ", "creating target cat from DATA_CATALOGUE", "uploading ", "done"]
    positions = [next(i for i, line in enumerate(lines) if line.startswith(step)) for step in steps]
    assert positions == sorted(positions)
