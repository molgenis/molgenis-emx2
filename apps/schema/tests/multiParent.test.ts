import { flushPromises, mount, VueWrapper } from "@vue/test-utils";
import { request } from "graphql-request";
import mermaid from "mermaid";
import { beforeEach, describe, expect, test, vi } from "vitest";
import ColumnEditModal from "../src/components/ColumnEditModal.vue";
import PrintViewList from "../src/components/PrintViewList.vue";
import PrintViewTable from "../src/components/PrintViewTable.vue";
import Schema from "../src/components/Schema.vue";
import SchemaDiagram from "../src/components/SchemaDiagram.vue";
import {
  addOldNamesAndRemoveMeta,
  convertToSubclassTables,
} from "../src/utils";

vi.mock("graphql-request", () => ({ request: vi.fn() }));
vi.mock("mermaid", () => ({
  default: {
    initialize: vi.fn(),
    render: vi.fn(async () => ({ svg: "<svg></svg>" })),
  },
}));

function column(table: string, name: string, extra = {}) {
  return { name, table, columnType: "STRING", position: 1, ...extra };
}

function inherited(table: string, name: string) {
  return column(table, name, { inherited: true });
}

function subclass(name: string, parents: string[], columns: object[]) {
  return {
    name,
    tableType: "DATA",
    inheritName: parents[0],
    inheritNames: parents,
    columns,
  };
}

function diamondSchema() {
  return {
    name: "diamond",
    tables: [
      {
        name: "Person",
        tableType: "DATA",
        columns: [column("Person", "id", { key: 1 })],
      },
      subclass(
        "Left",
        ["Person"],
        [inherited("Person", "id"), column("Left", "leftColumn")]
      ),
      subclass(
        "Right",
        ["Person"],
        [inherited("Person", "id"), column("Right", "rightColumn")]
      ),
      subclass(
        "Child",
        ["Left", "Right"],
        [
          inherited("Person", "id"),
          inherited("Left", "leftColumn"),
          inherited("Right", "rightColumn"),
          column("Child", "childColumn"),
        ]
      ),
    ],
  };
}

function selectFields(value: any, selectionSet: any): any {
  if (Array.isArray(value)) {
    return value.map((item) => selectFields(item, selectionSet));
  }
  if (!selectionSet || value === null) {
    return value;
  }
  return Object.fromEntries(
    selectionSet.selections
      .map((field: any) => [field.name.value, field.selectionSet])
      .filter(([name]: [string]) => value[name] !== undefined)
      .map(([name, nested]: [string, any]) => [
        name,
        selectFields(value[name], nested),
      ])
  );
}

let savedTables: any[] = [];

function serveSchema(schema: object) {
  const data = { _session: { schemas: [], roles: ["Manager"] } };
  vi.mocked(request).mockImplementation(
    async (_url: any, document: any, variables?: any) => {
      if (variables) {
        savedTables = variables.tables;
        return {};
      }
      return selectFields(
        { ...data, _schema: schema },
        document.definitions[0].selectionSet
      );
    }
  );
}

async function openEditor(schema: object) {
  serveSchema(schema);
  const wrapper = mount(Schema, {
    global: {
      directives: { scrollTo: {} },
      mocks: { $scrollTo: () => {} },
    },
  });
  await flushPromises();
  return wrapper;
}

function subclassRow(wrapper: VueWrapper, name: string) {
  return wrapper.find(`tr#${name}`);
}

function extendsCell(wrapper: VueWrapper, name: string) {
  return subclassRow(wrapper, name).findAll("td")[1].text();
}

async function click(wrapper: VueWrapper, label: string) {
  await wrapper
    .findAll("button")
    .filter((button) => button.text() === label)[0]
    .trigger("click");
  await flushPromises();
}

async function openDialog(wrapper: VueWrapper, tableName: string) {
  await subclassRow(wrapper, tableName)
    .find("i.fa-pencil-alt")
    .element.closest("button")!
    .click();
  await flushPromises();
}

async function renameRootTable(wrapper: VueWrapper, newName: string) {
  await wrapper
    .findAll("h4")[0]
    .element.parentElement!.querySelector<HTMLElement>("i.fa-pencil-alt")!
    .closest("button")!
    .click();
  await flushPromises();
  await wrapper.find("input#table_name").setValue(newName);
  await click(wrapper, "Apply");
}

function savedTable(name: string) {
  return savedTables.find((table) => table.name === name);
}

function savedColumnNames(tableName: string) {
  return savedTable(tableName).columns.map((c: any) => c.name);
}

beforeEach(() => {
  savedTables = [];
  vi.mocked(mermaid.render).mockClear();
});

describe("a table with several parents in the schema editor", () => {
  test("is saved with both parents and each column on its own table", async () => {
    const wrapper = await openEditor(diamondSchema());

    await openDialog(wrapper, "Child");
    await click(wrapper, "Apply");
    await click(wrapper, "Save");

    expect(savedTable("Child").inheritNames).toEqual(["Left", "Right"]);
    expect(savedTable("Child").inheritName).toBe("Left");
    expect(savedTables.map((table) => table.name).sort()).toEqual([
      "Child",
      "Left",
      "Person",
      "Right",
    ]);
    expect(savedColumnNames("Person")).toEqual(["id"]);
    expect(savedColumnNames("Left")).toEqual(["leftColumn"]);
    expect(savedColumnNames("Right")).toEqual(["rightColumn"]);
    expect(savedColumnNames("Child")).toEqual(["childColumn"]);
  });

  test("is nested once", async () => {
    const wrapper = await openEditor(diamondSchema());

    expect(wrapper.findAll("tr#Child")).toHaveLength(1);
  });

  test("names both parents in the table list", async () => {
    const wrapper = await openEditor(diamondSchema());

    expect(extendsCell(wrapper, "Child")).toBe("extends Left, Right");
    expect(extendsCell(wrapper, "Left")).toBe("extends Person");
  });

  test("still names both parents after its dialog is applied", async () => {
    const wrapper = await openEditor(diamondSchema());

    await openDialog(wrapper, "Child");
    await click(wrapper, "Apply");

    expect(extendsCell(wrapper, "Child")).toBe("extends Left, Right");
  });

  test("shows both parents read-only in its edit dialog", async () => {
    const wrapper = await openEditor(diamondSchema());

    await openDialog(wrapper, "Child");

    const parents = wrapper.find("input#table_extends")
      .element as HTMLInputElement;
    expect(parents.value).toBe("Left, Right");
    expect(parents.readOnly).toBe(true);
  });

  test("names every parent from another schema", async () => {
    const wrapper = await openEditor({
      name: "diamond",
      tables: [
        {
          ...subclass("Child", ["Left", "Right"], []),
          inheritSchemaName: "shared",
        },
      ],
    });

    expect(wrapper.text()).toContain("shared.Left, shared.Right");
  });
});

describe("a table with one parent", () => {
  test("gets one parent from the dropdown when it is new", async () => {
    const wrapper = await openEditor(diamondSchema());

    await wrapper
      .findAll("i.fa-plus")
      .map((icon) => icon.element.closest("button")!)
      .filter((button) =>
        button.parentElement!.textContent!.includes("Subclasses:")
      )[0]
      .click();
    await flushPromises();
    const options = wrapper
      .findAll("select#table_extends option")
      .map((option) => option.text());
    await wrapper.find("input#table_name").setValue("Fresh");
    await click(wrapper, "Apply");
    await click(wrapper, "Save");

    expect(options).toEqual(["Person", "Left", "Right", "Child"]);
    expect(savedTable("Fresh").inheritName).toBe("Person");
    expect(savedTable("Fresh").inheritNames).toBeUndefined();
  });

  test("follows a renamed parent when its dialog is applied", async () => {
    const wrapper = await openEditor(diamondSchema());

    await renameRootTable(wrapper, "Human");
    await openDialog(wrapper, "Left");
    await click(wrapper, "Apply");

    expect(extendsCell(wrapper, "Left")).toBe("extends Human");
  });
});

function editorSchema() {
  return convertToSubclassTables(addOldNamesAndRemoveMeta(diamondSchema()));
}

describe("the diagrams", () => {
  test("the schema diagram draws a line for each parent", async () => {
    mount(SchemaDiagram, { props: { tables: editorSchema().tables } });
    await flushPromises();

    const graph = vi.mocked(mermaid.render).mock.calls[0][1];
    expect(graph).toContain("`Left` <|-- `Child`");
    expect(graph).toContain("`Right` <|-- `Child`");
    expect(graph).toContain("`Person` <|-- `Left`");
  });
});

async function openPrintView(view: object) {
  serveSchema(diamondSchema());
  const wrapper = mount(view, { global: { directives: { scrollTo: {} } } });
  await flushPromises();
  return wrapper;
}

describe("the printable views", () => {
  test("the printable list names both parents", async () => {
    const wrapper = await openPrintView(PrintViewList);

    expect(wrapper.text()).toContain("Child (extends: Left, Right)");
  });

  test("the printable table names both parents", async () => {
    const wrapper = await openPrintView(PrintViewTable);

    const row = wrapper
      .findAll("tbody tr")
      .map((tr) => tr.findAll("td").map((td) => td.text()))
      .find((cells) => cells[0] === "Child");
    expect(row?.[1]).toBe("Left, Right");
  });
});

function refColumn(table: string, name: string) {
  return column(table, name, { columnType: "REF", refTableName: "Owner" });
}

describe("a refback to a table with several parents", () => {
  test("offers the references of every parent", async () => {
    const refBack = column("Owner", "pets", {
      columnType: "REFBACK",
      refTableName: "Child",
    });
    const schema = {
      name: "diamond",
      ontologies: [],
      tables: [
        { name: "Owner", columns: [refBack] },
        { name: "Left", columns: [refColumn("Left", "leftOwner")] },
        { name: "Right", columns: [refColumn("Right", "rightOwner")] },
        subclass(
          "Child",
          ["Left", "Right"],
          [refColumn("Child", "childOwner")]
        ),
      ],
    };
    const wrapper = mount(ColumnEditModal, {
      props: {
        modelValue: refBack,
        schema,
        schemaNames: [],
        tableName: "Owner",
        columnIndex: 0,
        locales: ["en"],
      },
    });

    await wrapper.find("button").trigger("click");

    const offered = wrapper
      .findAll("#column_refBack option")
      .map((option) => option.text())
      .filter((text) => text !== "");
    expect(offered).toEqual(["leftOwner", "rightOwner", "childOwner"]);
  });
});
