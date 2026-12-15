import type { IColumn } from "../../../../metadata-utils/src/types";

/**
 * A small condition language for form definitions, for example
 *   sex = "female" and pregnant = true
 *   `uses medication` = yes
 *   weeks is not empty
 *   sex in ("female", "other")
 *   not (age < 18)
 * A field is a column id or a column name; a name with spaces is written between backticks.
 * There are no function calls and no access to anything but the values of the row.
 */
export type Expression =
  | { kind: "and" | "or"; left: Expression; right: Expression }
  | { kind: "not"; operand: Expression }
  | { kind: "compare"; operator: Operator; left: Operand; right: Operand }
  | { kind: "empty"; negated: boolean; field: Operand }
  | { kind: "in"; negated: boolean; field: Operand; values: Operand[] }
  | { kind: "value"; operand: Operand };

export type Operator = "=" | "!=" | "<" | ">" | "<=" | ">=";

export type Operand =
  | { kind: "field"; id: string }
  | { kind: "literal"; value: string | number | boolean | null };

export class ExpressionError extends Error {
  constructor(message: string, readonly position: number) {
    super(message);
  }
}

type Token =
  | { type: "word"; text: string; position: number }
  | { type: "field"; text: string; position: number }
  | { type: "string"; text: string; position: number }
  | { type: "number"; text: string; position: number }
  | { type: "symbol"; text: string; position: number }
  | { type: "end"; text: ""; position: number };

const SYMBOLS = ["<=", ">=", "!=", "=", "<", ">", "(", ")", ","];
const KEYWORDS = [
  "and",
  "or",
  "not",
  "is",
  "empty",
  "in",
  "true",
  "false",
  "yes",
  "no",
  "null",
];

function tokenize(text: string): Token[] {
  const tokens: Token[] = [];
  let i = 0;
  while (i < text.length) {
    const char = text[i]!;
    if (/\s/.test(char)) {
      i++;
    } else if (char === '"' || char === "'") {
      const end = text.indexOf(char, i + 1);
      if (end < 0)
        throw new ExpressionError(
          `The text that starts here has no closing ${char}.`,
          i
        );
      tokens.push({
        type: "string",
        text: text.slice(i + 1, end),
        position: i,
      });
      i = end + 1;
    } else if (char === "`") {
      const end = text.indexOf("`", i + 1);
      if (end < 0)
        throw new ExpressionError(
          "The field name that starts here has no closing `.",
          i
        );
      tokens.push({ type: "field", text: text.slice(i + 1, end), position: i });
      i = end + 1;
    } else if (
      /[0-9]/.test(char) ||
      (char === "-" && /[0-9]/.test(text[i + 1] ?? ""))
    ) {
      const match = /^-?[0-9]+(\.[0-9]+)?/.exec(text.slice(i))!;
      tokens.push({ type: "number", text: match[0], position: i });
      i += match[0].length;
    } else if (/[A-Za-z_]/.test(char)) {
      const match = /^[A-Za-z_][A-Za-z0-9_]*/.exec(text.slice(i))!;
      tokens.push({ type: "word", text: match[0], position: i });
      i += match[0].length;
    } else {
      const symbol = SYMBOLS.find((candidate) => text.startsWith(candidate, i));
      if (!symbol) {
        const hint = char === "&" || char === "|" ? ` Use "and" or "or".` : "";
        throw new ExpressionError(`"${char}" is not allowed here.${hint}`, i);
      }
      tokens.push({ type: "symbol", text: symbol, position: i });
      i += symbol.length;
    }
  }
  tokens.push({ type: "end", text: "", position: text.length });
  return tokens;
}

/** Parses a condition. Field names are checked against the columns of the table. */
export function parseExpression(text: string, columns: IColumn[]): Expression {
  const tokens = tokenize(text);
  let index = 0;

  const peek = () => tokens[index]!;
  const isWord = (word: string) =>
    peek().type === "word" && peek().text.toLowerCase() === word;
  const take = () => tokens[index++]!;
  const expectSymbol = (symbol: string) => {
    const token = take();
    if (token.type !== "symbol" || token.text !== symbol) {
      throw new ExpressionError(
        `Expected "${symbol}" ${describe(token)}.`,
        token.position
      );
    }
  };

  function parseOr(): Expression {
    let left = parseAnd();
    while (isWord("or")) {
      take();
      left = { kind: "or", left, right: parseAnd() };
    }
    return left;
  }

  function parseAnd(): Expression {
    let left = parseNot();
    while (isWord("and")) {
      take();
      left = { kind: "and", left, right: parseNot() };
    }
    return left;
  }

  function parseNot(): Expression {
    if (isWord("not")) {
      take();
      return { kind: "not", operand: parseNot() };
    }
    return parseCondition();
  }

  function parseCondition(): Expression {
    if (peek().type === "symbol" && peek().text === "(") {
      take();
      const inner = parseOr();
      expectSymbol(")");
      return inner;
    }
    const left = parseOperand();
    const token = peek();
    if (
      token.type === "symbol" &&
      ["=", "!=", "<", ">", "<=", ">="].includes(token.text)
    ) {
      take();
      if (peek().type === "symbol" && peek().text === "=") {
        throw new ExpressionError(
          `Use "${token.text}" instead of "${token.text}=".`,
          token.position
        );
      }
      return {
        kind: "compare",
        operator: token.text as Operator,
        left,
        right: parseOperand(),
      };
    }
    if (isWord("is")) {
      take();
      const negated = isWord("not") ? (take(), true) : false;
      if (!isWord("empty")) {
        throw new ExpressionError(
          `Expected "empty" ${describe(peek())}.`,
          peek().position
        );
      }
      take();
      return { kind: "empty", negated, field: left };
    }
    if (
      isWord("in") ||
      (isWord("not") && tokens[index + 1]?.text.toLowerCase() === "in")
    ) {
      const negated = isWord("not") ? (take(), true) : false;
      take();
      expectSymbol("(");
      const values = [parseOperand()];
      while (peek().type === "symbol" && peek().text === ",") {
        take();
        values.push(parseOperand());
      }
      expectSymbol(")");
      return { kind: "in", negated, field: left, values };
    }
    return { kind: "value", operand: left };
  }

  function parseOperand(): Operand {
    const token = take();
    if (token.type === "string") return { kind: "literal", value: token.text };
    if (token.type === "number")
      return { kind: "literal", value: Number(token.text) };
    if (token.type === "word") {
      const lower = token.text.toLowerCase();
      if (lower === "true" || lower === "yes")
        return { kind: "literal", value: true };
      if (lower === "false" || lower === "no")
        return { kind: "literal", value: false };
      if (lower === "null") return { kind: "literal", value: null };
      if (KEYWORDS.includes(lower)) {
        throw new ExpressionError(
          `Expected a field or a value ${describe(token)}.`,
          token.position
        );
      }
    }
    if (token.type === "word") {
      const withSpaces = nameWithSpaces(token);
      if (withSpaces) {
        throw new ExpressionError(
          `Put a field name with spaces between backticks: \`${withSpaces}\`.`,
          token.position
        );
      }
    }
    if (token.type === "word" || token.type === "field") {
      return {
        kind: "field",
        id: resolveField(token.text, token.position, columns),
      };
    }
    throw new ExpressionError(
      `Expected a field or a value ${describe(token)}.`,
      token.position
    );
  }

  function nameWithSpaces(first: Token): string | undefined {
    if (columns.some((column) => column.id === first.text)) return undefined;
    let name = first.text;
    for (let next = index; tokens[next]?.type === "word"; next++) {
      name = `${name} ${tokens[next]!.text}`;
      if (
        columns.some((column) => column.label === name || column.name === name)
      )
        return name;
    }
    return undefined;
  }

  const expression = parseOr();
  if (peek().type !== "end") {
    throw new ExpressionError(
      `Did not expect ${describe(peek()).replace(
        /^but found /,
        ""
      )}. Combine conditions with "and" or "or".`,
      peek().position
    );
  }
  return expression;
}

function describe(token: Token): string {
  return token.type === "end"
    ? "but the condition ended"
    : `but found "${token.text}"`;
}

export function resolveField(
  text: string,
  position: number,
  columns: IColumn[]
): string {
  const found = columns.find(
    (column) =>
      column.id === text || column.label === text || column.name === text
  );
  if (found) return found.id;
  const suggestion = closestColumn(text, columns);
  throw new ExpressionError(
    `There is no field "${text}".${
      suggestion ? ` Did you mean "${suggestion}"?` : ""
    }`,
    position
  );
}

export function closestColumn(
  text: string,
  columns: IColumn[]
): string | undefined {
  let best: { name: string; distance: number } | undefined;
  for (const column of columns) {
    for (const name of [column.id, column.label]) {
      if (!name) continue;
      const distance = editDistance(text.toLowerCase(), name.toLowerCase());
      if (!best || distance < best.distance) best = { name, distance };
    }
  }
  return best && best.distance <= Math.max(2, text.length / 3)
    ? best.name
    : undefined;
}

function editDistance(a: string, b: string): number {
  const row = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    let previous = row[0]!;
    row[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const current = row[j]!;
      row[j] = Math.min(
        row[j]! + 1,
        row[j - 1]! + 1,
        previous + (a[i - 1] === b[j - 1] ? 0 : 1)
      );
      previous = current;
    }
  }
  return row[b.length]!;
}

function plain(value: unknown): unknown {
  if (value && typeof value === "object" && !Array.isArray(value)) {
    const values = Object.values(value as Record<string, unknown>);
    return values.length === 1 ? plain(values[0]) : value;
  }
  return value;
}

function valueOf(operand: Operand, row: Record<string, unknown>): unknown {
  return operand.kind === "field" ? plain(row[operand.id]) : operand.value;
}

function isEmpty(value: unknown): boolean {
  return (
    value === null ||
    value === undefined ||
    value === "" ||
    (Array.isArray(value) && value.length === 0)
  );
}

function equals(left: unknown, right: unknown): boolean {
  if (isEmpty(left) && right === null) return true;
  if (typeof left === "string" && typeof right === "string") {
    return left.toLowerCase() === right.toLowerCase();
  }
  return left === right;
}

/** Evaluates a condition against the values of a row. Never runs code. */
export function evaluate(
  expression: Expression,
  row: Record<string, unknown>
): boolean {
  switch (expression.kind) {
    case "and":
      return evaluate(expression.left, row) && evaluate(expression.right, row);
    case "or":
      return evaluate(expression.left, row) || evaluate(expression.right, row);
    case "not":
      return !evaluate(expression.operand, row);
    case "empty":
      return isEmpty(valueOf(expression.field, row)) !== expression.negated;
    case "in": {
      const value = valueOf(expression.field, row);
      const found = expression.values.some((operand) =>
        equals(value, valueOf(operand, row))
      );
      return found !== expression.negated;
    }
    case "value":
      return valueOf(expression.operand, row) === true;
    case "compare": {
      const left = valueOf(expression.left, row);
      const right = valueOf(expression.right, row);
      switch (expression.operator) {
        case "=":
          return equals(left, right);
        case "!=":
          return !equals(left, right);
        default:
          if (isEmpty(left) || isEmpty(right)) return false;
          if (expression.operator === "<")
            return (left as number) < (right as number);
          if (expression.operator === ">")
            return (left as number) > (right as number);
          if (expression.operator === "<=")
            return (left as number) <= (right as number);
          return (left as number) >= (right as number);
      }
    }
  }
}

function operandToJavaScript(operand: Operand): string {
  if (operand.kind === "literal") return JSON.stringify(operand.value);
  return operand.id;
}

/**
 * The same condition as an EMX2 `visible` expression, so that the server can enforce it.
 * Note: string comparison in JavaScript is case sensitive, unlike `evaluate`.
 */
export function toJavaScript(expression: Expression): string {
  switch (expression.kind) {
    case "and":
      return `(${toJavaScript(expression.left)} && ${toJavaScript(
        expression.right
      )})`;
    case "or":
      return `(${toJavaScript(expression.left)} || ${toJavaScript(
        expression.right
      )})`;
    case "not":
      return `!(${toJavaScript(expression.operand)})`;
    case "empty": {
      const field = operandToJavaScript(expression.field);
      const test = `(${field} == null || ${field} === "" || (Array.isArray(${field}) && ${field}.length === 0))`;
      return expression.negated ? `!${test}` : test;
    }
    case "in": {
      const list = `[${expression.values.map(operandToJavaScript).join(", ")}]`;
      const test = `${list}.includes(${operandToJavaScript(expression.field)})`;
      return expression.negated ? `!${test}` : test;
    }
    case "value":
      return `${operandToJavaScript(expression.operand)} === true`;
    case "compare": {
      const operator =
        expression.operator === "="
          ? "==="
          : expression.operator === "!="
          ? "!=="
          : expression.operator;
      return `${operandToJavaScript(
        expression.left
      )} ${operator} ${operandToJavaScript(expression.right)}`;
    }
  }
}
