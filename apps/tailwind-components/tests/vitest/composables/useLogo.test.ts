import { afterEach, describe, expect, it, vi } from "vitest";
vi.mock("../../../app/composables/useSettings", () => ({
  useSettings: vi.fn(),
}));

vi.mock("../../../app/composables/useSchemaSettings", () => ({
  useSchemaSettings: vi.fn(),
}));

vi.mock("../../../app/composables/useSettingsDocument", () => ({
  useSettingsDocument: vi.fn(async () => ({})),
}));

import { useSettings } from "../../../app/composables/useSettings";
import { useSchemaSettings } from "../../../app/composables/useSchemaSettings";
import { useSettingsDocument } from "../../../app/composables/useSettingsDocument";
import { useLogo } from "../../../app/composables/useLogo";

function settingsRef(value: unknown) {
  return { value };
}

describe("useLogo", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("returns the system logos when no schema is provided", async () => {
    vi.mocked(useSettings).mockResolvedValue(
      settingsRef({
        logoURL: "system-logo.svg",
        logoURLDark: "system-logo-dark.svg",
      }) as never
    );
    vi.mocked(useSchemaSettings).mockResolvedValue(
      settingsRef({ logoURL: "schema-logo.svg" }) as never
    );

    const logo = await useLogo();

    expect(logo).toEqual({
      light: "system-logo.svg",
      dark: "system-logo-dark.svg",
    });
    expect(useSchemaSettings).not.toHaveBeenCalled();
  });

  it("prefers the logos of the settings document over the schema settings", async () => {
    vi.mocked(useSettingsDocument).mockResolvedValueOnce({
      logo: "document-logo.svg",
    });
    vi.mocked(useSchemaSettings).mockResolvedValue(
      settingsRef({
        logoURL: "schema-logo.svg",
        logoURLDark: "schema-logo-dark.svg",
      }) as never
    );

    expect(await useLogo("test-schema")).toEqual({
      light: "document-logo.svg",
      dark: undefined,
    });
  });

  it("returns the schema logos when the schema sets a logo", async () => {
    vi.mocked(useSettings).mockResolvedValue(
      settingsRef({ logoURL: "system-logo.svg" }) as never
    );
    vi.mocked(useSchemaSettings).mockResolvedValue(
      settingsRef({
        logoURL: "schema-logo.svg",
        logoURLDark: "schema-logo-dark.svg",
      }) as never
    );

    const logo = await useLogo("test-schema");

    expect(logo).toEqual({
      light: "schema-logo.svg",
      dark: "schema-logo-dark.svg",
    });
    expect(useSchemaSettings).toHaveBeenCalledTimes(1);
  });

  it("does not pair a schema logo with the system dark logo", async () => {
    vi.mocked(useSettings).mockResolvedValue(
      settingsRef({
        logoURL: "system-logo.svg",
        logoURLDark: "system-logo-dark.svg",
      }) as never
    );
    vi.mocked(useSchemaSettings).mockResolvedValue(
      settingsRef({ logoURL: "schema-logo.svg" }) as never
    );

    const logo = await useLogo("test-schema");

    expect(logo).toEqual({ light: "schema-logo.svg", dark: undefined });
  });

  it("ignores a dark logo without a logo", async () => {
    vi.mocked(useSettings).mockResolvedValue(
      settingsRef({ logoURLDark: "system-logo-dark.svg" }) as never
    );
    vi.mocked(useSchemaSettings).mockResolvedValue(settingsRef({}) as never);

    const logo = await useLogo("test-schema");

    expect(logo).toEqual({});
  });

  it("falls back to the system logos when the schema logo is not a string", async () => {
    vi.mocked(useSettings).mockResolvedValue(
      settingsRef({ logoURL: "system-logo.svg" }) as never
    );
    vi.mocked(useSchemaSettings).mockResolvedValue(
      settingsRef({
        logoURL: 123,
        logoURLDark: "schema-logo-dark.svg",
      }) as never
    );

    const logo = await useLogo("test-schema");

    expect(logo).toEqual({ light: "system-logo.svg", dark: undefined });
  });

  it("returns no logos when no valid logo setting exists", async () => {
    vi.mocked(useSettings).mockResolvedValue(settingsRef({}) as never);
    vi.mocked(useSchemaSettings).mockResolvedValue(settingsRef({}) as never);

    const logo = await useLogo("test-schema");

    expect(logo).toEqual({});
  });
});
