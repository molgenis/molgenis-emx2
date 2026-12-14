import { mount } from "@vue/test-utils";
import { describe, expect, test } from "vitest";
import { computed } from "vue";
import Legend from "../../../app/components/Legend.vue";

describe("Legend", () => {
  test("asks the form to scroll when an entry is clicked", async () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            label: "About",
            type: "SECTION" as const,
            isVisible: true,
            headers: [],
          },
        ],
      },
    });

    const link = wrapper.get("a");
    expect(link.attributes("href")).toBe("#");

    await link.trigger("click");
    expect(wrapper.emitted("goToSection")).toEqual([["about"]]);
  });

  test("still falls back to the first entry when a form legend has no active section", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            label: "About",
            type: "SECTION" as const,
            headers: [],
          },
          { id: "care", label: "Care", type: "SECTION" as const, headers: [] },
        ],
      },
    });

    expect(
      wrapper.findAll("a").map((link) => link.attributes("aria-current"))
    ).toEqual(["true", "false"]);
  });

  test("describes an entry by its error counter only when the counter renders", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            label: "About",
            type: "SECTION" as const,
            errorCount: 2,
            headers: [],
          },
          {
            id: "care",
            label: "Care",
            type: "SECTION" as const,
            errorCount: 0,
            headers: [],
          },
        ],
      },
    });

    const [withErrors, withoutErrors] = wrapper.findAll("a");
    expect(withErrors!.attributes("aria-describedby")).toBe(
      `${withErrors!.attributes("id")}-error-count`
    );
    expect(withoutErrors!.attributes("aria-describedby")).toBeUndefined();
  });

  test("hides a section that is not visible and falls back to the first visible one", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "hidden",
            label: "Hidden",
            type: "SECTION" as const,
            isVisible: false,
            headers: [],
          },
          { id: "care", label: "Care", type: "SECTION" as const, headers: [] },
        ],
      },
    });

    const links = wrapper.findAll("a");
    expect(links.map((link) => link.text())).toEqual(["Care"]);
    expect(links[0]!.attributes("aria-current")).toBe("true");
  });

  test("hides a section whose visibility is a ref", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "hidden",
            label: "Hidden",
            type: "SECTION" as const,
            isVisible: computed(() => false),
            headers: [],
          },
          {
            id: "care",
            label: "Care",
            type: "SECTION" as const,
            isVisible: computed(() => true),
            headers: [],
          },
        ],
      },
    });

    const links = wrapper.findAll("a");
    expect(links.map((link) => link.text())).toEqual(["Care"]);
    expect(links[0]!.attributes("aria-current")).toBe("true");
  });

  test("falls back to the first visible section when isActive is a ref that is false", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            label: "About",
            type: "SECTION" as const,
            isActive: computed(() => false),
            headers: [
              {
                id: "intro",
                label: "Intro",
                type: "HEADING" as const,
                isActive: computed(() => false),
              },
            ],
          },
          {
            id: "care",
            label: "Care",
            type: "SECTION" as const,
            isActive: computed(() => false),
            headers: [],
          },
        ],
      },
    });

    expect(
      wrapper.findAll("a").map((link) => link.attributes("aria-current"))
    ).toEqual(["true", "false", "false"]);
  });

  test("hides a heading whose visibility is a ref", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            label: "About",
            type: "SECTION" as const,
            headers: [
              {
                id: "hidden",
                label: "Hidden heading",
                type: "HEADING" as const,
                isVisible: computed(() => false),
              },
              {
                id: "shown",
                label: "Shown heading",
                type: "HEADING" as const,
                isVisible: computed(() => true),
              },
            ],
          },
        ],
      },
    });

    expect(wrapper.findAll("a").map((link) => link.text())).toEqual([
      "About",
      "Shown heading",
    ]);
  });

  test("renders a sub-entry that says nothing about its visibility", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            type: "SECTION" as const,
            label: "About",
            headers: [{ id: "size", label: "Size", type: "HEADING" as const }],
          },
        ],
      },
    });

    expect(wrapper.findAll("a").map((link) => link.text())).toEqual([
      "About",
      "Size",
    ]);
  });

  test("hides a sub-entry that says it is invisible", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            type: "SECTION" as const,
            label: "About",
            headers: [
              {
                id: "size",
                label: "Size",
                type: "HEADING" as const,
                isVisible: false,
              },
            ],
          },
        ],
      },
    });

    expect(wrapper.findAll("a").map((link) => link.text())).toEqual(["About"]);
  });

  test("gives each legend on the page its own entry ids", () => {
    const page = mount(
      {
        components: { Legend },
        template: `<div>
          <Legend :sections="sections" />
          <Legend :sections="sections" />
        </div>`,
        data: () => ({
          sections: [
            {
              id: "about",
              label: "About",
              type: "SECTION" as const,
              headers: [],
            },
          ],
        }),
      },
      { global: { components: { Legend } } }
    );

    const [first, second] = page.findAll("a").map((a) => a.attributes("id"));
    expect(first).toContain("about");
    expect(second).toContain("about");
    expect(first).not.toBe(second);
  });

  test("renders a title above the entry list, and nothing at all without one", () => {
    const sections = [
      { id: "about", label: "About", type: "SECTION" as const, headers: [] },
    ];

    const titled = mount(Legend, {
      props: { sections },
      slots: { title: "<h2>spike - dog</h2>" },
    });
    const nav = titled.get("nav").element;
    expect(nav.firstElementChild?.tagName.toLowerCase()).toBe("h2");
    expect(titled.get("nav > h2").text()).toBe("spike - dog");

    const untitled = mount(Legend, { props: { sections } });
    expect(
      untitled.get("nav").element.firstElementChild?.tagName.toLowerCase()
    ).toBe("ul");
    expect(untitled.get("nav").element.children).toHaveLength(1);
  });

  test("names its navigation landmark and labels every entry", () => {
    const wrapper = mount(Legend, {
      props: {
        sections: [
          {
            id: "about",
            type: "SECTION" as const,
            label: "About",
            isVisible: true,
            headers: [
              {
                id: "size",
                label: "Size",
                type: "HEADING" as const,
                isVisible: true,
              },
            ],
          },
        ],
      },
    });

    expect(wrapper.get("nav").attributes("aria-label")).toBe(
      "Section navigation"
    );
    expect(wrapper.findAll("a").map((link) => link.text())).toEqual([
      "About",
      "Size",
    ]);
  });
});
