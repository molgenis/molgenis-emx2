import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import CubeDashboards from "../../../../app/components/cube/CubeDashboards.vue";

type Props = InstanceType<typeof CubeDashboards>["$props"];

const mounted: VueWrapper[] = [];

function mountBar(over: Partial<Props> = {}) {
  const props: Props = {
    names: ["Funding", "Overview", "Sites"],
    scopes: {},
    opened: null,
    role: null,
    changed: false,
    canManage: true,
    roles: ["Viewer", "Editor", "Manager"],
    losing: 0,
    message: null,
    open: vi.fn(),
    save: vi.fn(async () => {}),
    saveAs: vi.fn(async () => null),
    rename: vi.fn(async () => null),
    remove: vi.fn(async () => {}),
    ...over,
  };
  const wrapper = mount(CubeDashboards, { props, attachTo: document.body });
  mounted.push(wrapper);
  return { wrapper, props };
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const settle = async () => {
  for (let i = 0; i < 4; i++) await flushPromises();
};

const click = async (element: Element | undefined | null) => {
  if (!element) throw new Error("click: element not found");
  element.dispatchEvent(new MouseEvent("click", { bubbles: true }));
  await settle();
};

const button = (wrapper: VueWrapper, label: string) =>
  wrapper.findAll("button").find((entry) => entry.text() === label)?.element;

const buttons = (wrapper: VueWrapper) =>
  wrapper.findAll("button").map((entry) => entry.text());

const select = (wrapper: VueWrapper) =>
  wrapper.find<HTMLElement>("#cube-page-dashboard");

const pick = async (name: string) => {
  const option = [
    ...document.querySelectorAll<HTMLElement>(
      "#listbox-cube-page-dashboard-options li"
    ),
  ].find((entry) => entry.textContent?.trim() === name);
  await click(option);
};

const nameField = () =>
  document.querySelector<HTMLInputElement>("#cube-dashboard-name")!;

const type = async (value: string) => {
  nameField().value = value;
  nameField().dispatchEvent(new Event("input", { bubbles: true }));
  await settle();
};

const MANAGE_BUTTONS = ["Save", "Save as", "Rename", "Delete"];

describe("the Dashboard select", () => {
  it("is a labelled select that lists the saved dashboards by name", () => {
    const { wrapper } = mountBar();
    expect(select(wrapper).attributes("role")).toBe("combobox");
    expect(wrapper.find('label[for="cube-page-dashboard"]').text()).toBe(
      "Dashboard"
    );
    expect(
      wrapper
        .findAll("#listbox-cube-page-dashboard-options li")
        .map((entry) => entry.text())
    ).toEqual(["Funding", "Overview", "Sites"]);
  });

  it("shows the opened name, with (changed) only when the state differs", async () => {
    const { wrapper } = mountBar({ opened: "Overview" });
    expect(select(wrapper).text()).toBe("Overview");
    await wrapper.setProps({ changed: true });
    expect(select(wrapper).text()).toBe("Overview (changed)");
  });

  it("shows the role of a dashboard in the list, and the changed mark in place of it when the state differs", async () => {
    const { wrapper } = mountBar({
      names: ["Board", "Overview"],
      scopes: { Board: "Owner" },
      opened: "Board",
    });
    expect(
      wrapper
        .findAll("#listbox-cube-page-dashboard-options li")
        .map((entry) => entry.text())
    ).toEqual(["Board (Owner)", "Overview"]);
    expect(select(wrapper).text()).toBe("Board (Owner)");
    await wrapper.setProps({ changed: true });
    expect(select(wrapper).text()).toBe("Board (changed)");
  });

  it("says when nothing is saved yet", () => {
    const { wrapper } = mountBar({ names: [] });
    expect(select(wrapper).text()).toContain("No saved dashboards");
  });
});

describe("the row of the saved dashboards", () => {
  it("lays out as its own wrapping row, with the form and the confirms in DOM order under it", async () => {
    const { wrapper } = mountBar({ opened: "Overview", losing: 1 });
    await click(button(wrapper, "Save as"));
    expect(wrapper.element.classList.contains("contents")).toBe(false);
    expect(wrapper.classes()).toEqual(
      expect.arrayContaining(["flex", "flex-wrap"])
    );
    const controls = wrapper.find("#cube-page-dashboard").element;
    const after = (id: string) => {
      const found = wrapper.find(`#${id}`);
      expect(found.classes()).not.toContain("order-last");
      expect(
        controls.compareDocumentPosition(found.element) &
          Node.DOCUMENT_POSITION_FOLLOWING
      ).toBeTruthy();
    };
    after("cube-dashboard-form");
    await pick("Sites");
    after("cube-dashboard-replace");
    await click(button(wrapper, "Keep my panels"));
    await click(button(wrapper, "Delete"));
    after("cube-dashboard-delete");
  });
});

describe("who sees Save, Save as, Rename and Delete", () => {
  it("shows all four to a user who may manage, and keeps the select", () => {
    const { wrapper } = mountBar({ canManage: true });
    expect(buttons(wrapper)).toEqual(expect.arrayContaining(MANAGE_BUTTONS));
  });

  it("shows none of them to any other user, and keeps the select", () => {
    const { wrapper } = mountBar({ canManage: false });
    MANAGE_BUTTONS.forEach((label) =>
      expect(buttons(wrapper)).not.toContain(label)
    );
    expect(select(wrapper).exists()).toBe(true);
  });

  it("offers Rename and Delete only for an opened dashboard", async () => {
    const { wrapper } = mountBar();
    expect(button(wrapper, "Rename")).toHaveProperty("disabled", true);
    expect(button(wrapper, "Delete")).toHaveProperty("disabled", true);
    await wrapper.setProps({ opened: "Overview" });
    expect(button(wrapper, "Rename")).toHaveProperty("disabled", false);
    expect(button(wrapper, "Delete")).toHaveProperty("disabled", false);
  });
});

describe("opening a saved dashboard", () => {
  it("opens a pick at once when no panels would be lost", async () => {
    const { wrapper, props } = mountBar({ losing: 0 });
    await pick("Sites");
    expect(props.open).toHaveBeenCalledWith("Sites");
    expect(wrapper.find("#cube-dashboard-replace").exists()).toBe(false);
  });

  it("asks on the page before it replaces panels, and opens nothing yet", async () => {
    const { wrapper, props } = mountBar({ losing: 2 });
    await pick("Sites");
    const ask = wrapper.find("#cube-dashboard-replace");
    expect(ask.attributes("role")).toBe("group");
    expect(ask.text()).toContain("Sites");
    expect(ask.text()).toContain("2 panels");
    expect(props.open).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(button(wrapper, "Open dashboard"));
  });

  it("opens the pick when the user agrees, and moves focus back to the select", async () => {
    const { wrapper, props } = mountBar({ losing: 1 });
    await pick("Sites");
    await click(button(wrapper, "Open dashboard"));
    expect(props.open).toHaveBeenCalledWith("Sites");
    expect(wrapper.find("#cube-dashboard-replace").exists()).toBe(false);
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("keeps the panels when the user declines", async () => {
    const { wrapper, props } = mountBar({ losing: 1 });
    await pick("Sites");
    await click(button(wrapper, "Keep my panels"));
    expect(props.open).not.toHaveBeenCalled();
    expect(wrapper.find("#cube-dashboard-replace").exists()).toBe(false);
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("does nothing when the opened dashboard is picked again", async () => {
    const { props } = mountBar({ opened: "Overview", losing: 1 });
    await pick("Overview");
    expect(props.open).not.toHaveBeenCalled();
  });
});

describe("saving", () => {
  it("overwrites the opened dashboard with Save, and moves focus back to the select", async () => {
    const { wrapper, props } = mountBar({ opened: "Overview", changed: true });
    await click(button(wrapper, "Save"));
    expect(props.save).toHaveBeenCalledTimes(1);
    expect(wrapper.find("#cube-dashboard-form").exists()).toBe(false);
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("acts as Save as when no dashboard is opened", async () => {
    const { wrapper, props } = mountBar({ opened: null });
    await click(button(wrapper, "Save"));
    expect(props.save).not.toHaveBeenCalled();
    expect(wrapper.find("#cube-dashboard-form").exists()).toBe(true);
  });

  it("opens an inline form with a name field, a Visible to select, Save and Cancel", async () => {
    const { wrapper } = mountBar();
    await click(button(wrapper, "Save as"));
    const form = wrapper.find("#cube-dashboard-form");
    expect(form.attributes("role")).toBe("group");
    expect(wrapper.find('label[for="cube-dashboard-name"]').text()).toBe(
      "Name"
    );
    expect(document.activeElement).toBe(nameField());
    expect(wrapper.find('label[for="cube-dashboard-role"]').text()).toBe(
      "Visible to"
    );
    expect(
      wrapper
        .findAll("#listbox-cube-dashboard-role-options li")
        .map((entry) => entry.text())
    ).toEqual(["Everyone", "Viewer", "Editor", "Manager"]);
    expect(form.findAll("button").map((entry) => entry.text())).toEqual(
      expect.arrayContaining(["Save", "Cancel"])
    );
  });

  it("sends the name and the chosen role, then closes and moves focus to the select", async () => {
    const { wrapper, props } = mountBar();
    await click(button(wrapper, "Save as"));
    await type("Funding overview");
    await click(
      [
        ...document.querySelectorAll<HTMLElement>(
          "#listbox-cube-dashboard-role-options li"
        ),
      ].find((entry) => entry.textContent?.trim() === "Manager")
    );
    await click(
      wrapper
        .find("#cube-dashboard-form")
        .findAll("button")
        .find((entry) => entry.text() === "Save")?.element
    );
    expect(props.saveAs).toHaveBeenCalledWith({
      name: "Funding overview",
      role: "Manager",
    });
    expect(wrapper.find("#cube-dashboard-form").exists()).toBe(false);
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("shows a refusal at the name field, keeps the form open and keeps focus in the field", async () => {
    const { wrapper } = mountBar({
      saveAs: vi.fn(async () => "A dashboard named Sites already exists."),
    });
    await click(button(wrapper, "Save as"));
    await type("sites");
    await click(
      wrapper
        .find("#cube-dashboard-form")
        .findAll("button")
        .find((entry) => entry.text() === "Save")?.element
    );
    const field = wrapper.find("#cube-dashboard-name");
    const error = wrapper.find("#cube-dashboard-name-error");
    expect(error.text()).toBe("A dashboard named Sites already exists.");
    expect(field.attributes("aria-describedby")).toBe(error.attributes("id"));
    expect(field.attributes("aria-invalid")).toBe("true");
    expect(wrapper.find("#cube-dashboard-form").exists()).toBe(true);
    expect(document.activeElement).toBe(nameField());
  });

  it("closes the form on Cancel without sending, and moves focus to the select", async () => {
    const { wrapper, props } = mountBar();
    await click(button(wrapper, "Save as"));
    await click(button(wrapper, "Cancel"));
    expect(props.saveAs).not.toHaveBeenCalled();
    expect(wrapper.find("#cube-dashboard-form").exists()).toBe(false);
    expect(document.activeElement).toBe(select(wrapper).element);
  });
});

describe("renaming and re-scoping", () => {
  it("opens the same form with the current name and role, and sends the new ones", async () => {
    const { wrapper, props } = mountBar({
      opened: "Overview",
      role: "Viewer",
    });
    await click(button(wrapper, "Rename"));
    expect(nameField().value).toBe("Overview");
    expect(wrapper.find("#cube-dashboard-role").text()).toContain("Viewer");
    await type("Summary");
    await click(
      wrapper
        .find("#cube-dashboard-form")
        .findAll("button")
        .find((entry) => entry.text() === "Save")?.element
    );
    expect(props.rename).toHaveBeenCalledWith({
      name: "Summary",
      role: "Viewer",
    });
    expect(props.saveAs).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(select(wrapper).element);
  });
});

describe("deleting", () => {
  it("asks on the page, with no browser dialog, and deletes nothing yet", async () => {
    const confirm = vi.fn();
    vi.stubGlobal("confirm", confirm);
    const { wrapper, props } = mountBar({ opened: "Overview" });
    await click(button(wrapper, "Delete"));
    const ask = wrapper.find("#cube-dashboard-delete");
    expect(ask.attributes("role")).toBe("group");
    expect(ask.text()).toContain("Overview");
    expect(props.remove).not.toHaveBeenCalled();
    expect(confirm).not.toHaveBeenCalled();
    vi.unstubAllGlobals();
  });

  it("deletes when the user agrees, and moves focus back to the select", async () => {
    const { wrapper, props } = mountBar({ opened: "Overview" });
    await click(button(wrapper, "Delete"));
    await click(button(wrapper, "Delete dashboard"));
    expect(props.remove).toHaveBeenCalledTimes(1);
    expect(wrapper.find("#cube-dashboard-delete").exists()).toBe(false);
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("keeps the dashboard when the user declines", async () => {
    const { wrapper, props } = mountBar({ opened: "Overview" });
    await click(button(wrapper, "Delete"));
    await click(button(wrapper, "Keep dashboard"));
    expect(props.remove).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(select(wrapper).element);
  });
});

describe("while a write runs", () => {
  const slow = () => {
    let finish = () => {};
    const fn = vi.fn(() => new Promise<void>((done) => (finish = done)));
    return { fn, finish: () => finish() };
  };
  const disabled = (wrapper: VueWrapper, label: string) =>
    (button(wrapper, label) as HTMLButtonElement).disabled;

  it("sends one write for a double click on Save, disables the buttons, and frees them after", async () => {
    const { fn, finish } = slow();
    const { wrapper } = mountBar({ opened: "Overview", save: fn });
    await click(button(wrapper, "Save"));
    await click(button(wrapper, "Save"));
    expect(fn).toHaveBeenCalledTimes(1);
    for (const label of ["Save", "Save as", "Rename", "Delete"]) {
      expect(disabled(wrapper, label)).toBe(true);
    }
    finish();
    await settle();
    expect(disabled(wrapper, "Save")).toBe(false);
    expect(disabled(wrapper, "Rename")).toBe(false);
  });

  it("sends one write for a double click on the form's Save, and frees it after a refusal", async () => {
    let finish = (_: string | null) => {};
    const saveAs = vi.fn(
      () => new Promise<string | null>((done) => (finish = done))
    );
    const { wrapper } = mountBar({ saveAs });
    await click(button(wrapper, "Save as"));
    await type("Funding");
    const formSave = () =>
      wrapper
        .find("#cube-dashboard-form")
        .findAll("button")
        .find((entry) => entry.text() === "Save")!.element as HTMLButtonElement;
    await click(formSave());
    await click(formSave());
    expect(saveAs).toHaveBeenCalledTimes(1);
    expect(formSave().disabled).toBe(true);
    finish("Taken");
    await settle();
    expect(formSave().disabled).toBe(false);
  });

  it("sends one delete for a double click on the confirm", async () => {
    const { fn, finish } = slow();
    const { wrapper } = mountBar({ opened: "Overview", remove: fn });
    await click(button(wrapper, "Delete"));
    await click(button(wrapper, "Delete dashboard"));
    await click(button(wrapper, "Delete dashboard"));
    expect(fn).toHaveBeenCalledTimes(1);
    finish();
    await settle();
  });
});

describe("focus when the select is disabled", () => {
  it("moves to Save as after the only dashboard is deleted", async () => {
    let wrapper!: VueWrapper;
    const mount_ = mountBar({
      names: ["Overview"],
      opened: "Overview",
      remove: vi.fn(async () => {
        await wrapper.setProps({ names: [], opened: null });
      }),
    });
    wrapper = mount_.wrapper;
    await click(button(wrapper, "Delete"));
    await click(button(wrapper, "Delete dashboard"));
    expect(document.activeElement).toBe(button(wrapper, "Save as"));
  });

  it("moves to Save as when Cancel closes the form and nothing is saved yet", async () => {
    const { wrapper } = mountBar({ names: [] });
    await click(button(wrapper, "Save as"));
    await click(button(wrapper, "Cancel"));
    expect(document.activeElement).toBe(button(wrapper, "Save as"));
  });
});

describe("a message from a failed write or an unknown name", () => {
  it("shows on the page", () => {
    const { wrapper } = mountBar({ message: "No saved dashboard named Gone" });
    expect(wrapper.find('[role="status"]').text()).toContain(
      "No saved dashboard named Gone"
    );
  });
});
