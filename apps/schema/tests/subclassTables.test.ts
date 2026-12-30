import { flushPromises, mount, VueWrapper } from "@vue/test-utils";
import { request } from "graphql-request";
import mermaid from "mermaid";
import { beforeEach, describe, expect, test, vi } from "vitest";
import ColumnEditModal from "../src/components/ColumnEditModal.vue";
import PrintViewList from "../src/components/PrintViewList.vue";
import Schema from "../src/components/Schema.vue";

vi.mock("graphql-request", () => ({ request: vi.fn() }));
vi.mock("mermaid", () => ({
  default: {
    initialize: vi.fn(),
    render: vi.fn(async () => ({ svg: "<svg></svg>" })),
  },
}));

function column(table: string, name: string, position: number, extra = {}) {
  return { name, table, columnType: "STRING", position, ...extra };
}

function ref(table: string, name: string, position: number, to = "Owner") {
  return column(table, name, position, {
    columnType: "REF",
    refTableName: to,
  });
}

function dataTable(name: string, columns: object[], extra = {}) {
  return { name, tableType: "DATA", columns, ...extra };
}

function subclass(name: string, parent: string, columns: object[]) {
  return dataTable(name, columns, {
    inheritName: parent,
    inheritNames: [parent],
    descriptions: [{ locale: "en", value: `${name} before` }],
  });
}

// ordered by name, as _schema returns them: Employee sorts before its root
function familySchema() {
  return {
    name: "family",
    tables: [
      subclass("Employee", "Person", [ref("Employee", "boss", 4)]),
      dataTable("Owner", [
        column("Owner", "id", 1, { key: 1 }),
        column("Owner", "pets", 2, {
          columnType: "REFBACK",
          refTableName: "Phd",
        }),
        ref("Owner", "favourite", 3, "Student"),
      ]),
      dataTable("Person", [
        column("Person", "id", 1, { key: 1 }),
        ref("Person", "mentor", 2),
      ]),
      subclass("Phd", "Student", [ref("Phd", "supervisor", 5)]),
      subclass("Student", "Person", [ref("Student", "tutor", 3)]),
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

async function openView(view: object, schema: object = familySchema()) {
  serveSchema(schema);
  const wrapper = mount(view, {
    global: {
      directives: { scrollTo: {} },
      mocks: { $scrollTo: () => {} },
    },
  });
  await flushPromises();
  return wrapper;
}

function openEditor(schema?: object) {
  return openView(Schema, schema);
}

async function click(wrapper: VueWrapper, label: string) {
  await wrapper
    .findAll("button")
    .filter((button) => button.text() === label)[0]
    .trigger("click");
  await flushPromises();
}

async function clickIcon(wrapper: VueWrapper, rowId: string, icon: string) {
  await wrapper
    .find(`tr#${rowId}`)
    .find(`i.fa-${icon}`)
    .element.closest("button")!
    .click();
  await flushPromises();
}

async function openColumnDialog(wrapper: VueWrapper, columnName: string) {
  const row = wrapper
    .findAll("tr")
    .filter((tr) => tr.find("td").exists())
    .filter((tr) => tr.find("td").text() === columnName)[0];
  await row.find("i.fa-pencil-alt").element.closest("button")!.click();
  await flushPromises();
}

function optionsOf(wrapper: VueWrapper, selectId: string) {
  return wrapper
    .findAll(`select#${selectId} option`)
    .map((option) => option.text())
    .filter((text) => text !== "");
}

function savedEntries(...names: string[]) {
  return savedTables.filter((table) => names.includes(table.name));
}

beforeEach(() => {
  savedTables = [];
  vi.mocked(mermaid.render).mockClear();
});

describe("saving an edited subclass", () => {
  test("sends the new description of a subclass sorting after its root", async () => {
    const wrapper = await openEditor();

    await clickIcon(wrapper, "Student", "pencil-alt");
    await wrapper.findAll("textarea")[1].setValue("Student after");
    await click(wrapper, "Apply");
    await click(wrapper, "Save");

    expect(savedEntries("Student")).toHaveLength(1);
    expect(savedEntries("Student")[0].descriptions).toEqual([
      { locale: "en", value: "Student after" },
    ]);
  });

  test.each([
    ["Employee", "Worker"],
    ["Student", "Pupil"],
  ])("sends %s renamed to %s once", async (oldName, newName) => {
    const wrapper = await openEditor();

    await clickIcon(wrapper, oldName, "pencil-alt");
    await wrapper.find("input#table_name").setValue(newName);
    await click(wrapper, "Apply");
    await click(wrapper, "Save");

    expect(
      savedEntries(oldName, newName).map((t) => [t.name, t.oldName])
    ).toEqual([[newName, oldName]]);
  });

  test("sends a dropped subclass once, marked as dropped", async () => {
    const wrapper = await openEditor();

    await clickIcon(wrapper, "Student", "trash");
    await click(wrapper, "Save");

    expect(savedEntries("Student").map((t) => t.drop)).toEqual([true]);
  });

  test("keeps a subclass of a table from another schema", async () => {
    const wrapper = await openEditor({
      name: "family",
      tables: [
        {
          ...subclass("Guest", "Person", [ref("Guest", "host", 1)]),
          inheritSchemaName: "shared",
        },
      ],
    });

    expect(wrapper.findAll("h4")[0].text()).toBe("Table: Guest");
    await openColumnDialog(wrapper, "host");
    await click(wrapper, "Apply");
    await click(wrapper, "Save");

    expect(savedEntries("Guest")).toHaveLength(1);
    expect(savedEntries("Guest")[0].columns.map((c: any) => c.name)).toEqual([
      "host",
    ]);
  });
});

describe("listing the subclasses", () => {
  test("the table of contents lists each table once", async () => {
    const wrapper = await openEditor();

    const links = wrapper.findAll(".schema-toc a").map((link) => link.text());
    expect(links.sort()).toEqual([
      "Employee",
      "Owner",
      "Person",
      "Phd",
      "Student",
    ]);
  });

  test("the printable list has a section for each root table only", async () => {
    const wrapper = await openView(PrintViewList);

    expect(wrapper.findAll("h2").map((heading) => heading.text())).toEqual([
      "Table: Owner",
      "Table: Person",
      "Appendix: schema UML",
    ]);
    expect(wrapper.text().match(/Student \(extends: Person\)/g)).toHaveLength(
      1
    );
  });

  test("the diagram draws references from and to a subclass", async () => {
    const wrapper = await openEditor();

    await click(wrapper, "Show Diagram");

    const graph = vi.mocked(mermaid.render).mock.calls[0][1];
    expect(graph).toContain("`Owner` <-- `Student` : tutor");
    expect(graph).toContain("`Student` <-- `Owner` : favourite");
  });
});

describe("referring to a subclass", () => {
  test("the refTable dropdown offers each table once", async () => {
    const wrapper = await openEditor();

    await openColumnDialog(wrapper, "favourite");

    expect(optionsOf(wrapper, "column_refTable")).toEqual([
      "Employee",
      "Owner",
      "Person",
      "Phd",
      "Student",
    ]);
  });

  test("offers the refBacks of the subclass and its parents only", async () => {
    const wrapper = await openEditor();

    await openColumnDialog(wrapper, "pets");

    expect(optionsOf(wrapper, "column_refBack")).toEqual([
      "mentor",
      "tutor",
      "supervisor",
    ]);
  });

  test("offers a refBack column inherited in server metadata once", async () => {
    const pets = column("Owner", "pets", 1, {
      columnType: "REFBACK",
      refTableName: "Student",
    });
    const mentor = ref("Person", "mentor", 2);
    const wrapper = mount(ColumnEditModal, {
      props: {
        modelValue: pets,
        schema: {
          name: "family",
          ontologies: [],
          tables: [
            dataTable("Owner", [pets]),
            dataTable("Person", [mentor]),
            subclass("Student", "Person", [{ ...mentor, inherited: true }]),
          ],
        },
        schemaNames: [],
        tableName: "Owner",
        columnIndex: 0,
      },
    });

    await wrapper.find("button").trigger("click");

    expect(optionsOf(wrapper, "column_refBack")).toEqual(["mentor"]);
  });

  test("refuses a new table with the name of a subclass", async () => {
    const wrapper = await openEditor();

    await wrapper
      .find(".schema-toc i.fa-plus")
      .element.closest("button")!
      .click();
    await flushPromises();
    await wrapper.find("input#table_name").setValue("Phd");

    expect(wrapper.text()).toContain("Name should be unique");
  });
});
