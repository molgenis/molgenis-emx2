import { columnValueToLabel } from "../../../app/utils/toLabel";
import { describe, expect, test } from "vitest";

describe("rowToLabel", () => {
  test("it should return the label according to the template", () => {
    const object = { id: "someid", name: "naam", otherField: "bla" };
    const labelTemplate = "${otherField}";
    const result = columnValueToLabel(object, labelTemplate);
    expect(result).toEqual("bla");
  });

  test("it should return an empty string if the label is empty", () => {
    const object = { id: "someid", primaryKey: { id: "primKey" } };
    const labelTemplate = "${nonExistantField}";
    const result = columnValueToLabel(object, labelTemplate);
    expect(result).toEqual("");
  });
});

describe("columnValueToLabel", () => {
  test("it should return the label according to the template", () => {
    const object = { id: "someid", name: "naam", otherField: "bla" };
    const labelTemplate = "${otherField}";
    const result = columnValueToLabel(object, labelTemplate);
    expect(result).toEqual("bla");
  });

  test("it should return the primary key if the label is empty", () => {
    const object = { id: "someid", primaryKey: { id: "primKey" } };
    const labelTemplate = "${nonExistantField}";
    const result = columnValueToLabel(object, labelTemplate);
    expect(result).toEqual(" primKey");
  });

  test("it should return the name if the label is empty and there is no primaryKey", () => {
    const object = { id: "someid", name: "naam" };
    const labelTemplate = "${nonExistantField}";
    const result = columnValueToLabel(object, labelTemplate);
    expect(result).toEqual("naam");
  });

  test("it should return the id if the label is empty and there is no primaryKey or name", () => {
    const object = { id: "someid" };
    const labelTemplate = "${nonExistantField}";
    const result = columnValueToLabel(object, labelTemplate);
    expect(result).toEqual("someid");
  });
});
