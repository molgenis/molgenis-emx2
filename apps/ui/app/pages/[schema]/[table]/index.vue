<script setup lang="ts">
import {
  assertString,
  toStringValue,
} from "../../../../../tailwind-components/app/utils/typeUtils";
import { computed, ref, useId } from "vue";
import type {
  Crumb,
  ITableSettings,
  sortDirection,
} from "../../../../../tailwind-components/types/types";
import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import { useRoute, useRouter } from "#app/composables/router";
import { useSession } from "../../../../../tailwind-components/app/composables/useSession";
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
  const queryPageNumber = Number(route.query?.page);
  return !isNaN(queryPageNumber) && typeof queryPageNumber === "number"
    ? Math.round(queryPageNumber)
    : 1;
});

const currentPageSize = computed(() => {
  const queryPageSizeNumber = Number(route.query?.pagesize);
  if (!constants.PAGE_SIZE_OPTIONS.includes(queryPageSizeNumber)) {
    return constants.PAGE_SIZE_DEFAULT;
  }
  return !isNaN(queryPageSizeNumber) && typeof queryPageSizeNumber === "number"
    ? Math.round(queryPageSizeNumber)
    : constants.PAGE_SIZE_DEFAULT;
});

const orderbyColumn = computed(() => route.query.orderby as string);
const orderbyDirection = computed(() =>
  route.query.order ? (route.query.order as sortDirection) : "ASC"
);

const search = computed(() => route.query.search as string);

function settingsFromRoute(): ITableSettings {
  return {
    page: currentPage.value,
    pageSize: currentPageSize.value,
    orderby: {
      column: orderbyColumn.value,
      direction: orderbyDirection.value,
    },
    search: search.value || "",
    orderedColumns: route.query.columns
      ? columnOrderFromUrlParam(route.query.columns as string)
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
    orderby: tableSettings.value.orderby.column,
    order: !tableSettings.value.orderby.column
      ? undefined
      : tableSettings.value.orderby.direction,
    search:
      tableSettings.value.search === ""
        ? undefined
        : tableSettings.value.search,
    page: tableSettings.value.page < 2 ? undefined : tableSettings.value.page,
    columns:
      tableSettings.value.orderedColumns &&
      columnOrderToUrlParam(tableSettings.value.orderedColumns),
    pagesize:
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

const { session, loadPermissionsForSchema } = await useSession();
await loadPermissionsForSchema(schemaId);
const { canView, canInsert, canUpdate, canDelete, isRowLevel, userRoles } =
  useTablePermission(session, schemaId, tableId, tableMetadata.tableType);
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
