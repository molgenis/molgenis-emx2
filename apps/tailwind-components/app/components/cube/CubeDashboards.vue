<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef } from "vue";
import type { IDashboardDraft } from "../../../types/cube";
import Button from "../Button.vue";
import InputListbox from "../input/Listbox.vue";
import InputString from "../input/String.vue";
import InputLabel from "../input/Label.vue";
import Message from "../Message.vue";

interface ICubeDashboardsProps {
  names: string[];
  scopes: Record<string, string>;
  opened: string | null;
  role: string | null;
  changed: boolean;
  canManage: boolean;
  roles: string[];
  losing: number;
  message: string | null;
  open: (name: string) => void;
  save: () => Promise<void>;
  saveAs: (draft: IDashboardDraft) => Promise<string | null>;
  rename: (draft: IDashboardDraft) => Promise<string | null>;
  remove: () => Promise<void>;
}

type Form = IDashboardDraft & {
  mode: "saveAs" | "rename";
  error: string | null;
};

const EVERYONE = { value: "", label: "Everyone" };

const props = defineProps<ICubeDashboardsProps>();

const field = useTemplateRef<HTMLElement>("field");
const replaceButton = useTemplateRef<{ $el: HTMLElement }>("replaceButton");
const deleteButton = useTemplateRef<{ $el: HTMLElement }>("deleteButton");
const nameField = useTemplateRef<HTMLElement>("nameField");
const saveAsButton = useTemplateRef<{ $el: HTMLElement }>("saveAsButton");

const busy = ref(false);
const form = ref<Form | null>(null);
const pendingOpen = ref<string | null>(null);
const confirmingDelete = ref(false);

const options = computed(() =>
  props.names.map((name) => ({
    value: name,
    label:
      props.changed && name === props.opened
        ? `${name} (changed)`
        : props.scopes[name]
        ? `${name} (${props.scopes[name]})`
        : name,
  }))
);
const selected = computed(
  () => options.value.find((option) => option.value === props.opened) ?? null
);
const roleOptions = computed(() => [
  EVERYONE,
  ...props.roles.map((role) => ({ value: role, label: role })),
]);
const roleSelected = computed(
  () =>
    roleOptions.value.find(
      (option) => option.value === (form.value?.role ?? "")
    ) ?? EVERYONE
);
const replaceMessage = computed(
  () =>
    `Opening ${pendingOpen.value} replaces ${props.losing} ${
      props.losing === 1 ? "panel" : "panels"
    } on this page.`
);

async function focusSelect() {
  await nextTick();
  const target =
    props.names.length > 0
      ? field.value?.querySelector<HTMLElement>("#cube-page-dashboard")
      : saveAsButton.value?.$el;
  target?.focus();
}

async function pick(option: { value: string | number } | null | undefined) {
  const name = option?.value;
  if (typeof name !== "string" || name === props.opened) return;
  if (props.losing === 0) {
    props.open(name);
    return;
  }
  pendingOpen.value = name;
  await nextTick();
  replaceButton.value?.$el.focus();
}

function confirmOpen() {
  if (pendingOpen.value !== null) props.open(pendingOpen.value);
  pendingOpen.value = null;
  focusSelect();
}

function keepPanels() {
  pendingOpen.value = null;
  focusSelect();
}

async function openForm(mode: Form["mode"]) {
  confirmingDelete.value = false;
  form.value =
    mode === "rename"
      ? { mode, name: props.opened ?? "", role: props.role, error: null }
      : { mode, name: "", role: null, error: null };
  await nextTick();
  nameField.value?.querySelector<HTMLElement>("input")?.focus();
}

async function whileBusy<T>(write: () => Promise<T>): Promise<T | undefined> {
  busy.value = true;
  try {
    return await write();
  } finally {
    busy.value = false;
  }
}

async function onSave() {
  if (props.opened === null) return openForm("saveAs");
  await whileBusy(props.save);
  focusSelect();
}

async function submit() {
  const current = form.value;
  if (!current) return;
  const { mode, name, role } = current;
  if (busy.value) return;
  const refusal = await whileBusy(() => props[mode]({ name, role }));
  if (refusal) {
    current.error = refusal;
    await nextTick();
    nameField.value?.querySelector<HTMLElement>("input")?.focus();
    return;
  }
  form.value = null;
  focusSelect();
}

function cancel() {
  form.value = null;
  focusSelect();
}

async function askDelete() {
  form.value = null;
  confirmingDelete.value = true;
  await nextTick();
  deleteButton.value?.$el.focus();
}

async function confirmDelete() {
  if (busy.value) return;
  await whileBusy(props.remove);
  confirmingDelete.value = false;
  focusSelect();
}

function keepDashboard() {
  confirmingDelete.value = false;
  focusSelect();
}

function pickRole(option: { value: string | number } | null | undefined) {
  if (form.value) form.value.role = option?.value ? String(option.value) : null;
}
</script>

<template>
  <div class="flex flex-wrap items-end gap-4">
    <div ref="field" class="min-w-64">
      <label
        for="cube-page-dashboard"
        class="block font-bold mb-2 text-record-value"
        >Dashboard</label
      >
      <InputListbox
        id="cube-page-dashboard"
        :options="options"
        :modelValue="selected"
        :disabled="names.length === 0"
        :placeholder="
          names.length === 0 ? 'No saved dashboards' : 'Pick a saved dashboard'
        "
        @update:modelValue="pick"
      />
    </div>
    <template v-if="canManage">
      <Button
        type="secondary"
        size="small"
        label="Save"
        :disabled="busy"
        @click="onSave"
      />
      <Button
        ref="saveAsButton"
        type="secondary"
        size="small"
        label="Save as"
        :disabled="busy"
        @click="openForm('saveAs')"
      />
      <Button
        type="secondary"
        size="small"
        label="Rename"
        :disabled="opened === null || busy"
        @click="openForm('rename')"
      />
      <Button
        type="secondary"
        size="small"
        label="Delete"
        :disabled="opened === null || busy"
        @click="askDelete"
      />
    </template>

    <div
      v-if="pendingOpen !== null"
      id="cube-dashboard-replace"
      role="group"
      aria-labelledby="cube-dashboard-replace-question"
      class="basis-full flex flex-wrap items-center gap-4"
    >
      <Message id="cube-dashboard-replace-message" class="mr-auto">
        <span id="cube-dashboard-replace-question">{{ replaceMessage }}</span>
      </Message>
      <Button
        ref="replaceButton"
        type="secondary"
        size="small"
        label="Open dashboard"
        @click="confirmOpen"
      />
      <Button
        type="text"
        size="small"
        label="Keep my panels"
        @click="keepPanels"
      />
    </div>

    <div
      v-if="confirmingDelete"
      id="cube-dashboard-delete"
      role="group"
      aria-labelledby="cube-dashboard-delete-question"
      class="basis-full flex flex-wrap items-center gap-4"
    >
      <Message id="cube-dashboard-delete-message" class="mr-auto">
        <span id="cube-dashboard-delete-question"
          >Delete the dashboard {{ opened }}? Nobody can open it afterwards. The
          panels on this page stay.</span
        >
      </Message>
      <Button
        ref="deleteButton"
        type="secondary"
        size="small"
        label="Delete dashboard"
        :disabled="busy"
        @click="confirmDelete"
      />
      <Button
        type="text"
        size="small"
        label="Keep dashboard"
        @click="keepDashboard"
      />
    </div>

    <div
      v-if="form"
      id="cube-dashboard-form"
      role="group"
      aria-labelledby="cube-dashboard-form-title"
      class="basis-full flex flex-wrap items-start gap-4"
      @keydown.esc="cancel"
    >
      <span id="cube-dashboard-form-title" class="sr-only">{{
        form.mode === "rename" ? "Rename dashboard" : "Save dashboard as"
      }}</span>
      <div ref="nameField" class="min-w-64">
        <InputLabel
          for="cube-dashboard-name"
          class="block font-bold mb-2 text-record-value"
          :invalid="form.error !== null"
          >Name</InputLabel
        >
        <InputString
          id="cube-dashboard-name"
          v-model="form.name"
          :invalid="form.error !== null"
          :aria-invalid="form.error !== null ? 'true' : undefined"
          :describedBy="
            form.error !== null ? 'cube-dashboard-name-error' : undefined
          "
          @keydown.enter="submit"
        />
        <p
          v-if="form.error !== null"
          id="cube-dashboard-name-error"
          class="mt-1 text-invalid"
        >
          {{ form.error }}
        </p>
      </div>
      <div class="min-w-64">
        <label
          for="cube-dashboard-role"
          class="block font-bold mb-2 text-record-value"
          >Visible to</label
        >
        <InputListbox
          id="cube-dashboard-role"
          :options="roleOptions"
          :modelValue="roleSelected"
          @update:modelValue="pickRole"
        />
      </div>
      <div class="flex gap-4 self-end">
        <Button
          type="primary"
          size="small"
          label="Save"
          :disabled="busy"
          @click="submit"
        />
        <Button type="text" size="small" label="Cancel" @click="cancel" />
      </div>
    </div>

    <div class="basis-full empty:hidden" role="status" aria-live="polite">
      <Message v-if="message" id="cube-dashboard-message" invalid>{{
        message
      }}</Message>
    </div>
  </div>
</template>
