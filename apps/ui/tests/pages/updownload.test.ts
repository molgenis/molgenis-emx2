import {
  enableAutoUnmount,
  flushPromises,
  type VueWrapper,
} from "@vue/test-utils";
import { mountSuspended, registerEndpoint } from "@nuxt/test-utils/runtime";
import {
  getRequestURL,
  readBody,
  readRawBody,
  setResponseHeader,
  setResponseStatus,
  type H3Event,
} from "h3";
import { clearNuxtData } from "nuxt/app";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import UpDownload from "../../app/pages/[schema]/updownload.vue";

const TABLES_WITH_VARIANTS = [
  { id: "Individuals", label: "Individuals", tableType: "DATA" },
  {
    id: "VariantObservations",
    label: "Variant observations",
    tableType: "DATA",
  },
];
const TABLES_WITHOUT_VARIANTS = [TABLES_WITH_VARIANTS[0]];

const GZIP_BYTES = new Uint8Array([0x1f, 0x8b, 0x08, 0x00, 0xff, 0xfe, 0x80]);

const realFetch = globalThis.$fetch;
let sentFiles: File[] = [];

function completedTask(description: string, status = "COMPLETED") {
  return { id: "task1", description, status, subTasks: [] };
}

interface SeenRequest {
  search: string;
  method: string;
  body: Uint8Array;
}

let tables = TABLES_WITH_VARIANTS;
let seen: SeenRequest[] = [];
let task = completedTask("Added 1, updated 0 and skipped 0 observed variants");
let vcfAnswer: (event: H3Event) => unknown | Promise<unknown>;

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
    return {
      data: { _settings: [{ key: "isOidcEnabled", value: "false" }] },
    };
  }
  if (query.includes("_tasks")) {
    return { data: { _tasks: [task] } };
  }
  if (query.includes("tables")) {
    return { data: { _schema: { id: "vcfdemo", label: "vcfdemo", tables } } };
  }
  return {
    data: {
      _session: {
        admin: false,
        roles: ["Editor"],
        tablePermissions: [
          {
            name: "Variant observations",
            id: "VariantObservations",
            canView: true,
            canInsert: true,
            canUpdate: true,
            canDelete: false,
            isRowLevel: false,
          },
        ],
      },
    },
  };
});

registerEndpoint("/vcfdemo/api/vcf", {
  method: "POST",
  handler: async (event) => {
    seen.push({
      search: getRequestURL(event).search,
      method: event.method,
      body: new Uint8Array((await readRawBody(event, false)) ?? []),
    });
    return vcfAnswer(event);
  },
});

async function mountPage(schemaTables = TABLES_WITH_VARIANTS) {
  tables = schemaTables;
  clearNuxtData();
  const wrapper = await mountSuspended(UpDownload, {
    route: "/vcfdemo/updownload",
    attachTo: document.body,
  });
  await flushPromises();
  return wrapper;
}

async function chooseFile(wrapper: VueWrapper, file: File) {
  const input = wrapper.get("#updownload-file-file-input");
  Object.defineProperty(input.element, "files", {
    value: Object.assign([file], { item: () => file }),
    configurable: true,
  });
  await input.trigger("input");
}

function message(id: string): HTMLElement | null {
  return document.body.querySelector(`[aria-labelledby="${id}-state-context"]`);
}

function importButton(wrapper: VueWrapper) {
  return wrapper.findAll("button").find((button) => button.text() === "Import");
}

async function importFile(wrapper: VueWrapper) {
  await importButton(wrapper)!.trigger("click");
  await vi.waitFor(() => expect(message("import-finished")).not.toBeNull(), {
    timeout: 5000,
  });
  await flushPromises();
}

const vcfFile = (name = "demo.vcf") => new File([GZIP_BYTES], name);

enableAutoUnmount(afterEach);

describe("Up/Download page, VCF files", () => {
  beforeEach(() => {
    seen = [];
    sentFiles = [];
    vi.stubGlobal(
      "$fetch",
      Object.assign(
        async (url: string, options: Record<string, unknown> = {}) => {
          if (options.body instanceof File) {
            sentFiles.push(options.body);
            const bytes = new Uint8Array(await options.body.arrayBuffer());
            return realFetch(url, { ...options, body: bytes });
          }
          return realFetch(url, options);
        },
        realFetch
      )
    );
    vi.spyOn(URL, "createObjectURL").mockReturnValue("blob:selected-file");
    task = completedTask("Added 1, updated 0 and skipped 0 observed variants");
    vcfAnswer = () => ({ id: "task1" });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it.each(["demo.vcf", "DEMO.VCF", "demo.vcf.gz", "Demo.Vcf.GZ"])(
    "sends %s as the raw file to the vcf endpoint",
    async (name) => {
      const wrapper = await mountPage();
      await chooseFile(wrapper, vcfFile(name));

      await importFile(wrapper);

      expect(seen).toHaveLength(1);
      expect(sentFiles.map((sent) => sent.name)).toEqual([name]);
      expect(seen[0]!.method).toBe("POST");
      expect(seen[0]!.search).toBe("?async=true");
      expect(Array.from(seen[0]!.body)).toEqual(Array.from(GZIP_BYTES));
    }
  );

  it("offers the genome build box and the experiment field only for a vcf file", async () => {
    const wrapper = await mountPage();
    expect(wrapper.find("#vcf-grch38").exists()).toBe(false);

    await chooseFile(wrapper, new File(["a,b"], "data.csv"));
    expect(wrapper.find("#vcf-grch38").exists()).toBe(false);
    expect(wrapper.find("#vcf-experiment").exists()).toBe(false);

    await chooseFile(wrapper, vcfFile());
    expect(wrapper.get('label[for="vcf-grch38"]').text()).toContain("GRCh38");
    expect(wrapper.get("#vcf-grch38").attributes("type")).toBe("checkbox");
    expect(wrapper.get('label[for="vcf-experiment"]').text()).toContain(
      "Experiment"
    );
    expect(wrapper.get("#vcf-experiment").attributes("type")).toBe("text");
  });

  it("sends the genome build and the encoded experiment, then resets both", async () => {
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile("demo.vcf.gz"));
    await wrapper.get("#vcf-grch38").setValue(true);
    await wrapper.get("#vcf-experiment").setValue("exp 1/é&x");

    await importFile(wrapper);

    expect(seen[0]!.search).toBe(
      "?async=true&assembly=GRCh38&experiment=exp%201%2F%C3%A9%26x"
    );

    await chooseFile(wrapper, vcfFile());
    expect(
      (wrapper.get("#vcf-grch38").element as HTMLInputElement).checked
    ).toBe(false);
    expect(
      (wrapper.get("#vcf-experiment").element as HTMLInputElement).value
    ).toBe("");
  });

  it("names vcf as a format and accepts vcf only when the schema has Variant observations", async () => {
    const withTable = await mountPage();
    expect(withTable.text()).toContain("excel, csv, zip, json, yaml or vcf");
    withTable.unmount();

    const without = await mountPage(TABLES_WITHOUT_VARIANTS);
    expect(without.text()).toContain("excel, csv, zip, json or yaml format");
    expect(without.text()).not.toMatch(/\bvcf\b/);

    await chooseFile(without, vcfFile());
    expect(without.find("#vcf-grch38").exists()).toBe(false);
    await importButton(without)!.trigger("click");
    await flushPromises();

    expect(seen).toHaveLength(0);
    expect(message("updownload-file-error")!.textContent).toContain(
      "Files with extension 'vcf' cannot be imported"
    );
  });

  it("keeps the unsupported message for a gz file that is not vcf.gz", async () => {
    const wrapper = await mountPage();
    await chooseFile(wrapper, new File([GZIP_BYTES], "demo.csv.gz"));

    await importButton(wrapper)!.trigger("click");
    await flushPromises();

    expect(seen).toHaveLength(0);
    expect(message("updownload-file-error")!.textContent).toContain(
      "Files with extension 'gz' cannot be imported"
    );
  });

  it("clears the chosen file when a load starts and keeps Import disabled for the next file", async () => {
    let finish: (answer: unknown) => void = () => {};
    vcfAnswer = () => new Promise((resolve) => (finish = resolve));
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    await importButton(wrapper)!.trigger("click");
    await vi.waitFor(() => expect(seen).toHaveLength(1));

    expect(wrapper.find('[data-elem="current-value-btn"]').exists()).toBe(
      false
    );
    expect(importButton(wrapper)).toBeUndefined();

    await chooseFile(wrapper, vcfFile("other.vcf"));
    expect(importButton(wrapper)!.attributes("disabled")).toBeDefined();
    await importButton(wrapper)!.trigger("click");
    expect(seen).toHaveLength(1);

    finish({ id: "task1" });
    await vi.waitFor(() =>
      expect(importButton(wrapper)!.attributes("disabled")).toBeUndefined()
    );
  });

  it("shows the description of a task that completes", async () => {
    task = completedTask("Added 12, updated 3 and skipped 1 observed variants");
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    await importFile(wrapper);

    expect(
      document.body.querySelector("#import-progress")!.textContent
    ).toContain("Added 12, updated 3 and skipped 1 observed variants");
    expect(message("import-finished")!.textContent).toContain("completed");
  });

  it("shows the reason of a task that ends in error", async () => {
    task = completedTask(
      "Experiment NoSuchExperiment is not an experiment of sample S1",
      "ERROR"
    );
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    await importFile(wrapper);

    expect(
      document.body.querySelector("#import-progress")!.textContent
    ).toContain(
      "Experiment NoSuchExperiment is not an experiment of sample S1"
    );
    expect(message("import-finished")!.textContent).toContain("failed");
  });

  it("shows the reason of a refusal", async () => {
    vcfAnswer = (event) => {
      setResponseStatus(event, 400);
      return { errors: [{ message: "Sample 'S9' is unknown in this schema" }] };
    };
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    await importFile(wrapper);

    expect(message("import-progress-error")!.textContent).toContain(
      "Sample 'S9' is unknown in this schema"
    );
    expect(message("import-progress-success")).toBeNull();
    expect(message("import-finished")!.textContent).toContain("failed");
  });

  it("ties the help text to the genome build box", async () => {
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    const helpId = wrapper.get("#vcf-grch38").attributes("aria-describedby");
    expect(wrapper.get(`#${helpId}`).text()).toContain(
      "file header does not say so"
    );
  });

  it("puts the genome build box and the experiment field before the Import button", async () => {
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    const button = importButton(wrapper)!.element;
    for (const id of ["#vcf-grch38", "#vcf-experiment"]) {
      const control = wrapper.get(id).element;
      expect(
        control.compareDocumentPosition(button) &
          Node.DOCUMENT_POSITION_FOLLOWING
      ).toBeTruthy();
    }
  });
});
