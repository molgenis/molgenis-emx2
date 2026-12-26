import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import Cards from "../../../../../app/components/display/records/Cards.vue";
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

describe("records/Cards.vue", () => {
  it("renders one card per record, with title and description, and passes its detail columns to Pairs", () => {
    const wrapper = mount(Cards, {
      props: {
        rows,
        titleTemplate: "${name}",
        descriptionColumn: bioColumn,
        detailColumns: [ageColumn],
      },
    });

    const cards = wrapper.findAll("li");
    expect(cards.length).toBe(2);
    expect(cards[0].text()).toContain("Tweety");
    expect(cards[0].text()).toContain("A bird named Tweety");

    const pairsComponents = wrapper.findAllComponents(Pairs);
    expect(pairsComponents.length).toBe(2);
    expect(pairsComponents[0].props("columns")).toEqual([ageColumn]);
    expect(pairsComponents[0].props("row")).toEqual(rows[0]);
  });

  it("wraps the title in a real <a href> when linkTo is passed", () => {
    const wrapper = mount(Cards, {
      props: {
        rows,
        titleTemplate: "${name}",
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
    const wrapper = mount(Cards, {
      props: { rows, titleTemplate: "${name}" },
    });

    expect(wrapper.find("li a").exists()).toBe(false);
  });

  it("renders the logo image with the record's title as alt when logoColumn resolves to a file value", () => {
    const logoColumn: IColumn = {
      id: "logo",
      label: "Logo",
      columnType: "FILE",
    };
    const wrapper = mount(Cards, {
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
        titleTemplate: "${name}",
        logoColumn,
      },
    });

    const img = wrapper.find("img");
    expect(img.attributes("src")).toBe("https://example.org/tweety.png");
    expect(img.attributes("alt")).toBe("Tweety");
  });

  it("holds the logo's space in a card without a logo when another card has one, so the titles line up", () => {
    const logoColumn: IColumn = {
      id: "logo",
      label: "Logo",
      columnType: "FILE",
    };
    const logo = {
      id: "f1",
      size: 100,
      filename: "tweety.png",
      extension: "png",
      url: "https://example.org/tweety.png",
    };
    const mountCards = (cardRows: IRow[]) =>
      mount(Cards, {
        props: { rows: cardRows, titleTemplate: "${name}", logoColumn },
      });

    const firstChildren = (cardRows: IRow[]) =>
      mountCards(cardRows)
        .findAll("li")
        .map((card) => card.element.firstElementChild);

    const [withLogo, withoutLogo] = firstChildren([
      { name: "Tweety", logo },
      { name: "Sylvester" },
    ]);
    expect(withLogo?.querySelector("img")).not.toBeNull();
    expect(withoutLogo?.tagName).toBe("DIV");
    expect(withoutLogo?.getAttribute("class")).toBe(
      withLogo?.getAttribute("class")
    );

    const [noLogoAnywhere] = firstChildren([{ name: "Sylvester" }]);
    expect(noLogoAnywhere?.tagName).toBe("H4");
  });

  it("renders no logo when logoColumn does not resolve to a file value", () => {
    const logoColumn: IColumn = {
      id: "logo",
      label: "Logo",
      columnType: "STRING",
    };
    const wrapper = mount(Cards, {
      props: {
        rows: [{ name: "Tweety", age: 3, logo: "not-a-file" }],
        titleTemplate: "${name}",
        logoColumn,
      },
    });

    expect(wrapper.find("img").exists()).toBe(false);
  });

  it("borders every card with plain `border`, never `border-theme`", () => {
    const wrapper = mount(Cards, {
      props: { rows, titleTemplate: "${name}" },
    });
    const items = wrapper.findAll("li");
    expect(items[0].classes()).toContain("border");
    expect(items[0].classes()).not.toContain("border-theme");
  });

  it("renders the description through value/EMX2.vue", () => {
    const wrapper = mount(Cards, {
      props: {
        rows,
        titleTemplate: "${name}",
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
    const wrapper = mount(Cards, {
      props: { rows, titleTemplate: "${name}" },
    });

    expect(wrapper.find("li span.mt-1\\.5").exists()).toBe(false);
  });

  it("renders the subtitle beside the title when subtitleColumn is set", () => {
    const wrapper = mount(Cards, {
      props: {
        rows,
        titleTemplate: "${age}",
        subtitleColumn: nameColumn,
      },
    });

    const card = wrapper.find("li");
    expect(card.find("h4").text()).toBe("3");
    const subtitle = card.find("span.mt-1\\.5");
    expect(subtitle.exists()).toBe(true);
    expect(subtitle.text()).toBe("Tweety");
  });

  it("promotes the subtitle into the title slot, and renders no subtitle element, for a row whose title is empty", () => {
    const wrapper = mount(Cards, {
      props: {
        rows: [
          { name: "Tweety", nick: "" },
          { name: "Sylvester", nick: "Syl" },
        ],
        titleTemplate: "${nick}",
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
