import { afterEach, describe, expect, test, vi } from "vitest";
import { type Ref, ref, unref } from "vue";
import type { ITableMetaData } from "../../../../metadata-utils/src";
import type {
  columnValue,
  IColumn,
} from "../../../../metadata-utils/src/types";
import useForm from "../../../app/composables/useForm";
import {
  demoTable,
  inheritanceDemoSchema,
} from "../../../../metadata-utils/test/test-resources/inheritanceDemoSchema";

describe("useForm", () => {
  const tableMetadata = ref<ITableMetaData>({
    id: "vi test table metadata",
    name: "vi test table metadata",
    schemaId: "vi test table metadata",
    label: "vi test table metadata label",
    tableType: "some table type",
    columns: [
      {
        columnType: "STRING",
        id: "col1",
        label: "columns 1",
      },
      {
        columnType: "STRING",
        id: "col2",
        label: "columns 2",
        required: true,
      },
      {
        columnType: "STRING",
        id: "col3",
        label: "columns 3",
      },
      {
        columnType: "STRING",
        id: "col4",
        label: "columns 4",
        required: true,
      },
      {
        columnType: "AUTO_ID",
        id: "col5",
        label: "columns 5",
        required: "4 + 3 < 5",
      },
      {
        columnType: "BOOL",
        id: "col6",
        label: "columns 6",
        required: "true",
      },
      {
        columnType: "STRING",
        id: "col7",
        label: "conditionally required column",
        required: "!!col2",
      },
    ],
  });

  test("should not add _top section when there are no sections in the table metadata", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "Pet",
      name: "pets",
      schemaId: "pet store",
      label: "Pets",
      tableType: "DATA",
      columns: [
        {
          columnType: "SECTION",
          id: "mg_top_of_form",
          label: "_top",
          section: "mg_top_of_form",
        },
        {
          columnType: "HEADING",
          id: "details",
          label: "details",
          section: "mg_top_of_form",
          heading: "details",
        },
        {
          columnType: "STRING",
          id: "name",
          key: 1,
          label: "name",
          section: "mg_top_of_form",
          heading: "details",
        },
      ],
    });

    const { sections } = useForm(tableMetadata, formValues);
    expect(sections.value).toEqual([
      {
        errorCount: 0,
        id: "mg_top_of_form",
        label: "Pet",
        type: "SECTION",
        isActive: false,
        isVisible: true,
        headers: [
          {
            errorCount: 0,
            id: "details",
            isActive: false,
            isVisible: true,
            label: "details",
            type: "HEADING",
          },
        ],
      },
    ]);
  });

  test("should return a list of required fields", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const { requiredFields } = useForm(tableMetadata, formValues);
    expect(requiredFields.value).toEqual([
      {
        columnType: "STRING",
        id: "col2",
        label: "columns 2",
        required: true,
      },
      {
        columnType: "STRING",
        id: "col4",
        label: "columns 4",
        required: true,
      },
      {
        columnType: "BOOL",
        id: "col6",
        label: "columns 6",
        required: "true",
      },
    ]);
  });

  test("should return a list of empty required fields", () => {
    const formValues = ref<Record<string, columnValue>>({
      // non empty required bool field
      col6: false,
    });
    const { emptyRequiredFields } = useForm(tableMetadata, formValues);
    expect(emptyRequiredFields.value).toEqual([
      {
        columnType: "STRING",
        id: "col2",
        label: "columns 2",
        required: true,
      },
      {
        columnType: "STRING",
        id: "col4",
        label: "columns 4",
        required: true,
      },
    ]);
  });

  test("should revalidate blurred or dirty fields when required fields change", () => {
    const formValues = ref<Record<string, columnValue>>({
      // non empty required bool field
      col6: false,
    });
    const { onBlurColumn, onUpdateColumn, emptyRequiredFields } = useForm(
      tableMetadata,
      formValues
    );

    // simulate col2 being blurred and col4 being dirty
    const col2 = tableMetadata.value.columns.find(
      (column) => column.id === "col2"
    );
    const col4 = tableMetadata.value.columns.find(
      (column) => column.id === "col4"
    );
    if (!col2 || !col4) {
      throw new Error(
        "Test setup error: required columns not found in tableMetadata"
      );
    }
    onBlurColumn(col2);
    onUpdateColumn(col4);

    expect(emptyRequiredFields.value).toEqual([
      {
        columnType: "STRING",
        id: "col2",
        label: "columns 2",
        required: true,
      },
      {
        columnType: "STRING",
        id: "col4",
        label: "columns 4",
        required: true,
      },
    ]);

    formValues.value["col2"] = "some value";
    expect(emptyRequiredFields.value).toEqual([
      {
        columnType: "STRING",
        id: "col4",
        label: "columns 4",
        required: true,
      },
      {
        columnType: "STRING",
        id: "col7",
        label: "conditionally required column",
        required: "!!col2",
      },
    ]);
    delete formValues.value["col2"]; //reset
  });

  test("should go to the next required field", () => {
    const formValues = ref<Record<string, columnValue>>({
      // non empty required bool field
      col6: false,
    });
    const { gotoNextRequiredField, lastScrollTo } = useForm(
      tableMetadata,
      formValues
    );
    gotoNextRequiredField();
    expect(lastScrollTo.value).equals(
      "vi test table metadata-vi test table metadata-col2-form-field"
    );
    gotoNextRequiredField();
    expect(lastScrollTo.value).equals(
      "vi test table metadata-vi test table metadata-col4-form-field"
    );
  });

  test("should go to the previous required field", () => {
    const formValues = ref<Record<string, columnValue>>({
      // non empty required bool field
      col6: false,
    });
    const { gotoPreviousRequiredField, lastScrollTo } = useForm(
      tableMetadata,
      formValues
    );
    gotoPreviousRequiredField();
    expect(lastScrollTo.value).equals(
      "vi test table metadata-vi test table metadata-col2-form-field"
    );
    gotoPreviousRequiredField();
    expect(lastScrollTo.value).equals(
      "vi test table metadata-vi test table metadata-col4-form-field"
    );
  });

  test("a section or heading marked required is not counted as a required field", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const metadata: Ref<ITableMetaData> = ref({
      id: "Table1",
      name: "Table1",
      schemaId: "Issue7113",
      label: "Table1",
      tableType: "DATA",
      columns: [
        {
          columnType: "SECTION",
          id: "variant1",
          label: "Variant 1",
          section: "variant1",
          required: "true",
        },
        {
          columnType: "HEADING",
          id: "variant1Header",
          label: "Genetics variant1",
          section: "variant1",
          required: "true",
        },
        {
          columnType: "STRING",
          id: "gene1",
          label: "gene",
          section: "variant1",
          heading: "variant1Header",
          required: "true",
        },
      ],
    });
    const { requiredFields, requiredMessage } = useForm(metadata, formValues);

    expect(requiredFields.value.map((column) => column.id)).toEqual(["gene1"]);

    formValues.value["gene1"] = "BRCA1";
    expect(requiredMessage.value).toBe("All required fields are filled");
  });

  test("setting a value on required field should update the message", () => {
    const formValues = ref<Record<string, columnValue>>({
      // non empty required bool field
      col6: false,
    });
    const { requiredMessage, emptyRequiredFields } = useForm(
      tableMetadata,
      formValues
    );
    expect(requiredMessage.value).toBe("2/3 required fields left");

    // setting a value removes the field from the required list
    formValues.value["col2"] = "some value";
    expect(emptyRequiredFields.value).toEqual([
      {
        columnType: "STRING",
        id: "col4",
        label: "columns 4",
        required: true,
      },
      {
        columnType: "STRING",
        id: "col7",
        label: "conditionally required column",
        required: "!!col2",
      },
    ]);
    expect(requiredMessage.value).toBe("2/4 required fields left");
    delete formValues.value["col2"]; // reset
  });

  test("should go to the next error", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const { gotoNextError, lastScrollTo, validateAllColumns } = useForm(
      tableMetadata,
      formValues
    );
    validateAllColumns();
    gotoNextError();
    expect(lastScrollTo.value).equals(
      "vi test table metadata-vi test table metadata-col2-form-field"
    );
  });

  test("should go to the previous error", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const { gotoPreviousError, lastScrollTo, validateAllColumns } = useForm(
      tableMetadata,
      formValues
    );
    validateAllColumns();
    gotoPreviousError();
    expect(lastScrollTo.value).equals(
      "vi test table metadata-vi test table metadata-col6-form-field"
    );
  });

  test("should return empty list in case of table meta without columns", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "vi test table metadata",
      name: "vi test table metadata",
      schemaId: "vi test table metadata",
      label: "vi test table metadata",
      tableType: "some table type",
      columns: [],
    });
    const { sections } = useForm(tableMetadata, formValues);
    expect(sections.value).toEqual([]);
  });

  test("should return a list of sections with error count", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "vi test table metadata",
      name: "vi test table metadata",
      schemaId: "vi test table metadata",
      label: "vi test table metadata",
      tableType: "some table type",
      columns: [
        {
          columnType: "SECTION",
          id: "mg_top_of_form",
          label: "_top",
          section: "mg_top_of_form",
        },
        {
          columnType: "HEADING",
          id: "col1",
          label: "columns 1",
          section: "mg_top_of_form",
        },
        {
          columnType: "STRING",
          id: "col2",
          label: "columns 2",
          heading: "col1",
          section: "mg_top_of_form",
        },
        {
          columnType: "HEADING",
          id: "h2",
          label: "heading 2",
          section: "mg_top_of_form",
        },
        {
          columnType: "STRING",
          id: "col4",
          label: "columns 4",
          heading: "h2",
          section: "mg_top_of_form",
          required: true,
        },
      ],
    });

    const { sections, validateAllColumns } = useForm(tableMetadata, formValues);

    validateAllColumns();

    expect(sections.value.length).toEqual(1);
    expect(sections.value[0]).toEqual({
      errorCount: 1,
      headers: [
        {
          errorCount: 0,
          id: "col1",
          isActive: false,
          isVisible: true,
          label: "columns 1",
          type: "HEADING",
        },
        {
          errorCount: 1,
          id: "h2",
          isActive: false,
          isVisible: true,
          label: "heading 2",
          type: "HEADING",
        },
      ],
      id: "mg_top_of_form",
      isActive: false,
      isVisible: true,
      label: "vi test table metadata",
      type: "SECTION",
    });
  });

  test("sections and headings use formLabel when set, else label", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "t",
      name: "t",
      schemaId: "s",
      label: "t",
      tableType: "DATA",
      columns: [
        {
          columnType: "SECTION",
          id: "GeneralSection",
          label: "GeneralSection",
          formLabel: "General",
          section: "GeneralSection",
        },
        {
          columnType: "HEADING",
          id: "Variant1Header",
          label: "Variant1Header",
          formLabel: "Variant1",
          section: "GeneralSection",
        },
        {
          columnType: "STRING",
          id: "col1",
          label: "column 1",
          heading: "Variant1Header",
          section: "GeneralSection",
        },
        {
          columnType: "HEADING",
          id: "plainHeader",
          label: "Plain header",
          section: "GeneralSection",
        },
        {
          columnType: "STRING",
          id: "col2",
          label: "column 2",
          heading: "plainHeader",
          section: "GeneralSection",
        },
      ],
    });

    const { sections } = useForm(tableMetadata, formValues);

    expect(sections.value[0]?.label).toEqual("General");
    expect(sections.value[0]?.headers.map((h) => h.label)).toEqual([
      "Variant1",
      "Plain header",
    ]);
  });

  test("headings should be shown if at least one field is shown", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "vi test table metadata",
      name: "vi test table metadata",
      schemaId: "vi test table metadata",
      label: "vi test table metadata",
      tableType: "some table type",
      columns: [
        {
          columnType: "SECTION",
          id: "main",
          label: "we always need a section",
          section: "main",
        },
        {
          columnType: "HEADING",
          id: "h1",
          label: "heading 1",
          section: "main",
        },
        {
          columnType: "STRING",
          id: "col1",
          label: "columns 1",
          section: "main",
          heading: "h1",
        },
        {
          columnType: "HEADING",
          id: "h2",
          label: "heading 2",
          section: "main",
        },
        {
          columnType: "STRING",
          id: "col2",
          label: "columns 2",
          visible: "col1",
          section: "main",
          heading: "h2",
        },
        {
          columnType: "HEADING",
          id: "h3",
          label: "heading 3",
          visible: "col2",
          section: "main",
        },
        {
          columnType: "STRING",
          id: "col3",
          label: "columns 3",
          section: "main",
          heading: "h3",
        },
      ],
    });

    const { sections } = useForm(tableMetadata, formValues);

    expect(sections.value[0].headers[1].isVisible).toBe(false);

    // make col1 visible, should make h1 visible
    formValues.value["col1"] = true;

    expect(sections.value[0].headers[1].isVisible).toBe(true);
  });

  test("a section is only shown when at least one of its fields is shown", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "Table1",
      name: "Table1",
      schemaId: "Issue7113",
      label: "Table1",
      tableType: "DATA",
      columns: [
        { columnType: "SECTION", id: "main", label: "Main", section: "main" },
        {
          columnType: "STRING",
          id: "trigger",
          label: "trigger",
          section: "main",
        },
        {
          columnType: "SECTION",
          id: "variant2",
          label: "Variant2",
          section: "variant2",
        },
        {
          columnType: "HEADING",
          id: "v2heading",
          label: "Variant2 heading",
          section: "variant2",
        },
        {
          columnType: "STRING",
          id: "v2field",
          label: "v2 field",
          visible: "trigger",
          section: "variant2",
          heading: "v2heading",
        },
      ],
    });

    const { sections, visibleColumns } = useForm(tableMetadata, formValues);
    const visibleIds = () => visibleColumns.value.map((c) => c.id);

    expect(sections.value[1].isVisible).toBe(false);
    expect(sections.value[1].headers[0].isVisible).toBe(false);
    expect(visibleIds()).toEqual(["main", "trigger"]);

    formValues.value["trigger"] = "yes";

    expect(sections.value[1].isVisible).toBe(true);
    expect(visibleIds()).toEqual([
      "main",
      "trigger",
      "variant2",
      "v2heading",
      "v2field",
    ]);
  });

  test("a section or heading follows its fields and ignores its own visible expression", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "Table1",
      name: "Table1",
      schemaId: "Issue7113",
      label: "Table1",
      tableType: "DATA",
      columns: [
        { columnType: "SECTION", id: "main", label: "Main", section: "main" },
        {
          columnType: "STRING",
          id: "trigger",
          label: "trigger",
          section: "main",
        },
        {
          columnType: "HEADING",
          id: "mainHeading",
          label: "Main heading",
          visible: "trigger === 'never'",
          section: "main",
          heading: "mainHeading",
        },
        {
          columnType: "STRING",
          id: "headingField",
          label: "heading field",
          section: "main",
          heading: "mainHeading",
        },
        {
          columnType: "SECTION",
          id: "variant2",
          label: "Variant2",
          visible: "trigger === 'never'",
          section: "variant2",
        },
        {
          columnType: "STRING",
          id: "v2field",
          label: "v2 field",
          section: "variant2",
        },
      ],
    });

    const { sections, visibleColumns, nextSection } = useForm(
      tableMetadata,
      formValues
    );

    expect(sections.value[0].headers[0].isVisible).toBe(true);
    expect(sections.value[1].isVisible).toBe(true);
    expect(nextSection.value?.id).toBe("variant2");
    expect(visibleColumns.value.map((c) => c.id)).toEqual([
      "main",
      "trigger",
      "mainHeading",
      "headingField",
      "variant2",
      "v2field",
    ]);
  });

  test("a section whose only field has a constant value is hidden", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "Patient",
      name: "Patient",
      schemaId: "Issue7113",
      label: "Patient",
      tableType: "DATA",
      columns: [
        { columnType: "SECTION", id: "main", label: "Main", section: "main" },
        { columnType: "STRING", id: "name", label: "name", section: "main" },
        {
          columnType: "SECTION",
          id: "care",
          label: "Care",
          section: "care",
        },
        {
          columnType: "HEADING",
          id: "careHeading",
          label: "Care heading",
          section: "care",
          heading: "careHeading",
        },
        {
          columnType: "REF",
          id: "doctor",
          label: "doctor",
          section: "care",
          heading: "careHeading",
        },
      ],
    });

    const { sections, visibleColumns } = useForm(
      tableMetadata,
      formValues,
      () => ({ doctor: { name: "Dr. Who" } })
    );

    expect(sections.value[1].isVisible).toBe(false);
    expect(sections.value[1].headers[0].isVisible).toBe(false);
    expect(visibleColumns.value.map((c) => c.id)).toEqual([
      "main",
      "name",
      "doctor",
    ]);
  });

  test("section prev, current and next section", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "vi test table metadata",
      name: "vi test table metadata",
      schemaId: "vi test table metadata",
      label: "vi test table metadata",
      tableType: "some table type",
      columns: [
        {
          columnType: "SECTION",
          id: "main",
          label: "we always need a section",
          section: "main",
        },
        {
          columnType: "HEADING",
          id: "h1",
          label: "heading 1",
          section: "main",
        },
        {
          columnType: "STRING",
          id: "col1",
          label: "columns 1",
          section: "main",
          heading: "h1",
        },
        {
          columnType: "SECTION",
          id: "next",
          label: "next",
        },
        {
          columnType: "HEADING",
          id: "h2",
          label: "heading 2",
          section: "next",
        },
        {
          columnType: "STRING",
          id: "col2",
          label: "columns 2",
          section: "next",
          heading: "h2",
        },
        {
          columnType: "HEADING",
          id: "h3",
          label: "heading 3",
          section: "main",
        },
        {
          columnType: "STRING",
          id: "col3",
          label: "columns 3",
          section: "next",
          heading: "h3",
        },
      ],
    });
    const { currentSection, previousSection, nextSection, onViewColumn } =
      useForm(tableMetadata, formValues);

    onViewColumn({
      columnType: "STRING",
      id: "col1",
      label: "columns 1",
      section: "main",
      heading: "h1",
    }); // to activate the first section
    expect(previousSection.value).toEqual(null);
    expect(currentSection.value).toEqual("main");
    expect(nextSection.value?.id).toEqual("next");
  });

  test("previous and next section skip hidden sections", () => {
    const formValues = ref<Record<string, columnValue>>({});
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "Table1",
      name: "Table1",
      schemaId: "Issue7113",
      label: "Table1",
      tableType: "DATA",
      columns: [
        {
          columnType: "SECTION",
          id: "first",
          label: "First",
          section: "first",
        },
        {
          columnType: "STRING",
          id: "trigger",
          label: "trigger",
          section: "first",
        },
        {
          columnType: "SECTION",
          id: "hidden",
          label: "Hidden",
          section: "hidden",
        },
        {
          columnType: "STRING",
          id: "conditional",
          label: "conditional",
          visible: "trigger",
          section: "hidden",
        },
        { columnType: "SECTION", id: "last", label: "Last", section: "last" },
        {
          columnType: "STRING",
          id: "lastField",
          label: "last field",
          section: "last",
        },
      ],
    });
    const {
      currentSection,
      previousSection,
      nextSection,
      onViewColumn,
      onLeaveViewColumn,
    } = useForm(tableMetadata, formValues);

    expect(currentSection.value).toEqual("first");
    expect(nextSection.value?.id).toEqual("last");

    const lastField = {
      columnType: "STRING",
      id: "lastField",
      label: "last field",
      section: "last",
    } as const;
    onViewColumn(lastField);
    expect(previousSection.value?.id).toEqual("first");

    formValues.value["trigger"] = "yes";
    expect(previousSection.value?.id).toEqual("hidden");

    onLeaveViewColumn(lastField);
    expect(nextSection.value?.id).toEqual("hidden");
  });

  test("a section that becomes hidden while active is no longer the current section", () => {
    const formValues = ref<Record<string, columnValue>>({ trigger: "yes" });
    const tableMetadata: Ref<ITableMetaData> = ref({
      id: "Table1",
      name: "Table1",
      schemaId: "Issue7113",
      label: "Table1",
      tableType: "DATA",
      columns: [
        {
          columnType: "SECTION",
          id: "first",
          label: "First",
          section: "first",
        },
        {
          columnType: "STRING",
          id: "trigger",
          label: "trigger",
          section: "first",
        },
        {
          columnType: "SECTION",
          id: "hidden",
          label: "Hidden",
          section: "hidden",
        },
        {
          columnType: "STRING",
          id: "conditional",
          label: "conditional",
          visible: "trigger",
          section: "hidden",
        },
        { columnType: "SECTION", id: "last", label: "Last", section: "last" },
        {
          columnType: "STRING",
          id: "lastField",
          label: "last field",
          section: "last",
        },
      ],
    });
    const { currentSection, previousSection, nextSection, onViewColumn } =
      useForm(tableMetadata, formValues);

    // the field scrolls into view; when it is hidden it unmounts, and the
    // intersection observer is disconnected without reporting that it left
    onViewColumn({
      columnType: "STRING",
      id: "conditional",
      label: "conditional",
      section: "hidden",
    });
    expect(currentSection.value).toEqual("hidden");

    formValues.value["trigger"] = "";

    expect(currentSection.value).toEqual("first");
    expect(previousSection.value).toEqual(null);
    expect(nextSection.value?.id).toEqual("last");
  });

  describe("validateKeyColumns", () => {
    const meta: Ref<ITableMetaData> = ref({
      id: "table id",
      name: "table name",
      schemaId: "table schema id",
      label: "table label",
      tableType: "some table type",
      columns: [
        {
          id: "my_key",
          label: "My key",
          columnType: "STRING",
          key: 1,
          required: true,
        },
        {
          id: "other_column",
          label: "other column",
          columnType: "STRING",
          required: true,
        },
      ],
    });

    test("should only evaluate key columns", () => {
      const formValues = ref({
        my_key: "value",
      });
      const { validateKeyColumns, visibleColumnErrors } = useForm(
        meta,
        formValues
      );
      validateKeyColumns();
      expect(Object.keys(visibleColumnErrors.value).length).toBe(0);
    });

    test("should set error when a key column is empty", () => {
      const formValues = ref({});
      const { validateKeyColumns, visibleColumnErrors } = useForm(
        meta,
        formValues
      );
      validateKeyColumns();
      expect(visibleColumnErrors.value["my_key"]).toBe("My key is required");
    });
  });

  describe("requiredMap", () => {
    test("should correctly compute requiredMap", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { requiredMap } = useForm(tableMetadata, formValues);
      expect(requiredMap["col1"].value).toBe(false);
      expect(requiredMap["col2"].value).toBe(true);
      expect(requiredMap["col3"].value).toBe(false);
      expect(requiredMap["col4"].value).toBe(true);
      expect(requiredMap["col5"].value).toBe(false);
      expect(requiredMap["col6"].value).toBe(true);
    });
  });

  describe("computed columns", () => {
    const computedMetadata = ref<ITableMetaData>({
      id: "persons",
      label: "persons",
      schemaId: "test",
      tableType: "DATA",
      columns: [
        { columnType: "STRING", id: "firstName", label: "first name" },
        { columnType: "STRING", id: "lastName", label: "last name" },
        {
          columnType: "STRING",
          id: "fullName",
          label: "full name",
          required: true,
          computed: "firstName && lastName ? firstName + ' ' + lastName : null",
        },
        {
          columnType: "STRING",
          id: "greeting",
          label: "greeting",
          computed: "fullName ? 'hello ' + fullName : null",
        },
        {
          columnType: "STRING",
          id: "multiLine",
          label: "multi line",
          computed: "let initials = firstName ? firstName[0] : '';\ninitials",
        },
        {
          columnType: "STRING",
          id: "broken",
          label: "broken",
          computed: "firstName.does.not.exist",
        },
      ],
    });

    test("should compute the value from the referenced fields", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { getValue } = useForm(computedMetadata, formValues);
      formValues.value.firstName = "Jane";
      formValues.value.lastName = "Doe";
      expect(getValue("fullName")).toBe("Jane Doe");
    });

    test("should compute values that depend on other computed columns", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { getValue } = useForm(computedMetadata, formValues);
      formValues.value.firstName = "Jane";
      formValues.value.lastName = "Doe";
      expect(getValue("greeting")).toBe("hello Jane Doe");
    });

    test("should count a required computed column as filled once it has a value", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { emptyRequiredFields } = useForm(computedMetadata, formValues);
      expect(emptyRequiredFields.value.map((c) => c.id)).toEqual(["fullName"]);
      formValues.value.firstName = "Jane";
      formValues.value.lastName = "Doe";
      expect(emptyRequiredFields.value.map((c) => c.id)).toEqual([]);
    });

    test("should pass validation when a required computed column has a value", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { isValid, visibleColumnErrors } = useForm(
        computedMetadata,
        formValues
      );
      formValues.value.firstName = "Jane";
      formValues.value.lastName = "Doe";
      isValid();
      expect(visibleColumnErrors.value.fullName).toBeUndefined();
    });

    test("should support multi-line expressions", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { getValue } = useForm(computedMetadata, formValues);
      formValues.value.firstName = "Jane";
      expect(getValue("multiLine")).toBe("J");
    });

    test("should return null when the expression fails", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { getValue } = useForm(computedMetadata, formValues);
      expect(getValue("broken")).toBe(null);
    });

    test("should show an error on the field when the expression is invalid", () => {
      const formValues = ref<Record<string, columnValue>>({});
      const { getValue, visibleColumnErrors, isValid } = useForm(
        ref<ITableMetaData>({
          id: "persons",
          label: "persons",
          schemaId: "test",
          tableType: "DATA",
          columns: [
            { columnType: "STRING", id: "firstName", label: "first name" },
            { columnType: "STRING", id: "lastName", label: "last name" },
            {
              columnType: "STRING",
              id: "fullName",
              label: "full name",
              required: true,
              // typographic quotes are not valid javascript
              computed: "firstName + \u201c \u201c + lastName",
            },
          ],
        }),
        formValues
      );
      formValues.value.firstName = "Jane";
      formValues.value.lastName = "Doe";
      expect(getValue("fullName")).toBe(null);
      expect(visibleColumnErrors.value.fullName).toContain(
        "Computed expression failed: SyntaxError"
      );
      expect(isValid()).toBe(false);
    });
  });

  describe("computed columns using simplePostClient", () => {
    afterEach(() => {
      vi.unstubAllGlobals();
    });

    test("should expose simplePostClient in the computed expression scope", () => {
      const requests: {
        method: string;
        url: string;
        async: boolean;
        body: string;
      }[] = [];
      class MockXMLHttpRequest {
        responseText = "";
        private request = { method: "", url: "", async: true, body: "" };
        open(method: string, url: string, async: boolean) {
          this.request = { method, url, async, body: "" };
        }
        send(body: string) {
          this.request.body = body;
          requests.push(this.request);
          this.responseText = JSON.stringify({
            data: {
              SourceTable: [
                {
                  clinCharacteristic1: { name: "HP:1", label: "one" },
                  clinCharacteristic2: null,
                  clinCharacteristicsPresent: [{ name: "HP:2", label: "two" }],
                },
              ],
            },
          });
        }
      }
      vi.stubGlobal("XMLHttpRequest", MockXMLHttpRequest);

      const metadata = ref<ITableMetaData>({
        id: "LinkedTable",
        label: "LinkedTable",
        schemaId: "issue5446",
        tableType: "DATA",
        columns: [
          {
            columnType: "REF",
            id: "id",
            label: "id",
          },
          {
            columnType: "ONTOLOGY_ARRAY",
            id: "allClinCharacteristics",
            label: "all clin characteristics",
            computed: `(function () {
  if (!id) return;
  let response = simplePostClient(
    \`query SourceTable($filter:SourceTableFilter) { SourceTable(filter:$filter) { clinCharacteristic1{name, label}, clinCharacteristic2{name, label}, clinCharacteristicsPresent{name, label} }}\`,
    { filter: { id: { equals: id.id } } },
    'issue5446'
  );
  const row = response.SourceTable[0];
  const result = [];
  if (row.clinCharacteristic1) result.push(row.clinCharacteristic1);
  if (row.clinCharacteristic2) result.push(row.clinCharacteristic2);
  return row.clinCharacteristicsPresent
    ? result.concat(row.clinCharacteristicsPresent)
    : result;
})()`,
          },
        ],
      });

      const formValues = ref<Record<string, columnValue>>({});
      const { getValue, visibleColumnErrors } = useForm(metadata, formValues);

      expect(getValue("allClinCharacteristics")).toBeUndefined();
      expect(requests).toHaveLength(0);

      formValues.value.id = { id: "source1" };

      expect(getValue("allClinCharacteristics")).toEqual([
        { name: "HP:1", label: "one" },
        { name: "HP:2", label: "two" },
      ]);
      expect(visibleColumnErrors.value.allClinCharacteristics).toBeUndefined();
      expect(requests).toHaveLength(1);
      expect(requests[0]?.method).toBe("POST");
      expect(requests[0]?.url).toBe("/issue5446/graphql");
      expect(requests[0]?.async).toBe(false);
      const body = JSON.parse(requests[0]!.body);
      expect(body.query).toContain("SourceTable(filter:$filter)");
      expect(body.variables).toEqual({
        filter: { id: { equals: "source1" } },
      });
    });
  });
});

describe("useForm with modules", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  function moduleForm(
    values: Record<string, columnValue> = {},
    table: ITableMetaData = demoTable("Subject"),
    schema = inheritanceDemoSchema
  ) {
    const formValues = ref<Record<string, columnValue>>(values);
    const form = useForm(table, formValues, undefined, schema);
    const shown = () => form.visibleColumns.value.map((column) => column.id);
    const sectionLabels = () =>
      form.sections.value
        .filter((section) => unref(section.isVisible))
        .map((section) => section.label);
    return { form, formValues, shown, sectionLabels };
  }

  function schemaWithWeight(extra: Partial<IColumn>) {
    const schema = structuredClone(inheritanceDemoSchema);
    const weight = schema.tables
      .find((table) => table.id === "CockayneSyndrome")!
      .columns.find((column) => column.id === "weight")!;
    Object.assign(weight, extra);
    return schema;
  }

  test("shows the section of a module only while the row selects it", () => {
    const { formValues, shown, sectionLabels } = moduleForm();

    expect(shown()).not.toContain("skinSeverity");
    expect(sectionLabels()).toEqual(["Subject"]);

    formValues.value.diagnoses = ["XerodermaPigmentosum"];

    expect(shown()).toContain("skinSeverity");
    expect(sectionLabels()).toEqual(["Subject", "XerodermaPigmentosum"]);

    formValues.value.diagnoses = [];

    expect(shown()).not.toContain("skinSeverity");
    expect(sectionLabels()).toEqual(["Subject"]);
  });

  test("shows the columns of the module that a selected module extends", () => {
    const { shown, sectionLabels } = moduleForm({
      diagnoses: ["AdvancedCockayne"],
    });

    expect(shown()).toContain("neuroDegradationScore");
    expect(shown()).toContain("weight");
    expect(sectionLabels()).toEqual([
      "Subject",
      "CockayneSyndrome",
      "AdvancedCockayne",
    ]);
  });

  test("requires a module column only while its module is selected", () => {
    const { form, formValues } = moduleForm(
      { subjectId: "s1" },
      demoTable("Subject"),
      schemaWithWeight({ required: "true" })
    );
    const required = () => form.requiredFields.value.map((column) => column.id);

    expect(required()).toEqual(["subjectId"]);
    expect(form.isValid()).toBe(true);

    formValues.value.diagnoses = ["CockayneSyndrome"];

    expect(required()).toEqual(["subjectId", "weight"]);
    expect(form.isValid()).toBe(false);
  });

  test.each([
    ["validation", { validation: "weight > 100" }],
    ["computed", { computed: "notAColumn.value" }],
  ])("reports a failing %s only while the module is selected", (_, extra) => {
    const { form, formValues } = moduleForm(
      { subjectId: "s1", weight: 1 },
      demoTable("Subject"),
      schemaWithWeight(extra)
    );

    expect(form.isValid()).toBe(true);

    formValues.value.diagnoses = ["CockayneSyndrome"];

    expect(form.isValid()).toBe(false);
    expect(Object.keys(form.visibleColumnErrors.value)).toEqual(["weight"]);
  });

  test("keeps the visible expression of a column of a selected module", () => {
    const { shown } = moduleForm(
      { diagnoses: ["CockayneSyndrome"] },
      demoTable("Subject"),
      schemaWithWeight({ visible: "false" })
    );

    expect(shown()).toContain("ageOfDiagnosis");
    expect(shown()).not.toContain("weight");
  });

  test("computes a module column only while its module is selected", () => {
    const { form, formValues } = moduleForm(
      {},
      demoTable("Subject"),
      schemaWithWeight({ computed: "1 + 1" })
    );

    expect(form.getValue("weight")).toBeNull();

    formValues.value.diagnoses = ["CockayneSyndrome"];

    expect(form.getValue("weight")).toBe(2);
  });

  test("saves the stored values of selected modules and no other module values", async () => {
    let sent: Record<string, columnValue> = {};
    vi.stubGlobal("$fetch", async (_: string, options: { body: FormData }) => {
      sent = JSON.parse(options.body.get("variables") as string).value[0];
      return {};
    });
    const { form, formValues } = moduleForm({
      subjectId: "s1",
      diagnoses: ["AdvancedCockayne"],
      weight: 12.5,
      neuroDegradationScore: 3,
      skinSeverity: 4,
    });

    formValues.value.name = "changed";
    await form.updateInto();

    expect(sent).toMatchObject({
      name: "changed",
      weight: 12.5,
      neuroDegradationScore: 3,
    });
    expect(sent).not.toHaveProperty("skinSeverity");
  });
});
