import { mount } from "@vue/test-utils";
import { describe, expect, test } from "vitest";

import EditableDataHighlight from "../../../../app/components/cms/dataHighlights/EditableDataHighlights.vue";

const wrapper = mount(EditableDataHighlight, {
  props: {
    id: "test-data-highlight",
    highlightLabel: "Counts",
    highlightValue: 12,
    highlightWidth: { name: "medium" },
  },
});

describe("Cms:Data Highlights:", () => {
  test("label and value is rendered", async () => {
    const dataElem = wrapper.find("data");
    const spanElems = dataElem.findAll("span");

    expect(dataElem.attributes("value")).toBe("12");
    expect(spanElems[0].text()).toBe("Counts");
    expect(spanElems[1].text()).toBe("12");
  });
  test("component width is adjusted", async () => {
    const classNames = wrapper.attributes("class");
    expect(classNames).toContain("sm:w-1/2");
  });
});
