<script setup lang="ts">
import { computed } from "vue";
import type {
  IAppliedFilter,
  ICell,
  IGridVariable,
  ITopic,
  IVariableRef,
} from "../../../types/variableGrid";
import { refOf, variableKey } from "../../utils/variableGrid/rows";
import {
  groupCart,
  selectionSummary,
  summaryLine,
} from "../../utils/variableGrid/selection";
import BaseIcon from "../BaseIcon.vue";
import Button from "../Button.vue";
import DefinitionList from "../DefinitionList.vue";
import DefinitionListDefinition from "../DefinitionListDefinition.vue";
import DefinitionListTerm from "../DefinitionListTerm.vue";
import Modal from "../Modal.vue";

const props = defineProps<{
  selection: ReadonlySet<string>;
  variables: IGridVariable[];
  topics: ITopic[];
  collectionEvents: string[];
  filters?: IAppliedFilter[];
}>();

const visible = defineModel<boolean>("visible", { default: false });

const emit = defineEmits<{
  clear: [];
  remove: [cells: ICell[]];
}>();

const groups = computed(() =>
  groupCart(
    props.selection,
    props.variables,
    props.topics,
    props.collectionEvents
  )
);

const summary = computed(() =>
  selectionSummary(props.selection, props.variables, props.collectionEvents)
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
  <Modal
    v-model:visible="visible"
    type="right"
    title="Cart"
    :subtitle="summaryLine(summary)"
  >
    <div class="p-8 text-title-contrast">
      <p class="sr-only">{{ summaryLine(summary, true) }}</p>
      <section v-if="filters?.length" class="mb-6">
        <h3 class="font-display text-heading-xl text-record-heading">
          Filters
        </h3>
        <DefinitionList>
          <template v-for="filter in filters" :key="filter.label">
            <DefinitionListTerm>{{ filter.label }}</DefinitionListTerm>
            <DefinitionListDefinition>{{
              filter.values.join(", ")
            }}</DefinitionListDefinition>
          </template>
        </DefinitionList>
      </section>
      <p v-if="groups.length === 0">
        Nothing selected yet. Tick cells in the grid to add them here.
      </p>

      <template v-else>
        <Button type="text" label="Clear" @click="emit('clear')" />

        <div v-for="group in groups" :key="group.topic ?? ''" class="mt-6">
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
    </div>

    <template #footer>
      <div class="flex items-center gap-4 py-4">
        <Button type="primary" label="Sign in to request" disabled />
        <p class="text-body-sm text-title-contrast">
          Requesting is not available yet.
        </p>
      </div>
    </template>
  </Modal>
</template>
