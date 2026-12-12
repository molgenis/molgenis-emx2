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
});
