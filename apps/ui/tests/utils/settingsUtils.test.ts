import { describe, expect, it } from "vitest";
import type { ISetting } from "../../../metadata-utils/src";
import {
  filterSettings,
  getSettingKeyError,
  toSettingsRow,
} from "../../app/util/settingsUtils";

const theme = toSettingsRow({ key: "UI_THEME", value: "umcg" });
const locales = toSettingsRow({ key: "locales", value: '["en"]' });

describe("toSettingsRow", () => {
  it("identifies the row by the setting key", () => {
    expect(theme).toEqual({
      key: "UI_THEME",
      value: "umcg",
      _rowId: { key: "UI_THEME" },
      _rowIdString: "UI_THEME",
    });
  });

  it.each([null, undefined])("uses an empty text for value %s", (value) => {
    const setting = { key: "empty", value } as unknown as ISetting;
    expect(toSettingsRow(setting).value).toBe("");
  });
});

describe("filterSettings", () => {
  it.each([undefined, "", " "])("returns everything for '%s'", (search) => {
    expect(filterSettings([theme, locales], search)).toEqual([theme, locales]);
  });

  it("matches on key, ignoring case", () => {
    expect(filterSettings([theme, locales], "ui_th")).toEqual([theme]);
  });

  it("matches on value", () => {
    expect(filterSettings([theme, locales], "en")).toEqual([locales]);
  });
});

describe("getSettingKeyError", () => {
  it("accepts a key that is not in use", () => {
    expect(getSettingKeyError("new", ["locales"])).toBe("");
  });

  it("rejects a key that is already in use", () => {
    expect(getSettingKeyError("locales", ["locales"])).toBe(
      "Setting 'locales' already exists"
    );
  });
});
