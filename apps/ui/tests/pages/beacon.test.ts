import {
  enableAutoUnmount,
  flushPromises,
  type VueWrapper,
} from "@vue/test-utils";
import { mountSuspended, registerEndpoint } from "@nuxt/test-utils/runtime";
import { getRequestURL, readBody, setResponseStatus, type H3Event } from "h3";
import { clearNuxtData } from "nuxt/app";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import Beacon from "../../app/pages/[schema]/beacon.vue";

const useFetchCalls = vi.hoisted(
  () => [] as { url: string; baseURL?: string }[]
);

vi.mock("nuxt/app", async (importOriginal) => {
  const original = await importOriginal<typeof import("nuxt/app")>();
  return {
    ...original,
    useFetch: ((url: string, options: { baseURL?: string }) => {
      useFetchCalls.push({ url, baseURL: options?.baseURL });
      return (original.useFetch as (...args: unknown[]) => unknown)(
        url,
        options
      );
    }) as typeof original.useFetch,
  };
});

const TABLES_WITH_VARIANTS = [
  { id: "Individuals", label: "Individuals", tableType: "DATA" },
  {
    id: "VariantObservations",
    label: "Variant observations",
    tableType: "DATA",
  },
];
const TABLES_WITHOUT_VARIANTS = [TABLES_WITH_VARIANTS[0]];

const COHORT_ROLES = ["cohort_role:case", "cohort_role:control"];

const PATTERNS = [
  "ICD10:<code>, for example ICD10:G30",
  "ICD-10:<code>, for example ICD-10:G30.1",
  "ORPHA:<code>, for example ORPHA:15",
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

const INCOMPLETE =
  "Fill in the chromosome and the position, then both alleles or an end, or leave them all empty.";

let tables = TABLES_WITH_VARIANTS;
let roles = ["Viewer"];
let admin = false;
let tablesFail = false;
let seen: { path: string; search: string }[] = [];
let calls: { url: string; baseURL?: string; body?: unknown }[] = [];
let beaconAnswer: (event: H3Event) => unknown;
const realFetch = globalThis.$fetch;

registerEndpoint("/api/graphql", async (event) => {
  const { query } = await readBody(event);
  if (query.includes("_settings")) {
    return { data: { _settings: [] } };
  }
  return {
    data: { _session: { email: "user@example.org", admin, token: "t" } },
  };
});

registerEndpoint("/vcfdemo/graphql", async (event) => {
  const { query } = await readBody(event);
  if (query.includes("_settings")) {
    return { data: { _settings: [{ key: "isOidcEnabled", value: "false" }] } };
  }
  if (tablesFail) {
    setResponseStatus(event, 400);
    return {
      errors: [
        {
          message:
            "Schema 'vcfdemo' unknown. Might you need to sign in or ask permission?",
        },
      ],
    };
  }
  return {
    data: { _session: { admin, roles }, _schema: { tables } },
  };
});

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
  await wrapper.get("form").trigger("submit");
  await flushPromises();
}

describe("Beacon page", () => {
  beforeEach(() => {
    seen = [];
    calls = [];
    useFetchCalls.length = 0;
    roles = ["Viewer"];
    admin = false;
    tablesFail = false;
    beaconAnswer = () => COUNT_ANSWER;
    vi.stubGlobal(
      "$fetch",
      Object.assign((url: string, options: Record<string, unknown> = {}) => {
        calls.push({
          url,
          baseURL: options.baseURL as string | undefined,
          body: options.body,
        });
        return realFetch(url, options);
      }, realFetch)
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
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
    expect(wrapper.find("#beacon-rounding").exists()).toBe(false);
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

  it("asks by region with the start counted from 0 and the end as given", async () => {
    const wrapper = await mountPage();
    await wrapper.get("#beacon-chromosome").setValue("19");
    await wrapper.get("#beacon-position").setValue("8000");
    await wrapper.get("#beacon-end").setValue("8100");
    await wrapper.get("#beacon-filters").setValue("cohort_role:case");

    await ask(wrapper);

    expect(seen).toEqual([
      {
        path: "/vcfdemo/api/beacon/individuals",
        search:
          "?requestedGranularity=count&referenceName=19&start=7999&end=8100&filters=cohort_role%3Acase",
      },
    ]);
    expect(wrapper.get("#beacon-url").text()).toContain("start=7999&end=8100");
  });

  it.each([
    ["only a chromosome", ["19", "", "", "", ""]],
    ["no position", ["19", "", "T", "C", ""]],
    ["a position and no alleles or end", ["19", "8000", "", "", ""]],
    ["one allele", ["19", "8000", "T", "", ""]],
    ["alleles and no chromosome", ["", "8000", "T", "C", ""]],
    ["an end and no chromosome", ["", "8000", "", "", "8100"]],
  ])(
    "asks for a complete variant or region with %s, and sends nothing",
    async (_label, values) => {
      const wrapper = await mountPage();
      const ids = [
        "#beacon-chromosome",
        "#beacon-position",
        "#beacon-reference",
        "#beacon-alternate",
        "#beacon-end",
      ];
      for (const [index, id] of ids.entries()) {
        await wrapper.get(id).setValue(values[index]);
      }

      await ask(wrapper);

      expect(seen).toEqual([]);
      expect(wrapper.get("#beacon-error").text()).toContain(INCOMPLETE);
    }
  );

  it("refuses an end beside alleles, and sends nothing", async () => {
    const wrapper = await mountPage();
    await fillVariant(wrapper, "19", "8000", "T", "C");
    await wrapper.get("#beacon-end").setValue("8100");

    await ask(wrapper);

    expect(seen).toEqual([]);
    expect(wrapper.get("#beacon-error").text()).toContain(
      "Give the alleles or the end, not both."
    );
  });

  it.each(["8e3", "0x1F40", "8000.0", "8,000", "0", "-5", " "])(
    "accepts only whole numbers of 1 or more as a position, not %j",
    async (position) => {
      const wrapper = await mountPage();
      await fillVariant(wrapper, "19", position, "T", "C");

      await ask(wrapper);

      expect(seen).toEqual([]);
      expect(wrapper.get("#beacon-error").text()).not.toBe("");
    }
  );

  it("accepts only a whole number as the end", async () => {
    const wrapper = await mountPage();
    await wrapper.get("#beacon-chromosome").setValue("19");
    await wrapper.get("#beacon-position").setValue("8000");
    await wrapper.get("#beacon-end").setValue("1e4");

    await ask(wrapper);

    expect(seen).toEqual([]);
    expect(wrapper.get("#beacon-error").text()).toContain(
      "The end must be a whole number, 1 or more."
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
    await fillVariant(wrapper, "19", "1");

    await ask(wrapper);

    expect(wrapper.get("#beacon-error").text()).toContain(
      "referenceName 99 is not a chromosome. Use 1 to 22, X, Y or MT, with or without chr, or the RefSeq id of GRCh38"
    );
    expect(wrapper.find("#beacon-result").exists()).toBe(false);
    expect(wrapper.get("#beacon-url").text()).toContain(
      "referenceName=19&start=0"
    );
  });

  it("shows the range of a rounded count and says that counts may be rounded", async () => {
    roles = ["Range"];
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

    expect(resultRows(wrapper)).toEqual([
      ["cohortA", "80 (71 to 80)"],
      ["Total", "80"],
    ]);
    const note = wrapper.get("#beacon-rounding").text();
    expect(note).toContain("Counts may be rounded to protect privacy.");
    expect(note).toContain("Range rounds up to a multiple of 10.");
    expect(note).toContain("Aggregator shows counts below 10 as 10.");
  });

  it.each([
    [["Range"], false, true],
    [["Aggregator"], false, true],
    [["Exists", "Range"], false, true],
    [["Count"], false, false],
    [["Viewer"], false, false],
    [["Editor"], false, false],
    [["Manager"], false, false],
    [["Owner"], false, false],
    [["Range"], true, false],
  ])(
    "roles %j, admin %s: the rounding note shows is %s",
    async (userRoles, isAdmin, shown) => {
      roles = userRoles;
      admin = isAdmin;
      const wrapper = await mountPage();

      await ask(wrapper);

      expect(wrapper.find("#beacon-rounding").exists()).toBe(shown);
    }
  );

  it("says that the matches are in no dataset, with the total and no column headers", async () => {
    beaconAnswer = () => ({
      meta: { beaconId: "org.molgenis.beaconv2", returnedGranularity: "count" },
      responseSummary: { exists: true, numTotalResults: 1 },
    });
    const wrapper = await mountPage();

    await ask(wrapper);

    expect(resultRows(wrapper)).toEqual([["Total", "1"]]);
    expect(wrapper.get("#beacon-no-datasets").text()).toBe(
      "The matches are in no dataset."
    );
    expect(wrapper.find("#beacon-result thead").exists()).toBe(false);
  });

  it("says that no dataset has a match when the total is 0", async () => {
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

  it("lists the cohort roles and the patterns the screen can send, for both entry types, without asking the server", async () => {
    const wrapper = await mountPage();
    const termsOf = () =>
      wrapper.findAll("#beacon-terms li").map((item) => item.text());
    expect(termsOf()).toEqual([...COHORT_ROLES, ...PATTERNS]);

    await wrapper.get("#beacon-entry-biosamples").setValue(true);

    expect(termsOf()).toEqual([...COHORT_ROLES, ...PATTERNS]);
    expect(wrapper.get("#beacon-terms").attributes("tabindex")).toBe("0");
    expect(useFetchCalls.map((call) => call.url)).toEqual(["/vcfdemo/graphql"]);
  });

  it("offers the chromosomes 1 to 22, X, Y and MT in that order, and an empty choice", async () => {
    const wrapper = await mountPage();

    const options = wrapper.findAll("#beacon-chromosome option");

    expect(options.map((option) => option.attributes("value"))).toEqual([
      "",
      ...Array.from({ length: 22 }, (_, index) => String(index + 1)),
      "X",
      "Y",
      "MT",
    ]);
    expect(wrapper.get("#beacon-chromosome").element.tagName).toBe("SELECT");
  });

  it.each([
    ["1", "1 to 248,956,422"],
    ["19", "1 to 58,617,616"],
    ["X", "1 to 156,040,895"],
    ["Y", "1 to 57,227,415"],
    ["MT", "1 to 16,569"],
  ])(
    "shows the valid range of chromosome %s under the position and the end",
    async (chromosome, hint) => {
      const wrapper = await mountPage();
      expect(wrapper.get("#beacon-position-hint").text()).toBe(
        "Choose a chromosome first."
      );

      await wrapper.get("#beacon-chromosome").setValue(chromosome);

      expect(wrapper.get("#beacon-position-hint").text()).toBe(hint);
      expect(wrapper.get("#beacon-end-hint").text()).toBe(hint);
      expect(
        wrapper.get("#beacon-position").attributes("aria-describedby")
      ).toBe("beacon-position-hint");
    }
  );

  it.each([
    [
      "a position past the chromosome",
      "19",
      "58617617",
      "",
      "T",
      "C",
      "The position must be between 1 and 58,617,616.",
    ],
    [
      "an end past the chromosome",
      "19",
      "100",
      "58617617",
      "",
      "",
      "The end must be above the position and at most 58,617,616.",
    ],
    [
      "an end equal to the position",
      "19",
      "100",
      "100",
      "",
      "",
      "The end must be above the position and at most 58,617,616.",
    ],
    [
      "an end below the position",
      "19",
      "100",
      "50",
      "",
      "",
      "The end must be above the position and at most 58,617,616.",
    ],
    [
      "a position past the end of MT",
      "MT",
      "16570",
      "",
      "A",
      "G",
      "The position must be between 1 and 16,569.",
    ],
  ])(
    "refuses %s, and sends nothing",
    async (_label, chromosome, position, end, ref, alt, message) => {
      const wrapper = await mountPage();
      await wrapper.get("#beacon-chromosome").setValue(chromosome);
      await wrapper.get("#beacon-position").setValue(position);
      await wrapper.get("#beacon-end").setValue(end);
      await wrapper.get("#beacon-reference").setValue(ref);
      await wrapper.get("#beacon-alternate").setValue(alt);

      await ask(wrapper);

      expect(seen).toEqual([]);
      expect(wrapper.get("#beacon-error").text()).toContain(message);
    }
  );

  it.each([
    ["the last position of chromosome 19", "58617616", "", "T", "C"],
    ["an end at the last position", "100", "58617616", "", ""],
  ])("accepts %s", async (_label, position, end, ref, alt) => {
    const wrapper = await mountPage();
    await wrapper.get("#beacon-chromosome").setValue("19");
    await wrapper.get("#beacon-position").setValue(position);
    await wrapper.get("#beacon-end").setValue(end);
    await wrapper.get("#beacon-reference").setValue(ref);
    await wrapper.get("#beacon-alternate").setValue(alt);

    await ask(wrapper);

    expect(seen).toHaveLength(1);
  });

  it("names the first column a dataset or a registry, because a question without variant or filters counts the registry", async () => {
    const wrapper = await mountPage();

    await ask(wrapper);

    expect(
      wrapper.findAll("#beacon-result thead th").map((cell) => cell.text())
    ).toEqual(["Dataset or registry", "Count"]);
  });

  it("answers yes or no when asked to, and says what the Exists right gives", async () => {
    beaconAnswer = () => ({
      meta: { returnedGranularity: "boolean" },
      responseSummary: { exists: true },
    });
    const wrapper = await mountPage();
    expect(wrapper.get("#beacon-granularity-note").text()).toContain(
      "With the Exists right you only get yes or no."
    );
    await wrapper.get("#beacon-granularity-boolean").setValue(true);
    await fillVariant(wrapper);

    await ask(wrapper);

    expect(seen[0]!.search).toBe(
      "?requestedGranularity=boolean&referenceName=19&start=44908683&referenceBases=T&alternateBases=C"
    );
    expect(wrapper.get("#beacon-exists").text()).toBe(
      "Yes, at least one match."
    );
    expect(wrapper.find("#beacon-result").exists()).toBe(false);

    beaconAnswer = () => ({
      meta: { returnedGranularity: "boolean" },
      responseSummary: { exists: false },
    });
    await ask(wrapper);

    expect(wrapper.get("#beacon-exists").text()).toBe("No match.");
  });

  it("says that a registry without Variant observations cannot answer, and shows no form", async () => {
    const wrapper = await mountPage(TABLES_WITHOUT_VARIANTS);

    expect(wrapper.get("#beacon-unavailable").text()).toContain(
      "cannot answer Beacon count questions"
    );
    expect(wrapper.find("#beacon-ask").exists()).toBe(false);
    expect(seen).toEqual([]);
  });

  it("does not say that the table is missing when the schema request fails", async () => {
    tablesFail = true;
    const wrapper = await mountPage();

    expect(wrapper.get("#beacon-no-access").text()).toContain(
      "You may need to sign in or ask for access."
    );
    expect(wrapper.find("#beacon-unavailable").exists()).toBe(false);
    expect(wrapper.find("#beacon-ask").exists()).toBe(false);
  });

  it("does not say that the table is missing for a user without a role", async () => {
    roles = [];
    const wrapper = await mountPage();

    expect(wrapper.get("#beacon-no-access").text()).toContain(
      "You may need to sign in or ask for access."
    );
    expect(wrapper.find("#beacon-unavailable").exists()).toBe(false);
  });

  it("submits the question through the form with one button", async () => {
    const wrapper = await mountPage();

    const button = wrapper.get("form #beacon-ask").element as HTMLButtonElement;
    expect(button.type).toBe("submit");
    await wrapper.get("form").trigger("submit");
    await flushPromises();
    expect(seen).toHaveLength(1);
  });

  it("keeps the status region in the page before any question and gives the radios names", async () => {
    const wrapper = await mountPage();

    expect(wrapper.find('[role="status"]').exists()).toBe(true);
    const names = ["individuals", "biosamples"].map((entry) =>
      wrapper.get(`#beacon-entry-${entry}`).attributes("name")
    );
    expect(names[0]).toBeTruthy();
    expect(names[0]).toBe(names[1]);
    const grains = ["count", "boolean"].map((grain) =>
      wrapper.get(`#beacon-granularity-${grain}`).attributes("name")
    );
    expect(grains[0]).toBeTruthy();
    expect(grains[0]).toBe(grains[1]);
    expect(names[0]).not.toBe(grains[0]);
  });

  it("marks the header cells of the table with their scope", async () => {
    const wrapper = await mountPage();

    await ask(wrapper);

    expect(
      wrapper
        .findAll("#beacon-result thead th")
        .map((cell) => cell.attributes("scope"))
    ).toEqual(["col", "col"]);
    expect(wrapper.get("#beacon-result tbody th").attributes("scope")).toBe(
      "row"
    );
  });

  it("asks every request relative to the site root, not to the page", async () => {
    const wrapper = await mountPage();
    await ask(wrapper);

    const asked = [
      ...useFetchCalls,
      ...calls.filter((call) => call.url.includes("/api/beacon/individuals")),
    ];
    expect(asked.map((call) => call.url)).toEqual([
      "/vcfdemo/graphql",
      expect.stringContaining("/vcfdemo/api/beacon/individuals?"),
    ]);
    expect(asked.map((call) => call.baseURL)).toEqual(["/", "/"]);
  });
});
