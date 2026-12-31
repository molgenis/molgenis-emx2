import { beforeEach, describe, expect, it } from "vitest";
import {
  storeSelection,
  takeStoredSelection,
} from "../../../app/composables/useSelection";

describe("selection during single sign-on", () => {
  beforeEach(() => localStorage.clear());

  it("returns the stored selection only once", () => {
    storeSelection({ 7: [1, 2] });
    expect(takeStoredSelection()).toEqual({ 7: [1, 2] });
    expect(takeStoredSelection()).toBeUndefined();
  });

  it("returns nothing when no selection was stored", () => {
    expect(takeStoredSelection()).toBeUndefined();
  });
});
