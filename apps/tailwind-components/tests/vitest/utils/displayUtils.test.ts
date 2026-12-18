import { describe, expect, test } from "vitest";
import type { IColumn, IRow } from "../../../../metadata-utils/src/types";
import {
  resolveDisplay,
  titleOfColumns,
  titleText,
} from "../../../app/utils/displayUtils";

function column(overrides: Partial<IColumn> & Pick<IColumn, "id">): IColumn {
  return {
    columnType: "STRING",
    label: overrides.id,
    ...overrides,
  };
}

describe("resolveDisplay", () => {
  test("with no config, builds every slot from structural metadata alone", () => {
    const columns: IColumn[] = [
      column({ id: "lastName", key: 1, position: 2 }),
      column({ id: "firstName", key: 1, position: 1 }),
      column({ id: "bio", columnType: "TEXT", position: 3 }),
      column({ id: "email", position: 4 }),
      column({ id: "phone", position: 5 }),
      column({ id: "otherKey", key: 2, position: 6 }),
    ];

    const result = resolveDisplay(columns);

    expect(result.subtitleColumn).toBeUndefined();
    expect(result.descriptionColumn?.id).toEqual("bio");
    expect(result.detailColumns.map((c) => c.id)).toEqual(["email", "phone"]);
    expect(result.logoColumn).toBeUndefined();
  });

  test("descriptionColumn defaults to the first TEXT column, returned as a column", () => {
    const bioColumn = column({ id: "bio", columnType: "TEXT", position: 2 });
    const columns: IColumn[] = [
      column({ id: "id", key: 1, position: 1 }),
      bioColumn,
    ];

    const result = resolveDisplay(columns);

    expect(result.descriptionColumn).toEqual(bioColumn);
  });

  test("displays place each column in its slot, and DETAIL columns keep column order", () => {
    const columns: IColumn[] = [
      column({ id: "acronym", key: 1, position: 1 }),
      column({ id: "name", display: "TITLE", position: 2 }),
      column({ id: "tagline", display: "SUBTITLE", position: 3 }),
      column({
        id: "about",
        columnType: "TEXT",
        display: "DESCRIPTION",
        position: 4,
      }),
      column({ id: "logo", columnType: "FILE", display: "LOGO", position: 5 }),
      column({ id: "b", display: "DETAIL", position: 6 }),
      column({ id: "a", display: "DETAIL", position: 7 }),
      column({ id: "undisplayed", position: 8 }),
    ];

    const result = resolveDisplay(columns);

    expect(result.subtitleColumn?.id).toEqual("tagline");
    expect(result.descriptionColumn?.id).toEqual("about");
    expect(result.logoColumn?.id).toEqual("logo");
    expect(result.detailColumns.map((c) => c.id)).toEqual(["b", "a"]);
  });

  test("a SUBTITLE display fills the subtitle slot, and a TITLE does not", () => {
    const titleOnly = resolveDisplay([
      column({ id: "name", display: "TITLE" }),
    ]);
    const subtitleOnly = resolveDisplay([
      column({ id: "tagline", display: "SUBTITLE" }),
    ]);

    expect(titleOnly.subtitleColumn).toBeUndefined();
    expect(subtitleOnly.subtitleColumn?.id).toEqual("tagline");
  });

  test("once any column has a display, the structural defaults no longer apply", () => {
    const columns: IColumn[] = [
      column({ id: "id", key: 1, position: 1 }),
      column({ id: "name", display: "TITLE", position: 2 }),
      column({ id: "bio", columnType: "TEXT", position: 3 }),
      column({ id: "email", position: 4 }),
    ];

    const result = resolveDisplay(columns);

    expect(result.descriptionColumn).toBeUndefined();
    expect(result.detailColumns).toEqual([]);
  });

  test("a nested-list layout is not a slot, so the structural defaults still apply", () => {
    const bioColumn = column({ id: "bio", columnType: "TEXT", position: 2 });
    const result = resolveDisplay([
      column({ id: "id", key: 1, position: 1 }),
      bioColumn,
      column({ id: "pets", display: "CARDS", position: 3 }),
    ]);

    expect(result.descriptionColumn).toEqual(bioColumn);
  });

  test("a HIDDEN column is in no slot, with displays or without", () => {
    const withoutDisplays = resolveDisplay([
      column({ id: "id", key: 1, display: "HIDDEN", position: 1 }),
      column({
        id: "bio",
        columnType: "TEXT",
        display: "HIDDEN",
        position: 2,
      }),
      column({ id: "email", display: "HIDDEN", position: 3 }),
      column({ id: "phone", position: 4 }),
    ]);
    const withRoles = resolveDisplay([
      column({ id: "name", display: "TITLE", position: 1 }),
      column({ id: "secret", display: "HIDDEN", position: 2 }),
    ]);

    expect(withoutDisplays.descriptionColumn).toBeUndefined();
    expect(withoutDisplays.detailColumns.map((c) => c.id)).toEqual(["phone"]);
    expect(withRoles.detailColumns).toEqual([]);
  });

  test("an empty columns array still resolves, with no slots", () => {
    const result = resolveDisplay([]);

    expect(result.subtitleColumn).toBeUndefined();
    expect(result.descriptionColumn).toBeUndefined();
    expect(result.detailColumns).toEqual([]);
    expect(result.logoColumn).toBeUndefined();
  });

  test("a table whose only column is its key has no detail columns", () => {
    const columns: IColumn[] = [column({ id: "id", key: 1, position: 1 })];

    const result = resolveDisplay(columns);

    expect(result.detailColumns).toEqual([]);
  });

  test("a table with no TEXT column has no descriptionColumn", () => {
    const columns: IColumn[] = [
      column({ id: "id", key: 1, position: 1 }),
      column({ id: "name", position: 2 }),
    ];

    const result = resolveDisplay(columns);

    expect(result.descriptionColumn).toBeUndefined();
  });

  test("a table with more than five non-key columns caps detailColumns at five, and excludes key, layout and mg_ columns", () => {
    const columns: IColumn[] = [
      column({ id: "id", key: 1, position: 1 }),
      column({ id: "mg_insertedOn", position: 2 }),
      column({ id: "heading1", columnType: "HEADING", position: 3 }),
      column({ id: "section1", columnType: "SECTION", position: 4 }),
      column({ id: "c1", position: 5 }),
      column({ id: "c2", position: 6 }),
      column({ id: "c3", position: 7 }),
      column({ id: "c4", position: 8 }),
      column({ id: "c5", position: 9 }),
      column({ id: "c6", position: 10 }),
    ];

    const result = resolveDisplay(columns);

    expect(result.detailColumns.map((c) => c.id)).toEqual([
      "c1",
      "c2",
      "c3",
      "c4",
      "c5",
    ]);
  });
});

describe("titleOfColumns", () => {
  test("a TITLE column becomes a template of its value, headed by its label", () => {
    expect(
      titleOfColumns([
        column({ id: "acronym", key: 1 }),
        column({ id: "name", label: "Name", display: "TITLE" }),
      ])
    ).toEqual({ titleTemplate: "${name}", titleHeader: "Name" });
  });

  test("without a TITLE column there is no column title, also not from the key", () => {
    expect(
      titleOfColumns([column({ id: "a", key: 1 }), column({ id: "b", key: 1 })])
    ).toBeUndefined();
  });

  test.each([
    ["${firstName} ${ lastName }", "Ann Lee"],
    ["${chartTitle || id}", "owner1"],
    ['${firstName || "none"}', "Ann"],
  ])(
    "a REF title fills its refLabel %s inside the referenced row only",
    (refLabel, expected) => {
      const title = titleOfColumns([
        column({
          id: "owner",
          label: "Owner",
          columnType: "REF",
          refLabelDefault: refLabel,
          display: "TITLE",
        }),
      ]);
      const row = {
        id: "pet1",
        owner: { id: "owner1", firstName: "Ann", lastName: "Lee" },
      };

      expect(title?.titleHeader).toBe("Owner");
      expect(titleText(row, title?.titleTemplate ?? "")).toBe(expected);
      expect(titleText({ id: "pet1" }, title?.titleTemplate ?? "")).toBe("");
    }
  );

  test("a TITLE column of many values gives no column title", () => {
    expect(
      titleOfColumns([
        column({ id: "tags", columnType: "REF_ARRAY", display: "TITLE" }),
      ])
    ).toBeUndefined();
  });
});

describe("titleText", () => {
  test("fills the template from the row", () => {
    expect(titleText({ name: "Tweety", age: 2 }, "${name} (${age})")).toBe(
      "Tweety (2)"
    );
  });

  test.each<[string, IRow]>([
    ["null", { name: null }],
    ["empty", { name: "" }],
    ["missing", {}],
  ])("gives no text for a %s value, never another field", (_, row) => {
    expect(titleText({ ...row, id: "x" }, "${name}")).toBe("");
  });

  test("leaves out a missing part and keeps the rest", () => {
    expect(titleText({ firstName: "Ann" }, "${firstName} ${lastName}")).toBe(
      "Ann"
    );
  });

  test("gives no text for a field of an empty reference", () => {
    expect(titleText({ contact: null }, "${contact.name}")).toBe("");
  });

  test("reads a field whose name is also a global, such as name, from the row", () => {
    expect(titleText({}, "${name}${top}${status}")).toBe("");
  });
});
