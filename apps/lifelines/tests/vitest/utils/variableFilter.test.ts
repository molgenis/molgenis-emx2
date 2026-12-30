import { describe, expect, it } from "vitest";
import { toVariableFilter } from "../../../app/utils/variableFilter";

describe("toVariableFilter", () => {
  it("has no conditions without a section and search", () => {
    expect(toVariableFilter(null, "  ")).toEqual({ _and: [] });
  });

  it("selects the variables of a subsection", () => {
    expect(
      toVariableFilter({ type: "subsection", name: "Smoking" }, "")
    ).toEqual({ _and: [{ subsections: { name: { equals: ["Smoking"] } } }] });
  });

  it("selects the variables of all subsections of a section", () => {
    expect(
      toVariableFilter({ type: "section", name: "Lifestyle" }, "")
    ).toEqual({
      _and: [
        { subsections: { sections: { name: { equals: ["Lifestyle"] } } } },
      ],
    });
  });

  it("searches in variables, definitions, subvariables and variants", () => {
    const matches = { like: ["smoking"] };
    expect(toVariableFilter(null, "smoking")).toEqual({
      _and: [
        {
          _or: [
            { name: matches },
            { label: matches },
            { definition_en: matches },
            { definition_nl: matches },
            { subvariables: { name: matches } },
            { subvariables: { label: matches } },
            { variants: { name: matches } },
          ],
        },
      ],
    });
  });

  it("combines the section with a condition for each word", () => {
    const filter = toVariableFilter(
      { type: "subsection", name: "Smoking" },
      " week  65+ "
    );
    expect(filter._and).toHaveLength(3);
  });

  it("does not use typed characters as wildcards", () => {
    const filter = JSON.stringify(toVariableFilter(null, "SMOKING_01"));
    expect(filter).toContain(JSON.stringify("SMOKING\\_01"));
  });
});
