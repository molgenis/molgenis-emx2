import {
  computed,
  isRef,
  ref,
  toValue,
  unref,
  watch,
  type ComputedRef,
  type MaybeRef,
  type MaybeRefOrGetter,
  type Ref,
} from "vue";
import {
  columnsOfSelectedModules,
  isModuleSelector,
  withModuleColumns,
} from "../../../metadata-utils/src/moduleColumns";
import { toFormData } from "../../../metadata-utils/src/toFormData";
import { simplePostClient } from "../../../metadata-utils/src/simplePostClient";
import type {
  columnId,
  columnValue,
  IColumn,
  IRow,
  ISchemaMetaData,
  ITableMetaData,
  LegendSection,
} from "../../../metadata-utils/src/types";
import { getColumnError } from "../../../molgenis-components/src/components/forms/formUtils/formUtils";
import { getPrimaryKey } from "../utils/getPrimaryKey";
import { SessionExpiredError } from "../utils/sessionExpiredError";
import { useSession } from "./useSession";

export default function useForm(
  tableMetadata: MaybeRef<ITableMetaData>,
  formValuesRef: MaybeRef<Record<columnId, columnValue>>,
  // values set by the caller; their columns are not rendered (see Fields.vue)
  constantValues?: MaybeRefOrGetter<IRow | undefined>,
  // needed to add the columns of modules to the form
  schema?: ISchemaMetaData
): UseForm {
  const withModules = (table: ITableMetaData) =>
    schema ? withModuleColumns(table, schema) : table;
  const metadata: Ref<ITableMetaData> = ref(withModules(unref(tableMetadata)));
  if (isRef(tableMetadata)) {
    watch(tableMetadata, (val) => (metadata.value = withModules(val)), {
      immediate: true,
      deep: true,
    });
  }

  const formValues = ref(unref(formValuesRef));
  const scrollContainerId = ref("");

  const dirtyFields = ref<Set<columnId>>(new Set());
  const blurredFields = ref<Set<columnId>>(new Set());

  function getScrollContainerId() {
    return scrollContainerId;
  }

  function setScrollContainerId(id: string) {
    scrollContainerId.value = id;
  }

  if (isRef(formValuesRef)) {
    watch(formValuesRef, (val) => (formValues.value = val), {
      immediate: true,
      deep: true,
    });
  }

  // initialize form values with all columns to prevent reference errors in expressions
  metadata.value.columns.forEach((column: IColumn) => {
    if (
      !formValues.value.hasOwnProperty(column.id) &&
      column.columnType !== "SECTION" &&
      column.columnType !== "HEADING"
    ) {
      formValues.value[column.id] = null;
    }
  });

  const formValueKeys = metadata.value.columns.map((col) => col.id);

  const extractParamsFromExpression = (expression: string) => {
    const params: string[] = [];
    if (expression === "") {
      return params;
    }
    for (const key of formValueKeys) {
      // regex finds formValue keys used inside the expression
      const regex = new RegExp(`(?<!['"])\\b${key}\\b(?!['"])`, "g");
      if (regex.test(expression)) {
        params.push(key);
      }
    }
    return params;
  };

  function columnIdsForRow(row: IRow): Set<columnId> {
    const columns = schema
      ? columnsOfSelectedModules(metadata.value.columns, schema, row)
      : metadata.value.columns;
    return new Set(columns.map((column) => column.id));
  }

  const tableColumnIds = columnIdsForRow({});
  const moduleColumnIds = new Set(
    formValueKeys.filter((id) => !tableColumnIds.has(id))
  );
  const selectedColumnIds = computed(() =>
    columnIdsForRow(
      Object.fromEntries(
        metadata.value.columns
          .filter(isModuleSelector)
          .map((column) => [column.id, getRawValue(column.id)])
      )
    )
  );

  // a column of no module never reads the selection, so a computed module column cannot cycle
  function isSelected(id: columnId): boolean {
    return !moduleColumnIds.has(id) || selectedColumnIds.value.has(id);
  }

  // setup computed value signals, only re-evaluated when a referenced field changes
  const computedValueMap = metadata.value.columns.reduce((acc, column) => {
    if (!column.computed?.trim() || column.columnType === "AUTO_ID") {
      return acc;
    }
    const params: string[] = extractParamsFromExpression(
      column.computed
    ).filter((param) => param !== column.id);
    let computedFunction: Function;
    try {
      computedFunction = new Function(
        "simplePostClient",
        params.join(", "),
        "return eval(`" + column.computed.replaceAll("`", "\\`") + "`)"
      );
    } catch (e) {
      const error = "Computed expression failed: " + e;
      acc[column.id] = computed(() => ({ value: null, error }));
      return acc;
    }
    acc[column.id] = computed(() => {
      if (!isSelected(column.id)) {
        return { value: null };
      }
      try {
        return {
          value: computedFunction.apply(null, [
            simplePostClient,
            ...params.map(getValue),
          ]),
        };
      } catch (e) {
        return { value: null, error: "Computed expression failed: " + e };
      }
    });
    return acc;
  }, {} as Record<columnId, ComputedRef<{ value: columnValue; error?: string }>>);

  function getValue(id: columnId): columnValue {
    return isSelected(id) ? getRawValue(id) : null;
  }

  function getRawValue(id: columnId): columnValue {
    const computedValue = computedValueMap[id];
    return computedValue ? computedValue.value.value : formValues.value[id];
  }

  function getValuesWithComputed(): IRow {
    const values = {
      ...formValues.value,
      ...Object.fromEntries(
        Object.entries(computedValueMap).map(([id, result]) => [
          id,
          result.value.value,
        ])
      ),
    };
    return Object.fromEntries(
      Object.entries(values).filter(([id]) => isSelected(id))
    );
  }

  // setup visibility signals
  const visibilityMap = metadata.value.columns.reduce((acc, column) => {
    const cleanExpression = column.visible?.replaceAll('"', "'") || "true";

    const exprString = column.visible;
    const params: string[] = extractParamsFromExpression(exprString || "");

    const paramsString = params.join(", ");
    const visibilityFunction = new Function(
      paramsString,
      "return " + cleanExpression
    );

    // use function with apply to pass parameters dynamically while keeping reactivity
    acc[column.id] = computed(
      () =>
        isSelected(column.id) &&
        !!visibilityFunction.apply(null, params.map(getValue))
    );

    return acc;
  }, {} as Record<columnId, ComputedRef<boolean>>);

  const requiredMap = metadata.value.columns.reduce((acc, column) => {
    if (typeof column.required === "boolean") {
      acc[column.id] = computed(() => !!column.required);
    } else if (
      column.required?.toLocaleLowerCase() === "true" ||
      column.required?.toLocaleLowerCase() === "false"
    ) {
      const requiredBool = column.required.toLocaleLowerCase() === "true";
      acc[column.id] = computed(() => requiredBool);
    } else if (typeof column.required === "string") {
      try {
        const requiredExpression = column.required;
        const cleanExpression =
          requiredExpression.replaceAll('"', "'") || "false";
        const params: string[] =
          extractParamsFromExpression(requiredExpression);
        const paramsString = params.join(", ");
        const requiredFunction = new Function(
          paramsString,
          "return eval(`" + cleanExpression + "`)"
        );
        acc[column.id] = computed(
          () => !!requiredFunction.apply(null, params.map(getValue))
        );
      } catch (e) {
        console.error(
          "Error creating required function for column",
          column.id,
          e
        );
        acc[column.id] = computed(() => false);
      }
    } else {
      // default to not required
      acc[column.id] = computed(() => false);
    }
    return acc;
  }, {} as Record<columnId, ComputedRef<boolean>>);

  const errorMap = ref<Record<columnId, string>>({});
  const lastScrollTo = ref<columnId>();
  const currentErrorField = ref<IColumn | undefined>(undefined);

  // fields shown in the form, also used to decide whether their section or heading is shown
  const isFieldVisible = (column: IColumn) =>
    visibilityMap[column.id]?.value === true &&
    // only show AUTO_ID columns when they have a value
    (column.columnType !== "AUTO_ID" ||
      formValues.value[column.id] !== undefined);

  // Fields.vue does not render columns that have a constant value
  const isFieldRendered = (column: IColumn) =>
    isFieldVisible(column) &&
    !Object.keys(toValue(constantValues) || {}).includes(column.id);

  const sections: Ref<LegendSection[]> = ref([]);
  // SECTION and HEADING columns are shown when at least one of their fields is rendered;
  // their own visible expression is not used
  const groupVisibilityMap: Record<columnId, ComputedRef<boolean>> = {};

  // first pass to get sections
  metadata.value.columns.forEach((column) => {
    if (column.columnType === "SECTION") {
      const columns = metadata.value.columns.filter(
        (col) =>
          col.section === column.id &&
          !col.id.startsWith("mg_") &&
          col.id !== column.id
      );
      // headings have no value, so they do not make a section visible
      const fieldColumns = columns.filter(
        (col) => col.columnType !== "HEADING"
      );

      const isVisible = computed(() => fieldColumns.some(isFieldRendered));
      groupVisibilityMap[column.id] = isVisible;

      const section: LegendSection = {
        id: column.id,
        label: column.formLabel ?? column.label,
        type: "SECTION",
        headers: [],
        isVisible,
        isActive: computed(
          () =>
            section.headers.some((header) => unref(header.isActive)) ||
            visibleColumnSectionsIds.value.has(column.id)
        ),
        errorCount: computed(() => {
          return columns.reduce((acc, col) => {
            if (visibleColumnErrors.value[col.id]) {
              return acc + 1;
            }
            return acc;
          }, 0);
        }),
      };

      if (section.id === "mg_top_of_form") {
        section.label = metadata.value.id;
      }

      sections.value.push(section);
    }
  });

  // second pass to get headings and columns
  metadata.value.columns.forEach((column) => {
    if (column.columnType !== "SECTION") {
      const section = sections.value.find(
        (section) => section.id === column.section
      );
      if (section && column.columnType === "HEADING") {
        const headingColumns = metadata.value.columns.filter(
          (col) =>
            col.heading === column.id &&
            col.id !== column.id &&
            !col.id.startsWith("mg_")
        );

        const isVisible = computed(() => headingColumns.some(isFieldRendered));
        groupVisibilityMap[column.id] = isVisible;

        section.headers.push({
          id: column.id,
          label: column.formLabel ?? column.label,
          type: "HEADING",
          isVisible,
          isActive: computed(() =>
            headingColumns.some((col) => visibleColumnIds.value.has(col.id))
          ),
          errorCount: computed(() => {
            return headingColumns.reduce((acc, col) => {
              if (visibleColumnErrors.value[col.id]) {
                return acc + 1;
              }
              return acc;
            }, 0);
          }),
        });
      }
    }
  });

  const gotoSection = (id: string) => {
    sections.value.forEach((section) => {
      if (section.id === id) {
        scrollTo(
          `${metadata.value.schemaId}-${metadata.value.id}-${id}-form-field`
        );
      }
      section.headers.forEach((header) => {
        if (header.id === id) {
          scrollTo(
            `${metadata.value.schemaId}-${metadata.value.id}-${id}-form-field`
          );
        }
      });
    });
  };

  const requiredFields = computed(() => {
    return metadata.value?.columns.filter(
      (column: IColumn) =>
        visibilityMap[column.id]?.value === true &&
        requiredMap[column.id]?.value === true &&
        // sections and headings hold no value, so they can never be filled
        !["AUTO_ID", "SECTION", "HEADING"].includes(column.columnType)
    );
  });

  const emptyRequiredFields = computed(() => {
    return (
      requiredFields.value?.filter((column: IColumn) => {
        if (column.columnType === "BOOL") {
          //boolean required fields are considered filled when they are either true or false
          return (
            getValue(column.id) === undefined || getValue(column.id) === null
          );
        } else {
          return !getValue(column.id);
        }
      }) || []
    );
  });

  const requiredMessage = computed(() => {
    const fieldPlural =
      emptyRequiredFields.value.length > 1 ? "fields" : "field";
    if (emptyRequiredFields.value.length === 0) {
      return "All required fields are filled";
    } else {
      return `${emptyRequiredFields.value.length}/${requiredFields.value.length} required ${fieldPlural} left`;
    }
  });

  const errorMessage = computed(() => {
    const errorCount = Object.values(visibleColumnErrors.value).filter(
      (value) => value !== ""
    ).length;
    const fieldLabel = errorCount === 1 ? "field requires" : "fields require";
    return errorCount > 0
      ? `${errorCount} ${fieldLabel} attention before you can save this ${metadata.value.label}`
      : "";
  });

  const currentRequiredField = ref<IColumn | null>(null);
  const gotoNextRequiredField = () => {
    if (!emptyRequiredFields.value || emptyRequiredFields.value.length === 0) {
      return;
    }
    if (currentRequiredField.value === null) {
      currentRequiredField.value = emptyRequiredFields.value[0] ?? null;
    } else {
      const currentIndex = emptyRequiredFields.value
        .map((column) => column.id)
        .indexOf(currentRequiredField.value.id);
      const nextIndex = currentIndex + 1;
      currentRequiredField.value =
        emptyRequiredFields.value[
          nextIndex >= emptyRequiredFields.value.length ? 0 : nextIndex
        ] ?? null;
    }
    if (currentRequiredField.value) {
      scrollTo(
        `${metadata.value.schemaId}-${metadata.value.id}-${currentRequiredField.value.id}-form-field`
      );
    }
  };
  const gotoPreviousRequiredField = () => {
    if (!emptyRequiredFields.value) {
      return;
    }
    if (currentRequiredField.value === null) {
      if (emptyRequiredFields.value.length > 0) {
        currentRequiredField.value = emptyRequiredFields.value[0] ?? null;
      } else {
        currentRequiredField.value = null;
      }
    } else {
      const currentIndex = emptyRequiredFields.value
        .map((column) => column.id)
        .indexOf(currentRequiredField.value?.id ?? "");
      const prevIndex = currentIndex - 1;
      currentRequiredField.value =
        emptyRequiredFields.value[
          prevIndex < 0 ? emptyRequiredFields.value.length - 1 : prevIndex
        ] ?? null;
    }
    if (currentRequiredField.value) {
      scrollTo(
        `${metadata.value.schemaId}-${metadata.value.id}-${currentRequiredField.value.id}-form-field`
      );
    }
    if (currentRequiredField.value) {
      scrollTo(
        `${metadata.value.schemaId}-${metadata.value.id}-${currentRequiredField.value.id}-form-field`
      );
    }
  };

  const validateAllColumns = () => {
    errorMap.value = {};
    metadata.value.columns.forEach((column) => {
      validateColumn(column);
    });
  };

  const validateKeyColumns = () => {
    errorMap.value = {};
    const keyColumns = metadata.value.columns.filter((col) => col.key === 1);
    keyColumns.forEach((column) => {
      validateColumn(column);
    });
  };

  const validateColumn = (column: IColumn) => {
    const error = getColumnError(
      column,
      getValuesWithComputed(),
      metadata.value
    );
    if (error) {
      errorMap.value[column.id] = error;
    } else {
      delete errorMap.value[column.id];
    }
  };

  watch(requiredFields, (_, oldRequiredFields) => {
    oldRequiredFields.forEach((column) => {
      if (
        dirtyFields.value.has(column.id) ||
        blurredFields.value.has(column.id)
      ) {
        validateColumn(column);
      }
    });
  });

  const gotoPreviousError = () => {
    const keys = Object.keys(visibleColumnErrors.value);
    if (!keys.length) {
      return;
    }
    const currentIndex = keys.indexOf(currentErrorField.value?.id ?? "");
    const prevIndex = currentIndex - 1;
    const previousErrorColumnId =
      keys[prevIndex < 0 ? keys.length - 1 : prevIndex];

    if (previousErrorColumnId) {
      currentErrorField.value = metadata.value.columns.find(
        (col) => col.id === previousErrorColumnId
      );
      scrollTo(
        `${metadata.value.schemaId}-${metadata.value.id}-${previousErrorColumnId}-form-field`
      );
    }
  };

  const gotoNextError = () => {
    const keys = Object.keys(visibleColumnErrors.value);
    if (!keys.length) {
      return;
    }
    const currentIndex = keys.indexOf(currentErrorField.value?.id ?? "");
    const nextIndex = currentIndex + 1;
    const nextErrorColumnId = keys[nextIndex >= keys.length ? 0 : nextIndex];

    if (nextErrorColumnId) {
      currentErrorField.value = metadata.value.columns.find(
        (col) => col.id === nextErrorColumnId
      );
      scrollTo(
        `${metadata.value.schemaId}-${metadata.value.id}-${nextErrorColumnId}-form-field`
      );
    }
  };

  const insertInto = async () => {
    const formData = toFormData(getValuesWithComputed());
    const query = `mutation insert($value:[${metadata.value.id}Input]){insert(${metadata.value.id}:$value){message}}`;
    formData.append("query", query);
    try {
      const res = await $fetch(`/${metadata.value.schemaId}/graphql`, {
        method: "POST",
        body: formData,
      });
      // after inserting, we want to set the row key, now we know there is one
      await resetRowKey();
      return res;
    } catch (error) {
      await handleFetchError(error, "Error on inserting");
    }
  };

  const updateInto = async () => {
    const formData = toFormData(getValuesWithComputed());
    const query = `mutation update($value:[${metadata.value.id}Input]){update(${metadata.value.id}:$value){message}}`;
    formData.append("query", query);
    try {
      const res = await $fetch(`/${metadata.value.schemaId}/graphql`, {
        method: "POST",
        body: formData,
      });
      return res;
    } catch (error) {
      await handleFetchError(error, "Error on updating");
    }
  };

  const deleteRecord = async () => {
    const key = await getPrimaryKey(
      formValues.value,
      metadata.value.id,
      metadata.value.schemaId as string
    );
    const query = `mutation delete($pkey:[${metadata.value.id}Input]){delete(${metadata.value.id}:$pkey){message}}`;
    const variables = { pkey: [key] };

    return $fetch(`/${metadata.value.schemaId}/graphql`, {
      method: "POST",
      body: {
        query,
        variables,
      },
    }).catch((error) =>
      handleFetchError(error, "Error on delete form database")
    );
  };

  const onBlurColumn = (column: IColumn) => {
    blurredFields.value.add(column.id);
    validateColumn(column);
  };

  const onUpdateColumn = (column: IColumn) => {
    dirtyFields.value.add(column.id);
    //only update error map if error already shown so it is removed
    if (errorMap.value[column.id]) {
      validateColumn(column);
    }
  };

  const visibleColumnIds = ref<Set<string>>(new Set<string>());

  const onViewColumn = (column: IColumn) => {
    visibleColumnIds.value.add(column.id);
  };

  const onLeaveViewColumn = (column: IColumn) => {
    visibleColumnIds.value.delete(column.id);
  };

  const visibleColumns = computed(() => {
    return metadata.value?.columns
      .filter((column) => !column.id.startsWith("mg_"))
      .filter((column) =>
        groupVisibilityMap[column.id]
          ? groupVisibilityMap[column.id]?.value === true
          : isFieldVisible(column)
      );
  });

  const visibleColumnSectionsIds = computed(() => {
    return metadata.value?.columns
      .filter((column) => visibleColumnIds.value.has(column.id))
      .reduce((acc, column) => {
        if (column.section) {
          acc.add(column.section);
        }
        return acc;
      }, new Set<string>());
  });

  // reactive intersection of visible columns and error columns
  const visibleColumnErrors = computed(() => {
    const visibleColIds = visibleColumns.value.map((col) => col.id);
    const computedErrors: Record<columnId, string> = {};
    Object.entries(computedValueMap).forEach(([key, result]) => {
      if (result.value.error) {
        computedErrors[key] = result.value.error;
      }
    });
    const visibleErrors = Object.entries({
      ...errorMap.value,
      ...computedErrors,
    }).filter(([key]) => visibleColIds.includes(key));
    return Object.fromEntries(visibleErrors);
  });

  const visibleSectionList = computed(() =>
    sections.value.filter(
      (s) => s.type === "SECTION" && unref(s.isVisible) !== false
    )
  );

  const currentSection = computed(() => {
    // a hidden section can stay active: its fields unmount without reporting they left the view
    const activeSections = visibleSectionList.value.filter((s) =>
      unref(s.isActive)
    );
    if (activeSections.length < 1) {
      return visibleSectionList.value[0]?.id || null;
    } else {
      return activeSections[0]?.id || null;
    }
  });

  const nextSection = computed(() => {
    const sectionList = visibleSectionList.value;
    const currentIndex = sectionList.findIndex(
      (s) => s.id === currentSection.value
    );
    if (currentIndex >= 0 && currentIndex < sectionList.length - 1) {
      return sectionList[currentIndex + 1];
    }
    return null;
  });

  const previousSection = computed(() => {
    const sectionList = visibleSectionList.value;
    const currentIndex = sectionList.findIndex(
      (s) => s.id === currentSection.value
    );
    if (currentIndex > 0) {
      return sectionList[currentIndex - 1];
    }
    return null;
  });

  async function handleFetchError(error: any, message: string) {
    if (error.statusCode && error.statusCode >= 400) {
      const { hasSessionTimeout } = await useSession();
      if (await hasSessionTimeout()) {
        console.log("Session has timed out, ask for re-authentication");
        throw new SessionExpiredError(
          "Session has expired, please log in again."
        );
      }
    }
    // if we don't suspect a session timeout, rethrow the original error
    throw error;
  }

  function scrollTo(elementId: string) {
    lastScrollTo.value = elementId;
    const container = document.getElementById(scrollContainerId.value);

    //lazy scroll, might need to wait for elements to be mounted first
    function attemptScroll(depth = 0) {
      if (container && elementId.endsWith("mg_top_of_form-form-field")) {
        container.scrollTo({
          top: 0,
          behavior: "auto",
        });
      } else {
        const target = document.getElementById(elementId);
        if (container && target) {
          const SCROLL_PADDING = 32;
          const offset =
            target.offsetTop - container.offsetTop - SCROLL_PADDING;
          container.scrollTo({ top: offset, behavior: "auto" });
        } else {
          // try again on the next frame until the element exists
          if (depth < 100) {
            requestAnimationFrame(() => attemptScroll(depth + 1));
          }
        }
      }
    }

    attemptScroll();
  }

  function isValid() {
    validateAllColumns();
    return Object.keys(visibleColumnErrors.value).length < 1;
  }

  function isDraftValid() {
    validateKeyColumns();
    return Object.keys(visibleColumnErrors.value).length < 1;
  }

  const values = computed(() => formValues.value);

  const rowKey = ref<Record<string, columnValue>>({});

  async function resetRowKey(): Promise<Record<string, columnValue>> {
    const resp = await getPrimaryKey(
      getValuesWithComputed(),
      metadata.value.id,
      metadata.value.schemaId
    );
    rowKey.value = resp;
    return resp;
  }

  const showLegend = computed(() =>
    Boolean(
      sections.value.length > 1 ||
        (sections.value.length === 1 &&
          (sections.value[0]?.headers.length ?? 0) > 0)
    )
  );

  return {
    requiredFields,
    emptyRequiredFields,
    requiredMessage,
    errorMessage,
    gotoSection,
    nextSection,
    previousSection,
    gotoNextRequiredField,
    gotoPreviousRequiredField,
    gotoNextError,
    gotoPreviousError,
    insertInto,
    updateInto,
    deleteRecord,
    onUpdateColumn,
    onBlurColumn,
    onViewColumn,
    onLeaveViewColumn,
    sections,
    currentSection,
    visibleColumns,
    visibleColumnErrors,
    validateAllColumns,
    validateKeyColumns,
    lastScrollTo, //for debug
    visibleColumnIds,
    requiredMap,
    isValid,
    isDraftValid,
    values,
    getValue,
    resetRowKey,
    rowKey,
    showLegend,
    getScrollContainerId,
    setScrollContainerId,
    metadata: metadata,
  };
}

export interface UseForm {
  values: ComputedRef<IRow>;
  getValue: (id: columnId) => columnValue;
  rowKey: Ref<Record<string, columnValue>>;
  getScrollContainerId: () => Ref<string>;
  setScrollContainerId: (id: string) => void;
  metadata: Ref<ITableMetaData>;

  /* ───────────── triggers (re)fetch on demand ───────────── */
  resetRowKey: () => Promise<Record<string, columnValue>>;

  /* ───────────── Required field state ───────────── */
  requiredFields: ComputedRef<IColumn[]>;
  emptyRequiredFields: ComputedRef<IColumn[]>;
  requiredMessage: ComputedRef<string>;

  /* ───────────── Error state ───────────── */
  errorMessage: ComputedRef<string>;
  visibleColumnErrors: ComputedRef<Record<columnId, string>>;

  /* ───────────── Navigation / scrolling ───────────── */
  gotoSection: (id: string) => void;
  gotoNextRequiredField: () => void;
  gotoPreviousRequiredField: () => void;
  gotoNextError: () => void;
  gotoPreviousError: () => void;

  nextSection: ComputedRef<LegendSection | null | undefined>;
  previousSection: ComputedRef<LegendSection | null | undefined>;
  currentSection: ComputedRef<string | null>;

  lastScrollTo: Ref<string | undefined>; // debug

  /* ───────────── Visibility ───────────── */
  visibleColumns: ComputedRef<IColumn[]>;
  visibleColumnIds: Ref<Set<string>>;

  onViewColumn: (column: IColumn) => void;
  onLeaveViewColumn: (column: IColumn) => void;

  /* ───────────── Sections / layout ───────────── */
  sections: Ref<LegendSection[]>;
  showLegend: ComputedRef<boolean>;

  /* ───────────── Validation ───────────── */
  validateAllColumns: () => void;
  validateKeyColumns: () => void;
  isValid: () => boolean;
  isDraftValid: () => boolean;

  onUpdateColumn: (column: IColumn) => void;
  onBlurColumn: (column: IColumn) => void;

  /* ───────────── Persistence ───────────── */
  insertInto: () => Promise<any>;
  updateInto: () => Promise<any>;
  deleteRecord: () => Promise<any>;

  /* ───────────── Metadata-derived ───────────── */
  requiredMap: Record<columnId, ComputedRef<boolean>>;
}
