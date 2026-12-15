import { describe, expect, it } from "vitest";
import type { IColumn } from "../../../../metadata-utils/src/types";
import {
  evaluate,
  parseExpression,
  toJavaScript,
} from "../../../app/util/poc/formExpression";

const columns = [
  { id: "sex", label: "sex", columnType: "ENUM" },
  { id: "pregnant", label: "pregnant", columnType: "BOOL" },
  { id: "weeks", label: "weeks", columnType: "INT" },
  { id: "usesMedication", label: "uses medication", columnType: "BOOL" },
  { id: "patient", label: "patient", columnType: "REF" },
] as IColumn[];

function check(text: string, row: Record<string, unknown>): boolean {
  return evaluate(parseExpression(text, columns), row);
}

function errorOf(text: string): string {
  try {
    parseExpression(text, columns);
    return "";
  } catch (error) {
    return (error as Error).message;
  }
}

describe("formExpression", () => {
  it("evaluates comparisons, and/or/not, in and empty", () => {
    const row = {
      sex: "female",
      pregnant: true,
      weeks: 12,
      usesMedication: null,
    };
    expect(check('sex = "female" and pregnant = yes', row)).toBe(true);
    expect(check('sex = "FEMALE"', row)).toBe(true);
    expect(check("weeks > 10 and weeks <= 12", row)).toBe(true);
    expect(check('not (sex in ("male", "other"))', row)).toBe(true);
    expect(check("`uses medication` is empty", row)).toBe(true);
    expect(check("weeks is not empty or pregnant = no", row)).toBe(true);
    expect(check("pregnant", row)).toBe(true);
    expect(check("weeks > 20", { weeks: null })).toBe(false);
  });

  it("compares a reference by its key", () => {
    expect(check('patient = "P1"', { patient: { id: "P1" } })).toBe(true);
  });

  it("explains mistakes in plain words", () => {
    expect(errorOf('sex == "female"')).toBe('Use "=" instead of "==".');
    expect(errorOf("pregnant = yes && weeks > 0")).toContain(
      'Use "and" or "or"'
    );
    expect(errorOf("uses medication = yes")).toBe(
      "Put a field name with spaces between backticks: `uses medication`."
    );
    expect(errorOf("weks > 1")).toBe(
      'There is no field "weks". Did you mean "weeks"?'
    );
    expect(errorOf('sex = "female')).toContain("no closing");
    expect(errorOf("sex =")).toBe(
      "Expected a field or a value but the condition ended."
    );
  });

  it("can be written as an EMX2 visible expression", () => {
    expect(
      toJavaScript(
        parseExpression('sex = "female" and pregnant = yes', columns)
      )
    ).toBe('(sex === "female" && pregnant === true)');
    expect(
      toJavaScript(parseExpression("`uses medication` = yes", columns))
    ).toBe("usesMedication === true");
  });
});
