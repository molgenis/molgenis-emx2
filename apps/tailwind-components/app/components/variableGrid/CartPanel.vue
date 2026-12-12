<script setup lang="ts">
import { computed, useId } from "vue";
import type {
  ICell,
  IGridVariable,
  ITopic,
  IVariableRef,
} from "../../../types/variableGrid";
import { refOf, variableKey } from "../../utils/variableGrid/cellKey";
import { groupCart } from "../../utils/variableGrid/groupCart";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";
import SideModal from "../SideModal.vue";

const props = defineProps<{
  show: boolean;
  selection: ReadonlySet<string>;
  variables: IGridVariable[];
  topics: ITopic[];
  collectionEvents: string[];
}>();

const emit = defineEmits<{
  close: [];
  clear: [];
  remove: [cells: ICell[]];
}>();

const headingId = useId();

const groups = computed(() =>
  groupCart(
    props.selection,
    props.variables,
    props.topics,
    props.collectionEvents
  )
);

const labels = computed(
  () => new Map(props.variables.map((v) => [variableKey(refOf(v)), v.label]))
);

function removeVariable(variable: IVariableRef, events: string[]) {
  emit(
    "remove",
    events.map((collectionEvent) => ({ variable, collectionEvent }))
  );
}
</script>

<template>
  <SideModal
    :show="show"
    slideInRight
    :fullScreen="false"
    :includeFooter="false"
    type="light"
    @close="emit('close')"
  >
    <div
      role="dialog"
      :aria-labelledby="headingId"
      class="min-h-[calc(100vh-4rem)] bg-modal p-8 text-title-contrast"
    >
      <h2
        :id="headingId"
        class="flex items-center gap-3 pr-12 font-display text-heading-3xl"
      >
        Cart
        <span
          class="inline-flex min-w-6 items-center justify-center rounded-full bg-button-primary px-2 text-body-xs font-bold text-button-primary"
        >
          {{ selection.size }}<span class="sr-only"> cells selected</span>
        </span>
      </h2>

      <p v-if="groups.length === 0" class="mt-6">
        Nothing selected yet. Tick cells in the grid to add them here.
      </p>

      <template v-else>
        <div class="mt-4 flex items-center justify-between">
          <Button type="text" label="Clear" @click="emit('clear')" />
        </div>

        <div
          v-for="group in groups"
          :key="group.topic ?? ''"
          class="mt-6"
          role="group"
          :aria-label="group.topic ?? 'No topic'"
        >
          <h3 class="font-display text-heading-xl text-record-heading">
            {{ group.topic ?? "No topic" }}
          </h3>
          <ul>
            <li
              v-for="entry in group.variables"
              :key="variableKey(entry.variable)"
              class="mt-3 border-b border-filter-divider pb-3"
            >
              <div class="flex items-start justify-between gap-2">
                <div class="min-w-0">
                  <span class="break-words font-bold">{{
                    entry.variable.name
                  }}</span>
                  <span
                    v-if="labels.get(variableKey(entry.variable))"
                    class="block text-body-sm"
                  >
                    {{ labels.get(variableKey(entry.variable)) }}
                  </span>
                </div>
                <Button
                  type="text"
                  size="tiny"
                  icon="trash"
                  iconOnly
                  :label="`Remove ${entry.variable.name} from the cart`"
                  @click="
                    removeVariable(entry.variable, entry.collectionEvents)
                  "
                />
              </div>
              <ul class="mt-2 flex flex-wrap gap-2">
                <li v-for="event in entry.collectionEvents" :key="event">
                  <button
                    type="button"
                    class="inline-flex items-center gap-1 rounded-full border border-filter-divider px-3 py-1 text-body-sm hover:bg-hover focus-visible:outline focus-visible:outline-2"
                    @click="
                      emit('remove', [
                        { variable: entry.variable, collectionEvent: event },
                      ])
                    "
                  >
                    {{ event }}
                    <BaseIcon name="cross" :width="14" />
                    <span class="sr-only">
                      remove {{ entry.variable.name }} at this collection event
                    </span>
                  </button>
                </li>
              </ul>
            </li>
          </ul>
        </div>
      </template>

      <div class="mt-8">
        <Button type="primary" label="Request" disabled />
        <p class="mt-2 text-body-sm">Requesting is not available yet.</p>
      </div>
    </div>
  </SideModal>
</template>
