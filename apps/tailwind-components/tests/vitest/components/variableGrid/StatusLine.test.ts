import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";
import StatusLine, {
  type IGridStatus,
} from "../../../../app/components/variableGrid/StatusLine.vue";

const status = (over: Partial<IGridStatus> = {}): IGridStatus => ({
  foundText: "12 variables found",
  totalText: "Participants: 40",
  loading: false,
  hidden: 0,
  showingAll: false,
  selectedOnly: false,
  search: "",
  ...over,
});

describe("variable grid status line", () => {
  it("shows the found and participant texts and no link without hidden variables", () => {
    const line = mount(StatusLine, { props: { status: status() } });
    expect(line.findAll("span").map((e) => e.text())).toEqual([
      "12 variables found",
      "Participants: 40",
    ]);
    expect(line.find("button").exists()).toBe(false);
  });

  it.each([
    [false, "3 without data hidden (show)"],
    [true, "3 without data shown (hide)"],
  ])("offers the switch when showingAll is %s", async (showingAll, text) => {
    const line = mount(StatusLine, {
      props: { status: status({ hidden: 3, showingAll }) },
    });
    expect(line.find("span:last-child").text().replace(/\s+/g, " ")).toBe(text);
    await line.find("button").trigger("click");
    expect(line.emitted("toggleHidden")).toHaveLength(1);
  });

  it("says when counts are updating", () => {
    const line = mount(StatusLine, {
      props: { status: status({ loading: true }) },
    });
    expect(line.text()).toContain("Updating counts");
  });

  it.each([
    [{ selectedOnly: true }, "Selected only (show all)", "showAll"],
    [{ search: "abc" }, 'Search "abc" (clear)', "clearSearch"],
  ])("names the active filter %j and undoes it", async (over, text, event) => {
    const line = mount(StatusLine, { props: { status: status(over) } });
    expect(line.text().replace(/\s+/g, " ")).toContain(text);
    await line.find("button").trigger("click");
    expect(line.emitted(event)).toHaveLength(1);
  });

  it("explains the small numbers when the threshold is known", () => {
    const line = mount(StatusLine, {
      props: { status: status({ threshold: 15 }) },
    });
    expect(line.text()).toContain("<15 fewer than 15 participants");
    expect(line.text()).toContain("0 no data");
  });
});
