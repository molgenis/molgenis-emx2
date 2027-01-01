<script setup lang="ts">
import { createReusableTemplate } from "@vueuse/core";
import { computed, ref } from "vue";
import ComponentActions from "../ComponentActions.vue";
import DashboardPage from "../../dashboard/DashboardPage.vue";
import Message from "../../Message.vue";
import { useDashboardSource } from "../../../composables/useDashboardSource";
import { decodeState, encodeState } from "../../../utils/dashboard/urlState";
import {
  actionsToolbarShowDelay,
  actionsToolbarHideDelay,
} from "../../../utils/cms/constants.ts";

import type { IDashboards } from "../../../../types/cms";
import type { DashboardState } from "../../../../types/dashboard";

const props = withDefaults(
  defineProps<IDashboards & { schema: string; isEditable?: boolean }>(),
  {
    isEditable: false,
  }
);

const emit = defineEmits(["add", "edit", "delete", "move", "updateText"]);
const showMenu = ref<boolean>(false);

function readState(raw?: string): DashboardState {
  try {
    const { root, panels } = JSON.parse(raw || "{}");
    return decodeState({ root, panels: JSON.stringify(panels) });
  } catch (error) {
    console.error(`The dashboard ${props.id} cannot read its state`, error);
    return decodeState({});
  }
}

// Read once: a refetch can return a state older than an edit that still waits for its write.
const local = ref<DashboardState>(readState(props.dashboardState));
const state = computed({
  get: () => local.value,
  set: (next) => {
    local.value = next;
    if (!props.isEditable) return;
    const { root, panels } = next;
    emit("updateText", JSON.stringify({ root, panels }), "dashboardState");
  },
});

const schemaId = computed(() => props.dashboardSchema || props.schema);
const { rootTables, error, query, loadPaths, tableLink } = useDashboardSource(
  () => schemaId.value
);
const dashboardRoute = computed(() => ({
  path: `/${schemaId.value}/dashboard`,
  query: encodeState({}, local.value),
}));
const [DefineDashboard, ReuseDashboard] = createReusableTemplate();
</script>

<template>
  <DefineDashboard>
    <Message v-if="error" :id="`${id}-error`" invalid>{{ error }}</Message>
    <ClientOnly>
      <DashboardPage
        :key="schemaId"
        v-model="state"
        :readOnly="!isEditable"
        :query="query"
        :rootTables="rootTables"
        :loadPaths="loadPaths"
        :tableLink="tableLink"
      />
    </ClientOnly>
  </DefineDashboard>

  <VMenu
    v-if="isEditable"
    v-model:shown="showMenu"
    showGroup="component-menu"
    :triggers="['hover', 'focus']"
    :popperTriggers="['hover', 'focus']"
    :delay="{ show: actionsToolbarShowDelay, hide: actionsToolbarHideDelay }"
    placement="bottom-start"
    noAutoFocus
  >
    <template #popper>
      <ComponentActions
        name="Dashboard"
        :id="`${id}-toolbar`"
        :aria-controls="id"
        @add="$emit('add')"
        @edit="$emit('edit')"
        @delete="$emit('delete')"
        @move="$emit('move', $event)"
      />
    </template>
    <div :id="id" class="mb-2.5">
      <p v-if="local.panels.length === 0" class="mb-2 text-record-value">
        This dashboard counts data in the schema {{ schemaId }}. To use another
        schema, select the pencil in the toolbar and fill in "dashboard schema".
      </p>
      <ReuseDashboard />
    </div>
  </VMenu>
  <div v-else-if="local.panels.length > 0" :id="id" class="mb-2.5">
    <ReuseDashboard />
    <NuxtLink :to="dashboardRoute" class="text-link underline text-body-sm">
      Open in dashboard
    </NuxtLink>
  </div>
</template>
