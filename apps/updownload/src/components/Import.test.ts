import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { request } from "graphql-request";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { defineComponent, h } from "vue";
import Import from "./Import.vue";

vi.mock("graphql-request", () => ({ request: vi.fn() }));

const TaskStub = defineComponent({
  props: { taskId: { type: String, required: true } },
  emits: ["taskUpdated"],
  mounted() {
    this.$emit("taskUpdated", { status: "COMPLETED" });
  },
  render() {
    return h("span", { id: "task-stub" }, this.taskId);
  },
});

const MolgenisStub = defineComponent({
  emits: ["update:modelValue"],
  mounted() {
    this.$emit("update:modelValue", { roles: ["Editor"] });
  },
  render() {
    return h("div", this.$slots.default?.());
  },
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

const GZIP_BYTES = new Uint8Array([0x1f, 0x8b, 0x08, 0x00, 0xff, 0xfe, 0x80]);

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

async function mountImport(
  tables = TABLES_WITH_VARIANTS,
  schemaAnswer: unknown = { _schema: { id: "vcfdemo", tables } }
) {
  vi.mocked(request).mockResolvedValue(schemaAnswer);
  const wrapper = mount(Import, {
    attachTo: document.body,
    global: { stubs: { Molgenis: MolgenisStub, Task: TaskStub } },
  });
  await flushPromises();
  return wrapper;
}

async function chooseFile(wrapper: VueWrapper, file: File) {
  const input = wrapper.find('input[type="file"]');
  Object.defineProperty(input.element, "files", {
    value: [file],
    configurable: true,
  });
  await input.trigger("change");
}

function importButton(wrapper: VueWrapper) {
  return wrapper.findAll("button").find((button) => button.text() === "Import");
}

const vcfFile = (name = "demo.vcf") =>
  new File([GZIP_BYTES], name, { type: "" });

describe("Import", () => {
  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
  });

  afterEach(() => {
    document.body.innerHTML = "";
    vi.unstubAllGlobals();
    vi.resetAllMocks();
  });

  it.each(["demo.vcf", "DEMO.VCF", "demo.vcf.gz", "Demo.Vcf.GZ"])(
    "sends %s as the raw file to the vcf endpoint",
    async (name) => {
      fetchMock.mockResolvedValue(jsonResponse({ id: "task1" }));
      const wrapper = await mountImport();
      const file = vcfFile(name);
      await chooseFile(wrapper, file);

      await importButton(wrapper)!.trigger("click");
      await flushPromises();

      expect(fetchMock).toHaveBeenCalledTimes(1);
      const [url, options] = fetchMock.mock.calls[0];
      expect(url).toBe("/vcfdemo/api/vcf?async=true");
      expect(options.method).toBe("POST");
      expect(options.body).toBe(file);
    }
  );

  it("offers the genome build box and the experiment field only for a vcf file", async () => {
    const wrapper = await mountImport();
    expect(wrapper.find("#vcf-grch38").exists()).toBe(false);

    await chooseFile(wrapper, new File(["a,b"], "data.csv"));
    expect(wrapper.find("#vcf-grch38").exists()).toBe(false);
    expect(wrapper.find("#vcf-experiment").exists()).toBe(false);

    await chooseFile(wrapper, vcfFile());
    expect(wrapper.find('label[for="vcf-grch38"]').text()).toContain("GRCh38");
    expect(wrapper.find("#vcf-grch38").attributes("type")).toBe("checkbox");
    expect(wrapper.find('label[for="vcf-experiment"]').text()).toContain(
      "Experiment"
    );
    expect(wrapper.find("#vcf-experiment").attributes("type")).toBe("text");
  });

  it("sends the genome build and the encoded experiment, then resets both", async () => {
    fetchMock.mockResolvedValue(jsonResponse({ id: "task1" }));
    const wrapper = await mountImport();
    await chooseFile(wrapper, vcfFile("demo.vcf.gz"));
    await wrapper.find("#vcf-grch38").setValue(true);
    await wrapper.find("#vcf-experiment").setValue("exp 1/é&x");

    await importButton(wrapper)!.trigger("click");
    await flushPromises();

    expect(fetchMock.mock.calls[0][0]).toBe(
      "/vcfdemo/api/vcf?async=true&assembly=GRCh38&experiment=exp%201%2F%C3%A9%26x"
    );

    await wrapper
      .findAll("button")
      .find((button) => button.text() === "Done")!
      .trigger("click");
    await chooseFile(wrapper, vcfFile());
    expect(
      (wrapper.find("#vcf-grch38").element as HTMLInputElement).checked
    ).toBe(false);
    expect(
      (wrapper.find("#vcf-experiment").element as HTMLInputElement).value
    ).toBe("");
  });

  it("names vcf as a format and accepts vcf only when the schema has Variant observations", async () => {
    const withTable = await mountImport();
    expect(withTable.text()).toContain("excel, csv, zip, json, yaml or vcf");

    const without = await mountImport(TABLES_WITHOUT_VARIANTS);
    expect(without.text()).toContain("excel, csv, zip, json or yaml format");
    expect(without.text()).not.toMatch(/\bvcf\b/);

    await chooseFile(without, vcfFile());
    expect(without.find("#vcf-grch38").exists()).toBe(false);
    await importButton(without)!.trigger("click");
    await flushPromises();

    expect(fetchMock).not.toHaveBeenCalled();
    expect(without.text()).toContain("File extension vcf not supported");
  });

  it("keeps the unsupported message for a gz file that is not vcf.gz", async () => {
    const wrapper = await mountImport();
    await chooseFile(wrapper, new File([GZIP_BYTES], "demo.csv.gz"));

    await importButton(wrapper)!.trigger("click");
    await flushPromises();

    expect(fetchMock).not.toHaveBeenCalled();
    expect(wrapper.text()).toContain("File extension gz not supported");
    expect(importButton(wrapper)!.attributes("disabled")).toBeUndefined();
  });

  it("disables the Import button while a load runs", async () => {
    let finish: (response: Response) => void = () => {};
    fetchMock.mockReturnValue(
      new Promise<Response>((resolve) => (finish = resolve))
    );
    const wrapper = await mountImport();
    await chooseFile(wrapper, vcfFile());
    expect(importButton(wrapper)!.attributes("disabled")).toBeUndefined();

    await importButton(wrapper)!.trigger("click");
    await flushPromises();

    expect(importButton(wrapper)!.attributes("disabled")).toBeDefined();
    await importButton(wrapper)!.trigger("click");
    expect(fetchMock).toHaveBeenCalledTimes(1);

    finish(jsonResponse({ id: "task1" }));
    await flushPromises();
    expect(importButton(wrapper)).toBeUndefined();
  });

  it("follows the task that the answer names", async () => {
    fetchMock.mockResolvedValue(jsonResponse({ id: "task-42" }));
    const wrapper = await mountImport();
    await chooseFile(wrapper, vcfFile());

    await importButton(wrapper)!.trigger("click");
    await flushPromises();

    expect(wrapper.get("#task-stub").text()).toBe("task-42");
    expect(wrapper.find(".alert-danger").exists()).toBe(false);
  });

  it("shows the reason of a refusal", async () => {
    fetchMock.mockResolvedValue(
      jsonResponse(
        { errors: [{ message: "Sample 'S9' is unknown in this schema" }] },
        400
      )
    );
    const wrapper = await mountImport();
    await chooseFile(wrapper, vcfFile());

    await importButton(wrapper)!.trigger("click");
    await flushPromises();

    expect(wrapper.find(".alert-danger").text()).toContain(
      "Sample 'S9' is unknown in this schema"
    );
    expect(wrapper.find(".alert-success").exists()).toBe(false);
  });

  it("shows the failure of a request that is rejected", async () => {
    fetchMock.mockRejectedValue(new TypeError("Failed to fetch"));
    const wrapper = await mountImport();
    await chooseFile(wrapper, vcfFile());

    await importButton(wrapper)!.trigger("click");
    await flushPromises();

    expect(wrapper.find(".alert-danger").text()).toContain("Failed to fetch");
  });

  it("shows the file form for a schema without tables", async () => {
    const wrapper = await mountImport(undefined, {
      _schema: { id: "emptyschema", label: "emptyschema" },
    });
    await chooseFile(wrapper, new File(["a,b"], "molgenis.csv"));

    expect(importButton(wrapper)).toBeDefined();
    expect(wrapper.text()).toContain("excel, csv, zip, json or yaml format");
  });

  it("ties the help text to the genome build box", async () => {
    const wrapper = await mountImport();
    await chooseFile(wrapper, vcfFile());

    const helpId = wrapper.get("#vcf-grch38").attributes("aria-describedby");
    expect(wrapper.get(`#${helpId}`).text()).toContain(
      "file header does not say so"
    );
  });

  it("puts the genome build box and the experiment field before the Import button", async () => {
    const wrapper = await mountImport();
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

  it("still loads a csv file as text through the existing route", async () => {
    fetchMock.mockResolvedValue(jsonResponse({ message: "Import done" }));
    const wrapper = await mountImport();
    await chooseFile(wrapper, new File(["id\n1\n"], "Individuals.csv"));

    await importButton(wrapper)!.trigger("click");
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await flushPromises();

    const [url, options] = fetchMock.mock.calls[0];
    expect(url).toBe("/vcfdemo/api/csv?async=true");
    expect(options.body).toBe("id\n1\n");
    expect(options.headers).toEqual({ fileName: "Individuals" });
    expect(wrapper.text()).toContain("Import done");
  });
});
