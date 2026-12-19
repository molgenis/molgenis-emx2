<script setup lang="ts">
import { computed, ref, useId } from "vue";
import { useAsyncData } from "#app";
import {
  isColumnValueObject,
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
import { recordTitle } from "../../utils/recordTitle";
import { equalsFilter, nestedRecordLink } from "../../utils/recordPath";
import fetchTableMetadata from "../../composables/fetchTableMetadata";
import { keyColumns } from "../../utils/keyColumns";
import { getPrimaryKey } from "../../utils/getPrimaryKey";
import Legend from "../Legend.vue";
import SidebarLayout from "./SidebarLayout.vue";
import DisplayRecordSection from "./RecordSection.vue";

const props = withDefaults(
  defineProps<{
    tableId?: string;
    columns: IColumn[];
    row: IRow;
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

interface ITableRef {
  schemaId: string;
  tableId: string;
}

// useId, not a random id: the key must match between server render and hydration.
const instanceId = useId();
const { data: parentFilter, status } = useAsyncData(
  () => `record-${instanceId}-${props.schemaId}-${props.tableId}`,
  async () => {
    const { schemaId, tableId } = props;
    if (!schemaId || !tableId) {
      return null;
    }
    try {
      const key = await getPrimaryKey(props.row, tableId, schemaId);
      if (!(await isCompleteKey(key, { schemaId, tableId }))) {
        throw new Error(`Row lacks part of the key of ${tableId}`);
      }
      return equalsFilter(key);
    } catch (error) {
      console.warn("Lists show as plain values:", error);
      return null;
    }
  },
  { watch: [() => props.row] }
);

async function isCompleteKey(key: IRow, table: ITableRef): Promise<boolean> {
  const metadata = await fetchTableMetadata(table.schemaId, table.tableId);
  const checks = keyColumns(metadata).map(async (column) => {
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
  const { schemaId, tableId } = props;
  const filter = parentFilter.value;
  const resolved: Record<string, RecordList> = {};
  if (!schemaId || !tableId || !filter) {
    return resolved;
  }
  for (const column of visibleColumns.value) {
    if (
      isListDisplay(column.display) &&
      column.refTableId &&
      column.refSchemaId
    ) {
      resolved[column.id] = {
        display: column.display,
        schemaId: column.refSchemaId,
        tableId: column.refTableId,
        through: { schemaId, tableId, columnId: column.id, filter },
        titleTemplate: column.refLabel ?? column.refLabelDefault,
        linkTo: listLink(column),
        rowClick: rowClick(column),
      };
    }
  }
  return resolved;
});

function rowClick(column: IColumn): ((row: IRow) => void) | undefined {
  const onValueClick = props.onValueClick;
  return onValueClick
    ? (row) => onValueClick({ metadata: column, data: row })
    : undefined;
}

function listLink(
  column: IColumn
): ((row: IRow, table: ITableMetaData) => string) | undefined {
  const route = props.config?.columns?.[column.id]?.route;
  const recordPath = props.recordPath;
  return route && recordPath && column.refSchemaId === props.schemaId
    ? (row, table) => nestedRecordLink(recordPath, column, route, table, row)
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

const title = computed(() =>
  recordTitle(props.columns, props.row, props.titleTemplate)
);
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
