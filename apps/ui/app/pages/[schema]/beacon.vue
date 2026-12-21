<script setup lang="ts">
import { useFetch, useHead, useRoute } from "nuxt/app";
import { computed, ref } from "vue";
import BreadCrumbs from "../../../../tailwind-components/app/components/BreadCrumbs.vue";
import Button from "../../../../tailwind-components/app/components/Button.vue";
import Container from "../../../../tailwind-components/app/components/Container.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import InputCheckbox from "../../../../tailwind-components/app/components/input/Checkbox.vue";
import InputRadio from "../../../../tailwind-components/app/components/input/Radio.vue";
import InputString from "../../../../tailwind-components/app/components/input/String.vue";
import Message from "../../../../tailwind-components/app/components/Message.vue";
import PageHeader from "../../../../tailwind-components/app/components/PageHeader.vue";
import { errorToMessage } from "../../../../tailwind-components/app/utils/errorToMessage";
import type { Crumb } from "../../../../tailwind-components/types/types";

const VARIANT_TABLE_ID = "VariantObservations";
const EXACT_ROLES = ["Viewer", "Count", "Editor", "Manager", "Owner"];
// Primary assembly lengths of GRCh38.p14, NCBI assembly report
const CHROMOSOME_LENGTHS: Record<string, number> = {
  "1": 248956422,
  "2": 242193529,
  "3": 198295559,
  "4": 190214555,
  "5": 181538259,
  "6": 170805979,
  "7": 159345973,
  "8": 145138636,
  "9": 138394717,
  "10": 133797422,
  "11": 135086622,
  "12": 133275309,
  "13": 114364328,
  "14": 107043718,
  "15": 101991189,
  "16": 90338345,
  "17": 83257441,
  "18": 80373285,
  "19": 58617616,
  "20": 64444167,
  "21": 46709983,
  "22": 50818468,
  X: 156040895,
  Y: 57227415,
  MT: 16569,
};
const FILTER_PATTERNS = [
  "cohort_role:case",
  "cohort_role:control",
  "ICD10:<code>, for example ICD10:G30",
  "ICD-10:<code>, for example ICD-10:G30.1",
  "ORPHA:<code>, for example ORPHA:15",
];
const WHOLE_NUMBER = /^[1-9][0-9]*$/;

type EntryType = "individuals" | "biosamples";
type Granularity = "count" | "boolean";

interface SchemaResponse {
  data: {
    _session?: { admin?: boolean; roles?: string[] };
    _schema?: { tables: { id: string }[] };
  };
}

interface BeaconAnswer {
  responseSummary: { exists?: boolean; numTotalResults?: number };
  response?: {
    resultSets: {
      id: string;
      resultsCount: number;
      info?: {
        resultCountDescription?: { minRange: number; maxRange: number };
      } | null;
    }[];
  };
}

const route = useRoute();
const schema = (
  Array.isArray(route.params.schema)
    ? route.params.schema[0]
    : route.params.schema
) as string;

useHead({ title: `Beacon - ${schema} - Molgenis` });

const crumbs: Crumb[] = [
  { label: schema, url: `/${schema}` },
  { label: "beacon", url: "" },
];

const { data: schemaData, error: schemaError } = await useFetch<SchemaResponse>(
  `/${schema}/graphql`,
  {
    key: `beacon-tables-for-${schema}`,
    baseURL: "/",
    method: "POST",
    body: { query: `{_session{admin,roles}_schema{tables{id}}}` },
  }
);

const roles = computed(() => schemaData.value?.data?._session?.roles ?? []);
const isAdmin = computed(
  () => schemaData.value?.data?._session?.admin === true
);
const hasAccess = computed(
  () => !schemaError.value && (isAdmin.value || roles.value.length > 0)
);
const canAnswer = computed(
  () =>
    hasAccess.value &&
    (schemaData.value?.data?._schema?.tables ?? []).some(
      (table) => table.id === VARIANT_TABLE_ID
    )
);
const mayBeRounded = computed(
  () =>
    !isAdmin.value && !roles.value.some((role) => EXACT_ROLES.includes(role))
);

const entry = ref<EntryType>("individuals");
const granularity = ref<Granularity>("count");
const chromosome = ref("");
const position = ref("");
const end = ref("");
const referenceBases = ref("");
const alternateBases = ref("");
const filters = ref("");
const includeFiltered = ref(false);

const answer = ref<BeaconAnswer | null>(null);
const error = ref<string | null>(null);
const requestUrl = ref<string | null>(null);
const asking = ref(false);

const chromosomes = Object.keys(CHROMOSOME_LENGTHS);
const lengthOfChromosome = computed(
  () => CHROMOSOME_LENGTHS[chromosome.value] ?? null
);
const rangeHint = computed(() =>
  lengthOfChromosome.value
    ? `1 to ${lengthOfChromosome.value.toLocaleString("en-US")}`
    : "Choose a chromosome first."
);

function variantParameters(): [string, string][] {
  const [name, start, reference, alternate, stop] = [
    chromosome.value,
    position.value,
    referenceBases.value,
    alternateBases.value,
    end.value,
  ].map((value) => value.trim());
  if (![name, start, reference, alternate, stop].some(Boolean)) {
    return [];
  }
  if ((reference || alternate) && stop) {
    throw new Error("Give the alleles or the end, not both.");
  }
  if (!name || !start || !((reference && alternate) || stop)) {
    throw new Error(
      "Fill in the chromosome and the position, then both alleles or an end, or leave them all empty."
    );
  }
  if (!WHOLE_NUMBER.test(start)) {
    throw new Error("The position must be a whole number, 1 or more.");
  }
  const length = CHROMOSOME_LENGTHS[name];
  if (length === undefined) {
    throw new Error("Choose a chromosome from the list.");
  }
  const formatted = length.toLocaleString("en-US");
  if (Number(start) > length) {
    throw new Error(`The position must be between 1 and ${formatted}.`);
  }
  const parameters: [string, string][] = [
    ["referenceName", name],
    ["start", String(Number(start) - 1)],
  ];
  if (stop) {
    if (!WHOLE_NUMBER.test(stop)) {
      throw new Error("The end must be a whole number, 1 or more.");
    }
    if (Number(stop) <= Number(start) || Number(stop) > length) {
      throw new Error(
        `The end must be above the position and at most ${formatted}.`
      );
    }
    parameters.push(["end", stop]);
  } else {
    parameters.push(
      ["referenceBases", reference!],
      ["alternateBases", alternate!]
    );
  }
  return parameters;
}

function buildUrl(): string {
  const parameters: [string, string][] = [
    ["requestedGranularity", granularity.value],
    ...variantParameters(),
  ];
  const terms = filters.value
    .split(",")
    .map((term) => term.trim())
    .filter(Boolean);
  if (terms.length) {
    parameters.push(["filters", terms.join(",")]);
  }
  if (includeFiltered.value) {
    parameters.push(["includeFiltered", "true"]);
  }
  const query = parameters
    .map(([name, value]) => `${name}=${encodeURIComponent(value)}`)
    .join("&");
  return `/${schema}/api/beacon/${entry.value}?${query}`;
}

function errorMessage(cause: unknown): string {
  const status = (cause as { status?: number })?.status;
  const fallback = status
    ? `The server answered with status ${status} and no readable message.`
    : cause instanceof Error
    ? cause.message
    : String(cause);
  const data = (cause as { data?: { errors?: { message?: string }[] } })?.data;
  return data?.errors?.[0]?.message ?? errorToMessage(cause, fallback);
}

async function ask() {
  answer.value = null;
  error.value = null;
  requestUrl.value = null;
  let url: string;
  try {
    url = buildUrl();
  } catch (invalid) {
    error.value = (invalid as Error).message;
    return;
  }
  requestUrl.value = url;
  asking.value = true;
  try {
    answer.value = await $fetch<BeaconAnswer>(url, { baseURL: "/" });
  } catch (cause) {
    console.error(cause);
    error.value = errorMessage(cause);
  } finally {
    asking.value = false;
  }
}

function rangeOf(
  info: NonNullable<BeaconAnswer["response"]>["resultSets"][number]["info"]
): string {
  const range = info?.resultCountDescription;
  return range ? ` (${range.minRange} to ${range.maxRange})` : "";
}
</script>

<template>
  <Container>
    <PageHeader :title="`Beacon for ${schema}`" align="left">
      <template #prefix>
        <BreadCrumbs align="left" :crumbs="crumbs" />
      </template>
      <template #description>
        Ask how many people or samples match a variant, a region and filters.
        The answer follows your rights on this database.
      </template>
    </PageHeader>

    <ContentBlock class="mt-1" title="Question">
      <div id="beacon-no-access" v-if="!hasAccess">
        <Message id="beacon-no-access-message" invalid>
          This database did not answer. You may need to sign in or ask for
          access.
        </Message>
      </div>
      <div id="beacon-unavailable" v-else-if="!canAnswer">
        <Message id="beacon-unavailable-message" invalid>
          This database cannot answer Beacon count questions, because it has no
          table Variant observations.
        </Message>
      </div>
      <form v-else class="flex flex-col gap-4" @submit.prevent="ask">
        <fieldset class="flex flex-wrap gap-6">
          <legend class="mb-1">Count</legend>
          <div class="flex items-center gap-1">
            <InputRadio
              id="beacon-entry-individuals"
              v-model="entry"
              name="beacon-entry"
              value="individuals"
            />
            <label for="beacon-entry-individuals">People</label>
          </div>
          <div class="flex items-center gap-1">
            <InputRadio
              id="beacon-entry-biosamples"
              v-model="entry"
              name="beacon-entry"
              value="biosamples"
            />
            <label for="beacon-entry-biosamples">Samples</label>
          </div>
        </fieldset>

        <fieldset class="flex flex-col gap-2">
          <legend class="mb-1">
            Variant or region (chromosome and position, then both alleles or an
            end)
          </legend>
          <div class="grid grid-cols-1 sm:grid-cols-2 gap-3 max-w-xl">
            <div class="flex flex-col gap-1">
              <label for="beacon-chromosome">Chromosome</label>
              <select
                id="beacon-chromosome"
                v-model="chromosome"
                class="w-full text-black bg-white rounded-alt h-10 pl-3 shadow-search-input border border-transparent outline outline-1 outline-select"
              >
                <option value="">No variant or region</option>
                <option v-for="name in chromosomes" :key="name" :value="name">
                  {{ name }}
                </option>
              </select>
            </div>
            <div class="flex flex-col gap-1">
              <label for="beacon-position">Position, as in the VCF file</label>
              <InputString
                id="beacon-position"
                v-model="position"
                describedBy="beacon-position-hint"
              />
              <span id="beacon-position-hint">{{ rangeHint }}</span>
            </div>
            <div class="flex flex-col gap-1">
              <label for="beacon-reference">Reference allele</label>
              <InputString id="beacon-reference" v-model="referenceBases" />
            </div>
            <div class="flex flex-col gap-1">
              <label for="beacon-alternate">Alternate allele</label>
              <InputString id="beacon-alternate" v-model="alternateBases" />
            </div>
            <div class="flex flex-col gap-1">
              <label for="beacon-end">End, as in the VCF file</label>
              <InputString
                id="beacon-end"
                v-model="end"
                describedBy="beacon-end-hint"
              />
              <span id="beacon-end-hint">{{ rangeHint }}</span>
            </div>
          </div>
        </fieldset>

        <div class="flex flex-col gap-1 max-w-xl">
          <label for="beacon-filters">Filters, separated by commas</label>
          <InputString
            id="beacon-filters"
            v-model="filters"
            placeholder="ICD10:G30, cohort_role:case"
            describedBy="beacon-terms-help"
          />
          <details>
            <summary id="beacon-terms-help" class="cursor-pointer">
              Filters you can use
            </summary>
            <ul
              id="beacon-terms"
              class="max-h-48 overflow-auto pl-6 list-disc"
              tabindex="0"
            >
              <li v-for="term in FILTER_PATTERNS" :key="term">{{ term }}</li>
            </ul>
          </details>
        </div>

        <div class="flex items-center gap-2">
          <InputCheckbox
            id="beacon-include-filtered"
            v-model="includeFiltered"
          />
          <label for="beacon-include-filtered">
            Also count calls that failed a filter
          </label>
        </div>

        <fieldset class="flex flex-col gap-1">
          <legend class="mb-1">Answer as</legend>
          <div class="flex flex-wrap gap-6">
            <div class="flex items-center gap-1">
              <InputRadio
                id="beacon-granularity-count"
                v-model="granularity"
                name="beacon-granularity"
                value="count"
              />
              <label for="beacon-granularity-count">Counts</label>
            </div>
            <div class="flex items-center gap-1">
              <InputRadio
                id="beacon-granularity-boolean"
                v-model="granularity"
                name="beacon-granularity"
                value="boolean"
              />
              <label for="beacon-granularity-boolean">Yes or no</label>
            </div>
          </div>
          <p id="beacon-granularity-note">
            With the Exists right you only get yes or no.
          </p>
        </fieldset>

        <div>
          <Button
            id="beacon-ask"
            type="primary"
            size="small"
            label="Ask Beacon"
            :disabled="asking"
          />
        </div>
      </form>
    </ContentBlock>

    <ContentBlock v-if="canAnswer" class="mt-1" title="Answer">
      <div class="flex flex-col gap-3" role="status">
        <div id="beacon-error" v-if="error">
          <Message id="beacon-error-message" invalid>{{ error }}</Message>
        </div>
        <p
          v-if="
            answer &&
            !answer.response?.resultSets?.length &&
            answer.responseSummary.numTotalResults !== undefined
          "
          id="beacon-no-datasets"
        >
          {{
            answer?.responseSummary.numTotalResults
              ? "The matches are in no dataset."
              : "No dataset has a match."
          }}
        </p>
        <p
          v-if="answer && answer.responseSummary.numTotalResults === undefined"
          id="beacon-exists"
        >
          {{
            answer.responseSummary.exists
              ? "Yes, at least one match."
              : "No match."
          }}
        </p>
        <table
          v-if="answer && answer.responseSummary.numTotalResults !== undefined"
          id="beacon-result"
          class="text-left"
        >
          <thead v-if="answer.response?.resultSets?.length">
            <tr>
              <th scope="col" class="pr-6">Dataset or registry</th>
              <th scope="col">Count</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="set in answer.response?.resultSets ?? []" :key="set.id">
              <td class="pr-6">{{ set.id }}</td>
              <td>{{ set.resultsCount }}{{ rangeOf(set.info) }}</td>
            </tr>
            <tr>
              <th scope="row" class="pr-6">Total</th>
              <td>{{ answer.responseSummary.numTotalResults }}</td>
            </tr>
          </tbody>
        </table>
        <p
          v-if="
            answer &&
            mayBeRounded &&
            answer.responseSummary.numTotalResults !== undefined
          "
          id="beacon-rounding"
        >
          Counts may be rounded to protect privacy. Range rounds up to a
          multiple of 10. Aggregator shows counts below 10 as 10.
        </p>
        <p v-if="requestUrl">
          Request:
          <code id="beacon-url" class="break-all">{{ requestUrl }}</code>
        </p>
      </div>
    </ContentBlock>
  </Container>
</template>
