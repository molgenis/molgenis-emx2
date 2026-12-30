<script setup lang="ts">
import { computed } from "vue";
import { useFetch } from "#app";
import LoadingContent from "../../../tailwind-components/app/components/LoadingContent.vue";
import type { IWho_agg } from "../../interfaces/generated/lifelines";
import {
  toWhoConditions,
  type ParticipantFilters,
} from "../utils/participantFilters";

interface ParticipantCountResponse {
  data: { available: IWho_agg; matching: IWho_agg };
}

const props = defineProps<{
  schema: string;
  filters: ParticipantFilters;
}>();

const conditions = computed(() => toWhoConditions(props.filters));
const body = computed(() => ({
  query: `query participants($participants: [WhoFilter]) {
    available: Who_agg { count }
    matching: Who_agg(filter: { _and: $participants }) { count }
  }`,
  variables: { participants: conditions.value },
}));

const { data, status } = useFetch<ParticipantCountResponse>(
  () => `/${props.schema}/graphql`,
  { key: "participant-count", method: "POST", body }
);

const counts = computed(() => data.value?.data);
const isUpdating = computed(() => status.value === "pending" && !!counts.value);

function format(count: number) {
  return count.toLocaleString("en-GB");
}
</script>

<template>
  <div role="status" :aria-busy="status === 'pending'">
    <LoadingContent
      id="participant-count"
      :status="isUpdating ? 'success' : status"
      loadingText="Counting participants"
      errorText="The participants could not be counted. Reload the page to try again."
      :showSlotOnError="false"
    >
      <p
        v-if="counts"
        class="transition-opacity"
        :class="{ 'opacity-50': isUpdating }"
      >
        <strong class="block font-display text-heading-5xl">
          {{ format(counts.matching.count) }}
        </strong>
        <template v-if="conditions.length > 0">
          of {{ format(counts.available.count) }} available participants
        </template>
        <template v-else>available participants</template>
      </p>
    </LoadingContent>
  </div>
</template>
