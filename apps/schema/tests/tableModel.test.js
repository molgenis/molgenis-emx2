const test = require("node:test");
const assert = require("node:assert");
const path = require("node:path");
const { pathToFileURL } = require("node:url");

const moduleUrl = pathToFileURL(
  path.join(__dirname, "..", "src", "tableModel.ts")
);

test("a column of a table marked for deletion is dropped", async () => {
  const { isColumnOwnerDropped } = await import(moduleUrl);
  const table = { name: "Person", oldName: "Person", drop: true };
  assert.strictEqual(isColumnOwnerDropped(table, { table: "Person" }), true);
});

test("a column of a table that is kept is not dropped", async () => {
  const { isColumnOwnerDropped } = await import(moduleUrl);
  const table = { name: "Person", oldName: "Person" };
  assert.strictEqual(isColumnOwnerDropped(table, { table: "Person" }), false);
});

test("a column of a subclass marked for deletion is dropped", async () => {
  const { isColumnOwnerDropped } = await import(moduleUrl);
  const table = {
    name: "Person",
    oldName: "Person",
    subclasses: [
      { name: "Student", oldName: "Student" },
      { name: "Employee", oldName: "Employee", drop: true },
    ],
  };
  assert.strictEqual(isColumnOwnerDropped(table, { table: "Employee" }), true);
  assert.strictEqual(isColumnOwnerDropped(table, { table: "Student" }), false);
});

test("a column of a renamed table follows that table's deletion state", async () => {
  const { isColumnOwnerDropped } = await import(moduleUrl);
  const renamed = { name: "Human", oldName: "Person", drop: true };
  assert.strictEqual(isColumnOwnerDropped(renamed, { table: "Human" }), true);
  assert.strictEqual(
    isColumnOwnerDropped(
      { name: "Human", oldName: "Person" },
      {
        table: "Human",
      }
    ),
    false
  );
});

test("a column of a renamed subclass follows that subclass's deletion state", async () => {
  const { isColumnOwnerDropped } = await import(moduleUrl);
  const table = {
    name: "Person",
    oldName: "Person",
    subclasses: [{ name: "Worker", oldName: "Employee", drop: true }],
  };
  assert.strictEqual(isColumnOwnerDropped(table, { table: "Worker" }), true);
});

test("a column whose owning table is not in this tree is not dropped", async () => {
  const { isColumnOwnerDropped } = await import(moduleUrl);
  const table = { name: "Person", oldName: "Person", drop: true };
  assert.strictEqual(
    isColumnOwnerDropped(table, { table: "Elsewhere" }),
    false
  );
});

test("a newly added column that names no table is not dropped", async () => {
  const { isColumnOwnerDropped } = await import(moduleUrl);
  const newTable = { name: "Person", subclasses: [{ name: "Student" }] };
  assert.strictEqual(isColumnOwnerDropped(newTable, {}), false);
});

test("renaming a table retags the columns it owns", async () => {
  const { applyTableRename } = await import(moduleUrl);
  const table = {
    name: "Human",
    oldName: "Person",
    columns: [
      { name: "firstName", table: "Person" },
      { name: "lastName", table: "Person" },
    ],
  };
  applyTableRename(table, "Person", "Human");
  assert.deepStrictEqual(
    table.columns.map((column) => column.table),
    ["Human", "Human"]
  );
});

test("renaming a subclass retags only the columns of that subclass", async () => {
  const { applyTableRename } = await import(moduleUrl);
  const rootTable = {
    name: "Person",
    oldName: "Person",
    columns: [
      { name: "firstName", table: "Person" },
      { name: "salary", table: "Employee" },
      { name: "grade", table: "Student" },
    ],
    subclasses: [
      { name: "Worker", oldName: "Employee" },
      { name: "Student", oldName: "Student" },
    ],
  };
  applyTableRename(rootTable, "Employee", "Worker");
  assert.deepStrictEqual(
    rootTable.columns.map((column) => column.table),
    ["Person", "Worker", "Student"]
  );
});

test("a table that keeps its name leaves its columns untouched", async () => {
  const { applyTableRename } = await import(moduleUrl);
  const table = {
    name: "Person",
    oldName: "Person",
    columns: [{ name: "firstName", table: "Person" }],
  };
  applyTableRename(table, "Person", "Person");
  assert.deepStrictEqual(
    table.columns.map((column) => column.table),
    ["Person"]
  );
});

test("the save payload of a renamed table keeps its columns", async () => {
  const { applyTableRename, toSaveTables } = await import(moduleUrl);
  const table = {
    name: "Person",
    oldName: "Person",
    columns: [{ name: "firstName", table: "Person" }],
  };
  const schema = { name: "myschema", tables: [table], ontologies: [] };
  table.name = "Human";
  applyTableRename(table, "Person", "Human");
  const payload = toSaveTables(schema);
  assert.deepStrictEqual(
    payload.map((saved) => saved.name),
    ["Human"]
  );
  assert.deepStrictEqual(
    payload[0].columns.map((column) => column.name),
    ["firstName"]
  );
});

test("the save payload of a renamed subclass keeps its columns", async () => {
  const { applyTableRename, toSaveTables } = await import(moduleUrl);
  const subclass = { name: "Employee", oldName: "Employee" };
  const rootTable = {
    name: "Person",
    oldName: "Person",
    columns: [
      { name: "firstName", table: "Person" },
      { name: "salary", table: "Employee" },
    ],
    subclasses: [subclass],
  };
  const schema = { name: "myschema", tables: [rootTable], ontologies: [] };
  subclass.name = "Worker";
  applyTableRename(rootTable, "Employee", "Worker");
  const payload = toSaveTables(schema);
  assert.deepStrictEqual(
    payload.map((saved) => saved.name),
    ["Person", "Worker"]
  );
  assert.deepStrictEqual(
    payload[0].columns.map((column) => column.name),
    ["firstName"]
  );
  assert.deepStrictEqual(
    payload[1].columns.map((column) => column.name),
    ["salary"]
  );
});

test("the save payload sends subclasses as tables of their own", async () => {
  const { toSaveTables } = await import(moduleUrl);
  const schema = {
    name: "myschema",
    tables: [
      {
        name: "Person",
        oldName: "Person",
        columns: [
          { name: "firstName", table: "Person" },
          { name: "salary", table: "Employee" },
        ],
        subclasses: [
          { name: "Employee", oldName: "Employee", inheritName: "Person" },
        ],
      },
    ],
    ontologies: [{ name: "Tags", oldName: "Tags", tableType: "ONTOLOGIES" }],
  };
  const payload = toSaveTables(schema);
  assert.deepStrictEqual(
    payload.map((saved) => saved.name),
    ["Person", "Employee", "Tags"]
  );
  assert.deepStrictEqual(
    payload[0].columns.map((column) => column.name),
    ["firstName"]
  );
  assert.deepStrictEqual(
    payload[1].columns.map((column) => column.name),
    ["salary"]
  );
  assert.strictEqual(payload[0].subclasses, undefined);
});

function saveColumns(columns) {
  return {
    name: "s",
    tables: [{ name: "T", oldName: "T", columns }],
  };
}

test("allowed values of an enum column are trimmed and blanks dropped on save", async () => {
  const { toSaveTables } = await import(moduleUrl);
  const [table] = toSaveTables(
    saveColumns([
      {
        name: "a",
        table: "T",
        columnType: "ENUM",
        allowedValues: [" x ", "", null, "  ", "y"],
      },
      { name: "b", table: "T", columnType: "ENUM_ARRAY", allowedValues: ["z"] },
    ])
  );
  assert.deepStrictEqual(table.columns[0].allowedValues, ["x", "y"]);
  assert.deepStrictEqual(table.columns[1].allowedValues, ["z"]);
});

test("a column changed away from enum does not save its allowed values", async () => {
  const { toSaveTables } = await import(moduleUrl);
  const [table] = toSaveTables(
    saveColumns([
      {
        name: "a",
        table: "T",
        columnType: "STRING",
        allowedValues: ["x", "y"],
      },
      { name: "b", table: "T", columnType: "INT", allowedValues: null },
    ])
  );
  assert.ok(!("allowedValues" in table.columns[0]));
  assert.ok(!("allowedValues" in table.columns[1]));
});

test("group breaks are trimmed and blank ones are not saved", async () => {
  const { toSaveTables } = await import(moduleUrl);
  const [table] = toSaveTables(
    saveColumns([
      {
        name: "a",
        table: "T",
        columnType: "INT",
        groupBreaks: [" 18 ", "", null, "65"],
      },
      { name: "b", table: "T", columnType: "DATE", groupBreaks: ["5 years"] },
    ])
  );
  assert.deepStrictEqual(table.columns[0].groupBreaks, ["18", "65"]);
  assert.deepStrictEqual(table.columns[1].groupBreaks, ["5 years"]);
});

test("a column changed to a type without group breaks does not save them", async () => {
  const { toSaveTables } = await import(moduleUrl);
  const [table] = toSaveTables(
    saveColumns([
      { name: "a", table: "T", columnType: "STRING", groupBreaks: ["18"] },
    ])
  );
  assert.ok(!("groupBreaks" in table.columns[0]));
});

test("a column keeps only the displays its type allows", async () => {
  const { toSaveTables } = await import(moduleUrl);
  const [table] = toSaveTables(
    saveColumns([
      { name: "a", table: "T", columnType: "STRING", display: "CARDS" },
      { name: "b", table: "T", columnType: "ONTOLOGY", display: "LIST" },
      { name: "c", table: "T", columnType: "REF", display: "CARDS" },
      { name: "d", table: "T", columnType: "REF_ARRAY", display: "LIST" },
      { name: "e", table: "T", columnType: "REFBACK", display: "TABLE" },
      { name: "f", table: "T", columnType: "SELECT", display: "LINKS" },
      { name: "g", table: "T", columnType: "RADIO", display: "LINKS" },
      { name: "h", table: "T", columnType: "MULTISELECT", display: "BULLETS" },
      { name: "i", table: "T", columnType: "CHECKBOX", display: "BULLETS" },
      { name: "j", table: "T", columnType: "ONTOLOGY_ARRAY", display: "LIST" },
      { name: "k", table: "T", columnType: "STRING", display: "TITLE" },
      { name: "l", table: "T", columnType: "REF", display: "HIDDEN" },
      { name: "m", table: "T", columnType: "HEADING", display: "TITLE" },
      { name: "n", table: "T", columnType: "SECTION", display: "DETAIL" },
      { name: "o", table: "T", columnType: "FILE", display: "LOGO" },
      { name: "p", table: "T", columnType: "HYPERLINK", display: "LOGO" },
      { name: "q", table: "T", columnType: "REF", display: "LOGO" },
      { name: "r", table: "T", columnType: "FILE", display: "TITLE" },
    ])
  );
  assert.deepStrictEqual(
    table.columns.map((c) => c.display),
    [
      undefined,
      undefined,
      "CARDS",
      "LIST",
      "TABLE",
      "LINKS",
      "LINKS",
      "BULLETS",
      "BULLETS",
      undefined,
      "TITLE",
      "HIDDEN",
      undefined,
      undefined,
      "LOGO",
      undefined,
      undefined,
      undefined,
    ]
  );
});
