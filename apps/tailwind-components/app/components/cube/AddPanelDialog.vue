<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef, watch } from "vue";
import type { ICubeDimension, ICubePanel } from "../../../types/cube";
import { countTargets } from "../../utils/cube/count";
import {
  matchingPaths,
  type IDimensionPath,
} from "../../utils/cube/dimensionNodes";
import Button from "../Button.vue";
import InputRadioGroup from "../input/RadioGroup.vue";
import InputListbox from "../input/Listbox.vue";
import Message from "../Message.vue";
import Modal from "../Modal.vue";
import TextNoResultsMessage from "../text/NoResultsMessage.vue";

type Kind = ICubePanel["kind"];

interface IAddPanelDialog {
  paths: IDimensionPath[] | null;
  rootLabel?: string;
  error?: string;
  change?: { kind: Kind };
}

const props = defineProps<IAddPanelDialog>();

const visible = defineModel<boolean>("visible", { default: false });

const emit = defineEmits<{
  retry: [];
  submit: [kind: Kind, dimensions: ICubeDimension[]];
}>();

const chosenKind = ref<string | undefined>(props.change?.kind);
const picks = ref<IDimensionPath[]>([]);
const searchTerm = ref("");
const addButton = useTemplateRef<{ $el: HTMLElement }>("addButton");

const KIND_LABELS: Record<Kind, string> = {
  chart: "Chart",
  pivot: "Pivot table",
  count: "Count tile",
};

const isKind = (value: unknown): value is Kind =>
  typeof value === "string" && Object.hasOwn(KIND_LABELS, value);

const kind = computed<Kind | undefined>(() =>
  isKind(chosenKind.value) ? chosenKind.value : undefined
);

const kinds = Object.entries(KIND_LABELS).map(([value, label]) => ({
  value,
  label,
}));

const maxPicks = computed(() => (kind.value === "pivot" ? 2 : 1));
const prompt = computed(() => {
  if (kind.value === "chart") return "Pick a dimension.";
  if (kind.value === "count") return "Pick the table to count.";
  return picks.value.length === 0
    ? "Pick the row dimension."
    : "Pick a column dimension, or add the panel with rows only.";
});

watch(
  visible,
  (open) => {
    if (!open) return;
    chosenKind.value = props.change?.kind;
    picks.value = [];
  },
  { immediate: true }
);

watch(chosenKind, () => {
  picks.value = [];
});

const shown = computed(() =>
  matchingPaths(
    kind.value === "count"
      ? countTargets(props.paths ?? [], props.rootLabel ?? "Root table")
      : props.paths ?? [],
    searchTerm.value
  )
);

async function pick(option: IDimensionPath | null | undefined) {
  if (!option) return;
  picks.value = [...picks.value, option];
  if (picks.value.length < maxPicks.value) return;
  await nextTick();
  addButton.value?.$el.focus();
}

function clearFrom(index: number) {
  picks.value = picks.value.slice(0, index);
}

function submit() {
  if (!kind.value || picks.value.length === 0) return;
  emit(
    "submit",
    kind.value,
    picks.value.map(({ path }) => ({ path }))
  );
  visible.value = false;
}
</script>

<template>
  <Modal
    v-model:visible="visible"
    :title="change ? 'Change dimension' : 'Add panel'"
    size="large"
  >
    <div class="p-8 flex flex-col gap-6 text-record-value">
      <fieldset v-if="!change">
        <legend class="font-bold mb-2">Panel type</legend>
        <InputRadioGroup
          id="cube-panel-kind"
          :options="kinds"
          v-model="chosenKind"
        />
      </fieldset>

      <section
        v-if="kind"
        :aria-label="kind === 'count' ? 'Table' : 'Dimensions'"
      >
        <h3 class="font-bold mb-2">
          {{
            kind === "chart"
              ? "Dimension"
              : kind === "count"
              ? "Table"
              : "Dimensions"
          }}
        </h3>
        <ul v-if="picks.length" class="list-none m-0 p-0 mb-2">
          <li
            v-for="(picked, index) in picks"
            :key="picked.value"
            class="flex items-center gap-2"
          >
            <span v-if="kind === 'pivot'">{{
              index ? "Columns" : "Rows"
            }}</span>
            <span class="font-bold">{{ picked.label }}</span>
            <Button
              type="text"
              size="small"
              label="Change"
              @click="clearFrom(index)"
            />
          </li>
        </ul>

        <template v-if="picks.length < maxPicks">
          <label for="cube-panel-dimension" class="block mb-2">{{
            prompt
          }}</label>
          <div v-if="error" role="alert">
            <Message id="cube-panel-root-error" invalid>{{ error }}</Message>
            <Button
              type="text"
              size="small"
              label="Try again"
              @click="emit('retry')"
            />
          </div>
          <TextNoResultsMessage
            v-else-if="paths && paths.length === 0 && kind !== 'count'"
            label="No dimensions to pick here. You may not be allowed to see counts for this table."
          />
          <InputListbox
            v-else-if="paths"
            id="cube-panel-dimension"
            v-model:search="searchTerm"
            :placeholder="
              kind === 'count' ? 'Pick a table' : 'Pick a dimension'
            "
            enableSearch
            :options="shown"
            :modelValue="null"
            @update:modelValue="pick"
          />
          <p v-else role="status">Loading</p>
        </template>
      </section>
    </div>

    <template #footer>
      <div class="py-4 flex justify-end gap-4">
        <Button type="secondary" label="Cancel" @click="visible = false" />
        <Button
          ref="addButton"
          :label="change ? 'Change' : 'Add panel'"
          :disabled="picks.length === 0"
          @click="submit"
        />
      </div>
    </template>
  </Modal>
</template>
