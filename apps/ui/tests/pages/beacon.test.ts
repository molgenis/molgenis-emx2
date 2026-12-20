import {
  enableAutoUnmount,
  flushPromises,
  type VueWrapper,
} from "@vue/test-utils";
import { mountSuspended, registerEndpoint } from "@nuxt/test-utils/runtime";
import { getRequestURL, readBody, setResponseStatus, type H3Event } from "h3";
import { clearNuxtData } from "nuxt/app";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import Beacon from "../../app/pages/[schema]/beacon.vue";

const TABLES_WITH_VARIANTS = [
  { id: "Individuals", label: "Individuals", tableType: "DATA" },
  { id: "ObservedVariants", label: "Observed variants", tableType: "DATA" },
];
const TABLES_WITHOUT_VARIANTS = [TABLES_WITH_VARIANTS[0]];

const FILTERING_TERMS = [
  {
    type: "alphanumeric",
    id: "year of birth",
    label: null,
    scope: "individuals",
  },
  { type: "ontology", id: "NCIT:C37987", label: "Alive", scope: "individuals" },
  {
    type: "custom",
    id: "cohort_role:case",
    label: "cohort_role:case",
    scope: "individuals",
  },
  {
    type: "custom",
    id: "cohort_role:case",
    label: "cohort_role:case",
    scope: "biosamples",
  },
  {
    type: "custom",
    id: "cohort_role:control",
    label: "cohort_role:control",
    scope: "biosamples",
  },
];

const COUNT_ANSWER = {
  meta: { beaconId: "org.molgenis.beaconv2", returnedGranularity: "count" },
  responseSummary: { exists: true, numTotalResults: 3 },
  response: {
    resultSets: [
      {
        id: "cohortA",
        type: "dataset",
        setType: "individuals",
        exists: true,
        resultsCount: 2,
        info: null,
      },
      {
        id: "cohortB",
        type: "dataset",
        setType: "individuals",
        exists: true,
        resultsCount: 1,
        info: null,
      },
    ],
  },
};

let tables = TABLES_WITH_VARIANTS;
let seen: { path: string; search: string }[] = [];
let beaconAnswer: (event: H3Event) => unknown;

registerEndpoint("/api/graphql", async (event) => {
  const { query } = await readBody(event);
  if (query.includes("_settings")) {
    return { data: { _settings: [] } };
  }
  return { data: { _session: { email: "editor@example.org", admin: false } } };
});

registerEndpoint("/vcfdemo/graphql", async (event) => {
  const { query } = await readBody(event);
  if (query.includes("_settings")) {
    return { data: { _settings: [{ key: "isOidcEnabled", value: "false" }] } };
  }
  return { data: { _schema: { id: "vcfdemo", label: "vcfdemo", tables } } };
});

registerEndpoint("/vcfdemo/api/beacon/filtering_terms", () => ({
  response: { filteringTerms: FILTERING_TERMS },
}));

for (const entry of ["individuals", "biosamples"]) {
  registerEndpoint(`/vcfdemo/api/beacon/${entry}`, (event) => {
    seen.push({
      path: `/vcfdemo/api/beacon/${entry}`,
      search: getRequestURL(event).search,
    });
    return beaconAnswer(event);
  });
}

enableAutoUnmount(afterEach);

async function mountPage(schemaTables = TABLES_WITH_VARIANTS) {
  tables = schemaTables;
  clearNuxtData();
  const wrapper = await mountSuspended(Beacon, { route: "/vcfdemo/beacon" });
  await flushPromises();
  return wrapper;
}

async function fillVariant(
  wrapper: VueWrapper,
  chromosome = "19",
  position = "44908684",
  ref = "T",
  alt = "C"
) {
  await wrapper.get("#beacon-chromosome").setValue(chromosome);
  await wrapper.get("#beacon-position").setValue(position);
  await wrapper.get("#beacon-reference").setValue(ref);
  await wrapper.get("#beacon-alternate").setValue(alt);
}

function resultRows(wrapper: VueWrapper) {
  return wrapper
    .findAll("#beacon-result tbody tr")
    .map((row) => row.findAll("th, td").map((cell) => cell.text()));
}

async function ask(wrapper: VueWrapper) {
  await wrapper.get("#beacon-ask").trigger("click");
  await flushPromises();
}

describe("Beacon page", () => {
  beforeEach(() => {
    seen = [];
    beaconAnswer = () => COUNT_ANSWER;
  });

  it("asks the variant question of the docs with the start counted from 0, and shows the counts, the total and the URL", async () => {
    const wrapper = await mountPage();
    await fillVariant(wrapper);

    await ask(wrapper);

    expect(seen).toEqual([
      {
        path: "/vcfdemo/api/beacon/individuals",
        search:
          "?requestedGranularity=count&referenceName=19&start=44908683&referenceBases=T&alternateBases=C",
      },
    ]);
    expect(resultRows(wrapper)).toEqual([
      ["cohortA", "2"],
      ["cohortB", "1"],
      ["Total", "3"],
    ]);
    expect(wrapper.get("#beacon-url").text()).toContain(
      "/vcfdemo/api/beacon/individuals?requestedGranularity=count&referenceName=19&start=44908683&referenceBases=T&alternateBases=C"
    );
  });

  it("asks about samples with filters and includeFiltered", async () => {
    const wrapper = await mountPage();
    await wrapper.get("#beacon-entry-biosamples").setValue(true);
    await wrapper
      .get("#beacon-filters")
      .setValue(" ICD10:G30 , cohort_role:case ");
    await wrapper.get("#beacon-include-filtered").setValue(true);

    await ask(wrapper);

    expect(seen).toEqual([
      {
        path: "/vcfdemo/api/beacon/biosamples",
        search:
          "?requestedGranularity=count&filters=ICD10%3AG30%2Ccohort_role%3Acase&includeFiltered=true",
      },
    ]);
  });

  it("sends neither variant nor filters when those fields are empty", async () => {
    const wrapper = await mountPage();

    await ask(wrapper);

    expect(seen[0]!.search).toBe("?requestedGranularity=count");
  });

  it("asks for all four variant fields or none, and sends nothing", async () => {
    const wrapper = await mountPage();
    await wrapper.get("#beacon-chromosome").setValue("19");
    await wrapper.get("#beacon-position").setValue("44908684");

    await ask(wrapper);

    expect(seen).toEqual([]);
    expect(wrapper.get("#beacon-error").text()).toContain(
      "Fill in all four variant fields, or none"
    );
  });

  it("shows the error of the answer as it comes", async () => {
    beaconAnswer = (event) => {
      setResponseStatus(event, 400);
      return {
        errors: [
          {
            message:
              "referenceName 99 is not a chromosome. Use 1 to 22, X, Y or MT, with or without chr, or the RefSeq id of GRCh38",
          },
        ],
      };
    };
    const wrapper = await mountPage();
    await fillVariant(wrapper, "99", "1");

    await ask(wrapper);

    expect(wrapper.get("#beacon-error").text()).toContain(
      "referenceName 99 is not a chromosome. Use 1 to 22, X, Y or MT, with or without chr, or the RefSeq id of GRCh38"
    );
    expect(wrapper.find("#beacon-result").exists()).toBe(false);
    expect(wrapper.get("#beacon-url").text()).toContain(
      "referenceName=99&start=0"
    );
  });

  it("shows the range of a rounded count", async () => {
    beaconAnswer = () => ({
      responseSummary: { exists: true, numTotalResults: 80 },
      response: {
        resultSets: [
          {
            id: "cohortA",
            type: "dataset",
            exists: true,
            resultsCount: 80,
            info: { resultCountDescription: { minRange: 71, maxRange: 80 } },
          },
        ],
      },
    });
    const wrapper = await mountPage();

    await ask(wrapper);

    expect(resultRows(wrapper)[0]).toEqual(["cohortA", "80 (71 to 80)"]);
  });

  it("shows a total without datasets when no dataset has a match", async () => {
    beaconAnswer = () => ({
      meta: { beaconId: "org.molgenis.beaconv2", returnedGranularity: "count" },
      responseSummary: { exists: true, numTotalResults: 1 },
    });
    const wrapper = await mountPage();

    await ask(wrapper);

    expect(resultRows(wrapper)).toEqual([["Total", "1"]]);
  });

  it("says that no dataset has a match above the total", async () => {
    beaconAnswer = () => ({
      responseSummary: { exists: false, numTotalResults: 0 },
    });
    const wrapper = await mountPage();

    await ask(wrapper);

    expect(wrapper.get("#beacon-no-datasets").text()).toBe(
      "No dataset has a match."
    );
    expect(resultRows(wrapper)).toEqual([["Total", "0"]]);
  });

  it("lists the filtering terms of the chosen entry type", async () => {
    const wrapper = await mountPage();
    const termsOf = () =>
      wrapper.findAll("#beacon-terms li").map((item) => item.text());
    expect(termsOf()).toEqual([
      "year of birth",
      "NCIT:C37987",
      "cohort_role:case",
    ]);

    await wrapper.get("#beacon-entry-biosamples").setValue(true);

    expect(termsOf()).toEqual(["cohort_role:case", "cohort_role:control"]);
  });

  it("says that a registry without Observed variants cannot answer, and shows no form", async () => {
    const wrapper = await mountPage(TABLES_WITHOUT_VARIANTS);

    expect(wrapper.get("#beacon-unavailable").text()).toContain(
      "cannot answer Beacon count questions"
    );
    expect(wrapper.find("#beacon-ask").exists()).toBe(false);
    expect(seen).toEqual([]);
  });
});
