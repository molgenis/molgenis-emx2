import { execFileSync } from "node:child_process";
import { expect, Page, test } from "@playwright/test";

const site = new URL(process.env.E2E_BASE_URL ?? "http://localhost:8080/a/b");
const base = site.pathname.replace(/\/$/, "");
const jar = process.env.E2E_JAR;
if (!jar) throw new Error("E2E_JAR must name the jar that the server runs");

const apps = execFileSync(
  "unzip",
  ["-Z1", jar, "public_html/apps/*/index.html"],
  { maxBuffer: 1 << 26 }
)
  .toString()
  .split("\n")
  .flatMap(
    (entry) =>
      entry.match(/^public_html\/apps\/([^/]+)\/index\.html$/)?.slice(1) ?? []
  );
if (apps.length === 0)
  throw new Error(`${jar} holds no public_html/apps/*/index.html`);

const inside = (pathname: string) =>
  pathname === base || pathname.startsWith(`${base}/`);

// these two ask for a schema that does not exist, also on a site without a path
const known404 = new Set([
  "cranio-provider /undefined/api/graphql",
  "molgenis-components /FORCE_aggregates/graphql",
]);

function watch(page: Page, app: string): string[] {
  const problems: string[] = [];
  page.on("request", (request) => {
    const url = new URL(request.url());
    if (url.origin === site.origin && !inside(url.pathname)) {
      problems.push(
        `request outside ${base}: ${request.method()} ${url.pathname}`
      );
    }
  });
  page.on("response", (response) => {
    const url = new URL(response.url());
    const route = url.pathname.slice(base.length);
    if (
      url.origin === site.origin &&
      response.status() === 404 &&
      !known404.has(`${app} ${route}`)
    ) {
      problems.push(`404: ${url.pathname}`);
    }
  });
  return problems;
}

async function linksOutside(page: Page): Promise<string[]> {
  const found = await page.evaluate(() =>
    [...document.querySelectorAll("a[href], img[src], form[action]")]
      .map((element) => {
        const attribute = element.matches("a")
          ? "href"
          : element.matches("img")
          ? "src"
          : "action";
        const value = element.getAttribute(attribute) ?? "";
        return [
          `${element.localName} ${value}`,
          new URL(value, document.baseURI),
        ] as const;
      })
      .map(([label, url]) => [label, url.origin, url.pathname])
  );
  return found
    .filter(
      ([, origin, pathname]) => origin === site.origin && !inside(pathname)
    )
    .map(([label]) => `link outside ${base}: ${label}`);
}

async function open(page: Page, path: string) {
  await page.goto(`${site.origin}${base}${path}`);
  await page.waitForLoadState("networkidle");
}

for (const app of apps) {
  test(`app ${app} stays under ${base}`, async ({ page }) => {
    const problems = watch(page, app);
    await open(page, `/apps/${app}/`);
    expect(await page.evaluate(() => (window as any).MOLGENIS_BASE_PATH)).toBe(
      base
    );
    // docs draws its page with scripts from a CDN
    if (app !== "docs") {
      await expect(page.locator("body")).toHaveText(/\S/, {
        useInnerText: true,
      });
    }
    problems.push(...(await linksOutside(page)));
    expect(problems).toEqual([]);
  });
}

test(`sign in, tables, ui, reload and the example app work under ${base}`, async ({
  page,
}) => {
  const problems = watch(page, "flow");

  try {
    await test.step("sign in", async () => {
      await open(page, "/apps/central/");
      await page.getByRole("button", { name: "Sign in" }).click();
      await page.getByRole("textbox", { name: "Username" }).fill("admin");
      await page.getByRole("textbox", { name: "Password" }).fill("admin");
      await page
        .getByRole("dialog")
        .getByRole("button", { name: "Sign in" })
        .click();
      await expect(page.getByRole("navigation")).toContainText("Hi admin");
    });

    await test.step("open a table in tables", async () => {
      await open(page, "/pet%20store/tables/#/Pet");
      await expect(page.getByRole("table")).toContainText("pooky");
      problems.push(...(await linksOutside(page)));
    });

    await test.step("open a table in ui and reload it", async () => {
      await open(page, "/apps/ui/pet%20store/Pet");
      await expect(page.getByRole("table")).toContainText("pooky");
      problems.push(...(await linksOutside(page)));
      await page.reload();
      await page.waitForLoadState("networkidle");
      await expect(page.getByRole("table")).toContainText("pooky");
      expect(new URL(page.url()).pathname).toBe(
        `${base}/apps/ui/pet%20store/Pet`
      );
    });

    await test.step("example app calls the API and routes under the path", async () => {
      await open(page, "/apps/example-app");
      await expect(page).toHaveTitle("SPA Example App");
      await expect(page.locator("#user")).toHaveText("admin");
      await page.getByRole("button", { name: "About" }).click();
      await expect(page.locator("#route")).toHaveText("/about");
      expect(new URL(page.url()).pathname).toBe(
        `${base}/apps/example-app/about`
      );
      problems.push(...(await linksOutside(page)));
    });
  } finally {
    expect.soft(problems).toEqual([]);
  }
});
