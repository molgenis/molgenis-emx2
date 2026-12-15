import fetchGraphql from "../../../../tailwind-components/app/composables/fetchGraphql";

/** Lists up to this size are shown in full; larger lists are searched on the server. */
export const SMALL_LIST = 25;
const SEARCH_LIMIT = 20;
const SEARCH_FETCH = 50;
const RESOLVE_BATCH = 40;

export interface IRefTarget {
  schemaId: string;
  tableId: string;
  keyId: string;
  isOntology: boolean;
  labelTemplate?: string;
}

export interface IRefOption {
  key: string;
  label: string;
  detail?: string;
}

export type IResolution =
  | { status: "ok"; key: string }
  | { status: "none"; suggestions: string[] }
  | { status: "ambiguous"; options: IRefOption[] };

/** Splits the text of a cell with more than one reference. */
export function splitRefs(text: string): string[] {
  const separator = text.includes(";") ? ";" : text.includes("\n") ? "\n" : ",";
  return text
    .split(separator)
    .map((part) => part.trim())
    .filter((part) => part !== "");
}

export function joinRefs(keys: string[]): string {
  return keys.join("; ");
}

/** Fields of a reference label such as `${firstName} ${lastName}`, without running it. */
function templateFields(template: string | undefined): string[] {
  if (!template) return [];
  return [...template.matchAll(/\$\{\s*([A-Za-z_][\w.]*)\s*\}/g)].map(
    (match) => match[1]!
  );
}

function selection(target: IRefTarget): string {
  if (target.isOntology) return `${target.keyId} label code parent{name}`;
  const nested = new Map<string, Set<string>>();
  const flat = new Set<string>([target.keyId]);
  for (const field of templateFields(target.labelTemplate)) {
    const [head, ...rest] = field.split(".");
    if (rest.length === 0) flat.add(head!);
    else nested.set(head!, (nested.get(head!) ?? new Set()).add(rest[0]!));
  }
  return [
    ...flat,
    ...[...nested].map(([head, fields]) => `${head}{${[...fields].join(" ")}}`),
  ].join(" ");
}

function valueAt(row: Record<string, any>, path: string): string {
  const value = path
    .split(".")
    .reduce<any>((current, part) => current?.[part], row);
  return value === null || value === undefined ? "" : String(value);
}

/** Fills in a reference label; only field names are allowed, nothing is evaluated. */
function applyLabel(
  template: string | undefined,
  row: Record<string, any>
): string {
  if (!template) return "";
  return template
    .replace(/\$\{\s*([A-Za-z_][\w.]*)\s*\}/g, (_, path: string) =>
      valueAt(row, path)
    )
    .trim();
}

function toOption(target: IRefTarget, row: Record<string, any>): IRefOption {
  const key = String(row[target.keyId]);
  if (target.isOntology) {
    return {
      key,
      label: row.label || key,
      detail:
        [row.parent?.name, row.code].filter(Boolean).join(" · ") || undefined,
    };
  }
  const label = applyLabel(target.labelTemplate, row);
  return { key, label: label || key };
}

function rank(option: IRefOption, lower: string): number {
  const texts = [option.label.toLowerCase(), option.key.toLowerCase()];
  if (texts.some((text) => text === lower)) return 0;
  if (texts.some((text) => text.startsWith(lower))) return 1;
  if (
    texts.some((text) =>
      text.split(/[\s,()/-]+/).some((word) => word.startsWith(lower))
    )
  )
    return 2;
  return 3;
}

/** Puts the best matches first: exact, then starts with, then a word starts with, then the rest. */
export function byRelevance(
  options: IRefOption[],
  terms: string
): IRefOption[] {
  const lower = terms.trim().toLowerCase();
  return options
    .map((option, index) => ({ option, score: rank(option, lower), index }))
    .sort((a, b) => a.score - b.score || a.index - b.index)
    .map(({ option }) => option);
}

/** The text as typed, and in the spellings that keys and terms most often have. */
function spellingsOf(text: string): string[] {
  const lower = text.toLowerCase();
  const capitalized = lower.charAt(0).toUpperCase() + lower.slice(1);
  const titled = lower.replace(/\b\p{L}/gu, (letter) => letter.toUpperCase());
  return [text, lower, capitalized, titled, text.toUpperCase()];
}

export class RefLookup {
  private counts = new Map<string, Promise<number>>();
  private smallLists = new Map<string, Promise<IRefOption[]>>();
  private resolved = new Map<string, IResolution>();

  private id(target: IRefTarget): string {
    return `${target.schemaId}/${target.tableId}`;
  }

  count(target: IRefTarget): Promise<number> {
    const id = this.id(target);
    if (!this.counts.has(id)) {
      this.counts.set(
        id,
        fetchGraphql(
          target.schemaId,
          `{${target.tableId}_agg{count}}`,
          {}
        ).then((data) => data[`${target.tableId}_agg`].count as number)
      );
    }
    return this.counts.get(id)!;
  }

  private all(target: IRefTarget): Promise<IRefOption[]> {
    const id = this.id(target);
    if (!this.smallLists.has(id)) {
      this.smallLists.set(
        id,
        fetchGraphql(
          target.schemaId,
          `{${target.tableId}(limit:${SMALL_LIST}){${selection(target)}}}`,
          {}
        ).then((data) =>
          (data[target.tableId] ?? []).map((row: any) => toOption(target, row))
        )
      );
    }
    return this.smallLists.get(id)!;
  }

  /** Options for the editor: all of a small list, or the best matches of a large one. */
  async search(
    target: IRefTarget,
    terms: string
  ): Promise<{ options: IRefOption[]; total: number; isSmall: boolean }> {
    const total = await this.count(target);
    if (total <= SMALL_LIST) {
      const lower = terms.trim().toLowerCase();
      const options = (await this.all(target)).filter(
        (option) =>
          !lower ||
          option.key.toLowerCase().includes(lower) ||
          option.label.toLowerCase().includes(lower)
      );
      return {
        options: lower ? byRelevance(options, lower) : options,
        total: options.length,
        isSmall: true,
      };
    }
    if (!terms.trim()) return { options: [], total, isSmall: false };
    const data = await fetchGraphql(
      target.schemaId,
      `query($s:String){${
        target.tableId
      }(search:$s,limit:${SEARCH_FETCH}){${selection(target)}} ${
        target.tableId
      }_agg(search:$s){count}}`,
      { s: terms.trim() }
    );
    return {
      options: byRelevance(
        (data[target.tableId] ?? []).map((row: any) => toOption(target, row)),
        terms
      ).slice(0, SEARCH_LIMIT),
      total: data[`${target.tableId}_agg`].count,
      isSmall: false,
    };
  }

  cached(target: IRefTarget, text: string): IResolution | undefined {
    return this.resolved.get(`${this.id(target)}|${text}`);
  }

  /**
   * Finds the key for each text: first an exact match on the key (or on the label of an ontology
   * term) in a few common spellings, then a case-insensitive match among the search results.
   */
  async resolve(target: IRefTarget, texts: string[]): Promise<void> {
    const todo = [...new Set(texts)].filter(
      (text) => !this.cached(target, text)
    );
    if (todo.length === 0) return;
    const store = (text: string, resolution: IResolution) =>
      this.resolved.set(`${this.id(target)}|${text}`, resolution);
    const decide = (text: string, options: IRefOption[]): boolean => {
      const lower = text.toLowerCase();
      const byKey = options.filter(
        (option) => option.key.toLowerCase() === lower
      );
      const byLabel = options.filter(
        (option) => option.label.toLowerCase() === lower
      );
      const matches = byKey.length ? byKey : byLabel;
      if (matches.length === 1)
        store(text, { status: "ok", key: matches[0]!.key });
      else if (matches.length > 1)
        store(text, { status: "ambiguous", options: matches });
      return matches.length > 0;
    };

    const spellings = [...new Set(todo.flatMap(spellingsOf))];
    const equals = { equals: spellings };
    const filter = target.isOntology
      ? { _or: [{ [target.keyId]: equals }, { label: equals }] }
      : { [target.keyId]: equals };
    const exact = await fetchGraphql(
      target.schemaId,
      `query($f:${target.tableId}Filter){${target.tableId}(filter:$f,limit:${
        spellings.length * 2
      }){${selection(target)}}}`,
      { f: filter }
    );
    const exactOptions: IRefOption[] = (exact[target.tableId] ?? []).map(
      (row: any) => toOption(target, row)
    );
    const rest = todo.filter((text) => !decide(text, exactOptions));

    for (let start = 0; start < rest.length; start += RESOLVE_BATCH) {
      const batch = rest.slice(start, start + RESOLVE_BATCH);
      const variables = Object.fromEntries(
        batch.map((text, index) => [`s${index}`, text])
      );
      const query = `query(${batch
        .map((_, index) => `$s${index}:String`)
        .join(",")}){${batch
        .map(
          (_, index) =>
            `r${index}:${
              target.tableId
            }(search:$s${index},limit:${SEARCH_FETCH}){${selection(target)}}`
        )
        .join(" ")}}`;
      const data = await fetchGraphql(target.schemaId, query, variables);
      batch.forEach((text, index) => {
        const options = byRelevance(
          (data[`r${index}`] ?? []).map((row: any) => toOption(target, row)),
          text
        );
        if (!decide(text, options)) {
          store(text, {
            status: "none",
            suggestions: options.slice(0, 3).map((option) => option.label),
          });
        }
      });
    }
  }
}
