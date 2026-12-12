import { describe, it, expect, vi } from "vitest";
import { mount } from "@vue/test-utils";
import Tree from "../../../../app/components/input/Tree.vue";
import type { ITreeNode } from "../../../../types/types";

const createMockObserver = () => ({
  observe: vi.fn(),
  unobserve: vi.fn(),
  disconnect: vi.fn(),
  takeRecords: vi.fn(() => []),
});

global.IntersectionObserver = vi
  .fn()
  .mockImplementation(() => createMockObserver());

function makeSmallHierarchicalNodes(): ITreeNode[] {
  return [
    {
      name: "parent1",
      label: "Parent 1",
      children: [
        { name: "child1a", label: "Child 1A" },
        { name: "child1b", label: "Child 1B" },
      ],
    },
    {
      name: "parent2",
      label: "Parent 2",
      children: [
        { name: "child2a", label: "Child 2A" },
        { name: "child2b", label: "Child 2B" },
      ],
    },
    {
      name: "parent3",
      label: "Parent 3",
      children: [
        { name: "child3a", label: "Child 3A" },
        { name: "child3b", label: "Child 3B" },
      ],
    },
  ];
}

function makeLargeHierarchicalNodes(): ITreeNode[] {
  return Array.from({ length: 13 }, (_, parentIndex) => ({
    name: `parent${parentIndex + 1}`,
    label: `Parent ${parentIndex + 1}`,
    children: [
      { name: `child${parentIndex + 1}a`, label: `Child ${parentIndex + 1}A` },
    ],
  }));
}

describe("Tree", () => {
  describe("renders tree nodes", () => {
    it("renders root nodes by name", () => {
      const wrapper = mount(Tree, {
        props: {
          id: "test-tree",
          nodes: makeSmallHierarchicalNodes(),
          modelValue: [],
        },
      });

      expect(wrapper.text()).toContain("parent1");
      expect(wrapper.text()).toContain("parent2");
      expect(wrapper.text()).toContain("parent3");
    });

    it("renders a toggle button for parent nodes", () => {
      const wrapper = mount(Tree, {
        props: {
          id: "test-tree",
          nodes: makeSmallHierarchicalNodes(),
          modelValue: [],
        },
      });

      const expandButtons = wrapper.findAll("button[aria-controls]");
      expect(expandButtons.length).toBeGreaterThan(0);
    });

    it("renders search toggle button by default", () => {
      const wrapper = mount(Tree, {
        props: {
          id: "test-tree",
          nodes: makeSmallHierarchicalNodes(),
          modelValue: [],
        },
      });
      expect(wrapper.find("button").exists()).toBe(true);
    });
  });

  describe("selection", () => {
    it("emits update:modelValue when a node checkbox is clicked", async () => {
      const wrapper = mount(Tree, {
        props: {
          id: "test-tree",
          nodes: [
            { name: "a", label: "A" },
            { name: "b", label: "B" },
          ],
          modelValue: [],
        },
      });

      const checkbox = wrapper.find('input[id="test-tree-a-input"]');
      await checkbox.trigger("click");
      const emitted = wrapper.emitted("update:modelValue");
      expect(emitted).toBeTruthy();
      expect(emitted![0][0]).toContain("a");
    });

    it("reflects selected state from modelValue", () => {
      const wrapper = mount(Tree, {
        props: {
          id: "test-tree",
          nodes: [
            { name: "a", label: "A" },
            { name: "b", label: "B" },
          ],
          modelValue: ["a"],
        },
      });

      const checkbox = wrapper.find('input[id="test-tree-a-input"]');
      expect((checkbox.element as HTMLInputElement).checked).toBe(true);
    });
  });

  describe("info link", () => {
    it("renders the uri of a node as a link that opens in a new tab", () => {
      const wrapper = mount(Tree, {
        props: {
          id: "uri-tree",
          nodes: [
            {
              name: "a",
              label: "A",
              uri: "https://example.org/a",
              children: [],
            },
            { name: "b", label: "B", children: [] },
          ],
          modelValue: [],
        },
      });
      const links = wrapper.findAll("a");
      expect(links).toHaveLength(1);
      expect(links[0]!.attributes("href")).toBe("https://example.org/a");
      expect(links[0]!.attributes("target")).toBe("_blank");
      expect(links[0]!.text()).toContain("More about a");
    });

    it("keeps the uri of a child node", async () => {
      const wrapper = mount(Tree, {
        props: {
          id: "uri-tree",
          nodes: [
            {
              name: "p",
              children: [
                { name: "c", uri: "https://example.org/c", children: [] },
              ],
            },
          ],
          modelValue: [],
        },
      });
      await wrapper.find('button[aria-controls="p"]').trigger("click");
      expect(wrapper.find("a").attributes("href")).toBe(
        "https://example.org/c"
      );
    });
  });

  describe("searchable", () => {
    const props = {
      id: "s-tree",
      nodes: [{ name: "a", children: [] }],
      modelValue: [],
    };

    it("offers the search toggle by default", () => {
      expect(mount(Tree, { props }).text()).toContain("Search for options");
    });

    it("hides the search toggle when searchable is false", () => {
      const wrapper = mount(Tree, { props: { ...props, searchable: false } });
      expect(wrapper.text()).not.toContain("Search for options");
    });
  });

  describe("navigation mode", () => {
    function mountNav() {
      return mount(Tree, {
        props: {
          id: "nav-tree",
          nodes: makeSmallHierarchicalNodes(),
          modelValue: [],
          navigation: true,
          searchable: false,
        },
      });
    }

    it("renders no checkboxes and names as buttons", () => {
      const wrapper = mountNav();
      expect(wrapper.find('input[type="checkbox"]').exists()).toBe(false);
      expect(wrapper.findAll("button[data-node]").map((b) => b.text())).toEqual(
        ["parent1", "parent2", "parent3"]
      );
    });

    it("emits nodeClick with the node name and never changes the model", async () => {
      const wrapper = mountNav();
      await wrapper.findAll("button[data-node]")[1]!.trigger("click");
      expect(wrapper.emitted("nodeClick")).toEqual([["parent2"]]);
      expect(wrapper.emitted("update:modelValue")).toBeUndefined();
    });

    it("emits nodeClick for a child after expanding its parent", async () => {
      const wrapper = mountNav();
      await wrapper.find("button[aria-expanded]").trigger("click");
      await wrapper.find("button[data-node='child1b']").trigger("click");
      expect(wrapper.emitted("nodeClick")).toEqual([["child1b"]]);
    });

    it("marks the current node with aria-current=location and expands the named nodes", () => {
      const wrapper = mount(Tree, {
        props: {
          id: "nav-tree",
          nodes: makeSmallHierarchicalNodes(),
          modelValue: [],
          navigation: true,
          searchable: false,
          current: "child1b",
          expanded: ["parent1"],
        },
      });
      const marked = wrapper.findAll("[aria-current]");
      expect(marked.map((m) => m.attributes("data-node"))).toEqual(["child1b"]);
      expect(marked[0]!.attributes("aria-current")).toBe("location");
      expect(
        wrapper
          .findAll("button[data-node]")
          .map((b) => b.attributes("data-node"))
      ).toEqual(["parent1", "child1a", "child1b", "parent2", "parent3"]);
    });

    it("keeps checkboxes by default", () => {
      const wrapper = mount(Tree, {
        props: {
          id: "t",
          nodes: makeSmallHierarchicalNodes(),
          modelValue: [],
        },
      });
      expect(wrapper.find('input[type="checkbox"]').exists()).toBe(true);
    });
  });
});
