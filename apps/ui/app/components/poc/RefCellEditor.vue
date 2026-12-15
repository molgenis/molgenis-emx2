<script setup lang="ts">
import {
  computed,
  nextTick,
  onMounted,
  onBeforeUnmount,
  ref,
  watch,
} from "vue";
import type { ISheetColumn } from "../../util/poc/sheetColumns";
import {
  joinRefs,
  splitRefs,
  type IRefOption,
  type RefLookup,
} from "../../util/poc/sheetRefs";

interface IRefGridColumn {
  sheetColumn: ISheetColumn;
  lookup: RefLookup;
  usedValues: () => string[];
}

const props = defineProps<{
  column: { column: IRefGridColumn };
  model: Record<string, string>;
  prop: string;
  val?: string;
  save: (value?: string, preventFocus?: boolean) => void;
  close: (focusNext?: boolean) => void;
}>();

const gridColumn = props.column.column;
const sheetColumn = gridColumn.sheetColumn;
const target = sheetColumn.refTarget!;
const isMulti = sheetColumn.kind === "refs";
const currentText = props.model[props.prop] ?? "";

const chips = ref<string[]>(isMulti ? splitRefs(currentText) : []);
const terms = ref<string>(props.val ?? (isMulti ? "" : currentText));
const options = ref<IRefOption[]>([]);
const total = ref<number>(0);
const isSmall = ref<boolean>(true);
const loading = ref<boolean>(false);
const active = ref<number>(0);
const input = ref<HTMLInputElement | null>(null);
const position = ref<{ left: number; top: number; width: number }>({
  left: 0,
  top: 0,
  width: 300,
});
let request = 0;
let timer: ReturnType<typeof setTimeout> | undefined;

const used = computed<IRefOption[]>(() => {
  const lower = terms.value.trim().toLowerCase();
  const shown = new Set(options.value.map((option) => option.key));
  return gridColumn
    .usedValues()
    .filter((key) => !shown.has(key) && !chips.value.includes(key))
    .filter((key) => !lower || key.toLowerCase().includes(lower))
    .slice(0, 5)
    .map((key) => ({ key, label: key, detail: "used in this column" }));
});

const list = computed<IRefOption[]>(() => [
  ...used.value,
  ...options.value.filter((option) => !chips.value.includes(option.key)),
]);

const footer = computed<string>(() => {
  if (loading.value) return "Searching…";
  if (isSmall.value) return `${total.value} options`;
  if (!terms.value.trim())
    return `Type to search in ${total.value.toLocaleString()} options`;
  if (total.value === 0) return "No matches. Enter keeps what you typed.";
  return total.value > options.value.length
    ? `Showing ${
        options.value.length
      } of ${total.value.toLocaleString()}, type more to narrow down`
    : `${total.value} matches`;
});

async function search() {
  const current = ++request;
  loading.value = true;
  const result = await gridColumn.lookup.search(target, terms.value);
  if (current !== request) return;
  options.value = result.options;
  total.value = result.total;
  isSmall.value = result.isSmall;
  active.value = 0;
  loading.value = false;
}

watch(terms, () => {
  clearTimeout(timer);
  timer = setTimeout(search, isSmall.value ? 0 : 200);
});

function place() {
  const cell = input.value?.closest("revogr-edit") ?? input.value;
  const rect = cell?.getBoundingClientRect();
  if (!rect) return;
  const width = Math.max(rect.width, 320);
  position.value = {
    left: Math.max(8, Math.min(rect.left, window.innerWidth - width - 8)),
    top: rect.bottom,
    width,
  };
}

function choose(option: IRefOption | undefined) {
  if (isMulti) {
    if (option && !chips.value.includes(option.key))
      chips.value.push(option.key);
    terms.value = "";
    input.value?.focus();
    return;
  }
  props.save(option ? option.key : terms.value.trim());
}

function finish() {
  if (isMulti) {
    if (terms.value.trim()) chips.value.push(terms.value.trim());
    props.save(joinRefs(chips.value));
  } else {
    choose(list.value[active.value]);
  }
}

function onKeydown(event: KeyboardEvent) {
  event.stopPropagation();
  if (event.key === "ArrowDown") {
    active.value = Math.min(active.value + 1, list.value.length - 1);
    event.preventDefault();
  } else if (event.key === "ArrowUp") {
    active.value = Math.max(active.value - 1, 0);
    event.preventDefault();
  } else if (event.key === "Escape") {
    props.close();
  } else if (event.key === "Tab") {
    event.preventDefault();
    if (isMulti) finish();
    else choose(list.value[active.value]);
  } else if (event.key === "Enter") {
    event.preventDefault();
    if (isMulti && (event.metaKey || event.ctrlKey || !terms.value.trim()))
      finish();
    else if (isMulti) choose(list.value[active.value]);
    else finish();
  } else if (
    event.key === "Backspace" &&
    isMulti &&
    terms.value === "" &&
    chips.value.length
  ) {
    chips.value.pop();
  }
}

onMounted(async () => {
  place();
  await nextTick();
  input.value?.focus();
  input.value?.setSelectionRange(terms.value.length, terms.value.length);
  window.addEventListener("scroll", place, true);
  await search();
});

onBeforeUnmount(() => {
  clearTimeout(timer);
  window.removeEventListener("scroll", place, true);
});
</script>

<template>
  <div class="poc-ref-editor">
    <span v-for="(chip, index) in chips" :key="chip" class="poc-chip">
      {{ chip }}
      <button
        type="button"
        :aria-label="`Remove ${chip}`"
        @mousedown.prevent="chips.splice(index, 1)"
      >
        ×
      </button>
    </span>
    <input
      ref="input"
      v-model="terms"
      class="poc-ref-input"
      role="combobox"
      aria-autocomplete="list"
      :aria-expanded="true"
      :aria-label="`Search ${target.tableId}`"
      @keydown="onKeydown"
    />
    <Teleport to="body">
      <div
        class="poc-ref-list"
        role="listbox"
        :style="{
          left: `${position.left}px`,
          top: `${position.top}px`,
          width: `${position.width}px`,
        }"
        @mousedown.prevent
      >
        <div
          v-for="(option, index) in list"
          :key="`${
            option.detail === 'used in this column' ? 'used' : 'option'
          }-${option.key}`"
          role="option"
          :aria-selected="index === active"
          class="poc-ref-option"
          :class="{ 'poc-ref-active': index === active }"
          @mouseenter="active = index"
          @click="choose(option)"
        >
          <span>{{ option.label }}</span>
          <small v-if="option.label !== option.key || option.detail">
            {{
              [option.label !== option.key ? option.key : "", option.detail]
                .filter(Boolean)
                .join(" · ")
            }}
          </small>
        </div>
        <div class="poc-ref-footer">
          {{ footer }}
          <template v-if="isMulti">
            · Enter adds, Enter on empty or Tab saves, Esc cancels</template
          >
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style>
.poc-ref-editor {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px;
  height: 100%;
  background: white;
  box-shadow: inset 0 0 0 2px #0070f3;
  padding: 0 2px;
  overflow: hidden;
}
.poc-ref-input {
  flex: 1;
  min-width: 4rem;
  border: none;
  outline: none;
  font: inherit;
  color: black;
}
.poc-chip {
  background: #e6f0ff;
  border-radius: 3px;
  padding: 0 4px;
  white-space: nowrap;
  color: black;
}
.poc-chip button {
  margin-left: 2px;
}
.poc-ref-list {
  position: fixed;
  z-index: 1000;
  max-height: 18rem;
  overflow-y: auto;
  background: white;
  color: black;
  border: 1px solid #bbb;
  border-radius: 4px;
  box-shadow: 0 4px 12px rgb(0 0 0 / 0.15);
  font-size: 13px;
}
.poc-ref-option {
  display: flex;
  flex-direction: column;
  padding: 4px 8px;
  cursor: pointer;
}
.poc-ref-option small {
  color: #666;
}
.poc-ref-active {
  background: #e6f0ff;
}
.poc-ref-footer {
  padding: 4px 8px;
  color: #666;
  border-top: 1px solid #eee;
}
</style>
