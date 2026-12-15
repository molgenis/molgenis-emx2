import { parse, LineCounter, YAMLParseError } from "yaml";
import type {
  IColumn,
  ITableMetaData,
} from "../../../../metadata-utils/src/types";
import {
  ExpressionError,
  parseExpression,
  resolveField,
  type Expression,
} from "./formExpression";

export const FORM_SETTING = "form";

export interface IFormField {
  id: string;
  label?: string;
  help?: string;
  showIf?: Expression;
}

export interface IFormStep {
  title: string;
  intro?: string;
  showIf?: Expression;
  fields: IFormField[];
}

export interface IFormDefinition {
  title?: string;
  steps: IFormStep[];
}

export interface IDefinitionProblem {
  line?: number;
  message: string;
}

export interface IParsedDefinition {
  definition?: IFormDefinition;
  errors: IDefinitionProblem[];
  warnings: IDefinitionProblem[];
}

/** Turns the text of a form definition into steps, and reports problems in plain words. */
export function parseFormDefinition(
  text: string,
  table: ITableMetaData
): IParsedDefinition {
  const errors: IDefinitionProblem[] = [];
  const warnings: IDefinitionProblem[] = [];
  const lineCounter = new LineCounter();
  let raw: any;
  try {
    raw = parse(text, { lineCounter, prettyErrors: true });
  } catch (error) {
    const line =
      error instanceof YAMLParseError ? error.linePos?.[0]?.line : undefined;
    return {
      errors: [
        {
          line,
          message: `The text is not valid YAML: ${
            (error as Error).message.split("\n")[0]
          }`,
        },
      ],
      warnings,
    };
  }

  const columns = table.columns.filter(
    (column) =>
      !["HEADING", "SECTION"].includes(column.columnType) &&
      !column.id.startsWith("mg_")
  );
  const lineOf = (needle: string) => {
    const index = text.indexOf(needle);
    return index < 0 ? undefined : lineCounter.linePos(index).line;
  };

  const condition = (
    source: unknown,
    where: string
  ): Expression | undefined => {
    if (source === undefined || source === null) return undefined;
    try {
      return parseExpression(String(source), columns);
    } catch (error) {
      if (error instanceof ExpressionError) {
        errors.push({
          line: lineOf(String(source)),
          message: `${where}, condition "${source}": ${error.message}`,
        });
        return undefined;
      }
      throw error;
    }
  };

  if (!raw || typeof raw !== "object" || !Array.isArray(raw.steps)) {
    return {
      errors: [
        {
          message: 'A form definition needs a list "steps:". See the example.',
        },
      ],
      warnings,
    };
  }

  const used = new Set<string>();
  const steps: IFormStep[] = raw.steps.map(
    (rawStep: any, stepIndex: number) => {
      const where = `Step ${stepIndex + 1}${
        rawStep?.title ? ` ("${rawStep.title}")` : ""
      }`;
      if (!rawStep || typeof rawStep !== "object") {
        errors.push({ message: `${where} must have a "title" and "fields".` });
        return { title: `Step ${stepIndex + 1}`, fields: [] };
      }
      const fields: IFormField[] = (
        Array.isArray(rawStep.fields) ? rawStep.fields : []
      )
        .map((rawField: any) => {
          const field =
            typeof rawField === "string" ? { field: rawField } : rawField ?? {};
          const name = String(field.field ?? "");
          try {
            const id = resolveField(name, 0, columns);
            if (used.has(id)) {
              warnings.push({
                line: lineOf(name),
                message: `${where}: field "${name}" is already in an earlier step.`,
              });
            }
            used.add(id);
            return {
              id,
              label: field.label,
              help: field.help,
              showIf: condition(field["show-if"], `${where}, field "${name}"`),
            } as IFormField;
          } catch (error) {
            errors.push({
              line: lineOf(name),
              message: `${where}: ${(error as Error).message}`,
            });
            return undefined;
          }
        })
        .filter(
          (field: IFormField | undefined): field is IFormField => !!field
        );
      if (!Array.isArray(rawStep.fields) || fields.length === 0) {
        warnings.push({ message: `${where} has no fields.` });
      }
      return {
        title: String(rawStep.title ?? `Step ${stepIndex + 1}`),
        intro: rawStep.intro,
        showIf: condition(rawStep["show-if"], where),
        fields,
      };
    }
  );

  warnAboutRequiredFields(steps, columns, warnings);
  for (const column of columns) {
    if (!used.has(column.id) && isRequired(column)) {
      warnings.push({
        message: `Field "${
          column.label || column.id
        }" is required in the data model but is not in the form, so the form can never be saved.`,
      });
    }
  }

  return { definition: { title: raw.title, steps }, errors, warnings };
}

function isRequired(column: IColumn): boolean {
  return column.required === true || column.required === "true";
}

function warnAboutRequiredFields(
  steps: IFormStep[],
  columns: IColumn[],
  warnings: IDefinitionProblem[]
) {
  for (const step of steps) {
    for (const field of step.fields) {
      const column = columns.find((candidate) => candidate.id === field.id)!;
      if (isRequired(column) && (field.showIf || step.showIf)) {
        warnings.push({
          message: `Field "${
            column.label || column.id
          }" is required in the data model, but the form can hide it ("${
            step.title
          }"). When it is hidden, the answers cannot be saved.`,
        });
      }
    }
  }
}

export const EXAMPLE_DEFINITION = `title: Intake
steps:
  - title: About the patient
    intro: Fill in the details as on the referral letter.
    fields:
      - id
      - name
      - birth date
      - sex
  - title: Pregnancy
    show-if: sex = "female"
    intro: These questions are only for female patients.
    fields:
      - pregnant
      - field: weeks
        show-if: pregnant = yes
        help: Count from the first day of the last period.
  - title: Medication
    fields:
      - field: uses medication
        label: Does the patient use any medication?
`;
