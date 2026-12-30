import { mount, type VueWrapper } from "@vue/test-utils";
import { beforeEach, describe, expect, it } from "vitest";
import AssessmentPicker from "../../../app/components/AssessmentPicker.vue";

describe("AssessmentPicker", () => {
  let wrapper: VueWrapper;

  beforeEach(() => {
    wrapper = mount(AssessmentPicker, {
      props: {
        assessments: [
          { id: 1, name: "1a" },
          { id: 2, name: "1b" },
          { id: 3, name: "covq" },
        ],
        hiddenIds: [],
        "onUpdate:hiddenIds": (hiddenIds: number[]) =>
          wrapper.setProps({ hiddenIds }),
      },
    });
  });

  async function click(label: string) {
    const button = wrapper
      .findAll("button")
      .find((candidate) => candidate.text() === label);
    await button!.trigger("click");
  }

  function shown() {
    return wrapper
      .findAll('button[aria-pressed="true"]')
      .map((button) => button.text());
  }

  it("shows all assessments at first", () => {
    expect(shown()).toEqual(["1a", "1b", "covq"]);
  });

  it("hides an assessment, and shows it again", async () => {
    await click("1b");
    expect(shown()).toEqual(["1a", "covq"]);
    expect(wrapper.get('[role="status"]').text()).toBe("2 of 3 shown");

    await click("1b");
    expect(shown()).toEqual(["1a", "1b", "covq"]);
  });

  it("hides all, to then pick only a few", async () => {
    await click("Hide all");
    expect(shown()).toEqual([]);

    await click("covq");
    expect(shown()).toEqual(["covq"]);

    await click("Show all");
    expect(shown()).toEqual(["1a", "1b", "covq"]);
  });
});
