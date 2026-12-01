import { describe, it, expect } from "vitest";
import {
  parseColumnOrder,
  serializeColumnOrder,
} from "../../../app/utils/columnOrderParam";

describe("columnOrderParam", () => {
  it("marks ids with a leading '-' as hidden", () => {
    expect(parseColumnOrder("category,-orders,name")).toEqual([
      { id: "category", visible: true },
      { id: "orders", visible: false },
      { id: "name", visible: true },
    ]);
  });

  it("reads an old param without hidden ids as all visible", () => {
    expect(parseColumnOrder("name,category")).toEqual([
      { id: "name", visible: true },
      { id: "category", visible: true },
    ]);
  });

  it("writes hidden columns with a leading '-' and keeps the order", () => {
    expect(
      serializeColumnOrder([
        { id: "category", visible: true },
        { id: "orders", visible: false },
        { id: "name", visible: true },
      ])
    ).toBe("category,-orders,name");
  });
});
