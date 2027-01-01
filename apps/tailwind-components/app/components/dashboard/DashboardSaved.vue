<script setup lang="ts">
import { computed, nextTick, ref, useTemplateRef } from "vue";
import type { IDashboardDraft } from "../../../types/dashboard";
import Button from "../Button.vue";
import InputListbox from "../input/Listbox.vue";
import InputString from "../input/String.vue";
import InputLabel from "../input/Label.vue";
import Message from "../Message.vue";
import Modal from "../Modal.vue";

interface IDashboardSavedProps {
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
  opener: "save" | "saveAs" | "rename";
  error: string | null;
};

const EVERYONE = { value: "", label: "Everyone" };

const props = defineProps<IDashboardSavedProps>();

const field = useTemplateRef<HTMLElement>("field");
const saveButton = useTemplateRef<{ $el: HTMLElement }>("saveButton");
const saveAsButton = useTemplateRef<{ $el: HTMLElement }>("saveAsButton");
const renameButton = useTemplateRef<{ $el: HTMLElement }>("renameButton");
const deleteOpener = useTemplateRef<{ $el: HTMLElement }>("deleteOpener");
const replaceButton = useTemplateRef<{ $el: HTMLElement }>("replaceButton");
const deleteButton = useTemplateRef<{ $el: HTMLElement }>("deleteButton");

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
const roleOptions = computed(() => {
  const held = form.value?.role;
  const roles =
    held && !props.roles.includes(held) ? [...props.roles, held] : props.roles;
  return [EVERYONE, ...roles.map((role) => ({ value: role, label: role }))];
});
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

function focusLater(target: () => HTMLElement | null | undefined) {
  nextTick(() => setTimeout(() => target()?.focus()));
}

function focusSelect() {
  focusLater(() =>
    props.names.length > 0
      ? field.value?.querySelector<HTMLElement>("#dashboard-page-dashboard")
      : saveAsButton.value?.$el
  );
}

function pick(option: { value: string | number } | null | undefined) {
  const name = option?.value;
  if (typeof name !== "string" || name === props.opened) return;
  if (props.losing === 0) {
    props.open(name);
    return;
  }
  pendingOpen.value = name;
  focusLater(() => replaceButton.value?.$el);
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

function openForm(mode: Form["mode"], opener: Form["opener"]) {
  confirmingDelete.value = false;
  form.value =
    mode === "rename"
      ? {
          mode,
          opener,
          name: props.opened ?? "",
          role: props.role,
          error: null,
        }
      : { mode, opener, name: "", role: null, error: null };
  focusLater(() => document.getElementById("dashboard-name"));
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
  if (props.opened === null) return openForm("saveAs", "save");
  await whileBusy(props.save);
  focusSelect();
}

async function submit() {
  const current = form.value;
  if (!current || busy.value) return;
  const { mode, name, role } = current;
  const refusal = await whileBusy(() => props[mode]({ name, role }));
  if (refusal) {
    current.error = refusal;
    focusLater(() => document.getElementById("dashboard-name"));
    return;
  }
  form.value = null;
  focusSelect();
}

function cancelForm() {
  const opener = form.value?.opener;
  form.value = null;
  focusLater(() =>
    opener === "rename"
      ? renameButton.value?.$el
      : opener === "save"
      ? saveButton.value?.$el
      : saveAsButton.value?.$el
  );
}

function askDelete() {
  form.value = null;
  confirmingDelete.value = true;
  focusLater(() => deleteButton.value?.$el);
}

async function confirmDelete() {
  if (busy.value) return;
  await whileBusy(props.remove);
  confirmingDelete.value = false;
  focusSelect();
}

function keepDashboard() {
  confirmingDelete.value = false;
  focusLater(() => deleteOpener.value?.$el);
}

function pickRole(option: { value: string | number } | null | undefined) {
  if (form.value) form.value.role = option?.value ? String(option.value) : null;
}

function whenClosed(visible: boolean, close: () => void) {
  if (!visible) close();
}
</script>

<template>
  <div class="flex flex-wrap items-end gap-4">
    <div ref="field" class="flex min-w-64 flex-col gap-2">
      <label
        for="dashboard-page-dashboard"
        class="block font-bold text-record-value"
        >Saved dashboards</label
      >
      <InputListbox
        id="dashboard-page-dashboard"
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
        ref="saveButton"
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
        @click="openForm('saveAs', 'saveAs')"
      />
      <Button
        ref="renameButton"
        type="secondary"
        size="small"
        label="Rename"
        :disabled="opened === null || busy"
        @click="openForm('rename', 'rename')"
      />
      <Button
        ref="deleteOpener"
        type="secondary"
        size="small"
        label="Delete"
        :disabled="opened === null || busy"
        @click="askDelete"
      />
    </template>

    <div class="basis-full empty:hidden" role="status" aria-live="polite">
      <Message v-if="message" id="dashboard-message" invalid>{{
        message
      }}</Message>
    </div>

    <Modal
      v-if="pendingOpen !== null"
      id="dashboard-replace"
      title="Replace the current panels?"
      size="small"
      :visible="true"
      @update:visible="whenClosed($event, keepPanels)"
    >
      <p class="p-8 text-record-value">{{ replaceMessage }}</p>
      <template #footer>
        <div class="py-4 flex justify-end gap-4">
          <Button type="text" label="Keep my panels" @click="keepPanels" />
          <Button
            ref="replaceButton"
            type="primary"
            label="Open dashboard"
            @click="confirmOpen"
          />
        </div>
      </template>
    </Modal>

    <Modal
      v-if="confirmingDelete"
      id="dashboard-delete"
      title="Delete this dashboard?"
      size="small"
      :visible="true"
      @update:visible="whenClosed($event, keepDashboard)"
    >
      <p class="p-8 text-record-value">
        Delete the dashboard {{ opened }}? Nobody can open it afterwards. The
        panels on this page stay.
      </p>
      <template #footer>
        <div class="py-4 flex justify-end gap-4">
          <Button type="text" label="Keep dashboard" @click="keepDashboard" />
          <Button
            ref="deleteButton"
            type="primary"
            label="Delete dashboard"
            :disabled="busy"
            @click="confirmDelete"
          />
        </div>
      </template>
    </Modal>

    <Modal
      v-if="form"
      id="dashboard-form"
      :title="form.mode === 'rename' ? 'Rename dashboard' : 'Save dashboard as'"
      size="medium"
      :visible="true"
      @update:visible="whenClosed($event, cancelForm)"
    >
      <div class="p-8 flex flex-col gap-6 text-record-value">
        <div>
          <InputLabel
            for="dashboard-name"
            class="block font-bold mb-2 text-record-value"
            :invalid="form.error !== null"
            >Name</InputLabel
          >
          <InputString
            id="dashboard-name"
            v-model="form.name"
            :invalid="form.error !== null"
            :aria-invalid="form.error !== null ? 'true' : undefined"
            :describedBy="
              form.error !== null ? 'dashboard-name-error' : undefined
            "
            @keydown.enter="submit"
          />
          <p
            v-if="form.error !== null"
            id="dashboard-name-error"
            class="mt-1 text-invalid"
          >
            {{ form.error }}
          </p>
        </div>
        <div>
          <label
            for="dashboard-role"
            class="block font-bold mb-2 text-record-value"
            >Visible to</label
          >
          <InputListbox
            id="dashboard-role"
            :options="roleOptions"
            :modelValue="roleSelected"
            @update:modelValue="pickRole"
          />
        </div>
      </div>
      <template #footer>
        <div class="py-4 flex justify-end gap-4">
          <Button type="text" label="Cancel" @click="cancelForm" />
          <Button
            type="primary"
            label="Save"
            :disabled="busy"
            @click="submit"
          />
        </div>
      </template>
    </Modal>
  </div>
</template>
