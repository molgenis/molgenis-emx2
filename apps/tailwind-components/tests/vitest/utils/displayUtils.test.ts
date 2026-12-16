import { describe, expect, test } from "vitest";
import type { IColumn } from "../../../../metadata-utils/src/types";
import { resolveDisplay, type ITitle } from "../../../app/utils/displayUtils";

function column(overrides: Partial<IColumn> & Pick<IColumn, "id">): IColumn {
  return {
    columnType: "STRING",
    label: overrides.id,
    ...overrides,
  };
}

const fallbackTitle: ITitle = { titleTemplate: "${id}", titleHeader: "Id" };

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

    const result = resolveDisplay(columns, fallbackTitle);

    expect(result.titleTemplate).toBe(fallbackTitle.titleTemplate);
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

    const result = resolveDisplay(columns, fallbackTitle);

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

    const result = resolveDisplay(columns, fallbackTitle);

    expect(result).toMatchObject({
      titleTemplate: "${name}",
      titleHeader: "name",
    });
    expect(result.subtitleColumn?.id).toEqual("tagline");
    expect(result.descriptionColumn?.id).toEqual("about");
    expect(result.logoColumn?.id).toEqual("logo");
    expect(result.detailColumns.map((c) => c.id)).toEqual(["b", "a"]);
  });

  test("a SUBTITLE display fills the subtitle slot, and a TITLE does not", () => {
    const titleOnly = resolveDisplay(
      [column({ id: "name", display: "TITLE" })],
      fallbackTitle
    );
    const subtitleOnly = resolveDisplay(
      [column({ id: "tagline", display: "SUBTITLE" })],
      fallbackTitle
    );

    expect(titleOnly.subtitleColumn).toBeUndefined();
    expect(subtitleOnly.subtitleColumn?.id).toEqual("tagline");
    expect(subtitleOnly.titleTemplate).toBe(fallbackTitle.titleTemplate);
  });

  test("once any column has a display, the structural defaults no longer apply", () => {
    const columns: IColumn[] = [
      column({ id: "id", key: 1, position: 1 }),
      column({ id: "name", display: "TITLE", position: 2 }),
      column({ id: "bio", columnType: "TEXT", position: 3 }),
      column({ id: "email", position: 4 }),
    ];

    const result = resolveDisplay(columns, fallbackTitle);

    expect(result).toMatchObject({
      titleTemplate: "${name}",
      titleHeader: "name",
    });
    expect(result.descriptionColumn).toBeUndefined();
    expect(result.detailColumns).toEqual([]);
  });

  test("a nested-list layout is not a slot, so the structural defaults still apply", () => {
    const bioColumn = column({ id: "bio", columnType: "TEXT", position: 2 });
    const result = resolveDisplay(
      [
        column({ id: "id", key: 1, position: 1 }),
        bioColumn,
        column({ id: "pets", display: "CARDS", position: 3 }),
      ],
      fallbackTitle
    );

    expect(result.descriptionColumn).toEqual(bioColumn);
  });

  test("a HIDDEN column is in no slot, with displays or without", () => {
    const withoutDisplays = resolveDisplay(
      [
        column({ id: "id", key: 1, display: "HIDDEN", position: 1 }),
        column({
          id: "bio",
          columnType: "TEXT",
          display: "HIDDEN",
          position: 2,
        }),
        column({ id: "email", display: "HIDDEN", position: 3 }),
        column({ id: "phone", position: 4 }),
      ],
      fallbackTitle
    );
    const withRoles = resolveDisplay(
      [
        column({ id: "name", display: "TITLE", position: 1 }),
        column({ id: "secret", display: "HIDDEN", position: 2 }),
      ],
      fallbackTitle
    );

    expect(withoutDisplays.titleTemplate).toBe(fallbackTitle.titleTemplate);
    expect(withoutDisplays.descriptionColumn).toBeUndefined();
    expect(withoutDisplays.detailColumns.map((c) => c.id)).toEqual(["phone"]);
    expect(withRoles.detailColumns).toEqual([]);
  });

  test("an empty columns array still resolves, with no title and no other slots", () => {
    const result = resolveDisplay([], fallbackTitle);

    expect(result.titleTemplate).toBe(fallbackTitle.titleTemplate);
    expect(result.subtitleColumn).toBeUndefined();
    expect(result.descriptionColumn).toBeUndefined();
    expect(result.detailColumns).toEqual([]);
    expect(result.logoColumn).toBeUndefined();
  });

  test("a table whose only column is its key has no detail columns", () => {
    const columns: IColumn[] = [column({ id: "id", key: 1, position: 1 })];

    const result = resolveDisplay(columns, fallbackTitle);

    expect(result.detailColumns).toEqual([]);
  });

  test("a table with no TEXT column has no descriptionColumn", () => {
    const columns: IColumn[] = [
      column({ id: "id", key: 1, position: 1 }),
      column({ id: "name", position: 2 }),
    ];

    const result = resolveDisplay(columns, fallbackTitle);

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

    const result = resolveDisplay(columns, fallbackTitle);

    expect(result.detailColumns.map((c) => c.id)).toEqual([
      "c1",
      "c2",
      "c3",
      "c4",
      "c5",
    ]);
  });

  test.each([
    ["a single key", [column({ id: "a", key: 1, position: 1 })]],
    [
      "a composite key",
      [
        column({ id: "a", key: 1, position: 1 }),
        column({ id: "b", key: 1, position: 2 }),
      ],
    ],
  ])(
    "without a TITLE column, the title of a table with %s is the row label, not a key column",
    (_, columns) => {
      const title = { titleTemplate: "${a}", titleHeader: "A" };
      const result = resolveDisplay(columns, title);

      expect(result).toMatchObject(title);
    }
  );

  test("a REF title reads its refLabel from inside the referenced row", () => {
    const result = resolveDisplay(
      [
        column({
          id: "owner",
          label: "Owner",
          columnType: "REF",
          refLabelDefault: "${firstName} ${ lastName }",
          display: "TITLE",
        }),
      ],
      fallbackTitle
    );

    expect(result).toMatchObject({
      titleTemplate: "${owner.firstName} ${owner.lastName}",
      titleHeader: "Owner",
    });
  });

  test("a TITLE column of many values gives way to the row label", () => {
    const title = { titleTemplate: "${tags}", titleHeader: "Tags" };
    const result = resolveDisplay(
      [column({ id: "tags", columnType: "REF_ARRAY", display: "TITLE" })],
      title
    );

    expect(result).toMatchObject(title);
  });
});
