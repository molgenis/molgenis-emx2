<script setup lang="ts">
import {
  assertString,
  toStringValue,
} from "../../../../../tailwind-components/app/utils/typeUtils";
import { computed, ref, useId } from "vue";
import type {
  Crumb,
  ITableSettings,
} from "../../../../../tailwind-components/types/types";
import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import { useRoute, useRouter } from "#app/composables/router";
import { useSchemaPermissions } from "../../../../../tailwind-components/app/composables/useSchemaPermissions";
import { useTablePermission } from "../../../../../tailwind-components/app/composables/useTablePermission";
import Message from "../../../../../tailwind-components/app/components/Message.vue";
import { watch } from "vue";
import { useHead } from "#app";
import TableEMX2 from "../../../../../tailwind-components/app/components/table/TableEMX2.vue";
import BreadCrumbs from "../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import { getPrimaryKey } from "../../../../../tailwind-components/app/utils/getPrimaryKey";
import { keySlug } from "../../../../../tailwind-components/app/utils/navigationUtils";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import constants from "../../../../../tailwind-components/app/utils/constants";
import {
  columnOrderFromUrlParam,
  columnOrderToUrlParam,
} from "../../../../../tailwind-components/app/utils/columnOrderParam";
import { definePageMeta } from "#imports";
import Container from "../../../../../tailwind-components/app/components/Container.vue";
import type { IRow } from "../../../../../metadata-utils/src/types";

const route = useRoute();
const router = useRouter();
const schemaId = toStringValue(route.params.schema, "schema route parameter");
const tableId = toStringValue(route.params.table, "table route parameter");

useHead({ title: `${tableId} - ${schemaId}  - Molgenis` });

definePageMeta({
  layout: "wide",
});

const currentPage = computed(() => {
  const queryPageNumber = Number(route.query?._page);
  return !isNaN(queryPageNumber) && typeof queryPageNumber === "number"
    ? Math.round(queryPageNumber)
    : 1;
});

const currentPageSize = computed(() => {
  const queryPageSizeNumber = Number(route.query?._pagesize);
  if (!constants.PAGE_SIZE_OPTIONS.includes(queryPageSizeNumber)) {
    return constants.PAGE_SIZE_DEFAULT;
  }
  return !isNaN(queryPageSizeNumber) && typeof queryPageSizeNumber === "number"
    ? Math.round(queryPageSizeNumber)
    : constants.PAGE_SIZE_DEFAULT;
});

const search = computed(() => route.query._search as string);

function sortFromRoute(): ITableSettings["orderby"] {
  const sort = typeof route.query._sort === "string" ? route.query._sort : "";
  return sort.startsWith("-")
    ? { column: sort.slice(1), direction: "DESC" }
    : { column: sort, direction: "ASC" };
}

function sortToQuery({ column, direction }: ITableSettings["orderby"]) {
  if (!column) {
    return undefined;
  }
  return direction === "DESC" ? `-${column}` : column;
}

function settingsFromRoute(): ITableSettings {
  return {
    page: currentPage.value,
    pageSize: currentPageSize.value,
    orderby: sortFromRoute(),
    search: search.value || "",
    orderedColumns: route.query._columns
      ? columnOrderFromUrlParam(route.query._columns as string)
      : undefined,
  };
}

const tableSettings = ref<ITableSettings>(settingsFromRoute());

watch(
  () => route.query,
  () => {
    const routeSettings = settingsFromRoute();
    if (JSON.stringify(routeSettings) !== JSON.stringify(tableSettings.value)) {
      tableSettings.value = routeSettings;
    }
  }
);

const tableMetadata = await fetchTableMetadata(schemaId, tableId);

function handleSettingsUpdate() {
  const query = {
    ...route.query,
    _sort: sortToQuery(tableSettings.value.orderby),
    _search:
      tableSettings.value.search === ""
        ? undefined
        : tableSettings.value.search,
    _page: tableSettings.value.page < 2 ? undefined : tableSettings.value.page,
    _columns:
      tableSettings.value.orderedColumns &&
      columnOrderToUrlParam(tableSettings.value.orderedColumns),
    _pagesize:
      tableSettings.value.pageSize === constants.PAGE_SIZE_DEFAULT
        ? undefined
        : tableSettings.value.pageSize,
  };

  router.push({ query });
}

async function handleViewRowRequest(row: IRow) {
  const primaryKeys = await getPrimaryKey(row, tableId, schemaId);

  router.push({
    path: `/${schemaId}/${tableId}/${keySlug(primaryKeys)}`,
    query: {
      keys: JSON.stringify(primaryKeys),
    },
  });
}

const crumbs: Crumb[] = [
  { label: schemaId, url: `/${schemaId}` },
  { label: tableMetadata.label || tableMetadata.id, url: "" },
];

const currentBreadCrumb = computed(
  () => tableMetadata.label ?? tableMetadata.id
);

watch(tableSettings, handleSettingsUpdate, { deep: true });

const schemaPermissions = await useSchemaPermissions(schemaId);
const { canView, canInsert, canUpdate, canDelete, isRowLevel, userRoles } =
  useTablePermission(schemaPermissions, tableId, tableMetadata.tableType);
const enableFilters = true;
</script>
<template>
  <Container :wide="true">
    <PageHeader :title="tableMetadata?.label ?? ''" align="left">
      <template #prefix>
        <BreadCrumbs
          :align="'left'"
          :crumbs="crumbs"
          :current="currentBreadCrumb"
        />
      </template>
    </PageHeader>

    <Message v-if="!canView" id="table-no-view-permission" invalid>
      You don't have permission to view this table. Please sign in or contact
      your administrator to request access.
    </Message>

    <TableEMX2
      v-else
      :schemaId="schemaId"
      :tableId="tableId"
      :enable-filters="enableFilters"
      v-model:settings="tableSettings"
      :canInsert="canInsert"
      :canUpdate="canUpdate"
      :canDelete="canDelete"
      :isRowLevel="isRowLevel"
      :userRoles="userRoles"
      @view-details="handleViewRowRequest"
    >
      <template #additional-row-actions="{ row }">
        <Button
          :id="useId()"
          :icon-only="true"
          type="inline"
          icon="info"
          label="view row details"
          @click="handleViewRowRequest(row)"
        />
      </template>
    </TableEMX2>
  </Container>
</template>
