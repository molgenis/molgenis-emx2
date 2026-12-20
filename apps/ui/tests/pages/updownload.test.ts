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
  { id: "ObservedVariants", label: "Observed variants", tableType: "DATA" },
];
const TABLES_WITHOUT_VARIANTS = [TABLES_WITH_VARIANTS[0]];

const GZIP_BYTES = new Uint8Array([0x1f, 0x8b, 0x08, 0x00, 0xff, 0xfe, 0x80]);
const NO_ANSWER =
  "The server did not send a readable answer, so the load may still be running. Do not load this file again yet: two loads at the same time make duplicates. First check the table Observed variants. When no more rows are added, you can safely load the file again.";

const realFetch = globalThis.$fetch;
let sentFiles: File[] = [];

interface SeenRequest {
  search: string;
  method: string;
  body: Uint8Array;
}

let tables = TABLES_WITH_VARIANTS;
let seen: SeenRequest[] = [];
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
            name: "Observed variants",
            id: "ObservedVariants",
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
  await vi.waitFor(() => expect(message("import-finished")).not.toBeNull());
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
    vcfAnswer = () => ({ message: "Added 1, updated 0 and skipped 0" });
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
      expect(seen[0]!.search).toBe("");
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
      "?assembly=GRCh38&experiment=exp%201%2F%C3%A9%26x"
    );

    await chooseFile(wrapper, vcfFile());
    expect(
      (wrapper.get("#vcf-grch38").element as HTMLInputElement).checked
    ).toBe(false);
    expect(
      (wrapper.get("#vcf-experiment").element as HTMLInputElement).value
    ).toBe("");
  });

  it("names vcf as a format and accepts vcf only when the schema has Observed variants", async () => {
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

  it("disables the Import button while a load runs", async () => {
    let finish: (answer: unknown) => void = () => {};
    vcfAnswer = () => new Promise((resolve) => (finish = resolve));
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());
    expect(importButton(wrapper)!.attributes("disabled")).toBeUndefined();

    await importButton(wrapper)!.trigger("click");
    await vi.waitFor(() => expect(seen).toHaveLength(1));

    expect(importButton(wrapper)!.attributes("disabled")).toBeDefined();
    await importButton(wrapper)!.trigger("click");
    expect(seen).toHaveLength(1);

    finish({ message: "Added 1, updated 0 and skipped 0" });
    await vi.waitFor(() => expect(importButton(wrapper)).toBeUndefined());
    expect(importButton(wrapper)).toBeUndefined();
  });

  it("shows the message of the answer", async () => {
    vcfAnswer = () => ({
      message: "Added 12, updated 3 and skipped 1 observed variants",
      added: 12,
      updated: 3,
      skipped: 1,
    });
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    await importFile(wrapper);

    expect(message("import-progress-success")!.textContent).toContain(
      "Added 12, updated 3 and skipped 1 observed variants"
    );
    expect(message("import-progress-error")).toBeNull();
    expect(message("import-finished")!.textContent).toContain("completed");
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

  it("says the load may still run when the answer is not json", async () => {
    vcfAnswer = (event) => {
      setResponseStatus(event, 504);
      setResponseHeader(event, "Content-Type", "text/html");
      return "<html><body>504 Gateway Time-out</body></html>";
    };
    const wrapper = await mountPage();
    await chooseFile(wrapper, vcfFile());

    await importFile(wrapper);

    expect(message("import-progress-error")!.textContent).toContain(NO_ANSWER);
  });
});
