import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import RecordsList from "../../../../../app/components/display/records/List.vue";
import Pairs from "../../../../../app/components/display/records/Pairs.vue";
import ValueEMX2 from "../../../../../app/components/value/EMX2.vue";
import type { IColumn, IRow } from "../../../../../../metadata-utils/src/types";

const ageColumn: IColumn = {
  id: "age",
  label: "Age",
  columnType: "INT",
};

const bioColumn: IColumn = {
  id: "bio",
  label: "Bio",
  columnType: "TEXT",
};

const nameColumn: IColumn = {
  id: "name",
  label: "Name",
  columnType: "STRING",
};

const rows: IRow[] = [
  { name: "Tweety", age: 3, bio: "A bird named Tweety" },
  { name: "Sylvester", age: 5, bio: "A bird named Sylvester" },
];

const global = {
  stubs: {
    NuxtLink: {
      props: ["to"],
      template: '<a :href="to"><slot /></a>',
    },
  },
};

describe("records/List.vue", () => {
  it("renders one row per record, with title and description, and passes its detail columns to Pairs in the wide shape", () => {
    const wrapper = mount(RecordsList, {
      props: {
        rows,
        titleColumn: nameColumn,
        descriptionColumn: bioColumn,
        detailColumns: [ageColumn],
      },
    });

    const items = wrapper.findAll("li");
    expect(items.length).toBe(2);
    expect(items[0].text()).toContain("Tweety");
    expect(items[0].text()).toContain("A bird named Tweety");

    const pairsComponents = wrapper.findAllComponents(Pairs);
    expect(pairsComponents.length).toBe(2);
    expect(pairsComponents[0].props("columns")).toEqual([ageColumn]);
    expect(pairsComponents[0].props("row")).toEqual(rows[0]);
    expect(pairsComponents[0].props("wide")).toBe(true);
  });

  it("separates rows with a hairline rather than boxing each one, which is what makes a list a list and not a grid of cards", () => {
    const wrapper = mount(RecordsList, {
      props: { rows, titleColumn: nameColumn },
    });
    const items = wrapper.findAll("li");
    expect(items.length).toBe(rows.length);
    expect(items[0].classes()).toContain("border-t");
    expect(items[0].classes()).toContain("first:border-t-0");
    expect(items[0].classes()).not.toContain("border");
  });

  it("wraps the title in a real <a href> when linkTo is passed", () => {
    const wrapper = mount(RecordsList, {
      props: {
        rows,
        titleColumn: nameColumn,
        linkTo: (row: IRow) => `/records/${row.name}`,
      },
      global,
    });

    const firstAnchor = wrapper.find("li a");
    expect(firstAnchor.attributes("href")).toBe("/records/Tweety");
    expect(firstAnchor.text()).toBe("Tweety");
    expect(firstAnchor.classes()).toContain("hover:underline");
  });

  it("renders no anchor when linkTo is not passed", () => {
    const wrapper = mount(RecordsList, {
      props: { rows, titleColumn: nameColumn },
    });

    expect(wrapper.find("li a").exists()).toBe(false);
  });

  it("renders the logo image with the record's title as alt when logoColumn resolves to a file value", () => {
    const logoColumn: IColumn = {
      id: "logo",
      label: "Logo",
      columnType: "FILE",
    };
    const wrapper = mount(RecordsList, {
      props: {
        rows: [
          {
            name: "Tweety",
            age: 3,
            logo: {
              id: "f1",
              size: 100,
              filename: "tweety.png",
              extension: "png",
              url: "https://example.org/tweety.png",
            },
          },
        ],
        titleColumn: nameColumn,
        logoColumn,
      },
    });

    const img = wrapper.find("img");
    expect(img.attributes("src")).toBe("https://example.org/tweety.png");
    expect(img.attributes("alt")).toBe("Tweety");
  });

  it("renders no logo when logoColumn does not resolve to a file value", () => {
    const logoColumn: IColumn = {
      id: "logo",
      label: "Logo",
      columnType: "STRING",
    };
    const wrapper = mount(RecordsList, {
      props: {
        rows: [{ name: "Tweety", age: 3, logo: "not-a-file" }],
        titleColumn: nameColumn,
        logoColumn,
      },
    });

    expect(wrapper.find("img").exists()).toBe(false);
  });

  it("renders no title text when no titleColumn is set", () => {
    const wrapper = mount(RecordsList, {
      props: {
        rows: [{ name: "LL", year: "2006" }],
        linkTo: (row: IRow) => `/records/${row.name}`,
      },
      global,
    });

    const item = wrapper.find("li");
    const anchor = item.find("a");
    expect(anchor.exists()).toBe(true);
    expect(anchor.text()).toBe("");
    expect(item.text()).not.toContain("LL");
    expect(item.text()).not.toContain("2006");
  });

  it("hides empty details by default, and shows them when showEmpty is set", () => {
    const bColumn: IColumn = { id: "b", label: "B", columnType: "INT" };
    const omittedWrapper = mount(RecordsList, {
      props: {
        rows,
        titleColumn: nameColumn,
        detailColumns: [ageColumn, bColumn],
      },
    });
    expect(omittedWrapper.find("dl").attributes("data-fold-columns")).toBe("2");

    const disabledWrapper = mount(RecordsList, {
      props: {
        rows,
        titleColumn: nameColumn,
        detailColumns: [ageColumn, bColumn],
        showEmpty: true,
      },
    });
    expect(
      disabledWrapper.find("dl").attributes("data-fold-columns")
    ).toBeUndefined();
  });

  it("renders the description through value/EMX2.vue", () => {
    const wrapper = mount(RecordsList, {
      props: {
        rows,
        titleColumn: nameColumn,
        descriptionColumn: bioColumn,
      },
    });

    const descriptionCell = wrapper
      .findAllComponents(ValueEMX2)
      .find((cell) => cell.props("metadata").id === "bio")!;
    expect(descriptionCell.props("metadata")).toEqual(bioColumn);
    expect(descriptionCell.props("data")).toBe("A bird named Tweety");
  });

  it("renders no subtitle element when subtitleColumn is not set", () => {
    const wrapper = mount(RecordsList, {
      props: { rows, titleColumn: nameColumn },
    });

    expect(wrapper.find("li span.mt-1\\.5").exists()).toBe(false);
  });

  it("renders the subtitle beside the title when subtitleColumn is set", () => {
    const wrapper = mount(RecordsList, {
      props: {
        rows,
        titleColumn: ageColumn,
        subtitleColumn: nameColumn,
      },
    });

    const item = wrapper.findAll("li")[0];
    expect(item.find("h4").text()).toBe("3");
    const subtitle = item.find("span.mt-1\\.5");
    expect(subtitle.exists()).toBe(true);
    expect(subtitle.text()).toBe("Tweety");
  });

  it("renders the title through value/EMX2.vue with the named column's value", () => {
    const wrapper = mount(RecordsList, {
      props: { rows, titleColumn: ageColumn },
    });

    const titleCell = wrapper
      .findAllComponents(ValueEMX2)
      .find((cell) => cell.props("metadata").id === "age")!;
    expect(titleCell.props("data")).toBe(3);
    expect(wrapper.find("h4").text()).toBe("3");
  });

  it("promotes the subtitle into the title slot, and renders no subtitle element, for a row whose title is empty", () => {
    const wrapper = mount(RecordsList, {
      props: {
        rows: [
          { name: "Tweety", nick: "" },
          { name: "Sylvester", nick: "Syl" },
        ],
        titleColumn: { id: "nick", columnType: "STRING" } as IColumn,
        subtitleColumn: nameColumn,
      },
    });

    const [promoted, plain] = wrapper.findAll("li");
    expect(promoted?.find("h4").text()).toBe("Tweety");
    expect(promoted?.find("span.mt-1\\.5").exists()).toBe(false);
    expect(plain?.find("h4").text()).toBe("Syl");
    expect(plain?.find("span.mt-1\\.5").text()).toBe("Sylvester");
  });
});
