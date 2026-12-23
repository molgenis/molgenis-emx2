import { expect, test } from "@nuxt/test-utils/playwright";

test("a catalogue with a homepage links to that homepage in a new tab", async ({
  page,
  goto,
}) => {
  await goto("/", { waitUntil: "hydration" });
  const link = page.getByRole("link", {
    name: "molgeniscatalogue (opens in a new tab)",
    exact: true,
  });
  await expect(link).toHaveAttribute("href", "https://molgeniscatalogue.org");
  await expect(link).toHaveAttribute("target", "_blank");
});

test("a catalogue without a homepage links to its page on this server", async ({
  page,
  goto,
}) => {
  await goto("/", { waitUntil: "hydration" });
  const link = page
    .getByRole("row", { name: "ATHLETE Advancing Tools for" })
    .getByRole("link", { name: "ATHLETE" });
  await expect(link).toHaveAttribute("href", "/ATHLETE");
  await expect(link).not.toHaveAttribute("target", "_blank");
});
