import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import DashboardSaved from "../../../../app/components/dashboard/DashboardSaved.vue";

type Props = InstanceType<typeof DashboardSaved>["$props"];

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
  const wrapper = mount(DashboardSaved, { props, attachTo: document.body });
  mounted.push(wrapper);
  return { wrapper, props };
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount());
  document.body.innerHTML = "";
});

const settle = async () => {
  for (let i = 0; i < 4; i++) await flushPromises();
  await new Promise((done) => setTimeout(done));
  await flushPromises();
};

const dialog = () => document.querySelector<HTMLElement>('[role="dialog"]');

const inDialog = (label: string) =>
  [...(dialog()?.querySelectorAll("button") ?? [])].find(
    (entry) =>
      entry.textContent?.trim() === label ||
      entry.getAttribute("aria-label") === label
  );

const pressEscape = async () => {
  window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
  await settle();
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
  wrapper.find<HTMLElement>("#dashboard-page-dashboard");

const pick = async (name: string) => {
  const option = [
    ...document.querySelectorAll<HTMLElement>(
      "#listbox-dashboard-page-dashboard-options li"
    ),
  ].find((entry) => entry.textContent?.trim() === name);
  await click(option);
};

const nameField = () =>
  document.querySelector<HTMLInputElement>("#dashboard-name")!;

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
    expect(wrapper.find('label[for="dashboard-page-dashboard"]').text()).toBe(
      "Saved dashboards"
    );
    expect(
      wrapper
        .findAll("#listbox-dashboard-page-dashboard-options li")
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
        .findAll("#listbox-dashboard-page-dashboard-options li")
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
  it("lays out as its own wrapping row", () => {
    const { wrapper } = mountBar({ opened: "Overview", losing: 1 });
    expect(wrapper.element.classList.contains("contents")).toBe(false);
    expect(wrapper.classes()).toEqual(
      expect.arrayContaining(["flex", "flex-wrap"])
    );
    expect(wrapper.html()).not.toContain("order-last");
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
    const { props } = mountBar({ losing: 0 });
    await pick("Sites");
    expect(props.open).toHaveBeenCalledWith("Sites");
    expect(dialog()).toBeNull();
  });

  it("asks in a dialog before it replaces panels, and opens nothing yet", async () => {
    const { props } = mountBar({ losing: 2 });
    await pick("Sites");
    const ask = dialog()!;
    expect(ask.id).toBe("dashboard-replace");
    expect(ask.textContent).toContain("Replace the current panels?");
    expect(ask.textContent).toContain("Sites");
    expect(ask.textContent).toContain("2 panels");
    expect(props.open).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(inDialog("Open dashboard"));
  });

  it("opens the pick when the user agrees, and moves focus back to the select", async () => {
    const { wrapper, props } = mountBar({ losing: 1 });
    await pick("Sites");
    await click(inDialog("Open dashboard"));
    expect(props.open).toHaveBeenCalledWith("Sites");
    expect(dialog()).toBeNull();
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it.each(["Keep my panels", "Close modal", "Escape"])(
    "keeps the panels on %s, and moves focus back to the select",
    async (way) => {
      const { wrapper, props } = mountBar({ losing: 1 });
      await pick("Sites");
      if (way === "Escape") await pressEscape();
      else await click(inDialog(way));
      expect(props.open).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(select(wrapper).element);
    }
  );

  it("does nothing when the opened dashboard is picked again", async () => {
    const { props } = mountBar({ opened: "Overview", losing: 1 });
    await pick("Overview");
    expect(props.open).not.toHaveBeenCalled();
  });
});

describe("saving", () => {
  it("overwrites the opened dashboard with Save at once, with no dialog, and moves focus back to the select", async () => {
    const { wrapper, props } = mountBar({ opened: "Overview", changed: true });
    await click(button(wrapper, "Save"));
    expect(props.save).toHaveBeenCalledTimes(1);
    expect(dialog()).toBeNull();
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("acts as Save as when no dashboard is opened", async () => {
    const { wrapper, props } = mountBar({ opened: null });
    await click(button(wrapper, "Save"));
    expect(props.save).not.toHaveBeenCalled();
    expect(dialog()?.id).toBe("dashboard-form");
  });

  it("opens a dialog with a name field, a Visible to select, Save and Cancel, and focuses the name", async () => {
    const { wrapper } = mountBar();
    await click(button(wrapper, "Save as"));
    const form = dialog()!;
    expect(form.id).toBe("dashboard-form");
    expect(form.getAttribute("aria-modal")).toBe("true");
    expect(form.querySelector("h2")?.textContent).toContain(
      "Save dashboard as"
    );
    expect(
      form.querySelector('label[for="dashboard-name"]')?.textContent
    ).toContain("Name");
    expect(document.activeElement).toBe(nameField());
    expect(form.querySelector('label[for="dashboard-role"]')?.textContent).toBe(
      "Visible to"
    );
    expect(
      [...form.querySelectorAll("#listbox-dashboard-role-options li")].map(
        (entry) => entry.textContent?.trim()
      )
    ).toEqual(["Everyone", "Viewer", "Editor", "Manager"]);
    expect(inDialog("Save")).toBeDefined();
    expect(inDialog("Cancel")).toBeDefined();
  });

  it("sends the name and the chosen role, then closes and moves focus to the select", async () => {
    const { wrapper, props } = mountBar();
    await click(button(wrapper, "Save as"));
    await type("Funding overview");
    await click(
      [
        ...document.querySelectorAll<HTMLElement>(
          "#listbox-dashboard-role-options li"
        ),
      ].find((entry) => entry.textContent?.trim() === "Manager")
    );
    await click(inDialog("Save"));
    expect(props.saveAs).toHaveBeenCalledWith({
      name: "Funding overview",
      role: "Manager",
    });
    expect(dialog()).toBeNull();
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("sends the name when Enter is pressed in the field", async () => {
    const { wrapper, props } = mountBar();
    await click(button(wrapper, "Save as"));
    await type("Funding");
    nameField().dispatchEvent(
      new KeyboardEvent("keydown", { key: "Enter", bubbles: true })
    );
    await settle();
    expect(props.saveAs).toHaveBeenCalledTimes(1);
  });

  it("shows a refusal at the name field inside the dialog, keeps it open and keeps focus in the field", async () => {
    const { wrapper } = mountBar({
      saveAs: vi.fn(async () => "A dashboard named Sites already exists."),
    });
    await click(button(wrapper, "Save as"));
    await type("sites");
    await click(inDialog("Save"));
    const field = nameField();
    const error = document.querySelector("#dashboard-name-error")!;
    expect(error.textContent?.trim()).toBe(
      "A dashboard named Sites already exists."
    );
    expect(field.getAttribute("aria-describedby")).toBe(error.id);
    expect(field.getAttribute("aria-invalid")).toBe("true");
    expect(dialog()?.id).toBe("dashboard-form");
    expect(field.value).toBe("sites");
    expect(document.activeElement).toBe(field);
  });

  it.each(["Cancel", "Close modal", "Escape"])(
    "closes the dialog on %s without sending, and moves focus back to the button that opened it",
    async (way) => {
      const { wrapper, props } = mountBar();
      await click(button(wrapper, "Save as"));
      if (way === "Escape") await pressEscape();
      else await click(inDialog(way));
      expect(props.saveAs).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(button(wrapper, "Save as"));
    }
  );
});

describe("renaming and re-scoping", () => {
  it("opens the same dialog with the current name and role, and sends the new ones", async () => {
    const { wrapper, props } = mountBar({
      opened: "Overview",
      role: "Viewer",
    });
    await click(button(wrapper, "Rename"));
    expect(dialog()!.querySelector("h2")?.textContent).toContain(
      "Rename dashboard"
    );
    expect(nameField().value).toBe("Overview");
    expect(document.querySelector("#dashboard-role")?.textContent).toContain(
      "Viewer"
    );
    await type("Summary");
    await click(inDialog("Save"));
    expect(props.rename).toHaveBeenCalledWith({
      name: "Summary",
      role: "Viewer",
    });
    expect(props.saveAs).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it("shows a saved role that is no longer in the schema as that role, and keeps it on save", async () => {
    const { wrapper, props } = mountBar({
      opened: "Overview",
      role: "Retired",
    });
    await click(button(wrapper, "Rename"));
    const shown = document.querySelector("#dashboard-role")?.textContent;
    expect(shown).toContain("Retired");
    expect(shown).not.toContain("Everyone");
    await click(inDialog("Save"));
    expect(props.rename).toHaveBeenCalledWith({
      name: "Overview",
      role: "Retired",
    });
  });

  it("moves focus back to Rename when the dialog is cancelled with Escape", async () => {
    const { wrapper, props } = mountBar({ opened: "Overview" });
    await click(button(wrapper, "Rename"));
    await pressEscape();
    expect(props.rename).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(button(wrapper, "Rename"));
  });
});

describe("deleting", () => {
  it("asks in a dialog, with no browser dialog, and deletes nothing yet", async () => {
    const confirm = vi.fn();
    vi.stubGlobal("confirm", confirm);
    const { wrapper, props } = mountBar({ opened: "Overview" });
    await click(button(wrapper, "Delete"));
    const ask = dialog()!;
    expect(ask.id).toBe("dashboard-delete");
    expect(ask.textContent).toContain("Overview");
    expect(document.activeElement).toBe(inDialog("Delete dashboard"));
    expect(props.remove).not.toHaveBeenCalled();
    expect(confirm).not.toHaveBeenCalled();
    vi.unstubAllGlobals();
  });

  it("deletes when the user agrees, and moves focus back to the select", async () => {
    const { wrapper, props } = mountBar({ opened: "Overview" });
    await click(button(wrapper, "Delete"));
    await click(inDialog("Delete dashboard"));
    expect(props.remove).toHaveBeenCalledTimes(1);
    expect(dialog()).toBeNull();
    expect(document.activeElement).toBe(select(wrapper).element);
  });

  it.each(["Keep dashboard", "Close modal", "Escape"])(
    "keeps the dashboard on %s, and moves focus back to Delete",
    async (way) => {
      const { wrapper, props } = mountBar({ opened: "Overview" });
      await click(button(wrapper, "Delete"));
      if (way === "Escape") await pressEscape();
      else await click(inDialog(way));
      expect(props.remove).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(button(wrapper, "Delete"));
    }
  );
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
    const formSave = () => inDialog("Save") as HTMLButtonElement;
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
    await click(inDialog("Delete dashboard"));
    await click(inDialog("Delete dashboard"));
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
    await click(inDialog("Delete dashboard"));
    expect(document.activeElement).toBe(button(wrapper, "Save as"));
  });

  it("moves to Save as when Cancel closes the form and nothing is saved yet", async () => {
    const { wrapper } = mountBar({ names: [] });
    await click(button(wrapper, "Save as"));
    await click(inDialog("Cancel"));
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
