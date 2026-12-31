<script setup lang="ts">
import { computed, onActivated, ref } from "vue";
import { navigateTo, useAsyncData, useRuntimeConfig } from "#app";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import LoadingContent from "../../../../tailwind-components/app/components/LoadingContent.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import { useSession } from "../../../../tailwind-components/app/composables/useSession";
import OrderModal from "../../components/OrderModal.vue";
import SelectedVariables from "../../components/SelectedVariables.vue";
import { fetchSelectedSections } from "../../composables/fetchSelectedSections";
import { useSelection } from "../../composables/useSelection";
import type { SubmittableState } from "../../utils/order";

const schema = useRuntimeConfig().public.schema;
const selection = useSelection();
const variableCount = computed(() => Object.keys(selection.value).length);

const {
  data: sections,
  status,
  refresh,
} = useAsyncData(
  "selected-sections",
  () => fetchSelectedSections(schema, selection.value),
  { immediate: false }
);

// The page is kept alive, so load on each visit instead of on each change made in the catalogue
onActivated(() => {
  savedMessage.value = "";
  refresh();
});

const showOrderModal = ref(false);
const savedMessage = ref("");

function onSaved(orderNumber: string, state: SubmittableState) {
  savedMessage.value =
    state === "Draft"
      ? `Order ${orderNumber} is saved as a draft`
      : `Order ${orderNumber} is submitted`;
}

const { session } = await useSession();
const user = computed(() => {
  const email = session.value?.email;
  return email && email !== "anonymous" ? email : null;
});
</script>

<template>
  <section
    class="p-5 rounded-t-base rounded-b-alt bg-content text-title-contrast shadow-primary"
    aria-labelledby="selection-title"
  >
    <h2
      id="selection-title"
      class="mb-5 uppercase font-display text-heading-3xl"
    >
      Selection
    </h2>
    <div role="status">
      <Message v-if="savedMessage" id="order-saved" class="mb-5" valid>
        {{ savedMessage }}
      </Message>
    </div>
    <p v-if="variableCount === 0">
      No variables selected yet. Select them in the catalogue to see them here.
    </p>
    <LoadingContent
      v-else
      id="selected-variables"
      :status="status"
      loadingText="Loading selected variables"
      errorText="The selected variables could not be loaded. Reopen this tab to try again."
      :showSlotOnError="false"
    >
      <p class="mb-5">
        <strong>{{ variableCount }}</strong>
        {{ variableCount === 1 ? "variable" : "variables" }} selected
      </p>
      <SelectedVariables :sections="sections ?? []" />
      <Button
        v-if="user"
        class="mt-7.5"
        label="Submit order"
        @click="showOrderModal = true"
      />
      <Button
        v-else
        class="mt-7.5"
        label="Sign in to submit an order"
        @click="navigateTo('/login')"
      />
    </LoadingContent>
    <OrderModal
      v-if="user && showOrderModal"
      v-model:visible="showOrderModal"
      :user="user"
      @saved="onSaved"
    />
  </section>
</template>
