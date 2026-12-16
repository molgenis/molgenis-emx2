<script setup lang="ts">
import { computed, ref, useId } from "vue";
import { useAsyncData } from "#app";
import {
  isColumnValueObject,
  type columnValue,
  type IColumn,
  type IRow,
  type ITableMetaData,
  type LegendHeading,
  type LegendSection,
} from "../../../../metadata-utils/src/types";
import type { cellPayload } from "../../../types/types";
import type { TableConfig, RecordList } from "../../../types/recordConfig";
import type {
  RecordHeading,
  RecordLayout,
  RecordSection,
  RecordSectionGroup,
} from "../../../types/record";
import { isListDisplay } from "../../../../metadata-utils/src/types";
import { groupRecordSections } from "../../utils/groupRecordSections";
import { NESTED_LIST_LIMIT } from "../../utils/deriveRecordQuery";
import { recordTitle } from "../../utils/recordTitle";
import {
  titleOfColumns,
  titleText,
  type ITitle,
} from "../../utils/displayUtils";
import { equalsFilter, nestedRecordLink } from "../../utils/recordPath";
import fetchMetadata from "../../composables/fetchMetadata";
import { getPrimaryKey } from "../../utils/getPrimaryKey";
import Legend from "../Legend.vue";
import SidebarLayout from "./SidebarLayout.vue";
import DisplayRecordSection from "./RecordSection.vue";

const props = withDefaults(
  defineProps<{
    columns: IColumn[];
    row: IRow;
    tableId?: string;
    showTableOfContents?: boolean;
    layout?: RecordLayout;
    titleTemplate?: string;
    config?: TableConfig;
    recordPath?: string;
    schemaId?: string;
    onValueClick?: (payload: cellPayload) => void;
  }>(),
  {
    showTableOfContents: true,
    layout: "CARDS",
  }
);

const MAX_TITLE_FROM_TEMPLATE_LENGTH = 20;

interface ITableRef {
  schemaId: string;
  tableId: string;
}

interface ILoadedList {
  target?: ITableMetaData;
  filter: Record<string, unknown>;
}

// useId, not a random id: the key must match between server render and hydration.
const instanceId = useId();
const { data: loaded, status } = useAsyncData(
  () => `record-${instanceId}-${props.schemaId}-${props.tableId}`,
  async () => {
    const schemaId = props.schemaId;
    const tableId = props.tableId;
    if (!schemaId || !tableId) {
      return null;
    }
    const own = { schemaId, tableId };
    const loadedLists = await Promise.all(
      props.columns.map(
        async (column): Promise<[string, ILoadedList | undefined]> => [
          column.id,
          await loadList(column, own),
        ]
      )
    );
    return {
      ownTable: await findTable(own),
      lists: Object.fromEntries(loadedLists),
    };
  },
  { watch: [() => props.row] }
);

async function findTable(
  table: ITableRef
): Promise<ITableMetaData | undefined> {
  const schema = await fetchMetadata(table.schemaId);
  return schema.tables.find((candidate) => candidate.id === table.tableId);
}

async function loadList(
  column: IColumn,
  own: ITableRef
): Promise<ILoadedList | undefined> {
  if (
    !isListDisplay(column.display) ||
    !column.refTableId ||
    !column.refSchemaId
  ) {
    return undefined;
  }
  const listed = { schemaId: column.refSchemaId, tableId: column.refTableId };
  try {
    return {
      target: await findTable(listed),
      filter: await listFilter(column, listed, own),
    };
  } catch (error) {
    console.warn(`List ${column.id} shows as a plain value:`, error);
    return undefined;
  }
}

async function listFilter(
  column: IColumn,
  listed: ITableRef,
  own: ITableRef
): Promise<Record<string, unknown>> {
  if (column.columnType === "REFBACK" && column.refBackId) {
    return { [column.refBackId]: { equals: [await keyOf(props.row, own)] } };
  }
  const value = props.row[column.id];
  const values: columnValue[] = Array.isArray(value) ? value : [value];
  return {
    _or: await Promise.all(
      values
        .filter((item) => item != null)
        .map(async (item) =>
          equalsFilter(
            isColumnValueObject(item) ? await keyOf(item, listed) : item
          )
        )
    ),
  };
}

async function keyOf(row: IRow, table: ITableRef): Promise<IRow> {
  const key = await getPrimaryKey(row, table.tableId, table.schemaId);
  if (!(await isCompleteKey(key, table))) {
    throw new Error(`Row lacks part of the key of ${table.tableId}`);
  }
  return key;
}

async function isCompleteKey(key: IRow, table: ITableRef): Promise<boolean> {
  const metadata = await findTable(table);
  const keyColumns = (metadata?.columns ?? []).filter(
    (column) => column.key === 1
  );
  const checks = keyColumns.map(async (column) => {
    const part = key[column.id];
    if (part == null) {
      return false;
    }
    return column.refTableId && isColumnValueObject(part)
      ? isCompleteKey(part, {
          schemaId: column.refSchemaId ?? table.schemaId,
          tableId: column.refTableId,
        })
      : true;
  });
  return (await Promise.all(checks)).every(Boolean);
}

const ownTable = computed(() => loaded.value?.ownTable);

// A list field waits for its list, so it never shows first as a plain value.
const visibleColumns = computed(() =>
  props.columns.filter(
    (column) =>
      column.display !== "HIDDEN" &&
      !(status.value === "pending" && isListDisplay(column.display))
  )
);

const sections = computed(() =>
  groupRecordSections(visibleColumns.value, props.row)
);

const lists = computed(() => {
  const loadedLists = loaded.value?.lists ?? {};
  const resolved: Record<string, RecordList> = {};
  for (const column of visibleColumns.value) {
    const list = loadedLists[column.id];
    if (
      list &&
      isListDisplay(column.display) &&
      column.refTableId &&
      column.refSchemaId
    ) {
      resolved[column.id] = {
        display: column.display,
        schemaId: column.refSchemaId,
        tableId: column.refTableId,
        filter: list.filter,
        pageSize: NESTED_LIST_LIMIT,
        ...listTitle(column),
        linkTo: listLink(column, list.target),
        rowClick: rowClick(column),
      };
    }
  }
  return resolved;
});

function listTitle(column: IColumn): Partial<ITitle> {
  const titleTemplate = column.refLabel ?? column.refLabelDefault;
  return titleTemplate ? { titleTemplate, titleHeader: column.label } : {};
}

function rowClick(column: IColumn): ((row: IRow) => void) | undefined {
  const onValueClick = props.onValueClick;
  return onValueClick
    ? (row) => onValueClick({ metadata: column, data: row })
    : undefined;
}

function listLink(
  column: IColumn,
  target: ITableMetaData | undefined
): ((row: IRow) => string) | undefined {
  const route = props.config?.columns?.[column.id]?.route;
  const recordPath = props.recordPath;
  return route && target && recordPath && column.refSchemaId === props.schemaId
    ? (row) => nestedRecordLink(recordPath, column, route, target, row)
    : undefined;
}

const recordSections = computed<RecordSection[]>(() =>
  sections.value.flatMap((section) => [
    ...(hasOwnSection(section)
      ? [
          {
            kind: "section" as const,
            id: section.id,
            label: section.label,
            fields: section.fields,
          },
        ]
      : []),
    ...section.headings.map((heading) => ({
      kind: "heading" as const,
      ...heading,
    })),
  ])
);

function hasOwnSection(section: RecordSectionGroup): boolean {
  return section.fields.length > 0;
}

function legendAnchorId(section: RecordSectionGroup): string {
  return hasOwnSection(section)
    ? section.id
    : section.headings[0]?.id ?? section.id;
}

const hasTableOfContents = computed(
  () => props.showTableOfContents && recordSections.value.length > 1
);

const reportedSectionId = ref<string | null>(null);
const activeSectionId = computed(() => {
  const reported = recordSections.value.some(
    (recordSection) => recordSection.id === reportedSectionId.value
  )
    ? reportedSectionId.value
    : null;
  return reported ?? recordSections.value[0]?.id ?? null;
});

const legendGroups = computed<LegendSection[]>(() => {
  if (sections.value.length === 1) {
    return recordSections.value.flatMap((recordSection) =>
      recordSection.label
        ? [legendSection(recordSection.id, recordSection.label)]
        : []
    );
  }
  return sections.value.flatMap((section) => {
    if (section.label) {
      return [
        legendSection(
          section.id,
          section.label,
          section.headings.filter((heading) => heading.label).map(legendHeading)
        ),
      ];
    }
    return section.headings
      .filter((heading) => heading.label)
      .map((heading) => legendSection(heading.id, heading.label));
  });
});

function legendSection(
  id: string,
  label: string,
  headers: LegendHeading[] = []
): LegendSection {
  return {
    id,
    label,
    type: "SECTION",
    headers,
    isActive: id === activeSectionId.value,
  };
}

function legendHeading(heading: RecordHeading): LegendHeading {
  return {
    id: heading.id,
    label: heading.label,
    type: "HEADING",
    isActive: heading.id === activeSectionId.value,
  };
}

function goToSection(id: string): void {
  const group = sections.value.find((section) => section.id === id);
  const targetId = group ? legendAnchorId(group) : id;
  reportedSectionId.value = targetId;
  document.getElementById(targetId)?.scrollIntoView();
}

const title = computed(() => {
  const columns = ownTable.value?.columns ?? props.columns;
  const titleColumn = titleOfColumns(columns);
  const fromColumn =
    titleColumn && titleText(props.row, titleColumn.titleTemplate);
  if (fromColumn) {
    return fromColumn;
  }
  const keyTitle = recordTitle(columns, props.row);
  if (!props.titleTemplate) {
    return keyTitle;
  }
  const fromTemplate = recordTitle(columns, props.row, props.titleTemplate);
  return fromTemplate && fromTemplate.length < MAX_TITLE_FROM_TEMPLATE_LENGTH
    ? fromTemplate
    : keyTitle;
});
</script>

<template>
  <SidebarLayout :show-sidebar="hasTableOfContents">
    <template v-if="$slots.header" #header>
      <slot name="header" />
    </template>

    <template v-if="hasTableOfContents" #sidebar>
      <Legend
        :sections="legendGroups"
        class="hidden lg:block rounded-t-base rounded-b-alt shadow-primary"
        @goToSection="goToSection"
      >
        <template v-if="title" #title>
          <h2
            class="pl-7 mb-6 break-words text-heading-4xl font-display text-title-contrast"
          >
            {{ title }}
          </h2>
        </template>
      </Legend>
    </template>

    <template #main>
      <div v-if="$slots.intro" class="mb-7.5">
        <slot name="intro" />
      </div>
      <div
        class="grid"
        :class="layout === 'CARDS' ? 'lg:gap-2.5 gap-0' : 'gap-7.5'"
      >
        <DisplayRecordSection
          v-for="recordSection in recordSections"
          :key="recordSection.id"
          :section="recordSection"
          :layout="layout"
          :trackInView="hasTableOfContents"
          :lists="lists"
          @valueClick="onValueClick?.($event)"
          @inView="reportedSectionId = recordSection.id"
        >
          <template v-if="$slots.value" #value="{ field }">
            <slot name="value" :field="field" />
          </template>
        </DisplayRecordSection>
      </div>
    </template>
  </SidebarLayout>
</template>
