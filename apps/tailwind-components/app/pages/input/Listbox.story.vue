<script lang="ts" setup>
import { computed, ref, onBeforeMount, watch } from "vue";
import type { IListboxOption } from "../../../types/listbox";
import InputListbox from "../../components/input/Listbox.vue";
import InputLabel from "../../components/input/Label.vue";
import InputRadioGroup from "../../components/input/RadioGroup.vue";

const modelValue = ref<string>("");
const listboxData = ref<string[]>([]);
const listboxState = ref<string>("");
const searchTerm = ref<string>("");
const enableSearchField = ref<boolean>(false);

const PAGE_SIZE = 20;
const allItems = Array.from({ length: 100 }, (_, i) => `Item ${i + 1}`);
const multipleOptions = ref<string[]>(allItems.slice(0, PAGE_SIZE));
const multipleValue = ref<string[]>([]);

const detailedOptions: IListboxOption[] = [
  {
    value: "design",
    label: "Design",
    secondary: "ontology",
    description: "How the study collects its data, for example as a cohort.",
  },
  { value: "countries", label: "Countries", secondary: "ontology_array" },
  { value: "open", label: "Open", secondary: "bool" },
  { value: "plain", label: "An option with neither" },
];
const detailedValue = ref<IListboxOption | null>(null);
const detailedSearch = ref<string>("");
const teleportValue = ref<IListboxOption | null>(null);
const detailedShown = computed(() =>
  detailedOptions.filter((option) =>
    (option.label ?? "")
      .toLowerCase()
      .includes(detailedSearch.value.toLowerCase())
  )
);

function loadMoreItems() {
  multipleOptions.value = allItems.slice(
    0,
    multipleOptions.value.length + PAGE_SIZE
  );
}

interface Pet {
  name: string;
}

interface PostBody {
  query: string;
  variables?: { filter: Record<string, any> };
}

async function getExampleData() {
  const body: PostBody = {
    query: `query (\$filter: PetFilter){ Pet(filter: $filter) { name } }`,
  };

  if (searchTerm.value) {
    body.variables = {
      filter: {
        name: { like: searchTerm.value },
      },
    };
  }

  const response = await $fetch("/pet store/graphql", {
    method: "POST",
    body: body,
  });

  if (response.data.Pet) {
    listboxData.value = response.data.Pet.map(
      (entry: Pet) => entry.name
    ).sort();
  } else {
    listboxData.value = [];
  }
}

watch(searchTerm, async () => {
  getExampleData();
});

onBeforeMount(() => {
  getExampleData();
});
</script>

<template>
  <h2 class="text-heading-2xl">Listbox component</h2>
  <div
    class="flex flex-row flex-wrap md:flex-nowrap justify-start items-start gap-4"
  >
    <div class="sm:w-[65%]">
      <h3 class="text-heading-lg mb-2"></h3>
      <InputLabel
        id="listbox-input-label"
        for="listbox-input"
        class="block mb-3 pl-0"
        :disabled="listboxState === 'disabled'"
        :has-error="listboxState === 'error'"
      >
        <span>Select a pet from the pet store</span>
      </InputLabel>
      <InputListbox
        id="listbox-input"
        labelId="listbox-input-label"
        :options="listboxData"
        :invalid="listboxState === 'error'"
        :valid="listboxState === 'valid'"
        :disabled="listboxState === 'disabled'"
        showClearButton
        @update:model-value="(value: any) => (modelValue = value)"
        @search="(value: string) => searchTerm = value"
        :enable-search="enableSearchField"
      />
    </div>
    <form class="[&>div]:py-2 [&>div>label]:block">
      <legend class="mb-2 text-heading-lg">Settings</legend>
      <div class="p-2">
        <InputLabel for="listbox-component-state" class="pl-0">
          Change the component state
        </InputLabel>
        <InputRadioGroup
          id="listbox-component-state"
          v-model="listboxState"
          :options="[
            {
              value: 'disabled',
              label: 'Disabled',
            },
            {
              value: 'error',
              label: 'Error',
            },
            {
              value: 'valid',
              label: 'Valid',
            },
          ]"
          :showClearButton="true"
        />
      </div>
      <div class="p-2">
        <InputLabel for="listbox-search-enabled" class="pl-0">
          Enable search field
        </InputLabel>
        <InputRadioGroup
          id="listbox-search-enabled"
          v-model="enableSearchField"
          :options="[
            {
              value: false,
              label: 'Disabled',
            },
            {
              value: true,
              label: 'Enabled',
            },
          ]"
        />
      </div>
    </form>
  </div>
  <div class="sm:w-[65%] mt-8">
    <h3 class="text-heading-lg mb-2">
      Multiple, with removable values, Clear and load-more
    </h3>
    <InputLabel
      id="listbox-multiple-label"
      for="listbox-multiple"
      class="block mb-3 pl-0"
      :disabled="listboxState === 'disabled'"
      :has-error="listboxState === 'error'"
    >
      <span>Pick items; scroll the list to load 20 more, up to 100</span>
    </InputLabel>
    <InputListbox
      id="listbox-multiple"
      multiple
      showClearButton
      v-model="multipleValue"
      :options="multipleOptions"
      :invalid="listboxState === 'error'"
      :valid="listboxState === 'valid'"
      :disabled="listboxState === 'disabled'"
      @load-more="loadMoreItems"
    />
    <output class="block w-full mt-6 border py-3 px-2 pl-6">
      <code>
        Multiple selection: {{ multipleValue }} ({{ multipleOptions.length }}
        options loaded)
      </code>
    </output>
  </div>
  <div class="sm:w-[65%] mt-8">
    <h3 class="text-heading-lg mb-2">
      With secondary text and a description, and search
    </h3>
    <InputLabel
      id="listbox-detailed-label"
      for="listbox-detailed"
      class="block mb-3 pl-0"
    >
      <span>Secondary text follows the label; (i) opens the description</span>
    </InputLabel>
    <InputListbox
      id="listbox-detailed"
      v-model="detailedValue"
      v-model:search="detailedSearch"
      enableSearch
      :options="detailedShown"
    />
    <output class="block w-full mt-6 border py-3 px-2 pl-6">
      <code>Picked: {{ detailedValue }}</code>
    </output>
  </div>
  <div class="mt-8 overflow-x-auto w-64 border p-2">
    <h3 class="text-heading-lg mb-2">Opens on top of the page</h3>
    <InputLabel
      id="listbox-teleport-label"
      for="listbox-teleport"
      class="block mb-3 pl-0"
    >
      <span>The list is not clipped by this scrolling box</span>
    </InputLabel>
    <InputListbox
      id="listbox-teleport"
      v-model="teleportValue"
      teleport
      :options="detailedOptions"
    />
  </div>
  <div class="mt-8">
    <h3 class="text-heading-lg mb-2">Component output</h3>
    <output class="block w-full mt-2 border py-3 px-2 pl-6">
      <code>Search Term: {{ searchTerm }}</code>
    </output>
    <output class="block w-full mt-6 border py-3 px-2 pl-6">
      <code> User selection: {{ modelValue }} </code>
    </output>
  </div>
</template>
