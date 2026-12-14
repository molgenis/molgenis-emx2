<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef, watch } from "vue";
import type { columnValue } from "../../../../metadata-utils/src/types";
import type { ICubeDimension } from "../../../types/cube";
import type { IDimensionNode } from "../../utils/cube/dimensionNodes";
import Button from "../Button.vue";
import InputRadioGroup from "../input/RadioGroup.vue";
import InputSelect from "../input/Select.vue";
import Message from "../Message.vue";
import Modal from "../Modal.vue";
import { tableLabel } from "../../utils/cube/pivot";
import DimensionPicker from "./DimensionPicker.vue";

type Kind = "chart" | "pivot";

interface IAddPanelDialog {
  rootTables: string[];
  nodes: IDimensionNode[] | null;
  error?: string;
  change?: { kind: Kind; rootTableId: string };
}

const props = defineProps<IAddPanelDialog>();

const visible = defineModel<boolean>("visible", { default: false });

const emit = defineEmits<{
  pickRoot: [rootTableId: string];
  expand: [rootTableId: string, path: string[]];
  submit: [kind: Kind, dimensions: ICubeDimension[]];
}>();

const chosenKind = ref<string | undefined>(props.change?.kind);
const root = ref<string>(props.change?.rootTableId ?? "");
const picks = ref<string[][]>([]);
const addButton = useTemplateRef<{ $el: HTMLElement }>("addButton");

const kind = computed<Kind | undefined>(() =>
  chosenKind.value === "chart" || chosenKind.value === "pivot"
    ? chosenKind.value
    : undefined
);

const kinds = [
  { value: "chart", label: "Chart" },
  { value: "pivot", label: "Pivot table" },
];

const maxPicks = computed(() => (kind.value === "pivot" ? 2 : 1));
const prompt = computed(() => {
  if (kind.value === "chart") return "Pick a dimension.";
  return picks.value.length === 0
    ? "Pick the row dimension."
    : "Pick a column dimension, or add the panel with rows only.";
});

watch(
  visible,
  (open) => {
    if (!open) return;
    chosenKind.value = props.change?.kind;
    root.value = props.change?.rootTableId ?? "";
    picks.value = [];
    if (root.value) emit("pickRoot", root.value);
  },
  { immediate: true }
);

watch(root, (next) => {
  picks.value = [];
  if (next && !props.change) emit("pickRoot", next);
});

watch(chosenKind, () => {
  picks.value = [];
});

function labelOf(path: string[]): string {
  let nodes = props.nodes;
  return path
    .map((id) => {
      const node = nodes?.find((entry) => entry.id === id);
      nodes = node?.kind === "navigation" ? node.children : null;
      return node?.label ?? id;
    })
    .join(" > ");
}

function setRoot(value: columnValue) {
  root.value = typeof value === "string" ? value : "";
}

async function pick(path: string[]) {
  picks.value = [...picks.value, path];
  if (picks.value.length < maxPicks.value) return;
  await nextTick();
  addButton.value?.$el.focus();
}

function clearFrom(index: number) {
  picks.value = picks.value.slice(0, index);
}

function submit() {
  if (!kind.value || !root.value || picks.value.length === 0) return;
  const rootTableId = root.value;
  emit(
    "submit",
    kind.value,
    picks.value.map((path) => ({ rootTableId, path }))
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

      <div v-if="kind && !change">
        <label for="cube-panel-root" class="block font-bold mb-2"
          >Root table</label
        >
        <InputSelect
          id="cube-panel-root"
          :options="rootTables"
          :modelValue="root"
          @update:modelValue="setRoot"
        />
      </div>

      <section v-if="kind && root" aria-label="Dimensions">
        <h3 class="font-bold mb-2">
          {{ kind === "chart" ? "Dimension" : "Dimensions" }}
        </h3>
        <ul v-if="picks.length" class="list-none m-0 p-0 mb-2">
          <li
            v-for="(path, index) in picks"
            :key="path.join('/')"
            class="flex items-center gap-2"
          >
            <span v-if="kind === 'pivot'">{{
              index ? "Columns" : "Rows"
            }}</span>
            <span class="font-bold">{{ labelOf(path) }}</span>
            <Button
              type="text"
              size="small"
              label="Change"
              @click="clearFrom(index)"
            />
          </li>
        </ul>

        <template v-if="picks.length < maxPicks">
          <p class="mb-2">{{ prompt }}</p>
          <div v-if="error" role="alert">
            <Message id="cube-panel-root-error" invalid>{{ error }}</Message>
            <Button
              type="text"
              size="small"
              label="Try again"
              @click="emit('pickRoot', root)"
            />
          </div>
          <DimensionPicker
            v-else-if="nodes"
            :key="root"
            :nodes="nodes"
            :rootLabel="tableLabel(root)"
            @select="pick"
            @expand="emit('expand', root, $event)"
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
