import { mountSuspended } from "@nuxt/test-utils/runtime";
import { describe, expect, test } from "vitest";
import LogoMobile from "../../../app/components/LogoMobile.vue";

const routeWithLogoFile = { query: { logo: "uncan-white.png" } };

describe("LogoMobile alt text", () => {
  test("names the mark with the supplied alt when a logo file is resolved", async () => {
    const logo = await mountSuspended(LogoMobile, {
      props: { alt: "LifeCycle" },
      route: routeWithLogoFile,
    });

    expect(logo.get("img").attributes("alt")).toBe("LifeCycle");
  });

  test("falls back to the generic alt when none is supplied", async () => {
    const logo = await mountSuspended(LogoMobile, {
      route: routeWithLogoFile,
    });

    expect(logo.get("img").attributes("alt")).toBe("logo");
  });

  test("names the mark with the supplied alt on an image url", async () => {
    const logo = await mountSuspended(LogoMobile, {
      props: { image: "https://example.org/mark.png", alt: "LifeCycle" },
    });

    expect(logo.get("img").attributes("alt")).toBe("LifeCycle");
  });

  test("leaves an image url unnamed when no alt is supplied", async () => {
    const logo = await mountSuspended(LogoMobile, {
      props: { image: "https://example.org/mark.png" },
    });

    expect(logo.get("img").attributes("src")).toBe(
      "https://example.org/mark.png"
    );
    expect(logo.get("img").attributes("alt")).toBeUndefined();
  });
});

describe("LogoMobile dark mode logo", () => {
  test("shows one image for every theme when no dark logo is given", async () => {
    const logo = await mountSuspended(LogoMobile, {
      props: { image: "https://example.org/mark.png" },
    });

    const images = logo.findAll("img");
    expect(images).toHaveLength(1);
    expect(images[0]!.classes()).not.toContain("logo-for-light-theme");
  });

  test("renders the light and the dark logo, each for its own theme", async () => {
    const logo = await mountSuspended(LogoMobile, {
      props: {
        image: "https://example.org/mark.png",
        imageDark: "https://example.org/mark-dark.png",
        alt: "LifeCycle",
      },
    });

    const [light, dark] = logo.findAll("img");
    expect(light!.attributes("src")).toBe("https://example.org/mark.png");
    expect(light!.classes()).toContain("logo-for-light-theme");
    expect(dark!.attributes("src")).toBe("https://example.org/mark-dark.png");
    expect(dark!.classes()).toContain("logo-for-dark-theme");
    expect(dark!.attributes("alt")).toBe("LifeCycle");
  });

  test("ignores a dark logo without a logo", async () => {
    const logo = await mountSuspended(LogoMobile, {
      props: { imageDark: "https://example.org/mark-dark.png" },
    });

    expect(
      logo.find('img[src="https://example.org/mark-dark.png"]').exists()
    ).toBe(false);
  });
});
