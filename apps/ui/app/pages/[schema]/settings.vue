<script setup lang="ts">
import { showError, useHead, useRoute } from "nuxt/app";
import { computed, nextTick, ref, watch } from "vue";
import YAML from "yaml";
import type { JSONSchema } from "monaco-yaml";
import type { IRow } from "../../../../metadata-utils/src/types";
import BreadCrumbs from "../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import CodeEditor from "../../../../tailwind-components/app/components/editor/CodeEditor.vue";
import PartsRecord from "../../../../tailwind-components/app/components/form/PartsRecord.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import { useSchemaPermissions } from "../../../../tailwind-components/app/composables/useSchemaPermissions";
import { DATA_NOT_FOUND_ERROR } from "../../../../tailwind-components/app/utils/constants";
import { fetchErrorToNuxtError } from "../../../../tailwind-components/app/utils/fetchErrorToNuxtError";
import type { Crumb } from "../../../../tailwind-components/types/types";
import {
  translateSettings,
  type SettingsDefinition,
} from "../../util/settingsDocument";

type Tab = "form" | "yaml" | "own";

interface SettingsError {
  path?: string;
  line?: number;
  message: string;
}

const route = useRoute();
const schema = String(route.params.schema);
const api = `/${schema}/api/settings`;

useHead({ title: `Settings - ${schema} - Molgenis` });

const crumbs: Crumb[] = [
  { label: schema, url: `/${schema}` },
  { label: "settings", url: "" },
];

const { canManage, error: permissionsError } = await useSchemaPermissions(
  schema
);

function showLoadError(error: unknown) {
  console.error("Error loading settings", error);
  showError(
    fetchErrorToNuxtError(
      error,
      `Could not load the settings of schema "${schema}". ${DATA_NOT_FOUND_ERROR}`
    )
  );
}

// the permissions reload when the visitor signs out while the page is open
watch(permissionsError, (error) => {
  if (error) showLoadError(error.cause ?? error);
});

const tabs = computed<{ id: Tab; label: string }[]>(() => [
  { id: "form", label: "Form" },
  { id: "yaml", label: "YAML" },
  ...(canManage.value ? [{ id: "own" as const, label: "Own settings" }] : []),
]);
const tab = ref<Tab>("form");

const definition = ref<SettingsDefinition>();
const jsonSchema = ref<JSONSchema>();
const values = ref<IRow>({});
const formVersion = ref(0);
const yamlText = ref("");
const customText = ref("");
const errors = ref<SettingsError[]>([]);
const failure = ref<string | null>(null);
const saved = ref(false);
const saving = ref(false);
let synced = { form: "", yaml: "" };

const get = <T>(path: string) => $fetch<T>(`${api}${path}`, { baseURL: "/" });
const asText = (text: string) => text;
const getText = (path: string) =>
  $fetch<string>(`${api}${path}`, { baseURL: "/", parseResponse: asText });

async function loadDefinition() {
  const [newDefinition, newSchema] = await Promise.all([
    get<SettingsDefinition>("/definition"),
    get<JSONSchema>("/jsonschema"),
  ]);
  definition.value = newDefinition;
  jsonSchema.value = newSchema;
  formVersion.value++;
}

function setValues(document: IRow) {
  values.value = { ...document, custom: document.custom ?? {} };
  formVersion.value++;
}

const formState = () =>
  definition.value
    ? JSON.stringify(
        translateSettings(values.value, definition.value, "id", "id")
      )
    : "";

function toYaml() {
  const named = translateSettings(
    values.value,
    definition.value!,
    "id",
    "name"
  );
  return Object.keys(named).length ? YAML.stringify(named) : "";
}

function fromYaml(text: string) {
  return translateSettings(
    YAML.parse(text) ?? {},
    definition.value!,
    "name",
    "id"
  );
}

const markSynced = () => (synced = { form: formState(), yaml: yamlText.value });

try {
  await loadDefinition();
  const [document, text] = await Promise.all([
    get<IRow>("/json"),
    getText("/yaml"),
  ]);
  setValues(document);
  yamlText.value = text;
  markSynced();
  if (canManage.value) {
    customText.value = await getText("/definition/custom");
  }
} catch (error) {
  showLoadError(error);
}

function openTab(next: Tab) {
  failure.value = null;
  if (next === "yaml" && formState() !== synced.form) {
    yamlText.value = toYaml();
    markSynced();
  }
  if (next === "form" && yamlText.value !== synced.yaml) {
    try {
      setValues(fromYaml(yamlText.value));
      markSynced();
    } catch (error) {
      failure.value = `The form cannot show this YAML. ${
        (error as Error).message
      }`;
      return;
    }
  }
  if (next !== tab.value) {
    errors.value = [];
    saved.value = false;
    tab.value = next;
  }
}

function step(direction: number) {
  const index = tabs.value.findIndex(({ id }) => id === tab.value);
  const next =
    tabs.value[(index + direction + tabs.value.length) % tabs.value.length]!;
  openTab(next.id);
  document.getElementById(`settings-tab-${tab.value}`)?.focus();
}

// paths and line numbers of a refused save are stale once the document changes
watch([formState, yamlText, customText], () => {
  errors.value = [];
  failure.value = null;
  saved.value = false;
});

const fieldErrors = computed(() =>
  Object.fromEntries(
    errors.value.map(({ path, message }) => [path ?? "", message])
  )
);
const markers = computed(() =>
  errors.value.flatMap(({ line, message }) => (line ? [{ line, message }] : []))
);

function showRefusal(error: any) {
  console.error("Error saving settings", error);
  let data = error?.data;
  if (typeof data === "string") {
    try {
      data = JSON.parse(data);
    } catch (parseError) {
      console.error("The error answer is not JSON", parseError);
    }
  }
  if (Array.isArray(data?.errors)) {
    errors.value = data.errors;
    failure.value = "The settings are not saved.";
  } else {
    failure.value = "The settings are not saved. Try again.";
  }
}

async function put(path: string, body: string, contentType: string) {
  return $fetch<string>(`${api}${path}`, {
    baseURL: "/",
    method: "PUT",
    body,
    headers: { "Content-Type": contentType },
    parseResponse: asText,
  });
}

async function save() {
  errors.value = [];
  failure.value = null;
  saved.value = false;
  saving.value = true;
  try {
    if (tab.value === "form") {
      const answer = await put("/json", formState(), "application/json");
      setValues(JSON.parse(answer));
      yamlText.value = toYaml();
    } else if (tab.value === "yaml") {
      yamlText.value = await put("/yaml", yamlText.value, "text/yaml");
      setValues(fromYaml(yamlText.value));
    } else {
      await put("/definition/custom", customText.value, "text/yaml");
      await loadDefinition();
    }
    if (tab.value !== "own") markSynced();
    // the watch above clears the message when the saved values are put back in the form
    await nextTick();
    saved.value = true;
  } catch (error) {
    showRefusal(error);
  } finally {
    saving.value = false;
  }
}

const rootTable = computed(() =>
  definition.value?.tables.find(({ id }) => id === definition.value?.root)
);
const customTable = computed(() =>
  definition.value?.tables.find(({ id }) => id === definition.value?.custom)
);
</script>

<template>
  <Container>
    <PageHeader :title="`Settings of ${schema}`" align="left">
      <template #prefix>
        <BreadCrumbs align="left" :crumbs="crumbs" />
      </template>
    </PageHeader>
    <ContentBlock class="mt-1">
      <div role="tablist" aria-label="Settings" class="flex gap-2 pb-6">
        <Button
          v-for="{ id, label } in tabs"
          :id="`settings-tab-${id}`"
          :key="id"
          role="tab"
          size="small"
          :type="tab === id ? 'primary' : 'outline'"
          :aria-selected="tab === id"
          :aria-controls="`settings-panel-${id}`"
          :tabindex="tab === id ? 0 : -1"
          :label="label"
          @click="openTab(id)"
          @keydown.left.prevent="step(-1)"
          @keydown.right.prevent="step(1)"
        />
      </div>

      <div id="settings-failure" role="alert">
        <Message v-if="failure" id="settings-failure-message" invalid>
          <div>
            {{ failure }}
            <ul v-if="errors.length">
              <li
                v-for="error in errors"
                :key="`${error.path}-${error.message}`"
              >
                <span v-if="error.line && tab !== 'form'"
                  >Line {{ error.line }},
                </span>
                <span v-if="error.path">{{ error.path }}: </span>
                {{ error.message }}
              </li>
            </ul>
          </div>
        </Message>
      </div>
      <div id="settings-saved" role="status">
        <Message v-if="saved" id="settings-saved-message" valid>
          Saved. Reload the page to see changes in the header.
        </Message>
      </div>

      <div
        v-show="tab === 'form'"
        id="settings-panel-form"
        role="tabpanel"
        aria-labelledby="settings-tab-form"
      >
        <template v-if="definition && rootTable">
          <PartsRecord
            :key="`settings-${formVersion}`"
            :table="rootTable"
            :tables="definition.tables"
            :values="values"
            :errors="fieldErrors"
            :disabled="!canManage"
          />
          <template v-if="customTable?.columns.length">
            <h3
              class="font-display text-heading-4xl text-form-header pt-6 pb-4"
            >
              Own settings
            </h3>
            <PartsRecord
              :key="`custom-${formVersion}`"
              :table="customTable"
              :tables="definition.tables"
              :values="(values.custom as IRow)"
              path="custom"
              :errors="fieldErrors"
              :disabled="!canManage"
            />
          </template>
        </template>
      </div>
      <div
        v-show="tab === 'yaml'"
        id="settings-panel-yaml"
        role="tabpanel"
        aria-labelledby="settings-tab-yaml"
      >
        <CodeEditor
          v-model="yamlText"
          lang="yaml"
          :schema="jsonSchema"
          :markers="tab === 'yaml' ? markers : []"
          height="600px"
        />
      </div>
      <div
        v-if="canManage"
        v-show="tab === 'own'"
        id="settings-panel-own"
        role="tabpanel"
        aria-labelledby="settings-tab-own"
      >
        <CodeEditor
          v-model="customText"
          lang="yaml"
          :markers="tab === 'own' ? markers : []"
          height="400px"
        />
      </div>

      <Button
        v-if="canManage && definition"
        class="mt-6"
        label="Save"
        :disabled="saving"
        @mousedown.prevent
        @click="save"
      />
    </ContentBlock>
  </Container>
</template>
